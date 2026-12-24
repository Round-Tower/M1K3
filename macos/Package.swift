// swift-tools-version: 6.2
//
// M1K3 — Mac-native MVP.
// Multi-module Swift package consumed by the SwiftUI app shell (added at the UI
// phase). Business logic lives here so `swift test` drives the TDD loop without
// the Xcode/simulator storm — same split as the prior internal server package.
//
// Target platform is macOS 26 (Tahoe): SwiftUI Liquid Glass + on-device
// Foundation Models. Heavy deps (MLX, GRDB, WhisperKit, swift-sdk) are added
// per-phase as the modules that need them land, to keep early builds quick.
//
// Signed: Kev + claude-opus-4-8, 2026-06-06, Confidence 0.8, Prior: Unknown
// Review: Kev + claude-fable-5.1, 2026-09-07 — M1K3Screengrab target + tests (the App Store screengrab harness).
// Review: Kev + claude-fable-5.1, 2026-09-08 — M1K3Screengrab links M1K3Voice for the plates' open-mic transcriber.
// Review: Kev + claude-opus-5-5, 2026-10-02 — M1K3Voice depends on the dependency-free M1K3LogCore (voice logger via
// M1K3Log.logger(.voice), PR #471 round 2). Confidence 0.9.
// Review: Kev + claude-opus-5, 2026-09-11 — M1K3CLICore target + tests (the `m1k3` command-line client's
// Review: claude-opus-5-5, 2026-11-21 — M1K3MLX declares M1K3LogCore (MLXFailureLedger, the guard's record of MLX's message).
// pure half: argument parsing, JSON-RPC framing, the agent-notes block, and the per-client connect plans).
// Context: First Mac-native surface for M1K3. Scaffold begins with the pure,
// dependency-free knowledge primitives (VectorMath, RRFFusion) ported from
// the prior knowledge-server project so the foundation builds in seconds before MLX/GRDB enter the graph.
//  Review: Kev + claude-fable-5.1, 2026-09-07, Confidence 0.85 — Todos v1: new M1K3Todos target (GRDB only) +
//  tests; M1K3MCPKit depends on it for the todo value types.
//  Review: Kev + claude-opus-5, 2026-09-14, Confidence 0.85 — M1K3Chat (and its tests) depend on the
//  dependency-free M1K3LanguageModel: the PCC rung's policy + backend seam, used by ChatSession's PCC send path.
//  Review: Kev + claude-opus-5-5, 2026-10-07, Confidence 0.75 — WhisperKit 0.18.0 (`from: "0.15.0"`) → 1.1.0 (now
//  `argmax-oss-swift`, no swift-transformers) and swift-transformers 1.1.9 (`upToNextMinor 1.1.6`) → 1.3.4 (priority-queue BPE: Gemma tokenization
//  ~150× faster, ids identical). swift-jinja rides 2.3.6 → 2.5.1. Owed: voice launch check, gemma-4 tool smoke.
//  Review: Kev + claude-opus-5-5, 2026-10-07, Confidence 0.75 — mlx-swift-lm back to a TAG (3.32.3 = our ee673d6a
//  pin + 6 commits, carries #516) with mlx-swift 0.31.6 → 0.32.3 together (the tag requires it; 0.32.2 fixes a
//  deadlock + a leak, 0.32.3 the < 26.4 launch crash). Owed: the gemma-4 tool smoke + the voice launch check.
//  Review: Kev + claude-fable-5.1, 2026-10-10 — M1K3MLX declares MLXFast (already a transitive mlx-swift
//  product); no pin moves.
//  Review: Kev + claude-opus-5.5, 2026-10-27 — #711: new leaf M1K3Import (ChatGPT / Claude / OKF memory import over
//  the bridge + the three stores) and M1K3ImportTests; no new package dependency, no pin moves. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-27 — M1K3AnswerBlocks target + tests (#717: typed answer blocks,
//  a Foundation + SwiftUI leaf). No package dependency moves. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-27 — M1K3Voice depends on the M1K3AnswerBlocks leaf, so
//  SpeechTextPolish speaks typed blocks as sentences instead of reading their JSON. Confidence 0.8.
//  Open: Kev's taste call, not yet made — a Voice → leaf edge (the M1K3LogCore precedent) vs a duplicated
//  scanner in M1K3Voice with a cross-module equality pin. Retire this line when he rules.
//  Review: Kev + claude-opus-5.5, 2026-10-28 — the Open above is retired: Kev ruled on 10-27 for the Voice → leaf
//  edge (and one M1K3AnswerBlocks target, not a split UI target). No manifest change.
//  Review: Kev + claude-opus-5.5, 2026-11-16 — M1K3LiveActivity leaf (+ tests): the iPhone Live Activity's phase-only
//  state, dependency-free; M1K3Chat depends on it for TurnActivityPolicy. No package dependency moves. Confidence 0.8.
//  Review: claude-opus-5-5, 2026-11-19 — localisation Phase 0: defaultLocalization "en"; M1K3AnswerBlocks carries its own
//  Localizable.xcstrings and resolves with `bundle: .module` (the spike module; Xcode never pulls package keys into the
//  app's catalog). No package dependency moves. Confidence 0.8.
//  Review: claude-opus-5-5, 2026-11-19 — localisation Phase 0 (package slice): eleven more targets carry a
//  Localizable.xcstrings resource for their user-facing copy (Chat, Inference, Knowledge, MemoryViz, Heartbeat,
//  WhisperKit, Calls, Voice, and MLX / Avatar / Kokoro beside their existing resources). Each gains a Bundle.module
//  bundle the app shells embed; M1K3Knowledge's also lands beside the stdio M1K3MCP binary, which never reads its
//  strings. No dependency or product moves. Confidence 0.8.
//  Review: claude-opus-5-5, 2026-11-19 — M1K3ChatTests copies its Resources folder (the reply-language blind sets
//  read by ReplyLanguageBlindSetTests). Test-only; no dependency moves. Confidence 0.9.
//  Review: Kev + claude-opus-5-5, 2026-11-23 (share to M1K3, slice 2) — M1K3ShareInbox leaf (+ tests): the App Group
//  inbox the iPhone share extension drops into and the app claims from. Foundation + UniformTypeIdentifiers only, so
//  the extension (a tight memory ceiling) can link it. M1K3InferenceTests links it test-only to pin its file types
//  to the ＋ picker's. No package dependency moves. Confidence 0.8.
//  Review: Kev + claude-opus-5-5, 2026-11-28 — mlx-swift-lm 3.32.3 → 3.33.0 with mlx-swift 0.32.3 → 0.33.0 together
//  (the tag requires it): LFM3 text support for the Pocket audition, plus 0.33.0's sibling-array leak fix and the
//  zero-size asArray crash fix. kernelTag → mlx-swift-0.33 (one re-index per store). Owed: the gemma-4 tool smoke,
//  Lil/Big chateval controls, the voice launch check. Confidence 0.7 — upstream breaks are invisible to swift test.
//  Review: Kev + claude-opus-5-5, 2026-11-29 — swift-transformers floor 1.3.4 → 1.4.0 (#912's second pass: a resolve
//  without the lockfile could fall back to the tokenizer LFM3 refuses and that mis-tokenizes gemma tool blocks).
//  The 11-28 controls ran (docs/evals/2026-11-28-mlx-333). Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-12-17 — LiteRT-LM v0.20.1 for Gemma 4 E-series (ADR 0013): two pinned
//  binaryTargets (iOS framework, macOS dylib; url + checksum, not the upstream git repo, whose LFS mirror clone is
//  >600 MB), the Swift wrapper vendored verbatim as LiteRTLM (Vendor/LiteRTLM/PROVENANCE.md), and the M1K3LiteRT
//  library (+ tests) behind `#if canImport(LiteRTLM)`. No visionOS slice upstream, so visionOS builds skip it.
//  Owed before ship: arm64 thinning and mirroring the zips. Confidence 0.7 — the Swift API is Early Preview.
//  Review: Kev + claude-opus-5-5, 2026-12-18 — M1K3LiteRTTests declares M1K3MLX: LiteRTCatalogue now holds LiteRT's
//  pins as `WeightIntegrity.Pin`s, and its tests read Gemma4TemplateFix and PinnedWeights. No package dependency
//  moves. Confidence 0.9.

import Foundation
import PackageDescription

let package = Package(
    name: "M1K3",
    // Localisation Phase 0 (2026-11-19): a module with a Localizable.xcstrings resource gets its own
    // bundle and resolves its strings with `bundle: .module`. English, written in en-GB spelling.
    defaultLocalization: "en",
    // iOS/visionOS added for the multiplatform derisk spike (2026-07-06): the app
    // shell (M1K3App/) is still macOS-only, but the library graph is protocol-seam
    // first, so the products build for iOS 26 / visionOS 26 to prove portability
    // ahead of the shared adaptive shell. macOS stays the shipping surface.
    platforms: [.macOS(.v26), .iOS(.v26), .visionOS(.v26)],
    products: [
        .library(name: "M1K3LogCore", targets: ["M1K3LogCore"]),
        // The Live Activity's phase-only state + attributes. Foundation (and ActivityKit on iOS) only: the widget
        // extension links it under a ~30 MB ceiling and the Mac's Live Activities will reuse it.
        .library(name: "M1K3LiveActivity", targets: ["M1K3LiveActivity"]),
        // Share to M1K3 (iPhone): the App Group inbox the share extension writes and the app claims. Foundation-only:
        // the extension links it under a tight memory ceiling.
        .library(name: "M1K3ShareInbox", targets: ["M1K3ShareInbox"]),
        .library(name: "M1K3Knowledge", targets: ["M1K3Knowledge"]),
        .library(name: "M1K3Memory", targets: ["M1K3Memory"]),
        .library(name: "M1K3MemoryViz", targets: ["M1K3MemoryViz"]),
        .library(name: "M1K3Inference", targets: ["M1K3Inference"]),
        .library(name: "M1K3Agent", targets: ["M1K3Agent"]),
        .library(name: "M1K3LanguageModel", targets: ["M1K3LanguageModel"]),
        .library(name: "M1K3Eval", targets: ["M1K3Eval"]),
        .library(name: "M1K3KnowledgeTools", targets: ["M1K3KnowledgeTools"]),
        .library(name: "M1K3AgentTools", targets: ["M1K3AgentTools"]),
        .library(name: "M1K3Chat", targets: ["M1K3Chat"]),
        // Leaf bridge: adapts M1K3Memory's graph to M1K3Chat's
        // DistilledFactGraphWriting seam so chat memory auto-capture reaches the
        // temporal graph WITHOUT Chat↔Memory depending on each other. Shared by
        // both the macOS app and the iOS/visionOS shell.
        .library(name: "M1K3MemoryChatBridge", targets: ["M1K3MemoryChatBridge"]),
        // Memory import (#711): ChatGPT / Claude data exports and another M1K3's OKF
        // folder → proposals through the distiller's fence → accepted facts on the one
        // memory write path, conversations as cited knowledge, one-action forget by the
        // import's source tag. No shell links it yet (the drop target is its UI PR).
        .library(name: "M1K3Import", targets: ["M1K3Import"]),
        .library(name: "M1K3Voice", targets: ["M1K3Voice"]),
        .library(name: "M1K3MLX", targets: ["M1K3MLX"]),
        // The LiteRT-LM brain (Gemma 4 E-series on Google's engine, ADR 0013). macOS + iOS only.
        .library(name: "M1K3LiteRT", targets: ["M1K3LiteRT"]),
        .library(name: "M1K3WhisperKit", targets: ["M1K3WhisperKit"]),
        .library(name: "M1K3Calls", targets: ["M1K3Calls"]),
        .library(name: "M1K3Avatar", targets: ["M1K3Avatar"]),
        .library(name: "M1K3Kokoro", targets: ["M1K3Kokoro"]),
        // Exported for the app's in-process MCP host (the stdio executable
        // reaches the target directly; the app needs the product).
        .library(name: "M1K3MCPKit", targets: ["M1K3MCPKit"]),
        // The opt-in Agent Interaction Log store — conforms to M1K3MCPKit's
        // MCPCallLogSink, capturing full request+response text ONLY when the
        // app's Settings toggle is on. Separate target (not folded into
        // M1K3MCPKit) so the PII-bearing capture/persistence logic — and its
        // own GRDB store file — stays out of the tool-dispatch core.
        .library(name: "M1K3MCPLog", targets: ["M1K3MCPLog"]),
        // Launch-at-login policy (SMAppService seam) for the always-resident
        // menu-bar companion. Pure controller + thin ServiceManagement adapter.
        .library(name: "M1K3Launch", targets: ["M1K3Launch"]),
        // The App Store screengrab harness: an isolated data root, a fictional
        // demo persona seeded into the real stores, and the plate list the UI
        // test suites capture (marketing/app-store/CAPTURE-PLAN.md). Pure +
        // test-pinned; both shells wire it behind M1K3_SCREENGRAB=1.
        .library(name: "M1K3Screengrab", targets: ["M1K3Screengrab"]),
        // The review-panel router: turns a pasted link / dropped file into a
        // routed ReviewTarget. Pure + dependency-free; the QuickLook/WKWebView
        // renderers live in the app target (verify-by-run).
        .library(name: "M1K3Preview", targets: ["M1K3Preview"]),
        // Typed answer blocks (#717): the `m1k3-steps` / `m1k3-choices` fence
        // parser, the stream-safe segmenter, their spoken form, and the one
        // SwiftUI renderer both shells share. A leaf: Foundation + SwiftUI only.
        .library(name: "M1K3AnswerBlocks", targets: ["M1K3AnswerBlocks"]),
        // The `m1k3` command-line client's pure half: argument parsing, the
        // JSON-RPC frames it POSTs at the running app's loopback MCP server,
        // the AGENTS.md "M1K3 is the resident" block, the per-client connect
        // plans (which Settings also renders), and AskJobWire — the ask/poll
        // sentences M1K3MCPKit composes and the CLI reads back.
        // Foundation-only — the executable target owns URLSession, Process
        // and the filesystem.
        .library(name: "M1K3CLICore", targets: ["M1K3CLICore"]),
        // Diagnostics: privacy scrub + issue-report formatting for the secret-free
        // "Report an issue" flow. Pure + dependency-free so the redaction rules
        // are unit-pinned (a miss leaks PII).
        .library(name: "M1K3Diagnostics", targets: ["M1K3Diagnostics"]),
        // The heartbeat: the 2-hourly narrative pulse. Pure schedule/compose/
        // guard policies + its own GRDB store (separate file, capped, one-tap
        // Clear, excluded from diagnostics AND from memory distillation — a
        // pulse history must never become permanent memory-graph facts).
        .library(name: "M1K3Heartbeat", targets: ["M1K3Heartbeat"]),
        // Todos — one list, three sources (user / resident / visitor); pure
        // consent + ceiling policies, the grounding block, and a GRDB store.
        .library(name: "M1K3Todos", targets: ["M1K3Todos"]),
        // Brain at Home — the LAN brain-serving layer (TLS-PSK listener,
        // pairing, Bonjour advertiser, scoped LAN MCP route).
        .library(name: "M1K3BrainServe", targets: ["M1K3BrainServe"]),
        // The Local API: M1K3's brains for other apps on this Mac, in the wire shape OpenAI
        // clients speak. Pure policies + the loopback listener. No MCP dependency.
        .library(name: "M1K3LocalAPI", targets: ["M1K3LocalAPI"]),
        // Brain at Home — the shared wire (TLS-PSK channel, pairing payload)
        // + the CLIENT side: pairing ceremony, HTTP/SSE response parsing, the
        // NWConnection transport, and HomeBrainProvider (the Mac's brain as
        // an InferenceProvider on iOS/visionOS). No MCP dependency — the
        // mobile shell links this without the server stack.
        .library(name: "M1K3BrainLink", targets: ["M1K3BrainLink"]),
        // Pure model for the M1K3 screensaver (.saver): the M mark geometry, the
        // ambient rain sim, presence copy. Foundation-only so the sandboxed
        // legacyScreenSaver process links no app modules.
        .library(name: "M1K3ScreensaverCore", targets: ["M1K3ScreensaverCore"]),
    ],
    dependencies: [
        .package(url: "https://github.com/groue/GRDB.swift.git", from: "7.0.0"),
        // On-device embeddings + Gemma generation on Apple Silicon (Metal).
        // Same package family the prior knowledge-server ships MLXEmbedders from; isolated to the
        // M1K3MLX target so the heavy Metal build never touches the core tests.
        // upToNextMinor deliberately when on a tag: 3.x majors AND minors have
        // carried API + mlx-swift kernel changes (kernel change = embedder
        // re-index); bumps are probe-first, on purpose (see HuggingFaceBridge.swift).
        //
        // Back on a tag (3.31.4, cut 2026-06-30) after the 06-24 → 06-30 spell
        // pinned to main HEAD (40c2ff06, = PR #330's merge): tag 3.31.3 had no
        // Gemma 4 tool-call parser, so M1K3's big brain (gemma-4-e4b) was stuck
        // on the ReAct floor and reasoned into silence. 3.31.4 contains
        // everything the revision pin existed for — #183 (GemmaFunctionParser →
        // .gemma4), #330 (Gemma 4 E-series load fix), #225 (asyncEval prefill),
        // #327 (gemma4_unified) — 40c2ff06 is an ancestor, 11 commits behind
        // the tag. Verify-owed on any bump here: a gemma-4 NATIVE TOOL-CALL
        // smoke (not just load-and-generate) — tool-calling is the reason this
        // dependency moves.
        // Pinned to a main revision (2026-09-05, e3d4a20e, "Gemma4Text: expose
        // decoder layers as loraLayers") — moved from c97539da (2026-08-06) for
        // #516 (MTP rewind fix: rejected drafts never touch the sliding cache),
        // #533 (draft/verify logit-processor split), #514 (typed KV-cache
        // configuration; `newCache(parameters:)` now THROWS) and #575 (faster
        // cold loads). Still post-3.31.4 and untagged: revision-pin +
        // release-watch (the 2026-06 pattern), move back to a tag when one ships
        // carrying #516. Gemma-4 native tool-call smoke re-verified on this
        // revision the day it was pinned (6/6 native calls). MTP itself stays
        // parked — measured 0.73×/0.69×/1.24× on M1 Max at batch 1.
        // Moved 2026-09-26 to ee673d6a (main, 2026-09-22; e3d4a20e + 10, still
        // untagged) for #620 (MLX cache cleared on the FIRST generated token, not
        // token 256 — short replies stop leaving their prefill buffers pooled),
        // #584 (RotatingKVCache.trim wrap-aware instead of corrupting the ring),
        // #611 (the generation loop off Swift's cooperative pool) and #613 (the
        // streaming detokenizer stops re-emitting emoji/ZWJ/accent scalars).
        // Back on a TAG 2026-10-07: 3.32.3 = ee673d6a + 6 commits (carries #516); it
        // requires mlx-swift ≥ 0.32.3, so that pin moved with it (see below).
        // ⚠️ #548 adds cross-dialect tool-call recovery and rejects native calls
        // whose arguments miss the declared schema — the tool-call smoke is the
        // gate for this bump, not a formality.
        // Moved 2026-11-28 to 3.33.0 (tag, 2026-11-17) for LFM3 (`lfm3`, #750/#756), the Pocket
        // challenger; it requires mlx-swift 0.33.x, so that pin moved with it (a MINOR move:
        // kernelTag re-index, below). Owed: the gemma-4 tool smoke + the voice launch check.
        .package(url: "https://github.com/ml-explore/mlx-swift-lm.git", .upToNextMinor(from: "3.33.0")),
        // mlx-swift itself (MLX/MLXNN/MLXFFT/MLXFast) — mlx-swift-lm depends on
        // this but doesn't re-export its products, so M1K3Kokoro (which needs
        // the raw neural-net/FFT primitives for the vendored Kokoro port, not
        // mlx-swift-lm's LLM-loading machinery) declares it directly. SAME URL
        // mlx-swift-lm itself pins (`https://github.com/ml-explore/mlx-swift`,
        // no `.git` suffix) so SwiftPM resolves one copy, not two.
        .package(url: "https://github.com/ml-explore/mlx-swift", .upToNextMinor(from: "0.33.0")),
        // Downloader/Tokenizer for the MLX stack. 3.x removed the built-in HF
        // client; M1K3 bridges the small Downloader/TokenizerLoader protocols to
        // swift-transformers directly (the same HubApi the 2.x line used, cache
        // layout preserved; `cache: nil` at every HubApi — one store, no second
        // content-addressed copy). ≥ 1.3.2 for the priority-queue BPE: on 1.1.9 the
        // gemma-4 persona took 1,183 ms to tokenize, on 1.3.4 8 ms, same ids —
        // and every agent step re-tokenizes. WhisperKit 1.x no longer depends on
        // swift-transformers, so the old shared-pin constraint is gone.
        // ≥ 1.4.0 (2026-11-29): LFM3's loader refuses an earlier tokenizer (#397 ignore_merges, #398 code-point
        // Split), and 1.3.4 put a stray `▁` before `type` in every gemma-4 tool declaration (0/300 prompts matched
        // the Rust reference, 300/300 on 1.4.0; docs/evals/2026-11-29-swift-transformers-1.4).
        .package(url: "https://github.com/huggingface/swift-transformers", from: "1.4.0"),
        // Official MCP Swift SDK — the M1K3MCP stdio server exposes M1K3's
        // knowledge to Claude Desktop/Code as MCP tools.
        .package(url: "https://github.com/modelcontextprotocol/swift-sdk.git", from: "0.7.0"),
        // WhisperKit — high-accuracy on-device transcription (the P6 primary
        // engine). Heavy (CoreML + model download), so it's isolated to the
        // M1K3WhisperKit target; Apple Speech (system framework) is the
        // always-available fallback behind the same TranscriptionProvider seam.
        .package(url: "https://github.com/argmaxinc/WhisperKit.git", from: "1.1.0"),
    ],
    targets: [
        // The single source of truth for unified logging: the `app.m1k3`
        // subsystem + the category catalogue + LogPreview. DEPENDENCY-FREE on
        // purpose so every target (including the heavy MLX/Kokoro/WhisperKit
        // seams) can reference the constants without dragging in the agent
        // stack. The SubsystemGuard test scans the tree to enforce uniformity.
        .target(
            name: "M1K3LogCore",
            path: "Sources/M1K3LogCore"
        ),
        .target(
            name: "M1K3LiveActivity",
            path: "Sources/M1K3LiveActivity"
        ),
        .testTarget(
            name: "M1K3LiveActivityTests",
            // M1K3ScreensaverCore is TEST-ONLY: the Live Activity's face is a copy of its PixelFace grid, pinned here.
            dependencies: ["M1K3LiveActivity", "M1K3ScreensaverCore"],
            path: "Tests/M1K3LiveActivityTests"
        ),
        .target(
            name: "M1K3ShareInbox",
            path: "Sources/M1K3ShareInbox"
        ),
        .testTarget(
            name: "M1K3ShareInboxTests",
            dependencies: ["M1K3ShareInbox"],
            path: "Tests/M1K3ShareInboxTests"
        ),
        .testTarget(
            name: "M1K3LogCoreTests",
            dependencies: ["M1K3LogCore"],
            path: "Tests/M1K3LogCoreTests"
        ),
        // Screensaver pure core (Foundation-only): rain sim + M mark + presence.
        .target(
            name: "M1K3ScreensaverCore",
            path: "Sources/M1K3ScreensaverCore"
        ),
        .testTarget(
            name: "M1K3ScreensaverCoreTests",
            dependencies: ["M1K3ScreensaverCore"],
            path: "Tests/M1K3ScreensaverCoreTests"
        ),
        .target(
            name: "M1K3Knowledge",
            dependencies: [
                .product(name: "GRDB", package: "GRDB.swift"),
            ],
            path: "Sources/M1K3Knowledge",
            // Its user-facing copy (the kind labels; the stdio M1K3MCP binary never reads them), resolved with `bundle: .module`.
            resources: [.process("Resources/Localizable.xcstrings")]
        ),
        .testTarget(
            name: "M1K3KnowledgeTests",
            // M1K3Inference is a TEST-ONLY dep, the same pattern as
            // M1K3ChatTests → M1K3Eval and M1K3MLXTests → M1K3Chat.
            // ModelThinkingQuarantine must duplicate ReasoningSplit's reasoning
            // markers, because M1K3Knowledge deliberately does not depend on
            // M1K3Inference — and this PR's own defect four was two copies of a
            // marker list drifting apart unnoticed. A cross-module equality pin
            // here is what makes the duplication survivable; without it the
            // file's comment claiming it is "pinned by test" is just a wish
            // (caught in review, #119).
            dependencies: ["M1K3Knowledge", "M1K3Inference"],
            path: "Tests/M1K3KnowledgeTests"
        ),
        // The temporal memory graph: atomic facts + typed edges + recursive-CTE
        // traversal + supersession-over-time. SEPARATE store (own DB file,
        // consent lifecycle) from the RAG corpus; reuses M1K3Knowledge's proven
        // VectorMath/RRF/GroundingGate/EmbeddingService primitives. GRDB only —
        // no graph engine. This is the artifact a later "knows-me" LoRA distils.
        .target(
            name: "M1K3Memory",
            dependencies: [
                "M1K3Knowledge",
                .product(name: "GRDB", package: "GRDB.swift"),
            ],
            path: "Sources/M1K3Memory"
        ),
        .testTarget(
            name: "M1K3MemoryTests",
            dependencies: ["M1K3Memory", "M1K3Knowledge"],
            path: "Tests/M1K3MemoryTests"
        ),
        // The 3D memory constellation — RealityKit view over the pure
        // ConstellationModel (layout lives in M1K3Memory). RealityKit/SwiftUI are
        // system frameworks (no third-party dep), same as M1K3Avatar. The pure
        // geometry/palette helpers are unit-tested; the RealityView is verify-by-run.
        .target(
            name: "M1K3MemoryViz",
            dependencies: ["M1K3Memory"],
            path: "Sources/M1K3MemoryViz",
            // Its user-facing copy (the constellation's VoiceOver hint), resolved with `bundle: .module`.
            resources: [.process("Resources/Localizable.xcstrings")]
        ),
        .testTarget(
            name: "M1K3MemoryVizTests",
            dependencies: ["M1K3MemoryViz"],
            path: "Tests/M1K3MemoryVizTests"
        ),
        // Pluggable LLM runtime. The InferenceProvider protocol + router are
        // pure/testable; backends (Apple Foundation Models now, MLX/LiteRT
        // Gemma later) are thin adapters behind it. No external deps —
        // FoundationModels is a system framework on macOS 26.
        .target(
            name: "M1K3Inference",
            // M1K3LogCore only — the dependency-free logging catalogue. Added
            // 2026-08-09 because AppleFoundationModelsProvider (the Mini tier,
            // and the first-run default) had NO logger at all, so overflows,
            // guardrail refusals and daemon collapses were one silent empty
            // stream. This target stays otherwise dependency-free by design.
            dependencies: ["M1K3LogCore"],
            path: "Sources/M1K3Inference",
            // Its user-facing copy (download, onboarding and privacy-line copy), resolved with `bundle: .module`.
            resources: [.process("Resources/Localizable.xcstrings")]
        ),
        .testTarget(
            name: "M1K3InferenceTests",
            // M1K3ShareInbox is TEST-ONLY: its file types are pinned to the ＋ picker's (SharedFileIntakeTests).
            dependencies: ["M1K3Inference", "M1K3ShareInbox"],
            path: "Tests/M1K3InferenceTests"
        ),
        // Privacy scrub + issue-report formatting (no deps; the redaction rules
        // are the most test-worthy code in the report-an-issue feature).
        .target(
            name: "M1K3Diagnostics",
            path: "Sources/M1K3Diagnostics"
        ),
        .testTarget(
            name: "M1K3DiagnosticsTests",
            dependencies: ["M1K3Diagnostics"],
            path: "Tests/M1K3DiagnosticsTests"
        ),
        // Local agent: ReAct loop + tool protocol. Pure logic over the
        // InferenceProvider seam — tools are injected, so it tests against
        // fakes with no model. Knowledge-backed tools wire in at the app layer.
        .target(
            name: "M1K3Agent",
            dependencies: ["M1K3LogCore", "M1K3Inference", "M1K3LanguageModel"],
            path: "Sources/M1K3Agent"
        ),
        .testTarget(
            name: "M1K3AgentTests",
            dependencies: ["M1K3Agent", "M1K3LanguageModel"],
            path: "Tests/M1K3AgentTests"
        ),
        // The WWDC26 LanguageModel bridge (ADR 0001). Pure, dependency-free:
        // a local MIRROR of Apple's FoundationModels surface (retargets to the
        // real types on macOS 27) + the consent-gated escalation-ladder policy.
        // Buildable/runnable on Tahoe today; the real-provider executor lands
        // separately on M1K3Agent.
        .target(
            name: "M1K3LanguageModel",
            dependencies: [],
            path: "Sources/M1K3LanguageModel"
        ),
        .testTarget(
            name: "M1K3LanguageModelTests",
            dependencies: ["M1K3LanguageModel"],
            path: "Tests/M1K3LanguageModelTests"
        ),
        // The model-evals enclave (Phase 14). PURE, dependency-free: task-kind
        // fixtures + a deterministic heuristic scorer + the cross-brain report
        // matrix. Mirrors MemoryEvalFixtures — the scoring is unit-
        // tested off-device here; the model-running half rides the headless
        // self-test (M1K3_SELFTEST_CHATEVAL) because MLX needs the .app bundle.
        .target(
            name: "M1K3Eval",
            // ChatEvalScorer uses M1K3Inference.ThinkStripper (added #87). The
            // SwiftPM CLI build resolved this implicitly via the shared module
            // dir, but the strict Xcode/xcodegen graph needs it declared.
            dependencies: ["M1K3Inference"],
            path: "Sources/M1K3Eval",
            // The `vision` kind's images, drawn by tools/eval/make_vision_fixtures.swift.
            resources: [.copy("Resources/VisionFixtures")]
        ),
        .testTarget(
            name: "M1K3EvalTests",
            dependencies: ["M1K3Eval", "M1K3Inference"],
            path: "Tests/M1K3EvalTests"
        ),
        // Agent tools backed by the knowledge layer — the bridge that makes the
        // LocalAgent able to actually search M1K3's memory. Depends on both the
        // agent (AgentTool) and knowledge (KnowledgeStore) modules.
        .target(
            name: "M1K3KnowledgeTools",
            dependencies: ["M1K3Agent", "M1K3Knowledge"],
            path: "Sources/M1K3KnowledgeTools"
        ),
        .testTarget(
            name: "M1K3KnowledgeToolsTests",
            dependencies: ["M1K3KnowledgeTools", "M1K3Inference"],
            path: "Tests/M1K3KnowledgeToolsTests"
        ),
        // Self-contained agent tools: web search (DuckDuckGo), date/time, system
        // status. Depends on M1K3Agent (the AgentTool seam), M1K3Inference (the
        // HostPlatform device noun in tool descriptions), and M1K3Preview —
        // pure parsers/formatters tested against fixtures; network/IOKit
        // adapters stay thin. The app injects these into the chat agent;
        // M1K3Chat never links this.
        .target(
            name: "M1K3AgentTools",
            // M1K3LogCore declared explicitly (2026-08-09). Several files here
            // already imported it and compiled on the transitive path through
            // M1K3Agent — pre-existing, not introduced by this change, but it
            // works by accident and would break if M1K3Agent's own deps moved.
            dependencies: ["M1K3Agent", "M1K3Inference", "M1K3LogCore", "M1K3Preview"],
            path: "Sources/M1K3AgentTools"
        ),
        .testTarget(
            name: "M1K3AgentToolsTests",
            dependencies: ["M1K3AgentTools", "M1K3Agent", "M1K3Inference", "M1K3Preview"],
            path: "Tests/M1K3AgentToolsTests",
            resources: [.copy("Fixtures")]
        ),
        // RAG chat: embed → hybrid search → documents-first prompt → generate.
        // The grounded-answer brain. Depends on knowledge + inference, and on
        // M1K3Agent for the always-on tool-calling responder (AgentRAGResponder).
        .target(
            name: "M1K3Chat",
            dependencies: [
                "M1K3Knowledge", "M1K3Inference", "M1K3Agent",
                // The PCC rung's pure policy + backend seam (ADR 0006): the
                // PCC send path lives in ChatSession. Dependency-free module.
                "M1K3LanguageModel",
                // The Live Activity's phase vocabulary (TurnActivityPolicy decides when each shows).
                "M1K3LiveActivity",
                // Multi-conversation chat history (GRDBChatHistoryStore) —
                // M1K3Knowledge already links GRDB, so zero new build weight.
                .product(name: "GRDB", package: "GRDB.swift"),
            ],
            path: "Sources/M1K3Chat",
            // Its user-facing copy (notices, Keep's banner, intent and caption errors), resolved with `bundle: .module`.
            resources: [.process("Resources/Localizable.xcstrings")]
        ),
        .testTarget(
            name: "M1K3ChatTests",
            // M1K3KnowledgeTools/M1K3AgentTools are TEST-ONLY deps: the
            // self-query gate names those tools as strings (M1K3Chat cannot
            // link them — tools are injected by the app layer), so a pin test
            // guards the names against drift. Same pattern as M1K3MLXTests →
            // M1K3Chat (the 116-F1 cross-module equality pin).
            // M1K3Eval is TEST-ONLY for the same reason: the prompt-size
            // instrument's section markers (PromptMarker.live) are strings
            // duplicated out of M1K3Chat's rendered prompt, and M1K3Eval must
            // not depend on M1K3Chat. A pin test here renders the REAL prompt
            // and asserts every marker still matches, so a wording pass fails
            // loudly instead of silently zeroing a section in the report.
            dependencies: ["M1K3Chat", "M1K3KnowledgeTools", "M1K3AgentTools", "M1K3Eval", "M1K3LanguageModel"],
            path: "Tests/M1K3ChatTests",
            // The reply-language blind sets (ReplyLanguageBlindSetTests): a ratchet on Apple's recogniser.
            resources: [.copy("Resources")]
        ),
        // Leaf bridge (Chat + Memory only): DistilledFactGraphAdapter, the
        // Chat→graph dual-write. Nothing depends back on it but the two app
        // shells and the M1K3Import leaf, so it adds no cycle and leaks no heavy
        // deps (both closures are Foundation + GRDB). Relocated out of M1K3App so
        // iOS/visionOS reuse it.
        .target(
            name: "M1K3MemoryChatBridge",
            dependencies: ["M1K3Chat", "M1K3Memory"],
            path: "Sources/M1K3MemoryChatBridge"
        ),
        .testTarget(
            name: "M1K3MemoryChatBridgeTests",
            dependencies: ["M1K3MemoryChatBridge"],
            path: "Tests/M1K3MemoryChatBridgeTests"
        ),
        // Memory import (#711): the export parsers (pure, lenient) and the pipeline
        // that runs a parsed export through MemoryDistillationCoordinator's propose /
        // store split with the import's source tag. A leaf over the bridge and the
        // three stores; nothing depends back on it, and it links no MLX.
        .target(
            name: "M1K3Import",
            dependencies: ["M1K3MemoryChatBridge", "M1K3Chat", "M1K3Memory", "M1K3Knowledge", "M1K3LogCore"],
            path: "Sources/M1K3Import"
        ),
        .testTarget(
            name: "M1K3ImportTests",
            dependencies: ["M1K3Import", "M1K3MemoryChatBridge", "M1K3Chat", "M1K3Memory", "M1K3Knowledge"],
            path: "Tests/M1K3ImportTests"
        ),
        // Voice. TTS now (AVSpeech behind SpeechProvider; Kokoro later);
        // transcription (WhisperKit) joins this module in the heavy-dep session.
        // AVFoundation is a system framework — no third-party dep.
        .target(
            name: "M1K3Voice",
            // Leaves only: the voice logger comes from the shared catalogue
            // (M1K3LogCore) instead of a hand-built Logger(subsystem:category:), and
            // SpeechTextPolish speaks typed answer blocks as sentences through
            // M1K3AnswerBlocks (#717) — never M1K3Chat or M1K3Inference.
            // M1K3ObjCTry: the one ObjC shim, for the audio player's start (an NSException Swift cannot catch).
            dependencies: ["M1K3LogCore", "M1K3AnswerBlocks", "M1K3ObjCTry"],
            path: "Sources/M1K3Voice",
            // Its user-facing copy (voice character and tier copy), resolved with `bundle: .module`.
            resources: [.process("Resources/Localizable.xcstrings")]
        ),
        // The package's only Objective-C: one @try/@catch around a single framework call. No product:
        // it rides inside M1K3Voice.
        .target(
            name: "M1K3ObjCTry",
            path: "Sources/M1K3ObjCTry"
        ),
        .testTarget(
            name: "M1K3VoiceTests",
            dependencies: ["M1K3Voice"],
            path: "Tests/M1K3VoiceTests"
        ),
        // The heavy on-device backends, isolated here so nothing else links
        // MLX/Metal. MLXEmbeddingService conforms to EmbeddingService; the
        // MLXBrainProvider conforms to InferenceProvider — both swap in behind
        // the same seams the core already tests against fakes.
        .target(
            name: "M1K3MLX",
            dependencies: [
                "M1K3Knowledge",
                "M1K3Inference",
                // MLXFailureLedger: the guarded scope writes MLX's message down for the next report (2026-11-21).
                "M1K3LogCore",
                .product(name: "MLXEmbedders", package: "mlx-swift-lm"),
                .product(name: "MLXLLM", package: "mlx-swift-lm"),
                .product(name: "MLXLMCommon", package: "mlx-swift-lm"),
                // Vision spike (2026-07-14): MLXLLM's Gemma4Model strips vision
                // weights at load (`vision_tower`/`vision_embedder` sanitize) —
                // only MLXVLM's separate Gemma4 implementation actually consumes
                // UserInput.images. Both factories load the SAME HF checkpoint
                // (mlx-community/gemma-4-e4b-it-4bit) into a common ModelContainer
                // ChatSession is agnostic to; probe-first before touching the
                // production MLXBrainProvider load path.
                .product(name: "MLXVLM", package: "mlx-swift-lm"),
                // EmbeddingGemma2.swift calls MLXFast's rmsNorm / attention directly
                // (the dependency scan flagged the undeclared edge, 2026-10-10).
                .product(name: "MLXFast", package: "mlx-swift"),
                .product(name: "Transformers", package: "swift-transformers"),
            ],
            path: "Sources/M1K3MLX",
            // The vendored canonical gemma-4 chat template (Google's 2026-07-09
            // fix) — installed over stale mlx-community snapshots by
            // Gemma4TemplateFix before the integrity scan runs.
            resources: [
                .copy("Resources/gemma4-chat-template-canonical.jinja"),
                // E4B's (Google, 2026-07-15) — a different file from 12B's.
                .copy("Resources/gemma4-e4b-chat-template-canonical.jinja"),
                // The integrity sentences a person reads, resolved with `bundle: .module`.
                .process("Resources/Localizable.xcstrings"),
            ]
        ),
        .testTarget(
            name: "M1K3MLXTests",
            dependencies: [
                "M1K3MLX",
                "M1K3Knowledge",
                "M1K3Inference",
                "M1K3Chat", // HistoryBudgetPolicy ↔ MLXBrainProvider default-cap equality pin (116-F1)
                .product(name: "Transformers", package: "swift-transformers"),
            ],
            path: "Tests/M1K3MLXTests",
            // EmbeddingGemma 2 reference vectors (Stream C) — the port's target numbers.
            resources: [.copy("Fixtures")]
        ),
        // LiteRT-LM (Google, Apache-2.0): the second inference engine, for Gemma 4 E-series brains only
        // (ADR 0013, 2026-12-17). Taken WITHOUT the upstream git repo, whose SwiftPM checkout is a >600 MB
        // git-lfs mirror clone: the release XCFrameworks by URL + checksum, and the Swift wrapper vendored
        // verbatim from the same tag (Vendor/LiteRTLM/PROVENANCE.md says how to move it). macOS + iOS only:
        // upstream ships no visionOS slice. The Mac slice is a universal 141 MB dylib; the iOS device slice
        // a 47.6 MB dynamic framework. Only an eval build of the Mac app links M1K3LiteRT (project.yml includes
        // project.litert.yml when M1K3_LITERT=YES, which tools/eval/build_eval_app.py sets); shipping builds don't.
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
            // Upstream's own language mode: the wrapper is vendored byte-for-byte, never edited here.
            swiftSettings: [.swiftLanguageMode(.v5)]
        ),
        .target(
            name: "M1K3LiteRT",
            dependencies: [
                "M1K3Inference",
                "M1K3MLX",
                .target(name: "LiteRTLM", condition: .when(platforms: [.macOS, .iOS])),
                .product(name: "MLXLMCommon", package: "mlx-swift-lm"),
                // Gemma4MessageGenerator: the same message shape the MLX gemma-4 processor renders.
                .product(name: "MLXVLM", package: "mlx-swift-lm"),
            ],
            path: "Sources/M1K3LiteRT"
        ),
        .testTarget(
            name: "M1K3LiteRTTests",
            // M1K3MLX: the pin tests judge LiteRTCatalogue's template pin by Gemma4TemplateFix and check that no
            // LiteRT pin is in PinnedWeights.
            dependencies: ["M1K3LiteRT", "M1K3Inference", "M1K3MLX"],
            path: "Tests/M1K3LiteRTTests"
        ),
        // MCP server library: knowledge-tool handlers (pure, testable) + the
        // stdio server wiring. Split from the executable so the tools can be
        // unit-tested (executable targets are awkward to @testable import).
        .target(
            name: "M1K3MCPKit",
            dependencies: [
                "M1K3Knowledge",
                "M1K3Memory",
                "M1K3Todos",
                // AskJobWire — the submit-and-poll SENTENCES shared with the
                // `m1k3` CLI that reads them back. Foundation-only, so this
                // costs the server nothing but kills a silent-reword bug.
                "M1K3CLICore",
                .product(name: "MCP", package: "swift-sdk"),
            ],
            path: "Sources/M1K3MCPKit"
        ),
        .testTarget(
            name: "M1K3MCPKitTests",
            dependencies: ["M1K3MCPKit", "M1K3Knowledge", "M1K3Memory", "M1K3Todos"],
            path: "Tests/M1K3MCPKitTests"
        ),
        // The thin executable Claude Desktop/Code spawns — just runs the server.
        .executableTarget(
            name: "M1K3MCP",
            dependencies: ["M1K3MCPKit"],
            path: "Sources/M1K3MCP"
        ),
        // The Agent Interaction Log: an MCPCallLogSink that persists every MCP
        // tool call (request + response) to its own GRDB store, opt-in and
        // capped at the newest 500 rows. See ConversationLogStore.swift for the
        // full design rationale.
        .target(
            name: "M1K3MCPLog",
            dependencies: [
                "M1K3MCPKit",
                .product(name: "GRDB", package: "GRDB.swift"),
            ],
            path: "Sources/M1K3MCPLog"
        ),
        .testTarget(
            name: "M1K3MCPLogTests",
            dependencies: ["M1K3MCPLog", "M1K3MCPKit"],
            path: "Tests/M1K3MCPLogTests"
        ),
        // Brain at Home: the LAN inference/service layer — pure pairing state
        // machine, tool-palette scoping, route/request/SSE-frame policies
        // (all TDD-fast), plus the TLS-PSK NWListener shell + dnssd advertiser
        // (verify-by-launch, mirroring LocalMCPHTTPServer's split). Mechanism
        // per scratch/brain-at-home/spikes/RESULTS.md: TLS 1.2 pinned +
        // ECDHE_PSK 0xD001 (1.3 external-PSK doesn't handshake on this OS).
        .target(
            name: "M1K3BrainServe",
            dependencies: [
                "M1K3LogCore",
                "M1K3MCPKit", // HTTPWireCodec + the scoped MCP session reuse
                "M1K3BrainLink", // the shared TLS-PSK wire (PSKCredential, BrainServeTLS)
            ],
            path: "Sources/M1K3BrainServe"
        ),
        .target(
            name: "M1K3LocalAPI",
            dependencies: ["M1K3Inference", "M1K3LogCore"],
            path: "Sources/M1K3LocalAPI"
        ),
        .testTarget(
            name: "M1K3LocalAPITests",
            dependencies: ["M1K3LocalAPI", "M1K3Inference"],
            path: "Tests/M1K3LocalAPITests"
        ),
        .testTarget(
            name: "M1K3BrainServeTests",
            dependencies: ["M1K3BrainServe", "M1K3BrainLink", "M1K3MCPKit"],
            path: "Tests/M1K3BrainServeTests"
        ),
        // Brain at Home, the other end of the wire: shared TLS-PSK channel +
        // pairing payload (both ends), and the client — ceremony, HTTP/SSE
        // parsing, NWConnection transport, HomeBrainProvider. Deliberately
        // MCP-free so the mobile shell can link it lean; the loopback
        // integration tests borrow the real listener from M1K3BrainServe.
        .target(
            name: "M1K3BrainLink",
            dependencies: [
                "M1K3LogCore",
                "M1K3Inference", // HomeBrainProvider conforms to the seam
            ],
            path: "Sources/M1K3BrainLink"
        ),
        .testTarget(
            name: "M1K3BrainLinkTests",
            dependencies: ["M1K3BrainLink", "M1K3BrainServe"],
            path: "Tests/M1K3BrainLinkTests"
        ),
        // The heartbeat: pure pulse policies (schedule/quiet-hours/skip,
        // deterministic digest composer, narrative validator) + a capped GRDB
        // store mirroring ConversationLogStore's idioms. The model render and
        // the scheduler EFFECT live in the app target; this target stays
        // fast-testable.
        .target(
            name: "M1K3Heartbeat",
            dependencies: [
                "M1K3LogCore",
                .product(name: "GRDB", package: "GRDB.swift"),
            ],
            path: "Sources/M1K3Heartbeat",
            // Its user-facing copy (the pulse filter-chip labels), resolved with `bundle: .module`.
            resources: [.process("Resources/Localizable.xcstrings")]
        ),
        .testTarget(
            name: "M1K3HeartbeatTests",
            // M1K3Todos is a TEST-only edge: PulseTailTests pins the two
            // tail parsers (PulseAskLine here, TodoProposalLine there) working as the
            // app composes them. The products stay uncoupled.
            dependencies: ["M1K3Heartbeat", "M1K3Todos"],
            path: "Tests/M1K3HeartbeatTests"
        ),
        // Todos: the item model, TodoConsentPolicy (only the user accepts or
        // closes), ProposalCeiling (the resident holds ≤3 pending), the chat
        // grounding block, the heartbeat TODO-line extractor, and a GRDB store
        // in HeartbeatStore's idioms. App wiring (store path, MCP handlers,
        // heartbeat hook) lives in the app target.
        .target(
            name: "M1K3Todos",
            dependencies: [
                "M1K3LogCore",
                .product(name: "GRDB", package: "GRDB.swift"),
            ],
            path: "Sources/M1K3Todos"
        ),
        .testTarget(
            name: "M1K3TodosTests",
            dependencies: ["M1K3Todos"],
            path: "Tests/M1K3TodosTests"
        ),
        // Launch-at-login. The LaunchAtLogin policy is pure (TDD against a fake);
        // SMAppServiceLoginItem wraps the system ServiceManagement framework
        // (no third-party dep) and is verify-by-launch (needs a registered bundle).
        .target(
            name: "M1K3Launch",
            path: "Sources/M1K3Launch"
        ),
        // Screengrab harness (see the products list). Depends on the three
        // stores it seeds; NO app-shell or MLX weight.
        .target(
            name: "M1K3Screengrab",
            dependencies: ["M1K3Chat", "M1K3Memory", "M1K3Knowledge", "M1K3Voice"],
            path: "Sources/M1K3Screengrab"
        ),
        .testTarget(
            name: "M1K3ScreengrabTests",
            dependencies: ["M1K3Screengrab", "M1K3Chat", "M1K3Memory", "M1K3Knowledge", "M1K3Voice"],
            path: "Tests/M1K3ScreengrabTests"
        ),
        .testTarget(
            name: "M1K3LaunchTests",
            dependencies: ["M1K3Launch"],
            path: "Tests/M1K3LaunchTests"
        ),
        // The review-panel router (ReviewTarget + ReviewTargetResolver). PURE,
        // dependency-free: file existence + home dir are injected so it tests
        // off-device. The QuickLook/WKWebView views are app-target glue.
        .target(
            name: "M1K3Preview",
            path: "Sources/M1K3Preview"
        ),
        .testTarget(
            name: "M1K3PreviewTests",
            dependencies: ["M1K3Preview"],
            path: "Tests/M1K3PreviewTests"
        ),
        // Typed answer blocks (#717). A LEAF on purpose: M1K3Voice speaks the
        // blocks (SpeechTextPolish) and may not import M1K3Chat, and the shells
        // render them through ReadingText. The parser, segmenter and speech are
        // pure and unit-tested; the SwiftUI cards are verify-by-launch (the
        // M1K3MemoryViz precedent for a view inside a Sources target).
        .target(
            name: "M1K3AnswerBlocks",
            path: "Sources/M1K3AnswerBlocks",
            // Its card and VoiceOver words (AnswerBlockText), resolved with `bundle: .module`.
            resources: [.process("Resources/Localizable.xcstrings")]
        ),
        .testTarget(
            name: "M1K3AnswerBlocksTests",
            dependencies: ["M1K3AnswerBlocks"],
            path: "Tests/M1K3AnswerBlocksTests"
        ),
        // The CLI's pure half (see the products list). Foundation-only and
        // dependency-free BY DESIGN: `m1k3` is a thin client of the running
        // app, so nothing here may drag MLX, GRDB or the MCP SDK into a
        // command-line binary that has to start in milliseconds.
        .target(
            name: "M1K3CLICore",
            path: "Sources/M1K3CLICore"
        ),
        .testTarget(
            name: "M1K3CLICoreTests",
            dependencies: ["M1K3CLICore"],
            path: "Tests/M1K3CLICoreTests"
        ),
        // Call intelligence — the model-AGNOSTIC seam (this is the reusable IP, per
        // the challenger pass): batch-transcription + diarization + summarization
        // protocols, the pure DiarizationAligner, and a two-stage summary pipeline.
        // Concrete engines (WhisperKit-batch, FluidAudio, Gemma-shadow) plug in
        // behind the protocols; none are linked here. Depends on M1K3Inference for
        // the summary tier and M1K3Knowledge so finished calls become graph nodes.
        .target(
            name: "M1K3Calls",
            dependencies: [
                "M1K3Inference",
                "M1K3Knowledge",
                .product(name: "GRDB", package: "GRDB.swift"),
            ],
            path: "Sources/M1K3Calls",
            // Its user-facing copy (the recorder and writer errors), resolved with `bundle: .module`.
            resources: [.process("Resources/Localizable.xcstrings")]
        ),
        .testTarget(
            name: "M1K3CallsTests",
            dependencies: [
                "M1K3Calls", "M1K3Knowledge", "M1K3Inference", "M1K3Eval",
                .product(name: "GRDB", package: "GRDB.swift"),
            ],
            path: "Tests/M1K3CallsTests"
        ),
        // WhisperKit transcription, isolated like M1K3MLX so only this target
        // (and the app) link the heavy CoreML/model machinery. Conforms to
        // M1K3Voice's TranscriptionProvider.
        .target(
            name: "M1K3WhisperKit",
            dependencies: [
                "M1K3Voice",
                // M1K3Calls owns the BatchTranscriptionProvider seam + CallTranscriptSegment
                // that WhisperKitBatchTranscriber conforms to / produces (light deps only).
                "M1K3Calls",
                // M1K3Inference owns SingleFlightLoader — coalesces concurrent model
                // loads so a preload racing the first transcribe shares ONE download.
                "M1K3Inference",
                .product(name: "WhisperKit", package: "WhisperKit"),
            ],
            path: "Sources/M1K3WhisperKit",
            // Its user-facing copy (the speech-model picker names), resolved with `bundle: .module`.
            resources: [.process("Resources/Localizable.xcstrings")]
        ),
        .testTarget(
            name: "M1K3WhisperKitTests",
            // M1K3Eval: the speech-to-text eval's scorer (SpeechToTextEvalTests, gated M1K3_STT_EVAL=1).
            dependencies: ["M1K3WhisperKit", "M1K3Voice", "M1K3Calls", "M1K3Eval"],
            path: "Tests/M1K3WhisperKitTests"
        ),
        // Avatar companion: pure types (emotion, activity, state, tool→emotion
        // mapping, animation resolver) + RealityKit view + Observable controller.
        // RealityKit/SwiftUI are system frameworks — no third-party dep.
        .target(
            name: "M1K3Avatar",
            path: "Sources/M1K3Avatar",
            // Per-clip companion USDZs (Fox v1; more are a folder + spec). Copied
            // verbatim — RealityKit loads them via Bundle.module at the app layer.
            // SoundEffects: short UI earcons (AVAudioPlayer via Bundle.module).
            resources: [.copy("Companions"), .copy("SoundEffects"), .process("Resources/Localizable.xcstrings")]
        ),
        .testTarget(
            name: "M1K3AvatarTests",
            // M1K3Inference is test-only here: the chord-gap test reads OnboardingVoiceLine.delayAfterChord
            // against the rendered chord.
            dependencies: ["M1K3Avatar", "M1K3Inference"],
            path: "Tests/M1K3AvatarTests"
        ),
        // M1K3 Voice — the premium neural TTS tier (Kokoro). Isolated like
        // M1K3MLX/M1K3WhisperKit so only this target (and the app) links the
        // heavy backend + G2P phonemizer. Backend swapped 2026-07-18: ONNX
        // Runtime → pure MLX (a vendored StyleTTS2/Kokoro port under
        // Sources/M1K3Kokoro/MLX/Vendored/, MIT, Blaizzy/mlx-audio-swift) — the
        // visionOS unlock, since onnxruntime-swift-package-manager had no xrOS
        // slice. Conforms to M1K3Voice's SpeechProviderWithLifecycle and
        // M1K3Inference's ModelPreloading.
        .target(
            name: "M1K3Kokoro",
            dependencies: [
                "M1K3LogCore", "M1K3Voice", "M1K3Inference",
                .product(name: "MLX", package: "mlx-swift"),
                .product(name: "MLXNN", package: "mlx-swift"),
                .product(name: "MLXFFT", package: "mlx-swift"),
                .product(name: "MLXFast", package: "mlx-swift"),
                .product(name: "MLXLMCommon", package: "mlx-swift-lm"),
            ],
            path: "Sources/M1K3Kokoro",
            // The vendoring paper trail (MLX/Vendored/README.md + LICENSE) isn't
            // Swift source and isn't a runtime resource — exclude it explicitly so
            // SwiftPM doesn't warn about unhandled files on every build.
            exclude: ["MLX/Vendored/README.md", "MLX/Vendored/LICENSE"],
            resources: [.copy("Resources/g2p-en-gb.deflate"), .process("Resources/Localizable.xcstrings")]
        ),
        .testTarget(
            name: "M1K3KokoroTests",
            dependencies: ["M1K3Kokoro", "M1K3Inference"],
            path: "Tests/M1K3KokoroTests"
        ),
    ]
)
