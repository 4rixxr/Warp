import PhotosUI
import QuickLook
import SwiftUI
import UniformTypeIdentifiers

struct SendView: View {
    @Environment(SelectionModel.self) private var selection
    @Environment(NetModel.self) private var net
    @AppStorage("address") private var address = ""
    @State private var code = ""
    @State private var importing = false
    @State private var photos: [PhotosPickerItem] = []
    @State private var preview: URL?

    var body: some View {
        let model = selection
        NavigationStack {
            List {
                if selection.items.isEmpty {
                    ContentUnavailableView("Belum ada file", systemImage: "doc.badge.plus",
                                           description: Text("Pilih file, folder, foto, atau video yang ingin dikirim."))
                        .listRowBackground(Color.clear)
                } else {
                    Section("\(selection.totalFiles) file · \(formatSize(selection.totalSize))") {
                        ForEach(selection.items) { item in
                            Button { if !item.isFolder { preview = item.url } } label: { row(item) }
                                .foregroundStyle(.primary)
                        }
                        .onDelete { selection.remove(at: $0) }
                        .deleteDisabled(net.busy)
                    }
                    Section {
                        TextField("Alamat IP penerima", text: $address).keyboardType(.numbersAndPunctuation).autocorrectionDisabled()
                        TextField("Kode pairing", text: $code).textInputAutocapitalization(.characters).autocorrectionDisabled().monospaced()
                        Button { net.send(address: address, codeText: code, urls: selection.items.map(\.url)) } label: {
                            Label("Kirim", systemImage: "paperplane").frame(maxWidth: .infinity)
                        }
                        .disabled(net.busy || selection.busy || address.isEmpty || code.isEmpty)
                    } header: { Text("Perangkat tujuan") } footer: { Text(networkNotice) }
                    Section { TransferStatus() }
                }
            }
            .scrollContentBackground(.hidden)
            .background(AuroraBackground())
            .navigationTitle("Kirim")
            .toolbar {
                if !selection.items.isEmpty { Button("Hapus semua", role: .destructive) { selection.clear() }.disabled(net.busy) }
            }
            .safeAreaInset(edge: .bottom) {
                GlassGroup {
                    HStack(spacing: 12) {
                        Button { importing = true } label: { Label("File / Folder", systemImage: "folder").frame(maxWidth: .infinity) }
                            .primaryAction()
                        PhotosPicker(selection: $photos, matching: .any(of: [.images, .videos]), preferredItemEncoding: .current) {
                            Label("Foto / Video", systemImage: "photo").frame(maxWidth: .infinity)
                        }
                        .secondaryAction()
                    }
                    .controlSize(.large)
                    .padding()
                }
                .disabled(selection.busy)
            }
            .overlay { if selection.busy { ProgressView().controlSize(.large) } }
            .fileImporter(isPresented: $importing, allowedContentTypes: [.item, .folder], allowsMultipleSelection: true) { result in
                switch result {
                case .success(let urls): Task { await selection.add(urls: urls) }
                case .failure: selection.error = "File tidak bisa dibuka."
                }
            }
            .onChange(of: photos) { _, new in
                guard !new.isEmpty else { return }
                photos = []
                Task { await selection.add(photos: new) }
            }
            .quickLookPreview($preview)
            .alert("Gagal", isPresented: Binding(get: { model.error != nil }, set: { if !$0 { model.error = nil } })) {
                Button("OK", role: .cancel) {}
            } message: { Text(model.error ?? "") }
        }
    }

    private func row(_ item: SelectedItem) -> some View {
        HStack(spacing: 12) {
            Image(systemName: icon(item)).font(.title3).foregroundStyle(.tint).frame(width: 30)
            VStack(alignment: .leading) {
                Text(item.url.lastPathComponent).lineLimit(1).truncationMode(.middle)
                Text(item.isFolder ? "\(item.fileCount) file · \(formatSize(item.size))" : formatSize(item.size))
                    .font(.footnote).foregroundStyle(.secondary)
            }
        }
    }

    private func icon(_ item: SelectedItem) -> String {
        if item.isFolder { return "folder" }
        guard let type = UTType(filenameExtension: item.url.pathExtension) else { return "doc" }
        if type.conforms(to: .image) { return "photo" }
        if type.conforms(to: .movie) { return "film" }
        if type.conforms(to: .audio) { return "waveform" }
        if type.conforms(to: .archive) { return "doc.zipper" }
        return "doc"
    }
}
