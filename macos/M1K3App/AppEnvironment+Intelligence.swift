//
//  AppEnvironment+Intelligence.swift
//  M1K3App
//
//  The shared intelligence surface — ask / speak / remember / search / recall /
//  todos / voice — used by BOTH the in-process MCP server (MCPHostController)
//  AND the macOS App Intents. One implementation, N adapters: the single-flight
//  guard, the runaway ask backstop, the shared canary tripwire, the memory-graph
//  dual-write all live here once, so a Siri/Shortcuts ask gets the exact same
//  protections a visiting agent's `ask_m1k3` does.
//
//  App-glue (verify-by-launch): the tested core is HeadlessAsk (M1K3Chat) +
//  IntentInput (M1K3Chat) + the package seams this assembles. The registry below
//  also gives an App Intent's perform() — which runs outside SwiftUI's
//  @Environment — a way to reach the live, warm environment.
//
//  Signed: Kev + claude-opus-4-8, 2026-06-17, Confidence 0.8, Prior: Unknown
//  Review: Kev + claude-fable-5, 2026-08-19 — the ask deadline is now a
//  parameter (default 600s backstop; the App Intent passes its own 120s),
//  and the guard routes through chatGate so interim-Mini serves visiting
//  agents during a brain download instead of refusing (MCP-async package).
//  Review: Kev + claude-fable-5.1, 2026-09-08 — `narrator:` — the MCP handler passes its visiting client; the
//  default stays M1K3 because the Speak App Intent (Siri/Shortcuts) is M1K3 talking (review 1 catch on #248).
//  Confidence now 0.85.
//  Review: Kev + claude-fable-5.1, 2026-09-11 — #283: a `.visitor` narrator now routes through
//  `visitorSpeechQueue` instead of speaking directly — a second MCP client's speak QUEUES behind
//  whichever utterance is already in flight (ours, or something else, via the queue's injected
//  isSpeaking) rather than cutting it and re-stamping the HUD. `.m1k3` narrators (the Speak App
//  Intent, and any other direct caller) are unchanged — newer-wins, as before. Confidence now 0.85.
//  Review: Kev + claude-fable-5.1, 2026-09-11 (review 3 fold on #287) — a visitor `speak` arriving
//  during a typed answer is QUEUED (the queue's busy gate waits the answer and its auto-speak out);
//  only a live voice conversation still refuses, for everyone. Verify-by-launch: chat, then speak.
//  Review: Kev + claude-opus-4-6, 2026-09-16 — five new bridge methods for the App Intents expansion:
//  intelligenceSearchKnowledge (KnowledgeMCPTools), intelligenceRecallMemory (MemoryStore.recall),
//  intelligenceListTodos, intelligenceProposeTodo (user source, straight to .open), requestVoiceMode.
//  Confidence now 0.85.
//  Review: Kev + claude-opus-5-5, 2026-10-02 — a waited speak now throws when the audio engine's playback
//  deadline tripped during the line (stall counter), instead of returning "Spoken." over silence.
//  Confidence now 0.8.
//  Review: Kev + claude-opus-5-5, 2026-10-02 (PR #471 round 2) — throwIfSpeechStalled is now a thin call to
//  `SpeechProviderWithPlaybackHealth.stalled(since:)` (logic + tests live in M1K3Voice). Confidence now 0.8.
//  Review: Kev + claude-fable-5.1, 2026-10-09 (code-quality fold) — `AskSurface` on intelligenceAsk: `.mcp` answers on
//  `mcpResponder` (withholds Photo captions, caption memory); `.local` (the App Intent) is unchanged.
//  Review: Kev + claude-fable-5.1, 2026-10-09 (#523 second-pass fold) — `surface` has no default (fail-closed:
//  a new caller must say who is asking); AskSurfaceCallSiteTests scans every call site.
//  Review: Kev + claude-opus-5-5, 2026-10-13 — `intelligenceSpeak` and a visitor's queued line pass the emotion
//  to the voice too (a VoiceMood, #576 §1); the face still follows it as before. Confidence 0.85.
//  Review: Kev + claude-fable-5.2, 2026-11-11 — an MCP ask that preempts remote streams preempts a Local API call too. Confidence 0.7.
//  Review: claude-opus-5-5, 2026-11-19 — l10n phase 0: the App-Intent-only status lines (search, recall, todos) are
//  String(localized:). Ask, speak and remember stay plain English: MCP clients (agents) read the same text.
//  Review: claude-opus-5-5, 2026-11-19 — build stage: Int arguments go in as String, because a localized Int
//  interpolation groups digits ("3,060") where the old plain String did not.
//  Review: Kev + antigravity, 2026-12-27 — #721 routes `remember` beats through `avatar.noteMemoryPocketed`
//  (failing closed on non-own/MCP provenances); own `remember` calls carry titles to the companion. Confidence 0.85.

import Foundation
import M1K3Avatar // AvatarEmotion
import M1K3Chat // HeadlessAsk, RAGResponding, CanaryGuard, MemoryDistillationCoordinator
import M1K3Knowledge // GroundedSearch — the hybrid retrieval both MCP and intents share
import M1K3MCPKit // MCPVoiceError, withTimeout, TimeoutError
import M1K3Memory // Memory — the temporal memory graph the dual-write seeds
import M1K3Todos // Todo, TodoStore, TodoState
import M1K3Voice
import os

extension AppEnvironment {
    // MARK: - Shared instance registry (for App Intents)

    /// The live environment, registered once at launch so an App Intent's
    /// perform() can reach the warm model. MainActor-isolated → no data race.
    private static var sharedInstance: AppEnvironment?

    /// Register the live environment. Called from the app launch path; the menu-bar
    /// + launch-at-login design means M1K3 is normally already resident when an
    /// intent fires, so this is set well before perform() runs. Explicitly
    /// @MainActor so the isolation contract is visible at the call site, not just
    /// implied by the enclosing @MainActor class.
    @MainActor
    static func registerShared(_ environment: AppEnvironment) {
        sharedInstance = environment
    }

    /// The live environment, waiting up to `seconds` for it to appear (a
    /// background-serviced intent can race app launch). Returns nil if it never
    /// comes up in time. Poll-based on purpose: the state is MainActor-isolated, so
    /// there's no continuation to leak across the timeout. Bails immediately if the
    /// intent (and thus this task) is cancelled, rather than spinning to the deadline.
    @MainActor
    static func current(waitingUpTo seconds: Double) async -> AppEnvironment? {
        if let sharedInstance { return sharedInstance }
        let deadline = Date().addingTimeInterval(max(0, seconds))
        while Date() < deadline {
            guard !Task.isCancelled else { return nil }
            try? await Task.sleep(for: .milliseconds(100))
            if let sharedInstance { return sharedInstance }
        }
        return sharedInstance
    }

    // MARK: - Shared logger

    /// Loud, PERSISTED alert channel for a canary trip (debug/info aren't kept by
    /// the log store). Logs the match COUNT only — never the value, which re-leaks it.
    private nonisolated static let securityLog = Logger(subsystem: "app.m1k3", category: "security")

    /// Ask-path lifecycle (the MCP `ask_m1k3` / Ask App Intent core). Logs question
    /// LENGTH + brain, never the text — these lines are harvested by IssueReporter.
    private nonisolated static let askLog = Logger(subsystem: "app.m1k3", category: "responder")

    /// Memory-graph writes from the ask path — a storage failure is NOT a security
    /// event, so it must not surface under the [security] canary channel.
    private nonisolated static let memoryLog = Logger(subsystem: "app.m1k3", category: "memory-graph")

    // MARK: - Ask

    /// One grounded, cited answer with no transcript — the core behind the MCP
    /// `ask_m1k3` tool and the Ask App Intent. Single-flight (shared lock) + the
    /// runaway backstop + the shared canary tripwire. Throws `MCPVoiceError` on
    /// the blocked / busy / timeout paths; callers surface its message.
    ///
    /// `deadline` defaults to the MCP job path's 600s runaway backstop (no
    /// client waits on it — answers redeem via `get_answer`). A DIRECT-await
    /// caller (the Siri/Shortcuts intent) passes its own shorter deadline, so
    /// a hung generation can't hold the single-flight lock for 10 minutes
    /// against every other surface (PR #136 review fold).
    ///
    /// `preemptsRemoteStreams`: true for a TRUE-local ask (menu-bar, App
    /// Intent, loopback MCP) — the person at the keyboard outranks a paired
    /// device, so an in-flight Brain-at-Home stream is cancelled. FALSE for a
    /// LAN-scoped ask (a paired device's own `ask_m1k3`): one remote caller
    /// must not preempt another's stream (2026-08-19 review fold). Single-flight
    /// holds either way — `admitRemoteTurn` folds `intelligenceAskInFlight` into
    /// busy, so no NEW remote stream starts while an ask runs.
    /// Who is asking, for what the answer may draw on. `.mcp` (every MCP path,
    /// loopback or LAN-scoped) answers on `mcpResponder`, which withholds Photo
    /// captions exactly as list/search/get do; `.local` (the Ask App Intent)
    /// keeps them — the person at the keyboard owns the photos.
    enum AskSurface {
        case local
        case mcp
    }

    /// `surface` has NO default on purpose: a new caller must say who is asking,
    /// so it can never keep Photos by omission (AskSurfaceCallSiteTests pins
    /// every call site by text as well).
    func intelligenceAsk(
        _ question: String,
        deadline: TimeInterval = MCPHostController.askDeadlineSeconds,
        preemptsRemoteStreams: Bool = true,
        surface: AskSurface
    ) async throws -> String {
        // The same gate the chat surface uses (not a bare isReady): while the
        // selected MLX brain downloads, the interim bridge fronts turns on Mini
        // — the responder below rides the runtime façade, so `.interim` serves
        // a real (Mini) answer instead of refusing visiting agents for the
        // whole cold start (~6 min on a torn-cache Big heal). Only `.blocked`
        // (nothing can serve) refuses.
        let gate = chatGate
        // Captured NOW, next to `gate`: the interim suffix names the brain that
        // was loading when the question was ASKED, not whatever's selected when
        // the (possibly minutes-long) generation returns (review fold).
        let interimBrainName = selectedBrain.displayName
        guard gate.canTakeTurn else {
            throw MCPVoiceError("M1K3 is still getting its brain ready — try again in a moment")
        }
        guard voiceLoop == nil, !chat.isResponding else {
            throw MCPVoiceError("M1K3 is in a conversation right now — try again shortly")
        }
        guard !intelligenceAskInFlight else {
            Self.askLog.notice("ask rejected: already answering")
            throw MCPVoiceError("M1K3 is already answering a question")
        }
        intelligenceAskInFlight = true
        defer { intelligenceAskInFlight = false }
        // A TRUE-local ask takes the provider — preempt any in-flight Brain at
        // Home remote stream first, exactly as AppEnvironment.send does (audit
        // finding 4). A LAN-originated ask does NOT (it IS a remote turn — see
        // the doc above).
        if preemptsRemoteStreams {
            brainServe?.preemptForLocalTurn()
            localAPI?.preemptForLocalTurn()
        }
        // Hoist members into locals before the Logger interpolation: the message is
        // an autoclosure, so a `self.` member there requires explicit self, which
        // swiftformat then strips → a build break (the documented logging landmine).
        let askChars = question.count
        let askBrain = selectedBrain.rawValue
        Self.askLog.notice("ask: \(askChars) chars, brain=\(askBrain, privacy: .public)")
        avatar.setActivity(.thinking)
        defer { avatar.resetToIdle() }

        // Capture Sendable values so the @Sendable timeout closure needn't touch self.
        let responder: any RAGResponding = switch surface {
        case .local: intelligenceResponder
        case .mcp: mcpResponder
        }
        let tripwire = CanaryGuard.fromLocalConfig()
        do {
            let answer = try await withTimeout(seconds: deadline) {
                try await HeadlessAsk.answer(
                    question, using: responder, canary: tripwire,
                    onCanaryTrip: { count in
                        Self.securityLog.fault(
                            "canary tripwire fired in ask output: \(count, privacy: .public) honeypot(s) redacted"
                        )
                    }
                )
            }
            // Honest provenance on an interim (Mini-fronted) answer, pinned at
            // send time: the caller asked the selected brain and got Mini.
            // No brain wrote the fixed words for someone in danger, so none is named after them.
            guard gate == .interim, !CrisisReply.isOurs(answer) else { return answer }
            return answer
                + "\n\n(Mini answered this while \(interimBrainName) finishes loading.)"
        } catch is TimeoutError {
            // Backstop hit — a genuinely hung generation, not a slow answer
            // (those ride the job path): cancel, release the lock (defer),
            // tell the caller honestly rather than hang.
            let deadlineSeconds = Int(deadline)
            Self.askLog.error("ask hit the runaway backstop after \(deadlineSeconds)s")
            throw MCPVoiceError(
                "M1K3's answer ran past the \(deadlineSeconds)s backstop and was "
                    + "stopped — that usually means something hung. Try a more specific question, or ask again."
            )
        }
    }

    // MARK: - Speak

    /// Speak text aloud — the core behind the MCP `speak` tool and the Speak App
    /// Intent. `wait: false` fires and returns immediately; `wait: true` awaits
    /// FULL playback (the MCP tool layer bounds that wait — the server handles
    /// requests concurrently, so a blocking speak no longer starves status
    /// polls; the stale "serial server" rationale was corrected 2026-08-19).
    /// Deliberately no readiness guard (unlike `intelligenceAsk`): TTS is
    /// model-independent — it needs only the speech pipeline, which is always
    /// available.
    func intelligenceSpeak(text: String, emotion: String?, wait: Bool, narrator: Narrator = .m1k3) async throws {
        // A live VOICE conversation refuses everyone: nothing speaks over the mic.
        guard voiceLoop == nil else {
            throw MCPVoiceError("M1K3 is in a conversation right now — try again shortly")
        }
        guard case .visitor = narrator else {
            // M1K3's own speech (the Speak App Intent, or any other direct
            // caller): unchanged — newer-wins, same as before #283, and still
            // refused while a typed answer is in flight.
            guard !chat.isResponding else {
                throw MCPVoiceError("M1K3 is in a conversation right now — try again shortly")
            }
            if let emotion {
                avatar.setEmotion(AvatarEmotion.from(emotion))
            }
            let mood = VoiceMood(emotion)
            if wait {
                let stallsBefore = speech.playbackStallCount
                await speak(text, narrator: narrator, mood: mood)
                try throwIfSpeechStalled(since: stallsBefore)
            } else {
                Task { @MainActor in await self.speak(text, narrator: narrator, mood: mood) }
            }
            return
        }
        // A visiting MCP client: queue behind whatever's already in flight
        // instead of cutting it (#283) — a typed answer and its auto-speak
        // included: the queue's busy gate (`isVoiceBusy`) waits them out, so
        // the mid-answer arrival the queue exists for is admitted, not
        // refused (review 3 on #287). Admission (the bounded-cap refusal)
        // is unconditional — thrown before the wait/no-wait branch inside the
        // queue — so a busy queue reports itself the same way regardless of
        // `wait`, mirroring the voice-conversation guard above.
        let request = VisitorSpeechQueue.SpeechRequest(text: text, emotion: emotion, narrator: narrator)
        let stallsBefore = speech.playbackStallCount
        do {
            try await visitorSpeechQueue.enqueue(request, wait: wait)
            if wait { try throwIfSpeechStalled(since: stallsBefore) }
        } catch let error as VisitorSpeechQueue.Full {
            throw MCPVoiceError(
                "M1K3 is mid-sentence for another visitor — \(error.queued) queued; try again in a moment"
            )
        } catch is VisitorSpeechQueue.Cancelled {
            throw MCPVoiceError("Speech was stopped before this line was spoken.")
        }
    }

    /// A waited `speak` must not report success for a line that never played (the
    /// engine's playback deadline tripped, or a route change cut it off — 2026-10-02,
    /// a "Spoken." line over 14.7 s of captured silence). The stall test itself
    /// lives in M1K3Voice (`stalled(since:)`), where `swift test` covers it.
    private func throwIfSpeechStalled(since stallsBefore: Int) throws {
        guard speech.stalled(since: stallsBefore) else { return }
        throw MCPVoiceError(
            "The line was not spoken — the audio output stalled and was reset. Try again."
        )
    }

    /// The `visitorSpeechQueue`'s `speakNow` — called from the queue actor once
    /// it's this request's turn, so the emotion + the HUD stamp (inside `speak`)
    /// both land at the moment the utterance actually STARTS, not at enqueue
    /// time. MainActor so it can touch `avatar` directly; the queue only ever
    /// holds an `await self?.speakVisitorRequest(request)` call across the hop.
    func speakVisitorRequest(_ request: VisitorSpeechQueue.SpeechRequest) async {
        if let emotion = request.emotion {
            avatar.setEmotion(AvatarEmotion.from(emotion))
        }
        await speak(request.text, narrator: request.narrator, mood: VoiceMood(request.emotion))
    }

    // MARK: - Remember

    /// Persist a fact to memory — the core behind the MCP `remember` tool and the
    /// Remember App Intent: KnowledgeStore (`.memory`) ingest + best-effort
    /// dual-write into the temporal memory graph. `provenance` tags the graph
    /// fact's source (`mcp:remember` / `intent:remember`); `kind` is the caller's
    /// classification for the graph node (defaults `.note` — the App Intent
    /// doesn't classify yet). Returns a human confirmation. Dedup-safe:
    /// remembering identical text collapses to one row.
    func intelligenceRemember(
        title: String, text: String, provenance: String, kind: MemoryKind = .note
    ) async throws -> String {
        let result = try await ingester.ingest(
            title: title,
            text: text,
            sourceRef: MemoryDistillationCoordinator.factSourceRef(text),
            kind: .memory,
            source: .user
        )
        refreshCounts()
        // A genuinely-new memory earns the save earcon, companion pocketing beat,
        // and graph entry; visitor writes stay caption-free (#721). A dedup retry
        // stays silent and skips the (additive, best-effort) dual-write.
        if !result.wasDeduped {
            avatar.noteMemoryPocketed(provenance: provenance, title: title)
            await dualWriteRememberedFact(title: title, text: text, provenance: provenance, kind: kind)
        }
        let dedup = result.wasDeduped ? " (already remembered)" : ""
        return "Remembered “\(title)”\(dedup)."
    }

    /// Best-effort write of a remembered fact into the temporal memory graph.
    /// Embeds via the SAME embedder the recall tools query with (shared space).
    /// Swallows every error — never a gate on the proven KnowledgeStore remember.
    /// The graph node keeps the caller's TITLE (B5 layer 3, graph lane): the
    /// vector embeds `embeddingText` (title-composed), so keyword queries can
    /// find long facts the way the corpus twin already allows.
    private func dualWriteRememberedFact(title: String, text: String, provenance: String, kind: MemoryKind) async {
        guard let memoryStore else { return }
        do {
            let fact = Memory(kind: kind, text: text, title: title, source: provenance)
            let vector = try await embedder.embed(fact.embeddingText)
            try memoryStore.rememberConnected(fact, embedding: vector)
        } catch {
            // "error", not "skipped" — a MemoryGraphPartialWriteError means the
            // node WAS written and only edges were lost; the error text says so.
            Self.memoryLog.error(
                "memory-graph dual-write error (corpus write stands): \(error.localizedDescription, privacy: .public)"
            )
        }
    }

    // MARK: - Search Knowledge

    /// Search the local RAG corpus — the core behind the SearchKnowledge App
    /// Intent. Uses the same GroundedSearch the MCP `search_knowledge` and the
    /// implicit grounding both run through (public, in M1K3Knowledge).
    func intelligenceSearchKnowledge(_ query: String) async throws -> String {
        let hits = try await GroundedSearch.run(
            store: store, embedder: embedder, query: query, limit: 5
        )
        guard !hits.isEmpty else {
            return String(
                localized: "Nothing relevant in M1K3's knowledge for \"\(query)\".",
                comment: "Siri/Shortcuts reply when a knowledge search finds nothing. The argument is the user's query."
            )
        }
        return hits.enumerated().map { index, hit -> String in
            let heading = hit.heading.map { " \u{00A7}\($0)" } ?? ""
            return "\(index + 1). [\(hit.itemTitle)\(heading)] (\(hit.kind.rawValue))\n\(hit.content)"
        }.joined(separator: "\n\n")
    }

    // MARK: - Recall Memory

    /// Recall matching facts from the temporal memory graph — the core behind
    /// the RecallMemory App Intent. Delegates to the same handler the MCP
    /// `recall_memory` tool uses.
    func intelligenceRecallMemory(_ query: String) async throws -> String {
        guard let memoryStore else {
            return String(
                localized: "M1K3's memory isn't available right now.",
                comment: "Siri/Shortcuts reply when the memory graph is not open."
            )
        }
        let vector = try await embedder.embed(query)
        let hits = try memoryStore.recall(query: query, queryVector: vector)
        guard !hits.isEmpty else {
            return String(
                localized: "Nothing in M1K3's memory matches \"\(query)\".",
                comment: "Siri/Shortcuts reply when a memory recall finds nothing. The argument is the user's query."
            )
        }
        return hits.enumerated().map { index, hit -> String in
            let kind = hit.memory.kind.rawValue
            let heading = hit.memory.title ?? hit.memory.text
            return "\(index + 1). [\(kind)] \(heading)\n\(hit.memory.text)"
        }.joined(separator: "\n\n")
    }

    // MARK: - List Todos

    /// List open todos — the core behind the ListTodos App Intent.
    func intelligenceListTodos() async throws -> String {
        guard let todoStore else {
            return Self.todoListUnavailable
        }
        let todos = try todoStore.list(states: [.open])
        guard !todos.isEmpty else {
            return String(localized: "No open todos.", comment: "Siri/Shortcuts reply when the todo list is empty.")
        }
        return todos.enumerated().map { index, todo -> String in
            guard let due = todo.due else { return "\(index + 1). \(todo.title)" }
            let dueDate = Self.todoDateFormatter.string(from: due)
            return String(
                localized: "\(String(index + 1)). \(todo.title) (due \(dueDate))",
                comment: "One line of a Siri/Shortcuts todo list: number, todo title, due date."
            )
        }.joined(separator: "\n")
    }

    private static var todoListUnavailable: String {
        String(
            localized: "M1K3's todo list isn't available right now.",
            comment: "Siri/Shortcuts reply when the todo store is not open."
        )
    }

    private static let todoDateFormatter: DateFormatter = {
        let f = DateFormatter()
        f.dateStyle = .medium
        f.timeStyle = .none
        return f
    }()

    // MARK: - Propose Todo

    /// Add a new todo item — the core behind the ProposeTodo App Intent.
    /// Since the user is asking directly (via Siri/Shortcuts), the item goes
    /// straight to `.open` (not the pending inbox the MCP propose_todo uses).
    /// Bumps todosRevision and refreshes the grounding block so the Todos UI
    /// and the next chat turn both see the new item.
    func intelligenceProposeTodo(title: String, note: String?) async throws -> String {
        guard let todoStore else {
            return Self.todoListUnavailable
        }
        let todo = Todo(title: title, note: note, source: .user, state: .open)
        try todoStore.add(todo)
        await refreshTodoGrounding()
        todosRevision += 1
        return String(
            localized: "Added \"\(title)\" to the todo list.",
            comment: "Siri/Shortcuts confirmation after adding a todo. The argument is the todo's title."
        )
    }

    // MARK: - Voice Mode

    /// Request voice mode — the core behind the OpenVoiceMode App Intent.
    /// Brings the app forward and enters voice mode.
    func requestVoiceMode() {
        enterVoiceMode()
    }
}

// DistilledFactGraphAdapter moved to the M1K3MemoryChatBridge package target
// (2026-07-07) so the iOS/visionOS shell reuses the same Chat→graph dual-write.
