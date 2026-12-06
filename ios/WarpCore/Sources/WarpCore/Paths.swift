import Foundation

let partialDirName = ".warp-partial"

/// Aturan sama dengan versi Windows, supaya nama yang diterima sah di semua platform.
public func safeRelative(_ path: String) throws -> [String] {
    let bad = WarpError.unsafePath(path)
    guard !path.isEmpty, path.utf8.count <= 1024 else { throw bad }
    let parts = path.unicodeScalars.split(separator: "/", omittingEmptySubsequences: false).map { String(String.UnicodeScalarView($0)) }
    let forbidden = Set("\\:<>\"|?*".unicodeScalars)
    let reserved: Set<String> = ["CON", "PRN", "AUX", "NUL", "CONIN$", "CONOUT$"]
    for (index, part) in parts.enumerated() {
        let scalars = part.unicodeScalars
        guard !part.isEmpty, part != ".", part != "..", part.utf8.count <= 240,
              scalars.last != ".", scalars.last != " ",
              !scalars.contains(where: { $0.properties.generalCategory == .control || forbidden.contains($0) })
        else { throw bad }
        let stem = String(String.UnicodeScalarView(scalars.prefix { $0 != "." }))
            .trimmingCharacters(in: .whitespaces).uppercased()
        let s = Array(stem.unicodeScalars)
        let numbered = s.count == 4 && (stem.hasPrefix("COM") || stem.hasPrefix("LPT")) && "123456789¹²³".unicodeScalars.contains(s[3])
        guard !numbered, !reserved.contains(stem) else { throw bad }
        if index == 0, part.lowercased() == partialDirName { throw bad }
    }
    return parts
}

/// Ubah nama menjadi nama yang sah di semua platform.
public func portableName(_ name: String) -> String {
    let forbidden = Set("/\\:<>\"|?*".unicodeScalars)
    var s = String(String.UnicodeScalarView(name.unicodeScalars.map { $0.properties.generalCategory == .control || forbidden.contains($0) ? "_" : $0 }))
    while s.hasSuffix(".") || s.hasSuffix(" ") { s.removeLast() }
    while s.utf8.count > 200 { s.removeFirst() }
    if s.isEmpty { s = "file" }
    return (try? safeRelative(s)) != nil ? s : "_" + s
}

/// Tipe item tanpa mengikuti symlink. nil berarti belum ada.
func itemType(_ url: URL) -> FileAttributeType? {
    (try? FileManager.default.attributesOfItem(atPath: url.path))?[.type] as? FileAttributeType
}

func makeDirectories(root: URL, _ parts: [String]) throws -> URL {
    var current = root
    for part in parts {
        current.appendPathComponent(part, isDirectory: true)
        switch itemType(current) {
        case nil: try FileManager.default.createDirectory(at: current, withIntermediateDirectories: false)
        case .typeDirectory?: continue
        default: throw WarpError.unsafePath(current.path)
        }
    }
    return current
}

/// Pindahkan file selesai tanpa menimpa. moveItem gagal bila tujuan sudah ada.
func publish(_ partial: URL, into directory: URL, name: String) throws -> URL {
    let dot = name.lastIndex(of: ".")
    let split = (dot != nil && dot != name.startIndex) ? dot! : name.endIndex
    let stem = name[..<split], ext = name[split...]
    for i in 0..<10_000 {
        let target = directory.appendingPathComponent(i == 0 ? name : "\(stem) (\(i))\(ext)")
        if itemType(target) != nil { continue }
        try FileManager.default.moveItem(at: partial, to: target)
        return target
    }
    throw WarpError.protocolViolation("tidak bisa mencari nama bebas")
}

/// Kumpulkan file dan isi folder yang dipilih. Symlink dilewati.
public func collect(_ urls: [URL]) throws -> [Source] {
    var out: [Source] = []
    func walk(_ url: URL, _ relative: String) throws {
        let attributes = try FileManager.default.attributesOfItem(atPath: url.path)
        switch attributes[.type] as? FileAttributeType {
        case .typeDirectory?:
            for name in try FileManager.default.contentsOfDirectory(atPath: url.path).sorted() {
                try walk(url.appendingPathComponent(name), relative + "/" + portableName(name))
            }
        case .typeRegular?:
            _ = try safeRelative(relative)
            guard out.count < maxFiles else { throw WarpError.protocolViolation("terlalu banyak file") }
            let size = (attributes[.size] as? NSNumber)?.uint64Value ?? 0
            let seconds = (attributes[.modificationDate] as? Date)?.timeIntervalSince1970 ?? 0
            out.append(Source(entry: Entry(path: relative, size: size, mtime: UInt64(max(0, seconds) * 1_000_000_000)), url: url))
        default: break
        }
    }
    for url in urls { try walk(url, portableName(url.lastPathComponent)) }
    return out
}
