// Liquid Glass hanya untuk lapisan kontrol (tombol, bar), bukan untuk isi seperti daftar file.
import SwiftUI

extension View {
    @ViewBuilder func minimizingTabBar() -> some View {
        if #available(iOS 26.0, *) { tabBarMinimizeBehavior(.onScrollDown) } else { self }
    }
    @ViewBuilder func primaryAction() -> some View {
        if #available(iOS 26.0, *) { buttonStyle(.glassProminent) } else { buttonStyle(.borderedProminent) }
    }
    @ViewBuilder func secondaryAction() -> some View {
        if #available(iOS 26.0, *) { buttonStyle(.glass) } else { buttonStyle(.bordered) }
    }
}

/// Mengelompokkan elemen kaca agar dirender dan menyatu dengan benar di iOS 26+.
struct GlassGroup<Content: View>: View {
    @ViewBuilder var content: Content
    var body: some View {
        if #available(iOS 26.0, *) { GlassEffectContainer(spacing: 12) { content } } else { content }
    }
}

struct AuroraBackground: View {
    var body: some View {
        LinearGradient(colors: [Color.accentColor.opacity(0.22), Color(.systemGroupedBackground)], startPoint: .top, endPoint: .center)
            .background(Color(.systemGroupedBackground))
            .ignoresSafeArea()
    }
}
