// Saluran terenkripsi "WSE1". Acuan: core/SECURITY.md.
import CryptoKit
import Foundation

public let warpPort: UInt16 = 47800
private let alphabet = Array("ABCDEFGHJKLMNPQRSTUVWXYZ23456789")
private let maxPlain = 1024 * 1024
private let tagSize = 16

public func randomData(_ count: Int) -> Data {
    var generator = SystemRandomNumberGenerator() // acak kriptografis di platform Apple
    return Data((0..<count).map { _ in UInt8.random(in: .min ... .max, using: &generator) })
}

public func formatCode(_ secret: Data) -> String {
    precondition(secret.count == 10)
    var bits = secret.flatMap { byte in (0..<8).reversed().map { (byte >> $0) & 1 } }
    var out = ""
    for i in 0..<16 {
        let value = bits.prefix(5).reduce(0) { $0 << 1 | Int($1) }
        bits.removeFirst(5)
        if i > 0 && i % 4 == 0 { out += "-" }
        out.append(alphabet[value])
    }
    return out
}

public func parseCode(_ text: String) -> Data? {
    let clean = text.uppercased().filter { !$0.isWhitespace && $0 != "-" }
    guard clean.count == 16 else { return nil }
    var out = Data(), buffer = 0, filled = 0
    for c in clean {
        guard let v = alphabet.firstIndex(of: c) else { return nil }
        buffer = (buffer << 5 | v) & 0xFFFF; filled += 5
        if filled >= 8 { filled -= 8; out.append(UInt8((buffer >> filled) & 0xFF)) }
    }
    return out
}

private func hmac(_ key: Data, _ message: Data) -> Data {
    Data(HMAC<SHA256>.authenticationCode(for: message, using: SymmetricKey(data: key)))
}
func deriveKeys(_ secret: Data, client: Data, server: Data) -> (Data, Data) {
    let prk = hmac(client + server, secret)
    return (hmac(prk, Data("warp c2s".utf8) + Data([1])), hmac(prk, Data("warp s2c".utf8) + Data([1])))
}

struct Direction {
    let key: SymmetricKey
    var counter: UInt64 = 0
    init(_ key: Data) { self.key = SymmetricKey(data: key) }
    private func nonce() throws -> AES.GCM.Nonce { try AES.GCM.Nonce(data: Data(count: 4) + counter.bigEndianData) }
    mutating func seal(_ plain: Data, aad: Data) throws -> Data {
        let box = try AES.GCM.seal(plain, using: key, nonce: nonce(), authenticating: aad)
        counter += 1
        return Data(box.ciphertext) + Data(box.tag)
    }
    mutating func open(_ sealed: Data, aad: Data) throws -> Data {
        let box = try AES.GCM.SealedBox(nonce: nonce(), ciphertext: sealed.dropLast(tagSize), tag: sealed.suffix(tagSize))
        let plain = try AES.GCM.open(box, using: key, authenticating: aad)
        counter += 1
        return plain
    }
}

/// Dipakai dari satu thread saja.
public final class SecureStream: ByteStream {
    private let raw: ByteStream
    private var sender: Direction
    private var receiver: Direction
    private var buffer = Data()
    private var position = 0

    private init(raw: ByteStream, send: Data, receive: Data) { self.raw = raw; sender = Direction(send); receiver = Direction(receive) }

    private func sendRecord(_ plain: Data) throws {
        let length = UInt32(plain.count + tagSize).bigEndianData
        try raw.write(length + sender.seal(plain, aad: length))
    }
    private func readRecord() throws -> Data {
        let length = Data(try raw.read(exactly: 4))
        let n = Int(try integer(length, as: UInt32.self))
        guard n >= tagSize, n <= maxPlain + tagSize else { throw WarpError.protocolViolation("ukuran rekaman tidak valid") }
        let sealed = Data(try raw.read(exactly: n))
        do { return try receiver.open(sealed, aad: length) }
        catch { throw WarpError.protocolViolation("kode salah atau data diubah") }
    }

    public func write(_ data: Data) throws {
        var start = data.startIndex
        while start < data.endIndex {
            let end = data.index(start, offsetBy: maxPlain, limitedBy: data.endIndex) ?? data.endIndex
            try sendRecord(Data(data[start..<end]))
            start = end
        }
    }
    public func read(exactly count: Int) throws -> Data {
        var out = Data(capacity: count)
        while out.count < count {
            if position == buffer.count { buffer = try readRecord(); position = 0 }
            let n = min(count - out.count, buffer.count - position)
            out.append(buffer.subdata(in: position..<position + n))
            position += n
        }
        return out
    }

    private static func open(_ raw: ByteStream, secret: Data, client: Bool) throws -> SecureStream {
        let magic = Data("WSE1".utf8), mine = randomData(32)
        let clientNonce: Data, serverNonce: Data
        if client {
            try raw.write(magic + mine)
            clientNonce = mine; serverNonce = Data(try raw.read(exactly: 32))
        } else {
            guard Data(try raw.read(exactly: 4)) == magic else { throw WarpError.protocolViolation("bukan koneksi Warp") }
            clientNonce = Data(try raw.read(exactly: 32)); serverNonce = mine
            try raw.write(mine)
        }
        let (c2s, s2c) = deriveKeys(secret, client: clientNonce, server: serverNonce)
        let stream = SecureStream(raw: raw, send: client ? c2s : s2c, receive: client ? s2c : c2s)
        func expect(_ word: String) throws {
            guard (try? stream.readRecord()) == Data(word.utf8) else { throw WarpError.protocolViolation("kode pairing salah") }
        }
        if client { try stream.sendRecord(Data("client".utf8)); try expect("server") }
        else { try expect("client"); try stream.sendRecord(Data("server".utf8)) }
        return stream
    }
    public static func connect(_ raw: ByteStream, secret: Data) throws -> SecureStream { try open(raw, secret: secret, client: true) }
    public static func accept(_ raw: ByteStream, secret: Data) throws -> SecureStream { try open(raw, secret: secret, client: false) }
}
