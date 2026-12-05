import CoreTransferable
import Observation
import PhotosUI
import SwiftUI
import UniformTypeIdentifiers
import WarpCore

struct SelectedItem: Identifiable {
    let id = UUID()
    let url: URL
    let isFolder: Bool
    let fileCount: Int
    let size: UInt64
    let scoped: Bool      // akses security-scoped yang harus dilepas
    let temporary: Bool   // salinan dari Foto yang harus dihapus
}

/// Salinan file dari Foto, dipindahkan lewat file agar video besar tidak dimuat ke RAM.
struct PickedMedia: Transferable {
    let url: URL
    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(importedContentType: .movie) { try Self.copy($0) }
        FileRepresentation(importedContentType: .image) { try Self.copy($0) }
    }
    private static func copy(_ received: ReceivedTransferredFile) throws -> PickedMedia {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let target = folder.appendingPathComponent(received.file.lastPathComponent)
        try FileManager.default.copyItem(at: received.file, to: target)
        return PickedMedia(url: target)
    }
}

@MainActor @Observable
final class SelectionModel {
    private(set) var items: [SelectedItem] = []
    private(set) var busy = false
    var error: String?

    var totalSize: UInt64 { items.reduce(0) { $0 + $1.size } }
    var totalFiles: Int { items.reduce(0) { $0 + $1.fileCount } }

    func add(urls: [URL]) async {
        busy = true; defer { busy = false }
        for url in urls where !items.contains(where: { $0.url == url }) {
            await add(url, scoped: url.startAccessingSecurityScopedResource(), temporary: false)
        }
    }

    func add(photos: [PhotosPickerItem]) async {
        busy = true; defer { busy = false }
        for photo in photos {
            do {
                guard let media = try await photo.loadTransferable(type: PickedMedia.self) else { throw CocoaError(.fileReadUnknown) }
                await add(media.url, scoped: false, temporary: true)
            } catch { self.error = "Sebagian foto atau video tidak bisa dibaca." }
        }
    }

    private func add(_ url: URL, scoped: Bool, temporary: Bool) async {
        do {
            let sources = try await Task.detached { try collect([url]) }.value
            var directory: ObjCBool = false
            FileManager.default.fileExists(atPath: url.path, isDirectory: &directory)
            items.append(SelectedItem(url: url, isFolder: directory.boolValue, fileCount: sources.count,
                                      size: sources.reduce(0) { $0 + $1.entry.size }, scoped: scoped, temporary: temporary))
        } catch {
            if scoped { url.stopAccessingSecurityScopedResource() }
            self.error = "\(url.lastPathComponent) tidak bisa ditambahkan."
        }
    }

    func remove(at offsets: IndexSet) {
        for i in offsets { release(items[i]) }
        items.remove(atOffsets: offsets)
    }
    func clear() { items.forEach(release); items = [] }

    private func release(_ item: SelectedItem) {
        if item.scoped { item.url.stopAccessingSecurityScopedResource() }
        if item.temporary { try? FileManager.default.removeItem(at: item.url.deletingLastPathComponent()) }
    }
}

func formatSize(_ bytes: UInt64) -> String {
    ByteCountFormatter.string(fromByteCount: Int64(clamping: bytes), countStyle: .file)
}
