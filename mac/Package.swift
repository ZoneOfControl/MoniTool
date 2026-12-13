// swift-tools-version:5.9
import PackageDescription

// MoniTool Agent for macOS: a menu-bar app that speaks the same protocol as the Windows agent (docs/PROTOCOL.md).
// Built into MoniTool.app by build.sh (on a Mac or on GitHub Actions).
let package = Package(
    name: "MoniToolAgent",
    platforms: [.macOS(.v13)],
    targets: [
        .executableTarget(
            name: "MoniToolAgent",
            path: "Sources/MoniToolAgent",
            linkerSettings: [
                .linkedFramework("AppKit"),
                .linkedFramework("IOKit"),
                .linkedFramework("CoreAudio"),
                .linkedFramework("AudioToolbox"),
                .linkedFramework("Network"),
                .linkedFramework("ServiceManagement"),
                .linkedFramework("ApplicationServices"),
            ]
        ),
    ]
)
