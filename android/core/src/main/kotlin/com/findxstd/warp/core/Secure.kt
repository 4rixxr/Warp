// Saluran terenkripsi "WSE1". Acuan: core/SECURITY.md.
package com.findxstd.warp.core

import java.io.*
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

const val WARP_PORT = 47800
private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
private const val MAX_PLAIN = 1024 * 1024
private const val TAG = 16

fun randomBytes(n: Int) = ByteArray(n).also { SecureRandom().nextBytes(it) }

fun formatCode(secret: ByteArray): String {
    require(secret.size == 10)
    var n = java.math.BigInteger(1, secret)
    val chars = CharArray(16)
    for (i in 15 downTo 0) { chars[i] = ALPHABET[n.toInt() and 31]; n = n.shiftRight(5) }
    return String(chars).chunked(4).joinToString("-")
}

fun parseCode(text: String): ByteArray? {
    val clean = text.filterNot { it.isWhitespace() || it == '-' }.uppercase()
    if (clean.length != 16) return null
    var n = java.math.BigInteger.ZERO
    for (c in clean) { val v = ALPHABET.indexOf(c); if (v < 0) return null; n = n.shiftLeft(5).or(v.toBigInteger()) }
    val raw = n.toByteArray()
    return ByteArray(10) { i -> val j = raw.size - 10 + i; if (j >= 0) raw[j] else 0 }
}

fun hmac(key: ByteArray, vararg parts: ByteArray): ByteArray =
    Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); parts.forEach { update(it) }; doFinal() }

fun deriveKeys(secret: ByteArray, client: ByteArray, server: ByteArray): Pair<ByteArray, ByteArray> {
    val prk = hmac(client + server, secret)
    return hmac(prk, "warp c2s".toByteArray(), byteArrayOf(1)) to hmac(prk, "warp s2c".toByteArray(), byteArrayOf(1))
}

private class Direction(key: ByteArray) {
    private val key = SecretKeySpec(key, "AES")
    private var counter = 0L
    fun run(mode: Int, length: ByteArray, data: ByteArray, size: Int): ByteArray {
        val nonce = ByteBuffer.allocate(12).putInt(0).putLong(counter).array()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(mode, key, GCMParameterSpec(TAG * 8, nonce))
        cipher.updateAAD(length)
        return cipher.doFinal(data, 0, size).also { counter++ }
    }
}

class SecureChannel private constructor(private val rawIn: DataInputStream, private val rawOut: OutputStream, sendKey: ByteArray, receiveKey: ByteArray) {
    private val sender = Direction(sendKey)
    private val receiver = Direction(receiveKey)

    private fun sendRecord(data: ByteArray, size: Int = data.size) {
        val length = ByteBuffer.allocate(4).putInt(size + TAG).array()
        val sealed = sender.run(Cipher.ENCRYPT_MODE, length, data, size)
        rawOut.write(length); rawOut.write(sealed); rawOut.flush()
    }
    private fun readRecord(): ByteArray {
        val length = ByteArray(4).also { rawIn.readFully(it) }
        val n = ByteBuffer.wrap(length).int
        if (n < TAG || n > MAX_PLAIN + TAG) throw WarpException.Protocol("ukuran rekaman tidak valid")
        val sealed = ByteArray(n).also { rawIn.readFully(it) }
        return try { receiver.run(Cipher.DECRYPT_MODE, length, sealed, n) }
        catch (e: java.security.GeneralSecurityException) { throw WarpException.Protocol("kode salah atau data diubah") }
    }

    val input: InputStream = object : InputStream() {
        private var buffer = ByteArray(0)
        private var position = 0
        override fun read(): Int { val one = ByteArray(1); return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 255 }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (position == buffer.size) { buffer = readRecord(); position = 0 }
            val n = minOf(len, buffer.size - position)
            buffer.copyInto(b, off, position, position + n); position += n
            return n
        }
    }
    val output: OutputStream = object : OutputStream() {
        private val pending = ByteArray(MAX_PLAIN)
        private var size = 0
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) {
            var done = 0
            while (done < len) {
                val n = minOf(len - done, MAX_PLAIN - size)
                b.copyInto(pending, size, off + done, off + done + n); size += n; done += n
                if (size == MAX_PLAIN) flush()
            }
        }
        override fun flush() { if (size > 0) { sendRecord(pending, size); size = 0 } }
    }

    companion object {
        private fun open(input: InputStream, output: OutputStream, secret: ByteArray, client: Boolean, random: ByteArray): SecureChannel {
            val raw = DataInputStream(input)
            val magic = "WSE1".toByteArray()
            val clientNonce: ByteArray
            val serverNonce: ByteArray
            if (client) {
                output.write(magic + random); output.flush()
                clientNonce = random; serverNonce = ByteArray(32).also { raw.readFully(it) }
            } else {
                if (!ByteArray(4).also { raw.readFully(it) }.contentEquals(magic)) throw WarpException.Protocol("bukan koneksi Warp")
                clientNonce = ByteArray(32).also { raw.readFully(it) }; serverNonce = random
                output.write(random); output.flush()
            }
            val (c2s, s2c) = deriveKeys(secret, clientNonce, serverNonce)
            val channel = SecureChannel(raw, output, if (client) c2s else s2c, if (client) s2c else c2s)
            fun expect(word: String) {
                val got = try { channel.readRecord() } catch (e: IOException) { throw WarpException.Protocol("kode pairing salah") }
                if (!got.contentEquals(word.toByteArray())) throw WarpException.Protocol("kode pairing salah")
            }
            if (client) { channel.sendRecord("client".toByteArray()); expect("server") }
            else { expect("client"); channel.sendRecord("server".toByteArray()) }
            return channel
        }
        fun connect(input: InputStream, output: OutputStream, secret: ByteArray, random: ByteArray = randomBytes(32)) = open(input, output, secret, true, random)
        fun accept(input: InputStream, output: OutputStream, secret: ByteArray, random: ByteArray = randomBytes(32)) = open(input, output, secret, false, random)
    }
}

/** Ubah nama dari penyedia file menjadi nama yang sah di semua platform. */
fun portableName(name: String): String {
    var s = name.map { if (it.isISOControl() || it in "/\\:<>\"|?*") '_' else it }.joinToString("").trimEnd('.', ' ')
    while (s.toByteArray().size > 200) s = s.drop(1)
    if (s.isEmpty() || s == "." || s == "..") s = "file"
    return if (runCatching { safeRelative(s) }.isSuccess) s else "_$s"
}
