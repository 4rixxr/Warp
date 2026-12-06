// Soket TCP blocking sederhana. Panggil dari antrean latar belakang, bukan main thread.
import Foundation
#if canImport(Darwin)
import Darwin

private func failure(_ what: String) -> WarpError { .protocolViolation("\(what): \(String(cString: strerror(errno)))") }

public final class TCPSocket: ByteStream, @unchecked Sendable {
    private let fd: Int32
    public let peer: String

    init(fd: Int32, peer: String) {
        self.fd = fd; self.peer = peer
        var on: Int32 = 1
        setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, &on, socklen_t(MemoryLayout<Int32>.size))
        _ = fcntl(fd, F_SETFL, fcntl(fd, F_GETFL) & ~O_NONBLOCK)
        setTimeout(10)
    }
    deinit { Darwin.close(fd) }

    public func setTimeout(_ seconds: Int) {
        var time = timeval(tv_sec: seconds, tv_usec: 0)
        setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &time, socklen_t(MemoryLayout<timeval>.size))
        setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &time, socklen_t(MemoryLayout<timeval>.size))
    }
    /// Memutus koneksi dari thread lain (batalkan).
    public func interrupt() { shutdown(fd, SHUT_RDWR) }

    public func read(exactly count: Int) throws -> Data {
        var data = Data(count: count)
        var done = 0
        while done < count {
            let n = data.withUnsafeMutableBytes { recv(fd, $0.baseAddress! + done, count - done, 0) }
            if n == 0 { throw WarpError.closed }
            if n < 0 { if errno == EINTR { continue }; throw failure("gagal membaca") }
            done += n
        }
        return data
    }
    public func write(_ data: Data) throws {
        var done = 0
        while done < data.count {
            let n = data.withUnsafeBytes { Darwin.send(fd, $0.baseAddress! + done, data.count - done, 0) }
            if n < 0 { if errno == EINTR { continue }; throw failure("gagal mengirim") }
            done += n
        }
    }

    public static func connect(host: String, port: UInt16) throws -> TCPSocket {
        var hints = addrinfo(); hints.ai_socktype = SOCK_STREAM; hints.ai_family = AF_INET
        var list: UnsafeMutablePointer<addrinfo>?
        guard getaddrinfo(host, String(port), &hints, &list) == 0, let info = list else { throw WarpError.protocolViolation("alamat tidak dikenal") }
        defer { freeaddrinfo(list) }
        let fd = socket(info.pointee.ai_family, info.pointee.ai_socktype, info.pointee.ai_protocol)
        guard fd >= 0 else { throw failure("gagal membuat soket") }
        _ = fcntl(fd, F_SETFL, fcntl(fd, F_GETFL) | O_NONBLOCK)
        if Darwin.connect(fd, info.pointee.ai_addr, info.pointee.ai_addrlen) != 0 {
            var poller = pollfd(fd: fd, events: Int16(POLLOUT), revents: 0)
            var error: Int32 = 0, length = socklen_t(MemoryLayout<Int32>.size)
            guard errno == EINPROGRESS, poll(&poller, 1, 10_000) == 1,
                  getsockopt(fd, SOL_SOCKET, SO_ERROR, &error, &length) == 0, error == 0 else {
                Darwin.close(fd)
                throw WarpError.protocolViolation("tidak bisa terhubung. Periksa alamat, jaringan, firewall, dan izin Jaringan Lokal")
            }
        }
        return TCPSocket(fd: fd, peer: host)
    }
}

public final class TCPListener: @unchecked Sendable {
    private let fd: Int32
    private let lock = NSLock()
    private var stopped = false
    public var isStopped: Bool { lock.lock(); defer { lock.unlock() }; return stopped }
    public func stop() { lock.lock(); stopped = true; lock.unlock() }

    public init(port: UInt16) throws {
        fd = socket(AF_INET, SOCK_STREAM, 0)
        guard fd >= 0 else { throw failure("gagal membuat soket") }
        var on: Int32 = 1
        setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &on, socklen_t(MemoryLayout<Int32>.size))
        var address = sockaddr_in()
        address.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        address.sin_family = sa_family_t(AF_INET)
        address.sin_port = port.bigEndian
        let bound = withUnsafePointer(to: &address) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { bind(fd, $0, socklen_t(MemoryLayout<sockaddr_in>.size)) }
        }
        // deinit tetap berjalan saat init melempar di titik ini, jadi fd tidak ditutup di sini.
        guard bound == 0, listen(fd, 4) == 0 else { throw failure("port tidak bisa dibuka") }
    }
    deinit { Darwin.close(fd) }

    /// Menunggu koneksi; mengembalikan nil setelah `stop()`.
    public func accept() -> TCPSocket? {
        while !isStopped {
            var poller = pollfd(fd: fd, events: Int16(POLLIN), revents: 0)
            guard poll(&poller, 1, 200) == 1 else { continue }
            var address = sockaddr_in(), length = socklen_t(MemoryLayout<sockaddr_in>.size)
            let client = withUnsafeMutablePointer(to: &address) {
                $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { Darwin.accept(fd, $0, &length) }
            }
            if client >= 0 { return TCPSocket(fd: client, peer: String(cString: inet_ntoa(address.sin_addr))) }
        }
        return nil
    }
}

public func localAddresses() -> [String] {
    var first: UnsafeMutablePointer<ifaddrs>?
    guard getifaddrs(&first) == 0, let start = first else { return [] }
    defer { freeifaddrs(first) }
    return sequence(first: start, next: { $0.pointee.ifa_next }).compactMap { pointer -> String? in
        let item = pointer.pointee
        guard let address = item.ifa_addr, address.pointee.sa_family == UInt8(AF_INET),
              item.ifa_flags & UInt32(IFF_UP) != 0, item.ifa_flags & UInt32(IFF_LOOPBACK) == 0 else { return nil }
        var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
        guard getnameinfo(address, socklen_t(address.pointee.sa_len), &host, socklen_t(host.count), nil, 0, NI_NUMERICHOST) == 0 else { return nil }
        let text = String(cString: host)
        return text.hasPrefix("169.254.") ? nil : "\(text)  (\(String(cString: item.ifa_name)))"
    }
}
#endif
