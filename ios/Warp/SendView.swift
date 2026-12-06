import PhotosUI
import QuickLook
import SwiftUI
import UniformTypeIdentifiers
import WarpCore

struct SendView: View {
    @Environment(SelectionModel.self) private var selection
    @Environment(NetModel.self) private var net
    @State private var address = ""
    @State private var code = ""
    @State private var scanning = false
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
                    Section("Perangkat tujuan") {
                        ForEach(net.targets) { target in
                            VStack(alignment: .leading) {
                                HStack {
                                    Text(target.name).lineLimit(1)
                                    Spacer()
                                    Button("Uji kecepatan") { net.benchmark(target) }.disabled(net.busy || target.code.isEmpty).buttonStyle(.borderless)
                                    Button(role: .destructive) { net.removeTarget(target.id) } label: { Image(systemName: "xmark") }.disabled(net.busy).buttonStyle(.borderless)
                                }
                                TextField("Kode pairing", text: Binding(get: { target.code }, set: { net.setCode(target.id, $0) }))
                                    .textInputAutocapitalization(.characters).autocorrectionDisabled().monospaced()
                                if let state = net.states[target.id] {
                                    if let text = state.message { Text(LocalizedStringKey(text)).font(.footnote).foregroundStyle(.tint) }
                                    else if state.total > 0 {
                                        ProgressView(value: Double(state.done), total: Double(state.total))
                                        Text("\(formatSize(state.done)) / \(formatSize(state.total)) · \(formatSize(state.speed))/s").font(.footnote)
                                    }
                                }
                            }
                        }
                        Text("Hingga 8 perangkat sekaligus. Tiap perangkat butuh kodenya sendiri.").font(.footnote).foregroundStyle(.secondary)
                    }
                    Section("Ditemukan di sekitar") {
                        ForEach(net.discovery.devices) { device in
                            Button { net.addTarget(name: device.id, address: device.address) } label: { LabeledContent(device.id, value: device.os) }
                        }
                        if net.discovery.devices.isEmpty { Text("Belum ada penerima ditemukan.").foregroundStyle(.secondary) }
                        Button { scanning = true } label: { Label("Scan QR", systemImage: "qrcode.viewfinder") }
                    }
                    Section {
                        TextField("Alamat IP penerima", text: $address).keyboardType(.numbersAndPunctuation).autocorrectionDisabled()
                        TextField("Kode pairing", text: $code).textInputAutocapitalization(.characters).autocorrectionDisabled().monospaced()
                        Button("Tambah tujuan") {
                            net.addTarget(name: address.trimmingCharacters(in: .whitespaces), address: address.trimmingCharacters(in: .whitespaces), code: code)
                            address = ""; code = ""
                        }
                        .disabled(address.trimmingCharacters(in: .whitespaces).isEmpty)
                        let ready = net.targets.filter { !$0.code.isEmpty }
                        Button { net.sendMany(ready, urls: selection.items.map(\.url)) } label: {
                            Label("Kirim ke \(ready.count) perangkat", systemImage: "paperplane").frame(maxWidth: .infinity)
                        }
                        .disabled(net.busy || selection.busy || ready.isEmpty)
                        if let result = net.benchmarkResult { Text("Hasil uji kecepatan: \(result)").foregroundStyle(.tint) }
                        Text("Penerima akan diminta menyetujui file uji 32 MiB bernama warp-benchmark.bin.").font(.footnote).foregroundStyle(.secondary)
                    } header: { Text("Tambah manual") } footer: { Text(networkNotice) }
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
            .sheet(isPresented: $scanning) {
                QRScannerSheet { text in
                    guard let target = parseLink(text) else { return false }
                    net.addTarget(name: target.address.split(separator: ",").first.map(String.init) ?? target.address, address: target.address, code: target.code)
                    return true
                }
            }
            .onAppear { applySelection() }
            .onChange(of: net.selected) { _, _ in applySelection() }
            .alert("Gagal", isPresented: Binding(get: { model.error != nil }, set: { if !$0 { model.error = nil } })) {
                Button("OK", role: .cancel) {}
            } message: { Text(model.error ?? "") }
        }
    }

    private func applySelection() {
        guard let device = net.selected else { return }
        net.addTarget(name: device.id, address: device.address); net.selected = nil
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
