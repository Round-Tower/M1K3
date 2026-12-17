// swift-tools-version: 6.0
// Scratch spike (2026-12-17): LiteRT-LM 0.20.1 linked the way a product would take it without
// cloning the upstream repo: the release XCFramework by URL + checksum, and the Apache-2.0 Swift
// wrapper vendored verbatim from the v0.20.1 tag (Vendor/LiteRTLM, LICENSE beside it).
import PackageDescription

let package = Package(
    name: "LiteRTProbe",
    platforms: [.macOS(.v15), .iOS(.v17)],
    targets: [
        .binaryTarget(
            name: "CLiteRTLM",
            url: "https://github.com/google-ai-edge/LiteRT-LM/releases/download/v0.20.1/CLiteRTLM.xcframework.zip",
            checksum: "f7f688d9e76d3648a947f1fa750b4435798fedb6aa15d02df617ead4ef5c9d28"
        ),
        .binaryTarget(
            name: "CLiteRTLM_mac",
            url: "https://github.com/google-ai-edge/LiteRT-LM/releases/download/v0.20.1/CLiteRTLM_mac.xcframework.zip",
            checksum: "218b155de9ec297c208033d53644250f535daba7f2338e7830eac4f7c8315095"
        ),
        .target(
            name: "LiteRTLM",
            dependencies: [
                .target(name: "CLiteRTLM", condition: .when(platforms: [.iOS])),
                .target(name: "CLiteRTLM_mac", condition: .when(platforms: [.macOS])),
            ],
            path: "Vendor/LiteRTLM",
            exclude: ["LICENSE", "PROVENANCE.md"],
            swiftSettings: [.swiftLanguageMode(.v5)]
        ),
        .executableTarget(
            name: "LiteRTProbe",
            dependencies: ["LiteRTLM"],
            swiftSettings: [.swiftLanguageMode(.v5)]
        ),
    ]
)
