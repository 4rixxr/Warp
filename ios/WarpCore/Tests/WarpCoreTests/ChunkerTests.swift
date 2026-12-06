import XCTest
@testable import WarpCore

final class ChunkerTests: XCTestCase {
    func testGrowsShrinksAndStaysInBounds() {
        var c = Chunker()
        for _ in 0..<20 { c.observe(bytes: c.size, tookNanos: 1_000_000) }
        XCTAssertEqual(c.size, maxChunk)
        for _ in 0..<20 { c.observe(bytes: c.size, tookNanos: 600_000_000) }
        XCTAssertEqual(c.size, minChunk)
        c.observe(bytes: c.size, tookNanos: 50_000_000); XCTAssertEqual(c.size, minChunk)
        c.observe(bytes: 10, tookNanos: 1_000_000); XCTAssertEqual(c.size, minChunk)
    }
}
