//
//  MLXToolMappingTests.swift
//  M1K3MLXTests
//
//  Fast tier (no Metal, no model): the PURE mappers that bridge the dialect-free
//  ToolCallingProvider seam (M1K3Inference) to mlx-swift-lm's native types —
//  AgentTool definitions → ToolSpec JSON schema, the [ToolMessage] transcript →
//  [Chat.Message] (with Gemma call-text echoed on the assistant turn + tool-role
//  results), and the library's parsed ToolCall → our ParsedToolCall. The actual
//  generation loop (continueToolTurn) is verify-by-launch — MLX needs the app
//  bundle's metallib — so these mappers carry the regression coverage.
//
//  Signed: Kev + claude-opus-4-8, 2026-06-10, Confidence 0.85, Prior: Unknown
//  Review: Kev + claude-opus-5, 2026-09-12, Confidence 0.85 — `pocketPersonaIsLFM2Only` pins the
//  dialect → persona-variant mapping (lfm2 only).
//  Review: Kev + claude-fable-5.1, 2026-09-18, Confidence 0.9 — mechanical rename only: `MLXGemmaProvider` → `MLXBrainProvider`; no test logic changed.
//  Review: Kev + claude-opus-5-5, 2026-09-26, Confidence 0.85 — granite + nanbeige pin the XML function
//  dialect by model_type (templates read off HF); granitemoehybrid stays unarmed.
//  Review: Kev + claude-opus-5-5, 2026-10-07, Confidence 0.85 — the qwen3_5 family resolves to `.qwen35`
//  (both dialects in one frame); a parse test pins the dropped-JSON-call bug on the strict parser.
//  Review: Kev + claude-opus-5-5, 2026-10-07 — mlx-swift-lm 3.32.3: `UserInput.Image` is a struct with a `source`
//  enum, so the image test matches `.url` on `.source`.
//  Review: Kev + claude-fable-5.1, 2026-10-09 — `qwen35PreOpensThink` pins the shipped Lil id
//  (Qwen3.5-4B-MLX-4bit, #517) against the pre-open rule.
//  Review: Kev + claude-opus-5.5, 2026-10-28 — Qwen3.6-35B-A3B pins both name arms (pre-open `<think>`, `.qwen35`
//  dialect), from the MoE Big audition.
//  Review: Kev + claude-opus-5.5, 2026-11-17 — `phoneWarmKeyIsThePlainTurnKey`: the phone's prefix warm and the plain
//  turn derive one key (review fold; a drift would make every warm a wasted build).
//  Review: Kev + claude-opus-5-5, 2026-11-28 — LFM3: dialect, family resolution, the template-exact `<tools>` block,
//  and the pocket-wiring A/B switch (claims: skip). Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-11-29 (#913) — the arm's tests give way to one pin of the measured standard
//  wiring; lfm3CallReplay covers nested objects; the replay-site scan says why its count is a trip-wire.
//  Confidence 0.9.
//  Review: Kev + claude-opus-5.6, 2026-12-25 — `followsPersonaPack` agrees with the variant each Mini repo gets. Confidence 0.85.

import Foundation
import M1K3Inference
@testable import M1K3MLX
import MLXLMCommon
import Testing

struct MLXPrefixInputsTests {
    /// The (specs, toolNames) pair keys the persona-prefix KV cache. ONE
    /// derivation shared by makeToolTurnSession (the live turn) and
    /// warmPersonaPrefix (the launch warm) — these pins are what make "the
    /// warm builds the exact key the first turn asks for" a tested fact.
    private let tools = [
        ToolDefinition(
            name: "web_search", description: "Search the web.",
            parameters: [ToolParameterDefinition(name: "query", description: "the query")]
        ),
        ToolDefinition(
            name: "get_document", description: "Fetch a document.",
            parameters: [
                ToolParameterDefinition(name: "title", description: "the title"),
                ToolParameterDefinition(name: "offset", description: "resume offset", isRequired: false),
            ]
        ),
    ]

    @Test("tool order is CANONICAL (sorted by name) no matter what the caller passes")
    func orderIsCanonical() {
        // Declared web_search-first above; the derivation must sort. The live
        // agent path arrives pre-sorted, the launch warm arrives in builder
        // insertion order — this sort is what makes the two render the SAME
        // tools-JSON token stream (the quality review's must-fix: without it
        // the warmed KV diverges from the turn at the tools block and the
        // warm buys nothing).
        let inputs = MLXToolMapping.prefixInputs(for: tools)
        #expect(inputs.toolNames == ["get_document", "web_search"])
    }

    @Test("every permutation of the same tools yields the identical derivation — warm ≡ live turn")
    func permutationsAreEquivalent() throws {
        let forward = MLXToolMapping.prefixInputs(for: tools)
        let backward = MLXToolMapping.prefixInputs(for: tools.reversed())
        #expect(forward.toolNames == backward.toolNames)
        let forwardSpecs = try #require(forward.specs)
        let backwardSpecs = try #require(backward.specs)
        #expect(forwardSpecs.count == backwardSpecs.count)
        for (lhs, rhs) in zip(forwardSpecs, backwardSpecs) {
            let lhsFunction = try #require(lhs["function"] as? [String: any Sendable])
            let rhsFunction = try #require(rhs["function"] as? [String: any Sendable])
            #expect(lhsFunction["name"] as? String == rhsFunction["name"] as? String)
        }
    }

    @Test("an empty tool list yields nil specs (the bare-persona key), not an empty array")
    func emptyToolsAreNilSpecs() {
        let inputs = MLXToolMapping.prefixInputs(for: [])
        #expect(inputs.specs == nil)
        #expect(inputs.toolNames.isEmpty)
    }

    /// The phone warms `PhonePersonaWarm.palettes` (2026-11-17) so its first plain turn finds the prefix built. If
    /// the warm's key ever drifts from the plain turn's, every warm is a ~4 s build no turn asks for (the Mac's
    /// 2026-08-12 bug), and nothing else would notice.
    @Test("the phone's warm palette derives exactly the plain turn's key")
    func phoneWarmKeyIsThePlainTurnKey() throws {
        let provider = MLXBrainProvider(modelID: "mlx-community/Qwen3.5-4B-MLX-4bit")
        let palette = try #require(PhonePersonaWarm.palettes.first)
        let inputs = MLXToolMapping.prefixInputs(for: palette)
        #expect(PhonePersonaWarm.palettes.count == 1)
        #expect(inputs.specs == nil, "the plain turn renders no tool specs")
        #expect(provider.toolTurnCacheKey(toolNames: inputs.toolNames) == provider.toolTurnCacheKey(toolNames: []))
    }

    @Test("specs are exactly toolSpec(from:) per tool, in canonical order")
    func specsMatchTheLiveMapper() throws {
        let inputs = MLXToolMapping.prefixInputs(for: tools)
        let specs = try #require(inputs.specs)
        let canonical = tools.sorted { $0.name < $1.name }
        #expect(specs.count == 2)
        for (spec, tool) in zip(specs, canonical) {
            let function = try #require(spec["function"] as? [String: any Sendable])
            #expect(function["name"] as? String == tool.name)
        }
        // The offset optionality must survive — the warmed prefix renders the
        // SAME schema the turn renders, or the keys differ byte-wise.
        // (get_document sorts first.)
        let function = try #require(specs[0]["function"] as? [String: any Sendable])
        let parameters = try #require(function["parameters"] as? [String: any Sendable])
        #expect((parameters["required"] as? [String]) == ["title"])
    }
}

struct MLXToolSpecTests {
    @Test("a ToolDefinition becomes a function-typed JSON schema")
    func toolSpecShape() {
        let definition = ToolDefinition(
            name: "web_search",
            description: "Search the web.",
            parameters: [ToolParameterDefinition(name: "query", description: "the query")]
        )
        let spec = MLXToolMapping.toolSpec(from: definition)

        #expect(spec["type"] as? String == "function")
        let function = try? #require(spec["function"] as? [String: any Sendable])
        #expect(function?["name"] as? String == "web_search")
        #expect(function?["description"] as? String == "Search the web.")

        let parameters = function?["parameters"] as? [String: any Sendable]
        #expect(parameters?["type"] as? String == "object")
        #expect((parameters?["required"] as? [String]) == ["query"])
        let properties = parameters?["properties"] as? [String: any Sendable]
        let queryProp = properties?["query"] as? [String: any Sendable]
        #expect(queryProp?["type"] as? String == "string")
        #expect(queryProp?["description"] as? String == "the query")
    }
}

struct MLXChatMessageTests {
    @Test("a user message maps to the user role")
    func userRole() {
        let message = MLXToolMapping.chatMessage(from: .user("hello"))
        #expect(message.role == .user)
        #expect(message.content == "hello")
    }

    @Test("a system message maps to the system role (the persona's seat)")
    func systemRole() {
        let message = MLXToolMapping.chatMessage(from: .system("You are M1K3."))
        #expect(message.role == .system)
        #expect(message.content == "You are M1K3.")
    }

    @Test("a tool result maps to the tool role")
    func toolRole() {
        let message = MLXToolMapping.chatMessage(from: .toolResult(name: "search", output: "found it"))
        #expect(message.role == .tool)
        #expect(message.content == "found it")
    }

    @Test("an assistant tool call echoes back as Gemma call-text")
    func assistantCallEcho() {
        let call = ParsedToolCall(name: "search", arguments: ["query": .string("seals")])
        let message = MLXToolMapping.chatMessage(from: .assistant(text: nil, toolCalls: [call]))
        #expect(message.role == .assistant)
        #expect(message.content.contains("call:search"))
        #expect(message.content.contains("<escape>seals<escape>"))
    }

    @Test("an assistant plain-text turn keeps its text")
    func assistantText() {
        let message = MLXToolMapping.chatMessage(from: .assistant(text: "done", toolCalls: []))
        #expect(message.role == .assistant)
        #expect(message.content == "done")
    }
}

struct MLXGemmaCallTextTests {
    @Test("string args are escape-wrapped; numeric args are raw")
    func callTextEncoding() {
        let call = ParsedToolCall(name: "lookup", arguments: ["q": .string("x y"), "n": .int(3)])
        let text = MLXToolMapping.gemmaCallText(call)
        #expect(text.contains("call:lookup"))
        #expect(text.contains("q:<escape>x y<escape>"))
        #expect(text.contains("n:3"))
    }

    @Test("the json dialect renders a <tool_call> block (Qwen/Llama)")
    func jsonCallText() {
        let call = ParsedToolCall(name: "search", arguments: ["query": .string("seals")])
        let text = MLXToolMapping.callText(call, format: .json)
        #expect(text.contains("<tool_call>"))
        #expect(text.contains("</tool_call>"))
        #expect(text.contains("\"name\":\"search\""))
        // Plain JSON scalar, NOT the synthesized enum container
        // {"string":{"_0":"seals"}} — a .json-dialect model reads this echo.
        #expect(text.contains("\"arguments\":{\"query\":\"seals\"}"))
    }

    @Test("json call text is valid RFC-8259 JSON for mixed argument types")
    func jsonCallTextIsRealJSON() throws {
        let call = ParsedToolCall(name: "lookup", arguments: [
            "query": .string("seals"),
            "limit": .int(3),
            "strict": .bool(true),
            "tags": .array([.string("a"), .string("b")]),
            "filters": .object(["depth": .double(1.5), "none": .null]),
        ])
        let text = MLXToolMapping.callText(call, format: .json)
        let payload = text
            .replacingOccurrences(of: "<tool_call>", with: "")
            .replacingOccurrences(of: "</tool_call>", with: "")
        let object = try JSONSerialization.jsonObject(with: Data(payload.utf8)) as? [String: Any]
        let parsed = try #require(object)
        #expect(parsed["name"] as? String == "lookup")
        let arguments = try #require(parsed["arguments"] as? [String: Any])
        #expect(arguments["query"] as? String == "seals")
        #expect(arguments["limit"] as? Int == 3)
        #expect(arguments["strict"] as? Bool == true)
        #expect(arguments["tags"] as? [String] == ["a", "b"])
        let filters = try #require(arguments["filters"] as? [String: Any])
        #expect(filters["depth"] as? Double == 1.5)
        #expect(filters["none"] is NSNull)
    }

    @Test("the xmlFunction dialect renders <function=>/<parameter=> (Qwen3.5)")
    func xmlFunctionCallText() {
        let call = ParsedToolCall(name: "search", arguments: ["query": .string("seals"), "limit": .int(3)])
        let text = MLXToolMapping.callText(call, format: .xmlFunction)
        #expect(text.hasPrefix("<function=search>"))
        #expect(text.hasSuffix("</function>"))
        #expect(text.contains("<parameter=query>seals</parameter>"))
        #expect(text.contains("<parameter=limit>3</parameter>"))
    }

    /// Upstream's `.qwen35` exists because Qwen 3.5 is prompted with the XML dialect but can
    /// sporadically emit Hermes JSON inside the same `<tool_call>` frame, which the strict
    /// `.xmlFunction` parser drops silently. (Not the cause of the 2026-10-07 `datetime` miss —
    /// that was an orphan `</parameter>`, rejected by both; `Qwen35CallRepair` handles it.)
    @Test("qwen3.5 calls parse in BOTH dialects under .qwen35; strict .xmlFunction drops the JSON one")
    func qwen35AcceptsBothDialects() {
        let json = #"<tool_call>{"name": "datetime", "arguments": {}}</tool_call>"#
        let xmlNoArgs = "<tool_call>\n<function=datetime>\n</function>\n</tool_call>"
        let xmlArgs = "<tool_call>\n<function=search_knowledge>\n<parameter=query>\nseal\n</parameter>\n</function>\n</tool_call>"
        let qwen35 = ToolCallFormat.qwen35.createParser()
        #expect(qwen35.parse(content: json, tools: nil)?.function.name == "datetime")
        #expect(qwen35.parse(content: xmlNoArgs, tools: nil)?.function.name == "datetime")
        #expect(qwen35.parse(content: xmlArgs, tools: nil)?.function.name == "search_knowledge")
        // The bug, pinned: the strict parser returns nothing for the JSON payload.
        #expect(ToolCallFormat.xmlFunction.createParser().parse(content: json, tools: nil) == nil)
    }

    @Test("qwen3.5 history replays in the XML dialect its template prompts")
    func qwen35ReplaysXML() {
        let call = ParsedToolCall(name: "search", arguments: ["query": .string("seals")])
        #expect(MLXToolMapping.callText(call, format: .qwen35) == MLXToolMapping.callText(call, format: .xmlFunction))
    }

    @Test("the gemma4 dialect renders <|tool_call> with the <|\"|> escape (Gemma 4)")
    func gemma4CallText() {
        let call = ParsedToolCall(name: "lookup", arguments: ["q": .string("x y"), "n": .int(3)])
        let text = MLXToolMapping.callText(call, format: .gemma4)
        #expect(text.hasPrefix("<|tool_call>call:lookup{"))
        #expect(text.hasSuffix("}<tool_call|>"))
        // String args wrapped in Gemma 4's new <|"|> escape marker; scalars raw.
        #expect(text.contains("q:<|\"|>x y<|\"|>"))
        #expect(text.contains("n:3"))
        // Regression guard: must NOT leak the Gemma 3 dialect (the pre-flip
        // default arm rendered JSON; a copy-paste could render <start_function_call>).
        #expect(!text.contains("<start_function_call>"))
        #expect(!text.contains("<escape>"))
    }
}

struct MLXToolFormatResolutionTests {
    @Test("resolves the native dialect by model family")
    func familyResolution() {
        #expect(MLXBrainProvider.resolveToolCallFormat(for: .init(id: "mlx-community/gemma-3-1b")) == .gemma)
        #expect(MLXBrainProvider.resolveToolCallFormat(for: .init(id: "mlx-community/Qwen3-1.7B")) == .json)
        #expect(MLXBrainProvider.resolveToolCallFormat(for: .init(id: "meta/Llama-3.2-1B")) == .json)
        #expect(MLXBrainProvider.resolveToolCallFormat(for: .init(id: "some/unknown-model")) == nil)
    }

    @Test("gemma-4 resolves to .gemma4 (native parser on main) BEFORE the generic gemma arm")
    func gemma4ResolvesGemma4() {
        let gemma4 = ModelConfiguration(id: "mlx-community/gemma-4-e4b-it-4bit")
        let gemma3n = ModelConfiguration(id: "mlx-community/gemma-3n-E4B-it-lm-4bit")
        let gemma3 = ModelConfiguration(id: "mlx-community/gemma3-1b-it-4bit")
        // gemma-4 routes native now that we build off main (#183 GemmaFunctionParser).
        #expect(MLXBrainProvider.resolveToolCallFormat(for: gemma4) == .gemma4)
        // gemma3n / gemma3 contain "gemma" but NOT "gemma4" → still the generic .gemma arm.
        #expect(MLXBrainProvider.resolveToolCallFormat(for: gemma3n) == .gemma)
        #expect(MLXBrainProvider.resolveToolCallFormat(for: gemma3) == .gemma)
    }

    @Test("qwen3.5 resolves to the qwen35 dialect BEFORE the generic qwen arm")
    func qwen35ResolvesQwen35() {
        #expect(MLXBrainProvider.resolveToolCallFormat(for: .init(id: "mlx-community/Qwen3.5-2B-4bit")) == .qwen35)
        #expect(MLXBrainProvider.resolveToolCallFormat(for: .init(id: "mlx-community/Qwen3.5-9B-4bit")) == .qwen35)
        #expect(MLXBrainProvider.resolveToolCallFormat(for: .init(id: "mlx-community/Qwen3-1.7B-4bit")) == .json)
        // The WIRED dense tier (lil) resolves to .json — the agentic path
        // depends on this; Qwen3 (no ".5") must NOT hit the xmlFunction arm.
        #expect(MLXBrainProvider.resolveToolCallFormat(for: .init(id: "mlx-community/Qwen3-4B-4bit")) == .json)
        #expect(MLXBrainProvider.resolveToolCallFormat(for: .init(id: "mlx-community/Qwen3-8B-4bit")) == .json)
    }

    @Test("ternary Bonsai resolves per size: 8B (Qwen3 QAT) → .json, 27B (qwen3_5) → .qwen35")
    func bonsaiResolvesJSON() {
        // prism-ml's Ternary-Bonsai ids carry no "qwen" substring, but the 8B is
        // Qwen3-8B ternary QAT (config.json: model_type "qwen3", Qwen3ForCausalLM;
        // chat template emits <tool_call> JSON — verified 2026-07-15). Without a
        // family match it would silently fall to the ReAct floor.
        #expect(MLXBrainProvider.resolveToolCallFormat(
            for: .init(id: "prism-ml/Ternary-Bonsai-8B-mlx-2bit")
        ) == .json)
        // The 27B is a DIFFERENT family than the 8B: config model_type "qwen3_5"
        // (Qwen3_5ForConditionalGeneration) and its chat template renders the
        // Qwen3.5 XML function dialect (<tool_call>\n<function=name>\n
        // <parameter=…>) — verified against the HF config + chat_template.jinja
        // 2026-07-17, which is the re-verification the old nil pin demanded.
        // It must ride the qwen3_5 arm (.qwen35), NOT the 8B's .json arm.
        #expect(MLXBrainProvider.resolveToolCallFormat(
            for: .init(id: "prism-ml/Ternary-Bonsai-27B-mlx-2bit")
        ) == .qwen35)
    }

    @Test("config.json model_type decides the dialect before the name heuristic")
    func modelTypeWins() {
        // Qwen3.8-27B is model_type qwen3_5 (verified against the HF config
        // 2026-09-05) and its template emits <function=…>. The name contains
        // "qwen" but not "qwen3.5", so the name arm alone routed it to .json —
        // silently degrading tool-use to 0/5, the exact 08-08 regression shape.
        let qwen38 = ModelConfiguration(id: "mlx-community/Qwen3.8-27B-4bit")
        #expect(MLXBrainProvider.resolveToolCallFormat(for: qwen38, modelType: "qwen3_5") == .qwen35)
        #expect(MLXBrainProvider.resolveToolCallFormat(for: qwen38, modelType: "qwen3_5_text") == .qwen35)
        // A dense Qwen3 under a brand id with no "qwen" substring — the type
        // carries what the name cannot.
        #expect(MLXBrainProvider.resolveToolCallFormat(for: .init(id: "acme/brand-8B"), modelType: "qwen3") == .json)
        #expect(MLXBrainProvider.resolveToolCallFormat(for: .init(id: "acme/brand"), modelType: "gemma4_unified") == .gemma4)
        #expect(MLXBrainProvider.resolveToolCallFormat(for: .init(id: "acme/brand"), modelType: "gemma3_text") == .gemma)
        #expect(MLXBrainProvider.resolveToolCallFormat(for: .init(id: "acme/brand"), modelType: "lfm2") == .lfm2)
        #expect(MLXBrainProvider.resolveToolCallFormat(for: .init(id: "acme/brand"), modelType: "glm4") == .glm4)
        // An unknown type falls through to the name heuristic, never to nil.
        #expect(MLXBrainProvider.resolveToolCallFormat(for: .init(id: "x/Qwen3-4B"), modelType: "novel_arch") == .json)
        #expect(MLXBrainProvider.resolveToolCallFormat(for: .init(id: "some/unknown"), modelType: "novel_arch") == nil)
    }

    /// 2026-09-26 audition prep: both chat templates were read off Hugging Face and
    /// both teach `<tool_call><function=…><parameter=…>` — the Qwen3.5 XML
    /// dialect (granite calls it qwen3_coder; Nanbeige's `tool_call_format`
    /// defaults to 'xml'). Without an arm neither has a family word in a name the
    /// heuristic knows, so an audition would run on the ReAct floor (#264's shape).
    @Test("granite and nanbeige resolve to the XML function dialect by model_type")
    func graniteAndNanbeigeAreXMLFunction() {
        #expect(MLXBrainProvider.resolveToolCallFormat(
            for: .init(id: "ibm-granite/granite-4.2-8b-q4-mlx"), modelType: "granite"
        ) == .xmlFunction)
        #expect(MLXBrainProvider.resolveToolCallFormat(
            for: .init(id: "mlx-community/Nanbeige4.2-3B-OptiQ-4bit"), modelType: "nanbeige"
        ) == .xmlFunction)
        // granitemoe* and granite_speech are different templates — unverified, so no arm.
        #expect(MLXBrainProvider.toolCallFormat(forModelType: "granitemoehybrid") == nil)
    }

    @Test("Qwen3.8 resolves to qwen35 by name too (pre-download, before config.json exists)")
    func qwen38NameArm() {
        #expect(MLXBrainProvider.resolveToolCallFormat(for: .init(id: "mlx-community/Qwen3.8-27B-4bit")) == .qwen35)
        #expect(MLXBrainProvider.resolveToolCallFormat(for: .init(id: "lmstudio-community/Qwen3.8-27B-MLX-6bit")) == .qwen35)
        // Qwen3.6-35B-A3B is qwen3_5_moe with the same <function=…> template (config read 2026-10-24).
        #expect(MLXBrainProvider.resolveToolCallFormat(for: .init(id: "mlx-community/Qwen3.6-35B-A3B-4bit")) == .qwen35)
    }

    @Test("an explicit configuration format wins over the family heuristic")
    func explicitWins() {
        var config = ModelConfiguration(id: "some/unknown-model")
        config.toolCallFormat = .json
        #expect(MLXBrainProvider.resolveToolCallFormat(for: config) == .json)
    }

    @Test("supportsToolCalls reflects whether the family is recognised")
    func capabilityFlag() {
        #expect(MLXBrainProvider(modelID: "mlx-community/gemma-3-1b-it-qat-4bit").supportsToolCalls)
        #expect(MLXBrainProvider(modelID: "mlx-community/Qwen3-1.7B-4bit").supportsToolCalls)
        #expect(!MLXBrainProvider(modelID: "some/unknown-model").supportsToolCalls)
    }
}

struct MLXThinkTemplateTests {
    @Test("qwen3.5 templates pre-open <think> — the output needs a synthetic opener")
    func qwen35PreOpensThink() {
        #expect(MLXBrainProvider.templatePreOpensThink(for: .init(id: "mlx-community/Qwen3.5-2B-4bit")))
        #expect(MLXBrainProvider.templatePreOpensThink(for: .init(id: "mlx-community/Qwen3.5-9B-4bit")))
        #expect(MLXBrainProvider.templatePreOpensThink(for: .init(id: "mlx-community/qwen3_5-instruct")))
        // The SHIPPED Lil id (#517): the synthetic opener on both the plain
        // stream and the tool session hangs off this match — lose it and a
        // thinking tool turn's chain-of-thought streams into the bubble.
        #expect(MLXBrainProvider.templatePreOpensThink(for: .init(id: "mlx-community/Qwen3.5-4B-MLX-4bit")))
        // Bonsai-27B is qwen3_5 under a brand id with NO qwen spelling — its
        // template ends the generation prompt with an opened <think> (verified
        // against the HF chat_template.jinja 2026-07-17). Without this arm the
        // name heuristic misses it and reasoning splitting never engages.
        #expect(MLXBrainProvider.templatePreOpensThink(
            for: .init(id: "prism-ml/Ternary-Bonsai-27B-mlx-2bit")
        ))
        // Qwen3.6's chat_template.jinja opens `<think>\n` in the generation prompt
        // (read off the HF file 2026-10-24) — the 3.5 quirk, same family.
        #expect(MLXBrainProvider.templatePreOpensThink(for: .init(id: "mlx-community/Qwen3.6-35B-A3B-4bit")))
    }

    @Test("qwen3 and non-reasoning families do NOT pre-open think")
    func othersDoNot() {
        #expect(!MLXBrainProvider.templatePreOpensThink(for: .init(id: "mlx-community/Qwen3-1.7B-4bit")))
        // The WIRED dense tier (lil): verified against the real Qwen3 chat
        // template — it pre-opens <think> ONLY when thinking is disabled, so the
        // default reasoning path must NOT add a synthetic opener.
        #expect(!MLXBrainProvider.templatePreOpensThink(for: .init(id: "mlx-community/Qwen3-4B-4bit")))
        #expect(!MLXBrainProvider.templatePreOpensThink(for: .init(id: "mlx-community/Qwen3-8B-4bit")))
        #expect(!MLXBrainProvider.templatePreOpensThink(for: .init(id: "mlx-community/gemma-4-e4b-it-4bit")))
        #expect(!MLXBrainProvider.templatePreOpensThink(for: .init(id: "meta/Llama-3.2-1B")))
        // The Bonsai-27B arm must not over-reach to the 8B — that one is dense
        // Qwen3 (no pre-open).
        #expect(!MLXBrainProvider.templatePreOpensThink(
            for: .init(id: "prism-ml/Ternary-Bonsai-8B-mlx-2bit")
        ))
    }

    @Test("enable_thinking toggle support spans the WHOLE Qwen3 family, not just 3.5")
    func thinkingToggleFamilies() {
        // The bug this guards: the dense-Qwen3 swap (#94) moved lil/huge to plain
        // Qwen3, but toggle support was (wrongly) tied to the 3.5-only pre-open
        // check — so fast mode could never send enable_thinking:false and the model
        // thought on every turn. ALL Qwen3 honour the switch (verified: the template
        // pre-opens <think> only when thinking is disabled = it reads the flag).
        #expect(MLXBrainProvider.templateSupportsThinkingToggle(for: .init(id: "mlx-community/Qwen3-4B-4bit")))
        #expect(MLXBrainProvider.templateSupportsThinkingToggle(for: .init(id: "mlx-community/Qwen3-8B-4bit")))
        #expect(MLXBrainProvider.templateSupportsThinkingToggle(for: .init(id: "mlx-community/Qwen3-1.7B-4bit")))
        #expect(MLXBrainProvider.templateSupportsThinkingToggle(for: .init(id: "mlx-community/Qwen3.5-9B-4bit")))
        #expect(MLXBrainProvider.templateSupportsThinkingToggle(for: .init(id: "mlx-community/qwen3_5-instruct")))
        // Families with no enable_thinking switch.
        #expect(!MLXBrainProvider.templateSupportsThinkingToggle(for: .init(id: "mlx-community/gemma-4-e4b-it-4bit")))
        #expect(!MLXBrainProvider.templateSupportsThinkingToggle(for: .init(id: "meta/Llama-3.2-1B")))
    }

    @Test("the synthetic opener is added once and never duplicated")
    func normalisePrefix() {
        #expect(MLXBrainProvider.normaliseThinkPrefix("plan</think>answer", preOpened: true)
            == "<think>plan</think>answer")
        #expect(MLXBrainProvider.normaliseThinkPrefix("<think>plan</think>answer", preOpened: true)
            == "<think>plan</think>answer")
        #expect(MLXBrainProvider.normaliseThinkPrefix("plain answer", preOpened: false)
            == "plain answer")
    }
}

struct MLXParsedToolCallTests {
    @Test("a library ToolCall maps to our ParsedToolCall with typed args")
    func parsedToolCallMapping() {
        let libraryCall = MLXLMCommon.ToolCall(
            function: .init(name: "search", arguments: ["query": "seal", "limit": 5, "fuzzy": true])
        )
        let parsed = MLXToolMapping.parsedToolCall(from: libraryCall)

        #expect(parsed.name == "search")
        #expect(parsed.arguments["query"] == .string("seal"))
        #expect(parsed.arguments["limit"] == .int(5))
        #expect(parsed.arguments["fuzzy"] == .bool(true))
    }

    @Test("nested JSON values round-trip through the conversion")
    func nestedJSONValue() {
        let libraryCall = MLXLMCommon.ToolCall(
            function: .init(name: "f", arguments: ["tags": ["a", "b"]])
        )
        let parsed = MLXToolMapping.parsedToolCall(from: libraryCall)
        #expect(parsed.arguments["tags"] == .array([.string("a"), .string("b")]))
    }

    @Test("images ride the user chat message ONLY when the session allows them")
    func imagesGatedByCapability() {
        let url = URL(fileURLWithPath: "/tmp/photo.png")
        let message = ToolMessage.user("what is this?", images: [ImageAttachment(url: url)])

        // Vision-capable session (VLM-loaded 12B): image URL flows through.
        let allowed = MLXToolMapping.chatMessage(from: message, imagesAllowed: true)
        #expect(allowed.role == .user)
        #expect(allowed.content == "what is this?")
        #expect(allowed.images.count == 1)
        if case let .url(passed)? = allowed.images.first?.source {
            #expect(passed == url)
        } else {
            Issue.record("expected a .url image part")
        }

        // Text-only model (default): images dropped, text identical — a
        // pre-vision render is byte-for-byte what it was.
        let dropped = MLXToolMapping.chatMessage(from: message)
        #expect(dropped.images.isEmpty)
        #expect(dropped.content == "what is this?")

        // Bare text user turn is unchanged either way.
        #expect(MLXToolMapping.chatMessage(from: .user("hi"), imagesAllowed: true).images.isEmpty)
    }
}

/// swift-jinja's `tojson` sorts keys, so the template renders a tool as
/// `{"function":{"description":…,"name":…},"type":"function"}` — LFM2.5-1.2B
/// made 0/5 tool calls on that rendering and 5/5 on the OpenAI order it was
/// trained on (mlx-lm replay of the app's exact prompt, 2026-09-05). For the
/// lfm2 dialect we render the block ourselves into the system turn and hand
/// the template no tools, so `tojson` never runs.
struct LFM2ToolBlockTests {
    private let search: ToolSpec = MLXToolMapping.toolSpec(from: ToolDefinition(
        name: "search_knowledge", description: "Search the user's notes.",
        parameters: [ToolParameterDefinition(name: "query", description: "what to look up")]
    ))
    private let clock: ToolSpec = MLXToolMapping.toolSpec(from: ToolDefinition(
        name: "datetime", description: "Current date and time.", parameters: []
    ))

    @Test("canonical JSON keeps the trained key order: type, function{name, description, parameters}")
    func canonicalOrder() {
        let json = MLXToolMapping.canonicalToolJSON(search)
        #expect(json == """
        {"type": "function", "function": {"name": "search_knowledge", "description": "Search the user's notes.", \
        "parameters": {"type": "object", "properties": {"query": {"type": "string", "description": "what to look up"}}, \
        "required": ["query"]}}}
        """)
    }

    @Test("a parameterless tool renders an empty properties object and no required list")
    func parameterless() {
        let json = MLXToolMapping.canonicalToolJSON(clock)
        #expect(json == """
        {"type": "function", "function": {"name": "datetime", "description": "Current date and time.", \
        "parameters": {"type": "object", "properties": {}}}}
        """)
    }

    @Test("the block matches the Liquid template's own joins: newline, 'List of tools: [', ', ' between, ']'")
    func blockShape() {
        let block = MLXToolMapping.lfm2ToolsBlock([clock, search])
        #expect(block.hasPrefix("\nList of tools: [{\"type\": \"function\", \"function\": {\"name\": \"datetime\""))
        #expect(block.contains("}}}, {\"type\": \"function\", \"function\": {\"name\": \"search_knowledge\""))
        #expect(block.hasSuffix("]"))
    }

    @Test("lfm2: the block lands on the system turn and the template gets no tools")
    func lfm2Rewrite() {
        let chat = [Chat.Message(role: .system, content: "PERSONA"), Chat.Message(role: .user, content: "hi")]
        let out = MLXToolMapping.templateInputs(chat: chat, specs: [clock], format: .lfm2, liquid: .lfm2)
        #expect(out.specs == nil)
        #expect(out.chat[0].content == "PERSONA" + MLXToolMapping.lfm2ToolsBlock([clock]))
        #expect(out.chat[1].content == "hi")
    }

    @Test("other dialects pass through untouched — their templates own the rendering")
    func othersUntouched() {
        let chat = [Chat.Message(role: .system, content: "PERSONA")]
        for format in [ToolCallFormat.json, .xmlFunction, .gemma] {
            let out = MLXToolMapping.templateInputs(chat: chat, specs: [clock], format: format, liquid: nil)
            #expect(out.specs?.count == 1)
            #expect(out.chat[0].content == "PERSONA")
        }
    }

    @Test("lfm2 with no system message gets one carrying only the block")
    func lfm2NoSystemMessage() {
        let chat = [Chat.Message(role: .user, content: "hi")]
        let out = MLXToolMapping.templateInputs(chat: chat, specs: [clock], format: .lfm2, liquid: .lfm2)
        #expect(out.specs == nil)
        #expect(out.chat.count == 2)
        #expect(out.chat[0].role == .system)
        #expect(out.chat[0].content == MLXToolMapping.lfm2ToolsBlock([clock]))
        #expect(out.chat[1].content == "hi")
    }

    @Test("lfm2 with no tools changes nothing")
    func lfm2NoTools() {
        let chat = [Chat.Message(role: .system, content: "PERSONA")]
        let out = MLXToolMapping.templateInputs(chat: chat, specs: nil, format: .lfm2, liquid: .lfm2)
        #expect(out.specs == nil)
        #expect(out.chat[0].content == "PERSONA")
    }

    @Test("only the lfm2 dialect (the pocket tier) gets the pocket persona (2026-09-12)")
    func pocketPersonaIsLFM2Only() {
        // Its frozen core and the leak-decline beat were measured on LFM2.5-1.2B;
        // the 4B Lil recited the beat to innocent tool requests. Extend only with a
        // same-session A/B.
        #expect(MLXBrainProvider.personaVariant(forDialect: .lfm2) == .pocket)
        for dialect in [ToolCallFormat.json, .xmlFunction, .gemma, .gemma4] {
            #expect(MLXBrainProvider.personaVariant(forDialect: dialect) == .standard)
        }
        #expect(MLXBrainProvider.personaVariant(forDialect: nil) == .standard)
    }

    // MARK: LFM3 (2026-11-28, the Pocket audition on mlx-swift-lm 3.33.0)

    @Test("lfm3 resolves to the XML function dialect, by model_type and by name (upstream's own choice)")
    func lfm3IsXMLFunction() {
        #expect(MLXBrainProvider.toolCallFormat(forModelType: "lfm3") == .xmlFunction)
        #expect(MLXBrainProvider.resolveToolCallFormat(for: .init(id: "LiquidAI/LFM3-1.7B-MLX-4bit")) == .xmlFunction)
        #expect(MLXBrainProvider.resolveToolCallFormat(
            for: .init(id: "hermitdave/LFM3-1.7B-MLX-DWQ-4bit"), modelType: "lfm3"
        ) == .xmlFunction)
        // LFM2.5 is untouched.
        #expect(MLXBrainProvider.toolCallFormat(forModelType: "lfm2") == .lfm2)
    }

    @Test("the Liquid family comes from model_type when known, else the name")
    func liquidFamily() {
        #expect(MLXToolMapping.liquidFamily(modelType: "lfm3", name: "x/anything") == .lfm3)
        #expect(MLXToolMapping.liquidFamily(modelType: "lfm2", name: "x/anything") == .lfm2)
        #expect(MLXToolMapping.liquidFamily(modelType: nil, name: "LiquidAI/LFM3-1.7B-MLX-4bit") == .lfm3)
        #expect(MLXToolMapping.liquidFamily(modelType: nil, name: "mlx-community/LFM2.5-1.2B-Instruct-4bit") == .lfm2)
        // A known non-Liquid type wins over a misleading name; LFM3-VL is a different template.
        #expect(MLXToolMapping.liquidFamily(modelType: "qwen3_5", name: "someone/lfm3-merge") == nil)
        #expect(MLXToolMapping.liquidFamily(modelType: "lfm3_vl", name: "LiquidAI/LFM3-VL-2B") == nil)
        #expect(MLXToolMapping.liquidFamily(modelType: nil, name: "mlx-community/Qwen3.5-4B-MLX-4bit") == nil)
    }

    @Test("lfm3 tool lines are the template's tool_to_json: the function object, keys in trained order")
    func lfm3ToolsBlockShape() {
        // LFM3's template walks `fn.items()` through `tojson`; swift-jinja sorts dictionary keys
        // (the LFM2.5 silence, #232), so we render the block the way Python would.
        #expect(MLXToolMapping.lfm3ToolsBlock([clock, search]) == """
        <tools>
        {"name": "datetime", "description": "Current date and time.", "parameters": {"type": "object", "properties": {}, \
        "required": []}}
        {"name": "search_knowledge", "description": "Search the user's notes.", "parameters": {"type": "object", \
        "properties": {"query": {"type": "string", "description": "what to look up"}}, "required": ["query"]}}
        </tools>
        """)
        // The lfm2 wrapper is the same function object inside {"type": "function", "function": …}.
        #expect(MLXToolMapping.canonicalToolJSON(search)
            == "{\"type\": \"function\", \"function\": \(MLXToolMapping.canonicalFunctionJSON(search))}")
    }

    @Test("lfm3: the block joins the trimmed system turn after a blank line, and the template gets no tools")
    func lfm3Rewrite() {
        let chat = [Chat.Message(role: .system, content: "PERSONA\n"), Chat.Message(role: .user, content: "hi")]
        let out = MLXToolMapping.templateInputs(chat: chat, specs: [clock], format: .xmlFunction, liquid: .lfm3)
        #expect(out.specs == nil)
        #expect(out.chat[0].content == "PERSONA\n\n" + MLXToolMapping.lfm3ToolsBlock([clock]))
        #expect(out.chat[1].content == "hi")
    }

    @Test("lfm3 with no system message gets one carrying only the block; no tools changes nothing")
    func lfm3EdgeCases() {
        let userOnly = [Chat.Message(role: .user, content: "hi")]
        let inserted = MLXToolMapping.templateInputs(chat: userOnly, specs: [clock], format: .xmlFunction, liquid: .lfm3)
        #expect(inserted.specs == nil)
        #expect(inserted.chat.count == 2)
        #expect(inserted.chat[0].role == .system)
        #expect(inserted.chat[0].content == MLXToolMapping.lfm3ToolsBlock([clock]))

        let persona = [Chat.Message(role: .system, content: "PERSONA")]
        let none = MLXToolMapping.templateInputs(chat: persona, specs: nil, format: .xmlFunction, liquid: .lfm3)
        #expect(none.specs == nil)
        #expect(none.chat[0].content == "PERSONA")
        // granite / nanbeige share the dialect but not the family: their template renders.
        let granite = MLXToolMapping.templateInputs(chat: persona, specs: [clock], format: .xmlFunction, liquid: nil)
        #expect(granite.specs?.count == 1)
        #expect(granite.chat[0].content == "PERSONA")
    }

    @Test("lfm3 takes the standard persona; only lfm2 gets the pocket one (measured 2026-11-29)")
    func lfm3TakesStandardWiring() {
        // The pocket shape cost LFM3 190 → 174 of 225 (docs/evals/2026-11-29-lfm3-pocket); LFM2.5 keeps it.
        #expect(MLXBrainProvider.personaVariant(forDialect: .xmlFunction) == .standard)
        #expect(MLXBrainProvider.personaVariant(forDialect: .lfm2) == .pocket)
        // The settings screen says which brain ignores How M1K3 talks; it must be the one on the frozen persona.
        for id in [BrainTier.pocketLFM3, BrainTier.pocketLFM25] {
            let frozen = MLXBrainProvider(modelID: id).personaVariant == .pocket
            #expect(BrainTier.followsPersonaPack(modelID: id) == !frozen, "\(id)")
        }
    }

    @Test("lfm3 replays a past call byte-for-byte as its template's render_tool_calls writes it")
    func lfm3CallReplay() {
        // chat_template.jinja: "<tool_call>\n<function=" + name + ">\n", then per argument
        // "<parameter=" + k + ">\n" + render_value(v) + "\n</parameter>\n", then "</function>\n</tool_call>".
        // XMLFunctionParser only fires inside <tool_call>: an unwrapped replay teaches a shape nothing parses.
        let call = ParsedToolCall(name: "web_search", arguments: ["query": .string("tides Dublin"), "limit": .int(3)])
        #expect(MLXToolMapping.lfm3CallText(call) == """
        <tool_call>
        <function=web_search>
        <parameter=limit>
        3
        </parameter>
        <parameter=query>
        tides Dublin
        </parameter>
        </function>
        </tool_call>
        """)
        // render_value: booleans lower-case, null as null, collections as JSON.
        let odd = ParsedToolCall(name: "x", arguments: [
            "a": .bool(true), "b": .null, "c": .array([.string("p"), .int(1)]),
        ])
        #expect(MLXToolMapping.lfm3CallText(odd).contains("<parameter=a>\ntrue\n</parameter>"))
        #expect(MLXToolMapping.lfm3CallText(odd).contains("<parameter=b>\nnull\n</parameter>"))
        #expect(MLXToolMapping.lfm3CallText(odd).contains("<parameter=c>\n[\"p\", 1]\n</parameter>"))
        // Nested collections recurse as JSON: keys sorted (a parsed call keeps no order), strings quoted inside.
        let nested = ParsedToolCall(name: "x", arguments: [
            "d": .object(["z": .int(1), "a": .array([.bool(false), .null, .object(["k": .string("v")])])]),
        ])
        #expect(MLXToolMapping.lfm3CallText(nested)
            .contains("<parameter=d>\n{\"a\": [false, null, {\"k\": \"v\"}], \"z\": 1}\n</parameter>"))
    }

    @Test("an lfm3 assistant step: its text, then the calls joined by a blank line, as the template does")
    func lfm3AssistantMessage() {
        let first = ParsedToolCall(name: "datetime", arguments: [:])
        let second = ParsedToolCall(name: "search_knowledge", arguments: ["query": .string("seals")])
        let message = MLXToolMapping.chatMessage(
            from: .assistant(text: "Checking.", toolCalls: [first, second]), format: .xmlFunction, liquid: .lfm3
        )
        #expect(message.content == "Checking." + MLXToolMapping.lfm3CallText(first) + "\n\n"
            + MLXToolMapping.lfm3CallText(second))
        // Every other family keeps its replay.
        let qwen = MLXToolMapping.chatMessage(from: .assistant(text: nil, toolCalls: [first]), format: .qwen35, liquid: nil)
        #expect(qwen.content == MLXToolMapping.xmlFunctionCallText(first))
    }

    @Test("every production replay passes the Liquid family (a missed site would replay LFM3 unwrapped)")
    func everyReplaySitePassesTheFamily() throws {
        let file = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("Sources/M1K3MLX/MLXToolCalling.swift")
        let lines = try String(contentsOf: file, encoding: .utf8).components(separatedBy: "\n")
        // Each call, from its opening line through the next three (the call spans at most four).
        let sites = lines.indices
            .filter { lines[$0].contains("MLXToolMapping.chatMessage(")
                && !lines[$0].trimmingCharacters(in: .whitespaces).hasPrefix("//")
            }
            .map { lines[$0 ..< min($0 + 4, lines.count)].joined(separator: " ") }
        #expect(
            sites.count == 3,
            "a trip-wire: a new chatMessage replay site must pass `liquid:` too; then raise this count (\(sites.count))"
        )
        #expect(sites.allSatisfy { $0.contains("liquid:") }, "\(sites)")
    }

    @Test("lfm3's tool line prints an empty required list, as Python would print our spec; lfm2's stays omitted")
    func lfm3EmptyRequired() {
        #expect(MLXToolMapping.lfm3ToolsBlock([clock]).contains("\"properties\": {}, \"required\": []}}"))
        #expect(!MLXToolMapping.lfm2ToolsBlock([clock]).contains("required"))
    }

    @Test("the family fills in after load when init could not tell (a renamed repo not yet on disk)")
    func lateLiquidFamily() {
        #expect(MLXBrainProvider.lateLiquidFamily(initial: nil, modelTypeOnDisk: "lfm3", name: "someone/pocket-x") == .lfm3)
        // Never moves a decided answer; an unknown type stays unknown.
        #expect(MLXBrainProvider.lateLiquidFamily(initial: .lfm2, modelTypeOnDisk: "lfm3", name: "x") == nil)
        #expect(MLXBrainProvider.lateLiquidFamily(initial: nil, modelTypeOnDisk: "qwen3_5", name: "x") == nil)
    }
}
