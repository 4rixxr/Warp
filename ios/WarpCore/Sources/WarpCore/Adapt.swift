// Ukuran potongan adaptif; sama dengan core/src/adapt.rs.
import Foundation

public let minChunk = 64 * 1024
public let maxChunk = 2 * 1024 * 1024

public struct Chunker {
    public private(set) var size = chunkSize
    public init() {}
    public mutating func observe(bytes: Int, tookNanos: UInt64) {
        guard bytes >= size else { return }
        if tookNanos < 8_000_000 { size = min(size * 2, maxChunk) }
        else if tookNanos > 250_000_000 { size = max(size / 2, minChunk) }
    }
}
