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
    var link by mutableStateOf<String?>(null); private set
    val discovery = Discovery(app).also { it.start() }
    var selected by mutableStateOf<Device?>(null)
    private var secretBytes: ByteArray? = null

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
        secretBytes?.let { link = makeLink(addresses.map { a -> a.substringBefore(' ') }, WARP_PORT, it) }
    }

    fun scanned(text: String): PairTarget? = parseLink(text).also { if (it == null) message = "QR itu bukan kode pairing Warp." }

    fun startReceiving() {
        if (server != null) return
        val listener = try {
            ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(WARP_PORT)) }
        } catch (e: IOException) { message = "Port $WARP_PORT tidak bisa dibuka: ${e.message}"; return }
        server = listener
        val secret = randomBytes(10)
        code = formatCode(secret)
        secretBytes = secret
        message = null
        refreshAddresses()
        discovery.advertise()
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
    fun stopReceiving() { discovery.withdraw(); runCatching { server?.close() }; server = null; code = null; link = null; secretBytes = null; answer(false) }
    fun cancel() { control?.cancel(); val all = (listOfNotNull(socket) + synchronized(sockets) { sockets.toList() }); Thread { all.forEach { runCatching { it.close() } } }.start() }

    data class Target(val id: String, val name: String, val address: String, val code: String)
    class TargetState(val done: Long = 0, val total: Long = 0, val speed: Long = 0, val message: String? = null)

    val targets = androidx.compose.runtime.mutableStateListOf<Target>()
    val states = androidx.compose.runtime.mutableStateMapOf<String, TargetState>()
    var benchmarkResult by mutableStateOf<String?>(null); private set
    private val sending = java.util.concurrent.atomic.AtomicInteger(0)
    private val sockets = java.util.Collections.synchronizedList(mutableListOf<Socket>())

    fun addTarget(name: String, address: String, code: String = "") {
        val old = targets.indexOfFirst { it.id == address }
        val target = Target(address, name, address, code.ifEmpty { targets.getOrNull(old)?.code ?: "" })
        if (old >= 0) targets[old] = target else if (targets.size < 8) targets.add(target) else message = "Maksimal 8 perangkat."
    }
    fun setCode(id: String, code: String) { val i = targets.indexOfFirst { it.id == id }; if (i >= 0) targets[i] = targets[i].copy(code = code.uppercase()) }
    fun removeTarget(id: String) { targets.removeAll { it.id == id }; states.remove(id) }

    /** Kirim ke beberapa penerima sekaligus; tiap penerima punya koneksi terenkripsi dan kode sendiri. */
    fun sendMany(chosen: List<Target>, items: List<Picked>) {
        if (chosen.isEmpty() || chosen.any { parseCode(it.code) == null }) { message = "Kode harus 16 karakter seperti di layar penerima."; return }
        if (!claim()) { message = "Masih ada transfer berjalan."; return }
        val context = getApplication<Application>()
        val current = TransferControl()
        control = current; busy = true; done = 0; total = 0; speed = 0; message = null; benchmarkResult = null
        states.clear(); sending.set(chosen.size)
        for (target in chosen) Thread {
            val result = runCatching { deliver(target, current) { context -> items.flatMap { sources(context, it) } } }
            finishTarget(target.id, result, current)
        }.start()
    }

    /** Uji kecepatan: kirim file uji 32 MiB. Penerima tetap harus menyetujuinya. */
    fun benchmark(target: Target) {
        if (parseCode(target.code) == null) { message = "Kode harus 16 karakter seperti di layar penerima."; return }
        if (!claim()) { message = "Masih ada transfer berjalan."; return }
        val current = TransferControl()
        control = current; busy = true; message = null; benchmarkResult = null; states.clear(); sending.set(1)
        Thread {
            val file = File(getApplication<Application>().cacheDir, "warp-benchmark.bin")
            val result = runCatching {
                val bytes = 32L * 1024 * 1024
                var x = java.security.SecureRandom().nextLong() or 1L
                file.outputStream().buffered().use { out ->
                    val block = ByteArray(1024 * 1024)
                    repeat((bytes / block.size).toInt()) {
                        for (i in block.indices) { x = x xor (x shl 13); x = x xor (x ushr 7); x = x xor (x shl 17); block[i] = x.toByte() }
                        out.write(block)
                    }
                }
                var t0 = 0L; var done0 = 0L
                deliver(target, current, onProgress = { d -> if (t0 == 0L) { t0 = System.nanoTime(); done0 = d } }) {
                    listOf(Source(Entry("warp-benchmark.bin", bytes, 0)) { file.inputStream() })
                }
                val seconds = maxOf((System.nanoTime() - t0) / 1e9, 0.001)
                val mbps = (bytes - done0) * 8 / seconds / 1e6
                ui { benchmarkResult = "%.1f Mbit/s (%.1f MB/s), %.1f s".format(mbps, mbps / 8, seconds) }
            }
            file.delete()
            finishTarget(target.id, result, current)
        }.start()
    }

    private fun deliver(target: Target, current: TransferControl, onProgress: (Long) -> Unit = {}, load: (Context) -> List<Source>) {
        val context = getApplication<Application>()
        val secret = parseCode(target.code) ?: throw WarpException.Protocol("kode pairing tidak valid")
        val files = load(context)
        connectAny(parseTargets(target.address)).use { s ->
            sockets.add(s)
            try {
                s.soTimeout = 60_000
                val channel = SecureChannel.connect(s.getInputStream(), s.getOutputStream(), secret)
                val total = files.sumOf { it.entry.size }
                var lastTime = System.nanoTime(); var lastDone = 0L
                send(channel.input, channel.output, files, current, { d, t ->
                    onProgress(d)
                    val now = System.nanoTime()
                    if (d == t || now - lastTime >= 250_000_000) {
                        val rate = if (now > lastTime) ((d - lastDone) * 1e9 / (now - lastTime)).toLong() else 0L
                        lastTime = now; lastDone = d
                        ui { states[target.id] = TargetState(d, t, rate) }
                    }
                })
            } finally { sockets.remove(s) }
        }
    }

    private fun finishTarget(id: String, result: Result<Unit>, current: TransferControl) {
        val text = result.fold({ "Terkirim dan terverifikasi." }, { explain(it) })
        ui { states[id] = TargetState(message = text) }
        if (sending.decrementAndGet() == 0) { control = null; release(); ui { busy = false } }
    }

    private fun connectAny(targets: List<Pair<String, Int>>): Socket {
        var last: IOException = IOException("alamat penerima kosong")
        for ((host, port) in targets) {
            val s = Socket()
            try { s.connect(InetSocketAddress(host, port), 10_000); return s }
            catch (e: IOException) { s.close(); last = e }
        }
        throw last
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

    override fun onCleared() { stopReceiving(); discovery.stop(); cancel() }
}
