//
//  MLXToolCalling.swift
//  M1K3MLX
//
//  Phase 12c — makes MLXBrainProvider a `ToolCallingProvider`, so M1K3's main
//  on-device brain calls tools in its model's NATIVE dialect instead of the
//  prompt-ReAct floor. mlx-swift-lm 2.30.6 already parses the output for us
//  (ToolCallProcessor + per-dialect parsers emit `.toolCall(ToolCall)` inline
//  off the `Generation` stream); this file is the WIRING + type mapping between
//  the dialect-free seam (M1K3Inference) and the library's types — NOT a parser.
//
//  Model-agnostic by design (Kev's "support all brain types"): the dialect is
//  resolved per model family (Gemma → .gemma, Qwen/Llama → .json), the OUTPUT
//  parsing is the library's job for every family, and the only family-specific
//  code here is echoing the assistant's prior call back in its own syntax.
//
//  The pure mappers below are unit-tested (no Metal). `continueToolTurn` runs
//  the real model and is VERIFY-BY-LAUNCH — MLX needs the app-bundle metallib,
//  so it can't execute under `swift test` (same limit as all MLX generation).
//
//  Signed: Kev + claude-opus-4-8, 2026-06-10, Confidence 0.75 (pure mappers
//  tested; the generation glue is verify-by-launch). Prior: Unknown.
//  Review: Kev + claude-fable-5, 2026-06-11, Confidence 0.85 — PR #16/#17
//  review follow-ups: nil-dialect now guard-throws (was a silent .gemma
//  fallback) in continueToolTurn + makeToolTurnSession; serial-use contract
//  comments extended to finish() and the non-seeded fallback path.
//  Review: Kev + claude-fable-5, 2026-07-12, Confidence 0.9 — the launch-time
//  persona-prefix warm (PR #27): public warmPersonaPrefix(tools:) + the shared
//  prefixInputs derivation, which sorts tools CANONICALLY by name — the quality
//  review caught that an unsorted warm rendered the tools JSON differently than
//  the live turn (LocalAgent sorts), colliding on the same cache key with
//  different KV content. Measured win ~1.9 s lil / ~3.3 s big (SelfTest
//  PREFIXWARM modes 1–3; mode 3 is the out-of-order tool-path proof).
//  Review: Kev + claude-fable-5, 2026-07-15, Confidence 0.9 — Ternary-Bonsai-8B
//  added to the .json arm by EXACT size id (config model_type "qwen3" +
//  <tool_call> template verified against HF; the Qwen3.6-based 27B deliberately
//  stays nil → ReAct floor). Live-proven same day: CHATEVAL tool-use 5/5 native.
//  Review: Kev + claude-fable-5, 2026-07-20, Confidence 0.8 — added
//  `seedPrefixTokenCount(tools:)`, the measurement seam PromptSizeStage uses to
//  size the persona+tool-spec KV-seed for a native (Big) turn — the chunk a
//  code-review bot found missing entirely from the flat-prompt instrument
//  (the seed is never a `prompt: String`, so nothing there could have counted
//  it). Thin reuse of `personaPrefixSnapshot`/`prefixInputs`, no new render
//  path; untested by design, same as its sibling `tokenCount`/
//  `templatedTokenCount` (Metal-backed, verify-by-launch — see M1K3MLXTests'
//  PersonaPrefixCacheTests, which tests only the pure cache-key half).
//  Review: Kev + claude-fable-5.1, 2026-09-06, Confidence 0.85 — PR #232. swift-jinja's
//  `tojson` sorts keys; LFM2.5-1.2B made 0/5 tool calls on that rendering, 5/5 in the
//  trained order (mlx-lm replay of the app's exact prompt). `templateInputs`/`seedInputs`
//  render the lfm2 block ourselves into the system turn (one seam: stateless turn, session,
//  persona seed, probe). `nativePromptShape` (lfm2 → grounding in the system turn; the
//  seed-miss alarm is gated on it). `ToolTurnDiagnostics`: both loops used to swallow
//  `.rejectedToolCall`; no-call turns log a count always, content only on anomaly or when
//  `M1K3_SELFTEST_DUMP_PROMPT` asks. Measured: tool-use 0/6 → 5/6 (Lil DWQ 5/6).
//  Review: Kev + claude-fable-5.1, 2026-09-10, Confidence 0.85 — #264: `lateToolCallFormat` +
//  `dialectSource`, the pure halves of resolving the dialect AFTER the loader has config.json
//  (a never-downloaded repo with no family word ran a whole eval on the ReAct floor).
//  Review: Kev + claude-opus-5, 2026-09-12, Confidence 0.85 — `personaVariant`: lfm2 (pocket) keeps its frozen
//  core and the leak-decline beat, every other dialect the standard persona; Lil had recited the beat at making requests.
//  Review: Kev + claude-opus-5-5, 2026-10-07, Confidence 0.8 — `continueToolTurn` and every tool-session `send`
//  hold `GenerationActivity`, so an agent step isn't throttled when the display sleeps between steps.
//  Review: Kev + claude-opus-5-5, 2026-10-07, Confidence 0.85 — qwen3_5 resolves to upstream's `.qwen35`
//  (XML or Hermes-JSON inside `<tool_call>`), not the strict `.xmlFunction`, which drops a JSON-dialect call
//  silently. It did NOT fix the `datetime` misses (an orphan `</parameter>`, rejected by both — plan Stream B).
//  History still replays in XML; granite/nanbeige stay `.xmlFunction`.
//  Review: Kev + claude-opus-5-5, 2026-10-07 (checkpoints), Confidence 0.75 — MLXToolTurnSession gains
//  checkpoint mode (ExactPrefixReuse) for an exact seed on an untrimmable cache: each send extends a copy
//  of the best exact prefix to the render's last token without sampling, keeps it as the rolling
//  checkpoint, and generates from one token carrying the checkpoint's `LMOutput.State`. Measured motive:
//  Qwen3.5 re-prefilled ~2,585 tok (6.8 s) per tool step. Rolling, not pristine-only — the challenger's
//  catch. The veto log names both untrimmable causes. Verify-by-launch: reused/total per step, steps 1–5+.
//  Review: Kev + claude-opus-5-5, 2026-10-07 (repair), Confidence 0.8 — both tool loops hand a rejected
//  call to `Qwen35CallRepair` first: Qwen3.5's orphan `</parameter>` is dropped and the call re-parsed by
//  upstream's own processor; anything else stays rejected. Logged as REPAIRED (names + counts only).
//  Review: Kev + claude-fable-5.1, 2026-10-09 — comment only: `chatMessage`'s images note named gemma-4-12B
//  as the one seeing model; Lil (Qwen3.5-4B, #517) loads through MLXVLM too. No logic changed.
//  Review: Kev + claude-fable-5.1, 2026-10-09 — #509 follow-up (the cheap half): checkpoint mode logs an
//  MLXMemoryBudget snapshot per send, labelled by step and reuse (`ExactPrefixReuse.stepSnapshotLabel`),
//  so a long agent turn's RAM reads as a curve. Verify-by-launch: the curve on a 5+ step Lil turn.
//  Review: Kev + claude-fable-5.1, 2026-10-10 (#418) — a turn whose every call was rejected (and not
//  repaired) now returns `.rejectedToolCalls(reason:text:)` from both loops instead of `.text`, so the
//  agent loop can steer a retry; `rejectionSummary` is the safe string that goes back into the prompt.
//  Review: Kev + claude-opus-5-5, 2026-10-16 — Big's tool turns take checkpoints off its wrapped persona seed
//  (copy and extend, never trim). The pristine-seed path is proved by the probe's tool arm on Big; the rolling
//  checkpoint's nesting on gemma is unmeasured (it never nested in the probe). Confidence 0.75.
//  Review: Kev + claude-opus-5-5, 2026-10-20 — `warmPersonaPrefix` checks cancellation after the load, so a warm the
//  app cancelled (a brain swap) skips its build instead of prefilling a brain nobody is using; and the doc no longer
//  claims a racing turn "pays the build it would have paid anyway" (on 10-20 it waited behind palettes it never used).
//  Review: Kev + claude-fable-5.1, 2026-10-25 — the cross-turn tail checkpoint (`ExactPrefixReuse.tailCut`): on a
//  turn's first send in checkpoint mode the extend is split at the common prefix with the previous turn's first
//  render, a copy of the cache there goes to `ConversationTailCache.adoptCheckpoint` (vouched exact, with its
//  state, capped by measured bytes), and the next turn's ledger is [persona, tail, rolling] — longest strict
//  prefix wins, so a tail the conversation left loses to the persona. `-conversationTailCheckpoint NO` is the
//  kill switch; desktop only. The 10-25 chat-curves had every message re-prefilling the conversation (reuse flat
//  at the persona: Lil 2–3 s, Big 6–12 s a message). Confidence 0.7: the arithmetic and the store are pinned;
//  `seed=conversation` + `tail checkpoint adopted` on message 3+ of a chat-curve is the acceptance instrument.
//  Review: Kev + claude-fable-5.1, 2026-10-26 — the caller-marked stable prefix (`ToolTurnOptions.stablePrefix`): the
//  first send renders the transcript cut at the marker as well and hands both renders to `tailCut`, so the tail is
//  cut at the replay's end on the first render after a window shift (`stableTranscript` is the pure cut; the log line
//  says which render won). The second render costs a template pass and a tokenise, milliseconds beside the prefill.
//  Review: Kev + claude-fable-5.1, 2026-10-26 (review fold) — the stable render is `try?` and skipped on an image turn:
//  a template that rejects the cut transcript (system-only on the lfm2 shape) would have failed the whole send.
//  Review: Kev + claude-opus-5.5, 2026-10-28 — `resolveToolCallFormat` sends a `qwen3.6` name to `.qwen35` before
//  config.json is on disk (it fell to the generic `.json` arm); harvested from the MoE Big audition (spike
//  34f4dae7). Confidence 0.85.

//  Review: Kev + claude-opus-5.5, 2026-11-16 (#858) — the tool turn and the agent step now runs inside MLXGuardedEvaluation, so a GPU submit refused in the background throws instead of trapping. Confidence 0.7; verify-by-launch on a phone.
//  Review: Kev + claude-opus-5-5, 2026-11-28 — LFM3 (the Pocket audition on mlx-swift-lm 3.33.0): `lfm3` → `.xmlFunction`
//  (upstream's choice, the card's qwen3_coder superset); `LiquidFamily` picks a self-rendered `<tools>` block
//  (`lfm3ToolsBlock`, the template's tool_to_json lines minus swift-jinja's sorted keys) at every render seam; the
//  pocket persona + system-turn grounding reach LFM3 only on the `-lfm3PocketWiring YES` A/B arm. Confidence 0.75
//  until the Pocket chateval runs.
//  Review: Kev + claude-opus-5-5, 2026-11-29 — both tool-turn stream switches name 3.33's `.reasoning` and
//  `.steering` (neither arrives: reasoningConfig is cleared at load, no steering is configured), so the
//  build has no new warnings and a later case warns again. Confidence 0.9.
import Foundation
import M1K3Inference
import MLX
import MLXLMCommon
import os
import Synchronization

private let mlxToolLog = Logger(subsystem: "app.m1k3", category: "mlx-load")

/// Pure, testable bridges between the M1K3 tool-calling seam and mlx-swift-lm.
enum MLXToolMapping {
    /// Project a dialect-free `ToolDefinition` into the JSON-schema `ToolSpec`
    /// the model's chat template renders (same shape as the library's `Tool`
    /// initializer builds).
    /// The (specs, toolNames) pair that keys the persona-prefix KV cache —
    /// ONE derivation shared by `makeToolTurnSession` (the live turn) and
    /// `warmPersonaPrefix` (the launch warm), so the warmed cache entry is
    /// byte-identical to the key the first turn asks for. Empty tools → nil
    /// specs (the bare-persona key the plain-chat path uses).
    ///
    /// CANONICAL ORDER: sorted by tool name, HERE, regardless of what callers
    /// pass. The live agent path arrives pre-sorted (LocalAgent+Native sorts
    /// its Dictionary values) but the launch warm arrives in tool-builder
    /// insertion order — without one canonical order at this choke point, the
    /// warmed KV renders the tools JSON differently than the turn re-renders
    /// it, the cross-turn common-prefix scan diverges right at the tools
    /// block, and the warm buys nothing (the exact "tool-JSON ordering drift"
    /// class LocalAgent+Native's own comment warns about). Tools resolve by
    /// name; order is behaviourally irrelevant to the model.
    static func prefixInputs(for tools: [ToolDefinition]) -> (specs: [ToolSpec]?, toolNames: [String]) {
        let ordered = tools.sorted { $0.name < $1.name }
        let specs = ordered.map(toolSpec(from:))
        return (specs.isEmpty ? nil : specs, ordered.map(\.name))
    }

    static func toolSpec(from definition: ToolDefinition) -> ToolSpec {
        var properties: [String: any Sendable] = [:]
        var required: [String] = []
        for parameter in definition.parameters {
            properties[parameter.name] = [
                "type": parameter.type,
                "description": parameter.description,
            ] as [String: any Sendable]
            if parameter.isRequired { required.append(parameter.name) }
        }
        return [
            "type": "function",
            "function": [
                "name": definition.name,
                "description": definition.description,
                "parameters": [
                    "type": "object",
                    "properties": properties,
                    "required": required,
                ] as [String: any Sendable],
            ] as [String: any Sendable],
        ]
    }

    // MARK: - LFM2 tool block (works around swift-jinja's sorted-key `tojson`)

    /// One tool in the OpenAI key order the Liquid models were trained on,
    /// with Python `json.dumps` spacing. swift-jinja's `tojson` filter sorts
    /// keys (`.sortedKeys`), which put `function` before `type` and
    /// `description` before `name`; LFM2.5-1.2B went silent on that rendering
    /// (0/5 → 5/5 in an mlx-lm replay of the app's exact prompt, 2026-09-05).
    /// Property names are sorted for determinism — measured irrelevant to the
    /// model (two-parameter tool, declaration vs alphabetical: 5/5 both,
    /// 2026-09-06); `required` is emitted only when non-empty. Strings are
    /// escaped like `json.dumps(ensure_ascii=False)`: non-ASCII stays raw UTF-8,
    /// where Python's default would emit `\uXXXX` — tool descriptions are
    /// ASCII today; revisit if a localised description ever reaches a template.
    static func canonicalFunctionJSON(_ spec: ToolSpec, printsEmptyRequired: Bool = false) -> String {
        let function = spec["function"] as? [String: Any] ?? [:]
        let parameters = function["parameters"] as? [String: Any] ?? [:]
        let properties = parameters["properties"] as? [String: Any] ?? [:]
        let required = parameters["required"] as? [String] ?? []
        let props = properties.keys.sorted().map { name -> String in
            let schema = properties[name] as? [String: Any] ?? [:]
            var fields: [String] = []
            if let type = schema["type"] as? String { fields.append("\"type\": \(jsonString(type))") }
            if let description = schema["description"] as? String {
                fields.append("\"description\": \(jsonString(description))")
            }
            return "\(jsonString(name)): {\(fields.joined(separator: ", "))}"
        }
        var params = "\"type\": \"object\", \"properties\": {\(props.joined(separator: ", "))}"
        if !required.isEmpty || printsEmptyRequired {
            params += ", \"required\": [\(required.map(jsonString).joined(separator: ", "))]"
        }
        let name = jsonString(function["name"] as? String ?? "")
        let description = jsonString(function["description"] as? String ?? "")
        return "{\"name\": \(name), \"description\": \(description), \"parameters\": {\(params)}}"
    }

    /// The OpenAI-style wrapper around `canonicalFunctionJSON` (LFM2's `tojson` of the whole tool).
    static func canonicalToolJSON(_ spec: ToolSpec) -> String {
        "{\"type\": \"function\", \"function\": \(canonicalFunctionJSON(spec))}"
    }

    /// The system-turn suffix exactly as the Liquid template would build it —
    /// `"\n" + "List of tools: [" + tools joined by ", " + "]"` — minus the
    /// sorted keys.
    static func lfm2ToolsBlock(_ specs: [ToolSpec]) -> String {
        "\nList of tools: [" + specs.map(canonicalToolJSON).joined(separator: ", ") + "]"
    }

    /// LFM3's `<tools>` block as its template builds it — one `tool_to_json(fn)` line per tool
    /// (the function object, keys in `fn.items()` order), joined by newlines — minus the sorted
    /// keys swift-jinja's `tojson` would impose on a Swift dictionary (the LFM2.5 silence, #232).
    /// `toolSpec(from:)` always carries `required` (empty for a parameterless tool), so Python's print
    /// of our spec — the template's view — shows `"required": []`; LFM2's measured render omits it.
    static func lfm3ToolsBlock(_ specs: [ToolSpec]) -> String {
        "<tools>\n" + specs.map { canonicalFunctionJSON($0, printsEmptyRequired: true) }.joined(separator: "\n")
            + "\n</tools>"
    }

    /// Which Liquid template family a checkpoint carries, when its tool block is ours to
    /// render. `model_type` decides when known (an `lfm3_vl` is a different template, and a
    /// known non-Liquid type wins over a misleading name); else the repo name.
    enum LiquidFamily: Equatable { case lfm2, lfm3 }

    static func liquidFamily(modelType: String?, name: String) -> LiquidFamily? {
        if let type = modelType?.lowercased() {
            if type == "lfm3" { return .lfm3 }
            return type.hasPrefix("lfm2") ? .lfm2 : nil
        }
        let lowered = name.lowercased()
        if lowered.contains("lfm3"), !lowered.contains("vl") { return .lfm3 }
        return lowered.contains("lfm2") ? .lfm2 : nil
    }

    /// What actually goes to the chat template. For `.lfm2` the tools ride
    /// inside the system message (the template inserts a string tool verbatim
    /// and only `tojson`s objects, so passing no tools sidesteps the filter);
    /// every other dialect keeps the template's own rendering. ONE seam for the
    /// stateless turn, the session turn, and the persona-prefix seed, so the
    /// three can never disagree about what the model saw.
    static func templateInputs(
        chat: [Chat.Message], specs: [ToolSpec]?, format: ToolCallFormat, liquid: LiquidFamily?
    ) -> (chat: [Chat.Message], specs: [ToolSpec]?) {
        guard let specs, !specs.isEmpty else { return (chat, specs) }
        var rewritten = chat
        let systemIndex = rewritten.firstIndex(where: { $0.role == .system })
        if format == .lfm2 {
            if let systemIndex {
                rewritten[systemIndex].content += lfm2ToolsBlock(specs)
            } else {
                rewritten.insert(Chat.Message(role: .system, content: lfm2ToolsBlock(specs)), at: 0)
            }
            return (rewritten, nil)
        }
        if liquid == .lfm3 {
            // The template: `system_prompt | trim`, then "\n\n" + the block when the prompt is non-empty.
            let block = lfm3ToolsBlock(specs)
            if let systemIndex {
                let persona = rewritten[systemIndex].content.trimmingCharacters(in: .whitespacesAndNewlines)
                rewritten[systemIndex].content = persona.isEmpty ? block : persona + "\n\n" + block
            } else {
                rewritten.insert(Chat.Message(role: .system, content: block), at: 0)
            }
            return (rewritten, nil)
        }
        return (chat, specs)
    }

    /// The persona-prefix seed's view of `templateInputs`: one system message in, its content + specs out.
    static func seedInputs(
        persona: String, specs: [ToolSpec]?, format: ToolCallFormat, liquid: LiquidFamily?
    ) -> (system: String, specs: [ToolSpec]?) {
        let inputs = templateInputs(
            chat: [Chat.Message(role: .system, content: persona)], specs: specs, format: format, liquid: liquid
        )
        return (inputs.chat[0].content, inputs.specs)
    }

    private static func jsonString(_ value: String) -> String {
        let encoder = JSONEncoder()
        encoder.outputFormatting = .withoutEscapingSlashes
        guard let data = try? encoder.encode(value), let text = String(data: data, encoding: .utf8) else {
            return "\"\""
        }
        return text
    }

    /// Map one transcript turn to a `Chat.Message`. Tool results become the
    /// `.tool` role; an assistant turn that made calls echoes them back in the
    /// model's own dialect so the model sees its prior calls in trained form.
    static func chatMessage(
        from message: ToolMessage, format: ToolCallFormat = .gemma, imagesAllowed: Bool = false,
        liquid: LiquidFamily? = nil
    ) -> Chat.Message {
        switch message {
        case let .system(text):
            return .system(text)
        case let .user(text, images):
            // Images flow ONLY when the backing model is vision-capable (the
            // VLM-loaded tiers: Lil's Qwen3.5-4B since #517, Big's gemma-4-12B)
            // — a text-only checkpoint's processor would choke on (or silently
            // mangle) image parts. Default false keeps every pre-vision call
            // site byte-identical.
            guard imagesAllowed, !images.isEmpty else { return .user(text) }
            return .user(text, images: images.map { .url($0.url) })
        case let .toolResult(_, output):
            // The library's Chat.Message.tool takes only the output text; the
            // model correlates result-to-call by turn order (one result per
            // call, in sequence). Revisit if multi-call round-trips ever need
            // the name for correlation.
            return .tool(output)
        case let .assistant(text, calls):
            guard !calls.isEmpty else { return .assistant(text ?? "") }
            if liquid == .lfm3 {
                // The template writes the content, then render_tool_calls ("\n\n" between calls), no separator.
                return .assistant((text ?? "") + calls.map(lfm3CallText).joined(separator: "\n\n"))
            }
            let renderedCalls = calls.map { callText($0, format: format) }.joined(separator: "\n")
            let content = [text, renderedCalls]
                .compactMap { $0 }
                .filter { !$0.isEmpty }
                .joined(separator: "\n")
            return .assistant(content)
        }
    }

    /// LFM3's own call syntax, as its template's `render_tool_calls` writes it: the `<tool_call>` wrapper
    /// (XMLFunctionParser only fires inside it) and one line per piece. Arguments in key order (a parsed
    /// call keeps no order); values through the template's `render_value`.
    static func lfm3CallText(_ call: ParsedToolCall) -> String {
        let parameters = call.arguments.sorted { $0.key < $1.key }.map { key, value in
            "<parameter=\(key)>\n\(lfm3Value(value))\n</parameter>\n"
        }
        return "<tool_call>\n<function=\(call.name)>\n" + parameters.joined() + "</function>\n</tool_call>"
    }

    /// The template's `render_value`: strings raw, booleans lower-case, null as `null`, collections as
    /// `tojson` (", " / ": " separators), numbers as printed.
    private static func lfm3Value(_ value: M1K3Inference.JSONValue) -> String {
        switch value {
        case let .string(string): string
        case let .bool(flag): flag ? "true" : "false"
        case .null: "null"
        case .int, .double: value.stringValue
        case .array, .object: lfm3JSON(value)
        }
    }

    private static func lfm3JSON(_ value: M1K3Inference.JSONValue) -> String {
        switch value {
        case let .string(string): jsonString(string)
        case let .array(values): "[" + values.map(lfm3JSON).joined(separator: ", ") + "]"
        case let .object(pairs):
            "{" + pairs.sorted { $0.key < $1.key }.map { "\(jsonString($0.key)): \(lfm3JSON($0.value))" }
                .joined(separator: ", ") + "}"
        default: lfm3Value(value)
        }
    }

    /// Render a parsed call back into the model's native call syntax.
    static func callText(_ call: ParsedToolCall, format: ToolCallFormat) -> String {
        switch format {
        case .gemma: gemmaCallText(call)
        case .gemma4: gemma4CallText(call)
        // .qwen35 parses either dialect, but its template PROMPTS the XML one — replay that.
        case .xmlFunction, .qwen35: xmlFunctionCallText(call)
        default: jsonCallText(call)
        }
    }

    /// Gemma 3 dialect: `<start_function_call>call:name{k:value,k:<escape>str<escape>}<end_function_call>`
    /// — string args are escape-wrapped, scalars raw (mirrors GemmaFunctionParser).
    static func gemmaCallText(_ call: ParsedToolCall) -> String {
        gemmaStyleCallText(
            call, startTag: "<start_function_call>", endTag: "<end_function_call>", escapeMarker: "<escape>"
        )
    }

    /// Gemma 4 dialect: `<|tool_call>call:name{k:value,k:<|"|>str<|"|>}<tool_call|>` — Gemma 4
    /// changed BOTH the delimiters and the escape marker from Gemma 3. Mirrors upstream's
    /// `GemmaFunctionParser(.gemma4)` config (ToolCallFormat.createParser in mlx-swift-lm).
    static func gemma4CallText(_ call: ParsedToolCall) -> String {
        gemmaStyleCallText(
            call, startTag: "<|tool_call>", endTag: "<tool_call|>", escapeMarker: "<|\"|>"
        )
    }

    /// Shared Gemma-family call echo, parameterised by the dialect's delimiters +
    /// escape marker (string args escape-wrapped, scalars raw, keys sorted) — the
    /// single algorithm both Gemma 3 and Gemma 4 use, exactly as upstream configures
    /// one `GemmaFunctionParser` per format. Array/object arg VALUES fall back to
    /// `JSONValue.stringValue`: the Gemma dialect (and its upstream parser) handles
    /// only primitives + escaped strings, not nested structured args — true of both.
    private static func gemmaStyleCallText(
        _ call: ParsedToolCall, startTag: String, endTag: String, escapeMarker: String
    ) -> String {
        let arguments = call.arguments
            .sorted { $0.key < $1.key }
            .map { key, value -> String in
                if case let .string(string) = value {
                    return "\(key):\(escapeMarker)\(string)\(escapeMarker)"
                }
                return "\(key):\(value.stringValue)"
            }
            .joined(separator: ",")
        return "\(startTag)call:\(call.name){\(arguments)}\(endTag)"
    }

    /// XML function dialect (Qwen3.5/Nemotron):
    /// `<function=name><parameter=key>value</parameter></function>`
    /// (mirrors the library's XMLFunctionParser pattern).
    static func xmlFunctionCallText(_ call: ParsedToolCall) -> String {
        let parameters = call.arguments
            .sorted { $0.key < $1.key }
            .map { key, value -> String in
                let rendered: String = if case let .string(string) = value {
                    string
                } else {
                    value.stringValue
                }
                return "<parameter=\(key)>\(rendered)</parameter>"
            }
            .joined()
        return "<function=\(call.name)>\(parameters)</function>"
    }

    /// JSON dialect (Qwen/Llama/most): `<tool_call>{"name":…,"arguments":{…}}</tool_call>`.
    static func jsonCallText(_ call: ParsedToolCall) -> String {
        let payload = WireCall(name: call.name, arguments: call.arguments)
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        guard let data = try? encoder.encode(payload),
              let json = String(data: data, encoding: .utf8)
        else {
            return "<tool_call>{\"name\":\"\(call.name)\"}</tool_call>"
        }
        return "<tool_call>\(json)</tool_call>"
    }

    /// Map the library's parsed `ToolCall` to our dialect-free `ParsedToolCall`.
    static func parsedToolCall(from call: MLXLMCommon.ToolCall) -> ParsedToolCall {
        ParsedToolCall(
            name: call.function.name,
            arguments: call.function.arguments.mapValues(jsonValue(from:))
        )
    }

    /// Convert the library's `JSONValue` to ours (identical case sets).
    static func jsonValue(from value: MLXLMCommon.JSONValue) -> M1K3Inference.JSONValue {
        switch value {
        case .null: .null
        case let .bool(bool): .bool(bool)
        case let .int(int): .int(int)
        case let .double(double): .double(double)
        case let .string(string): .string(string)
        case let .array(array): .array(array.map(jsonValue(from:)))
        case let .object(object): .object(object.mapValues(jsonValue(from:)))
        }
    }

    /// Codable shape for serialising a call to the JSON dialect.
    private struct WireCall: Codable {
        let name: String
        let arguments: [String: M1K3Inference.JSONValue]
    }
}

// MARK: - ToolCallingProvider conformance

extension MLXBrainProvider: ToolCallingProvider {
    /// Resolve a model's native tool-call dialect from its identifier. Explicit
    /// configuration wins; otherwise the model family decides. `nil` means we
    /// don't recognise the family → the agent falls back to the ReAct floor
    /// rather than running a native loop that will never parse a call.
    ///
    /// `modelType` is config.json's `model_type` when the repo is already on
    /// disk (`LocalModelConfig`). It decides FIRST: the architecture names the
    /// dialect regardless of what the repo is called — "Qwen3.8-27B" is
    /// model_type qwen3_5 and speaks XML functions, but the name arm alone
    /// read "qwen" and picked JSON, which degrades tool-use to 0/5 silently.
    /// An unknown type falls through to the name heuristic (never to nil).
    static func resolveToolCallFormat(
        for configuration: ModelConfiguration, modelType: String? = nil
    ) -> ToolCallFormat? {
        if let explicit = configuration.toolCallFormat { return explicit }
        if let byType = modelType.flatMap(toolCallFormat(forModelType:)) { return byType }
        let name = configuration.name.lowercased()
        // Gemma 4 emits a NEW dialect (<|tool_call>…<tool_call|>, escape <|"|>) parsed by
        // upstream's GemmaFunctionParser(.gemma4) — available since #183 now that we build
        // off mlx-swift-lm main (see Package.swift). Routes NATIVE instead of the ReAct
        // floor that left gemma-4 reasoning into silence. MUST stay before the generic
        // gemma arm (gemma3n contains "gemma" but not "gemma4" → still .gemma).
        if name.contains("gemma-4") || name.contains("gemma4") { return .gemma4 }
        if name.contains("gemma") { return .gemma }
        // Qwen3.5 is PROMPTED with the XML function dialect but can sporadically emit
        // Hermes JSON in the same <tool_call> frame; upstream's .qwen35 parser accepts
        // both payloads and is what upstream's own inference selects for qwen3_5.
        // (It does NOT fix the `datetime` miss seen 2026-10-07 — that is an orphan
        // `</parameter>` which .qwen35 also rejects as malformed; GEMMA_1_1_PLAN
        // Stream B.) Bonsai-27B is
        // qwen3_5 under a brand id — config model_type + the <function=…>
        // <parameter=…> template verified against HF 2026-07-17, the
        // re-verification the old nil pin demanded. Exact size id: the 8B is
        // dense Qwen3 and rides the .json arm below.
        // Qwen3.8 (Aug 2026) is the same qwen3_5 family under a new number —
        // config verified 2026-09-05. Listed by name for the pre-download case;
        // once config.json is on disk the model_type arm above owns it. Qwen3.6
        // (qwen3_5_moe, config read 2026-10-24) likewise.
        if name.contains("qwen3.5") || name.contains("qwen3_5") || name.contains("qwen3-5")
            || name.contains("qwen3.8") || name.contains("qwen3.6") || name.contains("ternary-bonsai-27b")
        {
            return .qwen35
        }
        // prism-ml's Ternary-Bonsai-8B is Qwen3 QAT under a brand id (no "qwen"
        // substring; verified 2026-07-15: model_type "qwen3", <tool_call> JSON
        // template). Matched by EXACT size id — the 27B is a different family
        // (qwen3_5) and resolves to .qwen35 in the arm above; any future
        // Bonsai size extends per size only with its config + template
        // re-verified.
        if name.contains("qwen") || name.contains("llama") || name.contains("ternary-bonsai-8b")
            || name.contains("mistral") || name.contains("phi") { return .json }
        if name.contains("glm") { return .glm4 }
        if name.contains("lfm2") { return .lfm2 }
        // LFM3 (mlx-swift-lm 3.33.0): upstream's own `toolCallFormat` and the card's
        // `<tool_call><function=…><parameter=…>` (a qwen3_coder superset), template read 2026-11-28.
        if name.contains("lfm3"), !name.contains("vl") { return .xmlFunction }
        return nil
    }

    /// The dialect by architecture (`config.json` model_type), for the families
    /// whose template we have verified. Mirrors upstream's registry names
    /// (`LLMModelFactory` / `VLMModelFactory` keys); a type not listed here
    /// returns nil so the caller falls back to the name heuristic.
    static func toolCallFormat(forModelType modelType: String) -> ToolCallFormat? {
        let type = modelType.lowercased()
        if type.hasPrefix("gemma4") { return .gemma4 }
        if type.hasPrefix("gemma3") || type == "gemma" || type == "gemma2" { return .gemma }
        // qwen3_next is NOT listed: same SSM/hybrid lineage, but its tool template is
        // unverified — add it only with the config + chat_template check the other arms carry.
        if type.hasPrefix("qwen3_5") { return .qwen35 }
        // granite (4.x dense) and nanbeige teach the same <tool_call><function=…>
        // <parameter=…> dialect — both chat templates read 2026-09-26. EXACT
        // types: granitemoe*/granite_speech carry different templates.
        if type == "granite" || type == "nanbeige" { return .xmlFunction }
        if type == "qwen3" || type == "qwen3_moe" || type == "qwen2" || type == "llama" || type == "phi3"
            || type == "mistral" || type == "mistral3" { return .json }
        if type.hasPrefix("glm4") { return .glm4 }
        if type.hasPrefix("lfm2") { return .lfm2 }
        if type == "lfm3" { return .xmlFunction }
        return nil
    }

    /// The post-load half of the resolution (#264). At construction the repo may
    /// not be on disk yet, so `modelType` was nil and a name with no family word
    /// resolved to nil → ReAct floor for the provider's whole life, even after
    /// the loader fetched config.json. Once loaded, the architecture can fill a
    /// nil — but never move a resolved one: the persona-prefix cache and every
    /// seeded turn were rendered in the dialect chosen at init.
    static func lateToolCallFormat(initial: ToolCallFormat?, modelTypeOnDisk: String?) -> ToolCallFormat? {
        guard initial == nil else { return nil }
        return modelTypeOnDisk.flatMap(toolCallFormat(forModelType:))
    }

    /// Where a resolution came from, for the load log: "explicit" (the
    /// configuration pinned it), "config" (config.json's model_type),
    /// "name" (the repo-name heuristic), "none" (ReAct floor).
    static func dialectSource(
        explicit: ToolCallFormat?, byType: ToolCallFormat?, resolved: ToolCallFormat?
    ) -> String {
        if explicit != nil { return "explicit" }
        if byType != nil { return "config" }
        return resolved != nil ? "name" : "none"
    }

    /// True only when the model family has a known dialect — defuses the silent
    /// `.json` fallback trap (a model we can't parse would loop to the cap with
    /// none of the ReAct safety nets).
    public var supportsToolCalls: Bool {
        resolvedToolCallFormat != nil
    }

    /// Per-model prompt layout (see `NativePromptShape`). LFM2 is the measured
    /// case: grounding in the user turn silences its tool calls (0/5 → 5/5 when
    /// moved to the system turn, 2026-09-05). Its recurrent cache can't be
    /// trimmed, so it never had a persona-prefix cache to protect. Extend this
    /// table only with a same-session A/B behind it.
    public var nativePromptShape: NativePromptShape {
        Self.nativePromptShape(forDialect: resolvedToolCallFormat, liquid: liquidFamily, pocketWiring: lfm3PocketWiring)
    }

    static func nativePromptShape(
        forDialect dialect: ToolCallFormat?, liquid: MLXToolMapping.LiquidFamily? = nil, pocketWiring: Bool = false
    ) -> NativePromptShape {
        usesPocketWiring(dialect: dialect, liquid: liquid, pocketWiring: pocketWiring)
            ? .groundingInSystem : .groundingInUser
    }

    /// Which persona this model gets (see `PersonaVariant`). LFM2 (pocket)
    /// keeps its frozen core and the leak-decline beat, both measured on the
    /// 1.2B; the 4B Lil recited the beat to innocent tool requests and gained
    /// every tool fix from the new core. Extend this table only with a
    /// same-session A/B behind it.
    public var personaVariant: PersonaVariant {
        Self.personaVariant(forDialect: resolvedToolCallFormat, liquid: liquidFamily, pocketWiring: lfm3PocketWiring)
    }

    static func personaVariant(
        forDialect dialect: ToolCallFormat?, liquid: MLXToolMapping.LiquidFamily? = nil, pocketWiring: Bool = false
    ) -> PersonaVariant {
        usesPocketWiring(dialect: dialect, liquid: liquid, pocketWiring: pocketWiring) ? .pocket : .standard
    }

    /// LFM2 (the shipped pocket) always; LFM3 only on the `lfm3PocketWiring` A/B arm — the house
    /// rule is that these tables grow only with a same-session A/B behind them (2026-11-28 audition).
    private static func usesPocketWiring(
        dialect: ToolCallFormat?, liquid: MLXToolMapping.LiquidFamily?, pocketWiring: Bool
    ) -> Bool {
        dialect == .lfm2 || (liquid == .lfm3 && pocketWiring)
    }

    /// The argv-domain A/B switch (`M1K3 -lfm3PocketWiring YES`): LFM3 gets the pocket persona and
    /// system-turn grounding. Off (absent) is the standard wiring every other family gets.
    static func lfm3PocketWiring(from defaults: UserDefaults) -> Bool {
        defaults.bool(forKey: "lfm3PocketWiring")
    }

    /// Run one model turn over the transcript + tools, returning structure. The
    /// library parses the model's native dialect into `.toolCall` events inline;
    /// we collect them (and any free text) into a `ToolTurn`. Stateless-renders-
    /// array: the whole transcript is re-rendered each call so the agent keeps
    /// owning it (for the trace + observation rescue), per the 12a challenger pass.
    public func continueToolTurn(messages: [ToolMessage], tools: [ToolDefinition]) async throws -> ToolTurn {
        try await MLXGuardedEvaluation.during("M1K3 tool turn") {
            try await continueToolTurnHeld(messages: messages, tools: tools)
        }
    }

    private func continueToolTurnHeld(messages: [ToolMessage], tools: [ToolDefinition]) async throws -> ToolTurn {
        let container = try await ensureLoaded()
        // Unreachable via LocalAgent (supportsToolCalls == false gates this
        // path for an unrecognised family), but this is public API — throwing
        // beats silently rendering the wrong dialect and never parsing a call.
        guard let format = resolvedToolCallFormat else {
            throw InferenceError.generationFailed(
                "no tool-call dialect resolved for this model family"
            )
        }
        let parameters = generateParameters
        let prefixNeeded = thinkPrefixNeeded
        let thinkingContext = thinkingAdditionalContext
        // An agent turn runs several generations back-to-back; reclaim after
        // each so their peaks don't compound in the process-global MLX cache.
        defer { MLXMemoryBudget.reclaim(label: "toolTurn") }

        let liquid = liquidFamily
        return try await container.perform { context in
            let rendered = MLXToolMapping.templateInputs(
                chat: messages.map { MLXToolMapping.chatMessage(from: $0, format: format, liquid: liquid) },
                specs: tools.isEmpty ? nil : tools.map(MLXToolMapping.toolSpec(from:)),
                format: format,
                liquid: liquid
            )
            let userInput = UserInput(
                chat: rendered.chat,
                tools: rendered.specs,
                additionalContext: thinkingContext
            )
            let input = try await context.processor.prepare(input: userInput)

            let stream = try MLXLMCommon.generate(input: input, parameters: parameters, context: context)
            var text = ""
            var calls: [ParsedToolCall] = []
            var rejections: [RejectedToolCall] = []
            for await event in stream {
                switch event {
                case let .chunk(piece):
                    text += piece
                case let .toolCall(libraryCall):
                    calls.append(MLXToolMapping.parsedToolCall(from: libraryCall))
                case let .rejectedToolCall(rejection):
                    if let repaired = Qwen35CallRepair.recover(
                        rejection, offered: Qwen35CallRepair.offeredNames(rendered.specs)
                    ) {
                        calls += repaired.map(MLXToolMapping.parsedToolCall(from:))
                        ToolTurnDiagnostics.logRepaired(
                            rejection, names: repaired.map(\.function.name), label: "toolTurn"
                        )
                    } else {
                        rejections.append(rejection)
                        ToolTurnDiagnostics.logRejected(rejection, label: "toolTurn")
                    }
                case let .info(info):
                    logGenerationInfo(info, label: "toolTurn", model: modelIdentifier)
                case .reasoning, .steering:
                    // 3.33's cases: `reasoningConfig` is cleared at load (RawGenerationStream), so
                    // thinking arrives in `.chunk`; no steering is ever configured here.
                    break
                @unknown default:
                    break
                }
            }
            if calls.isEmpty {
                ToolTurnDiagnostics.noteNoCall(
                    label: "toolTurn", rejections: rejections.count, toolNames: tools.map(\.name), text: text
                ) { context.tokenizer.decode(tokenIds: input.text.tokens.asArray(Int.self)) }
                let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
                let prose = Self.normaliseThinkPrefix(trimmed, preOpened: prefixNeeded)
                guard rejections.isEmpty else {
                    return .rejectedToolCalls(reason: ToolTurnDiagnostics.rejectionSummary(rejections), text: prose)
                }
                return ToolTurn.text(prose)
            }
            return ToolTurn.toolCalls(calls)
        }
    }

    /// The REAL session: one KV cache for the whole agent turn. Iteration ≥2
    /// renders and prefills only the new tool-result messages — the prompt,
    /// grounding, tool specs, and every prior generation are already in the
    /// cache (upstream ChatSession's delta-render pattern, with our loop in
    /// control).
    /// Pre-build the persona-prefix KV for `tools` so the FIRST turn starts
    /// from a cached copy instead of paying the build on its critical path.
    /// Measured 2026-07-12 (SelfTest PREFIXWARM, 2 runs/tier): the build costs
    /// ~1.9 s on lil and ~3.3 s on big — measured on the SLOT-HOLDERS AT THE
    /// TIME (lil: Qwen3-4B; big: gemma-4-e4b). Both slots have since moved
    /// (lil→Instruct-2507 2026-07-16, big→gemma-4-12B 2026-07-15) and are
    /// unmeasured here — re-run PREFIXWARM to refresh; a warm turn's first
    /// token lands in ~150–190 ms. Best-effort and idempotent: any
    /// failure just logs — the turn falls back to building inline, exactly the
    /// pre-warm behavior. Key parity with the live turn is structural: both
    /// route through `MLXToolMapping.prefixInputs` (pinned in tests). A turn
    /// racing the warm queues behind it on the ModelContainer, and that can cost
    /// it builds it never uses (2026-10-20: a plain first turn waited behind the
    /// headless and interactive palettes). Cancelled warms skip the build.
    public func warmPersonaPrefix(tools: [ToolDefinition]) async {
        do {
            let container = try await ensureLoaded()
            // A swap cancels the outgoing brain's warm: don't start a prefill for it
            // (a build already running finishes).
            try Task.checkCancellation()
            let inputs = MLXToolMapping.prefixInputs(for: tools)
            let seed = try await buildPersonaPrefixSnapshot(
                container: container,
                specs: inputs.specs,
                toolNames: inputs.toolNames
            )
            if let seed {
                let model = modelIdentifier
                mlxToolLog.notice(
                    "persona prefix warmed [\(model, privacy: .public)]: \(seed.tokenIDs.count) tokens, \(tools.count) tool(s)"
                )
            }
        } catch {
            let model = modelIdentifier
            mlxToolLog.notice(
                "persona prefix warm skipped [\(model, privacy: .public)]: \(String(describing: error), privacy: .public)"
            )
        }
    }

    /// The exact token cost of the persona+tool-spec KV-seed for `tools` — what
    /// `makeToolTurnSession` prefills ONCE per (model × tools × persona),
    /// before a single per-turn token is sent. This is the measurement seam
    /// for the prompt-size instrument (PromptSizeStage): the seed is never
    /// rendered as a flat prompt string, so it can't be counted by splitting
    /// one — but it IS available without running a generation. Reuses
    /// `personaPrefixSnapshot`/`MLXToolMapping.prefixInputs`, the same
    /// derivation `warmPersonaPrefix` and the live turn use, so this can't
    /// drift from what the model actually saw. `nil` when the prefix can't be
    /// built (best-effort, same contract as `personaPrefixSnapshot`) — never a
    /// confident zero.
    public func seedPrefixTokenCount(tools: [ToolDefinition]) async -> Int? {
        do {
            let container = try await ensureLoaded()
            let inputs = MLXToolMapping.prefixInputs(for: tools)
            guard let seed = await personaPrefixSnapshot(
                container: container, specs: inputs.specs, toolNames: inputs.toolNames
            ) else { return nil }
            return seed.tokenCount
        } catch {
            return nil
        }
    }

    public func makeToolTurnSession(
        tools: [ToolDefinition],
        options: ToolTurnOptions
    ) async throws -> any ToolTurnSession {
        // Same gate as continueToolTurn: an unrecognised family must not get
        // a session that renders the wrong dialect.
        guard let format = resolvedToolCallFormat else {
            throw InferenceError.generationFailed(
                "no tool-call dialect resolved for this model family"
            )
        }
        let container = try await ensureLoaded()
        // Persona (and tools — they render in the SAME system block) prefilled
        // once per (model × tools × persona); this turn starts from a copy.
        // prefixInputs is the SHARED key derivation with warmPersonaPrefix —
        // don't inline it here or the launch warm drifts off this key.
        // (enable_thinking only touches the generation suffix, template-probe
        // verified — the cached prefix is identical either way.)
        let inputs = MLXToolMapping.prefixInputs(for: tools)
        // Conversation tail first, persona fallback — the tail always BEGINS
        // with the persona render (same key), so it can only ever reuse more,
        // and any divergence fails soft through the common-prefix arithmetic.
        // Background utilities skip the tail both ways for the same reason
        // they never BUILD a persona prefix: a title turn's render would
        // produce a useless tail, and adopting it would displace the live
        // conversation's seed.
        let key = toolTurnCacheKey(toolNames: inputs.toolNames)
        let background = InferenceIntent.isBackgroundUtility
        let seed: PersonaPrefixSnapshot?
        let seedSource: PrefixSeedSource
        // An EXACT tail (checkpoint mode's, 2026-10-25) is not the seed but a second candidate beside the
        // persona: the session's ledger picks the longest strict prefix of the render, so a tail the
        // conversation moved away from loses to the persona instead of forcing a fresh prefill.
        var tailCandidate: ConversationTailCache.ExactTail?
        var previousRender: [Int]?
        let checkpointTails = !background && Self.conversationTailCheckpointsEnabled()
        if !background, let tail = conversationTail.snapshot(for: key) {
            // The live-path tail (trimmable tiers): the seed itself, as before.
            seed = tail
            seedSource = .conversation
        } else {
            seed = await personaPrefixSnapshot(
                container: container,
                specs: inputs.specs,
                toolNames: inputs.toolNames,
                key: key
            )
            seedSource = seed == nil ? .none : .persona
            // A handle, not a copy: the session copies the tail only if its plan picks it.
            if checkpointTails, seed != nil {
                tailCandidate = conversationTail.exactTail(for: key)
                previousRender = conversationTail.previousRender(for: key)
            }
        }
        let adoptTail: (([KVCache], [Int]) -> ConversationTailCache.AdoptOutcome)? = background
            ? nil
            : { [conversationTail] cache, ids in
                conversationTail.adopt(cache, tokenIDs: ids, for: key)
            }
        let adoptCheckpoint: MLXToolTurnSession.AdoptCheckpoint? = checkpointTails
            ? { [conversationTail] cache, ids, state, bytes in
                conversationTail.adoptCheckpoint(cache(), tokenIDs: ids, state: state, bytes: bytes, for: key)
            }
            : nil
        let recordRender: (([Int]) -> Void)? = checkpointTails
            ? { [conversationTail] ids in conversationTail.recordRender(ids, for: key) }
            : nil
        // Per-turn thinking, decided ONLY from this turn's flag + the family's
        // toggle capability — never the provider's construction-time thinking
        // state (which would silently override a turn that asked to think).
        let thinking = Self.toolTurnThinkingDecision(
            turnThinking: options.thinkingEnabled,
            supportsToggle: supportsThinkingToggle,
            preOpensThink: preOpensThinkTemplate
        )
        return MLXToolTurnSession(
            container: container,
            modelID: modelIdentifier,
            parameters: generateParameters,
            format: format,
            liquid: liquidFamily,
            specs: inputs.specs,
            thinkingContext: thinking.context,
            prefixNeeded: thinking.prefixNeeded,
            imagesAllowed: supportsImageInput,
            seed: seed,
            seedSource: seedSource,
            // With grounding riding the system turn the persona seed is a
            // prefix of the PERSONA only, never of the whole system message —
            // falling short there is the layout, not a drift to alarm on.
            seedMayFallShort: nativePromptShape == .groundingInSystem,
            adoptTail: adoptTail,
            tail: tailCandidate,
            stablePrefix: checkpointTails ? options.stablePrefix : nil,
            previousRender: previousRender,
            adoptCheckpoint: adoptCheckpoint,
            recordRender: recordRender
        )
    }

    /// The cross-turn tail checkpoint (ExactPrefixReuse.tailCut, 2026-10-25): desktop only — the cut
    /// cache is a full-precision copy of the conversation's prefix (up to `ConversationTailCache
    /// .maxCheckpointBytes`), and iOS/visionOS live under a jetsam limit where the failure is a kill.
    /// `-conversationTailCheckpoint NO` is the kill switch, mirroring `-wrappedPersonaSeed`.
    static func conversationTailCheckpointsEnabled(
        arguments: [String: Any] = UserDefaults.standard.volatileDomain(forName: UserDefaults.argumentDomain)
    ) -> Bool {
        #if os(iOS) || os(visionOS)
            return false
        #else
            guard let raw = arguments["conversationTailCheckpoint"] as? String else { return true }
            return !["no", "0", "false", "off"].contains(raw.lowercased())
        #endif
    }

    /// Per-turn thinking decision (pure). `supportsToggle` (does the family read
    /// `enable_thinking`?) gates suppression; `preOpensThink` (does the template
    /// pre-open `<think>`? — Qwen3.5 only) gates the synthetic opener. These are
    /// SEPARATE: dense Qwen3 toggles thinking but does NOT pre-open, so a fast turn
    /// suppresses (`enable_thinking:false`) while a thinking turn adds no opener
    /// (the model emits its own). Independent of construction-time `thinkingEnabled`
    /// so the in-turn decision wins.
    static func toolTurnThinkingDecision(
        turnThinking: Bool,
        supportsToggle: Bool,
        preOpensThink: Bool
    ) -> (context: [String: any Sendable]?, prefixNeeded: Bool) {
        let suppressThinking = supportsToggle && !turnThinking
        return (
            suppressThinking ? ["enable_thinking": false] : nil,
            turnThinking && preOpensThink
        )
    }
}

/// Per-turn MLX session: a live `[KVCache]` shared across the turn's
/// generations. `@unchecked Sendable`: the agent loop sends strictly serially,
/// state hands off through a Mutex, and the cache arrays are evaluated by the
/// generation loop before the next send (the same cross-isolation contract
/// upstream ChatSession relies on).
/// Why did a tool turn produce no call? The runtime STRIPS a rejected call's
/// protocol span from the streamed text, so without these lines a rejected
/// call is indistinguishable from "the model never called" (LFM2.5-1.2B read
/// 0/6 that way on 2026-09-05). Shared by the stateless and session loops.
enum ToolTurnDiagnostics {
    /// What the agent loop steers a retry with (#418): reason code, tool name and the
    /// library's diagnostic `detail` per rejection, `;`-joined. Never the raw text —
    /// that can carry argument values, and this string goes back into the prompt. The
    /// detail is upstream's and documented as raw-free, but its length is not ours to
    /// trust, so it is capped at `detailCap` characters.
    static let detailCap = 300

    static func rejectionSummary(_ rejections: [RejectedToolCall]) -> String {
        rejections.map { rejection in
            var line = rejection.reason.rawValue
            if let tool = rejection.toolName { line += " (\(tool))" }
            if let detail = rejection.detail, !detail.isEmpty {
                line += ": " + (detail.count > detailCap ? detail.prefix(detailCap) + "…" : detail)
            }
            return line
        }.joined(separator: "; ")
    }

    /// A rejected call `Qwen35CallRepair` recovered. Tool names only — every one is a declared tool
    /// (the repair refuses any other), never argument values; the raw text stays out.
    static func logRepaired(_ rejection: RejectedToolCall, names: [String], label: String) {
        let reason = rejection.reason.rawValue
        let tools = names.joined(separator: ",")
        mlxToolLog.notice(
            """
            \(label, privacy: .public) REPAIRED tool call: reason=\(reason, privacy: .public) \
            tools=[\(tools, privacy: .public)] (orphan </parameter> dropped)
            """
        )
    }

    static func logRejected(_ rejection: RejectedToolCall, label: String) {
        let reason = rejection.reason.rawValue
        let tool = rejection.toolName ?? "?"
        let format = String(describing: rejection.format)
        let preview = rejection.rawTextPreview
        // Model text stays PRIVATE in the unified log (the issue-report bundle
        // reads the last ten minutes of it); it goes public only when the
        // harness dump is on, i.e. never on a user's machine.
        if dumpDirectory != nil {
            mlxToolLog.notice(
                "\(label, privacy: .public) REJECTED tool call: reason=\(reason, privacy: .public) tool=\(tool, privacy: .public) format=\(format, privacy: .public) raw=\(preview, privacy: .public)"
            )
        } else {
            mlxToolLog.notice(
                "\(label, privacy: .public) REJECTED tool call: reason=\(reason, privacy: .public) tool=\(tool, privacy: .public) format=\(format, privacy: .public) raw=\(preview, privacy: .private)"
            )
        }
    }

    /// A no-call turn. Always: one content-free notice (count + tool count) —
    /// this branch is ALSO every ordinary final answer, so nothing heavier
    /// runs unless something is off. On an anomaly (a rejection happened) or
    /// when a harness dump is asked for: decode the prompt ONCE, check every
    /// tool name reached it, log the raw head of the reply, dump.
    static func noteNoCall(
        label: String, rejections: Int, toolNames: [String], text: String, decodePrompt: () -> String
    ) {
        mlxToolLog.notice(
            "\(label, privacy: .public) no call: rejections=\(rejections) tools=\(toolNames.count)"
        )
        guard rejections > 0 || dumpDirectory != nil else { return }
        let promptText = decodePrompt()
        let promptHasTools = toolNames.allSatisfy { promptText.contains($0) }
        let rawHead = String(text.prefix(220))
        // Same rule as `logRejected`: reply text is private unless the harness dump is on.
        if dumpDirectory != nil {
            mlxToolLog.notice(
                "\(label, privacy: .public) no call detail: promptHasTools=\(promptHasTools) raw=\(rawHead, privacy: .public)"
            )
        } else {
            mlxToolLog.notice(
                "\(label, privacy: .public) no call detail: promptHasTools=\(promptHasTools) raw=\(rawHead, privacy: .private)"
            )
        }
        dumpPromptIfAsked(promptText, reply: text)
    }

    /// Harness-only: `M1K3_SELFTEST_DUMP_PROMPT=<dir inside the app container>`.
    private static var dumpDirectory: String? {
        let dir = ProcessInfo.processInfo.environment["M1K3_SELFTEST_DUMP_PROMPT"]
        return (dir?.isEmpty ?? true) ? nil : dir
    }

    /// Writes a no-call turn's rendered prompt + reply so the exact bytes can
    /// be replayed through mlx-lm (how the sorted-key bug was found). No-op
    /// without the variable; never set in production.
    static func dumpPromptIfAsked(_ prompt: String, reply: String) {
        guard let dir = dumpDirectory else { return }
        let stamp = Int(Date().timeIntervalSince1970 * 1000)
        let url = URL(fileURLWithPath: dir).appendingPathComponent("prompt-\(stamp).txt")
        do {
            try (prompt + "\n\n=== REPLY ===\n" + reply).write(to: url, atomically: true, encoding: .utf8)
        } catch {
            // A path outside the app container is silently unwritable under the
            // sandbox — say so, or the next person rediscovers it.
            mlxToolLog.notice("prompt dump failed (\(dir, privacy: .public)): \(String(describing: error), privacy: .public)")
        }
    }

    static func toolNames(from specs: [ToolSpec]?) -> [String] {
        (specs ?? []).compactMap { ($0["function"] as? [String: Any])?["name"] as? String }
    }
}

final class MLXToolTurnSession: ToolTurnSession, @unchecked Sendable {
    private let container: ModelContainer
    private let modelID: String
    private let parameters: GenerateParameters
    private let format: ToolCallFormat
    /// The Liquid template family, when the `<tools>` block is ours to render (templateInputs).
    private let liquid: MLXToolMapping.LiquidFamily?
    private let specs: [ToolSpec]?
    private let thinkingContext: [String: any Sendable]?
    private let prefixNeeded: Bool
    /// Whether this session's model consumes attached images (VLM-loaded).
    /// False drops images at the chat mapping — text renders identically.
    private let imagesAllowed: Bool

    /// Serial-use contract (why @unchecked is sound): `LocalAgent` is an
    /// actor and `runNativeLoop` awaits each `send` — and calls `finish()`
    /// only after the loop returns — so these are only ever touched one call
    /// at a time, inside `container.perform`'s isolation. The actor enforces
    /// what the compiler can't check here. A Mutex can't hold a non-Sendable
    /// KVCache without tripping region isolation on the way out.
    private var kvCache: [KVCache]?
    /// An EXACT mirror of the token sequence the live cache holds, so a
    /// token-level common prefix against the next render is positionally-valid
    /// KV. Seeded from the persona prefix; kept in sync on every send (trim the
    /// generated tail, set to the rendered fullIDs). The whole reuse scheme
    /// rests on this staying truthful — see CrossTurnCacheReuse.
    private var cachedIDs: [Int]
    /// One exact prefix: a cache holding exactly `ids`, prefilled without a
    /// sampled token, and the model state that belongs with it.
    private struct ExactCheckpoint {
        let cache: [KVCache]
        let ids: [Int]
        let state: LMOutput.State?
    }

    /// Checkpoint mode (ExactPrefixReuse): an exact seed on a cache that can
    /// never be trimmed (Qwen3.5's MambaCache layers). The live cache is spent
    /// once a turn samples into it, so reuse runs off `checkpoints` instead:
    /// `[0]` the pristine seed (only ever copied), `[1]` the rolling checkpoint
    /// the last send left at its render's last token. `kvCache`/`cachedIDs`
    /// stay empty in this mode.
    private let usesCheckpoints: Bool
    private var checkpoints: [ExactCheckpoint] = []
    /// The previous turn's tail checkpoint (2026-10-25), one more candidate for the FIRST send's plan
    /// beside the pristine persona: consumed by that plan whether or not it wins (not a prefix of this
    /// render means the conversation moved away from it). A handle — its cache is copied only if the
    /// plan picks it. Nil on the live-cache path.
    private var tailCheckpoint: ConversationTailCache.ExactTail?
    /// The previous turn's first render, for the tail cut; nil = nothing to cut against.
    private let previousRender: [Int]?
    /// The caller-marked stable prefix of the opening messages (2026-10-26): on the first send the
    /// transcript is rendered again cut there, and that render's common prefix with the full one is
    /// where the tail is cut today (`ExactPrefixReuse.tailCut(stable:)`).
    private let stablePrefix: ToolTurnStablePrefix?
    /// Hand-off for the tail checkpoint this turn cuts (nil = checkpoint tails off). The cache is an
    /// autoclosure so a refused checkpoint (over the byte cap) is never copied.
    typealias AdoptCheckpoint = (
        _ cache: () -> [KVCache], _ ids: [Int], _ state: LMOutput.State?, _ bytes: Int
    ) -> ConversationTailCache.AdoptOutcome
    private let adoptCheckpoint: AdoptCheckpoint?
    /// Where the first send's render goes so the NEXT turn can cut against it.
    private let recordRender: (([Int]) -> Void)?
    /// Sends so far this session — the first send is the one whose reuse SHOULD
    /// equal the seeded persona prefix, so a shortfall there is a diagnosable
    /// seed/render mismatch (logged, decoded).
    private var sendCount = 0
    /// Where the seed came from — printed in the reuse log so a working
    /// conversation tail is distinguishable from a warm persona prefix.
    private let seedSource: PrefixSeedSource
    /// True when the provider's prompt shape puts grounding in the system turn
    /// (`.groundingInSystem`): the persona seed then legitimately stops at the
    /// persona, so the first-send miss diagnostic stays quiet.
    private let seedMayFallShort: Bool
    /// Hand-off for the end-of-turn cache (nil = drop, today's behaviour).
    /// Installed by the provider for interactive turns only.
    private let adoptTail: (([KVCache], [Int]) -> ConversationTailCache.AdoptOutcome)?
    /// The full conversation — re-rendered every turn so strict templates
    /// (Qwen3.5's "No user query found") always see the user query; only the
    /// suffix beyond `cachedIDs` is actually prefilled.
    private var transcript = ToolTurnTranscript()

    init(
        container: ModelContainer,
        modelID: String,
        parameters: GenerateParameters,
        format: ToolCallFormat,
        liquid: MLXToolMapping.LiquidFamily?,
        specs: [ToolSpec]?,
        thinkingContext: [String: any Sendable]?,
        prefixNeeded: Bool,
        imagesAllowed: Bool = false,
        seed: PersonaPrefixSnapshot? = nil,
        seedSource: PrefixSeedSource = .none,
        seedMayFallShort: Bool = false,
        adoptTail: (([KVCache], [Int]) -> ConversationTailCache.AdoptOutcome)? = nil,
        tail: ConversationTailCache.ExactTail? = nil,
        stablePrefix: ToolTurnStablePrefix? = nil,
        previousRender: [Int]? = nil,
        adoptCheckpoint: AdoptCheckpoint? = nil,
        recordRender: (([Int]) -> Void)? = nil
    ) {
        self.seedMayFallShort = seedMayFallShort
        self.previousRender = previousRender
        self.stablePrefix = stablePrefix
        self.adoptCheckpoint = adoptCheckpoint
        self.recordRender = recordRender
        self.container = container
        self.modelID = modelID
        self.parameters = parameters
        self.format = format
        self.liquid = liquid
        self.specs = specs
        self.thinkingContext = thinkingContext
        self.prefixNeeded = prefixNeeded
        self.imagesAllowed = imagesAllowed
        self.seedSource = seedSource
        self.adoptTail = adoptTail
        let usesCheckpoints = seed.map {
            ExactPrefixReuse.usesCheckpoints(seedExact: $0.exact, seedLayersTrimmable: $0.cache.map(\.isTrimmable))
        } ?? false
        self.usesCheckpoints = usesCheckpoints
        if usesCheckpoints, let seed {
            checkpoints = [ExactCheckpoint(cache: seed.cache, ids: seed.tokenIDs, state: seed.state)]
            // The store vouches an exact tail; the planner decides if it fits this render.
            tailCheckpoint = tail
            kvCache = nil
            cachedIDs = []
        } else {
            kvCache = seed?.cache
            cachedIDs = seed?.tokenIDs ?? []
        }
    }

    func send(
        _ messages: [ToolMessage],
        onToken: @escaping @Sendable (String) -> Void
    ) async throws -> ToolTurn {
        // Each agent step holds the activity (GenerationActivity) while it renders,
        // prefills and decodes; LocalAgent.run holds it across the whole turn too, so
        // tool execution between steps is covered (the nested holds share one assertion).
        try await MLXGuardedEvaluation.during("M1K3 agent step") {
            try await sendHeld(messages, onToken: onToken)
        }
    }

    private func sendHeld(
        _ messages: [ToolMessage],
        onToken: @escaping @Sendable (String) -> Void
    ) async throws -> ToolTurn {
        let format = format
        let parameters = parameters
        let prefixNeeded = prefixNeeded
        let thinkingContext = thinkingContext
        // Qwen3.5's template pre-opens <think> — surface the opener so live
        // splitting engages from the generation's first real token.
        if prefixNeeded { onToken("<think>") }

        let queued = ContinuousClock.now
        return try await container.perform { context in
            let entered = ContinuousClock.now
            self.transcript.recordSent(messages)

            // Render the WHOLE conversation (system + goal + every assistant
            // call + every tool result). A full array always carries the user
            // query, so strict templates never reject it — but we prefill only
            // the suffix past what the live cache already holds.
            let imagesAllowed = self.imagesAllowed
            let rendered = MLXToolMapping.templateInputs(
                chat: self.transcript.full.map {
                    MLXToolMapping.chatMessage(
                        from: $0, format: format, imagesAllowed: imagesAllowed, liquid: self.liquid
                    )
                },
                specs: self.specs, format: format, liquid: self.liquid
            )
            let prepared = try await context.processor.prepare(
                input: UserInput(chat: rendered.chat, tools: rendered.specs, additionalContext: thinkingContext)
            )
            let fullIDs = prepared.text.tokens.asArray(Int.self)
            self.logSendPhases(
                send: self.sendCount + 1,
                waitMS: Self.wholeMilliseconds(queued.duration(to: entered)),
                renderMS: Self.wholeMilliseconds(entered.duration(to: .now)),
                tokens: fullIDs.count
            )

            // An image anywhere in the render vetoes the suffix fast path:
            // slicing to raw token ids would drop the pixels (LMInput.image
            // rides beside the tokens with absolute position ids). The full
            // prepared input prefills on a fresh cache instead — correct,
            // just re-prefills the persona. (Also true on iteration 2+ of an
            // image turn: the image re-encodes each iteration. Optimization
            // follow-up, not a correctness issue.)
            let turnCarriesImages = imagesAllowed
                && self.transcript.full.contains {
                    if case let .user(_, images) = $0 { return !images.isEmpty }
                    return false
                }

            // The caller-marked stable prefix (2026-10-26): on the first send, render the transcript cut
            // at the marker and tokenise it; its common prefix with the full render is where the tail
            // is cut today, instead of waiting for the next turn's render (ExactPrefixReuse.tailCut).
            // An optimisation only, so a template that rejects the cut (a system-only render on the
            // lfm2 shape: "no user query") leaves it nil — the LCP cut stands — and an image turn,
            // which vetoes the fast path anyway, skips it (review fold).
            var stableIDs: [Int]?
            if self.sendCount == 0, self.adoptCheckpoint != nil, !turnCarriesImages,
               let stablePrefix = self.stablePrefix,
               let cut = Self.stableTranscript(self.transcript.full, prefix: stablePrefix)
            {
                let stableRender = MLXToolMapping.templateInputs(
                    chat: cut.map {
                        MLXToolMapping.chatMessage(
                            from: $0, format: format, imagesAllowed: imagesAllowed, liquid: self.liquid
                        )
                    },
                    specs: self.specs, format: format, liquid: self.liquid
                )
                let stableInput = UserInput(
                    chat: stableRender.chat, tools: stableRender.specs, additionalContext: thinkingContext
                )
                stableIDs = (try? await context.processor.prepare(input: stableInput))?
                    .text.tokens.asArray(Int.self)
            }

            // In checkpoint mode the seed lives in `checkpoints[0]`, not the live cache.
            let seedIDs = self.usesCheckpoints ? (self.checkpoints.first?.ids ?? []) : self.cachedIDs
            let seedCount = seedIDs.count
            let reuse = CrossTurnCacheReuse.suffixReuseAllowed(turnCarriesImages: turnCarriesImages)
                ? CrossTurnCacheReuse.reusableLength(
                    cached: seedIDs,
                    full: fullIDs,
                    hasCache: self.usesCheckpoints ? !self.checkpoints.isEmpty : self.kvCache != nil
                )
                : 0
            // Diagnose a first-send seed miss: the PERSONA prefix SHOULD be a
            // full prefix of the first render. If reuse falls short, decode the
            // tokens either side of the divergence so the cause is visible (a
            // tool-JSON ordering drift, a persona-text mismatch, …). Persona
            // seeds ONLY: a conversation tail legitimately falls short whenever
            // the grounding changed or the history window slid — that's the
            // fail-soft working as designed, not a mismatch to alarm on.
            if self.seedSource == .persona, !self.seedMayFallShort,
               self.sendCount == 0, seedCount > 0, reuse < seedCount, !turnCarriesImages
            {
                let window = { (ids: [Int]) -> String in
                    let lo = max(0, reuse - 3), hi = min(ids.count, reuse + 8)
                    return context.tokenizer.decode(tokenIds: Array(ids[lo ..< hi]))
                }
                self.logSeedReuseMiss(
                    at: reuse, of: seedCount, seed: window(seedIDs), render: window(fullIDs)
                )
            }
            self.sendCount += 1
            var cache: [KVCache]
            var input: LMInput
            // The state that belongs with `cache` (a checkpoint's own; nil fresh).
            var state: LMOutput.State?
            // Reuse only a LINEAR cache: trimming a wrapped sliding-window cache
            // (gemma-4's RotatingKVCache) underflows its rotation pointer and the
            // next decode asserts in temporalOrder. isTrimmable==false flags the
            // wrap; one wrapped layer vetoes reuse (rebuild fresh — correct, just
            // re-prefills the prefix).
            let reusable = CrossTurnCacheReuse.cacheReusable(
                layersTrimmable: self.kvCache?.map(\.isTrimmable) ?? []
            )
            // Keep the cachedIDs mirror truthful at EVERY throw point: if
            // generate() below throws (cancellation, model error) the end-of-
            // turn mirror update never runs, and a stale mirror against a
            // trimmed/fresh cache corrupts the NEXT turn's reuse computation —
            // a suffix-only prefill into a cache that doesn't hold the prefix.
            // If generate() throws AFTER partially prefilling, the mirror
            // UNDERSTATES the cache — safe: the next turn computes a shorter
            // reuse and trims against layer.offset (the cache's real state).
            // Only an OVERSTATED mirror corrupts, and no path produces one.
            if self.usesCheckpoints {
                let turn = try self.fromCheckpoint(
                    fullIDs: fullIDs, prepared: prepared, turnCarriesImages: turnCarriesImages, context: context,
                    stableIDs: stableIDs
                )
                (cache, input, state) = (turn.cache, turn.input, turn.state)
                // Per-step RAM (#509 follow-up): the checkpoints are full-precision
                // copies of the transcript's cache, so this is the number that says
                // whether "flat per step" holds across a long agent turn.
                MLXMemoryBudget.logSnapshot(label: ExactPrefixReuse.stepSnapshotLabel(
                    step: self.sendCount, reused: turn.reused, total: fullIDs.count
                ))
            } else if reuse > 0, reusable, let existing = self.kvCache {
                // Keep the reusable prefix; trim past it (the prior turn's
                // generated tail + any divergence) and prefill only the rest.
                for layer in existing {
                    let extra = layer.offset - reuse
                    if extra > 0 { _ = layer.trim(extra) }
                }
                cache = existing
                self.cachedIDs = Array(fullIDs[..<reuse])
                input = LMInput(tokens: MLXArray(Array(fullIDs[reuse...])))
            } else {
                cache = try context.model.newCache(parameters: parameters)
                self.cachedIDs = []
                input = prepared
            }
            // Report what was APPLIED, not what was computed. Until 2026-08-09
            // this logged the common-prefix length whether or not reuse
            // survived the `reusable` veto — so on gemma-4, where a 1024-token
            // sliding window means the cache wraps on every real turn and reuse
            // is ALWAYS vetoed, it cheerfully reported "1776/2750 from cache"
            // while re-prefilling all 2750. An instrument that reports intent
            // as outcome hides the thing it exists to measure.
            if !self.usesCheckpoints {
                self.logPrefillReuse(
                    reused: (reuse > 0 && reusable) ? reuse : 0,
                    total: fullIDs.count,
                    vetoed: reuse > 0 && !reusable,
                    source: self.seedSource.rawValue
                )
            }
            // Checkpoint mode never keeps a live cache: it is spent once decode
            // samples into it, and holding it past a throw only pins memory.
            if !self.usesCheckpoints { self.kvCache = cache }

            let stream: AsyncStream<Generation>
            do {
                stream = try MLXLMCommon.generate(
                    input: input, cache: cache, state: state, parameters: parameters, context: context
                )
            } catch let error as ContinuationStateError where self.usesCheckpoints {
                // The iterator's own prepare wanted state the checkpoint lacked — a
                // one-token extend skips prefillExactly, so its catch never saw it.
                // Nothing has streamed yet: drop the checkpoints and prefill fresh.
                self.checkpoints = []
                self.logCheckpointDropped(String(describing: error))
                cache = try context.model.newCache(parameters: parameters)
                input = prepared
                stream = try MLXLMCommon.generate(
                    input: input, cache: cache, parameters: parameters, context: context
                )
            }
            var text = ""
            var calls: [ParsedToolCall] = []
            var rejections: [RejectedToolCall] = []
            for await event in stream {
                switch event {
                case let .chunk(piece):
                    text += piece
                    onToken(piece)
                case let .toolCall(libraryCall):
                    calls.append(MLXToolMapping.parsedToolCall(from: libraryCall))
                case let .rejectedToolCall(rejection):
                    if let repaired = Qwen35CallRepair.recover(
                        rejection, offered: Qwen35CallRepair.offeredNames(specs)
                    ) {
                        calls += repaired.map(MLXToolMapping.parsedToolCall(from:))
                        ToolTurnDiagnostics.logRepaired(
                            rejection, names: repaired.map(\.function.name), label: "toolTurnSession"
                        )
                    } else {
                        rejections.append(rejection)
                        ToolTurnDiagnostics.logRejected(rejection, label: "toolTurnSession")
                    }
                case let .info(info):
                    // fullIDs.count = the whole rendered conversation — the true
                    // context for the readout; info's own count is suffix-only
                    // when the cache held a prefix.
                    logGenerationInfo(
                        info, label: "toolTurnSession", model: modelID,
                        totalContextTokens: fullIDs.count
                    )
                case .reasoning, .steering:
                    // 3.33's cases: `reasoningConfig` is cleared at load (RawGenerationStream), so
                    // thinking arrives in `.chunk`; no steering is ever configured here.
                    break
                @unknown default:
                    break
                }
            }
            // Keep cachedIDs an EXACT mirror of the cache: trim this turn's
            // generated tokens (unstable — the next render re-derives the
            // assistant turn structurally), leaving precisely fullIDs in place.
            // But if a sliding-window layer WRAPPED during generation it can no
            // longer be trimmed into a faithful linear mirror (the same
            // RotatingKVCache underflow) — drop the cache so the next send
            // rebuilds fresh rather than reusing a corrupt one.
            if CrossTurnCacheReuse.cacheReusable(layersTrimmable: cache.map(\.isTrimmable)) {
                for layer in cache {
                    let extra = layer.offset - fullIDs.count
                    if extra > 0 { _ = layer.trim(extra) }
                }
                self.kvCache = cache
                self.cachedIDs = fullIDs
            } else {
                self.kvCache = nil
                self.cachedIDs = []
            }

            let turn: ToolTurn
            if calls.isEmpty {
                ToolTurnDiagnostics.noteNoCall(
                    label: "toolTurnSession", rejections: rejections.count,
                    toolNames: ToolTurnDiagnostics.toolNames(from: specs), text: text
                ) { context.tokenizer.decode(tokenIds: fullIDs) }
                let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
                let prose = MLXBrainProvider.normaliseThinkPrefix(trimmed, preOpened: prefixNeeded)
                turn = rejections.isEmpty
                    ? .text(prose)
                    : .rejectedToolCalls(reason: ToolTurnDiagnostics.rejectionSummary(rejections), text: prose)
            } else {
                turn = .toolCalls(calls)
            }
            self.transcript.recordGenerated(turn)
            return turn
        }
    }

    /// Checkpoint mode's cache for one send (ExactPrefixReuse): extend a copy of
    /// the best exact prefix up to the render's last token WITHOUT sampling, keep
    /// that as the rolling checkpoint, and hand back the cache, the one-token
    /// input and the state that belongs with them. Runs inside `perform`.
    ///
    /// The pristine seed is only ever copied; a rolling checkpoint is consumed
    /// (this send replaces it) and dropped BEFORE it is extended, so a throw
    /// mid-prefill can never leave a checkpoint holding more than its ids say.
    /// A `ContinuationStateError` (a model that wanted state the checkpoint
    /// lacks) drops every checkpoint and prefills fresh — correct, unoptimised,
    /// and loud.
    private struct CheckpointTurn {
        let cache: [KVCache]
        let input: LMInput
        let state: LMOutput.State?
        /// Tokens the checkpoint supplied (0 on a fresh prefill) — for the
        /// per-step snapshot label.
        let reused: Int
    }

    /// A candidate's place in the ledger — fixed order, longest strict prefix wins (ExactPrefixReuse).
    private enum CheckpointRole {
        case pristine, tail, rolling
    }

    /// One ledger entry: the ids and state the plan reads, and the cache to extend — produced only for
    /// the winner (the persona's and the tail's are copies; the rolling checkpoint is consumed as is).
    private struct Candidate {
        let ids: [Int]
        let state: LMOutput.State?
        let role: CheckpointRole
        let work: () -> [KVCache]
    }

    private func fromCheckpoint(
        fullIDs: [Int], prepared: LMInput, turnCarriesImages: Bool, context: ModelContext, stableIDs: [Int]? = nil
    ) throws -> CheckpointTurn {
        // The first send records its render for the NEXT turn's cut, whatever happens below.
        let firstSend = sendCount == 1
        if firstSend { recordRender?(fullIDs) }
        // The ledger: [persona (copied on use), tail (copied on use, consumed), rolling (consumed)].
        var ledger: [Candidate] = []
        if let pristine = checkpoints.first {
            ledger.append(Candidate(ids: pristine.ids, state: pristine.state, role: .pristine) {
                pristine.cache.map { $0.copy() }
            })
        }
        if let tailCheckpoint {
            ledger.append(Candidate(
                ids: tailCheckpoint.tokenIDs, state: tailCheckpoint.state, role: .tail, work: tailCheckpoint.copyCache
            ))
        }
        if checkpoints.count > 1 {
            let rolling = checkpoints[1]
            ledger.append(Candidate(ids: rolling.ids, state: rolling.state, role: .rolling) { rolling.cache })
        }
        let plan = ExactPrefixReuse.plan(
            candidates: ledger.map(\.ids), full: fullIDs, turnCarriesImages: turnCarriesImages
        )
        // Consumed either way: a tail that is not a prefix of this render is the conversation moving on.
        tailCheckpoint = nil
        guard case let .extend(index, from, to) = plan, let pristine = checkpoints.first else {
            checkpoints = Array(checkpoints.prefix(1))
            logPrefillReuse(reused: 0, total: fullIDs.count, vetoed: false, source: seedSource.rawValue)
            return try CheckpointTurn(
                cache: context.model.newCache(parameters: parameters), input: prepared, state: nil, reused: 0
            )
        }
        let chosen = ledger[index]
        let role = chosen.role
        // Back on the pristine seed while a rolling checkpoint existed: the render
        // stopped extending it (an assistant turn re-rendered differently). Say so,
        // or a whole-transcript re-prefill reads as a healthy persona hit.
        let rollingDiverged = role == .pristine && checkpoints.count > 1
        checkpoints = [pristine]
        let work = chosen.work()
        do {
            // Timed (2026-10-25): this prefill is the turn's real prompt cost in checkpoint mode — the
            // generate below sees ONE token, so the ttft line's `prefill=` never saw it (the 10-10
            // chat-curve read "prefilled=21tok" against ~800–2,400 extended here per message). The
            // cache copies (the seed's above, the tail's and the rolling one below) sit OUTSIDE the
            // clock: the figure is the prefill alone, so it compares across seeds of different sizes.
            var state = chosen.state
            var extendMS = 0
            var resume = from
            // The cross-turn tail (2026-10-25): on the first send, prefill up to where this render and
            // the previous one part, hand a copy of the cache there to the store, then carry on.
            if firstSend, let adoptCheckpoint,
               let cut = ExactPrefixReuse.tailCut(
                   previous: previousRender, stable: stableIDs, full: fullIDs, from: from, to: to
               )
            {
                let started = ContinuousClock.now
                state = try MLXBrainProvider.prefillExactly(
                    Array(fullIDs[from ..< cut]), into: work, state: state,
                    parameters: parameters, model: context.model
                )
                extendMS += Self.wholeMilliseconds(started.duration(to: .now))
                let bytes = work.flatMap { $0.innerState() }.reduce(0) { $0 + $1.nbytes }
                let outcome = adoptCheckpoint({ work.map { $0.copy() } }, Array(fullIDs[..<cut]), state, bytes)
                let viaStable = stableIDs.map { SystemBlockBoundary.commonPrefixLength($0, fullIDs) == cut } ?? false
                logTailCheckpoint(
                    outcome, tokens: cut, bytes: bytes, cut: viaStable ? "stable prefix" : "previous render"
                )
                resume = cut
            }
            if to > resume {
                let started = ContinuousClock.now
                state = try MLXBrainProvider.prefillExactly(
                    Array(fullIDs[resume ..< to]), into: work, state: state,
                    parameters: parameters, model: context.model
                )
                extendMS += Self.wholeMilliseconds(started.duration(to: .now))
            }
            let rolling = ExactCheckpoint(
                cache: work.map { $0.copy() }, ids: Array(fullIDs[..<to]), state: state
            )
            checkpoints = [pristine, rolling]
            let source: String = switch role {
            case .rolling: "checkpoint"
            case .tail: PrefixSeedSource.conversation.rawValue
            case .pristine: rollingDiverged ? "\(seedSource.rawValue) (checkpoint diverged)" : seedSource.rawValue
            }
            logPrefillReuse(reused: from, total: fullIDs.count, vetoed: false, source: source, extendMS: extendMS)
            return CheckpointTurn(
                cache: work, input: LMInput(tokens: MLXArray(Array(fullIDs[to...]))), state: state, reused: from
            )
        } catch let error as ContinuationStateError {
            checkpoints = []
            tailCheckpoint = nil
            logCheckpointDropped(String(describing: error))
            return try CheckpointTurn(
                cache: context.model.newCache(parameters: parameters), input: prepared, state: nil, reused: 0
            )
        }
    }

    /// The transcript cut at the caller's stable prefix: message `messageIndex` truncated to `characters`,
    /// nothing after it, and no images (the cut is text; pixels would need the processor). Nil when the
    /// marker is outside the transcript or lands on a turn that is not text, so a wrong marker costs
    /// nothing but the LCP fallback.
    static func stableTranscript(_ messages: [ToolMessage], prefix: ToolTurnStablePrefix) -> [ToolMessage]? {
        guard messages.indices.contains(prefix.messageIndex), prefix.characters > 0 else { return nil }
        var cut = Array(messages.prefix(prefix.messageIndex + 1))
        switch cut[prefix.messageIndex] {
        case let .system(text):
            guard prefix.characters <= text.count else { return nil }
            cut[prefix.messageIndex] = .system(String(text.prefix(prefix.characters)))
        case let .user(text, _):
            guard prefix.characters <= text.count else { return nil }
            cut[prefix.messageIndex] = .user(String(text.prefix(prefix.characters)), images: [])
        default:
            return nil
        }
        return cut
    }

    /// Param-only for the same swiftformat/autoclosure reason as its siblings.
    private func logCheckpointDropped(_ reason: String) {
        mlxToolLog.notice(
            "toolTurnSession checkpoints DROPPED — \(reason, privacy: .public); prefilling fresh from here"
        )
    }

    /// Param-only (the Logger interpolation is an autoclosure; swiftformat
    /// strips the `self.` the compiler would need on a member).
    private func logPrefillReuse(reused: Int, total: Int, vetoed: Bool, source: String, extendMS: Int? = nil) {
        // `vetoed` is the interesting case and deserves its own word: the cache
        // HELD a usable prefix and an untrimmable layer made it unusable — a
        // wrapped sliding window (gemma-4), or a recurrent layer whose seed no
        // builder vouched exact (checkpoint mode covers the exact ones).
        // `seed=` is the acceptance instrument for the conversation tail: a
        // reuse figure above the persona length with seed=persona would mean
        // the tail never engaged — the two must be distinguishable in the log.
        // `extend=` (checkpoint mode only) is the prefill the generate's own ttft line
        // cannot see; ChatCurveLogParser reads it, so the shape is pinned in ChatCurveTests.
        let note = vetoed ? " (VETOED — cache not trimmable: wrapped window or recurrent layer)" : ""
        let extend = extendMS.map { " extend=\($0)ms" } ?? ""
        mlxToolLog.notice(
            """
            toolTurnSession reuse: \(reused, privacy: .public)/\(total, privacy: .public) \
            tok from cache, prefilling \(total - reused, privacy: .public), \
            seed=\(source, privacy: .public)\(note, privacy: .public)\(extend, privacy: .public)
            """
        )
    }

    /// The send's two costs before any prefill: the wait for the one `ModelContainer` (a launch warm, a
    /// title or a distiller ahead in the FIFO) and the whole-transcript render + tokenise under the
    /// lock. Both were invisible until 2026-10-25; the per-turn breakdown needs them named.
    private func logSendPhases(send: Int, waitMS: Int, renderMS: Int, tokens: Int) {
        mlxToolLog.notice(
            """
            toolTurnSession send \(send, privacy: .public): wait=\(waitMS, privacy: .public)ms \
            render=\(renderMS, privacy: .public)ms (\(tokens, privacy: .public) tok)
            """
        )
    }

    /// Whole ms, clamped at 0 (the TurnPhaseTimeline arithmetic; a 3-line helper is cheaper than an import).
    static func wholeMilliseconds(_ duration: Duration) -> Int {
        let parts = duration.components
        let value = parts.seconds * 1000 + parts.attoseconds / 1_000_000_000_000_000
        return value > 0 ? Int(value) : 0
    }

    /// First-send persona-prefix shortfall — the seed should be a full prefix
    /// of the first render; decode both sides of the divergence to show why.
    private func logSeedReuseMiss(at index: Int, of seed: Int, seed seedSlice: String, render: String) {
        mlxToolLog.error(
            "toolTurnSession seed-reuse miss: \(index, privacy: .public)/\(seed, privacy: .public) — diverges at seed=[\(seedSlice, privacy: .public)] render=[\(render, privacy: .public)]"
        )
    }

    /// Turn over: hand the cache to the conversation-tail slot (the next turn
    /// of this conversation seeds from it), then reclaim pooled buffers —
    /// the per-TURN reclaim (per-generation would thrash the pool between
    /// iterations that are about to reuse it). The bare `kvCache = nil` write
    /// is covered by the serial-use contract above: finish() is reachable
    /// only after runNativeLoop returns, never overlapping a `send`.
    ///
    /// Adoption guards: only a LINEAR cache is worth keeping — a wrapped
    /// sliding-window cache can't be trimmed to a common prefix (the same veto
    /// the send path applies), which is also the gemma-4 tier gate: its real
    /// turns wrap, so it never stores a tail. A throw-path finish (barge-in,
    /// cancellation) may hand over a cache whose mirror UNDERSTATES it — safe
    /// for the same reason the send path documents: the next turn's trim runs
    /// against `layer.offset`, the cache's real state. The adopted arrays are
    /// retained by the store, so the reclaim below can't free them.
    func finish() async {
        if let cache = kvCache, !cachedIDs.isEmpty, let adoptTail,
           CrossTurnCacheReuse.cacheReusable(layersTrimmable: cache.map(\.isTrimmable))
        {
            logTailAdoption(adoptTail(cache, cachedIDs), tokens: cachedIDs.count)
        }
        kvCache = nil
        checkpoints = []
        tailCheckpoint = nil
        MLXMemoryBudget.reclaim(label: "toolTurnSession")
    }

    /// Param-only for the same swiftformat/autoclosure reason as its sibling.
    private func logTailAdoption(_ outcome: ConversationTailCache.AdoptOutcome, tokens: Int) {
        switch outcome {
        case .stored:
            mlxToolLog.notice(
                "toolTurnSession tail adopted: \(tokens, privacy: .public) tok retained for the next turn"
            )
        case .overCap:
            // The eviction is LOUD on purpose (no silent caps): from here on,
            // this conversation re-prefills its history every turn again.
            mlxToolLog.notice(
                """
                toolTurnSession tail EVICTED: \(tokens, privacy: .public) tok over the \
                \(ConversationTailCache.maxSeedTokens, privacy: .public)-tok cap — next turn seeds from persona
                """
            )
        case .overBytes:
            // Unreachable from the live path (it never measures bytes); kept exhaustive and loud.
            mlxToolLog.notice("toolTurnSession tail EVICTED: \(tokens, privacy: .public) tok over the byte cap")
        }
    }

    /// Param-only for the same swiftformat/autoclosure reason. `tail checkpoint adopted` is the
    /// chat-curve's acceptance line for the cross-turn cut (2026-10-25), beside `seed=conversation`.
    private func logTailCheckpoint(
        _ outcome: ConversationTailCache.AdoptOutcome, tokens: Int, bytes: Int, cut: String
    ) {
        let mib = bytes >> 20
        switch outcome {
        case .stored:
            mlxToolLog.notice(
                """
                toolTurnSession tail checkpoint adopted: \(tokens, privacy: .public) tok \
                (\(mib, privacy: .public) MiB) for the next turn, cut at the \(cut, privacy: .public)
                """
            )
        case .overCap:
            mlxToolLog.notice(
                """
                toolTurnSession tail checkpoint REFUSED: \(tokens, privacy: .public) tok over the \
                \(ConversationTailCache.maxCheckpointTokens, privacy: .public)-tok belt — the previous tail, if any, stands
                """
            )
        case .overBytes:
            // LOUD on purpose: this is the line that says a tier's state outgrew the cap (Big's
            // sliding state is ~335 MiB before a single token).
            mlxToolLog.notice(
                """
                toolTurnSession tail checkpoint REFUSED: \(tokens, privacy: .public) tok = \(mib, privacy: .public) MiB over the \
                \(ConversationTailCache.maxCheckpointBytes >> 20, privacy: .public) MiB cap — the previous tail, if any, stands
                """
            )
        }
    }
}
