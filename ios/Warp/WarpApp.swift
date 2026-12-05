import SwiftUI

@main
struct WarpApp: App {
    @State private var selection = SelectionModel()
    @AppStorage("appearance") private var appearance = Appearance.system

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(selection)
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
    }
}
