// swift-tools-version: 6.2
//
// M1K3LocalModel: a small client for M1K3's Local API, for other Mac apps.
// It reaches the brain M1K3 has loaded over the loopback API the user has
// switched on, and on macOS 27 it is also a Foundation Models `LanguageModel`,
// so an app can write `LanguageModelSession(model: M1K3LocalModel(apiKey: key))`.
//
// It depends on nothing but Foundation (and FoundationModels where the SDK has
// the macOS 27 protocol), so linking it never pulls in M1K3's own package.
//
// Signed: Kev + claude-opus-5.5, 2026-12-17, Confidence 0.7, Prior: none (new file)

import PackageDescription

let package = Package(
    name: "M1K3LocalModel",
    platforms: [.macOS(.v26)],
    products: [
        .library(name: "M1K3LocalModel", targets: ["M1K3LocalModel"]),
    ],
    targets: [
        .target(name: "M1K3LocalModel"),
        .testTarget(name: "M1K3LocalModelTests", dependencies: ["M1K3LocalModel"]),
    ],
    swiftLanguageModes: [.v6]
)
