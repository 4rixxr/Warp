import CryptoKit
import Foundation

public final class TransferControl: @unchecked Sendable {
    private enum State { case running, paused, cancelled }
    private let lock = NSLock()
    private var state = State.running
    public init() {}
    private var current: State { lock.lock(); defer { lock.unlock() }; return state }
    private func change(_ body: (inout State) -> Void) { lock.lock(); defer { lock.unlock() }; body(&state) }
    public func pause() { change { if $0 == .running { $0 = .paused } } }
    public func resume() { change { if $0 == .paused { $0 = .running } } }
    public func cancel() { change { $0 = .cancelled } }
    public var isCancelled: Bool { current == .cancelled }
    /// Menahan thread selama dijeda. Jangan panggil dari main thread.
    func gate(idle: () throws -> Void) rethrows -> Bool {
        var last = Date()
        while true {
            switch current {
            case .running: return true
            case .cancelled: return false
            case .paused: Thread.sleep(forTimeInterval: 0.05)
            }
            if Date().timeIntervalSince(last) >= 5 { try idle(); last = Date() }
        }
    }
}

public typealias Progress = (_ done: UInt64, _ total: UInt64) -> Void

private func readExactly(_ file: FileHandle, _ count: Int) throws -> Data {
    var out = Data()
    while out.count < count {
        guard let piece = try file.read(upToCount: count - out.count), !piece.isEmpty else {
            throw WarpError.protocolViolation("file berubah saat dibaca")
        }
        out += piece
    }
    return out
}

public func send(_ s: ByteStream, files: [Source], control: TransferControl = TransferControl(), progress: Progress = { _, _ in }) throws {
    try writeFrame(s, .offer, encodeOffer(files))
    switch try readFrame(s).0 {
    case .accept: break
    case .reject: throw WarpError.rejected
    default: throw WarpError.protocolViolation("balasan tak terduga")
    }
    let total = files.reduce(0) { $0 + $1.entry.size }
    var done: UInt64 = 0
    var chunker = Chunker()
    for (index, source) in files.enumerated() {
        try writeFrame(s, .begin, UInt64(index).bigEndianData)
        let (type, payload) = try readFrame(s)
        if type == .cancel { throw WarpError.cancelled }
        guard type == .resume else { throw WarpError.protocolViolation("balasan tak terduga") }
        let offset: UInt64 = try integer(payload)
        let size = source.entry.size
        guard offset <= size else { throw WarpError.protocolViolation("offset tidak valid") }
        let file = try FileHandle(forReadingFrom: source.url)
        defer { try? file.close() }
        var hash = SHA256(), position: UInt64 = 0
        while position < size {
            // autoreleasepool menjaga memori tetap rata untuk file besar.
            try autoreleasepool {
                guard try control.gate(idle: { try writeFrame(s, .ping) }) else {
                    try? writeFrame(s, .cancel); throw WarpError.cancelled
                }
                let limit = position < offset ? offset : size
                let piece = try readExactly(file, Int(min(limit - position, UInt64(chunker.size))))
                hash.update(data: piece)
                if position >= offset {
                    let start = DispatchTime.now().uptimeNanoseconds
                    try writeFrame(s, .data, piece)
                    chunker.observe(bytes: piece.count, tookNanos: DispatchTime.now().uptimeNanoseconds - start)
                }
                position += UInt64(piece.count); done += UInt64(piece.count)
                progress(done, total)
            }
        }
        try writeFrame(s, .end, Data(hash.finalize()))
        switch try readFrame(s).0 {
        case .ok: break
        case .bad: throw WarpError.integrity(source.entry.path)
        case .cancel: throw WarpError.cancelled
        default: throw WarpError.protocolViolation("balasan tak terduga")
        }
    }
    try writeFrame(s, .done)
}

private final class PartialLocks: @unchecked Sendable {
    static let shared = PartialLocks()
    private let lock = NSLock()
    private var active = Set<String>()
    func claim(_ path: String) -> Bool { lock.lock(); defer { lock.unlock() }; return active.insert(path).inserted }
    func release(_ path: String) { lock.lock(); defer { lock.unlock() }; active.remove(path) }
}

/// `approve` WAJIB mengembalikan true sebelum apa pun ditulis. `peer` harus identitas terautentikasi.
public func receive(_ s: ByteStream, into destination: URL, peer: String, control: TransferControl = TransferControl(),
                    approve: ([Entry]) -> Bool, progress: Progress = { _, _ in }) throws -> [URL] {
    let (first, offer) = try readFrame(s)
    guard first == .offer else { throw WarpError.protocolViolation("offer diharapkan") }
    let entries = try decodeOffer(offer)
    guard approve(entries) else { try writeFrame(s, .reject); throw WarpError.rejected }
    let partialDirectory = try makeDirectories(root: destination, [partialDirName])
    try writeFrame(s, .accept)
    let total = entries.reduce(0) { $0 + $1.size }
    var done: UInt64 = 0, saved: [URL] = []

    for (index, entry) in entries.enumerated() {
        let (type, payload) = try readFrame(s)
        if type == .cancel { throw WarpError.cancelled }
        guard type == .begin, try integer(payload, as: UInt64.self) == UInt64(index) else { throw WarpError.protocolViolation("urutan file salah") }
        let parts = try safeRelative(entry.path)

        var key = SHA256()
        for field in [Data(peer.utf8), Data(entry.path.utf8), entry.size.bigEndianData, entry.mtime.bigEndianData] {
            key.update(data: UInt64(field.count).bigEndianData); key.update(data: field)
        }
        let name = key.finalize().prefix(16).map { String(format: "%02x", $0) }.joined() + ".part"
        let partial = partialDirectory.appendingPathComponent(name)
        guard PartialLocks.shared.claim(partial.path) else { throw WarpError.protocolViolation("file ini sedang diterima") }
        defer { PartialLocks.shared.release(partial.path) }

        switch itemType(partial) {
        case nil:
            guard FileManager.default.createFile(atPath: partial.path, contents: nil) else { throw WarpError.protocolViolation("gagal membuat file sementara") }
        case .typeRegular?: break
        default: throw WarpError.unsafePath(partial.path)
        }
        let file = try FileHandle(forUpdating: partial)
        defer { try? file.close() }
        var have = try file.seekToEnd()
        if have > entry.size { try file.truncate(atOffset: 0); have = 0 }
        try file.seek(toOffset: 0)
        var hash = SHA256(), left = have
        while left > 0 {
            try autoreleasepool {
                let piece = try readExactly(file, Int(min(left, UInt64(chunkSize))))
                hash.update(data: piece); left -= UInt64(piece.count)
            }
        }
        try writeFrame(s, .resume, have.bigEndianData)
        done += have; progress(done, total)

        var finished = false
        while !finished {
            try autoreleasepool {
                guard control.gate(idle: {}) else { try? writeFrame(s, .cancel); throw WarpError.cancelled }
                let (kind, body) = try readFrame(s)
                switch kind {
                case .data:
                    guard UInt64(body.count) <= entry.size - have else { throw WarpError.protocolViolation("data melebihi ukuran") }
                    try file.write(contentsOf: body); hash.update(data: body)
                    have += UInt64(body.count); done += UInt64(body.count)
                    progress(done, total)
                case .end:
                    guard have == entry.size, body == Data(hash.finalize()) else {
                        try FileManager.default.removeItem(at: partial)
                        try writeFrame(s, .bad)
                        throw WarpError.integrity(entry.path)
                    }
                    finished = true
                case .ping where body.isEmpty: break
                case .cancel: throw WarpError.cancelled
                default: throw WarpError.protocolViolation("frame tak terduga")
                }
            }
        }
        try file.synchronize()
        let directory = try makeDirectories(root: destination, Array(parts.dropLast()))
        saved.append(try publish(partial, into: directory, name: parts[parts.count - 1]))
        try writeFrame(s, .ok)
    }
    guard try readFrame(s).0 == .done else { throw WarpError.protocolViolation("penutup diharapkan") }
    return saved
}
