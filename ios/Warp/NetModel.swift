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

    private var listener: TCPListener?
    private var socket: TCPSocket?
    private var control: TransferControl?
    private var answerBox: Answer?
    private let gate = Gate()

    private func keepAwake() { UIApplication.shared.isIdleTimerDisabled = busy || code != nil }
    func refreshAddresses() { addresses = localAddresses() }

    func startReceiving() {
        guard listener == nil else { return }
        do {
            let new = try TCPListener(port: warpPort)
            let secret = randomData(10)
            listener = new; code = formatCode(secret); message = nil
            refreshAddresses(); keepAwake()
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

    func send(address: String, codeText: String, urls: [URL]) {
        guard let secret = parseCode(codeText) else { message = "Kode harus 16 karakter seperti di layar penerima."; return }
        guard gate.claim() else { message = "Masih ada transfer berjalan."; return }
        let parts = address.trimmingCharacters(in: .whitespaces).split(separator: ":")
        let host = parts.first.map(String.init) ?? ""
        let port = parts.count > 1 ? UInt16(parts[1]) ?? warpPort : warpPort
        let control = TransferControl()
        self.control = control; busy = true; done = 0; total = 0; message = nil
        let gate = self.gate
        let progress = reporter()
        DispatchQueue.global(qos: .userInitiated).async { [self] in
            let text: String
            do {
                let files = try collect(urls)
                let client = try TCPSocket.connect(host: host, port: port)
                onMain { $0.socket = client }
                let stream = try SecureStream.connect(client, secret: secret)
                client.setTimeout(60)
                try WarpCore.send(stream, files: files, control: control, progress: progress)
                text = "Terkirim dan terverifikasi."
            } catch { text = control.isCancelled ? "Transfer dibatalkan." : "Gagal: \(describe(error))" }
            gate.release()
            onMain { $0.finish(text) }
        }
    }

    private func finish(_ text: String) { busy = false; incoming = nil; socket = nil; control = nil; answerBox = nil; message = text }
    func answer(_ accept: Bool) { incoming = nil; answerBox?.set(accept) }
    func cancel() { control?.cancel(); socket?.interrupt() }
    func stopReceiving() { listener?.stop(); listener = nil; code = nil; answer(false); keepAwake() }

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
                    Text(net.total > 0 ? "\(formatSize(net.done)) / \(formatSize(net.total)) · \(formatSize(net.speed))/dtk" : "Menunggu persetujuan...").font(.footnote)
                    Spacer()
                    Button("Batalkan", role: .destructive) { net.cancel() }
                }
            }
        }
        if let message = net.message { Text(message).foregroundStyle(.tint) }
    }
}
