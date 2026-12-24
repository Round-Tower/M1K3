# Vendor/LiteRTLM — provenance

The Swift wrapper of Google's LiteRT-LM, copied **byte-for-byte** from
`google-ai-edge/LiteRT-LM` at tag **v0.20.1** (`swift/*.swift`, minus the tests,
`BUILD`, `Info.plist` and the `apple_fm` adapter). Licence: Apache License 2.0,
`LICENSE` beside this file, unmodified. Nothing in this folder is edited here.
`../.swiftformat` excludes this folder, because the pre-commit hook formats every
staged Swift file and would otherwise rewrite these on commit (it did, once).
SwiftLint's `included` list leaves `Vendor/` out of full-repo lint; the hook still
prints warnings for these files when they are staged, and they are upstream's.

The native engine it calls is not vendored: `Package.swift` fetches the release
XCFrameworks of the same tag by URL and SHA-256 (`CLiteRTLM` for iOS,
`CLiteRTLM_mac` for macOS). The upstream repo is not a package dependency
because SwiftPM's checkout of it is a git-lfs mirror clone of more than 600 MB
(measured 2026-12-17), which every CI run would pay.

Why not the `LiteRTLMFoundationModels` adapter (`swift/apple_fm`): at v0.20.1 it
does not compile on Xcode 27 (upstream issue #4685, still open: its LiteRTSegments.swift uses
`Transcript.CustomSegment`, which the GM SDK removed; `main` has dropped that file, no tag has yet),
and it replays one prior exchange, cuts tool output to 240 characters and allows
two tool rounds. M1K3 drives LiteRT's `Conversation` behind its own seam instead
(ADR 0013).

## Moving to a new tag

1. Read the release notes and the diff of `swift/` between the two tags.
2. Copy the same file list from the new tag; check each against
   `gh api repos/google-ai-edge/LiteRT-LM/contents/swift/<file>?ref=<tag>`.
3. Update both `.binaryTarget` URLs and checksums in `Package.swift`
   (`swift package compute-checksum <zip>`), and the tag above.
4. Build the eval app and run the LiteRT smoke (`macos/docs/evals/2026-12-17-litert-gemma/README.md`).

Copied 2026-12-17 (Kev + claude-opus-5-5).
