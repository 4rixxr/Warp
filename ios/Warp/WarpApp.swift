import SwiftUI

@main
struct WarpApp: App {
    @State private var selection = SelectionModel()
    @State private var net = NetModel()
    @AppStorage("appearance") private var appearance = Appearance.system

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(selection)
                .environment(net)
                .preferredColorScheme(appearance.scheme)
        }
    }
}

enum Appearance: String, CaseIterable, Identifiable {
    case system, light, dark
    var id: Self { self }
    var title: String { switch self { case .system: "Sistem"; case .light: "Terang"; case .dark: "Gelap" } }
    var scheme: ColorScheme? { switch self { case .system: nil; case .light: .light; case .dark: .dark } }
}

enum AppTab: Hashable { case home, send, receive, history, settings }

struct RootView: View {
    @State private var tab = AppTab.home
    @Environment(NetModel.self) private var net

    // Di iOS 26+ TabView otomatis memakai bar Liquid Glass.
    var body: some View {
        TabView(selection: $tab) {
            HomeView(tab: $tab).tabItem { Label("Beranda", systemImage: "house") }.tag(AppTab.home)
            SendView().tabItem { Label("Kirim", systemImage: "paperplane") }.tag(AppTab.send)
            ReceiveView().tabItem { Label("Terima", systemImage: "arrow.down.circle") }.tag(AppTab.receive)
            HistoryView().tabItem { Label("Riwayat", systemImage: "clock.arrow.circlepath") }.tag(AppTab.history)
            SettingsView().tabItem { Label("Pengaturan", systemImage: "gearshape") }.tag(AppTab.settings)
        }
        .minimizingTabBar()
        .onChange(of: net.incoming?.id) { _, id in if id != nil { tab = .receive } }
        .alert("Terima file?", isPresented: Binding(get: { net.incoming != nil }, set: { _ in }), presenting: net.incoming) { _ in
            Button("Terima") { net.answer(true) }
            Button("Tolak", role: .cancel) { net.answer(false) }
        } message: { request in
            Text("\(request.entries.count) file dari \(request.from), \(formatSize(request.entries.reduce(0) { $0 + $1.size }))\n" + request.entries.prefix(5).map(\.path).joined(separator: "\n"))
        }
    }
}
