import SwiftUI
import UIKit

let networkNotice = "Di perangkat penerima buka Terima, lalu salin alamat dan kodenya ke halaman Kirim."

struct HomeView: View {
    @Binding var tab: AppTab

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 24) {
                    Image("Logo").resizable().scaledToFit().frame(width: 96, height: 96).accessibilityHidden(true)
                    VStack(spacing: 4) {
                        Text(UIDevice.current.name).font(.title2.bold())
                        Text("Berbagi file langsung antarperangkat.").foregroundStyle(.secondary)
                    }
                    GlassGroup {
                        HStack(spacing: 12) {
                            Button { tab = .send } label: { Label("Kirim", systemImage: "paperplane").frame(maxWidth: .infinity) }.primaryAction()
                            Button { tab = .receive } label: { Label("Terima", systemImage: "arrow.down").frame(maxWidth: .infinity) }.secondaryAction()
                        }
                        .controlSize(.large)
                    }
                    ContentUnavailableView("Hubungkan dua perangkat", systemImage: "laptopcomputer.and.iphone", description: Text(networkNotice))
                }
                .padding()
                .frame(maxWidth: 560)
                .frame(maxWidth: .infinity)
            }
            .background(AuroraBackground())
            .navigationTitle("Warp")
        }
    }
}

struct ReceiveView: View {
    @Environment(NetModel.self) private var net

    var body: some View {
        NavigationStack {
            List {
                if let code = net.code {
                    Section("Kode pairing") { Text(code).font(.title2.monospaced().bold()).textSelection(.enabled) }
                    Section("Alamat perangkat ini") {
                        if net.addresses.isEmpty { Text("Tidak ada jaringan. Sambungkan Wi-Fi atau kabel.") }
                        ForEach(net.addresses, id: \.self) { Text($0).textSelection(.enabled) }
                        Button("Segarkan alamat") { net.refreshAddresses() }
                    }
                    Section { Button("Berhenti menerima", role: .destructive) { net.stopReceiving() } }
                } else {
                    Section {
                        Button { net.startReceiving() } label: { Label("Mulai menerima", systemImage: "arrow.down.circle").frame(maxWidth: .infinity) }
                    } footer: { Text("Kode baru dibuat setiap kali. Biarkan Warp tetap terbuka di layar.") }
                }
                Section { TransferStatus() }
            }
            .scrollContentBackground(.hidden)
            .background(AuroraBackground())
            .navigationTitle("Terima")
        }
    }
}

struct HistoryView: View {
    var body: some View {
        NavigationStack {
            ContentUnavailableView("Riwayat kosong", systemImage: "clock", description: Text("Transfer yang sudah dilakukan akan tercatat di sini."))
                .background(AuroraBackground())
                .navigationTitle("Riwayat")
        }
    }
}

struct SettingsView: View {
    @AppStorage("appearance") private var appearance = Appearance.system

    var body: some View {
        NavigationStack {
            Form {
                Section("Tampilan") {
                    Picker("Tema", selection: $appearance) {
                        ForEach(Appearance.allCases) { Text($0.title).tag($0) }
                    }
                    .pickerStyle(.segmented)
                }
                Section("Tentang") {
                    LabeledContent("Aplikasi", value: "Warp")
                    LabeledContent("Versi", value: Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "-")
                    LabeledContent("Developer", value: "Findxstd")
                }
            }
            .scrollContentBackground(.hidden)
            .background(AuroraBackground())
            .navigationTitle("Pengaturan")
        }
    }
}
