//
//  AppEnvironment.swift
//  M1K3App
//
//  The composition root: wires the pure package brain into one object the SwiftUI
//  views observe. Everything here is a thin assembly of types that are already
//  tested in the package — no business logic lives in the app target.
//
//  Sandbox note: the KnowledgeStore is opened under Application Support, which the
//  App Sandbox redirects into the app container. This is the path the unit tests
//  (in-memory) can't exercise, so it's pinned explicitly here.
//
//  Signed: Kev + claude-opus-4-8, 2026-06-06, Confidence 0.8, Prior: Unknown
//
//  Review: Kev + claude-opus-4-8, 2026-06-06, Confidence 0.8 — selecting MLX
//  Gemma now preloads the weights (`preloadGemma`) and folds download progress
//  into the observable `modelLoad: ModelLoadState`, mirroring the existing
//  embeddings-switch pattern; the embedder switch routes its own download % into
//  `embeddingStatus`. Fixed the "Gemma 4" runtime labels (Gemma 3 is current).
//  Review: Kev + claude-fable-5, 2026-06-11 — speech wiring moved to
//  wireSpeechCallbacks() (+ word-timing → SpeechHighlight); voiceLoop stored
//  property + speechDidEnd routing; voice-mode Auto→fast thinking override;
//  stale voiceMode.active cleared at launch. Confidence 0.8.
//  Review: Kev + claude-fable-5.1, 2026-09-06 — launch restore eases a persisted Mini via
//  `easedToOfferedMini(afm:)` before the memory floor (pocket on a blocked Mac, and back).
//  Confidence now 0.8.
//  Review: Kev + claude-opus-4-8, 2026-06-17, Confidence 0.85 — added the shared
//  intelligence surface's stored state: `intelligenceResponder` (one lazy,
//  brain-switch-tracking RAGResponder) + `intelligenceAskInFlight` (one
//  single-flight lock), both shared by the MCP `ask_m1k3` tool AND the new Ask App
//  Intent (logic in AppEnvironment+Intelligence.swift). Additive; existing wiring
//  unchanged.
//  Review: Kev + claude-fable-5.1, 2026-09-06 (3) — the launch restore runs `BrainRestoreConsent` (#237): an eased
//  Mini → pocket that would download is OFFERED (`pendingBrainDownloadOffer`, accepted via selectBrain), never
//  started; the app sits on the persisted Mini meanwhile. Confidence now 0.85 (gate UI unverified by launch).
//  Review: Kev + claude-fable-5.1, 2026-09-07, Confidence 0.85 — Todos v1: `todoStore` (todos.sqlite, backup-
//  excluded, best-effort open beside the heartbeat store), `todosRevision`, and the launch-time OPEN TODOS
//  snapshot warm.
//  Review: Kev + claude-fable-5.1, 2026-09-07 — screengrab seed hooks: the hero conversation lands BEFORE the ChatSession's
//  resume-most-recent read; memories + documents seed as a launch task (AppEnvironment+Screengrab).
//  Review: Kev + claude-fable-5.1, 2026-09-08 — the transcription router takes the harness's open mic on voice plates
//  (no TCC sheet in the frame; the loop holds `.listening`).
//  Review: Kev + claude-fable-5.1, 2026-09-08 — `stopResponding()` — the Send button's Stop face: cuts the
//  ChatSession turn AND auto-speak (a stopped answer must not keep talking); a stopped answer surfaces no
//  code artifact and earns no finished-ping. Confidence now 0.85.
//  Review: Kev + claude-fable-5.1, 2026-09-08 — `.answerLanded` earcon on a finished turn (gate-muted mid-speech;
//  silent for a stopped one). Confidence now 0.8.
//  Review: Kev + claude-fable-5.1, 2026-09-09 — earcon volume 0.4 → 0.3 on Kev's first listen through the real
//  pipeline ("tiny bit too loud"). Confidence now 0.8.
//  Review: Kev + claude-fable-5.1, 2026-09-10 — #200: the M1K3 Voice prepare is a held, generation-stamped task
//  (the iOS shape from #199); picking Built-in mid-download cancels it, so a finished download can no longer
//  swap the tier back. Launch restore reads `VoiceTierRestore` (one rule, two shells). Confidence now 0.8.
//  Review: Kev + claude-fable-5.1, 2026-09-10 — `recentActivityHook`: late-bound like delegate_deep's; the live
//  reader is installed after the stores exist; the warm passes NullActivityReading (+RecentActivity).
//  Review: Kev + claude-fable-5.1, 2026-09-11 — `visitorSpeechQueue` (#283): a second MCP client's `speak`
//  now queues behind whichever utterance is in flight instead of cutting it (AppEnvironment+Intelligence.swift
//  routes narrator:.visitor calls through it; `stopSpeaking()` clears it first). Confidence now 0.8.
//  Review: Kev + claude-fable-5.1, 2026-09-11 (review 2 fold) — the queue's busy signal is `isVoiceBusy()`
//  (playing OR voice loop OR a chat turn answering), not `speech.isSpeaking()` alone: a queued visitor
//  line waits out M1K3's own answer instead of starting under it. Verify-by-launch: queue a line, send a
//  chat message, hear the order.
//  Review: Kev + claude-opus-5, 2026-09-14, Confidence 0.8 — Mini's launch and fronting warms go through
//  `prewarmMini()`: the prewarm now processes the ReAct head over the interactive palette too (off with
//  `-afm.prefixPrewarm NO`). Timing measured on the installed Release build — see the PR.
//  Review: Kev + claude-fable-5.1, 2026-09-15 — the App Store rating ledger (ReviewPromptLedger) rides the after-answer beat; ContentView consumes it.
//  Review: Kev + claude-fable-5.1, 2026-09-15 (2) — voice turns count too (AppEnvironment+VoiceMode); a stopped answer is not a win (local review fold).
//  Review: Kev + claude-fable-5.1, 2026-09-18, Confidence 0.9 — mechanical rename only: `MLXGemmaProvider` → `MLXBrainProvider` (it runs Qwen3, LFM2.5 and Gemma alike), `RuntimeOption.mlxGemma` → `.mlx` (raw value unchanged, never persisted), the local `gemma` → `mlxBrain`. No behaviour change.
//  Review: Kev + claude-opus-5.5, 2026-09-23, Confidence 0.85 — call recording's far end is a Core Audio process tap now (System Audio Recording, never Screen Recording); the recorder comments + the mono-fallback status line follow.
//  Review: Kev + claude-opus-5-5, 2026-09-26, Confidence 0.8 — call summaries no longer carry the chat persona:
//  a neutral-instructions AFM session serves the quick tier and stands in for Mini on the deep tier (a second
//  RuntimeInferenceProvider over the same selection), with `PersonaLeakGuard.leaks` as the backstop. Mini had
//  recited its system prompt into 4 of 5 stored overviews (docs/evals/2026-09-26-calls-summary-mini.json).
//  Review: Kev + claude-opus-5-5, 2026-09-26 (2) — Lil/Big too: SummarizationPipeline runs every call under
//  `InferenceIntent.withInstructions(neutralInstructions)`, which MLX generate honours (no persona seed).
//  Confidence 0.8 (the MLX path is verify-by-launch).
//  Review: Kev + claude-opus-5-5, 2026-09-26 (3), Confidence 0.8 — the launch warm builds the plain
//  no-tools prefix too (three warms for three live keys; PersonaPrefixCache holds three).
//  Verify-by-launch: three `persona prefix warmed` lines on Lil.
//  Review: Kev + claude-opus-5-5, 2026-09-27, Confidence 0.85 — records the device's AFM window at launch
//  (AppleFoundationModelsProvider.recordDeviceContextWindow), whatever brain is selected.
//  Review: Kev + claude-opus-5-5, 2026-09-27 (2), Confidence 0.8 — `readiness` passes AFM's transient
//  not-ready as `backendSettling` ("Preparing Mini…", not "This Mac can't run the selected brain"), and
//  `availabilityRecheck` lets the gate re-read availability every 2 s while it's up. Verify-by-launch owed.
//  Review: Kev + claude-fable-5.1, 2026-09-29, Confidence 0.8 — model auditions: the launch slot and
//  `selectBrain` build through `makeMLXBrain(for:)` (AppEnvironment+Auditions), and the reselect no-op
//  compares where the brain was loaded FROM (`sourceKey`), since an audition can share the stock
//  model's name. A live audition load leaves a sentinel `.ready` clears. No audition chosen: unchanged.
//  Review: Kev + claude-opus-5-5, 2026-10-01 — a failed chat turn now sets the avatar's `.error` activity
//  (companion distress: Fear / fox Run) and settles to idle after `avatarDistressDuration` (3 s); it was
//  earcon-only, so Fear was unreachable. Confidence now 0.8 (the settle is verify-by-launch).
//  Review: Kev + claude-opus-5-5, 2026-10-07 — `calls()` loads through `loadReadable`: one undecodable
//  call no longer blanks the list (Kev's Calls header read 13 over "No calls yet"). What the list can't
//  show travels WITH the list (`CallsLoad.note`), so a cancelled older load can't leave a stale note;
//  the cause is a `.notice` breadcrumb with the error's type only, never a payload. Confidence 0.8 (the store half is TDD'd; the screen is verify-by-launch).
//  Review: Kev + claude-fable-5.1, 2026-10-09 — `photoMemory` (caption memory) + the delete-cascade wiring.
//  Review: Kev + claude-fable-5.1, 2026-10-10 (#544 fold) — `saveFirstRunName(rewriteProfile:)` applies the
//  pure `UserProfileText.rewritingName` (M1K3Inference) instead of an inline string edit.
//  Compile-checked; verify-by-launch owed. Fold: `mcpResponder`, the ask responder that withholds Photos.
//  Review: Kev + claude-fable-5.1, 2026-10-10 (one embedder: EmbeddingGemma 2) — the memory graph's floors follow the
//  live embedder (set after the embedder is built and on
//  every switchEmbeddings / rollback); the switch label names EmbeddingGemma 2. Fold (#547 review): the
//  graph's floors follow its VECTORS — the stored fingerprint at init, the live embedder's only once
//  reindexMemoryGraphIfNeeded has moved (or adopted) the graph into its space; the rollback path leaves
//  them alone (pass 2 caught the reset there pairing old-space vectors with the rolled-back embedder's bars).
//  Review: Kev + claude-opus-5.5, 2026-10-11 — 1.1 Settings restructure: `weightImportState` left with the Import weights UI;
//  the launch calls `retireAuditions()` (clear audition choices, delete the folder once) before the first brain is built.
//  Confidence 0.7 (verify-by-launch).
//  Review: Kev + claude-opus-5.5, 2026-10-11 — Settings > Brains & downloads (#downloads-manager): `downloadsLedger`, `kokoro` now internal,
//  switchEmbeddings feeds the ledger (progress + failure copy), WhisperKit's first download reports a real fraction,
//  voice / WhisperKit / brain-load failures go through DownloadFailureCopy, and selectBrain cancels the manager's fetch
//  of the same brain (single writer to the Hub folder). Confidence 0.7 (verify-by-launch).
//  Review: Kev + claude-opus-5.5, 2026-10-11 (pre-push review fold) — N2 `whisperModelRemoved()`; P3 `selectBuiltinVoiceAndSettle()`;
//  `selectBrain` refuses a tier a Remove is deleting (B3); stale WhisperKit-progress comment dropped. Confidence 0.7.
//  Review: Kev + claude-opus-5.5, 2026-10-11 — comment only: the thinking rain is unmounted; ambientNotes stays as the seam. Confidence 0.9.
//  Review: Kev + claude-opus-5.5, 2026-10-11 (pre-push review fold) — K1 `prepareM1K3Voice` refreshes the download facts when it
//  ends (success, failure or cancel) and says whether it began; K2 `downloadStatusStore` (tick-free statuses for the glass kit
//  card). Confidence 0.75.
//  Review: Kev + claude-opus-5.5, 2026-10-12 — `voiceFirstListenPending` (voice mode's chime stands in for the first tick).
//  Review: Kev + claude-fable-5.1, 2026-10-13 — Built-in speaks in the best installed system voice (#584):
//  `BestSystemVoice.pick` once at launch onto both Built-in paths (`builtinSpeech`, the Effectful renderer);
//  nil leaves the system default. Logged (.notice, identifier only). Confidence 0.8.
//  Review: Kev + claude-opus-5-5, 2026-10-17 — ChatSession gets `replayTurns` (#629): rolling distillation follows
//  the replay window in effect. Confidence 0.8.
//  Review: Kev + claude-opus-5-5, 2026-10-20 — swap speed. Kev on 1.1.1 (537): "Lil loading is sluggish — and hangs
//  at 0% until jumping to fully loaded." The persona warm is now owned (`PersonaWarmLedger` + one task, cancelled
//  by `selectBrain` and a dive's park) and `selectBrain` retires the outgoing MLX brain, so Big no longer prefills
//  two more palettes for two minutes beside Lil's load. `preloadGemma` starts at `.preparing` when the weights are
//  on disk (no frozen 0%) and is a no-op for a provider already ready or loading (three launch paths raced, and a
//  chat remount re-fronted Mini over a ready Lil). Pure halves pinned in M1K3InferenceTests; verify-by-launch owed.
//  Confidence 0.75.
//  Review: same day (Kev's steer) — the launch M1K3 Voice restore waits for an MLX brain to settle (capped 90 s), so
//  Kokoro's graph compile no longer lands on the brain load. Voice asked for in that window gets the system voice.
//  Confidence 0.75.
//  Review: Kev + claude-opus-5.5, 2026-10-26 (#696) — `energyLedger` beside `reviewLedger`; the generation-metrics
//  sink also prices each MLX generation at `selectedBrain`'s rate (the brain serving when the report lands; a report
//  racing a swap is billed to the new tier). Mini never reports. Verify-by-launch owed. Confidence 0.8.
//  Review: Kev + claude-opus-5.5, 2026-10-26 (#696 pre-push review fold) — corrects the line above: `selectedBrain` was
//  NOT the brain serving. A deep dive re-points the MLX slot at Big with Lil still selected, so every Big generation
//  in a dive was priced at Lil's rate, and an audition at the stock model's. The sink now hands the ledger the metrics
//  alone, and the ledger bills by `metrics.modelID` (the model that ran). Pinned by a source scan in
//  EnergyLedgerTests. Verify-by-launch still owed. Confidence 0.75.
//  Review: Kev + claude-opus-5.5, 2026-10-26 (#697) — the interactive chat responder, and only it, passes
//  `turnNoteProvider`, which takes Cool Head's one line for the send from `coolHeadNote`. The ask, MCP, menu-bar and
//  deep-dive responders come from the same factory and pass none, or they would eat the chat turn's line. `send`
//  folds Cool Head before the chat turn starts. Both pinned by CoolHeadNoteCallSiteTests. Confidence 0.8
//  (verify-by-launch owed: `-coolHeadForce heat` in a Debug build).
//  Review: Kev + claude-opus-5.5, 2026-10-27 (#699) — the stated style reaches the persona: restored at launch
//  beside the profile (`refreshUserStyle`), and re-read by the distillation coordinator's `didWrite` hook when a
//  slice wrote facts. Verify-by-launch owed (state a style, leave the chat, relaunch). Confidence 0.8.
//  Review: Kev + claude-opus-5.5, 2026-10-27 (#699 pre-push review fold) — `refreshCounts()` re-reads the style:
//  every memory write and forget already calls it, MCP forget_memory included, which had no re-read (a forgotten
//  ask kept riding every prompt until relaunch). Pinned by StatedStyleWiringTests. Confidence 0.8.
//  Review: Kev + claude-opus-5.5, 2026-10-29 — #750: `snag`, the one-time offer after a session that didn't close
//  cleanly (AppEnvironment+Snag). Confidence unchanged.
//  Review: Kev + claude-fable-5.2, 2026-11-11 — `localAPI` (LocalAPIController) is created beside Brain at Home, and a local turn preempts a Local API call the same way. Confidence 0.7.
//  Review: Kev + claude-fable-5.2, 2026-11-11 (#621) — the persona warm waits for quiet before each palette
//  (`someoneIsBeingAnswered`, `PersonaWarmYield`). Confidence 0.75: the wait is pinned in M1K3InferenceTests, the gain
//  is measured by launch (see the PR).
//  Review: Kev + claude-fable-5.2, 2026-11-11 (#621, the voice half) — a voice turn counts from the first heard word
//  (`VoiceLoopState.holdsTheBrain`), the case the issue was filed on. Confidence 0.7: the rule is pinned; a voice turn
//  at launch is verify-by-ear.
//  Review: Kev + claude-opus-5.5, 2026-11-14 — the read: `reader` (the façade's `TextReading`), `read(_:source:)`
//  (a file sent from the composer is read on this Mac with instructions only, display-only) and `keep(_:)` ("Keep
//  this" files the text in Documents, with the ingest banner). Confidence 0.75: the turn is pinned in
//  ChatSessionReadTests; the buttons are verify-by-launch.
//  Review: Kev + claude-opus-5.5, 2026-11-14 (the summoned pass on #833) — `read`/`readAgain` return whether they
//  started (a brain swap between the route and the call no longer drops the question); Keep's banner comes from
//  `ReadSource.keptStatus`, which names the part kept when the cap cut the text. Confidence 0.75 (compile-checked).
//  Review: Kev + claude-opus-5.5, 2026-11-15 — `read`/`readAgain` refuse a turn in flight (and `readAgain` a missing
//  read) BEFORE pausing Brain at Home and the Local API, as the phone's wrapper already did: a refused read no longer
//  stalls serving for nothing (the #833 review nit). Confidence 0.85 (compile-checked).
//  Review: Kev + claude-opus-5.5, 2026-11-15 — `voicePage` + `pageControl` (#839): the page voice mode can open
//  beside the avatar, the handle its spoken scroll / back commands drive, and the cited-source cache. Confidence 0.7 (verify-by-launch).
//  Review: Kev + claude-opus-5.5, 2026-11-18 — every tier-to-folder site (the launch build, isBrainDownloaded, the
//  restore consent, selectBrain and its re-pick check) goes through the WeightsRefresh resolver: a brain on its
//  predecessor loads from disk, and a re-pick after the update lands is the switch.
//  Review: Kev + claude-opus-5.5, 2026-11-18 (pre-push review fold) — isBrainDownloaded is a cheap lineage read
//  again (view bodies call it per tick); the resolver decides what loads.
//  Review: claude-opus-5-5, 2026-11-19 — localisation Phase 0: the two "Reindexed N chunks" status lines are inflected
//  (Foundation; ungrouped digits as before), not English plural ternaries. English unchanged.
//  Review: claude-opus-5-5, 2026-11-20 — localisation wave one: the live AppleSpeechTranscriber listens in `SpeechLocalePolicy.forThisApp`, English
//  whatever the interface language (a translated app turns `Locale.current` German; voice stays English until
//  Phase 2). English locales unchanged. Confidence 0.85.
//  Review: claude-opus-5-5, 2026-11-20 — a non-English answer is spoken by the best installed on-device voice, not Kokoro's English G2P: the language is decided once per answer (SpokenAnswerLanguage) and rides the utterance. English is byte-identical. Confidence 0.7; verify-by-launch owed.
//  Review: claude-opus-5-5, 2026-11-20 — "The Tell": the send's avatar holds `.thinking` while the answer carries a
//  `thinkAside` (a think was announced), so the pose matches the quiet; other turns keep the 600 ms advance.
//  Verify-by-launch. Confidence 0.75.
//  Review: Kev + claude-opus-5-5, 2026-11-23 — 1.6 code beside the chat: `surfaceCodeArtifact` opens the first RENDERABLE
//  artifact (ArtifactOpenPolicy), not `.first`; `surfaceLandedAnswerArtifact` lets the voice route open it too;
//  `openCodeBlock` serves the Open button. Verify-by-launch owed. Confidence 0.75.
//  Review: Kev + claude-opus-5-5, 2026-11-23 — the voice route opens only the answer its own send produced (LandedAnswer).
//  Review: Kev + claude-fable-5.2, 2026-12-04 (concurrency audit, findings 5, 7, 22, 23) — `send` refuses a turn
//  already streaming before any side effect; a preload whose provider is no longer the selection writes nothing
//  (`BrainSwitcher.preloadCompletion`); `ingest(url:)` hands the URL to the ingester, which reads off the main
//  actor; `chunkCounts()` is one grouped query. Pinned by ShellConcurrencyWiringScanTests. Confidence 0.75: the
//  policies are unit-tested, the wiring is scanned, none of it is tried by launch.
//  Review: Kev + claude-fable-5.2, 2026-12-04 (concurrency audit, findings 11 and 26) — a stop that recorded
//  but could not save says so instead of "check Microphone access", and `recoverParkedRecordings` first merges
//  the channel files such a stop (or a crash mid-call) left behind. Verify-by-launch, NOT yet tried.
//  Confidence 0.6.
//  Review: Kev + claude-fable-5.2, 2026-12-04 (bot review of the PR) — a failed save says whether the audio is
//  kept (finished at the next launch) or lost, and a recording saved without its last samples says so.
//  Review: Kev + claude-fable-5.2, 2026-12-04 (build fix) — the recovered list is a `let` before its loop: the
//  formatter read a trailing closure in the `for` header as the loop body and renamed the variable to `_`.
//  No behaviour change. Confidence unchanged.
//  Review: Kev + antigravity, 2026-12-27 — #721 wires PhotoMemory `onRemember` and MCP/BrainServe visit
//  hooks to `avatar` for visible memory pocketing and visitor presence. Confidence 0.8 (verify-by-launch).

import AppKit
import Foundation
import M1K3Agent
import M1K3AgentTools
import M1K3Avatar
import M1K3Calls
import M1K3Chat
import M1K3Diagnostics
import M1K3Heartbeat
import M1K3Inference
import M1K3Knowledge
import M1K3KnowledgeTools
import M1K3Kokoro
import M1K3LanguageModel
import M1K3MCPKit
import M1K3MCPLog
import M1K3Memory
import M1K3MemoryChatBridge
import M1K3MLX
import M1K3Preview
import M1K3Screengrab
import M1K3Todos
import M1K3Voice
import M1K3WhisperKit
import Network
import Observation
import os

/// The two inference backends a brain can route to. A routing key, not a
/// user-facing picker — the brain tiers (Mini/Lil/Big) are the vocabulary
/// users see. (The old runtime-picker surface, its LiteRT reserved slot, and
/// its subtitle/icon decoration were removed in the 2026-08-03 reduction
/// wave: the picker UI died when brains replaced it, and LiteRT was dropped
/// without ever being built — see PLAN.md.)
/// Brain-selection trail (the one-time front-tier realignment). `mlx-load` is the
/// registered category for which brain is in the slot and why.
private let frontTierLog = Logger(subsystem: "app.m1k3", category: "mlx-load")

enum RuntimeOption: String {
    case appleFoundationModels = "Apple Foundation Models"
    /// Model-neutral label: the MLX slot now serves whichever brain is chosen
    /// (Qwen3 Lil, Gemma 4 Big) — not display-persisted, safe to rename.
    case mlx = "MLX (local model)"
}

@MainActor
@Observable
final class AppEnvironment {
    let store: KnowledgeStore
    /// The temporal memory GRAPH — atomic facts + typed edges, SEPARATE from the
    /// RAG document corpus (`store`). The MCP `remember` dual-writes here; the
    /// recall_memory/related_memory tools read it. Best-effort: a MemoryStore
    /// hiccup never breaks the existing KnowledgeStore remember path.
    let memoryStore: MemoryStore?
    /// The Agent Interaction Log: an MCPCallLogSink that persists every MCP
    /// tool call's request + response when the user opts in (Settings toggle,
    /// OFF by default). Wired into `MCPHostController.start()` as the
    /// registry's log sink; self-gates live on `conversationLogEnabledKey`, so
    /// flipping the toggle takes effect with no server restart. Best-effort,
    /// same inert-on-open-failure stance as `memoryStore`.
    let conversationLog: ConversationLogStore?
    /// The heartbeat's pulse store (heartbeat.sqlite, capped rolling window,
    /// one-tap Clear, excluded from diagnostics AND from the chat transcript
    /// — so memory distillation can never mint facts from a pulse). Gated by
    /// `heartbeatEnabledKey` (OFF by default); best-effort, same
    /// inert-on-open-failure stance as `memoryStore`.
    let heartbeatStore: HeartbeatStore?
    /// The todo list (todos.sqlite — one list, three sources; only the user
    /// moves an item, see TodoConsentPolicy). Never enters the transcript;
    /// reaches the model only as the per-turn OPEN TODOS block. Best-effort
    /// open like the heartbeat store.
    let todoStore: TodoStore?
    let provider: any InferenceProvider
    let responder: any RAGResponding
    /// The review panel's shared state: the inspector, chat link-chips, the MCP
    /// `open_link` tool, and the local agent all converge here. Default-initialised
    /// (no deps) so it's available to capture while the rest of init runs.
    let review = ReviewModel()
    /// Scripts the agent proposed, awaiting the user's review (the hands).
    let scriptProposals = ScriptProposalInbox()
    /// TTS behind a swappable seam: Built-in (Apple) by default, M1K3 Voice
    /// (Kokoro) once downloaded. Callers never see the swap.
    let speech: SwappableSpeechProvider
    let chat: ChatSession

    let embedder: SwappableEmbeddingService // internal: MCPHostController builds a dedicated responder
    let ingester: DocumentIngester // internal: the MCP remember tool ingests through it
    /// "Remember this photo" (caption memory): caption on the SELECTED brain, file as a Photo
    /// item, forget when the chat is deleted. Lazy because its closures read `self`.
    @ObservationIgnored lazy var photoMemory = PhotoMemory(
        provider: { [unowned self] in provider },
        tier: { [unowned self] in selectedBrain },
        ingester: ImageCaptionIngester(store: store, embedder: embedder)
    )
    /// The intelligence surfaces (MCP `ask_m1k3` AND the Ask App Intent) share ONE
    /// dedicated responder and ONE single-flight lock: `collectedSources()` is a
    /// draining read, so two asks on the same provider must never overlap. Built
    /// lazily on first ask; `provider` is the swappable runtime façade, so brain
    /// switches track without a rebuild. `.fast` thinking — the synthesis think
    /// phase is what blew past the deadline on small local brains; the chat window
    /// is where the fuller answer lives. (See AppEnvironment+Intelligence.swift.)
    @ObservationIgnored private(set) lazy var intelligenceResponder: any RAGResponding =
        Self.makeAgentResponder(
            store: store, embedder: embedder, provider: provider, forcedThinkingMode: .fast,
            ageBandProvider: Self.ageBandProvider
        )
    /// The MCP surface's twin of `intelligenceResponder` (caption memory): same
    /// brain, same lock, but it never grounds on, cites, or lets search_knowledge
    /// return a Photo caption (`KnowledgeKind.withheldFromMCP`) — every MCP path
    /// withholds Photos, local asks keep them. Chosen per call by `AskSurface`.
    @ObservationIgnored private(set) lazy var mcpResponder: any RAGResponding =
        Self.makeAgentResponder(
            store: store, embedder: embedder, provider: provider, forcedThinkingMode: .fast,
            ageBandProvider: Self.ageBandProvider, excludedKinds: KnowledgeKind.withheldFromMCP
        )
    /// True while an `ask_m1k3` / Ask-intent generation is running (shared lock).
    /// Observation is intentionally suppressed: the VISIBLE "answering" signal is
    /// carried by the avatar activity (which IS observable); this Bool is read by
    /// the MCP status poll, so re-triggering SwiftUI on every flip would be noise.
    @ObservationIgnored var intelligenceAskInFlight = false
    private let runtimeSelection: RuntimeSelectionBox
    /// The interim-Mini bridge: non-nil (.appleFoundationModels) while the
    /// selected weight-backed brain is still loading AND AFM can serve, so
    /// turns route to Mini without touching `selectedRuntime` or the persisted
    /// brain. Kept in sync by `refreshInterimBridge()` from `modelLoad`/
    /// `selectedRuntime`'s didSets — the box is read lock-side at generate
    /// time, so it can't be a computed property here.
    private let interimRuntimeOverride = RuntimeOverrideBox()
    /// AFM availability CACHED for the gate (stored HERE — extensions can't
    /// hold stored properties). The live probe
    /// (`SystemLanguageModel.default.availability`) does real Security-
    /// framework IPC — the unified log flags it as main-thread-unsafe — and
    /// `chatGate` is evaluated on every download-progress tick. Worse than the
    /// cost: a probe that wobbles `.available` ↔ `.notReady` under load makes
    /// the gate OSCILLATE `.interim` ↔ `.blocked`, mounting/unmounting the
    /// full ModelGateView per tick — the leading theory for the 07-25
    /// NSGenericException layout crashes. Availability only genuinely changes
    /// when the user flips Apple Intelligence in System Settings, so a
    /// per-launch snapshot (invalidated on brain switch, see `selectBrain`)
    /// is honest. First-run/onboarding flows keep their own live re-polls.
    @ObservationIgnored var cachedBridgeAFM: AFMAvailability?
    /// Last gate value the bridge saw — transition breadcrumbs only
    /// (`.notice` because `.info`/`.debug` don't persist in OSLogStore).
    @ObservationIgnored var lastBridgedGate: ChatGate?
    /// delegate_deep state (stored HERE — extensions can't hold stored
    /// properties; plain `var` because the writer lives in
    /// AppEnvironment+DeepDelegation.swift).
    /// nil = idle; non-nil = the task the deep lane is digging into.
    var deepDelegationTaskLabel: String?
    /// The in-flight delegated run — held (never cancelled by UI churn), the
    /// voice-loop turnTask rule: the answer must land even if the user wanders.
    @ObservationIgnored var deepDelegationTask: Task<Void, Never>?
    /// Late-bound bridge the delegate_deep tool holds (the palette is built in
    /// init before `self` exists); the handler installs at the end of init.
    let deepDelegationHook = DeepDelegationHook()
    /// recent_activity's late-bound reader (see AppEnvironment+RecentActivity).
    let recentActivityHook = RecentActivityHook()
    /// Escalated-dive slot bookkeeping (2026-08-15, the DeepDiveTarget wiring):
    /// while a dive runs on Big, the resident brain's provider is parked in
    /// `deepDiveRestoreProvider` and the slot is restored from it on EVERY dive
    /// exit — `finishDeepDelegation` is the single teardown point for success
    /// and failure alike, so there is no path that leaves Big in the slot.
    @ObservationIgnored var deepDiveRestoreProvider: MLXBrainProvider?
    /// The Big provider an escalated dive runs on — released at restore.
    @ObservationIgnored var deepDiveEscalatedProvider: MLXBrainProvider?
    /// The heartbeat's coarse check loop (10-min ticks deciding via the pure
    /// policy) — see AppEnvironment+Heartbeat.swift.
    @ObservationIgnored var heartbeatTask: Task<Void, Never>?
    /// Bumped after each recorded pulse so SwiftUI surfaces re-read the store
    /// (the `historyRevision` idiom).
    var heartbeatRevision = 0
    /// Bumped after every todo write (add / accept / done / dismiss / a
    /// proposal landing) so the Todos screen, the menu-bar count and the
    /// grounding snapshot re-read.
    var todosRevision = 0
    /// Bumped after each captured MCP call (via the stamping sink) so the
    /// Heartbeat timeline + Agent Log re-read live — before this, agent
    /// comms had no observable invalidator and the Agent Log needed a manual
    /// Refresh button.
    var mcpLogRevision = 0
    /// What agents did that the owner should see (#270 slice 2): the mic, memory deletes and
    /// saves, in the menu-bar popover, with a dot on the glyph until it's opened. In memory
    /// only: who, what, when — never the arguments.
    var agentActivity = AgentActivityFeed()
    /// The Private Cloud Compute backend's last-read availability and quota
    /// (ADR 0006), refreshed when the chat appears and after each PCC send. nil
    /// until read — the rung treats that as available with an unknown quota.
    /// See AppEnvironment+PrivateCloud.swift.
    var privateCloudStatus: PrivateCloudStatus?
    /// The hourly ceiling on Private Cloud Compute calls lent to other apps (ADR 0011), shared by the Local API
    /// and the MCP tool: one limit, because they spend one quota. In memory, per launch.
    var privateCloudLendingBudget = PrivateCloudLending.Budget()
    /// The lent calls that have left since launch, by surface: one tally beside the one budget.
    var privateCloudLendingTally = PrivateCloudLending.Tally()
    /// Bumped every 2 s while the chat gate is up (ModelGateView): AFM's availability
    /// isn't observable, so a render that read "not ready" would otherwise stay frozen
    /// on it after Mini recovered (2026-09-27). Nothing ticks while the gate is down.
    var availabilityRecheck = 0
    /// A cross-scene ask to show a sidebar destination (Settings' "Show the
    /// Heartbeat", the menu bar). ContentView consumes it and resets to nil —
    /// the SELECTION stays ContentView-local (AppEnvironment+Sidebar.swift's
    /// deliberate call); this is only the request channel.
    var pendingSidebarRequest: SidebarSelection?
    /// The most recent hold (skip/withhold reason + when) — observable so the
    /// idle card and Heartbeat window can say WHY the pulse is stale instead
    /// of silently ageing. Cleared on every recorded pulse.
    var heartbeatLastHold: HeartbeatHold?
    /// Single-flight guard for one pulse's gather→render→record run.
    @ObservationIgnored var heartbeatPulseInFlight = false
    /// Call intelligence: encrypted-at-rest persistence + indexing into the SAME
    /// knowledge graph as documents (so calls are RAG-searchable) + two-stage
    /// summary. Composed from the M1K3Calls seams.
    private let callPersistence: any CallPersistence
    private let callIngester: CallIngester
    private let callSummarizer: SummarizationPipeline
    /// Recording is consent-gated (legal: call recording needs consent) and captured
    /// by the StereoCallRecorder below.
    private let consentGate = RecordingConsentGate(store: UserDefaultsConsentStore())
    /// Stereo capture: near-end mic + far-end system audio (a Core Audio process
    /// tap — System Audio Recording permission, never Screen Recording), muxed so
    /// the diarizer can separate speakers. Degrades to mono mic if the tap can't start.
    private let recorder = StereoCallRecorder()
    /// Durable home for captured recordings (under Application Support, NOT the OS
    /// temp dir). A recording lives here until it's transcribed + saved, then it's
    /// removed — so a `.caf` left here at launch is a parked recording to recover.
    /// This is what survives a relaunch; the in-memory `lastRecordingURL` alone did
    /// not, and the temp dir could be swept (recordings vanished before they were
    /// ever transcribed).
    private let recordingsDir: URL
    /// The MLX provider for the currently-selected brain (Lil = Qwen / Big =
    /// Gemma). Rebuilt when the brain changes; held directly so the onboarding /
    /// picker can warm it and stream download progress to the UI.
    /// `private(set)`: written only in this file (selectBrain); READ by
    /// AppEnvironment+DeepDelegation to park the resident provider across an
    /// escalated dive's slot swap.
    private(set) var currentMLXProvider: MLXBrainProvider
    /// The chat-facing AFM provider (Mini + the façade's fallback) — retained so
    /// the launch and Mini-fronting hooks can arm its prewarm slot (provider
    /// copies share one slot; the struct holds the box by reference).
    private(set) var afmProvider: AppleFoundationModelsProvider
    /// "Is this brain's weights already on disk?" — drives the onboarding card's
    /// "On disk · ready" hint instead of dangling a download the user already did.
    let brainInventory = LocalModelInventory()
    /// Brain folders on disk that nothing claims (a previous pin, an eval
    /// override) — Settings ▸ Brain offers to remove them. See +RetiredWeights.
    var retiredWeights: [InstalledWeights] = []
    /// Why the last removal did not free the space, keyed to the folder it was
    /// about; shown in the row and dropped once that folder is no longer retired.
    var retiredWeightsFailure: RetiredWeightsFailure?
    /// Settings > Brains & downloads' bookkeeping (in-flight brain fetches, failures, what is on
    /// disk). A class of its own because an extension cannot hold stored properties.
    let downloadsLedger = DownloadsLedger()
    /// The tick-free statuses a glass-hosted surface reads (`DownloadStatusStore`).
    let downloadStatusStore = DownloadStatusStore()
    /// The single MLX slot behind `RuntimeOption.mlx` in the façade; re-pointed
    /// at `currentMLXProvider` whenever the brain switches between Lil and Big, so
    /// the swap is seen without rebuilding the RAGResponder. Internal (not
    /// private) for AppEnvironment+DeepDelegation.swift — the delegation lane
    /// runs its responder DIRECTLY against this slot, bypassing the runtime
    /// façade's interim override (which is busy routing interactive turns to
    /// Mini while the slot digs).
    let swappableMLX: SwappableInferenceProvider
    /// Voice input: WhisperKit (high accuracy, needs a model) routed ahead of
    /// Apple Speech (system framework, always available). Held directly so the
    /// app can load WhisperKit's model on demand. Internal (not private) for
    /// AppEnvironment+VoiceMode.swift — the voice loop consumes the same
    /// recogniser seam (LocalAgent+Logging precedent).
    let transcription: TranscriptionRouter
    private let whisperKit: WhisperKitProvider
    private var dictationProvider: (any TranscriptionProvider)?
    private var dictationTask: Task<Void, Never>?
    /// Batch (file → segments) transcription for recorded calls. Closes the mic
    /// path: a stopped recording runs through the SAME CallIntelligencePipeline the
    /// import path proves. Opt-in (needs a model) like live WhisperKit.
    private let batchTranscriber: WhisperKitBatchTranscriber

    /// True while the mic is live. `liveTranscript` is the best-so-far text shown
    /// in the input bar as the user speaks.
    private(set) var isListening = false
    private(set) var liveTranscript = ""
    /// A dictation that finished while a PREVIOUS turn was still streaming —
    /// queued here instead of silently discarded (#126: `ChatSession.send`
    /// no-ops re-entrantly, so firing straight at it dropped the user's words
    /// without a trace). The input row folds this into its draft and clears
    /// it via `consumePendingDictationText()`.
    private(set) var pendingDictationText: String?
    /// The M1K3 Voice earned-moment offer is live (set on leaving voice mode
    /// once VoiceUpgradeOfferPolicy says the user has genuinely heard the
    /// everyday voice). Drives the one-line banner; cleared on accept/dismiss.
    var voiceUpgradeOffered = false
    /// The user-intro earned moment is live (IntroductionOfferPolicy: a few
    /// real exchanges in, M1K3 doesn't know them yet, never asked before).
    /// Accepting just focuses the input — the intro is a conversation, not a
    /// form; memory auto-capture learns from whatever they say.
    var introductionOffered = false
    /// Set when a voice gesture hit a denied/restricted mic or speech grant —
    /// the silent-denial fix. Drives the recovery banner (which System Settings
    /// pane to open); cleared on dismiss or a later successful listen. Written
    /// by the pre-flight in enterVoiceMode/startDictation and the zero-segment
    /// backstop (AppEnvironment+VoiceMode).
    var voicePermissionRecovery: VoicePermissionPolicy.Recovery?
    /// WhisperKit model-load state — mirrors `modelLoad` for the brain tier.
    private(set) var whisperLoad: ModelLoadState = .idle
    private var isPreparingWhisper = false
    /// The active WhisperKit accuracy tier (drives the Settings picker). Restored
    /// in `init`; changing it persists + applies on next launch.
    private(set) var selectedWhisperModel: WhisperModelVariant = .defaultVariant

    /// Voice OUTPUT (TTS). The Built-in Apple voice is the swap-back target;
    /// Kokoro is the premium "M1K3 Voice" tier (downloads on first use).
    private let builtinSpeech: AVSpeechProvider
    /// Internal: Settings > Brains & downloads (+Downloads) asks it what is staged and removes it.
    let kokoro: KokoroSpeechProvider
    /// "M1K3 Voice" model-load state — mirrors `whisperLoad`/`modelLoad`.
    private(set) var voiceLoad: ModelLoadState = .idle
    /// The chosen TTS tier; restored on launch, persisted on change.
    private(set) var selectedVoiceTier: VoiceTier = .builtin
    /// The in-flight M1K3 Voice download/stage, held so a Built-in pick can
    /// cancel it (#200); generation-stamped so a stale tick or completion
    /// never paints over a newer pick.
    private var voicePrepareTask: Task<Void, Never>?
    private var voicePrepareGeneration = 0

    /// The avatar companion state — driven by this environment at each transition
    /// (listening → thinking → generating → speaking → idle).
    private(set) var avatar = AvatarController()

    /// The ambient activity stream behind the avatar (the "thinking rain" —
    /// unmounted 2026-10-11, the model and this seam kept): a small ring of recent things M1K3 is DOING or
    /// that reached it — heartbeat pulses, notifications it raised, (later)
    /// call transcription. Tool activity + reasoning ride the ChatSession's
    /// own observables; this is the seam for everything else that has no chat
    /// turn. Own output only — a visiting agent never pushes here (the rain's
    /// visitor path is derived glyphs, `InferencePhosphor.ingestVisitor`).
    private(set) var ambientNotes: [AmbientNote] = []
    private var ambientSequence = 0

    /// Push one ambient fragment into the rain. Empty/blank is ignored; the
    /// ring keeps only the most recent handful (the view ages them out fast).
    func noteAmbient(_ text: String, source: PhosphorSource) {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, source.isOwnOutput else { return }
        ambientNotes.append(AmbientNote(id: ambientSequence, text: trimmed, source: source))
        ambientSequence += 1
        if ambientNotes.count > 24 {
            ambientNotes.removeFirst(ambientNotes.count - 24)
        }
    }

    /// UI earcons. Lazy so `isSpeaking` can read the live avatar state (an
    /// earcon must never step on M1K3's voice). Enabled from the persisted
    /// preference; the Settings toggle updates `isEnabled` live. Not observed —
    /// nothing in the UI reacts to the player object (lazy needs a stored prop,
    /// which @Observable's rewrite would otherwise forbid).
    /// Set when voice mode opens on its chime: the first listen then skips its tick (VoiceModeEarcons).
    @ObservationIgnored var voiceFirstListenPending = false

    @ObservationIgnored private(set) lazy var soundEffects: SoundEffectPlayer = .bundled(
        isEnabled: Self.soundEffectsEnabledDefault,
        volume: 0.3, // gentle — earcons are seasoning, not the meal (0.6 → 0.4 → 0.3: Kev, 2026-09-09, "tiny bit too loud")
        isSpeaking: { [weak self] in
            guard let self else { return false }
            if case .speaking = avatar.state.activity { return true }
            return false
        }
    )

    /// Word-highlight state for speech playback (the karaoke reading view).
    let speechHighlight = SpeechHighlight()
    /// The voice loop's current answer's spoken language (decided once per answer; see `SpokenAnswerLanguage`).
    let spokenAnswerLanguage = SpokenAnswerLanguage()
    /// The page voice mode shows beside the avatar (#839): opened only by a tap or a spoken request.
    let voicePage = VoicePageSession()
    /// The handle the spoken "scroll down" / "go back" commands drive on that page's web view.
    let pageControl = WebReviewControl()
    /// Memoises the last answer's cited source per finished message, so the chip's body pass is cheap.
    let citedCache = CitedSourceCache()
    /// Whether the main window is at least partly on screen (its occlusion
    /// probe, reported from the window root). The notch HUD reads it so only
    /// one avatar renders at a time (`NotchHUDDemand`, 2026-10-01).
    var mainWindowOnScreen = false
    /// Per-server FIFO for MCP `speak` calls (#283): a second visitor's speak
    /// while one is already in flight QUEUES behind it instead of cutting it.
    /// `speakNow` reuses `speak(text:narrator:)` — the HUD is stamped INSIDE
    /// that call, at utterance start, so a queued visitor's name appears only
    /// once its turn actually plays. `isSpeaking` covers utterances that
    /// never route through this queue (e.g. the Speak App Intent). Lazy +
    /// `[weak self]`: nothing captures AppEnvironment strongly, and the queue
    /// itself is never touched until the first MCP visitor `speak` arrives.
    @ObservationIgnored private(set) lazy var visitorSpeechQueue = VisitorSpeechQueue(
        speakNow: { [weak self] request in
            // A single `await` call, deliberately — the closure itself is
            // `@Sendable` (called from the queue actor), so it must not touch
            // MainActor-isolated members like `avatar` directly; the hop and
            // the emotion-setting both live inside speakVisitorRequest(_:).
            await self?.speakVisitorRequest(request)
        },
        isSpeaking: { [weak self] in
            // "Busy" is wider than "audio is playing": a queued visitor line
            // must also wait out a live conversation. The admission guard in
            // intelligenceSpeak runs once, at enqueue; without this, a line
            // admitted while idle could start the moment the previous visitor
            // finished — under M1K3's own answer, which newer-wins would then
            // cut (review 2 on #287, the #283 bug relocated visitor-vs-M1K3).
            await self?.isVoiceBusy() ?? false
        }
    )

    /// M1K3's one mouth is spoken for: audio is playing, a voice-mode loop
    /// holds it, a chat turn is answering (and about to auto-speak), or an
    /// answer's speaker button was tapped and its voice is still to begin.
    func isVoiceBusy() async -> Bool {
        if voiceLoop != nil || chat.isResponding || readout.message != nil { return true }
        return await speech.isSpeaking()
    }

    /// Chat auto-speak session — the poller that speaks a streaming answer
    /// sentence-by-sentence while the transcript renders it. One at a time;
    /// a new send supersedes the old (AppEnvironment+AutoSpeak.swift).
    var autoSpeakTask: Task<Void, Never>?
    /// The answer auto-speak is reading; nil when none is.
    var autoSpokenMessage: UUID?
    /// The answer whose speaker button was tapped, until its reading ends (AppEnvironment+Readout.swift).
    var readout = ReadoutState()
    /// The last Stop from a speaker button, so the next reading can wait for it.
    @ObservationIgnored var readoutHalt: Task<Void, Never>?
    /// Voice-first mode's conversation loop — non-nil while the mode is active.
    /// Written ONLY by enterVoiceMode/exitVoiceMode (AppEnvironment+VoiceMode.swift;
    /// internal because private(set) is file-scoped).
    var voiceLoop: VoiceLoopController?
    /// In-process MCP server lifecycle + voice tool glue (MCPHostController.swift).
    /// Set once at init tail (needs self for the handler closures).
    private(set) var mcpHost: MCPHostController!
    /// Brain at Home — the LAN TLS-PSK brain service + pairing ceremony
    /// (BrainServeController.swift). Set at init tail; default OFF.
    private(set) var brainServe: BrainServeController!
    /// The Local API (OpenAI-compatible, loopback, off by default): M1K3's loaded brain for other apps on this Mac.
    private(set) var localAPI: LocalAPIController!
    /// Menu-bar "Ask M1K3" — a headless grounded answer with no chat window.
    /// Owns its own dedicated responder (MenuBarAsk.swift); set at init tail.
    private(set) var menuBarAsk: MenuBarAsk!

    /// Statics merged onto shared lines where sensible: the class body rides the
    /// type_body_length ceiling, and @Observable ignores statics (unlike stored
    /// instance vars, which CANNOT share a declaration line under the macro).
    private static let embedderPrefersMLXKey = "embedder.prefersMLX"
    /// `nonisolated` (like the sibling keys) so a @Sendable closure — the
    /// responder's per-turn brain-name lookup — can read it off the main actor.
    nonisolated static let selectedBrainKey = "selectedBrain"

    /// Marker for the one-time realignment of a persisted brain pick that the
    /// ladder no longer recommends (2026-08-11). Set on every evaluation of the
    /// nudge, fired or NOT — it records that the one-time window has passed, not
    /// that anything moved. Writing it only when it fires leaves a Mac that's
    /// already on the recommended tier eligible forever, and then takes back the
    /// first heavy tier its owner deliberately picks. See the contract on
    /// `FrontTierRealignment.plan`.
    nonisolated static let frontTierRealignedKey = "brain.frontTierRealigned"
    /// Whether the user has completed brain selection — gates the onboarding flow.
    static let hasChosenBrainKey = "hasChosenBrain"
    static let selectedVoiceTierKey = "selectedVoiceTier"
    /// Web search (DuckDuckGo) in chat — ON by default, visible in the activity
    /// label every time it fires, and switchable off in Settings (the tool is
    /// then never offered to the model). The one capability that sends
    /// chat-derived queries off this Mac.
    nonisolated static let webSearchEnabledKey = "webSearchEnabled"
    /// The hands (context-tools charter): execute_script + propose_script in
    /// chat — OFF by default; off means the model never sees the tools. Runs
    /// are folder-scoped (Application Scripts), approval-pinned (SHA-256),
    /// and same-turn-excluded from the web tools.
    nonisolated static let scriptToolsEnabledKey = "scriptToolsEnabled"
    /// Settings (testing aid): show per-turn generation stats — context tokens +
    /// tok/s — under each assistant answer. Default OFF; MLX tiers only.
    nonisolated static let showGenerationStatsKey = "showGenerationStats"
    /// Settings: reasoning budget — ThinkingMode rawValue (auto/always/fast).
    /// The resolver's key (#198): the iOS shell reads the same one.
    nonisolated static let thinkingModeKey = ThinkingModeResolver.storedModeKey
    /// Agent Interaction Log: OPT-IN, OFF BY DEFAULT. When true, `conversationLog`
    /// captures every MCP tool call's full request + response text (on-device
    /// only, capped at the newest 500, one-tap Clear). `nonisolated` so the
    /// store's `isEnabled` predicate — read from the server's dispatch path —
    /// can check it off the main actor.
    nonisolated static let conversationLogEnabledKey = "mcp.conversationLog.enabled"
    /// The heartbeat consent toggle — OFF by default (a persisted pulse history
    /// is a consent surface, not a convenience; Kev's default to flip).
    nonisolated static let heartbeatEnabledKey = "heartbeat.enabled"
    /// One-shot: the call-encryption key has been migrated to Touch-ID protection.
    /// Guards the (prompt-triggering) reassert so it runs once, not every launch.
    nonisolated static let callKeyProtectionMigratedKey = "calls.keyProtectionMigrated"
    /// Call-subsystem diagnostics — pairs with StereoCallRecorder's trail so a full
    /// record→transcribe QA pass is one `log stream` predicate.
    private static let callLog = Logger(subsystem: "app.m1k3", category: "calls")
    /// Self-wiring quarantine outcomes (IDs/counts only, never titles).
    private static let securityLog = Logger(subsystem: "app.m1k3", category: "security")
    /// Brain load / swap diagnostics — the most common field issue ("stuck/failed
    /// download"); pairs with M1K3MLX's mlx-load trail under one predicate.
    private static let brainLog = Logger(subsystem: "app.m1k3", category: "mlx-load")
    /// Embedding service load + reindex decisions (the suspected "stale vector
    /// space" class behind a search that finds nothing it should).
    private static let embedLog = Logger(subsystem: "app.m1k3", category: "embeddings")
    /// Voice input (dictation / STT) lifecycle in the app shell.
    private static let voiceLog = Logger(subsystem: "app.m1k3", category: "stt")
    /// Memory-graph store availability.
    private static let memoryLog = Logger(subsystem: "app.m1k3", category: "memory-graph")
    /// The user has upgraded voice input to WhisperKit — restored on launch so it
    /// auto-loads instead of silently reverting to Apple Speech (guarded by the
    /// model being on disk, never a silent re-download).
    static let whisperEnabledKey = "transcription.whisperEnabled"
    /// Set once the user enables call transcription, so it reloads the batch model
    /// on launch (when on disk) instead of reverting to OFF and silently parking
    /// every recorded call. Mirrors `whisperEnabledKey` for the batch path.
    static let callTranscriptionEnabledKey = "calls.transcriptionEnabled"
    /// The chosen WhisperKit accuracy tier (tiny/base/small). Restored on launch;
    /// the provider is built from it in `init`, so a change applies on next launch.
    static let whisperModelKey = "transcription.whisperModel"
    /// Auto-route the brain via the EscalationLadder (ADR 0001) instead of a fixed
    /// manual pick. Default OFF — opt-in, fully reversible. When on, M1K3 picks its
    /// own tuned model per the policy (the MLX floor) — "Prefer Apple on-device" was
    /// cut from Settings 2026-07-13 (Kev-approved); the ladder's `preferAppleOnDevice`
    /// input is now always `false` (see resolvedAutoRouteTier).
    nonisolated static let autoRouteBrainKey = "brain.autoRoute"

    /// The chosen brain (Mini / Lil / Big). Restored on launch, persisted on change.
    private(set) var selectedBrain: BrainTier = .mini {
        didSet { publishAppState() }
    }

    /// Set by init when the one-time front-tier realignment fired; flushed to the
    /// user by `runStartupMaintenance` once there's a window to read it in.
    private var pendingFrontTierNotice: String?

    /// The effect-chain renderer behind the M1K3 Voice (Kokoro) tier — held so the
    /// voice character can be switched live rather than rebuilt.
    private let voiceRenderer: EffectfulSpeechProvider

    /// Persisted voice character (see `VoiceCharacter`). Absent = the signature
    /// M1K3 voice, so a stored preference is the only way to change how it sounds.
    nonisolated static let voiceCharacterKey = "voice.character"

    /// The live character, for the Settings picker.
    var voiceCharacter: VoiceCharacter {
        VoiceCharacter(persisted: UserDefaults.standard.string(forKey: Self.voiceCharacterKey))
    }

    /// Switch how M1K3 sounds, now — the next rendered chunk carries it, so a
    /// listener hears the change within a sentence rather than after a restart.
    func setVoiceCharacter(_ character: VoiceCharacter) {
        UserDefaults.standard.set(character.rawValue, forKey: Self.voiceCharacterKey)
        voiceRenderer.setChain(character.chain)
    }

    /// The downloading brain's name for progress labels (e.g. "Big M1K3").
    var downloadingBrainName: String {
        selectedBrain.displayName
    }

    /// Whether retrieval is on semantic MLX embeddings (vs the Hashing fallback).
    private(set) var usingMLXEmbeddings = false
    /// True while a full re-embed of the store is in flight.
    private(set) var isReindexing = false
    /// Memory-graph reindex reentrancy latch — deliberately separate from
    /// `isReindexing` (switchEmbeddings holds that for its whole body and
    /// finishes by running the graph pass).
    private var isMemoryGraphReindexing = false
    /// Set while a background job (reindex/warm) is deferred for heat, so the
    /// cooldown re-run is armed exactly once (Cool Head knob 1). Lives on the main
    /// class body — extensions can't hold stored properties.
    private var thermalRecoveryObserver: NSObjectProtocol?
    /// Companion observer: Low Power Mode toggles fire the power-state
    /// notification, not the thermal one (see armThermalRecovery).
    private var powerRecoveryObserver: NSObjectProtocol?
    /// Last embeddings-switch outcome, surfaced to Settings.
    private(set) var embeddingStatus: String?

    /// OS (CoreSpotlight) index adapter behind the pure seam — the reconcile
    /// and hooks live in AppEnvironment+Spotlight.swift. On the main class
    /// body because extensions can't hold stored properties.
    let spotlightIndexer: any SystemSearchIndexing = SpotlightIndexer()
    /// The unit-pinned reconcile state machine (latch + coalesce + ordering);
    /// shares the adapter with the per-item donate/deindex hooks.
    /// @ObservationIgnored: infrastructure, not UI state — and @Observable's
    /// macro rejects a bare `lazy` stored property.
    @ObservationIgnored private(set) lazy var spotlightReconciler = SpotlightReconciler(indexer: spotlightIndexer)

    /// The App Store rating ledger — ReviewPromptPolicy's facts (liked answers,
    /// completed turns, first use, the once-per-version mark). Its counters
    /// are observed by ContentView, which ALONE consumes a due prompt: a
    /// headless MCP turn or the menu-bar popover must never spend the
    /// version's one ask on a dialog nobody sees. Under the screengrab
    /// harness the ledger stamps, counts and prompts nothing.
    let reviewLedger = ReviewPromptLedger(
        storage: UserDefaults.standard,
        version: ReviewPromptLedger.marketingVersion(),
        suppressed: { ScreengrabHarness.current.isActive }
    )

    /// The last session didn't close cleanly (#750): the one-time offer to send Round Tower a
    /// short report, raised at launch (AppEnvironment+Snag) and cleared by either banner button.
    var snag: SnagNote?

    /// The on-device energy ledger (#696): each MLX generation priced at its
    /// tier's rate into a daily rollup of numbers, dates and tier enums, never
    /// text. Fed by the metrics sink; under the screengrab harness it records
    /// nothing. Nothing shows it yet (the footer and the pulse are Phase 3).
    let energyLedger = EnergyLedger(
        storage: UserDefaults.standard,
        suppressed: { ScreengrabHarness.current.isActive }
    )

    /// Runtime picker selection. Changing it re-points the inference façade at
    /// the chosen backend for the next turn — no rebuild, transcript preserved.
    var selectedRuntime: RuntimeOption = .appleFoundationModels {
        didSet {
            runtimeSelection.value = selectedRuntime
            // Warm MLX on selection so the ~1GB first-use download shows a
            // progress bar in Settings rather than a silent hang on the first
            // chat turn. Cheap/no-op once the weights are cached. Switching away
            // cancels the warm-up — the SingleFlightLoader lets any in-flight
            // download finish + cache; we just stop tracking it and clear the bar.
            preloadTask?.cancel()
            preloadOwner = nil // the cancelled run no longer owns a load; the next one may start
            if selectedRuntime == .mlx {
                preloadTask = Task { await preloadGemma() }
            } else {
                preloadTask = nil
                if modelLoad.isActive { modelLoad = .idle }
            }
            refreshInterimBridge()
        }
    }

    /// The in-flight MLX warm-up, so switching away can cancel it (idempotent).
    private var preloadTask: Task<Void, Never>?
    /// Which provider a running `preloadGemma` is loading (with a token, so a cancelled run's exit can't clear its
    /// successor's mark), and which provider the current `.ready` belongs to — `BrainSwitcher.preloadIsNoOp`'s inputs.
    @ObservationIgnored private var preloadOwner: (provider: ObjectIdentifier, token: UUID)?
    @ObservationIgnored private var readyProvider: ObjectIdentifier?
    /// The one persona-prefix warm (see `warmPersonaPrefixAfterLoad`). Internal: the dive's park cancels it.
    @ObservationIgnored var personaWarmLedger = PersonaWarmLedger<ObjectIdentifier>()
    @ObservationIgnored var personaWarmTask: Task<Void, Never>?

    /// The background brain-upgrade journey (pure machine in M1K3Inference;
    /// coordinator in AppEnvironment+BrainUpgrade — internal setter because the
    /// coordinator lives in its own file; route every write through
    /// `BrainUpgradePolicy.transition`). ⚠️ Its download progress must NEVER be
    /// written to `modelLoad` — that drives the readiness gate, and this
    /// download is supposed to be invisible to a working chat.
    var brainUpgrade: BrainUpgradeState = .idle
    /// One-line transient notice ("Lil's awake — switched you over."), shown in
    /// the top banner slot and self-clearing.
    var brainUpgradeNotice: String?
    /// #237: the tier the launch restore WOULD have eased to, held back because it
    /// needs a download nobody tapped for. The readiness gate offers it; accepting
    /// is a normal `selectBrain` (persist + warm with the real download bar).
    private(set) var pendingBrainDownloadOffer: BrainTier?
    /// The in-flight background fetch, so `selectBrain`/the picker route can
    /// cancel it synchronously (single writer to the Hub cache dir).
    @ObservationIgnored var brainUpgradeFetchTask: Task<Void, Never>?
    /// The scheduled retry-backoff sleeper. Tracked SEPARATELY so
    /// `cancelBrainUpgradeFetch` kills it too — an untracked backoff could
    /// outlive a manual brain change and silently start a second Hub-cache
    /// writer (review catch, 2026-07-03).
    @ObservationIgnored var brainUpgradeRetryTask: Task<Void, Never>?
    /// Live network-path snapshot for OfferEligibility (expensive/constrained).
    @ObservationIgnored var brainUpgradePathMonitor: NWPathMonitor?
    @ObservationIgnored var brainUpgradeNetworkPath: NWPath?
    /// The one consumer of the path monitor's updates (ordered delivery); cancelled with the monitor.
    @ObservationIgnored var brainUpgradePathTask: Task<Void, Never>?
    /// A BrainPicker pick being fetched in the background (session-scoped,
    /// overrides the ladder's rung as `brainUpgradeTarget` while set — see
    /// `stageDirectedBrainFetch`). Cleared by `cancelBrainUpgradeFetch`, so a
    /// manual brain change or the completing swap both reset it.
    /// Deliberately NOT @ObservationIgnored (unlike its task/monitor
    /// neighbours): `brainUpgradeTarget` computes off it, and the Settings
    /// progress row needs the Observation dependency to repaint.
    var directedBrainTarget: BrainTier?

    /// Progress of warming the MLX Gemma weights, surfaced in Settings (and the
    /// chat send path). Stays `.idle` for the Apple Foundation Models default.
    private(set) var modelLoad: ModelLoadState = .idle {
        didSet {
            stampReadyAfterDownload(from: oldValue, to: modelLoad)
            refreshInterimBridge()
            switch modelLoad {
            // A load that settled either way isn't a crash: only a load cut short by
            // one should cost the audition at the next launch (#452 review).
            case .ready, .failed: auditionLoadFinished(sourceKey: currentMLXProvider.sourceKey)
            default: break
            }
        }
    }

    /// When `modelLoad` last became ready: the app-state line says "finished getting ready" for a while.
    @ObservationIgnored private var brainReadySince: Date?
    /// The current warm downloaded bytes: only then is "finished getting ready" news. A warm from disk at
    /// launch is the steady state, and its prompts stay byte-identical.
    @ObservationIgnored private var warmDownloaded = false

    private func stampReadyAfterDownload(from old: ModelLoadState, to new: ModelLoadState) {
        if case let .downloading(fraction) = new, fraction < 1 { warmDownloaded = true }
        guard new == .ready, old != .ready else { return }
        brainReadySince = warmDownloaded ? Date() : nil
        warmDownloaded = false
    }

    /// What a turn needs to say what's true about M1K3 right now (AppStateLine), readable off the main actor.
    /// Published from `refreshInterimBridge`, which every input's didSet already calls.
    nonisolated static let appStateLive = OSAllocatedUnfairLock<(snapshot: AppStateSnapshot, appleIntelligence: Bool)?>(
        initialState: nil
    )

    /// Snapshot the brain state for the turn's nonisolated read. Called from `refreshInterimBridge` (every
    /// load/runtime change) and from `selectedBrain`'s didSet.
    private func publishAppState() {
        let fronting = interimRuntimeOverride.value != nil
        let snapshot = AppStateSnapshot(
            brain: selectedBrain.displayName, load: modelLoad,
            answeringBrain: fronting ? BrainTier.mini.displayName : nil, readySince: brainReadySince
        )
        let appleIntelligence = selectedBrain.backing == .appleFoundationModels
        Self.appStateLive.withLock { $0 = (snapshot, appleIntelligence) }
    }

    /// The app-state line for this turn, or nil in the steady state. Mini's readiness is Apple's, read live.
    nonisolated static func appStateLine(now: Date = Date()) -> String? {
        guard var (snapshot, appleIntelligence) = appStateLive.withLock({ $0 }) else { return nil }
        if appleIntelligence {
            snapshot.appleIntelligenceGettingReady = appStateAFM.availabilityState == .notReady
        }
        return AppStateLine.render(snapshot, now: now)
    }

    private nonisolated static let appStateAFM = AppleFoundationModelsProvider()

    /// The brain actually generating: Mini while it stands in for a downloading brain, else the chosen one.
    nonisolated static func answeringBrainName(persisted: String) -> String {
        appStateLive.withLock { $0?.snapshot.answeringBrain } ?? persisted
    }

    /// Lil is chosen AND answering: false while Mini stands in for a downloading Lil, so Lil's reasoning shape
    /// and "The Tell" never ride on a brain with no think phase.
    nonisolated static func lilIsAnswering(persisted raw: String?) -> Bool {
        guard BrainTier(persisted: raw ?? "") == .lil else { return false }
        return answeringBrainName(persisted: BrainTier.lil.displayName) == BrainTier.lil.displayName
    }

    /// Last ingest outcome, surfaced to the UI.
    private(set) var lastIngestStatus: String?
    /// The last successfully ingested document's title, threaded properly for
    /// GreetingCard's ask-state ("Ask me about it") — never parsed back out of
    /// the display string above. Nil until a first success; survives failures.
    private(set) var lastIngestedTitle: String?
    /// True when the LAST ingest failed. Lets the failure banner pierce the
    /// GreetingCard's IngestBanner suppression — otherwise a failed drop while
    /// the card is up would be silent (or worse, revert to a stale earlier
    /// "Got it" ask-state as if the new file had landed).
    private(set) var lastIngestFailed = false
    private(set) var isIngesting = false
    /// The import being read right now: a scan's progress lines apply only while it is. A token per call,
    /// because a multi-file drop runs several imports at once.
    private var ingestingToken: UUID?
    /// Count of indexed knowledge items, for the document drawer / settings.
    private(set) var indexedItemCount = 0

    /// Call import outcome + count, surfaced to the Calls UI.
    private(set) var lastCallStatus: String?
    private(set) var isImportingCall = false
    private(set) var callCount = 0

    /// True while the mic is capturing a call (drives the recording indicator).
    private(set) var isRecording = false
    /// A recorder.start() is in flight (see startRecording).
    private var isStartingRecording = false
    /// When the current capture started — drives the live elapsed clock in the
    /// Calls view. Nil whenever `isRecording` is false.
    private(set) var recordingStartedAt: Date?
    /// The most recent recording. Held so it can be (re)processed once the batch
    /// transcription model is ready.
    private(set) var lastRecordingURL: URL?
    /// Guards against two parked-recording recovery passes running at once (the
    /// launch chain + a manual enable). Not UI-facing, so observation is suppressed.
    @ObservationIgnored private var isRecoveringParked = false
    /// True while a recorded call is being transcribed → summarised → indexed.
    private(set) var isTranscribingCall = false
    /// True while the batch transcription model is downloading/loading.
    private(set) var isPreparingBatchTranscription = false
    /// Whether recorded calls can be transcribed now (model loaded).
    var batchTranscriptionReady: Bool {
        batchTranscriber.isAvailable
    }

    init() throws {
        // Bound the process-global MLX Metal cache before ANY MLX work (the
        // embedder below may be the first) — without it the cache grows to the
        // session's peak and never shrinks (~16GB footprint on easy queries).
        MLXMemoryBudget.applyOnce()

        // Weights store prep before ANY model-path read (the inventory below
        // is the first): ensure the Application Support root + backup
        // exclusion, and migrate a surviving legacy Caches store. Explicit
        // and sandboxed-app-only by design — see ModelStoreLocation. Cheap
        // after first run (same-volume renames even on migration day).
        ModelStoreLocation.prepareOnce()

        let url = try Self.storeURL()
        store = try KnowledgeStore(path: url.path)

        // The memory graph lives in its own file alongside knowledge.sqlite
        // (different lifecycle/consent/sync story — see MemoryStore's design
        // notes). Best-effort: if it can't open, the app runs unchanged and the
        // dual-write/recall tools simply stay inert.
        let memoryURL = url.deletingLastPathComponent().appendingPathComponent("memory.sqlite")
        do {
            memoryStore = try MemoryStore(path: memoryURL.path)
        } catch {
            // A corrupt/locked memory.sqlite silently disables remember/recall/
            // related/constellation — keep the inert nil fallback, but say why.
            memoryStore = nil
            Self.memoryLog.error("memory store open failed — memory tools inert: \(error.localizedDescription, privacy: .public)")
        }

        // The Agent Interaction Log lives in its own file, sibling to
        // memory.sqlite — same reasoning (separate consent/lifecycle: opt-in,
        // one-tap Clear, excluded from diagnostics). `isEnabled` reads the
        // Settings toggle live, off the main actor, so flipping it takes
        // effect immediately with no server restart. Best-effort: if it can't
        // open, MCP calls simply go uncaptured (byte-identical to logging
        // being off).
        let conversationLogURL = url.deletingLastPathComponent().appendingPathComponent("mcp-log.sqlite")
        do {
            conversationLog = try ConversationLogStore(
                path: conversationLogURL.path,
                isEnabled: { UserDefaults.standard.bool(forKey: Self.conversationLogEnabledKey) }
            )
        } catch {
            conversationLog = nil
            Self.memoryLog.error("conversation log store open failed — agent log inert: \(error.localizedDescription, privacy: .public)")
        }

        // The heartbeat pulse store — its own file, same separate-lifecycle
        // reasoning as the two above (capped rolling window, one-tap Clear,
        // excluded from diagnostics). Backup-excluded below: a pulse history
        // is a rolling status feed, not something Time Machine should archive.
        let heartbeatURL = url.deletingLastPathComponent().appendingPathComponent("heartbeat.sqlite")
        do {
            heartbeatStore = try HeartbeatStore(path: heartbeatURL.path)
            var resourceURL = heartbeatURL
            var values = URLResourceValues()
            values.isExcludedFromBackup = true
            try? resourceURL.setResourceValues(values)
        } catch {
            heartbeatStore = nil
            Self.memoryLog.error("heartbeat store open failed — heartbeat inert: \(error.localizedDescription, privacy: .public)")
        }

        // The todo list — its own file beside the heartbeat's. Backup-excluded
        // for the same reason the memory graph's siblings are: a local list
        // the user can clear, not an archive.
        let todosURL = url.deletingLastPathComponent().appendingPathComponent("todos.sqlite")
        do {
            todoStore = try TodoStore(path: todosURL.path)
            var resourceURL = todosURL
            var values = URLResourceValues()
            values.isExcludedFromBackup = true
            try? resourceURL.setResourceValues(values)
        } catch {
            todoStore = nil
            Self.memoryLog.error("todo store open failed — todos inert: \(error.localizedDescription, privacy: .public)")
        }

        // Embeddings define the stored vector space, so the choice must persist
        // across launches (Hashing query vectors against MLX-stored vectors would
        // not match). Honour the saved preference; switching at runtime re-embeds
        // the whole store (see switchEmbeddings).
        let preferMLX = UserDefaults.standard.bool(forKey: Self.embedderPrefersMLXKey)
        let baseEmbedder: any EmbeddingService = preferMLX
            ? MLXEmbeddingService()
            : HashingEmbeddingService()
        let swappable = SwappableEmbeddingService(baseEmbedder)
        embedder = swappable
        usingMLXEmbeddings = preferMLX
        // The memory graph's edge / recall bars follow the space its VECTORS are
        // in: the stored fingerprint until a re-index moves them (then
        // reindexMemoryGraphIfNeeded sets the live embedder's), else the live
        // embedder's on a fresh graph.
        if let memoryStore {
            let stored = (try? memoryStore.meta(key: MemoryStore.embedderFingerprintKey)) ?? nil
            memoryStore.floors = EmbedderFloors.forFingerprint(stored ?? swappable.fingerprint)
        }

        // Restore the chosen brain (default Mini = Apple Foundation Models).
        // Decode via init(persisted:) so a stale "huge" (retired 2026-07-02)
        // migrates to Big instead of silently defaulting to Mini, then ease a
        // pick below its tier's hard floor (12B-Big needs 16GB, 2026-07-15) —
        // without this, a sub-floor Mac would RUN Big while the picker renders
        // it locked. Selectable picks pass through untouched (#81's honesty
        // rule). Write any change back so every later raw read sees a live,
        // selectable tier.
        let storedBrainRaw = UserDefaults.standard.string(forKey: Self.selectedBrainKey)
        let decoded = storedBrainRaw.flatMap(BrainTier.init(persisted:)) ?? .mini
        let physicalMemoryGB = Double(ProcessInfo.processInfo.physicalMemory) / 1_073_741_824
        // One-time realignment (2026-08-11): #117 made Lil the recommended front on
        // every Mac on measured evidence (3x quicker), but a recommendation never
        // reaches a machine that already has a pick — this one did not move Kev's
        // own Mac off Big, and he reported voice-first as slow the next day. Fires
        // once, records a marker, tells the user, and stays reversible in Settings.
        let realigned = FrontTierRealignment.plan(
            persisted: decoded,
            nudgeSpent: UserDefaults.standard.bool(forKey: Self.frontTierRealignedKey),
            recommended: BrainTier.recommended(forPhysicalMemoryGB: physicalMemoryGB)
        )
        // Spent by EVALUATING it, not by firing it — the window is the first launch
        // of a build that has this, full stop. Marking only the firing branch would
        // leave every Lil/Mini Mac permanently eligible, and then quietly undo the
        // first Big anyone deliberately picked in Settings (see plan's contract).
        UserDefaults.standard.set(true, forKey: Self.frontTierRealignedKey)
        if let realigned {
            frontTierLog.notice(
                "front tier realigned \(decoded.rawValue, privacy: .public) → \(realigned.tier.rawValue, privacy: .public) (once)"
            )
        }
        // The Mini this Mac can run first (pocket when Apple Intelligence is
        // blocked, back to AFM's Mini when it returns), then the memory floor —
        // the iOS restore's order (PR #234 review 2).
        // #237: an EASED pick that would have to download waits for a tap. The
        // consent runs on the Apple-Intelligence axis ONLY (Mini ↔ pocket), AFTER
        // the realignment nudge has settled (its downhill move is its own,
        // noticed, decision — PR #239 review) and BEFORE the memory floor. On
        // `.askFirst` the app sits on the settled tier (Mini, unready here) and the
        // readiness gate carries the offer; accepting goes through selectBrain.
        let settled = realigned?.tier ?? decoded
        let afmEased: BrainTier
        switch BrainRestoreConsent.resolve(
            persisted: settled,
            eased: settled.easedToOfferedMini(afm: Self.afmAvailabilityAtLaunch),
            // On disk = something this tier can load without a download: its weights complete, or its
            // predecessor until the update is taken (WeightsRefresh).
            staged: { [brainInventory] tier in
                Self.weightsResolution(for: tier, inventory: brainInventory)?.isOnDisk ?? false
            }
        ) {
        case let .warm(tier):
            afmEased = tier
        case let .askFirst(offer, keep):
            afmEased = keep
            // The OFFER must clear the memory floor too, or the button invites a
            // download the device can never run (PR #239 review). No floor for
            // pocket on the Mac today; the guard keeps both shells identical.
            if BrainTier.selectableOrEased(offer, forPhysicalMemoryGB: physicalMemoryGB) == offer {
                pendingBrainDownloadOffer = offer
                frontTierLog.notice("restore: \(offer.rawValue, privacy: .public) needs a download — offered, not started (#237)")
            }
        }
        let brain = BrainTier.selectableOrEased(afmEased, forPhysicalMemoryGB: physicalMemoryGB)
        if let raw = BrainRestoreConsent.recording(stored: storedBrainRaw, restored: brain) {
            UserDefaults.standard.set(raw, forKey: Self.selectedBrainKey)
        }
        selectedBrain = brain
        // Held rather than shown: the notice auto-clears after 6s and init runs
        // before there's a window to read it in. Flushed from runStartupMaintenance.
        pendingFrontTierNotice = realigned?.notice

        // Generation IS swappable. The façade forwards to whichever backend the
        // brain selects; AFM is Mini + the fallback, the MLX slot is Lil/Big. The
        // slot starts on the chosen brain's model (or Big's, when Mini is active and
        // MLX isn't needed yet) so switching Lil↔Big just re-points the slot.
        let runtimeForBrain: RuntimeOption =
            brain.backing == .appleFoundationModels ? .appleFoundationModels : .mlx
        let selection = RuntimeSelectionBox(runtimeForBrain)
        runtimeSelection = selection
        // prewarmsBetweenTurns: after each Mini generation the provider arms a
        // fresh prewarmed session, so a conversation's turns 2+ never pay
        // cold-start. The INITIAL arm rides warmUpSelectedBrainOnLaunch /
        // refreshInterimBridge — the points where Mini becomes likely to serve.
        // prewarmsPromptPrefix: the prewarm also processes the ReAct head the next
        // turn begins with (AFMPrefixPrewarm; `-afm.prefixPrewarm NO` turns it off).
        let afm = AppleFoundationModelsProvider(
            prewarmsBetweenTurns: true,
            prewarmsPromptPrefix: AFMPrefixPrewarm.isEnabled(in: .standard)
        )
        afmProvider = afm
        // The repo each tier loads now (WeightsRefresh): never the bare id, which would fetch an update unasked.
        let initialMLXModelID = Self.weightsResolution(for: brain, inventory: brainInventory)?.loadID
            ?? Self.weightsResolution(for: .big, inventory: brainInventory)?.loadID ?? ""
        // Generation cap follows the tier whose MODEL fills the slot (Big's when
        // Mini is active), not the selected brain: on a rotating-KV tier an
        // uncapped decode crosses the 8192 window mid-answer and silently
        // rotates the persona/grounding head out.
        let slotTier = brain.mlxModelID != nil ? brain : BrainTier.big
        Self.retireAuditions()
        let mlxBrain = Self.makeMLXBrain(
            for: slotTier,
            stockModelID: initialMLXModelID,
            maxTokens: HistoryBudgetPolicy.generationTokenCap(
                for: slotTier, defaultCap: MLXBrainProvider.defaultMaxTokens
            ),
            // With Mini selected this slot is built for Big but never loaded (#452 review).
            live: AuditionSelection.recordsPendingLoad(selectedIsMLX: brain.mlxModelID != nil, buildingSelected: true)
        )
        currentMLXProvider = mlxBrain
        let mlxSlot = SwappableInferenceProvider(mlxBrain)
        swappableMLX = mlxSlot
        let runtimeProvider = RuntimeInferenceProvider(
            selection: selection,
            interimOverride: interimRuntimeOverride,
            backends: [
                .appleFoundationModels: afm,
                .mlx: mlxSlot,
            ],
            fallback: afm
        )
        provider = runtimeProvider
        // Capture the review model (already default-initialised) rather than self —
        // self isn't fully initialised here. The agent's open_link tool routes a
        // link into the panel on the MainActor.
        let review = review
        let scriptProposals = scriptProposals
        responder = Self.makeAgentResponder(
            store: store,
            embedder: swappable,
            provider: runtimeProvider,
            onOpenLink: { url in
                Task { @MainActor in review.open(url: url) }
            },
            deepDelegation: deepDelegationHook,
            scriptExecution: ScriptExecutionHook(
                runner: UserScriptRunner(),
                approvals: KeychainScriptApprovalStore(),
                onPropose: { proposal in
                    Task { @MainActor in scriptProposals.pending = proposal }
                }
            ),
            contextSenses: .live,
            recentActivity: recentActivityHook,
            ageBandProvider: Self.ageBandProvider,
            // Cool Head's line (#697): only this responder takes it (AppEnvironment+ChatHistory).
            turnNoteProvider: { Self.coolHeadNote.withLock { $0.take() } },
            openingFactsProvider: { [interimRuntimeOverride] in
                Self.openingFacts(miniIsStandingIn: interimRuntimeOverride.value != nil)
            }
        )

        // TTS seam: Built-in Apple voice wrapped in a swappable façade so the
        // premium Kokoro tier can drop in without rebuilding any caller.
        builtinSpeech = AVSpeechProvider()
        // The renderer is built here, not left to KokoroSpeechProvider's default,
        // so the voice character stays switchable at runtime (Settings) instead of
        // being frozen into a provider we'd have to rebuild — engine, taps and all —
        // to change how M1K3 sounds.
        let renderer = EffectfulSpeechProvider(
            chain: VoiceCharacter(
                persisted: UserDefaults.standard.string(forKey: Self.voiceCharacterKey)
            ).chain
        )
        voiceRenderer = renderer
        kokoro = KokoroSpeechProvider(renderer: renderer)
        speech = SwappableSpeechProvider(builtinSpeech)
        // Built-in is the best installed voice for this locale, never the compact
        // default when a better one exists (#584). nil = leave the system default.
        // Off the main actor: the voice catalogue read is a launch-path cost, and
        // the providers' setters are lock-guarded; a line spoken before it lands
        // (well under onboarding's first words) uses the default.
        Task.detached(priority: .userInitiated) { [builtinSpeech = self.builtinSpeech] in
            let builtinVoice = BestSystemVoice.pick(voices: SystemVoices.installed(), locale: .current)
            builtinSpeech.defaultVoiceIdentifier = builtinVoice
            renderer.defaultVoiceIdentifier = builtinVoice
            Logger(subsystem: "app.m1k3", category: "voice")
                .notice("built-in voice: \(builtinVoice ?? "system default", privacy: .public)")
        }
        selectedVoiceTier = VoiceTierRestore.restoredTier(
            persisted: UserDefaults.standard.string(forKey: Self.selectedVoiceTierKey)
        )

        // Voice input: WhisperKit first (better accuracy, but unavailable until
        // its model loads), Apple Speech as the always-on fallback. So dictation
        // works on Apple Speech day one and upgrades to WhisperKit on demand.
        let whisperDownloadBase = url.deletingLastPathComponent()
        let whisperVariant = Self.resolveWhisperVariant(downloadBase: whisperDownloadBase)
        selectedWhisperModel = whisperVariant
        whisperKit = WhisperKitProvider(model: whisperVariant.modelID, downloadBase: whisperDownloadBase)
        // The screengrab harness listens through an open mic that needs no TCC
        // grant (a permission sheet would land in the frame) — see +Screengrab.
        transcription = TranscriptionRouter(
            providers: Self.screengrabTranscriber().map { [$0] } ?? [whisperKit, AppleSpeechTranscriber(locale: SpeechLocalePolicy.forThisApp)]
        )
        batchTranscriber = WhisperKitBatchTranscriber(
            model: whisperVariant.modelID, downloadBase: whisperDownloadBase
        )

        let documentIngester = DocumentIngester(store: store, embedder: embedder)
        ingester = documentIngester
        // Multi-conversation history (GRDB) + auto-titling via the routed
        // provider; the legacy transcript.json imports once (factory runs the
        // migrator BEFORE init so resume-most-recent finds the import).
        let chatHistory = Self.makeChatHistoryStore(in: url.deletingLastPathComponent())
        // Screengrab harness: the hero conversation must exist BEFORE the
        // session's resume-most-recent read below (AppEnvironment+Screengrab).
        Self.seedScreengrabHistory(into: chatHistory, root: url.deletingLastPathComponent())
        let onDistillWrite = OSAllocatedUnfairLock<(@Sendable ([String]) -> Void)?>(initialState: nil)
        chat = ChatSession(
            responder: responder,
            history: chatHistory,
            titler: ProviderConversationTitler(provider: runtimeProvider),
            distillation: Self.makeMemoryDistillation(
                store: store,
                embedder: swappable,
                ingester: documentIngester,
                fallback: runtimeProvider,
                // Wire the graph seam so distilled facts ALSO populate the temporal
                // memory graph (was corpus-only — the empty-graph root cause).
                graph: memoryStore.map { DistilledFactGraphAdapter(store: $0) as any DistilledFactGraphWriting },
                // #699: a slice that wrote facts may have changed the user's stated style;
                // the next system prompt carries the re-read.
                didWrite: { [memoryStore] _ in Self.refreshUserStyle(from: memoryStore) },
                onWriteTitles: { titles in
                    onDistillWrite.withLock { $0 }?(titles)
                }
            ),
            autoCaptureEnabled: { Self.memoryAutoCaptureEnabled() },
            // The rolling distillation trigger follows the replay window in effect (#629).
            replayTurns: { Self.liveHistoryBudget().minimumKeptTurns }
        )

        // Calls: encrypted-at-rest store (key from the Keychain), indexed into the
        // same knowledge graph, summarised by AFM (quick) + the active runtime (deep).
        let callsURL = url.deletingLastPathComponent().appendingPathComponent("calls.sqlite")
        callPersistence = Self.makeCallPersistence(at: callsURL)
        callIngester = CallIngester(store: store, embedder: embedder)
        // Summaries run WITHOUT the chat persona: carried into a summary, Mini
        // recited its system prompt into the stored overview (4 of 5 calls in
        // CallSummaryLiveEvalTests). The pipeline sets neutral instructions on
        // every call (MLX and AFM both honour them); the quick tier's own session
        // also skips the chat prewarm. The leak check is the backstop.
        let summaryAFM = AppleFoundationModelsProvider(instructions: { SummarizationPipeline.neutralInstructions })
        callSummarizer = SummarizationPipeline(
            quickProvider: summaryAFM,
            deepProvider: RuntimeInferenceProvider(
                selection: selection,
                interimOverride: interimRuntimeOverride,
                backends: [.appleFoundationModels: summaryAFM, .mlx: mlxSlot],
                fallback: summaryAFM
            ),
            leaks: { PersonaLeakGuard.leaks($0) }
        )
        recordingsDir = url.deletingLastPathComponent().appendingPathComponent("recordings", isDirectory: true)
        try? FileManager.default.createDirectory(at: recordingsDir, withIntermediateDirectories: true)

        refreshCounts()
        // Mini's window is this device's (MiniContextWindow), recorded HERE in
        // init — synchronously, before any turn can run (a fast MCP or restored
        // turn would otherwise race the maintenance Task and budget at the
        // floor). A cheap property read; nil (no AFM) keeps the 4,096 floor.
        AppleFoundationModelsProvider.recordDeviceContextWindow()
        Task { await self.runStartupMaintenance() }
        seedScreengrabKnowledgeIfActive(root: url.deletingLastPathComponent())

        // Wire avatar + word highlight ↔ speech after all stored properties are
        // initialized (see the Voice output extension).
        wireSpeechCallbacks()
        // Late-bind delegate_deep's handler (the tool was built above, before
        // self existed). Weak: the tool must never keep the environment alive.
        deepDelegationHook.install { [weak self] task in
            guard let self else { return "Error: M1K3 is shutting down." }
            return await startDeepDelegation(task)
        }
        // Same late binding for recent_activity: the stores exist now.
        recentActivityHook.install(LiveActivityReader(
            conversations: { [chat] in chat.conversationSummaries() },
            memoryStore: memoryStore, conversationLog: conversationLog,
            heartbeatStore: heartbeatStore, todoStore: todoStore
        ))
        Self.resetVoiceModeFlagAtLaunch()
        mcpHost = MCPHostController(environment: self)
        mcpHost.startIfEnabled()
        brainServe = BrainServeController(environment: self)
        brainServe.startIfEnabled()
        localAPI = LocalAPIController(environment: self)
        localAPI.startIfEnabled()
        menuBarAsk = MenuBarAsk(environment: self)
        // The OPEN TODOS grounding snapshot: rendered once here and after
        // every write — the responder only ever reads it.
        Task { await refreshTodoGrounding() }
        // Cheap + synchronous (registration only) — see AppEnvironment+MetricKit.swift.
        startMetricKitCollection()
        // The heartbeat's coarse check loop (no-op while the toggle is off) —
        // see AppEnvironment+Heartbeat.swift.
        startHeartbeatLoop()

        // Stamp each answer with the brain that rendered it — full feedback
        // traceability (set here, post-init, so the weak-self capture is sound;
        // invoked only at answer-finalization). Reads the @Observable selection.
        chat.residentBrainName = { [weak self] in self?.selectedBrain.displayName }
        // Caption memory: a deleted chat forgets its Photo memories; a remember refreshes counts and pockets a beat.
        avatar.onPocket = { [weak self] in self?.soundEffects.play(.save) }
        let avatarRef = avatar
        let distillHandler: @Sendable ([String]) -> Void = { [weak avatarRef] titles in
            Task { @MainActor in avatarRef?.noteOwnMemoryPocketed(title: titles.first) }
        }
        onDistillWrite.withLock { $0 = distillHandler }
        photoMemory.onChange = { [weak self] in self?.refreshCounts() }
        photoMemory.onRemember = { [weak self] caption in
            self?.avatar.noteOwnMemoryPocketed(title: caption)
        }
        chat.onAttachmentsDiscarded = { [weak self] in self?.photoMemory.forget($0) }
        // Someone said they want to die: no "Enjoying M1K3?" for the same quiet days a crash gets.
        chat.onHardMoment = { [reviewLedger] in reviewLedger.recordCrash(at: Date()) }

        // Warm a restored MLX brain (Lil/Big) on launch so it's ready to answer;
        // Mini (Apple) needs nothing. Setting selectedRuntime drives the existing
        // preload path + the progress UI. No-op/fast once the weights are cached.
        if brain.mlxModelID != nil {
            selectedRuntime = .mlx
        }

        // Restore M1K3 Voice only if it was chosen AND already staged — never kick
        // a silent ~192 MB re-download on launch.
        // …and after the brain: the Kokoro graph compile (31 s on 2026-10-20) ran beside Big's load and the swap to
        // Lil. It waits for an MLX brain to settle (`BrainSwitcher.launchVoiceRestoreMayStart`), capped at 90 s.
        if VoiceTierRestore.shouldRestore(selected: selectedVoiceTier, modelStaged: kokoro.isModelStaged) {
            Task { [weak self] in
                let deadline = ContinuousClock.now + .seconds(90)
                while let self, !BrainSwitcher.launchVoiceRestoreMayStart(
                    brainIsMLX: selectedRuntime == .mlx || selectedBrain.mlxModelID != nil, load: modelLoad
                ), ContinuousClock.now < deadline {
                    try? await Task.sleep(for: .milliseconds(500))
                }
                _ = self?.prepareM1K3Voice()
            }
        }

        // Restore WhisperKit voice input the same way — only if the user upgraded to
        // it AND the model is on disk (else stay on Apple Speech rather than trigger
        // a silent ~142 MB re-download).
        if UserDefaults.standard.bool(forKey: Self.whisperEnabledKey), whisperKit.isModelDownloaded {
            Task { await enableWhisperKit() }
        }

        // Same restore for batch CALL transcription — without it the setting reverted
        // to OFF every launch and recorded calls parked silently (the bug Kev hit).
        // Then recover any recordings parked in a prior session: if the restore made
        // transcription ready they transcribe now; otherwise the user sees how many
        // are waiting. Chained so recovery sees the restored availability.
        Task {
            await restoreCallTranscriptionIfEnabled()
            await recoverParkedRecordings()
        }
    }

    /// Ingest a user-selected / dropped file (PDF or text) into the store.
    func ingest(url: URL) async {
        isIngesting = true
        defer { isIngesting = false }

        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }

        let title = url.deletingPathExtension().lastPathComponent
        let token = UUID()
        ingestingToken = token
        defer { if ingestingToken == token { ingestingToken = nil } }
        do {
            // The ingester reads the file itself, off the main actor: a big PDF used to block this thread
            // for the whole read, before "Reading it now…" could draw. A scanned PDF's pages are read on
            // the device (Vision); the banner follows along.
            let result = try await ingester.ingest(
                fileURL: url, title: title, sourceRef: url.absoluteString,
                progress: { [weak self] step in
                    Task { @MainActor in
                        guard let self, self.ingestingToken == token else { return }
                        self.lastIngestFailed = false
                        self.lastIngestStatus = IngestStatusCopy.reading(title: title, step)
                    }
                }
            )
            if ingestingToken == token { ingestingToken = nil }
            let dedup = result.wasDeduped ? " (already indexed)" : ""
            let scans = IngestStatusCopy.scanNote(result.scans).map { " " + $0 } ?? ""
            lastIngestStatus = "Indexed “\(title)” — \(result.chunkCount) chunks\(dedup).\(scans)\(spotlightTipIfDue())"
            lastIngestedTitle = title
            lastIngestFailed = false
            refreshCounts()
            scheduleIngestStatusDismissal(of: lastIngestStatus)
            if !result.wasDeduped { await spotlightDonate(itemID: result.itemID) }
        } catch {
            // Failures deliberately do NOT auto-dismiss — a failed drop must
            // stay visible until the next ingest replaces it (the banner
            // pierces the greeting-card suppression for the same reason).
            if ingestingToken == token { ingestingToken = nil }
            lastIngestStatus = "Couldn’t index “\(title)”: \(error.localizedDescription)"
            lastIngestFailed = true
        }
    }

    /// Success banners are a moment, not a fixture: auto-clear after a beat.
    /// Compare-and-clear so a newer ingest's status is never clobbered by an
    /// older banner's timer. Also the fix for the stale-resurrection bug: the
    /// banner is suppressed while the GreetingCard is up, so an uncleared
    /// status would POP UP when the first sent message retires the card —
    /// after the moment has passed — and then never leave.
    private func scheduleIngestStatusDismissal(of status: String?, after seconds: Double = 8) {
        Task { [weak self] in
            try? await Task.sleep(for: .seconds(seconds))
            guard let self, !self.lastIngestFailed, lastIngestStatus == status else { return }
            lastIngestStatus = nil
        }
    }

    /// The Send button's Stop face (hit list 2026-09-08): cut the streaming
    /// answer short, and with it anything auto-speak was about to say — a
    /// stopped answer that keeps talking is the one thing "stop" must not do.
    /// ChatSession keeps what streamed (marked `interrupted`); `send` returns
    /// normally and resets the avatar on its own way out.
    func stopResponding() {
        guard chat.isResponding else { return }
        chat.stopResponding()
        cancelAutoSpeak()
        Task { await stopSpeaking() }
    }

    /// Send a user message: drives avatar thinking → generating → idle, then
    /// hands off to ChatSession. The speech delegate handles the speaking→idle
    /// transition if the user taps Speak on the response.
    /// The façade's read seam (`TextReading`), when the ACTIVE brain can read on this Mac. The façade
    /// always conforms, so the window says it: Brain at Home and Private Cloud read in 0 tokens.
    var reader: (any TextReading)? {
        guard let reader = provider as? TextReading, reader.readContextTokens > 0 else { return nil }
        return reader
    }

    /// Read one text and answer one question about it, on this Mac (`ChatSession.read`):
    /// instructions only, no persona, no tools, display-only. False when it could not start (the
    /// brain changed, or a turn is in flight): the caller hands the words and the file back.
    func read(_ question: String, source: ReadSource) async -> Bool {
        // A turn in flight refuses before the pause, so a refused read never stalls Brain at Home
        // or the Local API for nothing (the #833 review nit).
        guard isReady, !chat.isResponding, let reader else { return false }
        brainServe?.preemptForLocalTurn()
        localAPI?.preemptForLocalTurn()
        return await chat.read(question, source: source, reader: reader)
    }

    /// Another question about the last read's text (`ChatSession.readAgain`). False as for `read`.
    func readAgain(_ question: String) async -> Bool {
        guard isReady, !chat.isResponding, chat.lastRead != nil, let reader else { return false }
        brainServe?.preemptForLocalTurn()
        localAPI?.preemptForLocalTurn()
        return await chat.readAgain(question, reader: reader)
    }

    /// "Keep this": file a read's text in Documents, where search and grounding can find it.
    /// The user's choice is the consent; a read is never kept on its own.
    /// True when the text is in Documents (newly, or already).
    @discardableResult
    func keep(_ source: ReadSource) async -> Bool {
        isIngesting = true
        defer { isIngesting = false }
        do {
            let result = try await ingester.ingest(title: source.title, text: source.text)
            lastIngestStatus = source.keptStatus(chunkCount: result.chunkCount, deduped: result.wasDeduped)
            lastIngestedTitle = source.title
            lastIngestFailed = false
            refreshCounts()
            scheduleIngestStatusDismissal(of: lastIngestStatus)
            if !result.wasDeduped { await spotlightDonate(itemID: result.itemID) }
            return true
        } catch {
            lastIngestStatus = "Couldn’t keep “\(source.title)”: \(error.localizedDescription)"
            lastIngestFailed = true
            return false
        }
    }

    func send(_ text: String, images: [ImageAttachment] = []) async {
        // Backstop: never run a turn before the active brain is loaded into memory.
        // The chat surface already gates this (canSend + the readiness overlay), but
        // other entry points funnel here too — the menu-bar "Continue in chat", or a
        // dictation that finishes just as readiness flips — so one guard protects them
        // all. (The dedicated ask paths — MenuBarAsk, MCP — guard themselves.)
        // A turn already streaming is refused HERE, before anything below runs. `ChatSession.send` drops a second
        // send by itself, but this function would carry on as if a turn had finished: auto-route could release the
        // brain that is mid-answer, and the post-turn block would read the half-streamed message (artifact panel,
        // struggle signals, avatar to idle). Callers gate too; this is the one guard none of them can forget.
        guard isReady, !chat.isResponding else { return }
        // Auto-routing (opt-in) picks the brain per the ladder before the turn.
        // No-op when off or when the pick is unchanged, so the default path is intact.
        applyAutoRouteIfEnabled()
        // Prudent compute (always on, 2026-07-13): fold this turn's thermal/low-power
        // pressure into the cool-head state so the agent loop eases off when the Mac
        // runs hot. Never swaps the brain.
        applyCoolHead()
        // Local preempts remote (Brain at Home, audit S2): the person at THIS
        // keyboard outranks a paired device's in-flight stream.
        brainServe?.preemptForLocalTurn()
        localAPI?.preemptForLocalTurn() // the person at the Mac outranks a Local API caller too
        let clock = ContinuousClock()
        let started = clock.now
        avatar.setActivity(.thinking)
        // After a brief pause (RAG lookup), advance to .generating so Sparrow
        // bounces while the LLM streams. Self-cancelling if the response is fast.
        let advance = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .milliseconds(600))
            // "The Tell": a turn that announced a think holds the thinking pose until the answer's first words,
            // instead of miming speech through a ~35 s think. Every other turn advances as before.
            while !Task.isCancelled, self?.chat.messages.last?.thinkAside != nil {
                try? await Task.sleep(for: .milliseconds(150))
            }
            guard let self else { return }
            if case .thinking = avatar.state.activity {
                avatar.setActivity(.generating)
            }
        }
        // Auto-speak rides the same streaming message this send is about to
        // create — begin BEFORE the send so the baseline pins this turn.
        beginAutoSpeakSession()
        await chat.send(text, images: images)
        advance.cancel()
        // A failed turn earns the error earcon (the gate mutes it if M1K3 is
        // mid-speech, which a failure here never is).
        // A stop with nothing streamed removes the assistant bubble, so
        // `messages.last` can be the user's OWN question (review 2, #249 —
        // the never-read-messages.last rule from AppEnvironment+AutoSpeak).
        // Only an assistant row is an answer.
        let answer = chat.messages.last.flatMap { $0.role == .assistant ? $0 : nil }
        let answerFailed: Bool
        if case .failed? = answer?.status {
            answerFailed = true
            soundEffects.play(.error)
        } else if let answer {
            answerFailed = false
            // A stopped answer is finished-if-short for the transcript, but not
            // for the side effects: no landing chime, a truncated code block is
            // no artifact, and a turn the user cut short earns no "finished"
            // ping (review 3, #249).
            if answer.interrupted != true {
                // The answer is home — a settled resolve to the tonic. Muted by the
                // gate while auto-speak is mid-sentence, so it only sounds when the
                // finish is otherwise silent.
                if !chat.isHoldingCrisis { soundEffects.play(.answerLanded) }
                surfaceCodeArtifact(from: answer.text)
                // Successful answer: ping if the user tabbed away during a long think
                // (opt-in, backgrounded-only — the policy decides). Failures don't ping.
                await maybeNotifyTurnFinished(
                    duration: clock.now - started,
                    appActive: NSApplication.shared.isActive
                )
            }
        } else {
            answerFailed = false // stopped before a token — nothing to surface, nothing to ping
        }
        // Nothing is offered or counted beside someone's hardest moment (`CrisisReply`).
        if chat.isHoldingCrisis, !answerFailed {
            if case .speaking = avatar.state.activity {} else { avatar.resetToIdle() }
            return
        }
        // The between-turns beat for the capability ladder: failures and
        // long/capped turns count as felt struggles (which can re-arm a parked
        // offer); a successful answer may raise the offer or complete a
        // consented staged swap at this idle moment.
        let metrics = answer?.metrics
        // Same explicit defaultCap as the provider construction sites — the
        // composition root passes the MLX truth instead of trusting the
        // policy's mirrored literal (review nit on #22; the 116-F1 test
        // still pins the mirror for everyone else).
        let cap = HistoryBudgetPolicy.generationTokenCap(
            for: selectedBrain, defaultCap: MLXBrainProvider.defaultMaxTokens
        )
        evaluateBrainUpgradeAfterAnswer(
            questionCharacters: text.count,
            answerFailed: answerFailed,
            generationHitTokenCap: metrics.map { $0.generationTokens >= cap } ?? false
        )
        // The intro invitation rides the same beat but only counts wins — as
        // does the rating ask (ContentView consumes it when it's earned).
        if !answerFailed {
            evaluateIntroductionOfferAfterAnswer()
            // A stopped answer persists as .complete + interrupted — not a win.
            if ReviewPromptPolicy.isWin(answerFailed: false, interrupted: answer?.interrupted == true) {
                reviewLedger.recordCompletedTurn()
            }
        }
        // A failed turn shows distress on the companion (Fear / the fox's Run) for a
        // beat, then settles — `.error` was never set anywhere, so Fear was
        // unreachable and a failure only earned the earcon.
        if answerFailed {
            avatar.setActivity(.error)
            // One settle at a time: a second failure inside the window must not be
            // cut short by the first one's timer (review, #469).
            distressSettle?.cancel()
            distressSettle = Task { @MainActor [weak self] in
                try? await Task.sleep(for: Self.avatarDistressDuration)
                guard !Task.isCancelled else { return }
                // Only settle OUR error: a new turn already moved the avatar on.
                if self?.avatar.state.activity == .error { self?.avatar.resetToIdle() }
            }
            return
        }
        // Only reset to idle if the avatar isn't already in a speaking state
        // (e.g. auto-TTS path sets .speaking before we return here).
        if case .speaking = avatar.state.activity { return }
        avatar.resetToIdle()
    }

    /// How long a failed turn's distress beat shows before the avatar settles to idle.
    static let avatarDistressDuration: Duration = .seconds(3)
    /// The pending settle after a failed turn's distress beat (cancelled by the next).
    @ObservationIgnored private var distressSettle: Task<Void, Never>?

    private func surfaceCodeArtifact(from responseText: String) {
        // The page the answer made opens by itself (any route: typed, voice); plain code waits for
        // its Open button. Before 1.6 this took `artifacts.first` and only the typed route called it.
        guard let artifact = ArtifactOpenPolicy.autoOpen(inAnswer: responseText) else { return }
        review.open(artifact: artifact)
        // Documents the model wrapped in <artifact> tags now live in the panel —
        // replace the raw tag blocks in the bubble with a breadcrumb. No-op when the
        // artifact came from a fenced block (those stay inline, as code always has).
        chat.stripArtifactTagsFromLastMessage()
    }

    /// A voice turn's answer has landed: open the page it made, like a typed turn does. Only the answer THIS
    /// send produced counts (`previousLastID` is the transcript's last message before it): a send that returned
    /// at once (a barge-in superseded it) leaves the previous answer, or one still streaming, as `messages.last`,
    /// and that must neither re-open a closed page nor open a truncated one.
    func surfaceLandedAnswerArtifact(after previousLastID: UUID?) {
        guard let answer = LandedAnswer.completed(
            in: chat.messages, after: previousLastID, isResponding: chat.isResponding
        ) else { return }
        surfaceCodeArtifact(from: answer.text)
    }

    /// A code block's Open button: that block, beside the chat.
    func openCodeBlock(language: String?, code: String) {
        guard let artifact = ArtifactOpenPolicy.artifact(language: language, code: code) else { return }
        review.open(artifact: artifact)
    }

    // speak/stopSpeaking/wireSpeechCallbacks live in AppEnvironment+VoiceMode.swift
    // (relocated to keep this class body under SwiftLint's ceilings).

    // MARK: - Voice input

    /// Whether any recogniser can serve right now (WhisperKit-if-loaded, else
    /// Apple Speech). Drives the mic button's enabled state.
    var canDictate: Bool {
        transcription.activeProvider != nil
    }

    /// The engine voice input would currently use, for the Settings label.
    var activeTranscriberName: String {
        transcription.activeProviderName ?? "Unavailable"
    }

    /// The WhisperKit tier to build at launch: an explicit pick wins, else keep an
    /// already-downloaded model rather than silently switch a returning user to the
    /// new `small.en` default (a fresh ~480 MB download). Pure decision in
    /// `WhisperModelVariant.resolve`; this just supplies the real on-disk check.
    private static func resolveWhisperVariant(downloadBase: URL) -> WhisperModelVariant {
        WhisperModelVariant.resolve(
            stored: UserDefaults.standard.string(forKey: whisperModelKey),
            isInstalled: { WhisperKitProvider.isModelDownloaded(model: $0.modelID, downloadBase: downloadBase) }
        )
    }

    /// Choose the WhisperKit accuracy tier. Persisted; the provider is built from
    /// this in `init`, so the change takes effect on the next launch (the live
    /// router is immutable — a runtime hot-swap is a deliberate future follow-up).
    func selectWhisperModel(_ variant: WhisperModelVariant) {
        guard variant != selectedWhisperModel else { return }
        selectedWhisperModel = variant
        UserDefaults.standard.set(variant.modelID, forKey: Self.whisperModelKey)
    }

    /// Whether the live WhisperKit STT engine is loaded and currently serving
    /// (vs the always-available Apple Speech fallback). Voice mode reads this to
    /// decide whether to kick a WhisperKit load on entry — the better engine, and
    /// the home of the `[Music]`/`[BLANK_AUDIO]` cleaning.
    var isWhisperKitActive: Bool {
        whisperKit.isAvailable
    }

    /// The sharper-ears model was deleted from Settings > Brains & downloads (N2): only now,
    /// with the files gone, stop the launch path from restoring it, and drop the stale state.
    func whisperModelRemoved() {
        UserDefaults.standard.set(false, forKey: Self.whisperEnabledKey)
        whisperLoad = .idle
    }

    /// Download + load WhisperKit's model so voice input upgrades from Apple
    /// Speech to WhisperKit (the router prefers it once available).
    func enableWhisperKit() async {
        guard !isPreparingWhisper else { return }
        isPreparingWhisper = true
        // Indeterminate until the provider reports a real download fraction (below);
        // never a bar stuck at 5% mislabelled as a download.
        whisperLoad = .preparing
        do {
            // Real download progress (the provider fetches a missing model itself, scaled into
            // 0.05 ... 0.9); past that it is the CoreML compile, which stays indeterminate.
            try await whisperKit.prepareModel { [weak self] fraction in
                Task { @MainActor in
                    guard let self, self.isPreparingWhisper else { return }
                    let finished = WhisperKitProvider.downloadFinishedProgress
                    if fraction > 0.05, fraction < finished {
                        self.whisperLoad = .progress((fraction - 0.05) / (finished - 0.05))
                    } else if fraction >= finished, fraction < 1 {
                        self.whisperLoad = .preparing
                    }
                }
            }
            isPreparingWhisper = false
            whisperLoad = .ready
            // Remember the upgrade so the next launch auto-loads WhisperKit instead
            // of silently dropping back to Apple Speech.
            UserDefaults.standard.set(true, forKey: Self.whisperEnabledKey)
        } catch {
            isPreparingWhisper = false
            whisperLoad = .failed(message: DownloadFailureCopy.message(for: error))
        }
    }

    /// Whether a downloaded-tier brain's weights are already on disk. Mini (Apple
    /// Foundation Models) has nothing to download, so it's never "downloaded" here.
    func isBrainDownloaded(_ tier: BrainTier) -> Bool {
        // Weights on disk for any repo in the tier's lineage (WeightsRefresh): Lil on its previous weights is
        // downloaded, so nothing gates it behind the update. A cheap read on purpose (one directory listing per
        // repo): view bodies call this on every progress tick, and `installState` walks a partial folder's size
        // (review catch, 2026-11-18). Which folder LOADS is the resolver's call, in selectBrain and the preload.
        tier.lineageMLXModelIDs.contains { brainInventory.isInstalled(modelID: $0) }
    }

    /// Accept the launch offer (#237): the tap this download was waiting for.
    func acceptPendingBrainDownloadOffer() {
        guard let offer = pendingBrainDownloadOffer else { return }
        selectBrain(offer)
    }

    /// Choose a brain: persist it, re-point the active provider, and (for Lil/Big)
    /// warm the model so onboarding / Settings show a real download bar. Mini is
    /// instant — Apple Foundation Models, no download.
    ///
    /// Returns `true` when the pick was the already-loaded no-op — `modelLoad`
    /// will NOT transition (it's already .ready), so a caller waiting on an
    /// onChange for readiness (onboarding's waking screen) must advance itself.
    @discardableResult
    func selectBrain(_ tier: BrainTier) -> Bool {
        // An explicit pick always wins over a restore-time offer (#237): a stale
        // offer must never resurface and re-route a brain the user chose.
        pendingBrainDownloadOffer = nil
        // Refuse a brain switch WHILE a deep dive is running on the MLX slot:
        // re-pointing `swappableMLX` (and loading a new model into it) under
        // the in-flight delegated generation both corrupts that run's provider
        // and spins a second MLX loop, breaking the one-decode-loop invariant
        // the whole delegate_deep design rests on (2026-07-25 review finding).
        // The dive you started on this brain finishes on it; switch after.
        if deepDelegationTaskLabel != nil {
            Self.brainLog.notice("selectBrain \(tier.rawValue, privacy: .public): refused — deep dive in flight")
            return true // no transition, same as the already-loaded no-op
        }
        // …and while Settings > Brains & downloads is deleting that tier's weights (B3).
        guard DownloadUsePolicy.mayLoad(tier, removing: removingBrainTiers) else {
            Self.brainLog.notice("selectBrain \(tier.rawValue, privacy: .public): refused — its weights are being removed")
            return true
        }
        // A brain switch is one of the few moments AFM availability can matter
        // afresh (e.g. the user just enabled Apple Intelligence and came back)
        // — drop the gate's snapshot so its next read re-probes live.
        invalidateBridgeAFMCache()
        // Already on this exact MLX brain and it's loaded — re-selecting would spin up
        // a fresh MLXBrainProvider (cold persona-KV prefix) and release the warm one,
        // repaying a multi-GB load + persona prefill for nothing. The predicate is
        // BrainSwitcher's (unit-pinned there): non-ready falls through so onboarding
        // "Try again" and first-wake re-attempt; Mini (no mlxModelID) is never guarded.
        if BrainSwitcher.reselectIsNoOp(
            tier: tier, selected: selectedBrain, load: modelLoad,
            loadedModelID: currentMLXProvider.sourceKey,
            // What the tier loads NOW (WeightsRefresh): after an update lands, a re-pick is the switch, not a no-op.
            expectedModelID: Self.auditionSourceKey(for: tier) ?? loadableModelID(for: tier)
        ) {
            Self.brainLog.notice("selectBrain \(tier.rawValue, privacy: .public): already loaded, no-op")
            // Defense-in-depth: keep the upgrade machine consistent even on the
            // no-op path, rather than relying on the policy's non-Mini
            // short-circuit staying total (an implicit cross-file coupling).
            recomputeBrainUpgradeState()
            return true
        }
        let loadable = loadableModelID(for: tier)
        Self.brainLog.notice("selectBrain \(tier.rawValue, privacy: .public): model=\(loadable ?? "appleFoundationModels", privacy: .public)")
        // Any switch abandons a pending audition load, a switch to Mini included: the
        // cancelled preload never settles, so nothing else would clear it (#452 review).
        AuditionSelection.clearPendingLoad()
        // Single writer to the Hub cache: any explicit brain change cancels the
        // background upgrade fetch FIRST (the partial snapshot survives and
        // resumes wherever it's next wanted). State recomputes below.
        cancelBrainUpgradeFetch()
        // …and the downloads manager's own fetch of THIS brain (same folder, same rule).
        cancelManagerBrainFetch(for: tier)
        selectedBrain = tier
        UserDefaults.standard.set(tier.rawValue, forKey: Self.selectedBrainKey)
        // Deliberately NOT writing hasChosenBrainKey here (removed 2026-07-03):
        // that key is the first-run WINDOW GATE, and M1K3App binds it via
        // @AppStorage — a write mid-download would swap HelloView/BrainPickerView
        // out from under their own progress UI. The gate is owned exclusively by
        // the onComplete closures in M1K3App (and routeToOnboardingBrainPicker /
        // Settings re-run for the false direction). Note the old write was also
        // unreachable on the no-op path above — the guard returns first.
        let oldMLX = currentMLXProvider
        // The outgoing brain's persona warm stops here: before 10-20 it ran on, prefilling Big's remaining palettes
        // for two minutes beside Lil's load (and pinning Big's weights while it did).
        cancelPersonaWarm()
        if let modelID = loadable {
            // Rotating-KV tiers get a capped decode so prefill + generation fit
            // the window together (see HistoryBudgetPolicy.rotatingGenerationTokenCap).
            let mlx = Self.makeMLXBrain(
                for: tier,
                stockModelID: modelID,
                maxTokens: HistoryBudgetPolicy.generationTokenCap(
                    for: tier, defaultCap: MLXBrainProvider.defaultMaxTokens
                )
            )
            currentMLXProvider = mlx
            swappableMLX.setProvider(mlx)
            selectedRuntime = .mlx // didSet warms it + streams progress
            // Retire the outgoing brain for good — off the main actor (the reclaim can wait on MLX's eval lock):
            // its loader refuses from here, so nothing can reload its weights, and they go once in-flight work ends.
            Task.detached(priority: .utility) { await oldMLX.retire() }
        } else {
            selectedRuntime = .appleFoundationModels // didSet clears the bar
            // Mini fronts, but the MLX slot keeps this provider (a dive or a switch back may still reach it).
            oldMLX.releaseMemory()
        }
        recomputeBrainUpgradeState()
        return false
    }

    /// Deep-link the next OnboardingView to the brain-picker step (the honest
    /// download UI: explicit Download button, per-tier progress, Try-again/Use-Mini
    /// fallback) instead of a silent in-place pull. Used by Settings "Change brain…"
    /// and the chat toolbar's brain switcher when a tier needs downloading — the
    /// actual brain write still happens via `selectBrain` inside onboarding. One
    /// home for the two-key dance so it can't drift between call sites.
    func routeToOnboardingBrainPicker() {
        // The picker will drive its own download — hand it sole ownership of
        // the Hub cache before the window swaps.
        cancelBrainUpgradeFetch()
        UserDefaults.standard.set(true, forKey: M1K3App.onboardingStartAtBrainKey)
        UserDefaults.standard.set(false, forKey: Self.hasChosenBrainKey)
    }

    /// Whether the selection is a brain that runs on MLX (the same reading `launchVoiceRestoreMayStart` takes).
    private var selectionIsMLX: Bool {
        selectedRuntime == .mlx || selectedBrain.mlxModelID != nil
    }

    /// What a preload frame for `mlx` may do now: the one place the frame asks, at each of its write sites.
    private func preloadCompletion(of mlx: MLXBrainProvider) -> BrainSwitcher.PreloadCompletion {
        BrainSwitcher.preloadCompletion(
            cancelled: Task.isCancelled, providerIsCurrent: mlx === currentMLXProvider, selectionIsMLX: selectionIsMLX
        )
    }

    /// Warm the current brain's MLX weights, folding download progress into
    /// `modelLoad` so the UI shows a real bar. Idempotent: returns fast once the
    /// model is cached. Runs off the main actor; progress hops back to update state.
    private func preloadGemma() async {
        // Re-entrancy: three launch paths call this (init's didSet, M1K3App, ContentView's .task — which re-fires on
        // every chat remount). Each used to run a full preload: re-zero the bar, front Mini, start another prefix
        // warm (2026-10-20). A provider already ready, or already loading, is left alone. Switching brains cancels
        // the prior warm-up first; on cancellation we write nothing — whoever is the current selection owns modelLoad.
        // Cancellation does not reach every frame: the launch warm is awaited directly (the app delegate, the chat
        // view's `.task`), so a switch has no task of theirs to cancel. A frame whose provider is no longer the
        // selection is superseded and writes nothing either (`BrainSwitcher.preloadCompletion`).
        // A run cancelled before it began (a fast .mlx → Mini flip) must not write a load state under Mini.
        guard !Task.isCancelled else { return }
        let mlx = currentMLXProvider
        let provider = ObjectIdentifier(mlx)
        if BrainSwitcher.preloadIsNoOp(
            load: modelLoad,
            readyProviderMatches: readyProvider == provider,
            inFlightForProvider: preloadOwner?.provider == provider
        ) {
            return
        }
        let token = UUID()
        preloadOwner = (provider, token)
        defer { if preloadOwner?.token == token { preloadOwner = nil } }
        // Dial-up "connecting…" hum only when weights aren't already cached —
        // i.e. a real download the user waits through, not the silent launch
        // re-warm of a brain already on disk (no modem screech on every launch).
        // The defer guarantees it stops on every exit: ready, cancel, or error.
        let willDownload = !isBrainDownloaded(selectedBrain)
        // On disk → "Preparing Lil…" with a spinner from the first frame: the local fast path reports no progress,
        // so a 0% start sat frozen through the whole load (Kev, 2026-10-20).
        modelLoad = ModelLoadState.loadStart(weightsOnDisk: !willDownload)
        // Courtesy window (Kev, 2026-08-30): the dial-up is a 15-second gag
        // over a minutes-long download — it plays its opening, then fades
        // itself out. The mute button's explicit unmute restarts it with NO
        // window (asking for it back means wanting the whole thing).
        if willDownload, dialUpSoundEnabled {
            soundEffects.startLoop(.dialup, courtesyWindow: .seconds(15))
        }
        defer { soundEffects.stopLoop(.dialup) }
        do {
            try await mlx.prepare { fraction in
                // Only apply while still downloading. A progress callback fired
                // near completion enqueues its main-actor hop *after* the `.ready`
                // write below; the guard makes that stale hop a no-op instead of
                // regressing the bar to 99% forever.
                Task { @MainActor in
                    // A superseded frame's fractions must not move the new brain's bar.
                    guard ObjectIdentifier(self.currentMLXProvider) == provider, self.selectionIsMLX else { return }
                    // While downloading, reflect the fraction. The moment the
                    // download completes (fraction reaches 1.0) the slow part
                    // begins — loading the weights into Metal, with no honest
                    // fraction — so switch to the indeterminate `.preparing`
                    // spinner instead of leaving a frozen "…100%" bar that reads
                    // as a blocked app.
                    if let next = self.modelLoad.applying(progress: fraction) {
                        self.modelLoad = next
                    }
                }
            }
            switch preloadCompletion(of: mlx) {
            case .abandoned:
                abandonPreload(token: token, provider: mlx)
                return
            case .superseded:
                // The selection moved on while this loaded (to another brain, or to Mini, which keeps this
                // provider but releases its memory). `.ready` here would open the gate over the new brain's
                // download, and the persona warm below would rebuild what the switch just released.
                Self.brainLog.notice("preload superseded [\(mlx.modelIdentifier, privacy: .public)]: wrote nothing")
                return
            case .ready:
                break
            }
            readyProvider = provider
            modelLoad = .ready
            // Ping "ready" only after a real download/load (not a cached warm),
            // and only if you've tabbed away — the same background-only gate as
            // the long-turn ping. appActive read here on the main actor.
            if willDownload {
                await maybeNotifyModelReady(
                    modelName: selectedBrain.displayName,
                    appActive: NSApplication.shared.isActive
                )
            }
            // The ping above can suspend (a backgrounded app asking the notification centre): ask again.
            guard preloadCompletion(of: mlx) == .ready else { return }
            warmPersonaPrefixAfterLoad(mlx)
        } catch is CancellationError {
            // Deliberately switched away mid-load — leave modelLoad to the current
            // selection (the didSet already cleared the bar).
            abandonPreload(token: token, provider: mlx)
        } catch {
            // A superseded frame's failure is not the current brain's: only the current, uncancelled frame reports.
            if preloadCompletion(of: mlx).mayWriteLoadState {
                // A 404/gated-repo/disk-full/checksum failure is non-transient, so
                // Retry never fires onRetry — it lands here and only set UI state.
                Self.brainLog.error("brain load failed [\(mlx.modelIdentifier, privacy: .public)]: \(error.localizedDescription, privacy: .public)")
                modelLoad = .failed(message: DownloadFailureCopy.knownMessage(for: error) ?? error.localizedDescription)
            }
        }
    }

    /// Post-load persona-prefix warm — `warmEmbedderOnLaunch`'s sibling for
    /// the OTHER half of the measured first-turn tax (embedder ~4.0 s; prefix
    /// build ~2.1 s on lil (2507) / **~8.5 s on big (12B)** — SelfTest
    /// EMBEDWARM/PREFIXWARM re-run 2026-07-31 post-reshuffle, evidence in
    /// scratch/eval-2026-07-31-prefixwarm/; the 12B build is ~2.6× the e4b-era
    /// figure, so this warm is far more load-bearing than first documented).
    /// Pre-builds the (persona × tools) KV the interactive
    /// chat's FIRST turn will ask for, in the background, behind the same
    /// thermal gate. Best-effort by design:
    /// - A turn racing the warm queues behind it on the ModelContainer, and can
    ///   wait out palettes it never uses (10-20: a plain turn sat behind the
    ///   headless and interactive builds). Token counts no longer queue there.
    /// - A web-toggle/persona change after the warm is a cache miss (the turn
    ///   builds inline, pre-warm behavior), never a wrong prefix — the cache
    ///   is keyed by (model × tools × persona).
    /// - ONE warm at a time, owned (`personaWarmLedger` + `personaWarmTask`): a
    ///   second request for the same provider is a no-op, a new provider
    ///   replaces it, and `selectBrain` / a dive's park cancel it. Before
    ///   2026-10-20 each call spawned its own fire-and-forget task (three per
    ///   load), and a swap left the outgoing brain's running — Big prefilled
    ///   two more palettes for two minutes beside Lil's load. A build already
    ///   in flight at the cancel finishes; the palettes after it don't start.
    /// Key parity with the live turn is structural, not aspirational: the tool
    /// list comes from the SAME `interactiveAgentTools` builder the responder
    /// consults each turn (callbacks are no-ops — only definitions render into
    /// the prefix), and the MLX side shares its key derivation with
    /// `makeToolTurnSession` (pinned in MLXPrefixInputsTests).
    /// Internal (not private): AppEnvironment+DeepDelegation re-warms the
    /// restored resident brain after an escalated dive releases the slot.
    func warmPersonaPrefixAfterLoad(_ mlx: MLXBrainProvider) {
        guard Self.backgroundWorkAllowed() else {
            // Hot right now (the model download itself can heat the Mac):
            // arm the cooldown retry, or this session would pay the inline
            // build on its first turn forever — the embedder sibling gets
            // the same recovery treatment (review fold, #27).
            armThermalRecovery()
            return
        }
        // Warm the prefixes that really exist (three since 2026-09-26, below).
        // Until 2026-08-12 this also warmed a palette nothing ever asks for: it passed onOpenLink but not
        // deepDelegation, while the live responder (AppEnvironment.swift:684)
        // always passes both — so the warmed key matched no caller and the ~2.1s
        // build was paid at launch AND again on the first chat turn AND again on
        // the first agent ask. Caught by reading two `persona prefix built` lines
        // in the unified log with different tool sets, not by any test: the key is
        // a fingerprint of the tool SET, and nothing checks that the set we warm
        // is a set anyone wants.
        //
        // THREE warms for the three live keys (PersonaPrefixCache holds three):
        // the plain no-tools prefix first — the one a tool turn's synthesis
        // fallback seeds from, never warmed before 2026-09-26, so each first
        // use built it inline and evicted a palette — then headless, then
        // interactive. Order still matters when something else takes a slot:
        // the last warm is MRU, and a person waiting on their first chat turn
        // beats an agent's first ask.
        let provider = ObjectIdentifier(mlx)
        switch personaWarmLedger.request(for: provider) {
        case .alreadyWarming:
            return
        case .replace:
            personaWarmTask?.cancel()
        case .start:
            break
        }
        // weak: a brain swap mid-warm must not have this task pin the OUTGOING
        // provider's multi-GB weights alive while the new brain's are loading.
        // (Weak alone never held: each `await mlx?.…` keeps a strong reference
        // for the whole call, and three overlapping warm tasks handed it on —
        // hence the ledger and the cancel.)
        let warm = Task.detached(priority: .utility) { [weak self, weak mlx, store, embedder, deepDelegationHook] in
            // The palette's availability facts are real I/O (a SQLite count, a
            // directory listing, IOKit once) — computed ONCE, here, off the
            // main actor, and shared by both palettes (review fold, #201).
            let availability = Self.paletteAvailability(store: store, ageBandProvider: Self.ageBandProvider)
            let headlessTools = Self.interactiveAgentTools(
                store: store, embedder: embedder,
                onHits: { _ in }, onOpenLink: nil,
                ageBandProvider: Self.ageBandProvider, availability: availability
            ).map(\.toolDefinition)
            let interactiveTools = Self.interactiveAgentTools(
                store: store, embedder: embedder,
                onHits: { _ in }, onOpenLink: { _ in }, deepDelegation: deepDelegationHook,
                scriptExecution: .forWarm, contextSenses: .forWarm, recentActivity: NullActivityReading(),
                ageBandProvider: Self.ageBandProvider, availability: availability
            ).map(\.toolDefinition)
            // Sequentially: one ModelContainer, and the coalescer only dedupes
            // IDENTICAL keys — two concurrent builds of different keys would just
            // queue on the actor anyway, with the loser's ordering unpredictable.
            // Checked between palettes, so a cancel stops at the next boundary.
            // Before each palette, wait while someone is being answered (#621): a build beside a live answer
            // cost Big a 19 s first word and then 5 tok/s instead of 25 (measured 2026-11-11).
            await PersonaWarmRun.run(
                [[], headlessTools, interactiveTools],
                beforeEach: {
                    await PersonaWarmYield.untilQuiet(busy: { await self?.someoneIsBeingAnswered() ?? false }).goesOn
                },
                shouldContinue: { !Task.isCancelled },
                warm: { tools in await mlx?.warmPersonaPrefix(tools: tools) }
            )
            // A cancelled warm was already cleared (cancel) or handed on (replace); only a finished one frees the
            // slot — a late cancelled exit must not clear a successor warming the same provider (the dive restore).
            guard !Task.isCancelled else { return }
            await MainActor.run { self?.personaWarmLedger.finished(provider) }
        }
        personaWarmTask = warm
    }

    /// A chat turn, an ask from the menu bar or MCP, a voice turn (from the first heard word), or a Local API
    /// call is under way right now. Voice mode being open with a quiet mic is not it.
    func someoneIsBeingAnswered() async -> Bool {
        if chat.isResponding || intelligenceAskInFlight || voiceLoop?.state.holdsTheBrain == true { return true }
        return await localAPI?.isAnswering() ?? false
    }

    /// A preload's caller was cancelled (a window closed mid-load) while it still owned the current brain's load:
    /// nobody else is driving `modelLoad`, so hand it back to `.idle` and the next caller (a remount, the gate's
    /// Retry) runs it again. A swap's cancel cleared the owner first, so it lands here as a no-op.
    private func abandonPreload(token: UUID, provider mlx: MLXBrainProvider) {
        guard preloadOwner?.token == token, mlx === currentMLXProvider, modelLoad.isActive else { return }
        modelLoad = .idle
    }

    /// Stop the running persona warm (a brain swap, a dive parking the front brain). A build already in flight
    /// finishes; the palettes after it never start.
    func cancelPersonaWarm() {
        personaWarmTask?.cancel()
        personaWarmTask = nil
        personaWarmLedger.cancel()
    }

    /// Switch the active embedder and re-embed the whole store so retrieval moves
    /// to (or back from) semantic MLX vectors. The choice persists; on failure the
    /// façade rolls back so query + stored vectors stay in the same space.
    func switchEmbeddings(toMLX useMLX: Bool) async {
        guard useMLX != usingMLXEmbeddings, !isReindexing else { return }
        isReindexing = true
        embeddingStatus = useMLX
            ? "Loading MLX embedder and rebuilding the index…"
            : "Rebuilding the index with the Hashing embedder…"
        downloadsLedger.embedderSwitching = useMLX
        downloadsLedger.embedderFraction = nil
        downloadsLedger.failures[.semanticMemory] = nil
        defer {
            isReindexing = false
            downloadsLedger.embedderSwitching = false
            downloadsLedger.embedderFraction = nil
            refreshDownloads()
        }

        let newEmbedder: any EmbeddingService = useMLX
            ? MLXEmbeddingService(onLoadProgress: { fraction in
                Task { @MainActor in
                    self.embeddingStatus = "Downloading embedder… \(Int((fraction * 100).rounded()))%"
                    self.downloadsLedger.embedderFraction = fraction
                }
            })
            : HashingEmbeddingService()
        embedder.setEmbedder(newEmbedder)
        // The graph's floors move with its vectors, in reindexMemoryGraphIfNeeded below.
        do {
            let count = try await store.reindexEmbeddings(
                using: newEmbedder,
                fingerprint: EmbeddingText.storeFingerprint(embedder: newEmbedder.fingerprint)
            )
            usingMLXEmbeddings = useMLX
            UserDefaults.standard.set(useMLX, forKey: Self.embedderPrefersMLXKey)
            let label = useMLX ? "MLX EmbeddingGemma 2" : "Hashing"
            Self.embedLog.notice("switched embeddings to \(label, privacy: .public), reindexed \(count) chunk(s)")
            embeddingStatus = String(AttributedString(localized: """
            Reindexed ^[\(count, format: .number.grouping(.never)) chunk](inflect: true) with \(label).
            """).characters)
        } catch {
            // Reindex writes atomically, so the store still matches the previous
            // embedder — roll the façade back to it.
            embedder.setEmbedder(usingMLXEmbeddings ? MLXEmbeddingService() : HashingEmbeddingService())
            // The graph's floors were never changed on this path: its vectors
            // are still in the stored space, and so are its bars.
            Self.embedLog.error("embedding switch failed, rolled back: \(error.localizedDescription, privacy: .public)")
            embeddingStatus = "Couldn’t switch embeddings: \(error.localizedDescription)"
            if useMLX { downloadsLedger.failures[.semanticMemory] = DownloadFailureCopy.message(for: error) }
        }
        MLXMemoryBudget.reclaim(label: "switchEmbeddings")
        // The graph's vectors live in the same embedding space — swap them too
        // (keyed on the same salted fingerprint, so a rollback above no-ops).
        await reindexMemoryGraphIfNeeded()
    }

    /// All indexed items, newest first, for the document manager — or one
    /// kind's slice (the memories surface passes `.memory`).
    func documents(kind: KnowledgeKind? = nil) -> [KnowledgeItem] {
        ((try? store.allItems(kind: kind)) ?? []).sorted { $0.createdAt > $1.createdAt }
    }

    /// Chunk count per item (shown in the document list): one grouped query for the whole list.
    func chunkCounts() -> [UUID: Int] {
        (try? store.chunkCounts()) ?? [:]
    }

    /// Delete an item and everything it owns; refresh the counts.
    @discardableResult
    func deleteDocument(id: UUID) -> Bool {
        let deleted = (try? store.deleteItem(id: id)) ?? false
        if deleted {
            refreshCounts()
            // A delete must never leave a ⌘Space ghost — deindex regardless
            // of the Spotlight toggle (always safe, cheap).
            Task { await spotlightDeindex(id: id) }
        }
        return deleted
    }

    /// Re-tag a document's kind and coordinate Spotlight.
    ///
    /// Quarantining always deindexes from ⌘Space (same unconditional rule as
    /// delete — the OS index survives container resets; a ghost is worse than
    /// a redundant deindex call). Restoring re-donates if Spotlight is enabled
    /// and the new kind is donatable (the policy owns the allowlist).
    ///
    /// Returns true if the item was found; false if the id was unknown.
    @discardableResult
    func tagDocument(id: UUID, kind: KnowledgeKind) -> Bool {
        let changed = (try? store.setKind(id: id, newKind: kind)) ?? false
        guard changed else { return false }
        refreshCounts()
        // Fire-and-forget like deleteDocument's deindex. Known bound: a rapid
        // quarantine↔restore on the same id can land its two Spotlight ops out
        // of order, leaving the OS index briefly opposite to the DB — the next
        // launch reconcile rebuilds from store state and self-heals it (the
        // same guarantee that covers container-reset orphans).
        Task {
            if kind == .quarantined {
                await spotlightDeindex(id: id)
            } else {
                await spotlightDonate(itemID: id)
            }
        }
        return true
    }

    // MARK: - Calls

    /// Import a plain-text transcript as a call: parse → summarise → persist
    /// (encrypted) → index into the knowledge graph (so it's RAG-searchable).
    /// The headless, no-mic path to a real call while recording is still to come.
    func importCallTranscript(url: URL) async {
        isImportingCall = true
        defer { isImportingCall = false }

        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }

        let title = url.deletingPathExtension().lastPathComponent
        do {
            let text = try String(contentsOf: url, encoding: .utf8)
            let segments = TranscriptImporter.parse(text)
            guard !segments.isEmpty else {
                lastCallStatus = "“\(title)” had no readable lines."
                return
            }
            let transcript = segments
                .map { ($0.speaker.map { "\($0): " } ?? "") + $0.text }
                .joined(separator: "\n")
            let summary = await callSummarizer.summarize(transcript: transcript)
            let session = CallSession(
                startedAt: Date(),
                title: title,
                segments: segments,
                quickSummary: summary.quick,
                fullSummary: summary.full
            )
            try await Self.offMainCallStore(callPersistence) { try $0.save(session) }
            let ingestResult = try await callIngester.ingest(session)
            refreshCounts()
            if !ingestResult.wasDeduped { await spotlightDonate(itemID: session.id) }
            lastCallStatus = "Imported “\(title)” — \(segments.count) lines, indexed + searchable."
        } catch {
            lastCallStatus = "Couldn’t import “\(title)”: \(error.localizedDescription)"
        }
    }

    /// The calls the list can show, newest first, and what it can't (`note`: undecodable rows, or
    /// a key that wouldn't unlock; nil when it shows everything). One value, so the view assigns
    /// both under one cancellation check. Off the main actor: it may be the store's first
    /// decrypt, which waits on Touch ID (`offMainCallStore`).
    func calls() async -> CallsLoad {
        do {
            let result = try await Self.offMainCallStore(callPersistence) { try $0.loadReadable() }
            if result.unreadable > 0 {
                Self.callLog.notice(
                    "calls load: \(result.unreadable, privacy: .public) of \(result.calls.count + result.unreadable, privacy: .public) rows undecodable (skipped, kept)"
                )
            }
            return CallsLoad(calls: result.calls, note: result.statusLine)
        } catch {
            // The key, not a row: type only — an error's description can carry more than we log.
            Self.callLog.notice("calls load failed: \(String(describing: type(of: error)), privacy: .public)")
            return CallsLoad(calls: [], note: "Couldn’t unlock your calls. Open Calls again to retry.")
        }
    }

    /// Delete a call from both the encrypted store and the knowledge graph.
    @discardableResult
    func deleteCall(id: UUID) -> Bool {
        let removed = (try? callPersistence.delete(id: id)) ?? false
        // The call's graph node shares the call UUID; the Spotlight entry
        // tracks the KNOWLEDGE item, so the deindex gates on this delete —
        // never leave a ⌘Space ghost, never drop a still-live item either.
        let knowledgeDeleted = (try? store.deleteItem(id: id)) ?? false
        if removed { refreshCounts() }
        if knowledgeDeleted { Task { await spotlightDeindex(id: id) } }
        return removed
    }
}

// MARK: - Recording (consent-gated)

//
// Same-file extension — sees the class's private members (callLog, recorder,
// consentGate, …) while keeping the class body under type_body_length.

extension AppEnvironment {
    /// Whether recording can start without re-asking for consent.
    var recordingPreAuthorised: Bool {
        consentGate.isPreAuthorised
    }

    /// Log a consent affirmation, then start recording.
    func affirmConsentAndRecord(scope: ConsentScope) async {
        Self.callLog.notice("consent affirmed (scope=\(String(describing: scope), privacy: .public))")
        consentGate.affirm(scope: scope, at: Date())
        await startRecording()
    }

    /// Start capturing — only call once consent is in hand (pre-authorised or just
    /// affirmed). Captures the far-end (system audio) too through a process tap
    /// (macOS asks for System Audio Recording once); falls back to mono mic if the
    /// tap can't start. Surfaces failures
    /// rather than crashing.
    func startRecording() async {
        // Claimed BEFORE the await: `isRecording` only turns true after the recorder
        // starts, so a double-tap used to run two recorder.start()s at once — and the
        // recorder's single tap slot would orphan the first live system-audio tap.
        guard !isRecording, !isStartingRecording else { return }
        isStartingRecording = true
        defer { isStartingRecording = false }
        do {
            let stereo = try await recorder.start()
            isRecording = true
            recordingStartedAt = Date()
            Self.callLog.notice("recording started (stereo=\(stereo, privacy: .public))")
            lastCallStatus = stereo
                ? "Recording… (your mic + this Mac's audio — speakers will be separated)"
                : "Recording… (mic only — the other side couldn’t be captured)"
        } catch {
            Self.callLog.error("start failed: \(error, privacy: .public)")
            lastCallStatus = "Couldn’t start recording: \(error.localizedDescription)"
        }
    }

    /// Stop capturing. If the batch transcription model is ready, the recording is
    /// transcribed → summarised → encrypted → indexed straight away (the SAME
    /// CallIntelligencePipeline the import path proves). If not, it's held and the
    /// user is pointed at the Settings enable; `enableCallTranscription` picks it up.
    func stopRecording() async {
        guard isRecording else { return }
        let recorded = await recorder.stop()
        isRecording = false
        recordingStartedAt = nil
        guard let recorded else {
            lastRecordingURL = nil
            // The mic worked; the save did not (a full disk, most likely). Say which of the two it was.
            switch recorder.lastStopFailure {
            case .keptForRecovery:
                // Both channel files are still on disk and are merged when parked recordings are next
                // recovered: at launch, or when call transcription is enabled.
                Self.callLog.error("stop: recorded, not merged; the channel files are kept")
                lastCallStatus = "The recording couldn’t be saved yet. Free some disk space and M1K3 "
                    + "will finish it the next time it opens."
                return
            case .lost:
                Self.callLog.error("stop: recorded, could not be written; nothing kept")
                lastCallStatus = "The recording couldn’t be saved and its audio is lost. The disk may be full."
                return
            case nil:
                break
            }
            Self.callLog.error("stop: nothing recorded")
            lastCallStatus = "No audio was captured — check Microphone access in System Settings › Privacy & Security."
            return
        }
        // Move the recording out of the OS temp dir into durable storage BEFORE we
        // decide what to do with it — so a parked recording survives a relaunch /
        // temp sweep and can be recovered.
        let url = relocateToRecordings(recorded)
        lastRecordingURL = url
        if recorder.lastStopDroppedTail {
            // Saved, but short: the last samples never reached the disk. Said here so it is not silent; the
            // statuses below may replace the line as the recording is processed.
            Self.callLog.error("stop: recording saved without its last samples (a write failed at stop)")
            lastCallStatus = "Recorded, but the end of the call couldn’t be saved. The disk may be full."
        }
        if batchTranscriber.isAvailable {
            Self.callLog.notice("stop: recorded \(url.lastPathComponent, privacy: .public) → transcribing")
            Task { await processRecording(url: url) }
        } else {
            Self.callLog.notice("stop: recorded \(url.lastPathComponent, privacy: .public) → parked (transcription model not enabled)")
            // If relocation failed the file is still in the temp dir — recoverable
            // this session, but NOT across a relaunch. Warn so it isn't lost silently.
            let durable = url.path.hasPrefix(recordingsDir.path)
            lastCallStatus = durable
                ? "Recorded — enable call transcription in Settings to process it."
                : "Recorded — transcribe it now (enable call transcription); it may not survive a quit."
        }
    }

    /// Move a just-captured recording from the recorder's temp output into the
    /// durable recordings dir. On any failure the original URL is returned (still
    /// playable/transcribable this session) — relocation is for relaunch survival,
    /// never a reason to lose the recording.
    private func relocateToRecordings(_ source: URL) -> URL {
        let dest = recordingsDir.appendingPathComponent(source.lastPathComponent)
        do {
            if FileManager.default.fileExists(atPath: dest.path) {
                try FileManager.default.removeItem(at: dest)
            }
            try FileManager.default.moveItem(at: source, to: dest)
            return dest
        } catch {
            Self.callLog.error("couldn't relocate recording to durable dir: \(error, privacy: .public)")
            return source
        }
    }

    func refreshCounts() { // internal: MCP remember tool refreshes after ingest
        indexedItemCount = (try? store.itemCount()) ?? indexedItemCount
        callCount = (try? callPersistence.count()) ?? callCount
        // #699: every memory write and forget lands here (the Memories list, MCP remember and
        // forget_memory), so the persona's stated-style line is re-read at this one seam.
        refreshUserStyle()
    }
}

// MARK: - Composition helpers

//
// Same-file extension (keeps the class body under SwiftLint's type_body_length).

extension AppEnvironment {
    /// Whether the on-device model is actually available on this machine.
    var providerAvailable: Bool {
        _ = availabilityRecheck
        return provider.isAvailable
    }

    /// The global "is M1K3 usable yet" signal — the chat surface gates input on
    /// this. A weight-backed brain (MLX) reports `isAvailable == true` before its
    /// weights are on disk, so readiness for it hangs on `modelLoad` reaching
    /// `.ready`, not on availability — otherwise a turn fires against a model that's
    /// still downloading (the "interacted before ready" latent bugs).
    var readiness: AppReadiness {
        ModelReadiness.resolve(
            requiresWeights: selectedBrain.mlxModelID != nil,
            load: modelLoad,
            backendAvailable: providerAvailable,
            // AFM getting ready (the daemon's transient not-ready after rapid turns) is a
            // wait, not "this Mac can't run the selected brain" (2026-09-27).
            backendSettling: selectedBrain.mlxModelID == nil && afmProvider.availabilityState == .notReady
        )
    }

    /// True once the active brain is loaded and can serve a turn.
    var isReady: Bool {
        readiness.isReady
    }

    /// What the chat surface should do about readiness: `.open` (no gate),
    /// `.interim` (selected brain still downloading — Mini serves, show a
    /// banner, keep the input alive), or `.blocked` (mount the full
    /// ModelGateView). Pure policy in M1K3Inference (InterimBrainPolicy).
    var chatGate: ChatGate {
        InterimBrainPolicy.gate(
            readiness: readiness,
            selectedRequiresWeights: selectedBrain.mlxModelID != nil,
            afm: bridgeAFMAvailability
        )
    }

    private var bridgeAFMAvailability: AFMAvailability {
        if let cachedBridgeAFM { return cachedBridgeAFM }
        let value = afmAvailability
        // Only cache genuinely stable states — a transient `.notReady` (AFM
        // assets warming at launch) or a user-fixable block (they might enable
        // Apple Intelligence any moment) must re-probe, or the bridge freezes
        // on the first read for the whole session (2026-07-25 review finding).
        if value.isStableForCaching { cachedBridgeAFM = value }
        return value
    }

    /// Invalidate the gate's AFM snapshot (next read re-probes live).
    func invalidateBridgeAFMCache() {
        cachedBridgeAFM = nil
    }

    /// Keeps the façade's routing override in lock-step with the two reasons
    /// interactive turns front on Mini: the selected brain's weights are still
    /// downloading (`.interim`), or the MLX slot is busy with a delegate_deep
    /// run (one MLX decode loop, ever — the challenger-pinned constraint).
    /// Otherwise routing follows `selectedRuntime` untouched. Called from the
    /// didSets of everything it reads (`modelLoad`, `selectedRuntime`) and
    /// from the delegation start/finish — a computed value can't reach the
    /// Sendable box the provider reads at generate time. Internal: the
    /// delegation manager lives in its own file.
    func refreshInterimBridge() {
        let gate = chatGate
        let delegationFronting = deepDelegationTaskLabel != nil
            && selectedBrain.mlxModelID != nil
        let posture = InterimBrainPolicy.posture(
            gate: gate,
            delegationInFlight: delegationFronting
        )
        let wasFronting = interimRuntimeOverride.value != nil
        interimRuntimeOverride.value = posture.frontsOnMini ? .appleFoundationModels : nil
        publishAppState()
        // Mini is about to serve interactive turns (download/delegation front)
        // — arm the prewarm slot on the EDGE, not every refresh, so the first
        // fronted turn is warm without spamming the daemon. Detached: this
        // method is reachable from UI didSets, `session.prewarm()` is a
        // closed-SDK call with no latency contract, and a stall here would be
        // a frame hitch. Verify-owed: the "afm prewarm: armed" log line should
        // land near-instantly after the fronting flip on a real launch.
        if posture.frontsOnMini, !wasFronting {
            prewarmMini()
        }
        if gate != lastBridgedGate {
            Self.brainLog.notice("chatGate → \(String(describing: gate), privacy: .public)")
            lastBridgedGate = gate
        }
    }

    /// Arm Mini's prewarm slot on the head her next interactive turn will send
    /// (`miniPromptPrefix`). Detached off the MainActor: the palette read is
    /// real I/O, and `session.prewarm(promptPrefix:)` is a closed-SDK call with
    /// no latency contract — a stall here would be a frame hitch (it is
    /// reachable from UI didSets through refreshInterimBridge).
    ///
    /// `measuringBudgetFirst`: the launch's one token-budget measurement runs
    /// BEFORE the prewarm, never beside it — a `tokenCount` on the daemon while
    /// a prewarmed session is waiting spoils the prewarm (plain-process probe,
    /// 2026-09-14, AC: prefix-warm first token 2.0 s alone, 5.8 s with a count
    /// alongside, worse than no prefix at all). Measured once per process.
    func prewarmMini(measuringBudgetFirst: Bool = false) {
        let afm = afmProvider
        Task.detached(priority: .utility) { [store, embedder, deepDelegationHook] in
            if measuringBudgetFirst, Self.measuredMiniReserve.withLock({ $0 }) == nil,
               #available(macOS 26.4, iOS 26.4, visionOS 26.4, *)
            {
                await Self.measureMiniTokenBudget(provider: afm)
            }
            let prefix = Self.miniPromptPrefix(store: store, embedder: embedder, deepDelegation: deepDelegationHook)
            afm.prewarm(promptPrefix: prefix)
        }
    }

    /// Warm the restored brain's model on launch so readiness can reach `.ready`
    /// without the user having to fire a turn first. An MLX brain restored from
    /// defaults is assigned directly in `init`, which SKIPS `selectedRuntime`'s
    /// didSet (Swift omits property observers during initialization), so nothing
    /// else kicks the load — this is that kick. Idempotent: `preloadGemma`/the
    /// SingleFlightLoader no-op once the weights are cached.
    ///
    /// Mini is NOT "instant — nothing to warm" (the belief this doc used to
    /// state): every AFM call builds a fresh session and pays asset load +
    /// instruction processing cold. Arming the prewarm slot here moves that
    /// cost off the user's first turn.
    func warmUpSelectedBrainOnLaunch() async {
        if selectedBrain.backing == .appleFoundationModels {
            // Measure the real token budget (macOS 26.4+) — the [SPIKE] resolved —
            // then prewarm, in that order (see prewarmMini). Detached, so it never
            // blocks the launch path; the budget policy falls back to the
            // conservative replay until the measurement lands.
            prewarmMini(measuringBudgetFirst: true)
            return
        }
        guard selectedBrain.mlxModelID != nil else { return }
        await preloadGemma()
    }

    /// Measure the real fixed-prompt token cost for Mini via the macOS 26.4+
    /// token counting API. Called once at launch; the result is cached in
    /// `measuredMiniReserve` and read by every subsequent `historyBudgetProvider`
    /// call. If the measurement fails (daemon busy, model not ready), the policy
    /// stays on the conservative fallback — no harm.
    @available(macOS 26.4, iOS 26.4, visionOS 26.4, *)
    nonisolated static func measureMiniTokenBudget(
        provider: AppleFoundationModelsProvider
    ) async {
        do {
            let instrTokens = try await provider.tokenCount(forInstructions: M1K3Persona.miniSystemPrompt)
            measuredMiniReserve.withLock { $0 = max(instrTokens, HistoryBudgetPolicy.miniReserveFloor) }
            let log = Logger(subsystem: "app.m1k3", category: "afm")
            log.notice("afm token budget: persona=\(instrTokens, privacy: .public) tokens (measured)")
        } catch {
            let log = Logger(subsystem: "app.m1k3", category: "afm")
            log.notice("afm token budget: measurement failed, using conservative fallback")
        }
    }

    /// Launch-time housekeeping off the init path: restore the user profile
    /// into the persona, the one-time embedder re-index check, then pre-warm the
    /// embedder so the first chat turn doesn't pay a cold model load.
    func runStartupMaintenance() async {
        // Rebuild the background-upgrade state from disk facts (never persisted
        // — a mid-download quit or failure self-heals here).
        recomputeBrainUpgradeState()
        // A brain swap the user didn't ask for has to be SAID, not just done.
        if let notice = pendingFrontTierNotice {
            pendingFrontTierNotice = nil
            showBrainUpgradeNotice(notice)
        }
        M1K3Persona.setUserProfile(try? store.meta(key: Self.userProfileMetaKey))
        // #699: the stated answer style survives a relaunch the same way.
        refreshUserStyle()
        // Lift any pre-Keychain script approvals into the Keychain once, then
        // drop the tamperable plist copy (Finding 3).
        KeychainScriptApprovalStore().migrateFromUserDefaultsIfNeeded()
        installGenerationMetricsSink()
        await quarantineSelfWiringDocuments()
        await quarantineModelThinkingDocuments()
        await reindexIfEmbedderChanged()
        await reindexMemoryGraphIfNeeded()
        await warmEmbedderOnLaunch()
        await syncSpotlightIndex()
    }

    /// Keep M1K3's own wiring out of the retrievable index. Found live
    /// 2026-08-09: `search_knowledge` returned ABSOLUTE RULES 1, 2 and 3
    /// verbatim from an ingested copy of the prompt, so the rules could be
    /// RECITED without the model ever leaking them — a different door from the
    /// one the persona guards, and the only one that was open.
    ///
    /// The `.quarantined` kind was built for this in June and the re-tag was
    /// left as a manual operator action, where it sat undone for two months. A
    /// maintenance chore nobody performs is not a control, so it runs every
    /// launch: idempotent, and it catches the NEXT accidental ingest without
    /// anyone remembering. Best-effort — a scan failure must never block boot.
    private func quarantineSelfWiringDocuments() async {
        // Off the main actor: this reads every chunk of every retrievable item,
        // and runStartupMaintenance() inherits @MainActor from the class — so a
        // synchronous call here would scan the whole corpus on the thread that
        // draws the first frame (review catch, PR #115).
        let spans = SelfWiringQuarantine.spans(inPrompt: M1K3Persona.wiringText)
        let corpus = store
        let moved: [UUID]
        do {
            moved = try await Task.detached(priority: .utility) {
                try corpus.quarantineSelfWiring(spans: spans)
            }.value
        } catch {
            // A silent failure would make "the sweep never ran" indistinguishable
            // from "nothing to quarantine" — unacceptable for a security control.
            Self.securityLog.error(
                "self-wiring quarantine FAILED: \(error.localizedDescription, privacy: .public)"
            )
            return
        }
        guard !moved.isEmpty else { return }
        // IDs only, never titles: the whole point is that this content should
        // not be spreading, and a log line is another place it would live.
        Self.securityLog.notice(
            "self-wiring quarantine: \(moved.count, privacy: .public) item(s) re-kinded"
        )
        refreshCounts()
    }

    /// The sibling sweep: stored text that IS the model's scratchpad rather than
    /// knowledge (`ModelThinkingQuarantine`). Same shape, same reasons — off the
    /// main actor, loud on failure, every launch.
    private func quarantineModelThinkingDocuments() async {
        let corpus = store
        let moved: [UUID]
        do {
            moved = try await Task.detached(priority: .utility) {
                try corpus.quarantineModelThinking()
            }.value
        } catch {
            Self.securityLog.error(
                "model-thinking quarantine FAILED: \(error.localizedDescription, privacy: .public)"
            )
            return
        }
        guard !moved.isEmpty else { return }
        Self.securityLog.notice(
            "model-thinking quarantine: \(moved.count, privacy: .public) item(s) re-kinded"
        )
        refreshCounts()
    }

    /// Route the MLX backend's per-turn stats onto the streaming assistant message
    /// (the in-app testing readout). Always records — it's a cheap struct stamp; the
    /// message view decides whether to render it, gated by the Settings toggle.
    /// The same report feeds the energy ledger, billed to the model that ran it
    /// (`metrics.modelID`), never to `selectedBrain`: a deep dive serves Big with
    /// Lil still selected.
    private func installGenerationMetricsSink() {
        GenerationMetricsReporter.install { [weak self] metrics in
            Task { @MainActor [weak self] in
                guard let self else { return }
                chat.recordMetrics(metrics)
                energyLedger.record(metrics: metrics)
            }
        }
    }

    /// Pre-warm the embedder at launch so the FIRST chat turn isn't slow.
    /// Every turn embeds the query BEFORE retrieval + generation, on the critical
    /// path to the first token (`AgentRAGResponder.answerStreaming`); the MLX
    /// embedder (~600MB) lazy-loads on its first `embed`, so without this the
    /// first question stalls on that cold Metal load before M1K3 even starts
    /// thinking — a chunk of the "TTFT is off on the first reply" feel. One
    /// throwaway embed loads the container + warms the kernels. Idempotent (the
    /// container is cached, so it's a no-op if `reindexIfEmbedderChanged` already
    /// ran), and near-free on the Hashing embedder. Off the main critical path —
    /// it's launch housekeeping, not gated on a turn.
    ///
    /// Signed: Kev + claude-opus-4-8, 2026-06-30, Confidence 0.8 (TTFT first-turn
    /// fix; the cold-embedder-on-critical-path was traced in code, the win is
    /// verify-by-launch via SelfTest). Prior: this file.
    /// Review: Kev + claude-fable-5, 2026-07-11 — MEASURED (ledger 113-4 closed):
    /// SelfTest embedwarm probe ×3 on this M4-class Mac, qwen3-embed 0.6B-4bit —
    /// cold 3927/4004/4122 ms vs warm 15 ms every run ⇒ this warm removes a
    /// ~4.0 s tax from the first turn's TTFT. Runs 2–3 had the OS page cache
    /// warm and still paid ~4 s, so the cost is Metal/container init, not disk
    /// I/O — a cold relaunch pays it every time without this. Confidence 0.95.
    private func warmEmbedderOnLaunch() async {
        // Background work: skip under thermal/low-power pressure (the embedder
        // lazy-loads on the first query anyway, and the thermal-recovery observer
        // re-warms it on cooldown). backgroundWorkAllowed reads ProcessInfo LIVE,
        // not the stale chat-turn coolHead level.
        guard Self.backgroundWorkAllowed() else { return }
        _ = try? await embedder.embed("warm")
    }

    // MARK: - Thermal recovery (Cool Head knob 1: pause background work under heat)

    /// Arm a one-shot cooldown re-trigger: when the Mac's thermal state OR Low
    /// Power Mode changes such that background work is again allowed, re-run the
    /// deferred reindex + warm. Idempotent — only one observer pair is ever live.
    /// Without this, a reindex deferred under heat would wait until the NEXT
    /// launch (stale vectors until then). BOTH signals matter since the 07-13
    /// always-on cut: `backgroundWorkAllowed()` defers on Low Power Mode too, and
    /// battery-saver toggles fire the power notification, not the thermal one —
    /// watching only thermal would strand a battery-saver Mac's deferred work.
    func armThermalRecovery() {
        guard thermalRecoveryObserver == nil else { return }
        let recover: @Sendable (Notification) -> Void = { [weak self] _ in
            Task { @MainActor [weak self] in
                guard let self else { return }
                // All self-gate on backgroundWorkAllowed; re-arm stays a no-op.
                await reindexIfEmbedderChanged()
                await reindexMemoryGraphIfNeeded()
                await warmEmbedderOnLaunch()
                await syncSpotlightIndex()
                // The prefix warm's cooldown retry (its hot-skip arms this
                // observer, same as the reindexes) — only once a brain is
                // actually warm to seed from. Idempotent: a cache hit no-ops.
                // Never during a dive: the front brain is parked (weights released), and a warm would reload it
                // beside Big — the very thing the park prevents.
                if case .ready = modelLoad, deepDelegationTaskLabel == nil {
                    warmPersonaPrefixAfterLoad(currentMLXProvider)
                }
                // Cooled back down and the work ran → tear the observers down.
                if Self.backgroundWorkAllowed() { disarmThermalRecovery() }
            }
        }
        thermalRecoveryObserver = NotificationCenter.default.addObserver(
            forName: ProcessInfo.thermalStateDidChangeNotification,
            object: nil,
            queue: .main,
            using: recover
        )
        powerRecoveryObserver = NotificationCenter.default.addObserver(
            forName: Notification.Name.NSProcessInfoPowerStateDidChange,
            object: nil,
            queue: .main,
            using: recover
        )
    }

    private func disarmThermalRecovery() {
        if let observer = thermalRecoveryObserver {
            NotificationCenter.default.removeObserver(observer)
            thermalRecoveryObserver = nil
        }
        if let observer = powerRecoveryObserver {
            NotificationCenter.default.removeObserver(observer)
            powerRecoveryObserver = nil
        }
    }

    /// The user's self-description (onboarding "you" step). Lives in
    /// knowledge_meta — NEVER in RAG chunks, so it can't be retrieved or
    /// cited; it only rides the persona's About-the-user block.
    nonisolated static var userProfileMetaKey: String {
        "user.profile"
    }

    /// The user's display name as HelloView collected it — a dedicated key so
    /// GreetingCard can greet by name without parsing the free-text profile
    /// blob back apart (the blob is Settings-editable and un-parseable).
    nonisolated static let userDisplayNameKey = "user.displayName"

    /// HelloView's name save. Two stores, deliberately asymmetric:
    /// - the display-name key always updates (it's presentation, cheap to redo);
    /// - the persona profile blob is seeded ONLY when no profile exists yet — a
    ///   re-run overwrite would destroy notes the user added in Settings
    ///   ("About you" owns the blob after first run).
    ///
    /// On a re-run (`rewriteProfile: true`), also rewrite the profile's
    /// "Name: X." line so the system prompt stays in sync with the greeting.
    func saveFirstRunName(_ name: String, rewriteProfile: Bool = false) {
        // One line, like the profile's Name line (a pasted newline flattens).
        let trimmed = name.components(separatedBy: .newlines).joined(separator: " ")
            .trimmingCharacters(in: .whitespaces)
        guard !trimmed.isEmpty else { return }
        UserDefaults.standard.set(trimmed, forKey: Self.userDisplayNameKey)
        let existing = (try? store.meta(key: Self.userProfileMetaKey)) ?? nil
        if existing?.isEmpty != false {
            saveUserProfile("Name: \(trimmed).")
        } else if rewriteProfile, let existing,
                  let updated = UserProfileText.rewritingName(trimmed, in: existing)
        {
            // Compared against the PROFILE's own line, not the display-name
            // default — the two can drift when "About you" was edited.
            saveUserProfile(updated)
        }
    }

    /// Persist + apply the profile. Empty input clears it. The persona prefix
    /// cache re-keys off the persona text, so caches rebuild automatically.
    /// Capped at the STORE boundary too (compose soft-trims at render time as
    /// the safety net) — what's persisted is what the model actually sees,
    /// and Settings re-displays the stored value.
    func saveUserProfile(_ text: String?) {
        let trimmed = (text?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "")
        let capped = String(trimmed.prefix(M1K3Persona.profileCharacterCap))
        try? store.setMeta(key: Self.userProfileMetaKey, value: capped)
        M1K3Persona.setUserProfile(capped.isEmpty ? nil : capped)
    }

    /// The wake-setup "anything I should know?" card: APPEND a note to the
    /// profile blob, never clobber it — About You owns the blob after first
    /// run (the same rule saveFirstRunName's seed-only write follows).
    func appendToUserProfile(_ note: String) {
        let trimmed = note.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        let existing = ((try? store.meta(key: Self.userProfileMetaKey)) ?? nil) ?? ""
        saveUserProfile(existing.isEmpty ? trimmed : existing + "\n" + trimmed)
    }

    /// Re-embed the store when the running embedder's vector space doesn't
    /// match the one that produced the stored vectors — e.g. after an mlx-swift
    /// bump changes the embedding kernels. Background, one-time; the Settings
    /// progress row (isReindexing/embeddingStatus) reports it. FTS keeps
    /// serving mid-reindex; vector ranks are briefly mixed-space, acceptable
    /// for a minutes-long one-time migration.
    func reindexIfEmbedderChanged() async {
        // Salted with the EmbeddingText composition version: a composition
        // change (B5 layer 3, title-prefixed chunks) re-embeds the corpus
        // exactly like an embedder swap — mixed composition in one store
        // would compare incompatible vectors forever.
        let current = EmbeddingText.storeFingerprint(embedder: embedder.fingerprint)
        let stored = (try? store.meta(key: KnowledgeStore.embedderFingerprintKey)) ?? nil
        let vectorCount = (try? store.embeddingCount()) ?? 0
        guard EmbedderReindexPolicy.needsReindex(
            stored: stored, current: current, embeddingCount: vectorCount
        ) else {
            // Adopt the marker on fresh/empty stores so the next comparison
            // is against a real value.
            if stored != current {
                try? store.setMeta(key: KnowledgeStore.embedderFingerprintKey, value: current)
            }
            return
        }
        // There IS a full re-embed to do (heavy background work) — defer it under
        // thermal/low-power pressure rather than pile onto a throttling Mac. The
        // marker is NOT adopted, so needsReindex stays true; armThermalRecovery re-runs
        // this the moment the machine cools (no longer "waits until next launch").
        guard Self.backgroundWorkAllowed() else {
            Self.embedLog.notice("reindex deferred — thermal/low-power pressure; retries on cooldown")
            armThermalRecovery()
            return
        }
        guard !isReindexing else { return }
        isReindexing = true
        embeddingStatus = "Updating the index for the new embedder…"
        defer { isReindexing = false }
        Self.embedLog.notice("embedder changed (\(vectorCount) vectors) — reindexing")
        do {
            let count = try await store.reindexEmbeddings(using: embedder, fingerprint: current)
            embeddingStatus = String(AttributedString(localized: """
            Reindexed ^[\(count, format: .number.grouping(.never)) chunk](inflect: true) for the new embedder.
            """).characters)
        } catch {
            // Reindex writes atomically — the store still matches the stored
            // marker, so the next launch retries.
            Self.embedLog.error("reindex failed — retries next launch: \(error.localizedDescription, privacy: .public)")
            embeddingStatus = "Couldn’t update the index: \(error.localizedDescription)"
        }
    }

    /// The memory GRAPH's twin of `reindexIfEmbedderChanged` (B5 layer 3,
    /// graph lane, 2026-07-09). Two jobs, in order:
    ///
    /// 1. TITLE BACKFILL (one-time per fact): pre-v2 graph rows carry no title,
    ///    but their corpus twins (written by the same `remember`) do — copy it
    ///    across so the reindex below embeds the composed text. Idempotent and
    ///    cheap; facts without a twin stay bare (their vector is unchanged
    ///    semantics, not a regression).
    /// 2. REINDEX when the salted fingerprint mismatches (production stores
    ///    predate ANY memory-graph fingerprint — nil meta + vectors → the
    ///    policy's deliberate re-embed) OR when the backfill titled anything
    ///    (a titled row with a bare vector would mix compositions).
    ///
    /// Same fingerprint salt as the corpus store: one composition doctrine,
    /// one marker format.
    func reindexMemoryGraphIfNeeded() async {
        guard let memoryStore else { return }
        // Thermal gate FIRST — the backfill persists titles, and a titled row
        // must never outlive the pass without its vector repair (the reviewer's
        // stranding case: backfill lands, reindex deferred, next pass sees
        // nothing to backfill AND a matching fingerprint → mismatch forever).
        // armThermalRecovery re-fires this on cooldown, same as the corpus.
        guard Self.backgroundWorkAllowed() else {
            Self.embedLog.notice("memory-graph pass deferred — thermal/low-power pressure; retries on cooldown")
            armThermalRecovery()
            return
        }
        // Own flag, not `isReindexing`: switchEmbeddings holds isReindexing
        // for its whole body and calls this at its end — sharing the flag
        // would silently skip the graph on every embedder swap.
        guard !isMemoryGraphReindexing else { return }
        isMemoryGraphReindexing = true
        defer { isMemoryGraphReindexing = false }

        // A pending flag from a PRIOR pass = titles were written but the
        // process died before the vector repair — the reindex is still owed
        // even though this pass backfills nothing and the fingerprint matches.
        let owedFromPriorCrash =
            ((try? memoryStore.meta(key: MemoryStore.titleBackfillPendingKey)) ?? nil) != nil
        // Off the main actor: the backfill is 2–3 synchronous GRDB round-trips
        // per untitled row (one-time N+1 by design) — background work, not
        // launch-path UI work. Both stores are Sendable (serialized queues).
        let knowledgeStore = store
        let backfilled = await Task.detached(priority: .utility) {
            Self.backfillMemoryTitles(from: knowledgeStore, into: memoryStore)
        }.value
        let current = EmbeddingText.storeFingerprint(embedder: embedder.fingerprint)
        let stored = (try? memoryStore.meta(key: MemoryStore.embedderFingerprintKey)) ?? nil
        let vectorCount = (try? memoryStore.embeddingCount()) ?? 0
        let policySaysReindex = EmbedderReindexPolicy.needsReindex(
            stored: stored, current: current, embeddingCount: vectorCount
        )
        // The bars follow the vectors: the live embedder's once the graph is
        // (or is about to be, on an empty graph) in its space.
        let liveFloors = EmbedderFloors.forFingerprint(embedder.fingerprint)
        guard policySaysReindex || ((backfilled > 0 || owedFromPriorCrash) && vectorCount > 0) else {
            if stored != current, vectorCount == 0 {
                // Adopt the marker on fresh/empty graphs. MemoryStore's
                // reindexEmbeddings deliberately DIFFERS from KnowledgeStore's
                // sibling here: it records the fingerprint even with zero rows
                // (pinned by emptyStoreAdoptsMarker) — don't "fix" either to
                // match the other.
                _ = try? await memoryStore.reindexEmbeddings(using: embedder, fingerprint: current)
            }
            if stored == current || vectorCount == 0 { memoryStore.floors = liveFloors }
            return
        }
        do {
            let count = try await memoryStore.reindexEmbeddings(using: embedder, fingerprint: current)
            memoryStore.floors = liveFloors
            // Vectors repaired — the crash-recovery flag (set before the first
            // title write) has served its purpose.
            try? memoryStore.deleteMeta(key: MemoryStore.titleBackfillPendingKey)
            Self.embedLog.notice("memory graph reindexed: \(count) fact(s), \(backfilled) title(s) backfilled")
        } catch {
            Self.embedLog.error("memory-graph reindex failed — retries next launch: \(error.localizedDescription, privacy: .public)")
        }
    }

    /// Copy corpus-twin titles onto untitled graph facts. Returns how many
    /// rows gained a title. Row-only writes — the caller's reindex owns the
    /// vector repair. Crash-safe: the pending flag lands BEFORE the first
    /// title write and is cleared only after the reindex succeeds, so a kill
    /// anywhere between leaves the flag and the next pass repairs the vectors.
    private nonisolated static func backfillMemoryTitles(
        from knowledgeStore: KnowledgeStore, into memoryStore: MemoryStore
    ) -> Int {
        guard let untitled = try? memoryStore.memoriesWithoutTitle(), !untitled.isEmpty else { return 0 }
        var backfilled = 0
        for memory in untitled {
            let ref = MemoryDistillationCoordinator.factSourceRef(memory.text)
            guard let itemID = try? knowledgeStore.itemID(forSourceRef: ref),
                  let title = (try? knowledgeStore.item(id: itemID))?.title,
                  !title.isEmpty, title != memory.text
            else { continue }
            if backfilled == 0 {
                // First real write of the pass — arm the crash-recovery flag.
                guard (try? memoryStore.setMeta(key: MemoryStore.titleBackfillPendingKey, value: "1")) != nil
                else { continue }
            }
            if (try? memoryStore.setTitle(title, for: memory.id)) != nil {
                backfilled += 1
            }
        }
        return backfilled
    }
}

// MARK: - Recorded-call transcription

extension AppEnvironment {
    /// Download + load the batch transcription model, then process any recording
    /// that's waiting. Opt-in (heavy first download), mirroring `enableWhisperKit`.
    func enableCallTranscription() async {
        guard !isPreparingBatchTranscription, !batchTranscriber.isAvailable else { return }
        isPreparingBatchTranscription = true
        lastCallStatus = "Downloading call-transcription model…"
        do {
            try await batchTranscriber.prepareModel { fraction in
                // Only apply while still preparing — a late hop near 100% must not
                // clobber the terminal status (same race guarded in preloadGemma).
                Task { @MainActor in
                    if self.isPreparingBatchTranscription {
                        self.lastCallStatus = "Downloading call-transcription model… \(Int((fraction * 100).rounded()))%"
                    }
                }
            }
            isPreparingBatchTranscription = false
            // Remember the upgrade so the next launch reloads the batch model instead
            // of reverting to OFF and silently parking the next recorded call.
            UserDefaults.standard.set(true, forKey: Self.callTranscriptionEnabledKey)
            // Process everything that was parked while transcription was off — the
            // just-stopped recording AND any from earlier sessions.
            if await recoverParkedRecordings() == 0 {
                lastCallStatus = "Call transcription ready."
            }
        } catch {
            isPreparingBatchTranscription = false
            lastCallStatus = "Couldn’t load call transcription: \(error.localizedDescription)"
        }
    }

    /// Process recordings that were parked in the durable dir (captured while
    /// transcription wasn't ready — including across a relaunch). If transcription
    /// is available now, transcribe each (then it's removed from the dir); if not,
    /// surface how many are waiting so they're never silently lost.
    /// - Returns: the number of parked recordings found.
    @discardableResult
    func recoverParkedRecordings() async -> Int {
        guard !isRecoveringParked else { return 0 }
        isRecoveringParked = true
        defer { isRecoveringParked = false }
        // First, calls whose save failed (no room to merge) or that a crash cut short: their two channel
        // files are merged now and join the parked set. Never while recording: the merge wants the disk.
        if !isRecording {
            let recorder = recorder
            let recovered = await Task.detached(priority: .utility, operation: {
                recorder.recoverKeptRecordings()
            }).value
            for recording in recovered {
                _ = relocateToRecordings(recording)
            }
        }
        let listing = (try? FileManager.default.contentsOfDirectory(atPath: recordingsDir.path)) ?? []
        let pending = ParkedRecordings.pending(in: listing)
        guard !pending.isEmpty else { return 0 }
        if batchTranscriber.isAvailable {
            // Serial by design: processRecording's `defer { isTranscribingCall = false }`
            // resets before the next await, so each recording transcribes one at a
            // time (no swamping memory with concurrent jobs).
            for name in pending {
                await processRecording(url: recordingsDir.appendingPathComponent(name))
            }
        } else {
            lastCallStatus = ParkedRecordings.waitingMessage(count: pending.count)
        }
        return pending.count
    }

    /// Reload the batch transcription model on launch when the user enabled it
    /// before and the (shared WhisperKit) model is already on disk — so recorded
    /// calls transcribe every session without re-enabling. Quiet by design: the
    /// bytes are cached (no download) so there's no status flashing, unlike the
    /// explicit `enableCallTranscription` flow. Idempotent + reuses the same
    /// in-flight guard so it can't race a manual enable.
    func restoreCallTranscriptionIfEnabled() async {
        guard CallTranscriptionRestore.shouldRestore(
            wasEnabled: UserDefaults.standard.bool(forKey: Self.callTranscriptionEnabledKey),
            modelDownloaded: batchTranscriber.isModelDownloaded
        ) else { return }
        guard !isPreparingBatchTranscription, !batchTranscriber.isAvailable else { return }
        isPreparingBatchTranscription = true
        defer { isPreparingBatchTranscription = false }
        do {
            try await batchTranscriber.prepareModel { _ in }
            Self.callLog.notice("call transcription restored on launch (model already on disk)")
        } catch {
            Self.callLog.error("call-transcription launch restore failed: \(error, privacy: .public)")
        }
    }

    /// Transcribe a recorded file through the call pipeline, then persist (encrypted)
    /// + index into the knowledge graph — exactly the back half of `importCallTranscript`,
    /// so a recorded call and an imported one land identically.
    func processRecording(url: URL) async {
        guard !isTranscribingCall else { return }
        isTranscribingCall = true
        defer { isTranscribingCall = false }

        lastCallStatus = "Transcribing…"
        let title = "Call \(Self.callTitleFormatter.string(from: Date()))"
        // Stereo-channel diarization attributes speakers when each party is on its
        // own channel; it returns no turns for a mono file, so the pipeline simply
        // leaves the transcript unattributed (no error). FluidAudio (mono) drops in
        // behind the same seam later.
        let pipeline = CallIntelligencePipeline(
            transcriber: batchTranscriber,
            diarizer: StereoChannelDiarizer(),
            summarizer: callSummarizer
        )
        do {
            let session = try await pipeline.process(fileURL: url, title: title, startedAt: Date())
            guard !session.segments.isEmpty else {
                // Transcription RAN and found no speech — a deterministic empty
                // result. Consume the file so it isn't re-transcribed every launch
                // (a thrown failure below keeps it, so transient faults retry).
                consumeRecording(at: url)
                lastCallStatus = "Transcription produced no speech."
                return
            }
            // save() is the COMMIT point: once the call is in the store it's durable,
            // so consume the source recording NOW — never reprocess it into a
            // duplicate. Indexing below is best-effort + isolated: recovery runs early
            // at launch when the embedder may still be cold, and an ingest throw there
            // must NOT undo the save or re-park the .caf (the duplicate-on-relaunch bug
            // the self-test caught). Mirrors the pipeline's own optional/isolated
            // diarizer + summary stages.
            try await Self.offMainCallStore(callPersistence) { try $0.save(session) }
            consumeRecording(at: url)
            refreshCounts()
            var indexed = true
            do {
                try await callIngester.ingest(session)
            } catch {
                indexed = false
                Self.callLog.error("call indexing failed (call saved, not yet searchable): \(error, privacy: .public)")
            }
            lastCallStatus = indexed
                ? "Transcribed “\(title)” — \(session.segments.count) segments, indexed."
                : "Transcribed “\(title)” — \(session.segments.count) segments (indexing deferred)."
        } catch {
            // Left in place ON PURPOSE: a thrown transcribe/save error (NOT indexing)
            // is treated as transient, so the recording stays parked and retries.
            lastCallStatus = "Couldn’t transcribe the call: \(error.localizedDescription)"
        }
    }

    /// A recording that's been fully handled (saved, or ran and found no speech) is
    /// removed from the durable dir and dropped as the pending URL — so it's never
    /// re-processed. Only a THROWN failure skips this (keeping the file for retry).
    private func consumeRecording(at url: URL) {
        try? FileManager.default.removeItem(at: url)
        if lastRecordingURL == url { lastRecordingURL = nil }
    }

    fileprivate static let callTitleFormatter: DateFormatter = {
        let formatter = DateFormatter()
        formatter.dateStyle = .medium
        formatter.timeStyle = .short
        return formatter
    }()
}

// MARK: - Voice input (dictation)

//
// Extracted to a same-file extension (sees the class's private members) to keep
// the main class body under SwiftLint's type_body_length — the established fix in
// this file. Pure UI-driven orchestration over the tested TranscriptionRouter.

extension AppEnvironment {
    /// Tap-to-start / tap-to-stop. On stop (user tap OR the recogniser settling
    /// on a final result) the transcript is sent automatically.
    func toggleDictation() {
        if isListening { stopDictation() } else { startDictation() }
    }

    private func startDictation() {
        guard let provider = transcription.activeProvider else { return }
        // Known-denied grants get the recovery banner up front, not a silent
        // empty listen (`.notDetermined` passes — the system dialog is the ask).
        guard voicePermissionPreflight() else { return }
        dictationTask?.cancel() // belt-and-suspenders: never leave a prior consumer running
        dictationProvider = provider
        liveTranscript = ""
        isListening = true
        avatar.setActivity(.listening)
        do {
            let stream = try provider.startListening()
            dictationTask = Task { @MainActor in
                var accumulator = TranscriptAccumulator()
                for await segment in stream {
                    accumulator.ingest(segment)
                    liveTranscript = accumulator.text
                }
                // A cancelled dictation (the discard button / Escape) must never
                // send — cancelDictation() already reset the surface state.
                guard !Task.isCancelled else { return }
                await finishDictation(text: accumulator.text, confidence: accumulator.confidence)
            }
        } catch {
            // Mic dies mid-session (permission revoked, audio-engine failure) with
            // no UI status otherwise — leave a trail before resetting.
            Self.voiceLog.error("dictation failed: \(error.localizedDescription, privacy: .public)")
            isListening = false
            dictationProvider = nil
            liveTranscript = ""
        }
    }

    /// Ask the active recogniser to stop; the stream then finishes and
    /// `finishDictation` auto-sends.
    private func stopDictation() {
        liveTranscript = "" // clear the ticker on the stop tap, not when the stream drains
        dictationProvider?.stopListening()
    }

    /// Discard an in-flight dictation WITHOUT sending — the bail-out the
    /// tap-to-send mic never offered (a stray dog bark used to leave you one
    /// choice: fire the garble at the model). Cancels the consumer task first
    /// so the drained stream can't reach `finishDictation`'s send.
    func cancelDictation() {
        guard isListening else { return }
        dictationTask?.cancel()
        dictationTask = nil
        dictationProvider?.stopListening()
        dictationProvider = nil
        transcription.releaseAudioHardware() // a cancelled dictation lets the mic go too
        isListening = false
        liveTranscript = ""
        avatar.resetToIdle()
    }

    private func finishDictation(text: String, confidence: Float?) async {
        isListening = false
        liveTranscript = ""
        dictationProvider = nil
        dictationTask = nil
        // The listen is over: close the input device (a Bluetooth headset
        // otherwise stays in its call profile — launch snag list, 2026-09-12).
        transcription.releaseAudioHardware()
        // Hygiene-clean the final transcript (repetition / silence hallucinations /
        // whitespace) before it reaches the model — an all-noise dictation becomes "".
        let cleaned = TranscriptSanitizer.clean(text, confidence: confidence)
        // The pure decision table (#126): empty/not-ready still drops exactly as
        // before; a turn already streaming now QUEUES instead of vanishing into
        // ChatSession.send's silent re-entrancy no-op.
        switch DictationCompletionPolicy.decide(cleanedText: cleaned, isReady: isReady, isResponding: chat.isResponding) {
        case .drop:
            avatar.resetToIdle()
        case let .queueForLater(queued):
            pendingDictationText = queued
            avatar.resetToIdle()
        case let .sendNow(ready):
            await send(ready)
        }
    }

    /// Pop a queued dictation (if any) so the input row can fold it into the
    /// draft exactly once — consuming clears it, so a stale value can't be
    /// re-folded on a later view refresh.
    func consumePendingDictationText() -> String? {
        defer { pendingDictationText = nil }
        return pendingDictationText
    }
}

// MARK: - Voice output (TTS tier)

//
// Same-file extension (keeps the class body under SwiftLint's type_body_length)
// for the speech-output tier: choosing Built-in vs M1K3 Voice, downloading the
// Kokoro model with progress, and a sample-playback helper for onboarding/Settings.

extension AppEnvironment {
    /// Switch the active TTS tier. Built-in swaps back instantly; M1K3 Voice kicks
    /// the model download (or swaps in immediately if already staged).
    func selectVoiceTier(_ tier: VoiceTier) {
        switch tier {
        case .builtin:
            // Cancel an in-flight download first: its completion used to swap
            // M1K3 Voice in anyway, overriding the pick just made (#200).
            voicePrepareTask?.cancel()
            voicePrepareTask = nil
            speech.setProvider(builtinSpeech)
            selectedVoiceTier = .builtin
            UserDefaults.standard.set(VoiceTier.builtin.rawValue, forKey: Self.selectedVoiceTierKey)
            // Unconditional: an explicit Built-in pick also clears a stale
            // `.failed` banner from an earlier attempt (`.failed` is not
            // "active", so the old guard never cleared it — the iOS rule).
            voiceLoad = .idle
        case .m1k3Voice:
            prepareM1K3Voice()
        }
    }

    /// Download + stage the Kokoro model (real progress into `voiceLoad`), then swap
    /// the speech façade to M1K3 Voice. Mirrors `enableWhisperKit`. Idempotent — one
    /// task at a time, and the provider returns instantly once the weights are on
    /// disk. The iOS shell's shape (`AppCore+VoiceOutput`), ported for #200.
    /// Returns whether a download began (`false` when one is already running).
    @discardableResult
    func prepareM1K3Voice() -> Bool {
        guard voicePrepareTask == nil else { return false }
        voicePrepareGeneration += 1
        let generation = voicePrepareGeneration
        voiceLoad = .progress(0)
        voicePrepareTask = Task { [weak self] in
            guard let self else { return }
            defer {
                // Only clear our own handle — a cancel-then-repick may already
                // hold a newer task here.
                if voicePrepareGeneration == generation { voicePrepareTask = nil }
                // Success or failure, re-read the disk: `DownloadState.resolve` reads the voice as absent until a
                // scan says it is staged, and the kit bar spins forever without it (K1). A cancel refreshes too.
                refreshDownloads()
            }
            do {
                try await kokoro.prepare { fraction in
                    Task { @MainActor [weak self] in
                        // Only while still downloading (the late-hop-over-.ready
                        // guard preloadGemma / enableWhisperKit use) and only for
                        // THIS generation: a cancelled download's last queued tick
                        // must not paint over a fresh one.
                        guard let self, voicePrepareGeneration == generation,
                              case .downloading = voiceLoad else { return }
                        voiceLoad = .progress(fraction)
                    }
                }
                // A Built-in pick landed while the bytes were still coming: it
                // already reset the state; the finished download must not win.
                guard !Task.isCancelled else { return }
                speech.setProvider(kokoro)
                selectedVoiceTier = .m1k3Voice
                UserDefaults.standard.set(VoiceTier.m1k3Voice.rawValue, forKey: Self.selectedVoiceTierKey)
                voiceLoad = .ready
            } catch is CancellationError {
                // selectVoiceTier(.builtin) owns the state on this path.
            } catch {
                guard !Task.isCancelled else { return }
                // The façade never left Built-in — say so in the row, not just
                // the banner (the iOS rule from #199's review).
                selectedVoiceTier = .builtin
                voiceLoad = .failed(message: DownloadFailureCopy.message(for: error))
            }
        }
        return true
    }

    /// Settings > Brains & downloads > Remove for M1K3 Voice: fall back to Built-in (which
    /// cancels a prepare in flight) and WAIT for that prepare to unwind, so it cannot touch
    /// the files, or mark the voice ready, after they are deleted (P3).
    func selectBuiltinVoiceAndSettle() async {
        let pending = voicePrepareTask
        selectVoiceTier(.builtin)
        await pending?.value
    }

    /// Speak a short sample line in the current voice — the onboarding/Settings
    /// "Hear a sample" affordance. The one line that says the name's letters.
    func speakSample() async {
        await speech.speak(SpokenName.introduction)
    }
}
