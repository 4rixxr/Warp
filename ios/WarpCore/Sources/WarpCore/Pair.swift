// Tautan pairing untuk QR. Acuan: core/src/pair.rs.
import Foundation

private let linkPrefix = "warp://pair?"
private let maxHosts = 8

/// Hanya alamat jaringan lokal, agar QR asing tidak bisa mengarahkan file ke internet.
public func isLocalAddress(_ ip: String) -> Bool {
    let parts = ip.split(separator: ".", omittingEmptySubsequences: false)
    let octets = parts.compactMap { part -> Int? in
        guard !part.isEmpty, part.count <= 3, part.allSatisfy({ ("0"..."9").contains($0) }), part.count == 1 || part.first != "0",
              let value = Int(part), value <= 255 else { return nil }
        return value
    }
    guard parts.count == 4, octets.count == 4 else { return false }
    let (a, b) = (octets[0], octets[1])
    return a == 10 || (a == 172 && (16...31).contains(b)) || (a == 192 && b == 168) || (a == 169 && b == 254) || (a == 100 && (64...127).contains(b))
}

public func makeLink(hosts: [String], port: UInt16, secret: Data) -> String {
    "\(linkPrefix)v=1&c=\(formatCode(secret))&p=\(port)&h=\(hosts.filter(isLocalAddress).prefix(maxHosts).joined(separator: ","))"
}

public struct PairTarget: Equatable { public let address: String; public let code: String }

public func parseLink(_ link: String) -> PairTarget? {
    let text = link.trimmingCharacters(in: .whitespacesAndNewlines)
    guard text.utf8.count <= 512, text.hasPrefix(linkPrefix) else { return nil }
    var values: [String: String] = [:]
    for pair in text.dropFirst(linkPrefix.count).split(separator: "&", omittingEmptySubsequences: false) {
        let sides = pair.split(separator: "=", maxSplits: 1, omittingEmptySubsequences: false)
        guard sides.count == 2 else { return nil }
        let key = String(sides[0])
        if ["v", "c", "p", "h"].contains(key), values.updateValue(String(sides[1]), forKey: key) != nil { return nil }
    }
    guard values["v"] == "1", let secret = values["c"].flatMap(parseCode),
          let port = values["p"].flatMap({ UInt16($0) }), port != 0, let list = values["h"] else { return nil }
    let hosts = list.split(separator: ",", omittingEmptySubsequences: false).map(String.init)
    guard hosts.count <= maxHosts, hosts.allSatisfy(isLocalAddress) else { return nil }
    return PairTarget(address: hosts.map { "\($0):\(port)" }.joined(separator: ","), code: formatCode(secret))
}

/// "host", "host:port", atau daftar dipisah koma.
public func parseTargets(_ address: String) -> [(host: String, port: UInt16)] {
    address.split(separator: ",").prefix(maxHosts).compactMap { item in
        let parts = item.trimmingCharacters(in: .whitespaces).split(separator: ":")
        guard let host = parts.first else { return nil }
        return (String(host), parts.count > 1 ? UInt16(parts[1]) ?? warpPort : warpPort)
    }
}
