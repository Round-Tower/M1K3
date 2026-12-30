//
//  AppEnvironment+ChatHistory.swift
//  M1K3App
//
//  Chat wiring kept out of AppEnvironment.swift because that file sits at the
//  1000-line file-length lint ceiling (the established split pattern: VoiceMode,
//  MCP, ChatHistory): the conversation-history store factory AND the tool-calling
//  chat-responder factory.
//
//  Signed: Kev + claude-fable-5, 2026-06-11, Confidence 0.9 (store + migrator
//  behaviour test-pinned in M1K3Chat; this is wiring). Prior: Unknown.
//  Review: Kev + claude-opus-4-8, 2026-06-12 — relocated makeAgentResponder here
//  (it pushed AppEnvironment past 1000) + added forcedThinkingMode for MCP fast-ask.
//
//  Review: Kev + claude-fable-5.1, 2026-09-03 — the palette is availability-gated (ToolPalettePolicy, shared with the
//  iOS shell): knowledge tools need a corpus, the web trio + open_link need the toggle, delegate_deep needs a dive that
//  reaches Big, battery_status needs a battery. Applied inside the shared builder so the warm can't drift from the turn.
//
//  Review: Kev + claude-fable-5.1, 2026-09-07, Confidence 0.85 — Todos v1: the responder gains
//  `todoContextProvider` reading the OPEN TODOS snapshot (AppEnvironment+Todos) — per-turn content, never the
//  persona prefix.
//  Review: Kev + claude-fable-5.1, 2026-09-10 — recent_activity joins the interactive palette only (a non-nil reader
//  comes solely from the main responder + its warm), always offered there so the prefix key stays stable.
//  Review: Kev + claude-opus-5, 2026-09-14, Confidence 0.8 — `miniPromptPrefix`: the ReAct head over the interactive
//  palette (same builder + hooks as the MLX persona warm) for Mini's `prewarm(promptPrefix:)`.
//  Review: Kev + claude-opus-5-5, 2026-10-04 — egressClauseProvider + `egressFacts()` (#482): what can leave
//  this Mac per turn — web search (switch AND age band), PCC offered by `PrivateCloudRung.setting`, never
//  "picked" (a PCC turn never reaches the responder). Confidence 0.8.
//  Review: Kev + claude-fable-5.1, 2026-10-09 — thinkingModeProvider resolves via the shared
//  ThinkingModeResolver (#198); behaviour unchanged.
//  Review: Kev + claude-fable-5.1, 2026-10-09 (fold) — `excludedKinds` threads through makeAgentResponder and
//  interactiveAgentTools (the search tool) so the MCP responder withholds Photo captions.
//  Review: Kev + claude-fable-5.1, 2026-10-09 (#523 second-pass fold) — list_documents and get_document take
//  `excludedKinds` too (the agent's copies leaked a caption as an observation); pinned by text scan.
//  Review: Kev + claude-opus-5-5, 2026-10-10 — the Mac turns the router's three flags on by default
//  (`whenUnset: true`): every tier, the group head and chains, on the 10-10 arm's evidence. iOS unchanged.
//  Review: Kev + claude-opus-5.5, 2026-10-11 — `readAFMAvailability()`: the AFM availability probe off the main actor (the re-run sheet read it
//  synchronously in onAppear). Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-10-16 — the history provider passes `spoken` (voice mode on, argv kill switch
//  off): Big's voice replay holds about four exchanges (`HistoryBudgetPolicy.spokenBigBudget`). Confidence 0.75.
//  Review: Kev + claude-opus-5-5, 2026-10-17 — `liveHistoryBudget()`: one home for the replay window, read by the
//  responder and by ChatSession's rolling distillation trigger (#629). Confidence 0.8.
//  Review: Kev + claude-opus-5-5, 2026-10-18 — `thinkingBudget`: the character cut stands aside while the
//  budget-forcing arm (`-thinkBudgetTokens`) closes the thought; nil (the responder's 4,000) otherwise. Confidence 0.8.
//  Review: Kev + claude-opus-5-5, 2026-10-19 — that stand-aside moves into the responder, which asks the brain each
//  turn (`ThinkBudgetForcing`, forwarded by RuntimeInferenceProvider): the shell passes no budget now, like iOS.
//  Review: Kev + claude-opus-5.5, 2026-10-26 — Cool Head speaks (#697): `applyCoolHead()` folds the send through
//  `CoolHeadPolicy.advance` and posts its line (or nil) to `coolHeadNote` on every send; the factory threads a
//  `turnNoteProvider`, which only the interactive chat responder passes. `-coolHeadForce heat|lowPower|eased`
//  holds a reading in Debug builds so the line can be seen on a cool Mac. Confidence 0.8 (verify-by-launch owed).
//  Review: Kev + claude-opus-5.5, 2026-10-27 (#699) — `makeMemoryDistillation(…, didWrite:)` threads the
//  coordinator's write hook through (defaulted, so the eval stages keep compiling). Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-26 — the route reads `toolSearchHead` (#713) with `whenUnset: false`: off
//  as shipped, `M1K3 -toolSearchHead YES` turns the search head's veto on for the A/B. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-27 — Kev flipped the search head on (`whenUnset: true`; `-toolSearchHead NO`
//  turns it off). It ships as its untrained stub, which never vetoes, so no turn changes until trained weights pass
//  the gate; then they are live with no flag move. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-11-15 — #839: `browserContextProvider` also reads the voice page's own slot
//  (`VoicePageContext`) when the review panel shows nothing. Confidence 0.8.
//  Review: Kev + claude-opus-5.5, 2026-11-18 — deepBrainAvailable reads Big through the WeightsRefresh resolver.
//  Review: Kev + claude-opus-5.5, 2026-11-19 — the Mac sends a picker `none` to the agent turn (`toolNoneToAgent`,
//  `whenUnset: true`; `-toolNoneToAgent NO` is the off arm). iOS stays off. Confidence 0.8.
//  Review: Kev + claude-opus-5-5, 2026-11-19 — `replyLanguageClauseProvider: ReplyLanguage.liveClause`: the reply
//  comes back in the turn's language, else the device's; nil for English. `-replyLanguage NO` turns it off.
//  Confidence 0.7 until the language arm reads it.
//  Review: Kev + claude-opus-5-5, 2026-11-20 — the reply-language clause takes `voiceLanguage` on a voice turn
//  (voice mode active): a short spoken turn falls back to the voice's language, not the device's. Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-11-20 — `thinkingShapeProvider` reads `-thinkingShape` (unset = off, today's
//  policy): the A/B arm for a speed tier thinking, or working in steps, on a puzzle-shaped turn. Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-11-20 — Lil reasons in steps by default (`ThinkingShapeMode.shippedDefault`,
//  Kev's call on the A/B); `-thinkingShape` still overrides. Confidence 0.8.
//  Review: claude-opus-5-5, 2026-11-20 — `thinkAsideProvider` ("The Tell"): true while Lil serves, the speed tier
//  whose think phase is real (`prefersFastThinking`'s own note). Mini is Apple's, with no think toggle; Pocket is
//  left out until its think phase is measured. Confidence 0.8.
//  Review: claude-opus-5-5, 2026-11-20 — `makeChatHistoryStore` logs WHY the store or the legacy migration failed
//  (`ErrorChain` domains and codes, no SQL or paths) instead of `try?`: before, a full disk or a failed migration
//  quietly made chat non-persistent, every conversation gone at quit, nothing in the log. Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-11-29 (Kev: "Fixed true answer") — `fixedEgressFactsProvider`: on Pocket the
//  chat responder answers a plain "what leaves?" ask with `egressFacts()` itself (LFM3 denied it on 3 of 10 runs).
//  The delegation responder is left without it. Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-25 — the quick pick is on (`-toolQuickPick NO` is the off arm). Confidence 0.8.
//  Review: Kev + antigravity, 2026-12-27 — #721 forwards distilled memory titles via `onWriteTitles` to
//  `avatar.noteOwnMemoryPocketed`. Confidence 0.8 (verify-by-launch).
//  Review: Kev + claude-opus-5-6, 2026-12-27 — a web answer is checked first while Lil answers (`-toolChecksLookups NO` is the off arm). Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — the web search gets a `PassageRanker` over the shared embedder. Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — a web answer about a day is told which day while Lil answers (`-toolDayWords NO` is the off arm). Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — Lil picks the web for itself while it answers (`-toolLilPicksWeb NO` is the off arm). Confidence 0.8.

import Foundation
import M1K3Agent
import M1K3AgentTools
import M1K3Chat
import M1K3Inference
import M1K3Knowledge
import M1K3KnowledgeTools
import M1K3LanguageModel
import M1K3LogCore
import M1K3MLX
import os
import Synchronization

extension AppEnvironment {
    private static let routeLog = Logger(subsystem: "app.m1k3", category: "route")
    /// Reused across sends so a turn doesn't allocate a fresh probe each time; the
    /// live `isAvailable` read (SystemLanguageModel.availability) stays per-call so a
    /// mid-session Apple-Intelligence change is honoured.
    private nonisolated static let afmAvailabilityProbe = AppleFoundationModelsProvider()

    /// The same live read OFF the main actor. `SystemLanguageModel.availability` is a system call
    /// (an AFM daemon round-trip that can take seconds), so HelloView reads it from a detached
    /// task after the first frame instead of in `onAppear` (the re-run sheet felt slow, 2026-10-11).
    nonisolated static func readAFMAvailability() -> AFMAvailability {
        afmAvailabilityProbe.availabilityState
    }

    /// The same live read, callable from `init` (before `self` is whole) — the
    /// launch restore needs it to ease a persisted Mini onto the Mini this Mac
    /// can run (PR #234).
    static var afmAvailabilityAtLaunch: AFMAvailability {
        afmAvailabilityProbe.availabilityState
    }

    /// Apple Foundation Models availability in product terms — HelloView's
    /// FirstRunBrainPolicy input. Lives here (not on the class body) because the
    /// probe is file-private to this extension. Live read per call, same as the
    /// auto-route path above.
    var afmAvailability: AFMAvailability {
        Self.afmAvailabilityProbe.availabilityState
    }

    /// Apply the EscalationLadder's brain choice when auto-routing is on (ADR 0001).
    /// A NO-OP when off, so default behaviour is unchanged and the feature is fully
    /// reversible. Reuses `selectBrain`, so the routed pick drives the same proven
    /// load/warmup path; only switches when the pick actually changes.
    func applyAutoRouteIfEnabled() {
        guard UserDefaults.standard.bool(forKey: Self.autoRouteBrainKey) else { return }
        let tier = resolvedAutoRouteTier()
        // The directed-fetch guard (review catch, PR #154): "Let M1K3 choose"
        // with a not-yet-downloaded resolution stages a BACKGROUND fetch and
        // keeps the resident brain serving. Without this guard the very next
        // turn would selectBrain(tier) — cancelling that fetch and yanking the
        // user onto the blocking download path the feature exists to avoid.
        // The staged swap completes through attemptAutoSwapIfStaged, which
        // clears directedBrainTarget; from then on tier == selectedBrain.
        guard tier != selectedBrain, tier != directedBrainTarget else { return }
        Self.routeLog.info("auto-route → \(tier.rawValue, privacy: .public)")
        selectBrain(tier)
    }

    /// The brain auto-route resolves to for THIS Mac right now, given current
    /// Apple-Intelligence availability and consent settings (ADR 0001). Pure read —
    /// no side effects — so both `applyAutoRouteIfEnabled` and onboarding's
    /// "Let M1K3 choose" can ask "what would auto-route pick?" without committing.
    func resolvedAutoRouteTier() -> BrainTier {
        let defaults = UserDefaults.standard
        // Phase 17a (resolves the old Edge-A placeholder): the ladder's egress gate reads
        // its own DEDICATED default-OFF consent key — never the web-search toggle,
        // which defaults ON and governs web TOOLS (a different egress category).
        // No UI writes this yet by design; the consent surface ships WITH the PCC
        // rung (17b) so no dead control reaches macOS 26 builds.
        let egressAllowed = ChatEgressConsent.networkAllowed(
            persisted: ChatEgressConsent.persisted(in: defaults)
        )
        // "Prefer Apple on-device" was cut from Settings (2026-07-13, Kev-approved):
        // auto-route always prefers M1K3's own tuned model — stronger at open chat —
        // over Apple's on-device model. Always false, not read from a dead control.
        let route = M1K3BrainRouter.route(
            appleIntelligenceAvailable: Self.afmAvailabilityProbe.isAvailable,
            networkAllowed: egressAllowed,
            preferAppleOnDevice: false
        )

        let routedTier: BrainTier
        switch route {
        case .appleOnDevice:
            routedTier = .mini
        case .mlxFloor, .privateCloud, .thirdParty:
            // No network-brain backends are wired yet, so those rungs resolve to the
            // local MLX floor: keep the current MLX brain, else default to Lil.
            // DELIBERATELY not pocket: auto-route picks the most capable local
            // brain (Lil 18/21 vs pocket's 91/140, security 0/14), and "Let M1K3
            // choose" is an explicit opt-in that already promises a download.
            // The one-Mini rule governs what pickers SHOW, not this ladder.
            routedTier = selectedBrain.mlxModelID != nil ? selectedBrain : .lil
        }
        // Prudent compute: ease the automatic pick down to what THIS Mac can run
        // comfortably (lower-only — never a silent upgrade-download). This is what
        // makes auto-route machine-aware: Big has no hard memory floor, so without
        // the cap it would otherwise ride along on a small Mac and thrash swap.
        // Manual selection stays sovereign (capped only on the AUTOMATIC path).
        return BrainTier.cappedForThisMac(routedTier)
    }

    /// Onboarding "Let M1K3 choose": turn auto-route ON and resolve the concrete
    /// starting brain so the first-run flow can drive the SAME download/wake UI a
    /// manual pick uses. Returns the resolved tier plus whether it was already
    /// loaded (selectBrain's no-op — the caller must advance itself; no
    /// modelLoad transition is coming).
    @discardableResult
    func enableAutoRouteForOnboarding() -> (tier: BrainTier, alreadyAwake: Bool) {
        UserDefaults.standard.set(true, forKey: Self.autoRouteBrainKey)
        let tier = resolvedAutoRouteTier()
        let alreadyAwake = selectBrain(tier)
        return (tier, alreadyAwake)
    }

    /// Memory auto-capture consent (Settings "Learn from conversations").
    /// Default ON: everything is local, every memory visible and deletable
    /// in MemoriesView — the webSearchEnabledKey default-true read pattern.
    nonisolated static let memoryAutoCaptureKey = "memoryAutoCapture"

    nonisolated static func memoryAutoCaptureEnabled() -> Bool {
        let defaults = UserDefaults.standard
        return defaults.object(forKey: memoryAutoCaptureKey) == nil
            || defaults.bool(forKey: memoryAutoCaptureKey)
    }

    /// The distillation stack: AFM-first under NEUTRAL instructions (the
    /// distiller must not speak as M1K3 — judge-not-the-defendant), falling
    /// back to the shared runtime provider. The fallback path carries the
    /// persona (a second MLX instance would double model memory); the
    /// FACT:-only parser is the defence there.
    nonisolated static func makeMemoryDistillation(
        store: KnowledgeStore,
        embedder: any EmbeddingService,
        ingester: DocumentIngester,
        fallback: any InferenceProvider,
        graph: (any DistilledFactGraphWriting)? = nil,
        didWrite: (@Sendable (Int) -> Void)? = nil,
        onWriteTitles: (@Sendable ([String]) -> Void)? = nil
    ) -> MemoryDistillationCoordinator {
        MemoryDistillationCoordinator(
            distiller: ProviderMemoryDistiller(
                primary: AppleFoundationModelsProvider(
                    instructions: { MemoryDistillationPrompt.instructions }
                ),
                fallback: fallback
            ),
            ingester: ingester,
            store: store,
            embedder: embedder,
            graph: graph,
            didWrite: didWrite,
            onWriteTitles: onWriteTitles
        )
    }

    /// Build the conversation store and run the one-shot legacy-transcript
    /// migration BEFORE ChatSession init reads it (resume-most-recent must see
    /// the import). nil on store failure → chat degrades to non-persistent,
    /// exactly like the old optional transcript.
    static func makeChatHistoryStore(in dir: URL) -> (any ChatHistoryPersisting)? {
        let log = M1K3Log.logger(.chatSession)
        let store: GRDBChatHistoryStore
        do {
            store = try GRDBChatHistoryStore(path: dir.appendingPathComponent("chat-history.sqlite").path)
        } catch {
            // The one line that says why chat stopped saving (a full disk, a lock, a migration that threw).
            let reason = ErrorChain.summary(error)
            log.error("chat history unavailable, this session won't be saved: \(reason, privacy: .public)")
            return nil
        }
        do {
            let legacy = dir.appendingPathComponent("transcript.json")
            try TranscriptMigrator.migrateIfNeeded(legacyURL: legacy, into: store)
        } catch {
            let reason = ErrorChain.summary(error)
            log.error("legacy transcript import failed: \(reason, privacy: .public)")
        }
        return store
    }

    /// The interactive agent tool LIST — one builder shared by the responder's
    /// per-turn `toolsProvider` and the persona-prefix warm, so the warmed
    /// (persona × tools) cache key can never drift from what the live turn
    /// renders. The warm passes no-op callbacks: only the tool DEFINITIONS
    /// (names, descriptions, schemas) reach the prefix; callbacks never render.
    nonisolated static func interactiveAgentTools(
        store: KnowledgeStore,
        embedder: any EmbeddingService,
        onHits: @escaping @Sendable ([ChunkHit]) -> Void,
        onOpenLink: (@Sendable (URL) -> Void)?,
        deepDelegation: DeepDelegationHook? = nil,
        scriptExecution: ScriptExecutionHook? = nil,
        contextSenses: ContextSenseHook? = nil,
        recentActivity: (any ActivityReading)? = nil,
        ageBandProvider: (any AgeBandProviding)? = nil, // swiftformat:disable:next unusedArguments
        availability: ToolPalettePolicy.Availability? = nil,
        excludedKinds: Set<KnowledgeKind> = []
    ) -> [any AgentTool] {
        var tools: [any AgentTool] = [
            DateTimeTool(),
            SystemStatusTool(appState: { AppEnvironment.appStateLine() }),
            // Every store-reading tool takes `excludedKinds` — the `.mcp` palette withholds Photos
            // on all three, not just search (AskSurfaceCallSiteTests pins the wiring by text).
            SearchKnowledgeTool(store: store, embedder: embedder, excludedKinds: excludedKinds, onHits: onHits),
            ListDocumentsTool(store: store, excludedKinds: excludedKinds),
            GetDocumentTool(store: store, excludedKinds: excludedKinds),
        ]
        // delegate_deep joins ONLY the interactive-chat palette (non-nil hook is
        // passed solely by the main responder): MCP's ask_m1k3 has its own job
        // model and must not spawn background MLX work, the menu-bar Ask is a
        // one-shot, and the delegation lane's own deep responder must never
        // recurse into another delegate_deep.
        if let deepDelegation {
            tools.append(DelegateDeepTool(startDelegation: { task in
                await deepDelegation.invoke(task)
            }))
        }
        // recent_activity (2026-09-10): the resident reviewing his own week —
        // interactive chat ONLY (the reader comes solely from the main
        // responder + its warm, NullActivityReading for the warm), because the
        // digest carries chat titles and visitor names that a visitor's
        // ask_m1k3 must never read back through the resident. Always offered
        // there (the stores always exist), so the palette key stays stable.
        if let recentActivity {
            tools.append(RecentActivityTool(reader: recentActivity))
        }
        let defaults = UserDefaults.standard
        let agePolicy = AgeAppropriateness.policy(
            for: ageBandProvider?.currentBand() ?? .undeclared
        )
        let webAllowed = Self.webSearchAllowed() && agePolicy.webToolsAllowed
        if webAllowed {
            tools.insert(WikipediaTool(), at: 0)
            tools.insert(FetchPageTool(), at: 0)
            // Deterministic search→read: small models won't chain to
            // fetch_page themselves, so web_search auto-reads the top
            // result and feeds real page text back in one observation.
            // The deep reader uses a tight, no-retry fetch (8s) so a slow
            // or JS-only top result bails fast instead of blowing the turn
            // budget. (fetch_page — default 12s+retry — stays available for
            // the model to read OTHER results in full.)
            let deepReader = FetchPageTool(fetcher: URLSessionHTTPFetcher(timeout: 8))
            // Lil reads the best passages of four pages. Only the measured embedder scores them: the hashing stand-in would
            // rank by chance. Retrieval has loaded it by now on every turn but one about M1K3 itself, which waits for it here.
            let ranker = PassageRanker(
                isOn: {
                    embedder.fingerprint.hasPrefix(EmbedderFloors.embeddingGemma2IdentityPrefix)
                        && ToolRouterWiring.webPassagesEnabled(whenUnset: Self.lilIsAnswering(
                            persisted: UserDefaults.standard.string(forKey: Self.selectedBrainKey)
                        ))
                },
                scores: { search, passages in try? await embedder.similarities(of: passages, to: search) }
            )
            tools.insert(WebSearchTool(deepReader: deepReader, ranker: ranker), at: 0)
        }
        if let onOpenLink {
            tools.append(OpenLinkTool(onOpen: onOpenLink))
        }
        // The hands (context-tools charter): interactive chat ONLY (non-nil
        // hook comes solely from the main responder + its warm), and only
        // while the default-OFF Settings toggle is on — off means the tools
        // are ABSENT from the palette, not refused (charter rule 1). MCP's
        // LAN scope additionally fails closed (not in lanAllowedTools).
        if let scriptExecution, defaults.bool(forKey: Self.scriptToolsEnabledKey) {
            tools.append(ExecuteScriptTool(
                runner: scriptExecution.runner, approvals: scriptExecution.approvals
            ))
            tools.append(ProposeScriptTool(onPropose: scriptExecution.onPropose))
        }
        // The context senses (charter Phase 1+2): interactive chat ONLY (the
        // hook, exactly like the hands'), each behind its own default-OFF
        // toggle — absent when off, never refused. battery is
        // exclusion-exempt; calendar/location are .localSensitive and
        // distillation-tainted. Note each toggle is a palette-membership
        // change, i.e. a new PersonaPrefixCache key — a flip pays one cold
        // prefix build on the next turn (the documented trade).
        if let contextSenses {
            if defaults.bool(forKey: Self.contextBatteryEnabledKey) {
                tools.append(BatteryStatusTool())
            }
            if defaults.bool(forKey: Self.contextCalendarEnabledKey) {
                tools.append(CalendarPeekTool(provider: contextSenses.calendar))
            }
            if defaults.bool(forKey: Self.contextLocationEnabledKey) {
                tools.append(CurrentLocationTool(
                    provider: contextSenses.location,
                    precision: defaults.bool(forKey: Self.contextLocationPreciseKey)
                        ? .precise : .coarse
                ))
            }
        }
        // Dynamic tool calling on what's available (ToolPalettePolicy): a tool
        // is offered only while the thing it does is actually there. Stable
        // facts only — never per query — so the palette stays a stable
        // PersonaPrefixCache key. Applied HERE, inside the shared builder, so
        // the launch warm and the live turn can never disagree on the set. The
        // facts are real I/O (a SQLite count, a directory listing); a caller
        // that builds several palettes at once passes them in, computed once
        // off the main actor (the warm — review fold, #201).
        let availability = availability ?? Self.paletteAvailability(store: store)
        return ToolPalettePolicy.filter(tools, availability: availability)
    }

    /// How Mini's next interactive turn will begin: the ReAct floor's stable
    /// head over the interactive palette, for `prewarm(promptPrefix:)`. The
    /// same builder and hooks as the persona-prefix warm, so it matches the
    /// palette the live responder renders. A self-query turn withholds the
    /// retrieval tools, so its head differs: it runs on a fresh session, logs
    /// `warm=held`, and leaves the warm one for the next turn. Real I/O — call
    /// it off the main actor.
    nonisolated static func miniPromptPrefix(
        store: KnowledgeStore, embedder: any EmbeddingService, deepDelegation: DeepDelegationHook
    ) -> String {
        let tools = interactiveAgentTools(
            store: store, embedder: embedder,
            onHits: { _ in }, onOpenLink: { _ in }, deepDelegation: deepDelegation,
            scriptExecution: .forWarm, contextSenses: .forWarm, recentActivity: NullActivityReading()
        )
        return AgentRAGResponder.reactPromptPrefix(tools: tools)
    }

    /// Shared age-band provider — reads the persisted band from UserDefaults.
    /// Constructed once, used by every responder + palette warm. UserDefaults
    /// is internally thread-safe; no other mutable state.
    nonisolated static let ageBandProvider = PersistedAgeBandProvider()

    /// The Settings web toggle — absent means allowed (the shipped default).
    nonisolated static func webSearchAllowed() -> Bool {
        let defaults = UserDefaults.standard
        return defaults.object(forKey: webSearchEnabledKey) == nil || defaults.bool(forKey: webSearchEnabledKey)
    }

    /// The settings that decide what can leave this Mac on a turn (#482), read fresh.
    /// Web: the Settings switch AND the age band, the palette's own rule (a child's
    /// session withholds the web tools). PCC: offered by the rule Settings shows
    /// (`PrivateCloudRung.setting` — backend present, not off by policy, the switch on);
    /// never "picked", because a PCC turn never reaches this responder.
    nonisolated static func egressFacts() -> EgressFacts {
        let defaults = UserDefaults.standard
        let ageAllows = AgeAppropriateness.policy(for: ageBandProvider.currentBand()).webToolsAllowed
        // `available` / `quota` are deliberately neutral: `setting` (offered) reads neither, only
        // `control` (this send) does, and a PCC send never reaches this responder (#485 review).
        let state = PrivateCloudState(
            backendPresent: privateCloudBackend != nil, available: true,
            consent: ChatEgressConsent.persisted(in: defaults),
            managedOff: defaults.bool(forKey: PrivateCloudRung.managedOffDefaultsKey), quota: .unknown
        )
        return EgressFacts(
            webSearch: webSearchAllowed() && ageAllows,
            privateCloudOffered: PrivateCloudRung.setting(state) == .shown(isOn: true)
        )
    }

    /// The four availability facts, read fresh. Real I/O — call it off the main
    /// actor when the caller can (the warm does); a live turn already runs on
    /// the responder's own task.
    nonisolated static func paletteAvailability(
        store: KnowledgeStore, ageBandProvider: (any AgeBandProviding)? = nil
    ) -> ToolPalettePolicy.Availability {
        let ageAllows = AgeAppropriateness.policy(
            for: ageBandProvider?.currentBand() ?? .undeclared
        ).webToolsAllowed
        return ToolPalettePolicy.Availability(
            corpusHasItems: ToolPalettePolicy.corpusHasItems(count: try? store.itemCount()),
            webAllowed: webSearchAllowed() && ageAllows,
            deepBrainAvailable: deepBrainAvailable(),
            hasBattery: hasBattery
        )
    }

    /// delegate_deep is offered only when the dive would actually reach Big —
    /// the same gate the handler applies (DeepDiveTarget.plan), read fresh per
    /// turn so a finished Big download adds the tool on the next turn. Resident
    /// Big counts: the dive runs on Big either way. Without Big the tool only
    /// buys time on the same brain — cut, per "on what's available".
    nonisolated static func deepBrainAvailable() -> Bool {
        let resident = UserDefaults.standard.string(forKey: selectedBrainKey)
            .flatMap(BrainTier.init(persisted:)) ?? .mini
        if resident == .big { return true }
        let big = Self.weightsResolution(for: .big, inventory: LocalModelInventory())
        return DeepDiveTarget.plan(
            resident: resident,
            bigWeightsPresent: big?.isOnDisk ?? false,
            physicalMemoryGB: Double(ProcessInfo.processInfo.physicalMemory) / 1_073_741_824
        ).isEscalation
    }

    /// A desktop Mac has no battery to report — battery_status leaves the
    /// palette rather than answering "no battery" to a tool call. Read once:
    /// hardware doesn't change under a running process.
    nonisolated static let hasBattery: Bool = LiveBatteryHealthProvider().healthSnapshot() != nil

    /// What M1K3's own first words may claim (`OpeningReply`), on the small brains only: with nothing to pick up on
    /// an empty chat, Mini made up a past. Lil and Big have their own introduction. `miniIsStandingIn` is the
    /// interim bridge: the key still names the brain that is downloading.
    nonisolated static func openingFacts(miniIsStandingIn: Bool) -> OpeningReply.Facts? {
        let defaults = UserDefaults.standard
        let chosen = BrainTier(persisted: defaults.string(forKey: selectedBrainKey) ?? "")
        guard let tier = miniIsStandingIn ? .mini : chosen, tier == .mini || tier == .pocket else { return nil }
        return OpeningReply.Facts(
            webSearch: egressFacts().webSearch, seesPictures: tier.supportsImageInput,
            remembers: memoryAutoCaptureEnabled(), spoken: defaults.bool(forKey: voiceModeActiveKey),
            newcomer: defaults.integer(forKey: ReviewPromptLedger.turnsKey) < OpeningReply.Facts.newcomerTurns,
            isMini: tier == .mini, deletesMemories: true
        )
    }

    /// The tool-calling chat responder: every turn runs the agent loop with
    /// retrieve-first grounding, plus web search / datetime / system status /
    /// a second knowledge lookup as tools. The tool list is built fresh each
    /// turn so the Settings web-search toggle applies immediately — disabled
    /// means the model never even sees the tool.
    /// `forcedThinkingMode` pins the reasoning budget regardless of Settings —
    /// the MCP `ask_m1k3` path passes `.fast`. ask_m1k3 is a grounding tool for
    /// a visiting agent ("find and cite my private corpus"), not a synthesis
    /// engine: on these small local brains the think phase is what blows past
    /// the deadline on anything but a lookup (test-report follow-up, 2026-06-12).
    /// nil keeps the Settings picker + voice-mode override (the chat/voice UI).
    /// `onOpenLink`, when supplied, adds the `open_link` agent tool so the model
    /// can surface a web page into the review panel mid-answer. Only the
    /// interactive chat responder passes it — the MCP/ask responder (forced
    /// `.fast`, headless) has no panel to drive.
    nonisolated static func makeAgentResponder(
        store: KnowledgeStore,
        embedder: any EmbeddingService,
        provider: any InferenceProvider,
        forcedThinkingMode: ThinkingMode? = nil,
        onOpenLink: (@Sendable (URL) -> Void)? = nil,
        deepDelegation: DeepDelegationHook? = nil,
        scriptExecution: ScriptExecutionHook? = nil,
        contextSenses: ContextSenseHook? = nil,
        recentActivity: (any ActivityReading)? = nil,
        ageBandProvider: (any AgeBandProviding)? = nil, // swiftformat:disable:next unusedArguments
        excludedKinds: Set<KnowledgeKind> = [],
        turnNoteProvider: (@Sendable () -> String?)? = nil,
        // The main chat's only: Siri, the menu bar and MCP ask with no history, so there every ask looks like a first message.
        openingFactsProvider: @escaping @Sendable () -> OpeningReply.Facts? = { nil }
    ) -> any RAGResponding {
        // Hits the model retrieves itself (search_knowledge) flow through the
        // collector into the turn's sources + the citation allow-list.
        let sourceCollector = ToolSourceCollector()
        return AgentRAGResponder(
            store: store,
            embedder: embedder,
            provider: provider,
            toolsProvider: {
                Self.interactiveAgentTools(
                    store: store,
                    embedder: embedder,
                    onHits: { hits in sourceCollector.record(hits) },
                    onOpenLink: onOpenLink,
                    deepDelegation: deepDelegation,
                    scriptExecution: scriptExecution,
                    contextSenses: contextSenses,
                    recentActivity: recentActivity,
                    ageBandProvider: ageBandProvider,
                    excludedKinds: excludedKinds
                )
            },
            sourceCollector: sourceCollector,
            thinkingModeProvider: {
                // A forced mode (MCP ask_m1k3 → .fast) bypasses Settings entirely.
                // Voice mode swaps Settings for its own in-mode toggle (default
                // off → fast; read per turn). Shared with the iOS shell (#198).
                let defaults = UserDefaults.standard
                return ThinkingModeResolver.resolve(
                    storedRaw: defaults.string(forKey: Self.thinkingModeKey),
                    forced: forcedThinkingMode,
                    voiceModeActive: defaults.bool(forKey: Self.voiceModeActiveKey),
                    voiceThinkingEnabled: defaults.bool(forKey: Self.voiceModeThinkingKey)
                )
            },
            brainNameProvider: {
                // The persisted brain tier, read fresh each turn so a runtime
                // hot-swap names the new brain on the next answer. Empty → omitted.
                // While Mini stands in for a downloading brain it names itself: the persisted tier said
                // "thinking with your Lil brain" while Mini generated (2026-11-03).
                let raw = UserDefaults.standard.string(forKey: Self.selectedBrainKey) ?? ""
                return AppEnvironment.answeringBrainName(persisted: BrainTier(persisted: raw)?.displayName ?? "")
            },
            fastThinkingProvider: {
                // Speed tiers (Mini/Lil) skip the think phase on plain grounded
                // lookups — read fresh each turn so a hot-swap applies immediately.
                let raw = UserDefaults.standard.string(forKey: Self.selectedBrainKey) ?? ""
                return BrainTier(persisted: raw)?.prefersFastThinking ?? false
            },
            // Lil reasons in steps (Kev, 2026-11-20); `M1K3 -thinkingShape off|think|steps` still picks an A/B arm.
            thinkingShapeProvider: {
                let defaults = UserDefaults.standard
                return ThinkingShapeMode(
                    argument: defaults.string(forKey: ThinkingShapeMode.defaultsKey),
                    fallback: .shippedDefault(isLil: Self.lilIsAnswering(persisted: defaults.string(forKey: Self.selectedBrainKey)))
                )
            },
            // "The Tell": only a brain with a real think phase may announce one, and only while it is the one
            // answering (Mini standing in for a downloading Lil has none). Read fresh: a hot-swap applies.
            thinkAsideProvider: {
                Self.lilIsAnswering(persisted: UserDefaults.standard.string(forKey: Self.selectedBrainKey))
            },
            // Read fresh each turn so a hot-swap re-sizes the window immediately.
            historyBudgetProvider: { Self.liveHistoryBudget() },
            maxIterationsProvider: {
                // Prudent Compute is ALWAYS ON (2026-07-13, Kev-approved — was an
                // opt-in toggle): CoolHeadPolicy trims the agent loop to the LIVE
                // thermal level (read fresh each turn from the shared state — never
                // snapshotted; the responder is built once and long-lived). The
                // brain is NEVER swapped (CoolHeadPolicy doctrine: ease effort,
                // not identity). At `.full` (the common case) this is byte-identical
                // to the old default-OFF path.
                CoolHeadPolicy.maxIterations(
                    for: Self.coolHead.withLock(\.level),
                    base: Self.baseMaxIterations
                )
            },
            defersHeavyGenerationProvider: {
                // Same always-on doctrine as the iteration cap above. Only bites at
                // `.minimal` (critical thermal / low-power) — the turn skips the
                // heavy retrieve+generate and answers with an honest deferral.
                // Level is the LIVE thermal state advanced by applyCoolHead() at the
                // top of THIS send().
                CoolHeadPolicy.defersHeavyGeneration(Self.coolHead.withLock(\.level))
            },
            // Cool Head's line (#697): the slot `applyCoolHead()` fills on each send, taken once by
            // the turn that send starts. Only the interactive chat responder passes a provider: the
            // ask, MCP, menu-bar and deep-dive responders share this factory and must not eat it.
            turnNoteProvider: turnNoteProvider,
            groundingBudgetProvider: {
                // Grounding sized to the brain, for the same reason the replay
                // above is. `GroundingBudget.defaultTokenBudget` (1100) was DERIVED
                // from BIG's 3000-token reserve inside an 8192-token window; handing
                // that same figure to Mini spends 27% of everything it has and
                // starves the answer. Read fresh each turn so a hot-swap re-sizes
                // immediately; the mini/unknown guard lives in the policy, pinned
                // there rather than re-implemented in app glue.
                //
                // A SPOKEN turn is tighter again. Prefill is paid in full before
                // the first token exists and voice mode speaks at the first
                // sentence, so grounding tokens land directly on
                // time-to-first-audio at a measured 1.71 ms each (Lil, live path,
                // 2026-08-13). The mode is read from the same nonisolated
                // UserDefaults flag voice mode already maintains — this closure
                // is @Sendable and cannot touch the main-actor `voiceLoop`.
                let defaults = UserDefaults.standard
                let raw = defaults.string(forKey: Self.selectedBrainKey) ?? ""
                return GroundingBudgetPolicy.tokens(
                    for: BrainTier(persisted: raw),
                    spoken: defaults.bool(forKey: Self.voiceModeActiveKey)
                )
            },
            ageClauseProvider: {
                guard let ageBandProvider else { return nil }
                return AgeAppropriateness.policy(for: ageBandProvider.currentBand()).promptClause
            },
            // What can leave this Mac this turn (#482), from the live settings — the
            // persona alone said "nothing leaves unless they ask", which was false.
            egressClauseProvider: { EgressDisclosure.clause(Self.egressFacts(), device: HostPlatform.thisDevice) },
            // What the mic heard during a voice turn (VoiceTurnPreparer), set for that turn only.
            voiceClauseProvider: { Self.voiceTurnClause.clause },
            // The language the reply comes back in (2026-11-19): the turn's own, else the device's; nil for English.
            replyLanguageClauseProvider: {
                // A voice turn falls back to the voice's language, never the device's (2026-11-20).
                let voice = UserDefaults.standard.bool(forKey: Self.voiceModeActiveKey) ? ReplyLanguage.spokenLanguage : nil
                return ReplyLanguage.liveClause(for: $0, earlierTurns: $1, voiceLanguage: voice)
            },
            // Pocket answers "what leaves?" with the facts themselves (Kev, 2026-11-29): LFM3 opened "Yes, some of it
            // can." and then denied it on 3 of 10 runs. The key names the brain that answers (the launch restore writes
            // the eased pick back), so a Mac without Apple Intelligence that serves Pocket as Mini reads `.pocket`.
            fixedEgressFactsProvider: {
                let raw = UserDefaults.standard.string(forKey: Self.selectedBrainKey) ?? ""
                return BrainTier(persisted: raw) == .pocket ? Self.egressFacts() : nil
            },
            openingFactsProvider: openingFactsProvider,
            // What's open beside the chat (the review panel's rendered page) — a
            // snapshot the web view updates on load; nil when no page is showing.
            // The review panel's page, else the one voice mode has open (#839): never both at once.
            browserContextProvider: { ReviewModel.liveContext.withLock { $0 } ?? VoicePageContext.live.withLock { $0 } },
            // The user's open todos, rendered once per write (todosRevision)
            // and read here as a snapshot — per-turn content, never the
            // cached persona prefix.
            todoContextProvider: { AppEnvironment.todoGroundingSnapshot.withLock { $0 } },
            // What's true about M1K3 right now (a brain downloading, loading, just ready); nil when steady.
            appStateProvider: { AppEnvironment.appStateLine() },
            // The tool router: a turn it reads as plain chat skips the palette for one streamed
            // generation; a tool turn tries the quick pick, the group head, then Apple's pick, and the app runs
            // the read-only tool(s). Every tier, the head and chains are ON on the Mac since the
            // 2026-10-10 router arm (Lil 38/48 → 48/48 at half the latency, Big 3× faster, Mini's
            // head 0.6 s faster; docs/adr/0009); an explicit setting still wins. iOS routes every
            // brain too since 2026-11-02, head and chains still off (AppCore). Read per turn. The
            // search head (#713) is ON (Kev, 2026-10-27) as its untrained stub, which never vetoes:
            // trained weights that pass the gate go live with no flag move. `-toolSearchHead NO`
            // is the off arm.
            plainRouteProvider: {
                ToolRouterWiring.route(
                    provider: provider,
                    enabled: ToolRouterWiring.isEnabled(),
                    dispatch: ToolRouterWiring.dispatchEnabled(),
                    groupRouter: ToolRouterWiring.groupRouterEnabled(whenUnset: true),
                    allTiers: ToolRouterWiring.allTiersEnabled(whenUnset: true),
                    chain: ToolRouterWiring.chainEnabled(whenUnset: true),
                    searchHead: ToolRouterWiring.searchHeadEnabled(whenUnset: true),
                    // A picker `none` takes the agent turn (2026-11-19 route control); `-toolNoneToAgent NO` is off.
                    noneToAgent: ToolRouterWiring.noneToAgentEnabled(whenUnset: true),
                    // The quick pick, before Apple's 3 s one (2026-12-25); `-toolQuickPick NO` is off.
                    quickPick: ToolRouterWiring.quickPickEnabled(whenUnset: true),
                    seesLastMessage: ToolRouterWiring.seesLastMessageEnabled(whenUnset: true),
                    // "Is the answer in there?", before a web answer (2026-12-27); `-toolChecksLookups NO` is off.
                    checksLookups: ToolRouterWiring.checksLookupsEnabled(whenUnset: Self.lilIsAnswering(
                        persisted: UserDefaults.standard.string(forKey: Self.selectedBrainKey)
                    )),
                    // "Tomorrow is Tuesday 29 December", in a web answer (2026-12-28); `-toolDayWords NO` is off.
                    namesDays: ToolRouterWiring.namesDaysEnabled(whenUnset: Self.lilIsAnswering(
                        persisted: UserDefaults.standard.string(forKey: Self.selectedBrainKey)
                    )),
                    // Lil says when it's the web, beside Apple's 2 s pick (2026-12-28); `-toolLilPicksWeb NO` is off.
                    lilPicksWeb: ToolRouterWiring.lilPicksWebEnabled(whenUnset: Self.lilIsAnswering(
                        persisted: UserDefaults.standard.string(forKey: Self.selectedBrainKey)
                    ))
                )
            },
            excludedKinds: excludedKinds
        )
    }

    // MARK: - Cool Head (thermal effort easing — ADR: never swaps the brain)

    // Prudent Compute (2026-07-13, Kev-approved): ALWAYS ON — was an opt-in
    // Settings toggle ("Ease off when my Mac runs hot"), now standing behaviour.
    // Eases M1K3's EFFORT when the Mac is under thermal / low-power pressure
    // (trims the agent loop); at `.full` (the common case) the effect is
    // byte-identical to the old default-OFF path. It deliberately never swaps
    // the chosen brain — a mid-conversation reload would dump the KV + persona
    // caches and rename M1K3's own identity for the sake of the room temperature
    // (CoolHeadPolicy's signed reasoning).

    /// Whether speculative/background work — the launch reindex, the embedder
    /// pre-warm, the constellation poll cadence — should run right now.
    ///
    /// ALWAYS-ON since the 2026-07-13 cut (was behind the cool-head opt-in, so
    /// this gate was a no-op for default users): serious/critical heat OR Low
    /// Power Mode now defers background work for everyone. Every deferring call
    /// site arms `armThermalRecovery()`, which watches BOTH the thermal AND the
    /// power-state notifications — a Mac on battery-saver recovers its deferred
    /// work the moment Low Power Mode lifts, not at the next relaunch.
    ///
    /// Reads `ProcessInfo` DIRECTLY, not the chat-turn `coolHead.level`: that level
    /// is only advanced by `applyCoolHead()` on a `send()`, so at launch
    /// and window-open seams (which fire outside any turn) it is stale/default
    /// `.full` — gating background work on it would be a silent no-op. Point-in-time
    /// (`target`, no hysteresis): a background check is one-shot, not a conversation
    /// to keep from flapping.
    nonisolated static func backgroundWorkAllowed() -> Bool {
        let info = ProcessInfo.processInfo
        let level = CoolHeadPolicy.target(
            thermal: info.thermalState, lowPower: info.isLowPowerModeEnabled
        )
        return CoolHeadPolicy.allowsBackgroundWork(level)
    }

    /// The agent-loop iteration base the thermal cap eases DOWN from. Matches
    /// AgentRAGResponder's default — one named home so the two can't drift.
    /// Raised from 3 → 5 (2026-09-22): 3 allowed exactly one tool call
    /// (call → observe → conclude); two calls needed 5, and CoolHeadPolicy
    /// eased it to 2 or 1, making multi-tool turns structurally impossible.
    nonisolated static let baseMaxIterations = 5

    /// The replay window the next turn gets: one home for the responder's replay and ChatSession's
    /// rolling distillation trigger (#629), so they can't drift. Brain-aware long context: a wide
    /// replay on the dense-Qwen lil (~32K window), a hard clamp on gemma-4 (big, whose
    /// RotatingKVCache silently rotates the persona/grounding head out past 8192). Mini uses exact
    /// token counts when measured (the [SPIKE] resolved — 3× replay uplift); falls back to the
    /// conservative budget before the measurement lands. A spoken turn on Big replays about four
    /// exchanges (`spokenBigBudget`, measured with the voice rig): the replay is what a voice user
    /// waits through before the first word. `-spokenHistoryCap NO` turns it off.
    nonisolated static func liveHistoryBudget() -> HistoryWindow.Budget {
        let defaults = UserDefaults.standard
        let raw = defaults.string(forKey: selectedBrainKey) ?? ""
        return HistoryBudgetPolicy.budget(
            for: BrainTier(persisted: raw),
            reservedTokens: historyReserveTokens,
            generationTokens: historyGenerationReserveTokens,
            measuredMiniReserveTokens: measuredMiniReserve.withLock { $0 },
            spoken: defaults.bool(forKey: voiceModeActiveKey) && HistoryBudgetPolicy.spokenCapEnabled(),
            evictionBlockTurns: HistoryBudgetPolicy.evictionBlockTurns()
        )
    }

    /// Conservative fixed reserve (tokens) for the NON-history parts of the prompt
    /// — persona+exemplars (~1130) + tools spec (~600) + grounding chunks (~1100)
    /// + goal/context line (~170). Subtracted from the tier's window before the
    /// conversation replay gets what's left. Bigger = safer (less history, less
    /// chance of crossing gemma's 8192). Tune from the `ttft` token-count log
    /// (the [SPIKE]) — this is a verify-by-launch estimate, not a measured fact.
    /// MLX tiers still use this; Mini uses `measuredMiniReserve` when available.
    nonisolated static let historyReserveTokens = HistoryBudgetPolicy.liveReserveTokens

    /// Exact Mini reserve measured via `SystemLanguageModel.tokenCount(for:)` at
    /// launch (macOS 26.4+). Nil until measured; the budget policy falls back to
    /// `conservativeMiniBudget` when nil. Written once by `measureMiniTokenBudget`,
    /// read on every Mini turn by the `historyBudgetProvider` closure.
    nonisolated static let measuredMiniReserve = Mutex<Int?>(nil)

    /// Generation headroom (tokens) kept clear of a rotating-KV window so a normal
    /// answer can't rotate gemma's persona/grounding head out mid-decode. 2048 is
    /// generous for these brains' typical answers; a pathologically long gemma
    /// answer at a full history budget is the residual verify-owed (SelfTest step).
    nonisolated static let historyGenerationReserveTokens = HistoryBudgetPolicy.liveGenerationReserveTokens

    /// Turns of SUSTAINED relief required before effort recovers (hysteresis) —
    /// degrade now, recover slow, so a bouncing thermalState can't flap the level.
    nonisolated static let coolHeadMinRecoveryTurns = 3

    /// Process-wide thermal state with recovery hysteresis (CoolHeadPolicy.next).
    /// Static because there is exactly one AppEnvironment, and the `nonisolated
    /// static` responder factory must read the live level without capturing `self`.
    nonisolated static let coolHead = Mutex(CoolHeadState())

    /// Cool Head's line for the send in flight (#697): posted by every `applyCoolHead()` (nil when
    /// that send eased nothing, so a line nobody read never carries to a later turn) and taken once
    /// by the chat turn the send starts. Static for the same reason as `coolHead`.
    nonisolated static let coolHeadNote = Mutex(CoolHeadNoteSlot())

    /// Advance the thermal state for this turn — degrade immediately, recover only
    /// after a sustained relief streak (hysteresis, so a bouncing thermalState can't
    /// flap the effort level). Called beside `applyAutoRouteIfEnabled` at the top
    /// of `send`, so the level is current for the SAME turn's
    /// `maxIterationsProvider` read. Always runs — Prudent Compute is standing
    /// behaviour, not opt-in (2026-07-13).
    ///
    /// The same fold names the transition (#697): on the send that rises into `.eased`, this send's
    /// chat turn carries one line saying why (`CoolHeadVoice`, fixed copy, never generated). Posted
    /// on every send, so a send that eased nothing clears a line an earlier turn never read.
    func applyCoolHead() {
        let step = Self.coolHead.withLock { state in
            let step = Self.coolHeadStep(from: state)
            state = step.state
            return step
        }
        Self.coolHeadNote.withLock { $0.post(step.announcement, deviceNoun: HostPlatform.noun) }
        if let cause = step.announcement {
            // `route`: the path a turn takes, decided here beside the auto-route.
            Self.routeLog.notice(
                "cool head eased: \(String(describing: cause), privacy: .public), the turn carries its line"
            )
        }
    }

    /// This send's fold from the live readings. In a Debug build `M1K3 -coolHeadForce heat|lowPower|eased`
    /// holds one instead, so Kev can see the line on a cool Mac: heat and lowPower stand in for the two
    /// real readings, eased for the unnamed pressure no current OS reports. The forced reading eases the
    /// chat turn like a real one (the agent-loop cap included); background work still reads `ProcessInfo`.
    nonisolated static func coolHeadStep(from state: CoolHeadState) -> CoolHeadStep {
        #if DEBUG
            let forced: CoolHeadCause? = switch UserDefaults.standard.string(forKey: "coolHeadForce") {
            case "heat": .heat
            case "lowPower": .lowPower
            case "eased": .unknownPressure
            default: nil
            }
            if let forced {
                return CoolHeadPolicy.advance(
                    state, target: .eased, cause: forced, minRecoveryTurns: coolHeadMinRecoveryTurns
                )
            }
        #endif
        let info = ProcessInfo.processInfo
        return CoolHeadPolicy.advance(
            state, thermal: info.thermalState, lowPower: info.isLowPowerModeEnabled,
            minRecoveryTurns: coolHeadMinRecoveryTurns
        )
    }
}
