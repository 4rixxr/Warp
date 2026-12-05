import XCTest
@testable import WarpCore

/// Pipa dua arah di memori untuk menguji pengirim dan penerima tanpa jaringan.
final class Pipe1: @unchecked Sendable {
    private let condition = NSCondition()
    private var buffer = Data()
    private var closed = false
    func push(_ d: Data) { condition.lock(); buffer += d; condition.broadcast(); condition.unlock() }
    func close() { condition.lock(); closed = true; condition.broadcast(); condition.unlock() }
    func pull(_ n: Int) throws -> Data {
        condition.lock(); defer { condition.unlock() }
        while buffer.count < n { if closed { throw WarpError.closed }; condition.wait() }
        let out = Data(buffer.prefix(n)); buffer = Data(buffer.dropFirst(n)); return out
    }
}
struct Duplex: ByteStream {
    let input: Pipe1, output: Pipe1
    func read(exactly count: Int) throws -> Data { try input.pull(count) }
    func write(_ data: Data) throws { output.push(data) }
}
final class Scripted: ByteStream {
    var replies: Data; var written = Data()
    init(_ r: Data) { replies = r }
    func read(exactly n: Int) throws -> Data {
        guard replies.count >= n else { throw WarpError.closed }
        let out = Data(replies.prefix(n)); replies = Data(replies.dropFirst(n)); return out
    }
    func write(_ d: Data) throws { written += d }
}

final class WarpCoreTests: XCTestCase {
    var root: URL!
    override func setUpWithError() throws {
        root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        for n in ["src", "dst"] { try FileManager.default.createDirectory(at: root.appendingPathComponent(n), withIntermediateDirectories: true) }
    }
    override func tearDownWithError() throws { try FileManager.default.removeItem(at: root) }

    /// Byte ini direkam dari mesin Rust (Windows): bukti kedua implementasi satu protokol.
    func testWireFormatMatchesRust() throws {
        let gold = "010000002757415250000100000001000b616c62756d2f612e747874000000000000000317979cfe362a00000400000008000000000000000006000000036162630700000020ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad0b00000000"
        let file = root.appendingPathComponent("src/a.txt"); try Data("abc".utf8).write(to: file)
        let s = Scripted(Data([2,0,0,0,0, 5,0,0,0,8,0,0,0,0,0,0,0,0, 8,0,0,0,0]))
        try send(s, files: [Source(entry: Entry(path: "album/a.txt", size: 3, mtime: 1_700_000_000_000_000_000), url: file)])
        XCTAssertEqual(s.written.map { String(format: "%02x", $0) }.joined(), gold)
    }

    private func transfer(_ files: [Source], accept: Bool = true) -> (Error?, Result<[URL], Error>) {
        let a = Pipe1(), b = Pipe1(), done = expectation(description: "penerima")
        let destination = root.appendingPathComponent("dst")
        nonisolated(unsafe) var received: Result<[URL], Error> = .success([])
        DispatchQueue.global().async {
            received = Result { try receive(Duplex(input: a, output: b), into: destination, peer: "p", approve: { _ in accept }) }
            b.close(); done.fulfill()
        }
        var failure: Error?
        do { try send(Duplex(input: b, output: a), files: files) } catch { failure = error }
        a.close(); wait(for: [done], timeout: 20)
        return (failure, received)
    }

    func testRoundTripNeverOverwrites() throws {
        let file = root.appendingPathComponent("src/besar.bin")
        let content = Data((0..<900_000).map { UInt8($0 % 251) })
        try content.write(to: file)
        for _ in 0..<2 {
            let (failure, result) = transfer(try collect([file]))
            XCTAssertNil(failure); _ = try result.get()
        }
        XCTAssertEqual(try Data(contentsOf: root.appendingPathComponent("dst/besar.bin")), content)
        XCTAssertEqual(try Data(contentsOf: root.appendingPathComponent("dst/besar (1).bin")), content)
    }

    func testRejectWritesNothing() throws {
        let file = root.appendingPathComponent("src/x"); try Data([1]).write(to: file)
        let (failure, _) = transfer(try collect([file]), accept: false)
        XCTAssertEqual(failure as? WarpError, .rejected)
        XCTAssertEqual(try FileManager.default.contentsOfDirectory(atPath: root.appendingPathComponent("dst").path), [])
    }

    func testUnsafePaths() {
        for p in ["../x", "a/../../x", "/etc/passwd", "C:/x", "a\\b", "CON", "nul.txt", "COM1", "a.", "x:stream", "", "a//b", ".warp-partial/x"] {
            XCTAssertThrowsError(try safeRelative(p), p)
        }
        for p in ["foto.jpg", "album/sub/lagu (1).mp3", "común.txt", "console.log"] { XCTAssertNoThrow(try safeRelative(p), p) }
    }
}
