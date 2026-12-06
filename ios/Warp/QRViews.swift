import AVFoundation
import CoreImage.CIFilterBuiltins
import SwiftUI
import VisionKit

struct QRImage: View {
    let text: String
    var body: some View {
        if let image = make() {
            Image(uiImage: image).interpolation(.none).resizable().scaledToFit()
                .frame(maxWidth: 240).padding(8).background(.white, in: RoundedRectangle(cornerRadius: 12))
                .accessibilityLabel("QR pairing")
        }
    }
    private func make() -> UIImage? {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(text.utf8)
        guard let output = filter.outputImage?.transformed(by: CGAffineTransform(scaleX: 10, y: 10)),
              let image = CIContext().createCGImage(output, from: output.extent) else { return nil }
        return UIImage(cgImage: image)
    }
}

struct QRScannerSheet: View {
    let onText: (String) -> Bool
    @Environment(\.dismiss) private var dismiss
    @State private var allowed: Bool?
    @State private var note = "Arahkan kamera ke QR di layar penerima."

    var body: some View {
        NavigationStack {
            VStack {
                if allowed == true && DataScannerViewController.isSupported && DataScannerViewController.isAvailable {
                    Scanner { text in
                        if onText(text) { dismiss() } else { note = "QR itu bukan kode pairing Warp." }
                    }
                } else if allowed != nil {
                    ContentUnavailableView("Kamera tidak tersedia", systemImage: "camera",
                                           description: Text("Izinkan Kamera di Pengaturan, atau isi alamat dan kode secara manual."))
                }
                Text(note).font(.footnote).padding()
            }
            .navigationTitle("Scan QR")
            .toolbar { Button("Tutup") { dismiss() } }
            .task { allowed = await AVCaptureDevice.requestAccess(for: .video) }
        }
    }
}

private struct Scanner: UIViewControllerRepresentable {
    let found: (String) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(found) }
    func makeUIViewController(context: Context) -> DataScannerViewController {
        let controller = DataScannerViewController(recognizedDataTypes: [.barcode(symbologies: [.qr])], isHighlightingEnabled: true)
        controller.delegate = context.coordinator
        try? controller.startScanning()
        return controller
    }
    func updateUIViewController(_ controller: DataScannerViewController, context: Context) {}
    static func dismantleUIViewController(_ controller: DataScannerViewController, coordinator: Coordinator) { controller.stopScanning() }

    final class Coordinator: NSObject, DataScannerViewControllerDelegate {
        let found: (String) -> Void
        init(_ found: @escaping (String) -> Void) { self.found = found }
        func dataScanner(_ dataScanner: DataScannerViewController, didAdd addedItems: [RecognizedItem], allItems: [RecognizedItem]) {
            for case .barcode(let code) in addedItems { if let text = code.payloadStringValue { found(text); return } }
        }
    }
}
