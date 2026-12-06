// Protokol Transfer Warp v1. Acuan: core/PROTOCOL.md dan core/src/lib.rs.
// WAJIB dibungkus TLS + autentikasi sebelum dipakai di jaringan.
package com.findxstd.warp.core

import java.io.*
import java.nio.ByteBuffer
import java.nio.file.*
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

sealed class WarpException(message: String) : IOException(message) {
    class Protocol(m: String) : WarpException(m)
    class UnsafePath(path: String) : WarpException("jalur tidak aman: $path")
    class Rejected : WarpException("ditolak penerima")
    class Cancelled : WarpException("dibatalkan")
    class Integrity(path: String) : WarpException("verifikasi gagal: $path")
}

data class Entry(val path: String, val size: Long, val mtime: Long)
/** `open` membuka aliran baru dari awal file; di Android berasal dari content Uri. */
class Source(val entry: Entry, val open: () -> InputStream)

class TransferControl {
    @Volatile private var state = 0
    val cancelled get() = state == 2
    @Synchronized fun pause() { if (state == 0) state = 1 }
    @Synchronized fun resume() { if (state == 1) state = 0 }
    @Synchronized fun cancel() { state = 2 }
    internal fun gate(idle: () -> Unit): Boolean {
        var last = System.nanoTime()
        while (state == 1) {
            Thread.sleep(50)
            if (System.nanoTime() - last >= 5_000_000_000L) { idle(); last = System.nanoTime() }
        }
        return state != 2
    }
}

private const val OFFER = 1; private const val ACCEPT = 2; private const val REJECT = 3; private const val BEGIN = 4
private const val RESUME = 5; private const val DATA = 6; private const val END = 7; private const val OK = 8
private const val BAD = 9; private const val CANCEL = 10; private const val DONE = 11; private const val PING = 12
private const val VERSION = 1
private const val CHUNK = 256 * 1024
const val MIN_CHUNK = 64 * 1024
const val MAX_CHUNK = 2 * 1024 * 1024

/** Ukuran potongan adaptif; sama dengan core/src/adapt.rs. Penulisan cepat: perbesar, lambat: perkecil. */
class Chunker {
    var size = CHUNK; private set
    fun observe(bytes: Int, tookNanos: Long) {
        if (bytes < size) return
        if (tookNanos < 8_000_000L) size = minOf(size * 2, MAX_CHUNK)
        else if (tookNanos > 250_000_000L) size = maxOf(size / 2, MIN_CHUNK)
    }
}
private const val MAX_FRAME = 8 * 1024 * 1024
private const val MAX_FILES = 50_000
private const val PARTIAL_DIR = ".warp-partial"
private val MAGIC = "WARP".toByteArray()
private val EMPTY = ByteArray(0)

private fun sha() = MessageDigest.getInstance("SHA-256")
private fun long(v: Long) = ByteBuffer.allocate(8).putLong(v).array()
private fun number(b: ByteArray): Long {
    if (b.size != 8) throw WarpException.Protocol("angka tidak valid")
    return ByteBuffer.wrap(b).long
}

private fun writeFrame(out: OutputStream, type: Int, body: ByteArray = EMPTY, length: Int = body.size) {
    out.write(ByteBuffer.allocate(5).put(type.toByte()).putInt(length).array())
    out.write(body, 0, length)
    out.flush()
}
private class Frame(val type: Int, val body: ByteArray)
private fun readFrame(input: DataInputStream): Frame {
    val type = input.readUnsignedByte()
    val length = input.readInt()
    if (length < 0 || length > MAX_FRAME) throw WarpException.Protocol("frame terlalu besar")
    return Frame(type, ByteArray(length).also { input.readFully(it) })
}

/** Aturan sama dengan Windows dan iOS. */
fun safeRelative(path: String): List<String> {
    fun bad(): Nothing = throw WarpException.UnsafePath(path)
    if (path.isEmpty() || path.toByteArray().size > 1024) bad()
    val parts = path.split('/')
    parts.forEachIndexed { index, part ->
        if (part.isEmpty() || part == "." || part == ".." || part.toByteArray().size > 240 || part.endsWith('.') || part.endsWith(' ') ||
            part.any { it.isISOControl() || it in "\\:<>\"|?*" }) bad()
        val stem = part.substringBefore('.').trimEnd().uppercase()
        val numbered = stem.length == 4 && (stem.startsWith("COM") || stem.startsWith("LPT")) && stem[3] in "123456789¹²³"
        if (numbered || stem in setOf("CON", "PRN", "AUX", "NUL", "CONIN$", "CONOUT$")) bad()
        if (index == 0 && part.equals(PARTIAL_DIR, ignoreCase = true)) bad()
    }
    return parts
}

private fun encodeOffer(files: List<Source>): ByteArray {
    val bytes = ByteArrayOutputStream()
    val d = DataOutputStream(bytes)
    d.write(MAGIC); d.writeShort(VERSION); d.writeInt(files.size)
    for (f in files) {
        safeRelative(f.entry.path)
        val p = f.entry.path.toByteArray()
        d.writeShort(p.size); d.write(p); d.writeLong(f.entry.size); d.writeLong(f.entry.mtime)
    }
    if (files.size > MAX_FILES || bytes.size() > MAX_FRAME) throw WarpException.Protocol("daftar file terlalu besar")
    return bytes.toByteArray()
}

private fun decodeOffer(body: ByteArray): List<Entry> {
    val d = DataInputStream(ByteArrayInputStream(body))
    try {
        if (!ByteArray(4).also { d.readFully(it) }.contentEquals(MAGIC)) throw WarpException.Protocol("bukan protokol Warp")
        if (d.readUnsignedShort() != VERSION) throw WarpException.Protocol("versi protokol berbeda")
        val count = d.readInt()
        if (count < 0 || count > MAX_FILES) throw WarpException.Protocol("terlalu banyak file")
        var total = 0L
        val entries = List(count) {
            val raw = ByteArray(d.readUnsignedShort()).also { d.readFully(it) }
            val path = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(raw)).toString()
            safeRelative(path)
            val size = d.readLong(); val mtime = d.readLong()
            // Nilai u64 di atas Long.MAX_VALUE terbaca negatif dan ditolak.
            if (size < 0 || size > Long.MAX_VALUE - total) throw WarpException.Protocol("ukuran tidak valid")
            total += size
            Entry(path, size, mtime)
        }
        if (d.read() != -1) throw WarpException.Protocol("offer berlebih")
        return entries
    } catch (e: EOFException) { throw WarpException.Protocol("offer terpotong") }
    catch (e: java.nio.charset.CharacterCodingException) { throw WarpException.Protocol("jalur bukan UTF-8") }
}

fun send(input: InputStream, out: OutputStream, files: List<Source>, control: TransferControl = TransferControl(),
         progress: (Long, Long) -> Unit = { _, _ -> }) {
    val reply = DataInputStream(input)
    writeFrame(out, OFFER, encodeOffer(files))
    when (readFrame(reply).type) { ACCEPT -> {}; REJECT -> throw WarpException.Rejected(); else -> throw WarpException.Protocol("balasan tak terduga") }
    val total = files.sumOf { it.entry.size }
    var done = 0L
    val buffer = ByteArray(MAX_CHUNK)
    val chunker = Chunker()
    files.forEachIndexed { index, source ->
        writeFrame(out, BEGIN, long(index.toLong()))
        val resume = readFrame(reply)
        if (resume.type == CANCEL) throw WarpException.Cancelled()
        if (resume.type != RESUME) throw WarpException.Protocol("balasan tak terduga")
        val offset = number(resume.body)
        val size = source.entry.size
        if (offset < 0 || offset > size) throw WarpException.Protocol("offset tidak valid")
        val hash = sha()
        source.open().use { stream ->
            val file = DataInputStream(stream)
            var position = 0L
            while (position < size) {
                if (!control.gate { writeFrame(out, PING) }) { runCatching { writeFrame(out, CANCEL) }; throw WarpException.Cancelled() }
                val limit = if (position < offset) offset else size
                val want = minOf(limit - position, chunker.size.toLong()).toInt()
                file.readFully(buffer, 0, want)
                hash.update(buffer, 0, want)
                if (position >= offset) { val t0 = System.nanoTime(); writeFrame(out, DATA, buffer, want); chunker.observe(want, System.nanoTime() - t0) }
                position += want; done += want; progress(done, total)
            }
        }
        writeFrame(out, END, hash.digest())
        when (readFrame(reply).type) {
            OK -> {}
            BAD -> throw WarpException.Integrity(source.entry.path)
            CANCEL -> throw WarpException.Cancelled()
            else -> throw WarpException.Protocol("balasan tak terduga")
        }
    }
    writeFrame(out, DONE)
}

private val activePartials: MutableSet<String> = ConcurrentHashMap.newKeySet()

private fun makeDirectories(root: Path, parts: List<String>): Path {
    var current = root
    for (part in parts) {
        current = current.resolve(part)
        if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS)) Files.createDirectory(current)
        else if (!Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) throw WarpException.UnsafePath(current.toString())
    }
    return current
}

/** Nama dipesan dengan createFile agar tidak pernah menimpa file lain. */
private fun publish(partial: Path, directory: Path, name: String): File {
    val dot = name.lastIndexOf('.')
    val stem = if (dot > 0) name.substring(0, dot) else name
    val extension = if (dot > 0) name.substring(dot) else ""
    for (i in 0 until 10_000) {
        val target = directory.resolve(if (i == 0) name else "$stem ($i)$extension")
        try { Files.createFile(target) } catch (e: FileAlreadyExistsException) { continue }
        try { Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING) }
        catch (e: IOException) { Files.deleteIfExists(target); throw e }
        return target.toFile()
    }
    throw WarpException.Protocol("tidak bisa mencari nama bebas")
}

/** `approve` WAJIB mengembalikan true sebelum apa pun ditulis. `peer` harus identitas terautentikasi. */
fun receive(input: InputStream, out: OutputStream, destination: File, peer: String, control: TransferControl = TransferControl(),
            approve: (List<Entry>) -> Boolean, progress: (Long, Long) -> Unit = { _, _ -> }): List<File> {
    val reader = DataInputStream(input)
    val first = readFrame(reader)
    if (first.type != OFFER) throw WarpException.Protocol("offer diharapkan")
    val entries = decodeOffer(first.body)
    if (!approve(entries)) { writeFrame(out, REJECT); throw WarpException.Rejected() }
    val root = destination.toPath()
    val partialDirectory = makeDirectories(root, listOf(PARTIAL_DIR))
    writeFrame(out, ACCEPT)
    val total = entries.sumOf { it.size }
    var done = 0L
    val saved = mutableListOf<File>()
    entries.forEachIndexed { index, entry ->
        val begin = readFrame(reader)
        if (begin.type == CANCEL) throw WarpException.Cancelled()
        if (begin.type != BEGIN || number(begin.body) != index.toLong()) throw WarpException.Protocol("urutan file salah")
        val parts = safeRelative(entry.path)
        val key = sha()
        for (field in listOf(peer.toByteArray(), entry.path.toByteArray(), long(entry.size), long(entry.mtime))) {
            key.update(long(field.size.toLong())); key.update(field)
        }
        val partial = partialDirectory.resolve(key.digest().take(16).joinToString("") { "%02x".format(it) } + ".part")
        if (!activePartials.add(partial.toString())) throw WarpException.Protocol("file ini sedang diterima")
        try {
            if (Files.exists(partial, LinkOption.NOFOLLOW_LINKS) && !Files.isRegularFile(partial, LinkOption.NOFOLLOW_LINKS))
                throw WarpException.UnsafePath(partial.toString())
            var verified = false
            RandomAccessFile(partial.toFile(), "rw").use { file ->
                var have = file.length()
                if (have > entry.size) { file.setLength(0); have = 0 }
                val hash = sha()
                val buffer = ByteArray(CHUNK)
                var left = have
                while (left > 0) {
                    val n = minOf(left, CHUNK.toLong()).toInt()
                    file.readFully(buffer, 0, n); hash.update(buffer, 0, n); left -= n
                }
                file.seek(have)
                writeFrame(out, RESUME, long(have))
                done += have; progress(done, total)
                while (true) {
                    if (!control.gate {}) { runCatching { writeFrame(out, CANCEL) }; throw WarpException.Cancelled() }
                    val frame = readFrame(reader)
                    if (frame.type == DATA) {
                        if (frame.body.size > entry.size - have) throw WarpException.Protocol("data melebihi ukuran")
                        file.write(frame.body); hash.update(frame.body)
                        have += frame.body.size; done += frame.body.size; progress(done, total)
                    } else if (frame.type == END) {
                        verified = have == entry.size && frame.body.contentEquals(hash.digest())
                        break
                    } else if (frame.type == CANCEL) throw WarpException.Cancelled()
                    else if (frame.type != PING || frame.body.isNotEmpty()) throw WarpException.Protocol("frame tak terduga")
                }
                if (verified) file.fd.sync()
            }
            if (!verified) { Files.delete(partial); writeFrame(out, BAD); throw WarpException.Integrity(entry.path) }
            saved += publish(partial, makeDirectories(root, parts.dropLast(1)), parts.last())
            writeFrame(out, OK)
        } finally { activePartials.remove(partial.toString()) }
    }
    if (readFrame(reader).type != DONE) throw WarpException.Protocol("penutup diharapkan")
    return saved
}
