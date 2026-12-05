# Warp untuk iOS
SwiftUI, iOS 17+, Liquid Glass di iOS 26+ (dibangun dengan Xcode 26 atau lebih baru).

## Di Mac
    brew install xcodegen
    cd ios && xcodegen generate && open Warp.xcodeproj
Pilih Team di Signing & Capabilities untuk menjalankan di iPhone.
Tes inti: `cd ios/WarpCore && swift test`

## Tanpa Mac
Workflow "Build dan Release" menghasilkan `Warp-iOS-unsigned.ipa` di Releases.
IPA itu harus ditandatangani dulu (mis. AltStore atau Sideloadly dengan Apple ID) sebelum bisa dipasang.
