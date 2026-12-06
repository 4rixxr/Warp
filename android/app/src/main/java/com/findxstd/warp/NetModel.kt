package com.findxstd.warp

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.findxstd.warp.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.net.*
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

data class Incoming(val from: String, val entries: List<Entry>)

class NetModel(app: Application) : AndroidViewModel(app) {
    var code by mutableStateOf<String?>(null); private set
    var addresses by mutableStateOf(listOf<String>()); private set
    var incoming by mutableStateOf<Incoming?>(null); private set
    var busy by mutableStateOf(false); private set
    var done by mutableStateOf(0L); private set
    var total by mutableStateOf(0L); private set
    var speed by mutableStateOf(0L); private set
    var message by mutableStateOf<String?>(null); private set

    private var server: ServerSocket? = null
    @Volatile private var socket: Socket? = null
    @Volatile private var control: TransferControl? = null
    private val answers = LinkedBlockingQueue<Boolean>()
    private val lock = Any()
    private var active = false

    private fun ui(block: () -> Unit) { viewModelScope.launch(Dispatchers.Main) { block() } }
    private fun claim() = synchronized(lock) { if (active) false else { active = true; true } }
    private fun release() = synchronized(lock) { active = false }

    private fun progress(): (Long, Long) -> Unit {
        var lastTime = System.nanoTime()
        var lastDone = -1L
        return { d, t ->
            val now = System.nanoTime()
            if (lastDone < 0) lastDone = d
            if (d == t || now - lastTime >= 250_000_000) {
                val rate = if (now > lastTime) ((d - lastDone) * 1e9 / (now - lastTime)).toLong() else 0L
                lastTime = now; lastDone = d
                ui { busy = true; done = d; total = t; speed = rate }
            }
        }
    }

    private fun explain(e: Throwable) = when {
        control?.let { it.cancelled } == true -> "Transfer dibatalkan."
        e is WarpException -> "Gagal: ${e.message}."
        else -> "Koneksi atau file bermasalah: ${e.message}"
    }

    fun refreshAddresses() {
        addresses = runCatching {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }.flatMap { n ->
                n.inetAddresses.toList().filterIsInstance<Inet4Address>().filterNot { it.isLinkLocalAddress }.map { "${it.hostAddress}  (${n.name})" }
            }
        }.getOrDefault(emptyList())
    }

    fun startReceiving() {
        if (server != null) return
        val listener = try {
            ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(WARP_PORT)) }
        } catch (e: IOException) { message = "Port $WARP_PORT tidak bisa dibuka: ${e.message}"; return }
        server = listener
        val secret = randomBytes(10)
        code = formatCode(secret)
        message = null
        refreshAddresses()
        Thread {
            while (!listener.isClosed) {
                val client = try { listener.accept() } catch (e: IOException) { break }
                runCatching { client.use { serve(it, secret, listener) } }
            }
        }.start()
    }

    private fun serve(client: Socket, secret: ByteArray, listener: ServerSocket) {
        client.soTimeout = 10_000
        // Kode salah atau koneksi asing: abaikan tanpa mengganggu pengguna.
        val channel = SecureChannel.accept(client.getInputStream(), client.getOutputStream(), secret)
        client.soTimeout = 60_000
        if (!claim()) return
        val current = TransferControl()
        control = current; socket = client
        val root = File(getApplication<Application>().filesDir, "received").apply { mkdirs() }
        try {
            val files = receive(channel.input, channel.output, root, "paired", current, approve = { entries ->
                answers.clear()
                ui { message = null; incoming = Incoming(client.inetAddress.hostAddress ?: "?", entries) }
                val ok = answers.poll(45, TimeUnit.SECONDS) == true && !listener.isClosed
                ui { incoming = null; if (ok) { busy = true; done = 0; total = entries.sumOf { it.size } } }
                ok
            }, progress = progress())
            val where = export(root, files)
            ui { message = "${files.size} file diterima di $where" }
        } catch (e: Exception) {
            val text = explain(e)
            ui { message = text }
        } finally {
            socket = null; control = null; release()
            ui { busy = false; incoming = null }
        }
    }

    /** Pindahkan hasil ke folder Download/Warp (Android 10+), atau folder aplikasi di versi lama. */
    private fun export(root: File, files: List<File>): String {
        val context = getApplication<Application>()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val target = File(context.getExternalFilesDir(null), "Warp")
            for (f in files) {
                val wanted = File(target, f.relativeTo(root).path)
                wanted.parentFile?.mkdirs()
                var out = wanted
                var i = 1
                while (out.exists()) out = File(wanted.parentFile, "(${i++}) ${wanted.name}")
                f.copyTo(out); f.delete()
            }
            return target.path
        }
        for (f in files) {
            val sub = f.relativeTo(root).parent
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, f.name)
                put(MediaStore.Downloads.MIME_TYPE, MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Warp" + (sub?.let { "/$it" } ?: ""))
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("tidak bisa menyimpan ${f.name}")
            try {
                resolver.openOutputStream(uri)!!.use { out -> f.inputStream().use { it.copyTo(out) } }
                resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) { resolver.delete(uri, null, null); throw e }
            f.delete()
        }
        return "Download/Warp"
    }

    fun answer(accept: Boolean) { incoming = null; answers.offer(accept) }
    fun stopReceiving() { runCatching { server?.close() }; server = null; code = null; answer(false) }
    fun cancel() { control?.cancel(); val s = socket; Thread { runCatching { s?.close() } }.start() }

    fun sendItems(address: String, codeText: String, items: List<Picked>) {
        val secret = parseCode(codeText)
        if (secret == null) { message = "Kode harus 16 karakter seperti di layar penerima."; return }
        if (!claim()) { message = "Masih ada transfer berjalan."; return }
        val context = getApplication<Application>()
        context.getSharedPreferences("warp", Context.MODE_PRIVATE).edit().putString("address", address).apply()
        val current = TransferControl()
        control = current; busy = true; done = 0; total = 0; speed = 0; message = null
        Thread {
            val result = runCatching {
                val sources = items.flatMap { sources(context, it) }
                val host = address.trim().substringBefore(':')
                val port = address.trim().substringAfter(':', "").toIntOrNull() ?: WARP_PORT
                Socket().use { s ->
                    socket = s
                    s.connect(InetSocketAddress(host, port), 10_000)
                    s.soTimeout = 60_000
                    val channel = SecureChannel.connect(s.getInputStream(), s.getOutputStream(), secret)
                    send(channel.input, channel.output, sources, current, progress())
                }
            }
            val text = result.fold({ "Terkirim dan terverifikasi." }, { explain(it) })
            socket = null; control = null; release()
            ui { busy = false; message = text }
        }.start()
    }

    private fun sources(context: Context, item: Picked): List<Source> {
        val resolver = context.contentResolver
        fun source(path: String, uri: Uri, known: Long?, time: Long): Source {
            val size = known ?: resolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
            if (size < 0) throw IOException("ukuran $path tidak diketahui")
            return Source(Entry(path, size, time)) { resolver.openInputStream(uri) ?: throw IOException("$path tidak bisa dibuka") }
        }
        if (!item.isFolder) {
            // Waktu ubah dipakai agar lanjutan transfer tidak tertukar antar versi file.
            val time = runCatching {
                resolver.query(item.uri, null, null, null, null)?.use { c ->
                    val i = c.getColumnIndex("last_modified")
                    if (i >= 0 && c.moveToFirst()) c.getLong(i) * 1_000_000 else 0L
                } ?: 0L
            }.getOrDefault(0L)
            return listOf(source(portableName(item.name), item.uri, item.size, time))
        }
        val out = mutableListOf<Source>()
        fun walk(dir: DocumentFile, prefix: String) {
            for (child in dir.listFiles()) {
                val path = "$prefix/${portableName(child.name ?: "file")}"
                if (child.isDirectory) walk(child, path) else out += source(path, child.uri, child.length(), child.lastModified() * 1_000_000)
            }
        }
        walk(DocumentFile.fromTreeUri(context, item.uri) ?: throw IOException("folder tidak bisa dibuka"), portableName(item.name))
        return out
    }

    override fun onCleared() { stopReceiving(); cancel() }
}
