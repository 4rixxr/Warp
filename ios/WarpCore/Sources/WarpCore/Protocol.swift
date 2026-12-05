// Protokol Transfer Warp v1. Acuan: core/PROTOCOL.md dan core/src/lib.rs.
import Foundation

public enum WarpError: Error, Equatable {
    case protocolViolation(String), unsafePath(String), rejected, cancelled, integrity(String), closed
}

/// Koneksi dua arah. WAJIB dibungkus TLS + autentikasi sebelum dipakai di jaringan.
public protocol ByteStream {
    func read(exactly count: Int) throws -> Data
    func write(_ data: Data) throws
}

public struct Entry: Equatable, Sendable {
    public let path: String
    public let size: UInt64
    public let mtime: UInt64
    public init(path: String, size: UInt64, mtime: UInt64) { self.path = path; self.size = size; self.mtime = mtime }
}
public struct Source: Sendable {
    public let entry: Entry
    public let url: URL
    public init(entry: Entry, url: URL) { self.entry = entry; self.url = url }
}

enum Frame: UInt8 { case offer = 1, accept, reject, begin, resume, data, end, ok, bad, cancel, done, ping }

let warpVersion: UInt16 = 1
let magic = Data("WARP".utf8)
let chunkSize = 256 * 1024
let maxFrame = 8 * 1024 * 1024
let maxFiles = 50_000

extension FixedWidthInteger {
    var bigEndianData: Data { withUnsafeBytes(of: bigEndian) { Data($0) } }
}
func integer<T: FixedWidthInteger>(_ data: Data, as _: T.Type = T.self) throws -> T {
    guard data.count == MemoryLayout<T>.size else { throw WarpError.protocolViolation("angka tidak valid") }
    return data.reduce(0) { ($0 << 8) | T($1) }
}

func writeFrame(_ s: ByteStream, _ type: Frame, _ payload: Data = Data()) throws {
    var out = Data([type.rawValue])
    out += UInt32(payload.count).bigEndianData
    out += payload
    try s.write(out)
}
func readFrame(_ s: ByteStream) throws -> (Frame, Data) {
    let header = Data(try s.read(exactly: 5))
    let length = Int(try integer(Data(header.suffix(4)), as: UInt32.self))
    guard length <= maxFrame else { throw WarpError.protocolViolation("frame terlalu besar") }
    guard let type = Frame(rawValue: header[0]) else { throw WarpError.protocolViolation("tipe frame asing") }
    return (type, length == 0 ? Data() : Data(try s.read(exactly: length)))
}

func encodeOffer(_ files: [Source]) throws -> Data {
    var d = magic
    d += warpVersion.bigEndianData
    d += UInt32(files.count).bigEndianData
    for f in files {
        let path = Data(f.entry.path.utf8)
        _ = try safeRelative(f.entry.path)
        d += UInt16(path.count).bigEndianData
        d += path
        d += f.entry.size.bigEndianData
        d += f.entry.mtime.bigEndianData
    }
    guard files.count <= maxFiles, d.count <= maxFrame else { throw WarpError.protocolViolation("daftar file terlalu besar") }
    return d
}

func decodeOffer(_ data: Data) throws -> [Entry] {
    var rest = Data(data)
    func take(_ n: Int) throws -> Data {
        guard rest.count >= n else { throw WarpError.protocolViolation("offer terpotong") }
        let head = Data(rest.prefix(n)); rest = Data(rest.dropFirst(n)); return head
    }
    guard try take(4) == magic else { throw WarpError.protocolViolation("bukan protokol Warp") }
    guard try integer(take(2), as: UInt16.self) == warpVersion else { throw WarpError.protocolViolation("versi protokol berbeda") }
    let count = Int(try integer(take(4), as: UInt32.self))
    guard count <= maxFiles else { throw WarpError.protocolViolation("terlalu banyak file") }
    var entries: [Entry] = [], total: UInt64 = 0
    for _ in 0..<count {
        let length = Int(try integer(take(2), as: UInt16.self))
        guard let path = String(data: try take(length), encoding: .utf8) else { throw WarpError.protocolViolation("jalur bukan UTF-8") }
        _ = try safeRelative(path)
        let size: UInt64 = try integer(take(8))
        let mtime: UInt64 = try integer(take(8))
        let (sum, overflow) = total.addingReportingOverflow(size)
        guard !overflow else { throw WarpError.protocolViolation("ukuran tidak valid") }
        total = sum
        entries.append(Entry(path: path, size: size, mtime: mtime))
    }
    guard rest.isEmpty else { throw WarpError.protocolViolation("offer berlebih") }
    return entries
}
