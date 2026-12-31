// swift-tools-version:5.10
import PackageDescription

// Offline edition: speech is recognized on this Mac by Telegram's tinyasr (Rust, Apache-2.0), linked as the
// static library vendor/tinyasr/lib/libtinyasr.a that scripts/build-tinyasr.sh builds.
let tinyasrLib = Context.packageDirectory + "/vendor/tinyasr/lib"

let package = Package(
    name: "PersianDictation",
    platforms: [.macOS(.v13)],
    targets: [
        .target(
            name: "CTinyAsr",
            path: "Sources/CTinyAsr"
        ),
        .executableTarget(
            name: "PersianDictation",
            dependencies: ["CTinyAsr"],
            path: "Sources/PersianDictation",
            linkerSettings: [.unsafeFlags(["-L", tinyasrLib])]
        ),
    ]
)
