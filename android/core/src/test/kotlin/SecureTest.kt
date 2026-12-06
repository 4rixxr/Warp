import com.findxstd.warp.core.*
import org.junit.Assert.*
import org.junit.Test

class SecureTest {
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private val secret = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)

    /** Nilai acuan dari implementasi Rust. */
    @Test fun matchesRust() {
        assertEquals("AEBA-GBAF-A2DS-SCJL", formatCode(secret))
        assertArrayEquals(secret, parseCode("aeba gbaf-a2ds-scjl"))
        val (a, b) = deriveKeys(secret, ByteArray(32) { 0x11 }, ByteArray(32) { 0x22 })
        assertEquals("677b706b8fcc12bc1ec13b6421e45ead82b4509e8de19ba48165bf3780bc4812", hex(a))
        assertEquals("d4858679f78d4a07acd919cdde18ae9fe081c137174b0e7e5bfe768152ff3517", hex(b))
    }
    @Test fun names() {
        for (n in listOf("a:b?.jpg", "CON", "..", "x.", "foto/1")) safeRelative(portableName(n))
    }
}
