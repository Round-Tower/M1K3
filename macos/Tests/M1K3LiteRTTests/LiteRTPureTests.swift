//
//  LiteRTPureTests.swift
//  M1K3LiteRTTests
//
//  The pure halves of the LiteRT-LM brain (ADR 0013): the pinned catalogue, the
//  prompt-delta rule a tool session sends by, and the thought-channel re-wrap that
//  makes a LiteRT stream read like the MLX gemma-4 stream downstream.
//
//  Signed: Kev + claude-opus-5-5, 2026-12-17, Confidence 0.8. Prior: Unknown (new file).
//  Context: the 2026-12-17 spike (~/Development/scratch/litert-spike) showed a pass-through
//  template feeds M1K3's own Gemma 4 render to LiteRT byte for byte, tool calls come back as
//  raw gemma-4 dialect text, and thought text arrives on a separate "thought" channel.
//  Review: Kev + claude-opus-5-5, 2026-12-18 — the window tests follow the 16K default: unset or unreadable
//  resolves to `LiteRTWindow.standard` (16,384), the provider's default window is that standard, and 32,000
//  stays the ceiling and the clamp. Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-12-18 — LiteRTPinTests: each bundle pin is the catalogue's own fields; each
//  tokenizer pin is exactly tokenizer.json, tokenizer_config.json, the healed chat_template.jinja and the model's
//  config.json at the pinned revision (values as literals); the template pin is judged by Gemma4TemplateFix's
//  canonical bytes; and no LiteRT pin is in PinnedWeights. Confidence 0.85.

import Foundation
import M1K3Inference
@testable import M1K3LiteRT
import M1K3MLX
import Testing

struct LiteRTCatalogueTests {
    @Test("both Gemma 4 E-series bundles resolve by repo id, pinned to the 2026-12-14 files")
    func resolvesPinnedEntries() throws {
        let e4b = try #require(LiteRTCatalogue.model(for: "litert-community/gemma-4-E4B-it-litert-lm"))
        #expect(e4b.file == "gemma-4-E4B-it.litertlm")
        #expect(e4b.revision == "80a37bb066c198b9464c839124b8541c33d5463f")
        #expect(e4b.sha256 == "5fe10535721076d52470ace26f54952b1648fbbaf5e56f707e5432a74dc5bd1d")
        #expect(e4b.bytes == 3_486_040_064)
        #expect(e4b.seesImages)

        let e2b = try #require(LiteRTCatalogue.model(for: "litert-community/gemma-4-E2B-it-litert-lm"))
        #expect(e2b.file == "gemma-4-E2B-it.litertlm")
        #expect(e2b.revision == "ee5aff3ceb300961612fa38b314dd4ff8dfabea0")
        #expect(e2b.sha256 == "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415")
        #expect(e2b.bytes == 2_481_831_936)
    }

    @Test("an MLX repo id, a near miss or an empty id is not a LiteRT brain")
    func refusesEverythingElse() {
        #expect(LiteRTCatalogue.model(for: "mlx-community/gemma-4-e4b-it-4bit") == nil)
        #expect(LiteRTCatalogue.model(for: "litert-community/gemma-4-E4B-it-litert-lm/") == nil)
        #expect(LiteRTCatalogue.model(for: "") == nil)
        #expect(!LiteRTCatalogue.isLiteRT("mlx-community/Qwen3.5-4B-MLX-4bit"))
        #expect(LiteRTCatalogue.isLiteRT("litert-community/gemma-4-E2B-it-litert-lm"))
    }

    @Test("the tokenizer and template come from the Gemma 4 repo whose template M1K3 already heals")
    func tokenizerRepoIsHealed() throws {
        let e4b = try #require(LiteRTCatalogue.model(for: "litert-community/gemma-4-E4B-it-litert-lm"))
        #expect(e4b.tokenizerRepo == "mlx-community/gemma-4-e4b-it-4bit")
        #expect(e4b.tokenizerRevision == "475b9088d29754a3379866cf5aeb6b41acd313c2")
        let e2b = try #require(LiteRTCatalogue.model(for: "litert-community/gemma-4-E2B-it-litert-lm"))
        #expect(e2b.tokenizerRepo == "mlx-community/gemma-4-e2b-it-4bit")
        #expect(e2b.tokenizerRevision == "238767527555cb75a05732a84dff5d6ba0dd6809")
    }
}

/// LiteRT's pins live in its catalogue and reach the downloader per call, never through PinnedWeights (ADR 0013).
/// The values are literals here on purpose: a test that read them back from the catalogue could never disagree.
struct LiteRTPinTests {
    private typealias File = WeightIntegrity.PinnedFile

    /// tokenizer.json, tokenizer_config.json and the HEALED chat template: byte-identical in both mlx-community repos.
    private static let shared: [String: File] = [
        "tokenizer.json": File(
            size: 32_169_626, sha256: "cc8d3a0ce36466ccc1278bf987df5f71db1719b9ca6b4118264f45cb627bfe0f"
        ),
        "tokenizer_config.json": File(
            size: 2740, sha256: "080d9e1aff284e2f6043889cd05367966f7c7b80e025fbc0b06745e218158656"
        ),
        "chat_template.jinja": File(
            size: 18569, sha256: "0a2c8073c878ab1da004bee933a998606537bbb62016310352c7285c3f01c5b5"
        ),
    ]

    /// config.json differs per model.
    private static let config: [String: File] = [
        "litert-community/gemma-4-E2B-it-litert-lm": File(
            size: 6395, sha256: "6397cb6eca41b911d1dcab74e17941351057bd759284052a2331918ff6f9246c"
        ),
        "litert-community/gemma-4-E4B-it-litert-lm": File(
            size: 6628, sha256: "780ccb3a514a5f1ced161d383f948fc22eca9b84b752ca19494f625bd9bad7a6"
        ),
    ]

    @Test("each bundle's pin is the catalogue's own revision, file, size and digest")
    func bundlePins() {
        for model in LiteRTCatalogue.all {
            let expected = WeightIntegrity.Pin(
                revision: model.revision, files: [model.file: .init(size: model.bytes, sha256: model.sha256)]
            )
            #expect(model.bundlePin == expected, "\(model.id)")
        }
    }

    @Test("each tokenizer pin is exactly the four files the tokenizer reader opens, at the pinned revision")
    func tokenizerPins() throws {
        #expect(LiteRTCatalogue.all.map(\.id).sorted() == Self.config.keys.sorted())
        for model in LiteRTCatalogue.all {
            var expected = Self.shared
            expected["config.json"] = try #require(Self.config[model.id])
            #expect(model.tokenizerPin.revision == model.tokenizerRevision, "\(model.id)")
            #expect(model.tokenizerPin.files == expected, "\(model.id)")
        }
    }

    /// The downloader heals the stale template before it judges the folder. A pin holding upstream's stale hash
    /// would have `enforce` delete the healed template on every load, and every load would fail.
    @Test("the template is pinned healed: Gemma4TemplateFix's canonical bytes, never upstream's stale ones")
    func templatePinIsHealed() throws {
        for model in LiteRTCatalogue.all {
            let heal = try #require(Gemma4TemplateFix.heal(for: model.tokenizerRepo), "\(model.tokenizerRepo)")
            let canonical = try Gemma4TemplateFix.canonicalTemplate(for: heal)
            let template = try #require(model.tokenizerPin.files["chat_template.jinja"])
            #expect(template.sha256 == heal.canonicalSHA256)
            #expect(template.sha256 != heal.staleSHA256)
            #expect(template.size == canonical.count)
            #expect(template.size == 18569)
        }
    }

    @Test("full commits, full digests, literal names, and each pin is its own fetched cut")
    func pinShapes() {
        let isHex = { (text: String) in text.allSatisfy { "0123456789abcdef".contains($0) } }
        for model in LiteRTCatalogue.all {
            for pin in [model.bundlePin, model.tokenizerPin] {
                #expect(pin.revision.count == 40 && isHex(pin.revision), "\(pin.revision)")
                for (name, file) in pin.files {
                    #expect(file.sha256.count == 64 && isHex(file.sha256), "\(name)")
                    #expect(file.size > 0, "\(name)")
                    #expect(!name.contains { "*?[]".contains($0) }, "a glob character in \(name)")
                }
                #expect(pin.restricted(toFilesMatching: pin.files.keys.sorted()) == pin)
            }
        }
    }

    /// mlx-swift-lm's loads look their pin up in PinnedWeights. The tokenizer repos are MLX eval brains too, so a
    /// LiteRT pin there would cut those loads to four files and load no weights.
    @Test("no LiteRT pin is in PinnedWeights, the lookup MLX loads use")
    func notInPinnedWeights() {
        for model in LiteRTCatalogue.all {
            #expect(PinnedWeights.pin(for: model.id) == nil, "\(model.id)")
            #expect(PinnedWeights.pin(for: model.tokenizerRepo) == nil, "\(model.tokenizerRepo)")
        }
    }
}

struct LiteRTWindowTests {
    @Test("unset or unreadable takes the standard 16,384 window; 32,000 stays the ceiling")
    func defaultsToTheStandardWindow() {
        #expect(LiteRTWindow.resolve(nil) == 16384)
        #expect(LiteRTWindow.resolve("") == 16384)
        #expect(LiteRTWindow.resolve("8k") == 16384)
        #expect(LiteRTWindow.standard == 16384)
        #expect(LiteRTWindow.max == 32000)
        #expect(LiteRTWindow.min <= LiteRTWindow.standard && LiteRTWindow.standard <= LiteRTWindow.max)
    }

    @Test("a number in range is the window, whitespace trimmed")
    func readsANumber() {
        #expect(LiteRTWindow.resolve("8192") == 8192)
        #expect(LiteRTWindow.resolve(" 16384\n") == 16384)
        #expect(LiteRTWindow.resolve("32000") == 32000)
    }

    @Test("out of range clamps to 8,192...32,000: below 8K, Lil's prompt and answer cap don't fit")
    func clamps() {
        #expect(LiteRTWindow.min == 8192)
        #expect(LiteRTWindow.resolve("32768") == 32000)
        #expect(LiteRTWindow.resolve("4096") == 8192)
        #expect(LiteRTWindow.resolve("-1") == 8192)
    }
}

struct LiteRTPromptDeltaTests {
    @Test("a render that extends what the conversation holds sends only the new text")
    func suffixIsTheDelta() {
        let held = "<|turn>user\nWhat time is it?<turn|>\n<|turn>model\n<|tool_call>call:t{}<tool_call|>"
        let full = held + "<|tool_response>response:t{value:<|\"|>10:42<|\"|>}<tool_response|>"
        #expect(
            LiteRTPromptDelta.plan(held: held, fullRender: full)
                == .append("<|tool_response>response:t{value:<|\"|>10:42<|\"|>}<tool_response|>")
        )
    }

    @Test("a render that diverges from what the conversation holds starts over with the whole render")
    func divergenceRestarts() {
        let held = "<|turn>user\nA<turn|>\n<|turn>model\nsome prose then a call"
        let full = "<|turn>user\nA<turn|>\n<|turn>model\n<|tool_call>call:t{}<tool_call|><|tool_response>x"
        #expect(LiteRTPromptDelta.plan(held: held, fullRender: full) == .restart(full))
    }

    @Test("a KV that holds exactly what was sent and generated keeps that as its mirror")
    func mirrorExact() {
        let count = { (text: String) in text.count }
        #expect(LiteRTPromptDelta.heldAfterTurn(mirror: "abcdef", kvTokens: 6, tokenCount: count) == "abcdef")
    }

    @Test("any other count is drift, a turn-close's two tokens included: nothing is held, the next send starts over")
    func mirrorDrift() {
        let count = { (text: String) in text.count }
        // The 2026-12-17 soak: a finished text turn sits past its mirror. Accepting it by count made
        // greedy answers diverge from a fresh prefill, so it stays drift.
        #expect(LiteRTPromptDelta.heldAfterTurn(mirror: "abc", kvTokens: 5, tokenCount: count) == nil)
        #expect(LiteRTPromptDelta.heldAfterTurn(mirror: "abc", kvTokens: 7, tokenCount: count) == nil)
        #expect(LiteRTPromptDelta.heldAfterTurn(mirror: "abc", kvTokens: 2, tokenCount: count) == nil)
        #expect(LiteRTPromptDelta.heldAfterTurn(mirror: "abc", kvTokens: -1, tokenCount: count) == nil)
    }

    @Test("an empty conversation always starts with the whole render")
    func emptyHeldStarts() {
        #expect(LiteRTPromptDelta.plan(held: "", fullRender: "abc") == .restart("abc"))
    }

    @Test("a render identical to what is held has nothing new to send: start over rather than prefill nothing")
    func identicalRestarts() {
        #expect(LiteRTPromptDelta.plan(held: "abc", fullRender: "abc") == .restart("abc"))
    }

    @Test("the leading <bos> of a template render is dropped: LiteRT adds its own")
    func stripsBOS() {
        #expect(LiteRTPromptDelta.strippingBOS("<bos><|turn>system\nX") == "<|turn>system\nX")
        #expect(LiteRTPromptDelta.strippingBOS("<|turn>system\nX") == "<|turn>system\nX")
        #expect(LiteRTPromptDelta.strippingBOS("<bos><bos>X") == "<bos>X")
    }
}

struct LiteRTThoughtStreamTests {
    @Test("thought deltas are wrapped in gemma-4's own channel markers, closed when the answer starts")
    func wrapsThoughtThenAnswer() {
        var stream = LiteRTThoughtStream()
        var out = ""
        out += stream.feed(text: "", thought: "Let me think")
        out += stream.feed(text: "", thought: " step by step.")
        out += stream.feed(text: "The ball costs", thought: nil)
        out += stream.feed(text: " $0.05.", thought: nil)
        out += stream.finish()
        #expect(out == "<|channel>thought\nLet me think step by step.<channel|>The ball costs $0.05.")
    }

    @Test("a turn with no thought passes the text through untouched")
    func plainText() {
        var stream = LiteRTThoughtStream()
        var out = stream.feed(text: "4", thought: nil)
        out += stream.finish()
        #expect(out == "4")
    }

    @Test("a stream cut while thinking still closes the channel, so the split never swallows the reply")
    func closesOnFinish() {
        var stream = LiteRTThoughtStream()
        var out = stream.feed(text: "", thought: "hmm")
        out += stream.finish()
        #expect(out == "<|channel>thought\nhmm<channel|>")
    }

    @Test("thought and text in one chunk: the thought goes first")
    func sameChunk() {
        var stream = LiteRTThoughtStream()
        var out = stream.feed(text: "Answer.", thought: "why")
        out += stream.finish()
        #expect(out == "<|channel>thought\nwhy<channel|>Answer.")
    }

    @Test("empty thought deltas never open a channel")
    func emptyThought() {
        var stream = LiteRTThoughtStream()
        var out = stream.feed(text: "", thought: "")
        out += stream.feed(text: "Hi", thought: nil)
        out += stream.finish()
        #expect(out == "Hi")
    }
}

struct LiteRTSamplingTests {
    @Test("the house profile maps across, with top-k 'off' read as Gemma 4's own 64")
    func house() {
        let s = LiteRTSampling(profile: .house)
        #expect(s.temperature == 0.6)
        #expect(s.topP == 1.0)
        #expect(s.topK == 64)
        #expect(s.repetitionPenalty == 1.1)
        #expect(s.repetitionWindow == 64)
    }

    @Test("a profile's own top-k is kept; out-of-range values are clamped, never thrown")
    func keepsAndClamps() {
        let s = LiteRTSampling(profile: SamplingProfile(temperature: -1, topP: 1.5, topK: 20, repetitionPenalty: nil))
        #expect(s.topK == 20)
        #expect(s.topP == 1)
        #expect(s.temperature == 0)
        #expect(s.repetitionPenalty == nil)
    }
}

struct LiteRTFileCheckTests {
    private func tempFile(_ bytes: [UInt8]) throws -> URL {
        let url = FileManager.default.temporaryDirectory
            .appendingPathComponent("litert-check-\(UUID().uuidString).bin")
        try Data(bytes).write(to: url)
        return url
    }

    /// sha256("abc")
    private let abc = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    @Test("a file of the pinned size and digest passes, and leaves a marker")
    func passes() throws {
        let url = try tempFile(Array("abc".utf8))
        try LiteRTFileCheck.verify(file: url, sha256: abc, bytes: 3)
        #expect(FileManager.default.fileExists(atPath: url.appendingPathExtension("verified").path))
        try LiteRTFileCheck.verify(file: url, sha256: abc, bytes: 3) // the marker path
    }

    @Test("a wrong size refuses before hashing; a wrong digest refuses; a missing file refuses")
    func refuses() throws {
        let url = try tempFile(Array("abd".utf8))
        #expect(throws: LiteRTFileCheck.Failure.self) { try LiteRTFileCheck.verify(file: url, sha256: abc, bytes: 4) }
        #expect(throws: LiteRTFileCheck.Failure.self) { try LiteRTFileCheck.verify(file: url, sha256: abc, bytes: 3) }
        let gone = url.appendingPathExtension("nope")
        #expect(throws: LiteRTFileCheck.Failure.missing(gone.lastPathComponent)) {
            try LiteRTFileCheck.verify(file: gone, sha256: abc, bytes: 3)
        }
    }

    @Test("a stale marker (the file changed under it) is ignored and the file is hashed again")
    func staleMarker() throws {
        let url = try tempFile(Array("abd".utf8))
        try "\(abc) 3 0".write(to: url.appendingPathExtension("verified"), atomically: true, encoding: .utf8)
        #expect(throws: LiteRTFileCheck.Failure.self) { try LiteRTFileCheck.verify(file: url, sha256: abc, bytes: 3) }
    }

    @Test("a same-size swap whose modification time moved by less than a second is still hashed again")
    func subSecondSwap() throws {
        // The security review: a whole-second mtime in the marker let a same-size file swapped within
        // the same second (or with its mtime reset to that second) ride the old marker. The MLX path's
        // receipt keeps the full-precision time; so does this marker.
        let url = try tempFile(Array("abc".utf8))
        let fm = FileManager.default
        try fm.setAttributes([.modificationDate: Date(timeIntervalSince1970: 1_800_000_000.25)], ofItemAtPath: url.path)
        try LiteRTFileCheck.verify(file: url, sha256: abc, bytes: 3)
        try Data("abd".utf8).write(to: url)
        try fm.setAttributes([.modificationDate: Date(timeIntervalSince1970: 1_800_000_000.75)], ofItemAtPath: url.path)
        #expect(throws: LiteRTFileCheck.Failure.self) { try LiteRTFileCheck.verify(file: url, sha256: abc, bytes: 3) }
    }
}

#if canImport(LiteRTLM)
    struct LiteRTProviderWindowTests {
        @Test("a provider built with no window takes the standard 16,384; 32,000 is still the clamp")
        func defaultIsTheStandardWindow() {
            #expect(LiteRTBrainProvider.defaultWindowTokens == LiteRTWindow.standard)
            #expect(LiteRTBrainProvider.maxWindowTokens == 32000)
        }
    }

    struct LiteRTStopStateTests {
        @Test("a stop while the stream runs is cancelled by the handler, once")
        func stopWhileRunning() {
            var state = StopState.notStarted
            let sendCancels = state.started()
            let handlerCancels = state.requested()
            let secondStop = state.requested()
            #expect(!sendCancels && handlerCancels && !secondStop)
            #expect(state == .cancelled)
        }

        @Test("a stop before or during the send call is held, then cancelled by the send itself, once")
        func stopBeforeStart() {
            var state = StopState.notStarted
            let handlerCancels = state.requested()
            #expect(!handlerCancels && state == .stopRequested)
            let sendCancels = state.started()
            let secondStop = state.requested()
            #expect(sendCancels && !secondStop)
            #expect(state == .cancelled)
        }

        @Test("no stop: nobody cancels")
        func noStop() {
            var state = StopState.notStarted
            let sendCancels = state.started()
            #expect(!sendCancels && state == .started)
        }
    }
#endif
