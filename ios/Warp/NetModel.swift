import Observation
import SwiftUI
import UIKit
import WarpCore

struct IncomingRequest: Identifiable {
    let id = UUID()
    let from: String
    let entries: [Entry]
}

private final class Answer: @unchecked Sendable {
    private let semaphore = DispatchSemaphore(value: 0)
    private let lock = NSLock()
    private var value = false
    func set(_ accept: Bool) { lock.lock(); value = accept; lock.unlock(); semaphore.signal() }
    /// Harus lebih pendek dari batas waktu baca pengirim (60 detik).
    func wait() -> Bool { guard semaphore.wait(timeout: .now() + 45) == .success else { return false }; lock.lock(); defer { lock.unlock() }; return value }
}

private final class Remaining: @unchecked Sendable {
    private let lock = NSLock()
    private var count: Int
    init(_ count: Int) { self.count = count }
    func decrement() -> Int { lock.lock(); defer { lock.unlock() }; count -= 1; return count }
}

private final class Gate: @unchecked Sendable {
    private let lock = NSLock()
    private var active = false
    func claim() -> Bool { lock.lock(); defer { lock.unlock() }; if active { return false }; active = true; return true }
    func release() { lock.lock(); active = false; lock.unlock() }
}

@MainActor @Observable
final class NetModel {
    private(set) var code: String?
    private(set) var addresses: [String] = []
    var incoming: IncomingRequest?
    private(set) var busy = false { didSet { keepAwake() } }
    private(set) var done: UInt64 = 0
    private(set) var total: UInt64 = 0
    private(set) var speed: UInt64 = 0
    var message: String?
    private(set) var link: String?
    var selected: NearbyDevice?
    let discovery = Discovery()
    @ObservationIgnored private var secret: Data?

    private var listener: TCPListener?
    private var socket: TCPSocket?
    private var control: TransferControl?
    private var answerBox: Answer?
    private let gate = Gate()

    private func keepAwake() { UIApplication.shared.isIdleTimerDisabled = busy || code != nil }
    func refreshAddresses() {
        addresses = localAddresses()
        if let secret { link = makeLink(hosts: addresses.compactMap { $0.split(separator: " ").first.map(String.init) }, port: warpPort, secret: secret) }
    }

    func startReceiving() {
        guard listener == nil else { return }
        do {
            let new = try TCPListener(port: warpPort)
            let secret = randomData(10)
            listener = new; code = formatCode(secret); message = nil
            self.secret = secret
            refreshAddresses(); keepAwake()
            discovery.advertise(deviceName: UIDevice.current.name)
            let destination = URL.documentsDirectory
            let gate = self.gate
            DispatchQueue.global(qos: .userInitiated).async { [weak self] in
                while let client = new.accept() {
                    self?.serve(client, secret: secret, listener: new, destination: destination, gate: gate)
                }
            }
        } catch { message = "Tidak bisa mulai menerima: \(describe(error))" }
    }

    nonisolated private func serve(_ client: TCPSocket, secret: Data, listener: TCPListener, destination: URL, gate: Gate) {
        // Kode salah atau koneksi asing diabaikan.
        guard let stream = try? SecureStream.accept(client, secret: secret), gate.claim() else { return }
        defer { gate.release() }
        client.setTimeout(60)
        let control = TransferControl(), answer = Answer()
        onMain { $0.socket = client; $0.control = control; $0.answerBox = answer; $0.message = nil }
        let text: String
        do {
            let files = try receive(stream, into: destination, peer: "paired", control: control, approve: { entries in
                let size = entries.reduce(0) { $0 + $1.size }
                self.onMain { $0.incoming = IncomingRequest(from: client.peer, entries: entries) }
                let ok = answer.wait() && !listener.isStopped
                self.onMain { $0.incoming = nil; if ok { $0.busy = true; $0.done = 0; $0.total = size } }
                return ok
            }, progress: reporter())
            text = "\(files.count) file diterima. Lihat di app Files > iPhone Saya > Warp."
        } catch { text = control.isCancelled ? "Transfer dibatalkan." : "Gagal: \(describe(error))" }
        onMain { $0.finish(text) }
    }

    struct Target: Identifiable, Equatable { let id: String; var name: String; var address: String; var code: String }
    struct TargetState { var done: UInt64 = 0; var total: UInt64 = 0; var speed: UInt64 = 0; var message: String? }
    private(set) var targets: [Target] = []
    private(set) var states: [String: TargetState] = [:]
    private(set) var benchmarkResult: String?
    @ObservationIgnored private var sockets: [TCPSocket] = []

    func addTarget(name: String, address: String, code: String = "") {
        if let i = targets.firstIndex(where: { $0.id == address }) {
            targets[i] = Target(id: address, name: name, address: address, code: code.isEmpty ? targets[i].code : code)
        } else if targets.count < 8 { targets.append(Target(id: address, name: name, address: address, code: code)) }
        else { message = "Maksimal 8 perangkat." }
    }
    func setCode(_ id: String, _ code: String) { if let i = targets.firstIndex(where: { $0.id == id }) { targets[i].code = code.uppercased() } }
    func removeTarget(_ id: String) { targets.removeAll { $0.id == id }; states[id] = nil }

    /// Kirim ke beberapa penerima sekaligus; tiap penerima punya koneksi terenkripsi dan kode sendiri.
    func sendMany(_ chosen: [Target], urls: [URL]) {
        guard !chosen.isEmpty, chosen.allSatisfy({ parseCode($0.code) != nil }) else { message = "Kode harus 16 karakter seperti di layar penerima."; return }
        run(chosen) { _ in try collect(urls) }
    }

    /// Uji kecepatan: kirim file uji 32 MiB. Penerima tetap harus menyetujuinya.
    func benchmark(_ target: Target) {
        guard parseCode(target.code) != nil else { message = "Kode harus 16 karakter seperti di layar penerima."; return }
        run([target], measure: true) { _ in
            let size = 32 * 1024 * 1024
            let url = FileManager.default.temporaryDirectory.appendingPathComponent("warp-benchmark.bin")
            var generator = SystemRandomNumberGenerator()
            var block = Data(count: 1024 * 1024)
            FileManager.default.createFile(atPath: url.path, contents: nil)
            let handle = try FileHandle(forWritingTo: url)
            defer { try? handle.close() }
            for _ in 0..<(size / block.count) {
                block.withUnsafeMutableBytes { raw in for i in 0..<raw.count { raw[i] = UInt8.random(in: .min ... .max, using: &generator) } }
                try handle.write(contentsOf: block)
            }
            return [Source(entry: Entry(path: "warp-benchmark.bin", size: UInt64(size), mtime: 0), url: url)]
        }
    }

    private func run(_ chosen: [Target], measure: Bool = false, load: @escaping @Sendable (Target) throws -> [Source]) {
        guard gate.claim() else { message = "Masih ada transfer berjalan."; return }
        let control = TransferControl()
        self.control = control; busy = true; done = 0; total = 0; message = nil; benchmarkResult = nil; states = [:]; sockets = []
        let remaining = Remaining(chosen.count), gate = self.gate
        for target in chosen {
            DispatchQueue.global(qos: .userInitiated).async { [self] in
                var text = "Terkirim dan terverifikasi."
                var temporary: [URL] = []
                do {
                    let files = try load(target)
                    if measure { temporary = files.map(\.url) }
                    let first = try deliver(target, files, control)
                    if measure, let first {
                        let seconds = max(Date().timeIntervalSince(first.time), 0.001)
                        let mbps = Double(32 * 1024 * 1024 - first.done) * 8 / seconds / 1e6
                        onMain { $0.benchmarkResult = String(format: "%.1f Mbit/s (%.1f MB/s), %.1f s", mbps, mbps / 8, seconds) }
                    }
                } catch { text = control.isCancelled ? "Transfer dibatalkan." : "Gagal: \(describe(error))" }
                temporary.forEach { try? FileManager.default.removeItem(at: $0) }
                onMain { $0.states[target.id] = TargetState(message: text) }
                if remaining.decrement() == 0 { gate.release(); onMain { $0.busy = false; $0.control = nil; $0.sockets = [] } }
            }
        }
    }

    /// Mengembalikan saat dan jumlah byte ketika data pertama mulai mengalir (untuk benchmark).
    nonisolated private func deliver(_ target: Target, _ files: [Source], _ control: TransferControl) throws -> (time: Date, done: UInt64)? {
        guard let secret = parseCode(target.code) else { throw WarpError.protocolViolation("kode pairing tidak valid") }
        let client = try connectAny(parseTargets(target.address))
        onMain { $0.sockets.append(client) }
        let stream = try SecureStream.connect(client, secret: secret)
        client.setTimeout(60)
        var first: (time: Date, done: UInt64)?
        var last = Date.distantPast, lastDone: UInt64 = 0
        try WarpCore.send(stream, files: files, control: control, progress: { [weak self] done, total in
            if first == nil { first = (Date(), done) }
            let now = Date(), elapsed = now.timeIntervalSince(last)
            guard done == total || elapsed >= 0.25 else { return }
            let rate = elapsed < 60 && done >= lastDone ? UInt64(Double(done - lastDone) / max(elapsed, 0.001)) : 0
            last = now; lastDone = done
            self?.onMain { $0.states[target.id] = TargetState(done: done, total: total, speed: rate) }
        })
        return first
    }

    private func finish(_ text: String) { busy = false; incoming = nil; socket = nil; control = nil; answerBox = nil; message = text }
    func answer(_ accept: Bool) { incoming = nil; answerBox?.set(accept) }
    func cancel() { control?.cancel(); socket?.interrupt(); sockets.forEach { $0.interrupt() } }
    func stopReceiving() { discovery.withdraw(); listener?.stop(); listener = nil; code = nil; link = nil; secret = nil; answer(false); keepAwake() }

    nonisolated private func onMain(_ body: @escaping @MainActor (NetModel) -> Void) {
        DispatchQueue.main.async { MainActor.assumeIsolated { body(self) } }
    }
    nonisolated private func reporter() -> (UInt64, UInt64) -> Void {
        var last = Date.distantPast, lastDone: UInt64 = 0
        return { [weak self] done, total in
            let now = Date()
            let elapsed = now.timeIntervalSince(last)
            guard done == total || elapsed >= 0.25 else { return }
            let rate = elapsed < 60 && done >= lastDone ? UInt64(Double(done - lastDone) / max(elapsed, 0.001)) : 0
            last = now; lastDone = done
            self?.onMain { $0.busy = true; $0.done = done; $0.total = total; $0.speed = rate }
        }
    }
}

private func connectAny(_ targets: [(host: String, port: UInt16)]) throws -> TCPSocket {
    var last: Error = WarpError.protocolViolation("alamat penerima kosong")
    for target in targets {
        do { return try TCPSocket.connect(host: target.host, port: target.port) } catch { last = error }
    }
    throw last
}

private func describe(_ error: Error) -> String {
    switch error as? WarpError {
    case .rejected?: "ditolak penerima"
    case .cancelled?: "dibatalkan"
    case .closed?: "koneksi terputus"
    case .integrity(let path)?: "verifikasi gagal untuk \(path)"
    case .unsafePath(let path)?: "nama tidak aman: \(path)"
    case .protocolViolation(let reason)?: reason
    case nil: error.localizedDescription
    }
}

struct TransferStatus: View {
    @Environment(NetModel.self) private var net
    var body: some View {
        if net.busy {
            VStack(alignment: .leading) {
                if net.total > 0 { ProgressView(value: Double(net.done), total: Double(net.total)) } else { ProgressView() }
                HStack {
                    Text(net.total > 0 ? "\(formatSize(net.done)) / \(formatSize(net.total)) · \(formatSize(net.speed))/s" : "Menunggu persetujuan...").font(.footnote)
                    Spacer()
                    Button("Batalkan", role: .destructive) { net.cancel() }
                }
            }
        }
        if let message = net.message { Text(LocalizedStringKey(message)).foregroundStyle(.tint) }
    }
}
