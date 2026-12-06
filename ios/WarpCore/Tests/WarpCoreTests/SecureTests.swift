import XCTest
@testable import WarpCore

final class SecureTests: XCTestCase {
    private let secret = Data([1, 2, 3, 4, 5, 6, 7, 8, 9, 10])
    private func hex(_ d: Data) -> String { d.map { String(format: "%02x", $0) }.joined() }

    /// Nilai acuan dari implementasi Rust, sama dengan tes Kotlin.
    func testMatchesRustAndKotlin() throws {
        XCTAssertEqual(formatCode(secret), "AEBA-GBAF-A2DS-SCJL")
        XCTAssertEqual(parseCode("aeba gbaf-a2ds-scjl"), secret)
        let (a, b) = deriveKeys(secret, client: Data(repeating: 0x11, count: 32), server: Data(repeating: 0x22, count: 32))
        XCTAssertEqual(hex(a), "677b706b8fcc12bc1ec13b6421e45ead82b4509e8de19ba48165bf3780bc4812")
        XCTAssertEqual(hex(b), "d4858679f78d4a07acd919cdde18ae9fe081c137174b0e7e5bfe768152ff3517")
        var direction = Direction(a)
        XCTAssertEqual(hex(try direction.seal(Data("client".utf8), aad: Data([0, 0, 0, 22]))), "493298d12d6ecf922e6c4ef5691e1ee41ed131f5fa56")
    }

    func testEncryptedTransferOverTCP() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        let out = root.appendingPathComponent("out")
        try FileManager.default.createDirectory(at: out, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: root) }
        let file = root.appendingPathComponent("f.bin")
        let content = Data((0..<2_500_000).map { UInt8($0 % 251) })
        try content.write(to: file)
        let listener = try TCPListener(port: 47911)
        let done = expectation(description: "penerima")
        let secret = self.secret
        DispatchQueue.global().async {
            defer { done.fulfill() }
            do {
                guard let socket = listener.accept() else { return }
                let stream = try SecureStream.accept(socket, secret: secret)
                _ = try receive(stream, into: out, peer: "paired", approve: { _ in true })
            } catch { XCTFail("\(error)") }
        }
        let socket = try TCPSocket.connect(host: "127.0.0.1", port: 47911)
        try send(try SecureStream.connect(socket, secret: secret), files: try collect([file]))
        wait(for: [done], timeout: 30)
        XCTAssertEqual(try Data(contentsOf: out.appendingPathComponent("f.bin")), content)
    }
}
