import com.findxstd.warp.core.*
import org.junit.Assert.assertEquals
import org.junit.Test

class ChunkerTest {
    @Test fun growsShrinksAndStaysInBounds() {
        val c = Chunker()
        repeat(20) { c.observe(c.size, 1_000_000) }; assertEquals(MAX_CHUNK, c.size)
        repeat(20) { c.observe(c.size, 600_000_000) }; assertEquals(MIN_CHUNK, c.size)
        c.observe(c.size, 50_000_000); assertEquals(MIN_CHUNK, c.size)
        c.observe(10, 1_000_000); assertEquals(MIN_CHUNK, c.size)
    }
}
