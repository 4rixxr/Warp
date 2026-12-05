// swift-tools-version:5.9
import PackageDescription
let package = Package(
    name: "WarpCore",
    platforms: [.iOS(.v17), .macOS(.v14)],
    products: [.library(name: "WarpCore", targets: ["WarpCore"])],
    targets: [
        .target(name: "WarpCore"),
        .testTarget(name: "WarpCoreTests", dependencies: ["WarpCore"]),
    ]
)
