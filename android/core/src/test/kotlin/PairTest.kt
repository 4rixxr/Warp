import com.findxstd.warp.core.*
import org.junit.Assert.*
import org.junit.Test

class PairTest {
    private val link = "warp://pair?v=1&c=AEBA-GBAF-A2DS-SCJL&p=47800&h=192.168.1.5,10.0.0.2"

    @Test fun roundtrip() {
        assertEquals(link, makeLink(listOf("192.168.1.5", "8.8.8.8", "10.0.0.2"), 47800, byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)))
        assertEquals(PairTarget("192.168.1.5:47800,10.0.0.2:47800", "AEBA-GBAF-A2DS-SCJL"), parseLink(link))
        assertEquals(listOf("a" to 47800, "b" to 5), parseTargets(" a , b:5,"))
    }
    @Test fun rejectsBadLinks() {
        for (bad in listOf("https://x", link.replace("v=1", "v=2"), link.replace("10.0.0.2", "8.8.8.8"), link.replace("10.0.0.2", "evil.com"),
            link.replace("47800", "0"), link.replace("47800", "99999"), link.replace("AEBA", "0000"), "$link&h=10.0.0.3", "warp://pair?v=1"))
            assertNull(parseLink(bad))
        assertTrue(isLocalAddress("172.20.10.1") && !isLocalAddress("172.32.0.1") && !isLocalAddress("010.0.0.1"))
    }
}
