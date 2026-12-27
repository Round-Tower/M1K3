//
//  MCPHostController.swift
//  M1K3App
//
//  Hosts the M1K3 MCP server IN-PROCESS over loopback HTTP (default OFF —
//  privacy first), serving the live KnowledgeStore plus the voice tools.
//  All tool logic lives in tested packages (M1K3MCPKit); this controller is
//  the MainActor glue: handler closures over speech / avatar / transcription
//  and the Settings-facing lifecycle.
//
//  Client config (Settings shows this): one MCP client at a time (v1 —
//  stateless transport; a new client's initialize rebuilds the session).
//
//      claude mcp add --transport http m1k3 http://127.0.0.1:4242/mcp
//
//  Signed: Kev + claude-fable-5, 2026-06-11, Confidence 0.8 (registry/wire
//  layers test-pinned in M1K3MCPKit; this glue is verify-at-⌘R against a real
//  claude session). Prior: Unknown.
//
//  Review: Kev + claude-opus-4-8, 2026-06-17, Confidence 0.85 — extracted the
//  ask/speak/remember logic (askBrain, beginSpeak, rememberText,
//  dualWriteToMemoryGraph + the single-flight lock + canary wiring) into the shared
//  AppEnvironment+Intelligence surface so the App Intents reuse the exact same
//  core; this controller is now the MCP adapter that delegates to it. Behaviour
//  preserved (provenance parameterised to "mcp:remember"); dropped the now-unused
//  `os` + `M1K3Chat` imports.
//
//  Review: Kev + claude-fable-5, 2026-08-19 — askDeadlineSeconds 120→600s (the
//  runaway backstop, read from AskJobStore.jobRetention so it can't drift) and
//  the `listen` pre-wait budget fix. The 120s cap that cancelled long Big
//  answers is gone (MCP-async package).
//
//  Review: Kev + claude-fable-5.1, 2026-09-07, Confidence 0.85 — Todos v1: list_todos / propose_todo join the
//  loopback surface; `ClientIdentityBox` hoisted to a property so a proposal is stamped with its proposer (a
//  label, never trusted); every proposal goes through AppEnvironment.proposeTodoFromVisitor (toggle + visitor
//  ceiling).
//  Review: Kev + claude-fable-5.1, 2026-09-08 — the speak handler stamps `Narrator.visitor(clientIdentity)` so the
//  notch HUD captions the visiting agent by name. Confidence now 0.85.
//  Review: Kev + claude-fable-5.1, 2026-09-11 — `voiceStatus()` reports `queued` from
//  `env.visitorSpeechQueue.count` (#283), so a polling client can wait its turn instead of colliding
//  with another visitor's in-flight speak. Confidence now 0.85.
//  Review: Kev + claude-opus-5-5, 2026-09-27 — #180: forget's graph-twin lookup is canonical text
//  (`ForgetResolver.namedGraphTwin`), the same identity the corpus-orphan delete hashes, so that
//  branch can no longer delete a live fact's twin. Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-09-27 — #270 slice 1: the loopback registry goes through
//  `grantGatedToolDefinitions`; listen / forget_memory / open_link need the owner's Settings grant
//  (default OFF), read per call. Confidence 0.85 (verify-by-launch).
//  Review: Kev + claude-opus-5-5, 2026-09-28 — #270 slice 3: the listener needs an access token.
//  Loaded (or minted) from the Keychain before the listener starts — an unreadable Keychain means
//  no start, never a token-less one — read per request through `LoopbackAccessTokenBox`, and
//  rotated from Settings. Confidence 0.85 (vault + gate pinned; the Keychain read is verify-by-launch).
//  Review: Kev + claude-fable-5.1, 2026-10-09 (fold) — ask_m1k3 answers on the `.mcp` surface (Photo captions
//  withheld).
//  Review: Kev + claude-fable-5.1, 2026-10-10 (one embedder: EmbeddingGemma 2) — forget_memory passes the live
//  embedder's suggestion bar to ForgetResolver.
//  Review: Kev + claude-opus-5.5, 2026-10-27 (#699 pre-push review fold) — forget_memory's corpus half is
//  `MemoryDistillationCoordinator.forgetCorpusTwins`, the Memories forget's own: it deletes the twin AND restores the
//  twin the forgotten row had superseded, as the graph's forget does. The style axis made a forgotten correction the
//  normal case, and the bare delete left the revived ask out of retrieval (a restatement then wrote a second live
//  row). The "NOT deleted" audit line stands. Confidence 0.85.
//  Review: Kev + claude-fable-5.2, 2026-11-11 — the in-app server's `initialize` reply carries this app's version and
//  build (`M1K3ServerVersion.current`), which `verify_build.py` reads (#491). Confidence 0.8.
//  Review: Kev + claude-fable-5.2, 2026-11-12 — `ask_private_cloud` (ADR 0011) on the LOOPBACK palette only, and only
//  where a Private Cloud Compute backend exists: behind its own grant (off by default) and the chat rung's gate,
//  re-read on every call. It carries the agent's own words only. Each call that leaves is counted and logged at
//  notice. Confidence 0.6: the real service is verify-by-launch on a store-lane build.
//  Review: Kev + claude-fable-5.2, 2026-11-13 — `listenForTranscript` ends on, and returns, the SANITISED
//  transcript (M1K3Voice.ListenEndpoint): a silent mic came back as "you you" twice, and a ghost ended the
//  listen 2 s after it appeared. Confidence 0.75: the policy is pinned in ListenEndpointTests; this wiring and
//  a real silent listen are verify-by-launch.
//  Review: claude-opus-5-5, 2026-11-20 — a failed start (the port taken by another M1K3, a bind error) is logged at
//  error with the port and `ErrorChain`, not only shown in Settings: agents saw ECONNREFUSED with nothing in the log.
//  Review: Kev + antigravity, 2026-12-27 — #721 forwards LocalMCPHTTPServer visit lifecycle hooks and clears
//  active visits on stop. Confidence 0.8 (verify-by-launch).

import Foundation
import M1K3Agent // PrivateCloudRawChat — ask_private_cloud's one send
import M1K3AgentTools // OpenLinkTool.gather + PageBrief — the same brief the in-app agent gets
import M1K3Avatar
import M1K3Chat // HeadlessAsk + RAGResponding (the ask_m1k3 core)
import M1K3Knowledge // KnowledgeStore — forget_memory deletes the dual-written corpus twin too
import M1K3LanguageModel // PrivateCloudLending / PrivateCloudRung — ask_private_cloud's gate
import M1K3LogCore
import M1K3MCPKit
import M1K3Memory // MemoryStore, Memory — the temporal memory graph the new tools expose
import M1K3Preview // ReviewTargetResolver — validate the open_link URL (web-only)
import M1K3Todos
import M1K3Voice
import MCP // StatelessHTTPServerTransport (the SDK type the session factory builds)
import Observation
import os // Logger — forget_memory's corpus-twin audit channel

@MainActor
@Observable
final class MCPHostController {
    nonisolated static let enabledKey = "mcpServer.enabled"
    /// The loopback grants (#270): each OFF until the owner turns it on in Settings.
    nonisolated static let grantMicrophoneKey = "mcpServer.grant.microphone"
    nonisolated static let grantDeleteMemoriesKey = "mcpServer.grant.deleteMemories"
    nonisolated static let grantOpenLinksKey = "mcpServer.grant.openLinks"
    nonisolated static let grantPrivateCloudKey = "mcpServer.grant.privateCloud"

    /// Read on every gated call, so a Settings toggle takes effect at the next one.
    nonisolated static func currentGrants(_ defaults: UserDefaults = .standard) -> LoopbackToolGrants {
        var grants = LoopbackToolGrants()
        if defaults.bool(forKey: grantMicrophoneKey) { grants.insert(.microphone) }
        if defaults.bool(forKey: grantDeleteMemoriesKey) { grants.insert(.deleteMemories) }
        if defaults.bool(forKey: grantOpenLinksKey) { grants.insert(.openLinks) }
        if defaults.bool(forKey: grantPrivateCloudKey) { grants.insert(.privateCloud) }
        return grants
    }

    nonisolated static let portKey = "mcpServer.port"
    /// The access token's Keychain account (#270), beside the app's other secrets.
    nonisolated static let accessTokenAccount = "mcp.loopback-access-token"
    nonisolated static let defaultPort: UInt16 = 4242
    // Leak-tripwire honeypots. Stored in local config only — never in source —
    // so the repo never carries the bait:
    //   `defaults write app.m1k3 canaryTripwire "the passphrase"`
    // Pipe-separate for several (so a honeypot value must not itself contain
    // `|`). Unset → an inert guard. Plaintext in the sandboxed container is an
    // accepted v1 trade-off — the boundary guarded is the MCP OUTPUT surface,
    // not canary storage; migrate to the Keychain if the threat model widens to
    // a compromised container read. The key string lives once, in
    // `CanaryGuard.localConfigKey` — shared with the menu-bar Ask + App Intent
    // surfaces. The ask/speak/remember logic (single-flight, deadline, the canary
    // wiring, the memory-graph dual-write) lives once in AppEnvironment+Intelligence;
    // this controller is now just the MCP adapter over it.

    /// Audit channel for forget_memory's corpus-twin delete (the ask/speak/remember
    /// canary logging now lives in AppEnvironment+Intelligence; this stays for the
    /// MCP-only forget path). Persisted; logs outcomes, never canary values.
    private nonisolated static let securityLog = Logger(
        subsystem: "app.m1k3", category: "security"
    )

    private unowned let env: AppEnvironment
    private var server: LocalMCPHTTPServer?
    /// RUNAWAY BACKSTOP on a single ask_m1k3 generation — not a client-facing
    /// deadline. The submit-and-poll job path means no client ever waits on
    /// this: a slow turn hands back a job id at the ~8s grace and the answer
    /// is redeemed whenever it lands. This ceiling only frees the single-flight
    /// lock from a genuinely hung generation (test-report F1 — observed ~5-min
    /// wedge). It was 120s (2026-06-14 era, when the lock was held by the HTTP
    /// request) and CANCELLED legitimately-long Big answers — the strongest
    /// live complaint against the MCP surface (2026-08-10). Now matches
    /// AskJobStore.jobRetention so a job can never outlive its own
    /// redeemability window — read from the constant, not a re-typed literal,
    /// so the two can't drift (review fold).
    nonisolated static let askDeadlineSeconds: Double = AskJobStore.jobRetention

    private(set) var isRunning = false
    private(set) var statusText: String?

    /// The loopback access token (#270): Settings shows it masked and copies it;
    /// the listener reads it through `accessTokenBox` on every request. Nil until
    /// loaded, and while the Keychain can't be read — the server doesn't start then.
    private(set) var accessToken: String?
    private let accessTokenBox = LoopbackAccessTokenBox()

    var port: UInt16 {
        let stored = UserDefaults.standard.integer(forKey: Self.portKey)
        guard stored > 1023, stored <= 65535 else { return Self.defaultPort }
        return UInt16(stored)
    }

    /// Stored (not computed off UserDefaults) so @Observable actually tracks
    /// it — the Settings Toggle re-renders on this, not by coincidence of
    /// isRunning changing nearby.
    private(set) var isEnabled: Bool

    /// Who's calling on the loopback surface: the HTTP shell reports each
    /// initialize's client name here. Hoisted from `start()` so the todo
    /// handlers can stamp a proposal with its proposer (a label, never
    /// trusted). LAN callers never set it — they read as nil.
    private let clientIdentity = ClientIdentityBox()

    init(environment: AppEnvironment) {
        env = environment
        isEnabled = UserDefaults.standard.bool(forKey: Self.enabledKey)
    }

    func startIfEnabled() {
        guard isEnabled else { return }
        Task { await start() }
    }

    func setEnabled(_ enabled: Bool) {
        isEnabled = enabled
        UserDefaults.standard.set(enabled, forKey: Self.enabledKey)
        Task { enabled ? await start() : await stop() }
    }

    /// The FULL tool surface, one assembly shared by the loopback server and
    /// Brain at Home's LAN /mcp route (which filters it through
    /// MCPToolScope.lan before serving) — one implementation per tool, scoped
    /// at the edge, so the two surfaces can't drift.
    /// `preemptsRemoteStreams` gates whether this palette's `ask_m1k3` cancels
    /// in-flight Brain-at-Home streams — true for the loopback surface (a local
    /// ask outranks a paired device), FALSE for the LAN palette (a remote ask
    /// must not preempt another remote's stream — review fold).
    func makeAllToolDefinitions(
        jobStore: AskJobStore = AskJobStore(), preemptsRemoteStreams: Bool = true
    ) -> [MCPToolDefinition] {
        makeKnowledgeToolDefinitions(store: env.store, embedder: env.embedder)
            + makeVoiceToolDefinitions(handlers: makeVoiceHandlers())
            + makeIntelligenceToolDefinitions(
                handlers: makeIntelligenceHandlers(preemptsRemoteStreams: preemptsRemoteStreams),
                jobStore: jobStore
            )
            + makeOpenLinkToolDefinitions(handlers: makeOpenLinkHandlers())
            + memoryToolDefinitions()
            + makeTodoToolDefinitions(handlers: makeTodoHandlers())
    }

    // MARK: - Todo tool handlers

    /// list_todos / propose_todo. A proposal is stamped with the caller's
    /// self-reported name and lands PENDING via the app's one write path,
    /// which applies the toggle and the visitor ceiling; nothing here can
    /// move a todo (TodoConsentPolicy refuses every non-user transition).
    private func makeTodoHandlers() -> TodoToolHandlers {
        let store = env.todoStore
        let identity = clientIdentity
        let environment = env
        return TodoToolHandlers(
            list: { states in
                guard let store else { return [] }
                return try store.list(states: states)
            },
            propose: { title, note, due in
                let client = identity.current()
                return await environment.proposeTodoFromVisitor(
                    title: title, note: note, due: due, clientName: client
                )
            }
        )
    }

    // MARK: - Access token (#270)

    /// The token, loaded or minted on first need. Nil when the Keychain can't be
    /// read — never a fresh token over one that might be there.
    @discardableResult
    func loadAccessToken() -> String? {
        if let accessToken { return accessToken }
        let store = AppEnvironment.makeKeyStore()
        let account = Self.accessTokenAccount
        do {
            let token = try LoopbackAccessTokenVault.loadOrMint(
                read: { try store.data(forAccount: account).map { String(decoding: $0, as: UTF8.self) } },
                save: { try store.setData(Data($0.utf8), forAccount: account) }
            )
            accessTokenBox.set(token)
            accessToken = token
            return token
        } catch {
            Self.securityLog.error("MCP access token unavailable: \(String(describing: error), privacy: .public)")
            return nil
        }
    }

    /// A new token, in force from the next request. Every connected agent needs
    /// the new one — Settings says so before it asks. False leaves the old one.
    @discardableResult
    func rotateAccessToken() -> Bool {
        let store = AppEnvironment.makeKeyStore()
        let account = Self.accessTokenAccount
        do {
            let token = try LoopbackAccessTokenVault.rotate(
                save: { try store.setData(Data($0.utf8), forAccount: account) }
            )
            accessTokenBox.set(token)
            accessToken = token
            Self.securityLog.notice("MCP access token rotated")
            return true
        } catch {
            Self.securityLog.error("MCP access token rotation failed: \(String(describing: error), privacy: .public)")
            return false
        }
    }

    func start() async {
        guard server == nil else { return }
        // No token, no listener: a Keychain that can't be read must not become
        // a door that takes anyone (#270).
        guard loadAccessToken() != nil else {
            isRunning = false
            statusText = "Couldn’t start: the access token couldn’t be read from the Keychain"
            return
        }
        let accessTokenBox = accessTokenBox
        // One job store for the server's lifetime — captured in the ask_m1k3 /
        // get_answer closures so a long turn submitted on one request is fetchable
        // on a later one (the HTTP transport is stateless per-request).
        let intelligenceJobStore = AskJobStore()
        // Who's calling: the HTTP shell reports each initialize's client name
        // into the box; the stamping sink copies it onto every captured call
        // (per-client visits in the Heartbeat timeline) and bumps the
        // observable revision so open surfaces re-read live.
        let clientIdentity = clientIdentity
        let logSink: (any MCPCallLogSink)? = env.conversationLog.map { store in
            StampingLogSink(
                base: store,
                clientName: { clientIdentity.current() },
                // The store's own opt-in gate — with the log OFF, no write
                // happens, so no revision bump / surface wake either.
                isCapturing: { UserDefaults.standard.bool(forKey: AppEnvironment.conversationLogEnabledKey) },
                onRecord: { [weak self] in
                    Task { @MainActor [weak self] in self?.env.mcpLogRevision += 1 }
                }
            )
        }
        // Strong on purpose, like `memoryToolDefinitions`' own: the registry outlives no one
        // (AppEnvironment is the process), and capturing `self` instead would be the cycle.
        let environment = env
        let registry = MCPToolRegistry(
            // The mic, memory deletes and on-screen links each need the owner's grant (#270);
            // Brain at Home's LAN palette never serves them at all (MCPToolScope.lan). The
            // activity notice wraps OUTSIDE the gate, so a refused attempt reaches the menu bar too.
            noticedToolDefinitions(
                grantGatedToolDefinitions(
                    // Loopback only: `makeAllToolDefinitions` also feeds Brain at Home's LAN palette, and a
                    // paired phone never reaches Private Cloud Compute through this Mac.
                    makeAllToolDefinitions(jobStore: intelligenceJobStore) + privateCloudToolDefinitions(),
                    grants: { MCPHostController.currentGrants() }
                ),
                client: { clientIdentity.current() },
                record: { entry in Task { @MainActor in environment.agentActivity.record(entry) } }
            ),
            // Opt-in Agent Interaction Log (Settings toggle, OFF by default —
            // the store self-gates on every call). Only this in-app HTTP
            // surface is wired for v1; the stdio M1K3MCP binary's registry
            // carries no sink — a follow-up if that surface wants the log too.
            logSink: logSink
        )
        let host = LocalMCPHTTPServer(
            port: port,
            access: .token { accessTokenBox.current() },
            onAbnormalStop: { [weak self] reason in
                Task { @MainActor [weak self] in
                    self?.server = nil
                    self?.isRunning = false
                    self?.statusText = "Stopped: \(reason)"
                    self?.env.avatar.endAllVisits()
                }
            },
            onClientInitialize: { name in clientIdentity.set(name) },
            onVisitStart: { [weak self] clientLabel in
                await MainActor.run { [weak self] in
                    // Token 0 is reserved as a no-op sentinel for `endVisit(0)` on teardown.
                    guard let self else { return 0 }
                    return self.env.avatar.beginVisit(
                        seed: VisitorSwarm.seed(from: clientLabel),
                        clientLabel: clientLabel
                    )
                }
            },
            onVisitEnd: { [weak self] token in
                await MainActor.run { [weak self] in
                    self?.env.avatar.endVisit(token)
                }
            }
        ) {
            let transport = StatelessHTTPServerTransport()
            let mcpServer = await makeM1K3Server(registry: registry, version: M1K3ServerVersion.current)
            try await mcpServer.start(transport: transport)
            return (mcpServer, transport)
        }
        do {
            try await host.start()
            server = host
            isRunning = true
            statusText = "Running on 127.0.0.1:\(port)"
        } catch {
            server = nil
            isRunning = false
            statusText = "Couldn’t start: \(error.localizedDescription)"
            // Settings shows this; the log must too: an agent only sees ECONNREFUSED (usually :4242 is taken by
            // another M1K3, such as a worktree build).
            let failedPort = port
            let reason = ErrorChain.summary(error)
            M1K3Log.logger(.mcp)
                .error("MCP server couldn't start on :\(failedPort, privacy: .public): \(reason, privacy: .public)")
        }
    }

    func stop() async {
        await server?.stop()
        server = nil
        isRunning = false
        statusText = nil
    }

    // MARK: - Voice tool handlers

    /// The bridge between the Sendable tool closures (called on the server
    /// actor) and the MainActor app surfaces. Guards keep MCP from talking
    /// over a live voice conversation or an in-flight chat turn.
    private func makeVoiceHandlers() -> VoiceToolHandlers {
        // Hoisted like start()/makeTodoHandlers(): the closure is a plain
        // @Sendable, so it captures the Sendable box, never a self.-member.
        let clientIdentity = clientIdentity
        return VoiceToolHandlers(
            speak: { [weak self] text, emotion, wait in
                guard let self else { throw MCPVoiceError("M1K3 is shutting down") }
                // The HUD names who is talking: the client that initialised
                // this server, by the name it gave (nil → honest fallback).
                let narrator = Narrator.visitor(clientIdentity.current())
                try await self.env.intelligenceSpeak(text: text, emotion: emotion, wait: wait, narrator: narrator)
            },
            stopSpeaking: { [weak self] in
                await self?.env.stopSpeaking()
            },
            status: { [weak self] in
                await self?.voiceStatus() ?? VoiceStatus(providerName: "none", tier: "none", isSpeaking: false)
            },
            listen: { [weak self] timeout in
                guard let self else { throw MCPVoiceError("M1K3 is shutting down") }
                return try await self.listenForTranscript(timeout: timeout)
            }
        )
    }

    private func voiceStatus() async -> VoiceStatus {
        // speaking covers the Kokoro synthesis gap too: the highlight's
        // utterance text is set at utterance start and cleared on end.
        let speaking = await env.speech.isSpeaking() || env.speechHighlight.utteranceText != nil
        return VoiceStatus(
            providerName: env.speech.active.name,
            tier: env.selectedVoiceTier.displayName,
            brain: env.selectedBrain.displayName,
            isSpeaking: speaking,
            inConversation: env.voiceLoop != nil || env.chat.isResponding,
            micInUse: env.voiceLoop != nil || env.isListening || env.isRecording,
            answering: env.intelligenceAskInFlight,
            currentText: env.speechHighlight.utteranceText,
            queued: await env.visitorSpeechQueue.count
        )
    }

    // MARK: - Intelligence tool handlers

    /// The MCP adapter over the shared intelligence surface: ask_m1k3 and remember
    /// run on AppEnvironment's one dedicated responder + single-flight lock + canary
    /// + memory-graph dual-write — the same core the App Intents use. See
    /// AppEnvironment+Intelligence.swift.
    private func makeIntelligenceHandlers(preemptsRemoteStreams: Bool = true) -> IntelligenceToolHandlers {
        IntelligenceToolHandlers(
            ask: { [weak self] question in
                guard let self else { throw MCPVoiceError("M1K3 is shutting down") }
                return try await self.env.intelligenceAsk(
                    question, preemptsRemoteStreams: preemptsRemoteStreams, surface: .mcp
                )
            },
            remember: { [weak self] title, text, kind in
                guard let self else { throw MCPVoiceError("M1K3 is shutting down") }
                return try await self.env.intelligenceRemember(
                    title: title, text: text, provenance: "mcp:remember", kind: kind
                )
            }
        )
    }

    // MARK: - ask_private_cloud (ADR 0011)

    /// One at a time: an agent in a loop cannot fan calls out to Apple.
    private var privateCloudAskInFlight = false

    /// How long one call may take: under an MCP client's own ~60 s request deadline.
    private nonisolated static let privateCloudAskSeconds: Double = 50

    /// Empty where no backend exists (this build, this OS, no entitlement): the tool is then not listed at all.
    private func privateCloudToolDefinitions() -> [MCPToolDefinition] {
        guard AppEnvironment.privateCloudBackend != nil else { return [] }
        return makePrivateCloudToolDefinitions(handlers: PrivateCloudToolHandlers { [weak self] prompt, instructions in
            guard let self else { throw MCPVoiceError("M1K3 is shutting down") }
            return try await self.askPrivateCloud(prompt: prompt, instructions: instructions)
        })
    }

    /// The grant was checked by the gate around this tool. The chat rung's own gate (the Privacy pane's
    /// switch, an organisation's policy, availability, the limit) is read HERE, fresh, on every call.
    private func askPrivateCloud(prompt: String, instructions: String) async throws -> String {
        guard let backend = AppEnvironment.privateCloudBackend else {
            throw MCPVoiceError(PrivateCloudLending.refusal(.notOffered, now: Date()) ?? "")
        }
        guard !privateCloudAskInFlight else {
            throw MCPVoiceError(
                "M1K3 is already asking Private Cloud Compute for an agent. Try again when it finishes."
            )
        }
        privateCloudAskInFlight = true
        defer { privateCloudAskInFlight = false }
        await env.refreshPrivateCloudStatus()
        // The grant gate ran before that suspension: read the grant again, so a switch turned off since holds.
        guard Self.currentGrants().contains(.privateCloud) else {
            throw LoopbackGrantRefusal(tool: PrivateCloudMCPTool.name)
        }
        let control = PrivateCloudRung.control(env.privateCloudState(consent: env.privateCloudConsentPersisted))
        let offer = PrivateCloudLending.offer(switchOn: true, control: control)
        if let refusal = PrivateCloudLending.refusal(offer, now: Date()) { throw MCPVoiceError(refusal) }
        if let wait = env.privateCloudLendingBudget.spend(now: Date()) {
            throw MCPVoiceError(PrivateCloudLending.overBudgetLine(retryAfter: wait))
        }
        let calls = env.privateCloudLendingTally.countAgent()
        Self.securityLog.notice(
            "ask_private_cloud: a call left for Private Cloud Compute (\(calls, privacy: .public) since launch)"
        )
        do {
            return try await withTimeout(seconds: Self.privateCloudAskSeconds) {
                try await PrivateCloudRawChat.ask(prompt: prompt, instructions: instructions, backend: backend)
            }
        } catch is TimeoutError {
            throw MCPVoiceError("Private Cloud Compute took too long to answer. Try a shorter prompt.")
        } catch is CancellationError {
            throw MCPVoiceError("The call to Private Cloud Compute was cancelled.")
        } catch {
            throw MCPVoiceError(PrivateCloudLending.failureLine(PrivateCloudError.failure(for: error), now: Date()))
        }
    }

    // MARK: - Open-link tool handler

    /// The MCP adapter over the review panel: a visiting agent opens a web page in
    /// M1K3's on-screen panel. Validated web-only through the shared resolver (the
    /// same routing the panel and the local agent use); a non-web string is
    /// refused rather than silently dropped.
    private func makeOpenLinkHandlers() -> OpenLinkToolHandlers {
        OpenLinkToolHandlers(
            open: { [weak self] raw in
                guard let self else { throw MCPVoiceError("M1K3 is shutting down") }
                return try await self.openLinkInPanel(raw)
            }
        )
    }

    /// Opens, then returns the same PageBrief the in-app agent gets (title,
    /// description, llms.txt, text — or "could not read it"): a visiting agent
    /// holding a bare "Opened host" is as free to invent the page as Lil was
    /// (#207 review consistency note).
    private func openLinkInPanel(_ raw: String) async throws -> String {
        guard case let .web(url) = ReviewTargetResolver.resolve(raw) else {
            throw MCPVoiceError("\"\(raw)\" isn't a web link M1K3 can open.")
        }
        // A visiting agent must not drive the embedded WebView at the user's local
        // network — the fetch runs on the user's Mac (SSRF-lite). Public web only.
        // …including a public-looking name that RESOLVES there (#210).
        guard await !WebURLPolicy.isLocalOrPrivate(url, resolver: SystemHostResolver()) else {
            throw MCPVoiceError("M1K3 won't open local or private-network addresses.")
        }
        env.review.open(url: url)
        let sources = await OpenLinkTool.gather(
            url: url, fetcher: URLSessionHTTPFetcher(timeout: OpenLinkTool.briefFetchTimeout)
        )
        return PageBrief.render(url: url, sources: sources)
    }

    // MARK: - Memory-graph tool handlers

    /// recall_memory / related_memory / memory_stats over the temporal memory
    /// graph. Each closure embeds the query with `env.embedder` (the same space
    /// the dual-write stores into) and reads the live MemoryStore. Inert when no
    /// MemoryStore opened (best-effort, like the dual-write) — recall returns
    /// empty, stats returns zero.
    private func memoryToolDefinitions() -> [MCPToolDefinition] {
        let embedder = env.embedder
        let memoryStore = env.memoryStore
        let knowledgeStore = env.store // forget_memory clears the dual-written corpus twin too
        let environment = env // captured for the MainActor count refresh after a forget
        let handlers = MemoryToolHandlers(
            recall: { query in
                guard let memoryStore else { return [] }
                let vector = try await embedder.embedQuery(query)
                // Recall bar follows the ACTIVE embedder's cone (the Settings
                // toggle can put the Mac on hashing) — EmbedderFloors, PR #89.
                // forget's threshold-0 candidate search below is deliberate
                // and stays (its 0.6 confidence bar gates, not the floor).
                return try memoryStore.recall(
                    query: query, queryVector: vector,
                    threshold: EmbedderFloors.forFingerprint(embedder.fingerprint).memory
                )
            },
            related: { query in
                guard let memoryStore else { return nil }
                let vector = try await embedder.embedQuery(query)
                guard let seed = try memoryStore.recall(
                    query: query, queryVector: vector, limit: 1,
                    threshold: EmbedderFloors.forFingerprint(embedder.fingerprint).memory
                ).first else {
                    return nil
                }
                return try (seed.memory, memoryStore.related(to: seed.memory.id))
            },
            stats: {
                guard let memoryStore else { return MemoryStatsSummary(liveCount: 0) }
                return try MemoryStatsSummary(liveCount: memoryStore.liveCount())
            },
            forget: { query in
                guard let memoryStore else { return .notConfident(closest: nil) }
                // Forget is FACT-TO-FACT matching, not retrieval: the caller
                // repeats the remembered text, so the query embeds BARE (a
                // verbatim repeat is cosine ≈ 1.0; the instruction would only
                // depress it) and the ForgetResolver 0.6 confidence bar keeps
                // its bare-tuned meaning. Candidates search with threshold 0 —
                // recall (instructed) and forget (bare) rank differently near
                // the floor, and the graceful chain (surface closest → invite
                // word-for-word repeat) must never sever just because the
                // bare cosine dipped under the recall floor. The 0.6 bar, not
                // this candidate search, gates the actual delete.
                let vector = try await embedder.embed(query)
                // limit raised 3 → 12 on 2026-08-09: the resolver now requires the caller
                // to have NAMED the fact, so the exact row has to be IN the candidate
                // set to be deletable at all. At 3 a verbatim request routinely missed
                // its own target and the old rank-1 rule deleted a neighbour instead.
                let hits = try memoryStore.recall(query: query, queryVector: vector, limit: 12, threshold: 0)
                // Content identity, looked up directly rather than by ranking: the
                // dual-write puts the SAME text in both stores, so this finds the graph
                // twin even when recall never surfaced it. Handing it to the resolver
                // keeps ONE authorisation decision — the first cut had the fallback
                // below delete the corpus twin while this node survived, and reported
                // success (PR #113 review). Canonical text, not exact (#180): the corpus
                // twin is keyed on the normalised text, so this lookup must be too.
                let namedGraphTwin = try? ForgetResolver.namedGraphTwin(query: query, in: memoryStore)
                // The graph's own bars (they follow its vectors, not the live embedder,
                // until a re-index has moved them — a consent lane, so consistent).
                switch ForgetResolver.resolve(
                    hits: hits, query: query, exactGraphMatch: namedGraphTwin,
                    suggestionFloor: memoryStore.floors.forgetSuggestion
                ) {
                case let .forget(memory):
                    try memoryStore.forget(id: memory.id)
                    // Forget the dual-written twin in the document corpus too, matched by
                    // the SAME content-identity the remember dedup uses — else
                    // search_knowledge/ask keep a ghost and "forget" is a half-truth
                    // (this is the consent promise, and the canary's leak surface).
                    // Indexed `source_ref` lookup, NOT a capped scan — the "no residue"
                    // claim must hold regardless of how many facts are stored.
                    // memoryStore.forget un-superseded whatever this row corrected, and
                    // forgetCorpusTwins (the Memories forget's own corpus half, #699) puts
                    // that row's twin back in retrieval too: a bare delete left it
                    // `.memorySuperseded`, so the next restatement revived it a second time.
                    let ref = MemoryDistillationCoordinator.factSourceRef(memory.text)
                    let hadTwin = (try? knowledgeStore.itemID(forSourceRef: ref)) != nil
                    let gone = MemoryDistillationCoordinator.forgetCorpusTwins(of: [memory.text], in: knowledgeStore)
                    if hadTwin, gone.isEmpty {
                        // Graph delete already committed; if the corpus twin survives a
                        // write hiccup, log it so "no residue" stays auditable rather
                        // than a silent half-truth (mirrors the dual-write error channel).
                        Self.securityLog.error("forget_memory: corpus twin NOT deleted (graph delete stood)")
                    }
                    await MainActor.run { environment.refreshCounts() }
                    return .forgotten(text: memory.text)
                case let .notConfident(closest):
                    // A graph miss is not the end. The dual-write left corpus rows with
                    // NO graph node (the 2026-07-30 MEMSTAT census counted a corpus/graph
                    // divergence of 202), and those rows stay fully RETRIEVABLE — M1K3
                    // quotes them in answers — while being invisible to graph recall.
                    // Before this, they could be recited but never forgotten: the consent
                    // promise was false for the oldest facts in the store. Found live on
                    // 2026-08-09 ("The user is a curious AI." — searchable, undeletable).
                    //
                    // Authorised by CONTENT IDENTITY only: the same sha256-of-normalised
                    // -text that the twin delete above and the remember dedupe already
                    // use. An exact hash match cannot resolve to a neighbour the way a
                    // cosine can, so this path can never delete a fact nobody named.
                    //
                    // Reached only when there is NO live graph twin (the identity lookup
                    // above ran first, on the SAME normalised text this ref hashes — #180),
                    // so this is a true orphan BY CONSTRUCTION — not a second, lower bar on a
                    // fact the floor just declined.
                    let orphanRef = MemoryDistillationCoordinator.factSourceRef(query)
                    if let orphanID = try? knowledgeStore.itemID(forSourceRef: orphanRef),
                       (try? knowledgeStore.deleteItem(id: orphanID)) == true
                    {
                        Self.securityLog.notice(
                            "forget_memory: corpus-only row forgotten (no graph twin existed)"
                        )
                        await MainActor.run { environment.refreshCounts() }
                        return .forgotten(text: query)
                    }
                    return .notConfident(closest: closest?.text)
                }
            }
        )
        return makeMemoryToolDefinitions(handlers: handlers)
    }

    /// Pull-model transcription for the `listen` tool: open the active STT
    /// stream, return once the speaker pauses (~2 s of no new words) or the
    /// timeout passes. Mirrors dictation's accumulator; never touches
    /// dictation's own state.
    private func listenForTranscript(timeout: Double) async throws -> String {
        guard env.voiceLoop == nil, !env.isListening, !env.isRecording else {
            throw MCPVoiceError("M1K3's microphone is already in use")
        }
        guard let provider = env.transcription.activeProvider else {
            throw MCPVoiceError("no speech recognizer is available")
        }
        // Don't open the mic over our own voice (the speak→listen race):
        // wait, bounded, for any in-progress utterance to finish. That wait
        // comes OUT of the caller's timeout budget (the tool description says
        // so) — before 2026-08-19 it was additive, so a listen(120) could hold
        // the request ~145s. A floor of 5s real listening is always kept.
        let preWaitStart = Date()
        let quietDeadline = preWaitStart.addingTimeInterval(20)
        while Date() < quietDeadline,
              await env.speech.isSpeaking() || env.speechHighlight.utteranceText != nil
        {
            try? await Task.sleep(for: .milliseconds(150))
        }
        let timeout = max(5, timeout - Date().timeIntervalSince(preWaitStart))
        env.avatar.setActivity(.listening)
        defer { env.avatar.resetToIdle() }

        let stream = try provider.startListening()
        let session = ListenProgress()
        let consumer = Task { @MainActor in
            var accumulator = TranscriptAccumulator()
            for await segment in stream {
                accumulator.ingest(segment)
                session.update(text: accumulator.text, confidence: accumulator.confidence)
            }
            // A silence ghost ("you you" on a quiet mic) is not speech: it reads as nothing.
            return ListenEndpoint.report(accumulator.text, confidence: accumulator.confidence)
        }
        // Watchdog: endpoint on silence-after-speech or the hard timeout.
        let watchdog = Task { @MainActor in
            let started = Date()
            while !session.finished {
                try? await Task.sleep(for: .milliseconds(200))
                let waited = Date().timeIntervalSince(started)
                let quiet = Date().timeIntervalSince(session.lastChange)
                // The pause only counts after REAL speech (ListenEndpoint): a ghost two
                // seconds in used to end a 30 s listen before the user had spoken.
                if ListenEndpoint.shouldStop(
                    waited: waited, timeout: timeout, transcript: session.text,
                    confidence: session.confidence, quiet: quiet
                ) {
                    provider.stopListening() // stream drains → consumer returns
                    break
                }
            }
        }
        // Bound the drain itself: stopListening() SHOULD end the stream, but a
        // misbehaving provider must not hang the MCP call forever (and leak
        // the listening avatar state). AsyncStream iteration honours task
        // cancellation, so cancelling the consumer ends the for-await.
        let drainDeadline = Task { @MainActor in
            try? await Task.sleep(for: .seconds(timeout + 5))
            consumer.cancel()
        }
        let text = await consumer.value
        drainDeadline.cancel()
        session.finished = true
        watchdog.cancel()
        return text.trimmingCharacters(in: .whitespacesAndNewlines)
    }
}

/// Mutable listen-session state shared between the consumer and watchdog
/// tasks — both run on the MainActor, so plain vars are race-free.
@MainActor
private final class ListenProgress {
    var text = ""
    var confidence: Float?
    var lastChange = Date()
    var finished = false

    func update(text newText: String, confidence newConfidence: Float?) {
        confidence = newConfidence
        guard newText != text else { return }
        text = newText
        lastChange = Date()
    }
}
