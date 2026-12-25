//
//  AppEnvironment+Heartbeat.swift
//  M1K3
//
//  The heartbeat engine: a coarse check loop that, every ~2h (pure
//  HeartbeatSchedulePolicy decision), gathers the Tier-A context the app
//  already holds — device snapshot, memories learned since the last pulse,
//  conversations touched, visiting-agent calls (only when the Agent Log
//  toggle is already on), a fun fact from the corpus — composes the
//  deterministic digest (the #102 guard: facts come from code, never from
//  the model), and asks the RESIDENT MLX brain to retell it as a short
//  narrative of the day (Kev's call: the best model the thermals allow —
//  never Mini/AFM). NarrativeGuard vets the retelling; on any failure the
//  digest IS the pulse.
//
//  Concurrency stance: the render goes through the ONE shared swappableMLX
//  instance, so a concurrent MCP ask serializes on the model container
//  rather than starting a second decode loop; chat/voice/delegation busy
//  states skip the pulse outright (policy gate), and modelLoad.isActive
//  covers downloads/warms. Store reads/writes run off the main actor
//  (the ConstellationWindow rule: no main-thread IO).
//
//  Privacy stance: pulses never enter the chat transcript (so
//  MemoryDistillation can never mint permanent facts from them), the store
//  is capped + backup-excluded + diagnostics-excluded, and the log carries
//  reasons and counts only — never pulse content.
//
//  Signed: Kev + claude-fable-5, 2026-08-06, Confidence 0.8 (engine logic
//  compiles + policy/composer/guard/store are unit-pinned; the live loop,
//  the render quality on Big/Lil, and the battery gate's feel are named
//  verify-owed — ⌘R with the toggle on, and gemma is prompt-fragile so the
//  narrative wants an A/B look before the toggle defaults on).
//  Prior: none (new file).
//  Review: Kev + claude-fable-5, 2026-08-30, Confidence 0.85 — the addendum
//  fixes wired: the render is gated on hasActivity (no news → no decode, the
//  digest ships), the guard's evidence set is the day's DIGESTS, and the
//  last three pulses cross the midnight boundary as anti-repetition
//  material for prompt and guard. The reworded pulse is ⌘R/A-B verify-owed
//  as a set — swift test proves the strings, not that a pulse reads well.
//
//  Review: Kev + claude-fable-5.1, 2026-09-07, Confidence 0.85 — Todos v1: the todo list rides the pulse:
//  gathered off-main as ambient TodoActivity, `mayProposeTodo` (toggle + ProposalCeiling) lets the prompt end
//  with one TODO line, extracted BEFORE NarrativeGuard and filed PENDING via proposeTodoFromResident; the
//  record tail moved to `recordPulse` + `RenderedPulse` (the tick was already over the advisory 100-line bar).
//  Review: Kev + claude-fable-5.1, 2026-09-18 — pulse-authored chips, behind `heartbeat.authorChips` (OFF; no Settings row until the prompt
//  line is measured). With the flag on: the prompt asks, PulseAskLine lifts the ASK lines AFTER the TODO line, `admitAll` holds them
//  to the guard's own evidence (digest + earlier DIGESTS), a rejected narrative drops them, and one `.notice` line per render
//  (`chips: written=N admitted=M`) is the measuring instrument. Flag off = the old path, line for line. Builds; live renders owed.
//  Confidence 0.8.
//  Review: Kev + claude-fable-5.1, 2026-09-18 (3) — PR #382 review fold: the tail parsers run ASK-first, then TODO (PulseAskLine is order-independent with the
//  TODO: line). The composition is pinned in PulseTailTests. Flag off = the old path, line for line. Confidence 0.85.
//  Review: Kev + claude-fable-5.1, 2026-09-18 (4) — PR #382 second-pass fold: the tail's order is no longer re-derived here: this calls `PulseTail.lift`, handing it
//  `TodoProposalLine.extract`. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-11 — the pulse generation runs `withThinking(false)` and the output passes
//  `ReasoningSplit` before `FollowUpSplit` (a thinking-on build stored "<think>…"). Confidence 0.8.
//  Review: Kev + claude-opus-5.6, 2026-12-25 — the note's manner comes from the chosen persona pack. Confidence 0.85.

import AppKit
import Foundation
import M1K3AgentTools
import M1K3Heartbeat
import M1K3Inference
import M1K3LogCore
import M1K3Todos

extension AppEnvironment {
    private static let heartbeatLog = M1K3Log.logger(.heartbeat)

    var heartbeatEnabled: Bool {
        UserDefaults.standard.bool(forKey: Self.heartbeatEnabledKey)
    }

    /// Pulse-authored chips (2026-09-18) — the pulse's second write. OFF unless
    /// switched on: asking for them changes the heartbeat PROMPT, and that is
    /// measured on real renders before it is anyone's default (no Settings row
    /// yet, by design). `defaults write app.m1k3 heartbeat.authorChips -bool YES`
    /// reaches the unsandboxed dev build; `-heartbeat.authorChips YES` as a launch
    /// argument reaches any build (`bool(forKey:)` reads the NSString "YES" true).
    nonisolated static let heartbeatAuthorChipsKey = "heartbeat.authorChips"

    nonisolated static func heartbeatAuthorsChips() -> Bool {
        UserDefaults.standard.bool(forKey: heartbeatAuthorChipsKey)
    }

    func setHeartbeatEnabled(_ enabled: Bool) {
        UserDefaults.standard.set(enabled, forKey: Self.heartbeatEnabledKey)
        Self.heartbeatLog.notice("heartbeat \(enabled ? "enabled" : "disabled", privacy: .public)")
    }

    /// Start the coarse check loop. Ten-minute ticks: cheap (a policy read),
    /// and the first tick lands ~10 min after launch so a pulse never
    /// competes with startup warm-up. A no-op while the toggle is off.
    func startHeartbeatLoop() {
        guard heartbeatTask == nil else { return }
        heartbeatTask = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(600))
                guard !Task.isCancelled else { break }
                await self?.heartbeatTickIfDue()
            }
        }
    }

    func heartbeatTickIfDue() async {
        guard heartbeatEnabled, let pulseStore = heartbeatStore, !heartbeatPulseInFlight else { return }
        let now = Date()
        let lastPulse = await Task.detached(priority: .utility) { try? pulseStore.latestDate() }.value

        let busy = chat.isResponding || voiceLoop != nil || deepDelegationTaskLabel != nil
            || modelLoad.isActive
        let decision = HeartbeatSchedulePolicy().decide(
            now: now,
            hour: Calendar.current.component(.hour, from: now),
            lastPulse: lastPulse,
            isBusy: busy,
            backgroundAllowed: Self.backgroundWorkAllowed()
        )
        guard case .fire = decision else {
            if case let .skip(reason) = decision, reason != .tooSoon {
                Self.heartbeatLog.notice("pulse skipped: \(reason.rawValue, privacy: .public)")
                // Surface the hold (tooSoon is not a hold — the pulse is
                // fresh) so the surfaces can explain a stale pulse honestly.
                if let held = HeartbeatHoldReason(skip: reason) {
                    heartbeatLastHold = HeartbeatHold(reason: held, at: now)
                }
            }
            return
        }

        heartbeatPulseInFlight = true
        defer { heartbeatPulseInFlight = false }

        let startOfDay = Calendar.current.startOfDay(for: now)
        let since = lastPulse ?? startOfDay

        // Cheap main-actor reads first.
        let chatTitles = chat.conversationSummaries()
            .filter { $0.updatedAt >= since }
            .compactMap(\.title)
        let brainStatus = HeartbeatContext.BrainStatus(
            residentTierName: selectedBrain.displayName,
            residentTierDescriptor: selectedBrain.heartbeatDescriptor,
            downloadingModelName: nil // busy gate: a pulse never fires mid-download
        )

        // Heavy store reads off the main actor (no main-thread IO).
        let memoryStore = memoryStore
        let conversationLog = conversationLog
        let knowledgeStore = store
        let mcpLogOn = UserDefaults.standard.bool(forKey: Self.conversationLogEnabledKey)
        let todoStore = todoStore
        let gathered = await Task.detached(priority: .utility) {
            () -> GatheredPulse in
            let system = LiveSystemStatusProvider()
            let battery = system.batterySnapshot()
            let disk = try? system.diskSnapshot()
            let thermal: ThermalBand = switch ProcessInfo.processInfo.thermalState {
            case .nominal: .nominal
            case .fair: .fair
            case .serious: .serious
            case .critical: .critical
            @unknown default: .serious
            }
            let device = HeartbeatContext.Device(
                batteryPercent: battery?.percentage,
                isCharging: battery?.isCharging,
                diskFreeGB: disk.map { Double($0.availableBytes) / 1_000_000_000 },
                diskTotalGB: disk.map { Double($0.totalBytes) / 1_000_000_000 },
                uptimeHours: system.uptime() / 3600,
                thermal: thermal,
                lowPowerMode: ProcessInfo.processInfo.isLowPowerModeEnabled
            )

            let newMemories = (try? memoryStore?.memoriesCreated(since: since)) ?? []
            let memory: HeartbeatContext.MemoryActivity? = newMemories.isEmpty
                ? nil
                : .init(
                    newFactTitles: newMemories.map { $0.title ?? HeartbeatComposer.excerpt($0.text, maxLength: 60) },
                    supersededCount: 0 // needs a superseded_at column — logged follow-up
                )

            var mcp: HeartbeatContext.MCPActivity?
            if mcpLogOn, let activity = try? conversationLog?.activity(since: since), activity.callCount > 0 {
                mcp = .init(
                    callCount: activity.callCount,
                    topTools: activity.toolNames,
                    clientNames: activity.clientNames
                )
            }

            var fact: HeartbeatContext.FunFact?
            let today = (try? pulseStore.since(startOfDay)) ?? []
            if let items = try? knowledgeStore.allItems(limit: 200), !items.isEmpty {
                let dayOfYear = Calendar.current.ordinality(of: .day, in: .year, for: now) ?? 0
                let pick = items[(dayOfYear + today.count) % items.count]
                if let chunk = try? knowledgeStore.chunks(forItem: pick.id).first {
                    fact = .init(text: HeartbeatComposer.excerpt(chunk.content), sourceTitle: pick.title)
                }
            }

            // displayText (the narratives) feeds the day-arc PROMPT; the
            // guard's evidence set is the code-composed DIGESTS only —
            // an earlier narrative as evidence launders its own fabrications
            // into every later pulse (fix 6, 2026-08-30 addendum).
            // recentPulses crosses the midnight boundary (fix 5): on a quiet
            // day the day window is empty by construction, and the repetition
            // lived exactly across days.
            let recentAcrossDays = (try? pulseStore.recent(limit: 3)) ?? []

            // The list as it stands — ambient, never news (a list that hasn't
            // changed must not wake the model). Overdue = open AND past due.
            var todos: HeartbeatContext.TodoActivity?
            if let open = try? todoStore?.list(states: [.open]), !open.isEmpty {
                todos = .init(
                    openCount: open.count,
                    overdueTitles: open.filter { $0.isOverdue(now: now) }.map(\.title)
                )
            }
            let pendingFromResident = (try? todoStore?.pendingCount(source: .resident)) ?? 0
            return GatheredPulse(
                device: device,
                memory: memory,
                mcp: mcp,
                fact: fact,
                todos: todos,
                pendingResidentProposals: pendingFromResident,
                earlierToday: today.map(\.displayText),
                earlierDigests: today.map(\.digest),
                recentPulses: recentAcrossDays.map(\.displayText),
                pulsesToday: today.count
            )
        }.value

        let context = HeartbeatContext(
            date: now,
            device: gathered.device,
            memory: gathered.memory,
            chat: chatTitles.isEmpty ? nil : .init(touchedConversationTitles: chatTitles),
            mcp: gathered.mcp,
            brain: brainStatus,
            funFact: gathered.fact,
            todos: gathered.todos,
            earlierPulsesToday: gathered.earlierToday
        )

        guard HeartbeatEmptyRule.shouldPulse(
            hasActivity: context.hasActivity,
            isFirstPulseToday: gathered.pulsesToday == 0
        ) else {
            Self.heartbeatLog.notice("pulse withheld: quiet window, not the day's first")
            heartbeatLastHold = HeartbeatHold(reason: .quietWindow, at: now)
            return
        }

        let digest = HeartbeatComposer.digest(from: context)
        // The resident's one write: with the toggle on and room under the
        // ceiling, the prompt may end with a TODO line (stripped before the
        // guard; filed PENDING below — the user still decides).
        let mayProposeTodo = todoStore != nil && Self.todoSuggestionsEnabled()
            && ProposalCeiling.mayPropose(pendingResidentCount: gathered.pendingResidentProposals)
        let rendered = await renderHeartbeatNarrative(
            digest: digest,
            hasActivity: context.hasActivity,
            earlierToday: gathered.earlierToday,
            earlierDigests: gathered.earlierDigests,
            recentPulses: gathered.recentPulses,
            device: gathered.device,
            mayProposeTodo: mayProposeTodo,
            mayAuthorChips: Self.heartbeatAuthorsChips()
        )
        await recordPulse(rendered, digest: digest, context: context, store: pulseStore, at: now)
    }

    /// Store the pulse, file the resident's proposal (if the narrative
    /// carried one), then the ambient + notification side-effects.
    private func recordPulse(
        _ rendered: RenderedPulse, digest: String, context: HeartbeatContext,
        store pulseStore: HeartbeatStore, at now: Date
    ) async {
        let narrative = rendered.narrative
        let renderedBy = rendered.renderedBy
        let chips = rendered.chips
        // The proposal is filed BEFORE the pulse so the pulse's tag can tell
        // the truth: `todoProposed` ("Suggested") marks that a proposal
        // LANDED, not that the narrative merely carried a TODO line the
        // ceiling then refused (review fold). Its origin is back-filled with
        // the pulse's real row id below.
        var filedTodoID: UUID?
        if let title = rendered.proposedTitle {
            filedTodoID = await proposeTodoFromResident(title: title, origin: nil)
        }
        // Tags come from the composer, deterministically — the model never
        // sees or produces one (the #102 guard, extended verbatim); the
        // proposal tag is a fact the code observed about the store.
        var tags = HeartbeatComposer.tags(from: context, renderedBy: renderedBy)
        if filedTodoID != nil { tags.insert(.todoProposed) }
        let todoStore = todoStore
        await Task.detached(priority: .utility) {
            let pulseID = pulseStore.record(
                digest: digest, narrative: narrative, renderedBy: renderedBy, tags: tags,
                chips: chips, at: now
            )
            if let filedTodoID, let pulseID {
                try? todoStore?.setOrigin(id: filedTodoID, TodoOrigin(pulseId: pulseID))
            }
        }.value
        heartbeatRevision += 1
        heartbeatLastHold = nil
        Self.heartbeatLog.notice(
            "pulse recorded by \(renderedBy, privacy: .public) (activity: \(context.hasActivity, privacy: .public))"
        )
        // Drift the pulse through the ambient rain regardless of the notify
        // toggle — the heartbeat IS M1K3's ambient life, so it belongs behind
        // the avatar whether or not a banner also fires.
        noteAmbient(narrative ?? digest, source: .heartbeat)
        await maybeNotifyHeartbeatPulse(text: narrative ?? digest, appActive: NSApp.isActive)
    }

    /// Kev's model rule: the most capable teller the machine can afford right
    /// now — the resident MLX brain (Big or Lil) when it's loaded, cool, and
    /// not on a thin battery; otherwise the deterministic digest stands.
    /// Mini/AFM is deliberately NOT in this chain.
    private func renderHeartbeatNarrative(
        digest: String,
        hasActivity: Bool,
        earlierToday: [String],
        earlierDigests: [String],
        recentPulses: [String],
        device: HeartbeatContext.Device,
        mayProposeTodo: Bool = false,
        mayAuthorChips: Bool = false
    ) async -> RenderedPulse {
        // Don't ask the model when there is no news (fix 5): an ambience-only
        // digest gave it nothing to retell but thermals and uptime — the
        // pulse that read worst was also the one we were paying a decode for.
        guard hasActivity else {
            Self.heartbeatLog.notice("render skipped: no news — digest ships")
            return .digest
        }
        guard selectedBrain.mlxModelID != nil, modelLoad == .ready else {
            return .digest
        }
        guard HeartbeatRenderPolicy.shouldRender(
            batteryPercent: device.batteryPercent, isCharging: device.isCharging
        ) else {
            Self.heartbeatLog.notice("render skipped: battery floor")
            return .digest
        }
        // Re-sample busy at the last moment (#103 review): the tick's gate
        // ran before the off-main gather, and a chat/voice turn started in
        // that window deserves the slot — the digest ships instead.
        if chat.isResponding || voiceLoop != nil || deepDelegationTaskLabel != nil {
            Self.heartbeatLog.notice("render skipped: machine became busy mid-pulse")
            return .digest
        }
        let prompt = HeartbeatPrompt.render(
            digest: digest, earlierToday: earlierToday, recentPulses: recentPulses,
            mayProposeTodo: mayProposeTodo, mayAuthorChips: mayAuthorChips,
            manner: M1K3Persona.pack.noteManner
        )
        // Marked background like the titler and the distiller (2026-08-12): nobody
        // is waiting on a pulse. Unmarked, it was the one background generate that
        // could TAKE a persona-prefix slot — and its bare-persona key is a third
        // palette against a two-slot cache, so a 2am pulse could evict the prefix
        // the morning's first chat turn wanted. Priority is a rule, capacity is a
        // heuristic (see InferenceIntent).
        // Provider hoisted to a local: the closure crosses into nonisolated
        // `backgroundUtility`, and capturing `self`'s MainActor state there is a
        // Swift 6 sending violation. The siblings (ConversationTitler,
        // MemoryDistiller) don't hit it only because they aren't MainActor types.
        // ...and declared @Sendable explicitly: both captures are Sendable
        // (SwappableInferenceProvider is a Sendable final class, prompt is a
        // String), but an inline closure written inside a MainActor method is
        // inferred MainActor-isolated, which is what the compiler refuses to send.
        let provider = swappableMLX
        let render: @Sendable () async throws -> String = {
            try await provider.generate(prompt: prompt)
        }
        // Never thinks (2026-10-11): outside a turn the thinking-on build thought to the 4,096
        // cap and could store a "<think>…" note. Hoisted and @Sendable for the same reason as
        // `render`: an inline closure here is MainActor-inferred and refused across the hop.
        let quiet: @Sendable () async throws -> String = {
            try await InferenceIntent.withThinking(false) {
                try await InferenceIntent.backgroundUtility(render)
            }
        }
        guard let generated = try? await quiet() else {
            Self.heartbeatLog.notice("render failed: generate error — digest ships")
            return .digest
        }
        // The models emit their trained FOLLOWUPS trailer even here (the #100
        // bug class, re-observed on the FIRST live pulse) — strip it before
        // the guard sees the text.
        // Two control lines may trail the note — `ASK:` and `TODO:` — and both come
        // off BEFORE the guard (they would count against length and could carry a
        // digit). The ORDER is load-bearing and was silently wrong once, so it lives
        // in tested code this calls (PulseTail), not in lines re-derived here. With
        // chips not asked for, that is the old TODO-only path, line for line.
        let raw = ReasoningSplit.split(generated).answer
        let lifted = PulseTail.lift(
            FollowUpSplit.split(raw).answer.trimmingCharacters(in: .whitespacesAndNewlines),
            mayAuthorChips: mayAuthorChips, todo: TodoProposalLine.extract
        )
        let cleaned = lifted.narrative
        // Without permission the TODO title is dropped on the floor — an unasked
        // proposal never reaches the inbox.
        let proposedTitle = mayProposeTodo ? lifted.todoTitle : nil
        // Held to the guard's own evidence — the digest plus the day's earlier
        // DIGESTS, never a narrative. A chip is sent as the user's words.
        let chips = PulseAskLine.admitAll(lifted.asks, digest: digest, earlierDigests: earlierDigests)
        // The guard's evidence is the day's earlier DIGESTS, not the
        // narratives the prompt shows: a faithful thread of a code-composed
        // number still passes (pulse 2's live rejection), but a digit a
        // model fabricated earlier today stays invented (fix 6, 2026-08-30).
        let verdict = NarrativeGuard.verdict(
            narrative: cleaned, digest: digest, earlierDigests: earlierDigests,
            recentPulses: recentPulses
        )
        // The measuring instrument for the ASK prompt line (.notice, so it persists):
        // what the model WROTE, what the guard ADMITTED, and what was STORED — logged
        // after the verdict, because a rejected narrative stores none (local review
        // fold: logged earlier, a rejection read as a success).
        let chipsWritten = lifted.asks.count
        let chipsAdmitted = chips.count
        guard verdict == .pass else {
            if mayAuthorChips {
                Self.heartbeatLog.notice("chips: written=\(chipsWritten) admitted=\(chipsAdmitted) stored=0 (narrative rejected)")
            }
            Self.heartbeatLog.notice(
                "render rejected by NarrativeGuard (\(verdict.rawValue, privacy: .public)) — digest ships"
            )
            // A model that wrote ONLY the TODO line leaves empty prose — the
            // digest ships, but a permitted, well-formed title still reaches
            // the inbox (review fold). Any other rejection (invented digit,
            // repeated opener…) discredits the title too.
            return RenderedPulse(
                narrative: nil, renderedBy: "digest", proposedTitle: verdict == .empty ? proposedTitle : nil
            )
        }
        if mayAuthorChips {
            Self.heartbeatLog.notice("chips: written=\(chipsWritten) admitted=\(chipsAdmitted) stored=\(chipsAdmitted)")
        }
        // Chips ride only a narrative that PASSED: a rejection (invented digit,
        // repeated opener…) discredits what the same generation wrote beside it.
        return RenderedPulse(
            narrative: cleaned, renderedBy: selectedBrain.displayName, proposedTitle: proposedTitle, chips: chips
        )
    }
}

/// What the render settled on: the narrative (nil = the digest ships), the
/// teller, and — with permission — the TODO title the narrative ended with.
private struct RenderedPulse {
    var narrative: String?
    var renderedBy: String
    var proposedTitle: String?
    /// The admitted "ask me" chips — empty unless asked for and the narrative passed.
    var chips: [String] = []

    static let digest = RenderedPulse(narrative: nil, renderedBy: "digest", proposedTitle: nil)
}

/// The off-main gather's payload — a named shape instead of the seven-member
/// tuple SwiftLint rightly flagged. Everything here crosses back from the
/// detached utility task, so it stays Sendable value data.
private struct GatheredPulse {
    var device: HeartbeatContext.Device
    var memory: HeartbeatContext.MemoryActivity?
    var mcp: HeartbeatContext.MCPActivity?
    var fact: HeartbeatContext.FunFact?
    var todos: HeartbeatContext.TodoActivity?
    /// How many of the resident's proposals sit unanswered — the ceiling's input.
    var pendingResidentProposals: Int
    /// The day's earlier pulse NARRATIVES (displayText) — the arc the prompt
    /// continues.
    var earlierToday: [String]
    /// The day's earlier DIGESTS — the guard's evidence set (fix 6).
    var earlierDigests: [String]
    /// The last few pulses ACROSS the midnight boundary — anti-repetition
    /// material for the prompt's openers rule and the guard's opener check.
    var recentPulses: [String]
    var pulsesToday: Int
}
