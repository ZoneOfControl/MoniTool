// swift-tools-version:5.9
import PackageDescription

let package = Package(
    name: "MoniToolAgent",
    platforms: [.macOS(.v13)],
    targets: [
        // Low-level readers (SMC, HID sensors, IOReport, libproc, IOKit, CoreAudio) in plain C.
        .target(
            name: "CMacSys",
            linkerSettings: [
                .linkedFramework("IOKit"),
                .linkedFramework("CoreFoundation"),
                .linkedFramework("CoreAudio"),
                .linkedFramework("AudioToolbox"),
            ]
        ),
        .executableTarget(
            name: "MoniToolAgent",
            dependencies: ["CMacSys"],
            linkerSettings: [
                .linkedFramework("AppKit"),
                .linkedFramework("Network"),
                .linkedFramework("ServiceManagement"),
                .linkedFramework("ApplicationServices"),
            ]
        ),
    ]
)
