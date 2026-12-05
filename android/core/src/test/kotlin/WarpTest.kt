import com.findxstd.warp.core.*
import org.junit.Assert.*
import org.junit.Test
import java.io.*
import java.net.*
import java.nio.file.Files
import kotlin.concurrent.thread

class WarpTest {
    private fun dir() = Files.createTempDirectory("warp").toFile()
    private fun source(path: String, data: ByteArray, mtime: Long = 1) = Source(Entry(path, data.size.toLong(), mtime)) { data.inputStream() }
    private val data = ByteArray(900_000) { (it % 251).toByte() }

    private fun transfer(files: List<Source>, destination: File, accept: Boolean = true): Pair<Throwable?, Throwable?> {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            var received: Throwable? = null
            val t = thread { received = runCatching { server.accept().use { receive(it.getInputStream(), it.getOutputStream(), destination, "p", approve = { _ -> accept }) } }.exceptionOrNull() }
            val sent = runCatching { Socket(server.inetAddress, server.localPort).use { send(it.getInputStream(), it.getOutputStream(), files) } }.exceptionOrNull()
            t.join()
            return sent to received
        }
    }

    @Test fun wireFormatMatchesRust() {
        val gold = "010000002757415250000100000001000b616c62756d2f612e747874000000000000000317979cfe362a00000400000008000000000000000006000000036162630700000020ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad0b00000000"
        val replies = byteArrayOf(2,0,0,0,0, 5,0,0,0,8,0,0,0,0,0,0,0,0, 8,0,0,0,0)
        val written = ByteArrayOutputStream()
        send(replies.inputStream(), written, listOf(source("album/a.txt", "abc".toByteArray(), 1_700_000_000_000_000_000)))
        assertEquals(gold, written.toByteArray().joinToString("") { "%02x".format(it) })
    }
    @Test fun roundTripNeverOverwrites() {
        val d = dir()
        repeat(2) { val (a, b) = transfer(listOf(source("x/besar.bin", data)), d); assertNull(a); assertNull(b) }
        assertArrayEquals(data, File(d, "x/besar.bin").readBytes())
        assertArrayEquals(data, File(d, "x/besar (1).bin").readBytes())
    }
    @Test fun rejectWritesNothing() {
        val d = dir(); val (a, _) = transfer(listOf(source("a", data)), d, accept = false)
        assertTrue(a is WarpException.Rejected); assertEquals(0, d.list()!!.size)
    }
    @Test fun unsafePaths() {
        for (p in listOf("../x", "a/../../x", "/etc/passwd", "C:/x", "a\\b", "CON", "nul.txt", "COM1", "a.", "x:stream", "", "a//b", ".warp-partial/x"))
            assertThrows(p, WarpException.UnsafePath::class.java) { safeRelative(p) }
        for (p in listOf("foto.jpg", "album/sub/lagu (1).mp3", "común.txt", "console.log")) safeRelative(p)
    }
}
