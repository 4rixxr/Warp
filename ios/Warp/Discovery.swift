// Bonjour (`_warp._tcp`). NetService dipakai karena memberi alamat IP untuk soket kita.
// Semua panggilan balik datang di run loop utama.
import Foundation
import Observation
import UIKit
import WarpCore

struct NearbyDevice: Identifiable, Equatable {
    let id: String
    let os: String
    let address: String
}

@Observable
final class Discovery: NSObject, NetServiceBrowserDelegate, NetServiceDelegate {
    private(set) var devices: [NearbyDevice] = []
    @ObservationIgnored private let browser = NetServiceBrowser()
    @ObservationIgnored private var resolving: [NetService] = []
    @ObservationIgnored private var published: NetService?
    @ObservationIgnored private var ownName: String?
    @ObservationIgnored private var started = false

    func start() {
        guard !started else { return }
        started = true
        browser.delegate = self
        browser.searchForServices(ofType: "_warp._tcp.", inDomain: "local.")
    }

    func advertise(deviceName: String) {
        withdraw()
        let tag = randomData(2).map { String(format: "%02x", $0) }.joined()
        let service = NetService(domain: "local.", type: "_warp._tcp.", name: "\(deviceName.prefix(30)) \(tag)", port: Int32(warpPort))
        service.setTXTRecord(NetService.data(fromTXTRecord: ["os": Data("ios".utf8), "v": Data("1".utf8)]))
        service.delegate = self
        ownName = service.name
        service.publish()
        published = service
    }

    func withdraw() { published?.stop(); published = nil }

    func netServiceDidPublish(_ sender: NetService) { ownName = sender.name; devices.removeAll { $0.id == sender.name } }

    func netServiceBrowser(_ browser: NetServiceBrowser, didFind service: NetService, moreComing: Bool) {
        resolving.append(service)
        service.delegate = self
        service.resolve(withTimeout: 5)
    }
    func netServiceBrowser(_ browser: NetServiceBrowser, didRemove service: NetService, moreComing: Bool) {
        devices.removeAll { $0.id == service.name }
        resolving.removeAll { $0 == service }
    }
    func netServiceBrowser(_ browser: NetServiceBrowser, didNotSearch errorDict: [String: NSNumber]) { started = false }

    func netServiceDidResolveAddress(_ sender: NetService) {
        let addresses = (sender.addresses ?? []).compactMap(ipv4).filter(isLocalAddress)
        guard sender.name != ownName, !addresses.isEmpty else { return }
        let os = txtValue("os", in: sender.txtRecordData() ?? Data())
        let device = NearbyDevice(id: sender.name, os: String(os.prefix(16)), address: addresses.map { "\($0):\(sender.port)" }.joined(separator: ","))
        devices.removeAll { $0.id == device.id }
        devices.append(device)
    }

    /// Dibaca sendiri: rekaman TXT datang dari perangkat lain dan bisa saja cacat.
    private func txtValue(_ key: String, in record: Data) -> String {
        var rest = record[...]
        while let length = rest.popFirst() {
            let entry = String(decoding: rest.prefix(Int(length)), as: UTF8.self)
            rest = rest.dropFirst(Int(length))
            if entry.hasPrefix(key + "=") { return String(entry.dropFirst(key.count + 1)) }
        }
        return ""
    }

    private func ipv4(_ data: Data) -> String? {
        data.withUnsafeBytes { raw -> String? in
            guard let address = raw.baseAddress?.assumingMemoryBound(to: sockaddr.self), address.pointee.sa_family == UInt8(AF_INET) else { return nil }
            var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            guard getnameinfo(address, socklen_t(data.count), &host, socklen_t(host.count), nil, 0, NI_NUMERICHOST) == 0 else { return nil }
            return String(cString: host)
        }
    }
}
