// LiteRTProbe — scratch spike, 2026-12-17. Not product code.
//
// Questions it answers on this Mac (M1 Max, macOS 27.2, Xcode 27.2), through the same Swift
// package an app would link:
//   bench   speed and memory of a .litertlm at a given prefill / decode / KV size
//   render  what LiteRT's own Gemma 4 template emits for system, user, image and tool messages
//   chat    one streamed turn, optionally through a pass-through template (M1K3 renders the
//           prompt itself), optionally with an image; prints raw text, channels, tool calls
//
// Memory is read in-process from task_vm_info: phys_footprint (what jetsam counts on iOS) and
// its ledger peak, plus resident size, which also counts clean file-backed (mmapped) pages.

import Darwin
import Foundation
import LiteRTLM

// MARK: - memory

struct Mem {
    let footprintMB: Double
    let footprintPeakMB: Double
    let residentMB: Double
    let residentPeakMB: Double
}

func mem() -> Mem {
    var info = task_vm_info_data_t()
    var count = mach_msg_type_number_t(
        MemoryLayout<task_vm_info_data_t>.size / MemoryLayout<natural_t>.size
    )
    let kr = withUnsafeMutablePointer(to: &info) {
        $0.withMemoryRebound(to: integer_t.self, capacity: Int(count)) {
            task_info(mach_task_self_, task_flavor_t(TASK_VM_INFO), $0, &count)
        }
    }
    guard kr == KERN_SUCCESS else { return Mem(footprintMB: -1, footprintPeakMB: -1, residentMB: -1, residentPeakMB: -1) }
    let mb = { (b: UInt64) in Double(b) / 1_048_576 }
    return Mem(
        footprintMB: mb(info.phys_footprint),
        footprintPeakMB: mb(UInt64(info.ledger_phys_footprint_peak)),
        residentMB: mb(info.resident_size),
        residentPeakMB: mb(info.resident_size_peak)
    )
}

func memLine(_ tag: String) -> String {
    let m = mem()
    return String(
        format: "MEM %@ footprint=%.0fMB footprintPeak=%.0fMB resident=%.0fMB residentPeak=%.0fMB",
        tag, m.footprintMB, m.footprintPeakMB, m.residentMB, m.residentPeakMB
    )
}

// MARK: - args

let args = Array(CommandLine.arguments.dropFirst())
func opt(_ name: String) -> String? {
    guard let i = args.firstIndex(of: name), i + 1 < args.count else { return nil }
    return args[i + 1]
}

func flag(_ name: String) -> Bool {
    args.contains(name)
}

func backend(_ s: String?) -> Backend {
    switch s ?? "gpu" {
    case "cpu": return .cpu()
    default: return .gpu
    }
}

let mode = args.first ?? "help"
guard let modelPath = opt("--model") else {
    print("usage: LiteRTProbe bench|render|chat --model <file.litertlm> [--backend gpu|cpu] ...")
    exit(2)
}

let cacheDir = opt("--cache") ?? (NSTemporaryDirectory() + "litert-probe-cache")
try? FileManager.default.createDirectory(atPath: cacheDir, withIntermediateDirectories: true)

/// A pass-through template: whatever text M1K3 already rendered goes to the tokenizer untouched.
let passThroughTemplate = """
{%- for m in messages -%}{%- if m['content'] is string -%}{{ m['content'] }}{%- else -%}{%- for c in m['content'] -%}{%- if c['type'] == 'text' -%}{{ c['text'] }}{%- endif -%}{%- endfor -%}{%- endif -%}{%- endfor -%}
"""

print("MODEL \(modelPath)")
print(memLine("start"))

do {
    switch mode {
    case "bench":
        let p = Int(opt("--prefill") ?? "1024")!
        let d = Int(opt("--decode") ?? "256")!
        let kv = opt("--kv").flatMap(Int.init)
        let t0 = Date()
        let info = try await benchmark(
            modelPath: modelPath, backend: backend(opt("--backend")),
            prefillTokens: p, decodeTokens: d, cacheDir: cacheDir, maxNumTokens: kv
        )
        print(
            String(
                format:
                "BENCH backend=%@ prefillTok=%d decodeTok=%d kv=%d init=%.2fs ttft=%.3fs prefill=%.1f tok/s decode=%.1f tok/s wall=%.1fs",
                opt("--backend") ?? "gpu", info.lastPrefillTokenCount, info.lastDecodeTokenCount,
                info.maxNumTokens, info.initTimeInSecond, info.timeToFirstTokenInSecond,
                info.lastPrefillTokensPerSecond, info.lastDecodeTokensPerSecond,
                Date().timeIntervalSince(t0)
            )
        )
        print(memLine("end"))

    case "render", "chat":
        let vision = opt("--image") != nil || flag("--vision")
        let cfg = try EngineConfig(
            modelPath: modelPath, backend: backend(opt("--backend")),
            visionBackend: vision ? backend(opt("--vision-backend") ?? opt("--backend")) : nil,
            maxNumTokens: opt("--kv").flatMap(Int.init) ?? 4096, cacheDir: cacheDir
        )
        let engine = Engine(engineConfig: cfg)
        let tInit = Date()
        try await engine.initialize()
        print(String(format: "INIT %.2fs", Date().timeIntervalSince(tInit)))
        print(memLine("after-init"))

        if mode == "render" {
            let conv = try await engine.createConversation(
                with: ConversationConfig(systemMessage: Message("SYSTEM TEXT", role: .system))
            )
            try print("--- preface ---\n" + (conv.renderPrefaceIntoString()))
            try print("--- user ---\n" + (conv.renderMessageIntoString(Message("USER TEXT"))))
            try print("--- model ---\n" + (conv.renderMessageIntoString(Message("MODEL TEXT", role: .model))))
            try print(
                "--- tool ---\n"
                    + (conv.renderMessageIntoString(
                        Message(of: .toolResponse(name: "get_time", response: ["time": "10:00"]), role: .tool)
                    ))
            )
            if let img = opt("--image") {
                try print(
                    "--- user+image ---\n"
                        + (conv.renderMessageIntoString(Message(of: .imageFile(img), .text("WHAT IS THIS?"))))
                )
            }
            exit(0)
        }

        let passThrough = flag("--passthrough")
        let thinking = flag("--think") ? ThinkingConfig(enableThinking: true) : nil
        let conv = try await engine.createConversation(
            with: ConversationConfig(
                systemMessage: passThrough ? nil : opt("--system").map { Message($0, role: .system) },
                samplerConfig: SamplerConfig(topK: 1, topP: 1, temperature: 0, seed: 1),
                thinkingConfig: thinking,
                automaticToolCalling: false,
                chatTemplate: passThrough ? passThroughTemplate : nil
            )
        )

        let promptText: String
        if let file = opt("--prompt-file") {
            promptText = try String(contentsOfFile: file, encoding: .utf8)
        } else {
            promptText = opt("--prompt") ?? "Say hello in five words."
        }
        var contents: [Content] = []
        if let img = opt("--image") { contents.append(.imageFile(img)) }
        contents.append(.text(promptText))
        let message = Message(contents: Contents(contents: contents), role: .user)

        if passThrough { try print("--- rendered (passthrough) ---\n" + (conv.renderMessageIntoString(message))) }

        let t0 = Date()
        var firstAt: Date?
        var chunks = 0
        var text = ""
        var channels: [String: String] = [:]
        var calls: [ToolCall] = []
        for try await m in conv.sendMessageStream(message, maxOutputTokens: Int(opt("--max-out") ?? "256")) {
            if firstAt == nil { firstAt = Date() }
            chunks += 1
            text += m.contents.toString
            for (k, v) in m.channels {
                channels[k, default: ""] += v
            }
            calls += m.toolCalls
        }
        let end = Date()
        let ttft = firstAt.map { $0.timeIntervalSince(t0) } ?? -1
        let decodeSecs = firstAt.map { end.timeIntervalSince($0) } ?? -1
        let tokens = (try? conv.getTokenCount()) ?? -1
        print("--- text ---\n\(text)\n--- end text ---")
        for (k, v) in channels {
            print("--- channel \(k) ---\n\(v)")
        }
        for c in calls {
            print("TOOLCALL \(c.name) \(c.arguments)")
        }
        print(
            String(
                format: "CHAT ttft=%.3fs stream=%.2fs chunks=%d kvTokens=%d chunks/s=%.1f", ttft, decodeSecs,
                chunks, tokens, decodeSecs > 0 ? Double(chunks - 1) / decodeSecs : -1
            )
        )
        print(memLine("end"))

        // Follow-up turns in the SAME conversation (pass-through): only the new rendered text
        // is sent, as M1K3's ToolTurnSession.send(newMessagesOnly) would. kvTokens must grow.
        var turn = 2
        while let file = opt("--followup\(turn == 2 ? "" : String(turn))-file") {
            let more = try String(contentsOfFile: file, encoding: .utf8)
            let t2 = Date()
            var first2: Date?
            var n2 = 0
            var text2 = ""
            for try await m in conv.sendMessageStream(
                Message(contents: Contents(contents: [.text(more)]), role: .user),
                maxOutputTokens: Int(opt("--max-out") ?? "256")
            ) {
                if first2 == nil { first2 = Date() }
                n2 += 1
                text2 += m.contents.toString
                for (k, v) in m.channels {
                    print("CHANNEL[\(turn)] \(k): \(v)")
                }
            }
            print("--- turn \(turn) text ---\n\(text2)\n--- end ---")
            print(
                String(
                    format: "TURN%d ttft=%.3fs chunks=%d kvTokens=%d", turn,
                    first2.map { $0.timeIntervalSince(t2) } ?? -1, n2, (try? conv.getTokenCount()) ?? -1
                )
            )
            turn += 1
        }
        print(memLine("end-all"))

    default:
        print("unknown mode \(mode)")
        exit(2)
    }
} catch {
    print("ERROR \(error)")
    print(memLine("error"))
    exit(1)
}
