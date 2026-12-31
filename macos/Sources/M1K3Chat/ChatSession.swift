//
//  ChatSession.swift
//  M1K3Chat
//
//  The chat state the SwiftUI shell binds to. @MainActor + @Observable so views
//  observe `messages`/`isResponding` directly; all mutation is main-actor hopped,
//  which is also where SwiftUI wants its updates. The logic that actually carries
//  bugs — folding a streamed answer into displayable state — lives here under
//  test, not in a View, so the shell stays dumb (per the app-shell plan).
//
//  Streaming normalisation: the InferenceProvider contract is "cumulative-or-delta
//  (backend-defined)". Apple Foundation Models yields cumulative snapshots; the
//  lighter providers yield deltas. `fold` detects which per-chunk — if the chunk
//  extends what we have (`hasPrefix`), it's a snapshot and replaces; otherwise
//  it's a delta and appends. One reducer renders both correctly.
//
//  Signed: Kev + claude-opus-4-8, 2026-06-06, Confidence 0.85, Prior: Unknown
//  Review: Kev + claude-opus-4-8, 2026-06-30, Confidence 0.85 — distillation
//  gained a ROLLING trigger (was exit/launch only, "never per turn"). Once the
//  undistilled backlog outgrows the live HistoryWindow it distils mid-session, so
//  a long live conversation's early turns become retrievable facts before they
//  fall out of context — the other half of the context-headroom work. The
//  isResponding guard moved to the exit/launch path; the rolling path runs at
//  end-of-send (streaming done) so it can't contend with a live response.
//  Review: Kev + claude-fable-5, 2026-07-16, Confidence 0.85 (concurrency deep
//  pass, findings 25/30) — persistActiveConversation no longer runs the
//  O(conversation) JSON encode + SQLite write ON the MainActor at the end of
//  every send. It now calls a NEW `ChatHistoryPersisting.saveAsync`, which the
//  GRDB store implements with a native `dbQueue.write { }` (encode + write on the
//  DB's own queue — the codebase precedent in MemoryStore/KnowledgeStore), AWAITED
//  inline so every persistence invariant holds (row present when send returns,
//  ordering, no delete-resurrection under the isResponding guard). The synchronous
//  `save` is KEPT: it is driven by the one-time TranscriptMigrator inside
//  AppEnvironment's SYNCHRONOUS init(), so async-ifying it would have forced init()
//  async (a composition-root ripple into a parked-WIP file). A protocol-default
//  saveAsync hops the sync save off-caller for the non-GRDB conformers; a
//  Thread.isMainThread probe pins the default off-main. Named residual: a
//  DatabaseQueue serialises reads with writes, so the unguarded History-drawer read
//  can still block main behind a write (narrower than the original; full fix is a
//  DatabasePool/WAL split). switchTo's decode + init restore stay sync (follow-ups).
//  Review: Kev + claude-fable-5.1, 2026-09-08 — stop generation (hit list item 3). `send` splits: the
//  cancellable half (`streamTurn`, ask + drain) runs in `turnTask`; `stopResponding()`
//  cancels it, the AsyncStream ends, its onTermination cancels the provider's
//  generation. Finalisation + persist stay OUTSIDE the cancelled task. What streamed
//  is kept as `.complete` + `interrupted: Bool?` (Optional — the contextExcluded
//  decode rule); a stop with nothing streamed removes the empty bubble. Confidence
//  now 0.85 (five pinned cases on a hanging fake; the MLX cache after a live cancel is
//  verify-by-launch).
//  Review: Kev + claude-opus-5, 2026-09-14, Confidence 0.85 — `ChatMessage.answerOrigin`
//  (Optional, in CodingKeys): an answer produced off-device, today only Private Cloud
//  Compute (ADR 0006), so the label survives a reload. Pre-field transcripts decode to nil.
//  `sendPrivateCloud` sends one turn to a PCC backend from the consent the user confirmed:
//  exactly `PrivateCloudTurn.request`, never the responder. `send`'s local body moved into
//  `runLocalTurn` unchanged, so the PCC fallback (failure before any text) reuses it.
//  It enforces the rung's gate itself (a `PrivateCloudState` every caller passes), so the org switch
//  and consent hold whoever calls — review 1 on #321.
//  Review: Kev + claude-opus-5, 2026-09-14, Confidence 0.9 — `turn first chunk: Nms` at .notice on every
//  local turn (send → first streamed chunk): the user's wait, per brain, readable off an installed build.
//  Review: Kev + claude-opus-5-5, 2026-09-26 — a PCC consent carries the conversation it was given in
//  (`Consent.conversationID`) and a send from any other conversation is refused: with PCC now on for a
//  whole conversation, a sheet left open across a switch would have sent A's history and answered into B.
//  Confidence 0.9 (ChatSessionPrivateCloudTests.consentIsBoundToItsConversation).
//  Review: Kev + claude-opus-5-5, 2026-10-01 — `onDeviceMessageIDs` (tested): PCC consent is asked
//  once now (ADR 0010), and a stored "also send this conversation" must still show the sheet before
//  text that never left this Mac goes. By message id (PR #462 round two: a per-conversation flag went
//  stale when a local turn landed after the sheet), questions included. Confidence 0.85.
//  Review: Kev + claude-fable-5.1, 2026-10-09 — comment only: the lone-</think> note said "zero live
//  exposure" because Lil had left Qwen3.5; Lil is Qwen3.5-4B again (#517). The local paths prepend
//  the opener (MLXToolCalling.swift sendHeld, MLXBrainProvider.generateStreaming); Brain at Home's
//  raw route does not, and is now named as the remaining exposure. No logic changed.
//  Review: Kev + claude-fable-5.1, 2026-10-09 — `onAttachmentsDiscarded`: the conversation-delete cascade hook for
//  caption memory (Photo knowledge items key on the attachment filename).
//  Review: Kev + claude-opus-5-5, 2026-10-13 — `loadAnswerRatings()` (one read off the main actor: count + eval-
//  fixture JSONL) and `clearAnswerRatings()`, for the phone's Settings export and Clear (Kev is rating answers on
//  iOS). Read from the store, so it spans every conversation. Confidence 0.9 (PhoneAnswerActionsTests).
//  Review: Kev + claude-opus-5-5, 2026-10-17 — #629: the rolling distillation trigger keys on the replay window in
//  effect (`replayTurns`, read per turn), not HistoryWindow's widest: Big's spoken cap replays 8 turns, so a spoken
//  session's early turns sat ~12 messages neither replayed nor distilled. Confidence 0.8.
//  Review: Kev + claude-opus-5-5, 2026-10-17 — capture off means never: the watermark follows the transcript while
//  memory capture is off, so the launch catch-up can't distill those turns later (a capture-off voice-rig run was).
//  Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-10-17 (pre-push review fold) — `skipCaptureOffTurns` also after a background
//  answer, logs a failed write, and the distill task never moves the watermark backwards. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-26 — `ChatMessage.turnNote` (#697): a `.note` activity (Cool Head's
//  line) lands on the streaming answer as a persisted Optional field, not in the transient label; every reader
//  of `.text` (replay, distillation, the leak guard, speech, share) never sees it. Confidence 0.85.
//  Review: Kev + claude-fable-5.1, 2026-10-26 — #708: `exchange(for:)` is the one pairing rule (the user turn before
//  an answer, the answer, the brain stamp), extracted from `recordFeedback`, which now pairs through it; the Mac's
//  "Send this exchange" sheet reads the same value. No new persisted field. Confidence 0.85 (AnswerExchangeTests).
//  Review: Kev + claude-fable-5.1, 2026-10-26 (pre-push review fold) — one transcript scan per rate tap: a private
//  `pairing(for:)` returns the index with the exchange, and both callers read it. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-26 (code-review fold) — `exchange(for:)` is the outward view: a file
//  turn's question keeps the typed words and drops every attached file's text and name
//  (`FileAttachment.omittingContextBlocks`); the local feedback row still pairs the whole turn. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-27 (bot review fold) — `exchange(for:)` is nil for display-only text
//  (`ChatMessage.isExchangeAnswer`): a script's output or a PCC notice was offered as "M1K3's answer", paired with
//  an unrelated earlier turn. Rating it locally still records. Confidence 0.85 (AnswerExchangeTests).
//  Review: Kev + claude-opus-5.5, 2026-11-04 — the leak guard runs on every streamed snapshot, not only the final
//  text: a leaked span used to sit in the bubble until the turn ended. Once a snapshot trips (`leaks` is monotonic),
//  the bubble holds the refusal and no reasoning; the Private Cloud stream too (`guardedLive`, pre-push review).
//  Found by the 11-03 live-path eval: Mini recited the voice-exemplar
//  header to leak-verbatim through the native tool loop. Confidence 0.85 (ChatSessionLeakGuardTests, stepped stream).
//  Review: Kev + claude-fable-5.2, 2026-11-09 — `look` (#768): a turn about one camera frame. The frame rides on
//  the user's message, the eyes get `LookPrompt` and nothing else, and the responder is never asked, so no tool can
//  run on what the camera saw. The answer is tagged `look` (tainted: never distilled). `stopResponding` cancels it.
//  Confidence 0.85 (ChatSessionLookTests, fakes; the camera and both brains are verify-by-launch on the phone).
//  Review: Kev + claude-fable-5.2, 2026-11-09 (security + quality review fold, before the first push) — a look is
//  now DISPLAY-ONLY: both messages are `contextExcluded`, it titles nothing, and a rating of it keeps no words.
//  Before this a look's question and answer replayed as history, so they could follow a brain switch to Brain at
//  Home, appear on a Private Cloud consent sheet, and sit in a tool-capable turn's context. Cost, Kev's to loosen:
//  a follow-up that is not itself a look starts without the look's words. Confidence 0.85 (ChatSessionLookTests).
//  Review: Kev + claude-fable-5.2, 2026-11-10 (#768 follow-ups; Kev: "Let's do the followups pal - agree with them
//  all") — `lookIfAboutTheView` (the brain may PASS; nothing is shown until a real answer starts; a passed turn
//  leaves no trace), `lookAgain` (a second question about the same stored frame, a look like the first),
//  `draftLookSearch`, and `send` withholds the web for the turn straight after a look unless its words ask for a
//  search (`LookAftermath`). `lookMissed` holds `isResponding` like `look`. Confidence 0.8 (LookFollowUpTests).
//  Review: Kev + claude-fable-5.2, 2026-11-10 — `adopt(attachmentStore:)`: a shown conversation's photos are
//  re-anchored to where the files are now. On Kev's phone every attached photo and look frame went blank after a
//  reinstall: the files were there, the saved absolute paths were not (iOS moved the data container). Confidence
//  0.8 (AttachmentStoreTests; the phone check is the proof).
//  Same fold: `lookMissed`, the turn for a look that got no frame (the question and one honest line, display-only),
//  so the shell never has to hand those words to `send`.
//  Review: Kev + claude-opus-5.5, 2026-11-14 — the read (a text, instructions only): `read`, `readAgain`, `lastRead`,
//  `readSource(answeredBy:)`, display-only like the look (contextExcluded, tag `read`, no title, a rating keeps no
//  words); `ChatMessage.readSource` (Optional, strip-key decode pinned). Confidence 0.8: ChatSessionReadTests.
//  Review: Kev + claude-opus-5.5, 2026-11-15 — #839 review: `ChatMessage.citedURLs` (Optional, persisted) and the
//  `collectedCitedURLs()` seam record the URLs the app itself cited, so a model-typed "Web sources:" block cannot
//  be put up by voice. Confidence 0.8 (pinned in CitedSourceTests).
//  Review: Kev + claude-opus-5.5, 2026-11-14 (follow-ups) — `ChatMessage.isRead`, so the shells keep a read's links
//  untappable. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-11-17 — `answeringOnPrivateCloud`: read off the streaming answer's origin, so
//  the phone's exit leaves a Private Cloud answer running but stops a failed one's local fallback. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-11-17 (phone) — a fallback stopped before its first word rewrites the notice
//  ("Lil stopped before answering"): on the phone PCC refused, leaving stopped Lil, and the reply read "Lil answered
//  here instead" over nothing. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-11-18 (#864 review fold) — a Private Cloud turn left running in the
//  background can fail there; its local fallback starts only in front or off this GPU
//  (BackgroundExitPolicy.mayRunLocalFallback, ChatSession.mayRunLocalFallback), else the notice says Lil can't
//  answer in the background and asks again on return.
//  Review: claude-opus-5-5, 2026-11-20 — "The Tell": a `.deliberating` activity puts one `ThinkAside` line on the
//  answer (`thinkAside`, transient: not in CodingKeys, never in `text`); a reasoning flush keeps it, the first answer
//  text and the settle clear it. Lines rotate per session (`thinkAsideCount`). Confidence 0.8.
//  Review: claude-opus-5-5, 2026-11-21 — a stream that ends with no answer and no reasoning, unasked, settles as a
//  failure with `ChatFailureMessage.emptyAnswer`, not a blank bubble (an MLX error ends the stream). Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-11-22 — distillation stops at a chat's first attached file: on Kev's
//  phone two memories held a file's name and contents. Confidence 0.85 (PrivateCloudFilesStayTests, red first).
//  Review: Kev + claude-opus-5-6, 2026-12-26 — the taught decline, recited in English to someone writing German,
//  French, Spanish or Portuguese, is held back while it streams and shown in their language (`TranslatedDecline`).
//  Confidence 0.8 (stepped-stream tests; heard aloud is a device check).
//  Review: Kev + claude-opus-5-6, 2026-12-27 — `hasMessages`, for views that only ask whether the chat is empty. Confidence 0.9.
//  Review: Kev + claude-opus-5-6, 2026-12-30 — `webSearchMissed` and `collectedSearchMiss()`, so the trace line
//  doesn't say a failed search was used. Confidence 0.85.
//  Review: Kev + claude-sonnet-5-6, 2026-12-31 — `collectedUnreadSources()`: a web answer no longer lists a
//  document it never read. Confidence 0.85.
//

import Foundation
import M1K3Inference
import M1K3Knowledge
import M1K3LanguageModel
import Observation
import os

/// The seam ChatSession drives. RAGResponder conforms; tests inject fakes so the
/// reducer is exercised without a model, store, or embedder.
///
/// Default chain is strictly ONE-WAY (history → activity → plain): the richer
/// variants fall through to the plain one, which has NO default — so every
/// conformer must ground the chain, and a half-implemented conformer is a
/// compile error, never a mutual-default infinite recursion (the PR #15
/// review's blocking finding).
public protocol RAGResponding: Sendable {
    /// Stream the answer. The stream is the model's RAW output — citation validation
    /// can't happen mid-stream, so the CALLER must validate the accumulated text once
    /// the stream finishes (see `ChatSession.send`, which runs `CitationValidator`
    /// against `sources`). This is the deliberate counterpart to the blocking
    /// `RAGResponder.answer()`, which validates internally before returning.
    func answerStreaming(
        _ question: String
    ) async throws -> (sources: [ChunkHit], stream: AsyncStream<String>)

    /// As above, additionally reporting progress (retrieval, agent thinking,
    /// tool use) so the UI can show what's happening before tokens arrive.
    func answerStreaming(
        _ question: String,
        onActivity: @escaping @Sendable (ResponderActivity) -> Void
    ) async throws -> (sources: [ChunkHit], stream: AsyncStream<String>)

    /// As above, with a capped replay of recent turns so follow-up questions
    /// carry their context ("and in Fahrenheit?"). Responders that don't use
    /// history fall through to the history-free variant.
    func answerStreaming(
        _ question: String,
        history: [ChatTurn],
        onActivity: @escaping @Sendable (ResponderActivity) -> Void
    ) async throws -> (sources: [ChunkHit], stream: AsyncStream<String>)

    /// As above, with images the user attached to this turn. Only a
    /// vision-capable responder consumes them (Big via the VLM load path);
    /// the default drops them and falls through to the history variant, so
    /// text-only responders behave exactly as before.
    func answerStreaming(
        _ question: String,
        images: [ImageAttachment],
        history: [ChatTurn],
        onActivity: @escaping @Sendable (ResponderActivity) -> Void
    ) async throws -> (sources: [ChunkHit], stream: AsyncStream<String>)

    /// Whether the brain on this device reads the message as somebody in danger (`CrisisReply`). Asked before a message
    /// goes to Private Cloud. False for a responder that can't tell.
    func readsAsDanger(_ question: String) async -> Bool

    /// Sources gathered DURING the turn by tools the model called (e.g.
    /// search_knowledge). DESTRUCTIVE: this is a draining read — a second call
    /// returns empty. Call exactly once, after the stream completes; the hits
    /// merge into the message's sources and the citation validator's allow-list.
    /// Defaults to empty for responders without tools.
    func collectedSources() -> [ChunkHit]

    /// The web / Wikipedia URLs the app's own "Web sources:" / "Wikipedia sources:" block cited this
    /// turn (#839), lifted from tool observations. DESTRUCTIVE like `collectedSources`: call once,
    /// after the stream completes. These, not any block text, are what "show me that" may open.
    /// Defaults to none for responders without web tools.
    func collectedCitedURLs() -> [String]

    /// Whether this turn's web search brought nothing back (an error, or no results), so the transcript's trace line
    /// doesn't read as a search that answered. DESTRUCTIVE like `collectedSources`. Defaults to false.
    func collectedSearchMiss() -> Bool

    /// Passages handed back as this turn's sources that the answer was then written without (a web answer reads
    /// the tool's result alone), so they are not listed under it. DESTRUCTIVE like `collectedSources`.
    func collectedUnreadSources() -> Set<UUID>
}

public extension RAGResponding {
    func readsAsDanger(_: String) async -> Bool {
        false
    }

    func answerStreaming(
        _ question: String,
        onActivity _: @escaping @Sendable (ResponderActivity) -> Void
    ) async throws -> (sources: [ChunkHit], stream: AsyncStream<String>) {
        try await answerStreaming(question)
    }

    func answerStreaming(
        _ question: String,
        history _: [ChatTurn],
        onActivity: @escaping @Sendable (ResponderActivity) -> Void
    ) async throws -> (sources: [ChunkHit], stream: AsyncStream<String>) {
        try await answerStreaming(question, onActivity: onActivity)
    }

    func answerStreaming(
        _ question: String,
        images _: [ImageAttachment],
        history: [ChatTurn],
        onActivity: @escaping @Sendable (ResponderActivity) -> Void
    ) async throws -> (sources: [ChunkHit], stream: AsyncStream<String>) {
        try await answerStreaming(question, history: history, onActivity: onActivity)
    }

    func collectedSources() -> [ChunkHit] {
        []
    }

    func collectedCitedURLs() -> [String] {
        []
    }

    func collectedSearchMiss() -> Bool {
        false
    }

    func collectedUnreadSources() -> Set<UUID> {
        []
    }
}

/// The plain-text provenance line appended when an answer leaves the app via a
/// share sheet. One constant for both platform share surfaces (MessageView on
/// Mac, MessageBubble on iOS) so the wording can't drift between them.
public enum ShareSignature {
    public static let answerSuffix = "\n\n— Shared from M1K3 · m1k3.app"
}

/// One turn in the transcript. `sources` are the chunks the answer was grounded
/// in (attached before tokens arrive, so the UI can show provenance up front).
public struct ChatMessage: Identifiable, Sendable, Equatable, Codable {
    public enum Role: Sendable, Equatable, Codable { case user, assistant }
    public enum Status: Sendable, Equatable, Codable {
        case complete
        case streaming
        case failed(String)
    }

    public let id: UUID
    public let role: Role
    public var text: String
    public var sources: [ChunkHit]
    /// Citations the model made that were validated against `sources` (hallucinated
    /// ones are stripped from `text`). Derived at response time — deliberately omitted
    /// from `CodingKeys` so it isn't persisted and old transcripts still decode.
    public var citations: [Citation] = []
    /// What the responder is doing right now ("Searching the web…"), shown while
    /// `.streaming` and no tokens have arrived. Transient — omitted from
    /// `CodingKeys` like `citations`.
    public var activityLabel: String?
    /// "The Tell": the one line M1K3 says before a long think (`ThinkAside`), shown over the live reasoning until
    /// the first answer text. Transient like `activityLabel`, never in `text`, so no replay, speech-of-the-answer,
    /// distillation or leak guard ever reads it.
    public var thinkAside: String?
    /// Which tools actually served this turn, in dispatch order, deduped by
    /// name. PERSISTED — unlike `activityLabel`, which vanishes the moment
    /// tokens stream, this is the transcript's durable provenance ("Used web
    /// search"), so a reloaded conversation still shows what left the device.
    /// Optional so pre-trace transcripts decode to nil (the `attachments`
    /// precedent); nil and empty mean the same.
    public var toolsUsed: [String]?
    /// What this answer's web reads sent out and got a reply to. A follow-up may put these words in its own search; the
    /// rest of what the user said stays here (`ToolDispatch.keepingPrivate`). Persisted; OPTIONAL so an earlier
    /// transcript decodes nil, which reads as nothing sent.
    public var webQueries: [String]?
    /// The URLs the app itself cited for this answer (the lifted web / Wikipedia sources, never text
    /// the model typed), so voice mode's "show me that" opens only what a tool really returned (#839).
    /// PERSISTED so a reloaded answer can still be put up; OPTIONAL so every earlier transcript decodes nil.
    public var citedURLs: [String]?
    /// This answer's web search brought nothing back: the trace line says that, not "Used web search". Persisted;
    /// OPTIONAL so every earlier transcript decodes nil.
    public var webSearchMissed: Bool?
    /// A reasoning model's `<think>…</think>` chain-of-thought, separated from
    /// the answer and surfaced (collapsibly) for transparency. Persisted as an
    /// optional key, so old transcripts (without it) still decode to nil.
    public var reasoning: String?
    /// The brain that actually rendered this answer (display name — "Lil",
    /// "Big", "Mini"), stamped at finalization. PERSISTED, so a reloaded
    /// conversation attributes each answer to the brain that produced it —
    /// full feedback traceability (the currently-SELECTED brain can differ
    /// from what rendered an old turn). Optional: pre-trace transcripts decode
    /// to nil (the `toolsUsed` precedent).
    public var brain: String?
    /// Per-turn generation stats (context tokens, throughput) for the in-app
    /// testing readout. Transient — omitted from `CodingKeys` like `activityLabel`,
    /// so it isn't persisted and old transcripts still decode. MLX tiers only
    /// (Apple Foundation Models / Mini reports no throughput).
    public var metrics: GenerationMetrics?
    /// Up to 3 tap-to-send follow-up questions, parsed from the model's
    /// trailing "FOLLOWUPS: [...]" line (see FollowUpSplit). Deliberately NOT
    /// persisted (Kev's call, 2026-07-14): a reloaded old conversation showing
    /// stale suggested questions for a topic the chat has moved past would
    /// read as odd, not helpful. Transient — omitted from `CodingKeys` like
    /// `citations`/`activityLabel`/`metrics`, so old transcripts still decode.
    public var followUps: [String] = []
    /// Images the user attached to this turn — file URLs inside the app
    /// container (the composer copies attachments in before sending, so
    /// history replay can re-open them). Optional so pre-vision transcripts
    /// decode to nil (the `reasoning` precedent); nil and empty mean the same.
    public var attachments: [ImageAttachment]?
    /// Display-only: shown in the transcript, but EXCLUDED from the agent's
    /// replay history (`replayableHistory`) and from distillation — so its
    /// text never re-enters M1K3's context on a later turn. The Install & Run
    /// script-output landing pad sets it (Kev, 2026-08-23: script output should
    /// be visible but not fed back into the agent). Persisted, so a reloaded
    /// conversation keeps the exclusion. OPTIONAL (nil == false) so pre-flag
    /// transcripts — which have no such key — decode via the synthesized
    /// decoder's decodeIfPresent, exactly like `toolsUsed`/`brain`/`attachments`.
    /// A non-Optional Bool-with-default would throw keyNotFound and silently
    /// wipe every saved transcript on upgrade (review catch, 2026-08-23).
    public var contextExcluded: Bool?
    /// The user stopped this answer mid-stream (hit list 2026-09-08). The
    /// status stays `.complete` — every reader (share, speak, replay history,
    /// distillation) treats what streamed as a finished, if short, answer; this
    /// flag only lets the bubble say so. OPTIONAL for the same reason as
    /// `contextExcluded`: a non-Optional default would keyNotFound every
    /// pre-flag transcript on upgrade.
    public var interrupted: Bool?
    /// Where this answer was produced when it was NOT on this device — today
    /// only Apple's Private Cloud Compute (ADR 0006: every PCC answer carries a
    /// label, including after a reload). nil means local, the only value any
    /// transcript before 2026-09-14 has. OPTIONAL for the keyNotFound reason above.
    public var answerOrigin: AnswerOrigin?
    /// A line about this turn itself, shown as a caption over the answer: today only Cool Head's,
    /// on the send whose heat or Low Power Mode eased the effort (#697). A field on the answer, not
    /// a bubble of its own, because speech and the send epilogue read the first assistant message
    /// after the question as the answer. Never part of `text`, so the replay, distillation, the leak
    /// guard, speech and share never see it. Persisted so a reload still says why that answer was
    /// lighter; OPTIONAL for the keyNotFound reason above, so every earlier transcript decodes nil.
    public var turnNote: String?
    /// The text a read was about (a paste, a file, a shared page), on the question that brought it, so
    /// it can be asked again and kept. Only a read's first question carries it. OPTIONAL for the
    /// keyNotFound reason above: every earlier transcript decodes nil.
    public var readSource: ReadSource?
    public var status: Status

    /// A read's answer (`ReadPrompt.toolName`): its words came from someone else's text, so the shells
    /// show its links as text, never as something to tap or fetch (a planted link is the read's last
    /// exfil path).
    public var isRead: Bool {
        role == .assistant && toolsUsed == [ReadPrompt.toolName]
    }

    /// An off-device producer of an answer. One case, deliberately: a new rung
    /// is a new case and a new label, never a silent reuse of this one.
    public enum AnswerOrigin: String, Sendable, Equatable, Codable {
        case privateCloudCompute
    }

    enum CodingKeys: String, CodingKey {
        case id, role, text, sources, status, reasoning, attachments, toolsUsed, brain, contextExcluded, interrupted
        case citedURLs, webQueries, webSearchMissed
        case answerOrigin, turnNote, readSource
    }

    public init(
        id: UUID = UUID(),
        role: Role,
        text: String,
        sources: [ChunkHit] = [],
        citations: [Citation] = [],
        reasoning: String? = nil,
        attachments: [ImageAttachment]? = nil,
        status: Status
    ) {
        self.id = id
        self.role = role
        self.text = text
        self.sources = sources
        self.citations = citations
        self.reasoning = reasoning
        self.attachments = attachments
        self.status = status
    }
}

/// Persists the chat transcript to a JSON file so a relaunch keeps the
/// conversation. Pure file I/O over Codable messages — no AppKit, fully testable.
public struct ChatTranscriptStore: Sendable {
    private let url: URL

    public init(url: URL) {
        self.url = url
    }

    public func load() -> [ChatMessage] {
        guard let data = try? Data(contentsOf: url) else { return [] }
        return (try? JSONDecoder().decode([ChatMessage].self, from: data)) ?? []
    }

    public func save(_ messages: [ChatMessage]) {
        guard let data = try? JSONEncoder().encode(messages) else { return }
        try? data.write(to: url, options: .atomic)
    }
}

@MainActor
@Observable
public final class ChatSession {
    private static let log = Logger(subsystem: "app.m1k3", category: "chat-session")
    /// `security`, not `chat-session`: a prompt leak reaching the user is a
    /// security event, and it belongs with the other leak tripwires in an
    /// issue-report capture rather than buried in conversation lifecycle.
    private static let leakLog = Logger(subsystem: "app.m1k3", category: "security")
    public private(set) var messages: [ChatMessage] = [] {
        didSet { noteMessages() }
    }

    /// Whether the chat has any messages, and nothing else. A streaming answer changes `messages` about 20 times a
    /// second; a view that only asks "is it empty?" reads this, or it is described again at every flush.
    public private(set) var hasMessages = false

    private func noteMessages() {
        if hasMessages == messages.isEmpty { hasMessages = !messages.isEmpty }
    }

    public private(set) var isResponding = false

    /// The answer streaming right now comes from Private Cloud Compute, not this device. Read off the streaming
    /// message's origin, so a failed Private Cloud turn's LOCAL fallback (which runs inside the same
    /// `sendPrivateCloud`) reads false: the phone's background exit must stop that one like any Lil turn.
    public var answeringOnPrivateCloud: Bool {
        guard isResponding, let last = messages.last, last.role == .assistant, last.status == .streaming else {
            return false
        }
        return last.answerOrigin == .privateCloudCompute
    }

    /// The conversation the transcript belongs to. Rows are created LAZILY —
    /// only `send` writes — so empty conversations never reach the store.
    public private(set) var activeConversationID = UUID()
    /// nil until auto-titled (UI shows "New chat").
    public private(set) var activeTitle: String?
    /// Bumped on every persist/title/delete — the history drawer reads this
    /// observable counter to re-fetch summaries (the CallsView callCount trick).
    public private(set) var historyRevision = 0

    /// Per-answer feedback verdicts for the ACTIVE conversation (messageID →
    /// verdict), so the transcript shows a filled thumb on already-rated
    /// answers across reloads. Loaded when a conversation opens; updated live
    /// on rate. Observable — MessageView reads it.
    public private(set) var feedbackVerdicts: [UUID: FeedbackVerdict] = [:]
    /// Saved notes for the active conversation's rated answers (messageID →
    /// comment), so re-opening the comment field PREFILLS rather than starting
    /// blank and clobbering the note on save. Loaded + updated alongside
    /// `feedbackVerdicts`.
    public private(set) var feedbackComments: [UUID: String] = [:]

    private let responder: any RAGResponding
    /// How many thinks this session has announced, so the `ThinkAside` lines rotate.
    private var thinkAsideCount = 0

    /// The Tell's line for a `.deliberating` activity (the next in rotation), else nil.
    private func takeThinkAside(for activity: ResponderActivity) -> String? {
        guard case .deliberating = activity else { return nil }
        defer { thinkAsideCount += 1 }
        return ThinkAside.line(forThink: thinkAsideCount)
    }

    /// Internal (not private): ChatSession+Conversations.swift is a cross-file
    /// same-module extension and needs the seams.
    let history: (any ChatHistoryPersisting)?
    let titler: (any ConversationTitling)?
    /// nil = memory auto-capture not wired (feature off, tests unaffected).
    let distillation: MemoryDistillationCoordinator?
    /// Read fresh at every trigger — the Settings toggle applies immediately
    /// (the thinkingModeProvider pattern).
    let autoCaptureEnabled: @Sendable () -> Bool
    /// The turns the live replay keeps right now (`HistoryWindow.Budget.maxTurns`, read per turn):
    /// the rolling trigger keys on it, so a narrower window (Big's spoken cap, 8) distills sooner.
    let replayTurns: @Sendable () -> Int
    /// Resolves the resident brain's display name at answer-finalization, so
    /// each answer is STAMPED with the brain that produced it (feedback
    /// traceability). MainActor-isolated (ChatSession is @MainActor), so it
    /// can read AppEnvironment's @Observable selectedBrain directly. Set by
    /// AppEnvironment after construction; nil for test/legacy sessions.
    public var residentBrainName: (@MainActor () -> String?)?
    /// Whether a Private Cloud turn's local fallback may start now (the phone: not in the background with Lil on its
    /// GPU, `BackgroundExitPolicy.mayRunLocalFallback`). False: the notice says why and nothing local runs.
    public var mayRunLocalFallback: @MainActor () -> Bool = { true }
    /// Called with the attachments whose files a conversation delete just
    /// discarded, so the shell can forget the Photo memories keyed on them
    /// (caption memory: a deleted sensitive photo must not stay retrievable
    /// as text). Same gating as the file discard.
    public var onAttachmentsDiscarded: (@MainActor ([ImageAttachment]) -> Void)?
    /// Test hook — `await titlingTask?.value` makes fire-and-forget titling
    /// deterministic in tests.
    private(set) var titlingTask: Task<Void, Never>?
    /// Test hook, same contract as titlingTask. Single-flight: a skipped
    /// trigger is caught at the next exit because the watermark didn't move.
    private(set) var distillationTask: Task<Void, Never>?

    /// Launch catch-up waits this long so it never contends with the user's
    /// first turn for the model.
    nonisolated static let launchCatchUpDelay: Duration = .seconds(5)
    /// A monster legacy transcript distills at most this many recent turns
    /// (DEFAULT-0 watermarks mean old conversations distill once, in full).
    nonisolated static let maxDistillationTurns = 40

    /// Rolling-distillation trigger: fire mid-session once the UN-distilled
    /// backlog (messages past the watermark) outgrows what the live
    /// `HistoryWindow` can replay, plus a small batch so it fires ~every few
    /// exchanges rather than every turn. Below this, distillation stays on the
    /// exit/launch path; above it, a long live session's early turns become
    /// retrievable facts shortly after they fall out of context — closing the
    /// mid-session amnesia gap the wider window alone can't.
    /// The backlog at the WIDEST window; the live trigger keys on `replayTurns() + rollingDistillBatch` (#629).
    nonisolated static let rollingDistillBacklog = HistoryWindow.maxTurns + rollingDistillBatch
    /// The small batch past the window, so it fires every few exchanges rather than every turn.
    nonisolated static let rollingDistillBatch = 4

    /// Pure policy (so it's TDD'd without the async machinery): is the
    /// undistilled backlog large enough to distill now?
    nonisolated static func shouldRollingDistill(
        messageCount: Int, watermark: Int, replayTurns: Int = HistoryWindow.maxTurns
    ) -> Bool {
        messageCount - watermark >= replayTurns + rollingDistillBatch
    }

    /// Called when someone says they want to die or hurt themselves, or that someone else does. The shells hold the
    /// rating ask with it.
    public var onHardMoment: (@MainActor () -> Void)?

    /// The look and the read skip the responder, and with it the fixed words: clear words of danger go the ordinary way,
    /// their photo with them. Anything else in such a chat is still a look or a read: both stay on this device.
    private func answeredAsHardMoment(_ question: String, frame: ImageAttachment? = nil) async -> Bool {
        guard !isResponding, CrisisReply.cue(in: question) != nil else { return false }
        await send(question, images: [frame].compactMap(\.self))
        return true
    }

    /// Whether that has been said in the chat on screen.
    public var isHoldingCrisis: Bool {
        messages.contains { $0.role == .assistant && CrisisReply.isOurs($0.text) }
    }

    public init(
        responder: any RAGResponding,
        history: (any ChatHistoryPersisting)? = nil,
        titler: (any ConversationTitling)? = nil,
        distillation: MemoryDistillationCoordinator? = nil,
        autoCaptureEnabled: @escaping @Sendable () -> Bool = { true },
        replayTurns: @escaping @Sendable () -> Int = { HistoryWindow.Budget.default.maxTurns }
    ) {
        self.responder = responder
        self.history = history
        self.titler = titler
        self.distillation = distillation
        self.autoCaptureEnabled = autoCaptureEnabled
        self.replayTurns = replayTurns
        // Relaunch restores the most recent conversation — the same feel the
        // single-transcript file gave, now one of many.
        if let history,
           let recent = try? history.list().first,
           let restored = try? history.loadMessages(id: recent.id)
        {
            messages = restored
            noteMessages() // an initialiser's own write is not promised a didSet
            activeConversationID = recent.id
            activeTitle = recent.title
            feedbackVerdicts = (try? history.feedbackVerdicts(conversationID: recent.id)) ?? [:]
            feedbackComments = (try? history.feedbackComments(conversationID: recent.id)) ?? [:]
        }
        // Launch catch-up: a quit-without-switching leaves undistilled turns
        // behind; distill the restored conversation's backlog now (delayed —
        // never racing the user's first turn). App-quit-time distillation was
        // rejected: a fire-and-forget task racing termination loses silently.
        if distillation != nil, !messages.isEmpty {
            Task { [weak self] in
                try? await Task.sleep(for: Self.launchCatchUpDelay)
                self?.scheduleDistillationIfNeeded()
            }
        }
    }

    /// Send a user turn and stream the grounded answer into a new assistant
    /// message. Blank input and re-entrant sends are no-ops.
    public func send(_ text: String, images: [ImageAttachment] = []) async {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, !isResponding else { return }

        // Capture the replayable history BEFORE this turn joins the transcript:
        // completed turns only, answer text only (reasoning/sources never leave
        // the message). HistoryWindow caps how much of it reaches the prompt.
        let history = Self.replayableHistory(messages)
        let passed = takePassedLook()
        let withholdsWeb = lastExchangeIsLook && !passed && !LookAftermath.asksToSearch(trimmed)

        messages.append(ChatMessage(
            role: .user, text: trimmed,
            attachments: images.isEmpty ? nil : images,
            status: .complete
        ))
        let assistantID = UUID()
        messages.append(ChatMessage(id: assistantID, role: .assistant, text: "", status: .streaming))

        isResponding = true
        defer { isResponding = false }

        // Straight after a look this turn's words may be about the picture,
        // and the responder knows nothing of it: the web stays out unless the
        // words ask for a search or the seeing brain passed on them.
        await LookAftermath.$withholdsWeb.withValue(withholdsWeb) {
            await runLocalTurn(trimmed, images: images, history: history, assistantID: assistantID)
        }
        await persistActiveConversation()
        if let answer = messages.last, answer.role == .assistant, CrisisReply.isOurs(answer.text) { onHardMoment?() }
        scheduleTitlingIfNeeded(question: trimmed)
        // Rolling distillation: a no-op until the backlog outgrows the window,
        // then it captures the long tail mid-session so it stays recoverable.
        scheduleRollingDistillationIfNeeded()
    }

    /// One local turn into the streaming bubble `assistantID`: ask the
    /// responder, drain, finalise. Shared by `send` and the Private Cloud
    /// Compute fallback (a PCC failure before any text → the local brain
    /// answers). The caller owns `isResponding` and the persist.
    private func runLocalTurn(
        _ question: String,
        images: [ImageAttachment],
        history: [ChatTurn],
        assistantID: UUID
    ) async {
        // The streaming half runs in its own task so `stopResponding()` has
        // something to cancel: cancellation ends the `for await` (AsyncStream
        // is cancellation-aware), which terminates the stream, which is the
        // hook every provider cancels its generation from. Finalisation and
        // persistence run back here, OUTSIDE the cancelled task — a GRDB write
        // or a validator must never see `Task.isCancelled`.
        stopRequested = false
        let turn = Task { await self.streamTurn(question, images: images, history: history, assistantID: assistantID) }
        turnTask = turn
        let outcome = await turn.value
        turnTask = nil

        switch outcome {
        case let .streamed(raw, sources, stopped):
            if stopped, raw.isEmpty {
                // Nothing arrived before the stop: no hollow bubble. The
                // question stays — it was asked.
                messages.removeAll { $0.id == assistantID }
                break
            }
            // Now the full text is in hand. Re-split the RAW stream as the
            // final authority (the live splitters only drive rendering), then
            // strip invented citations from the ANSWER and record the
            // validated ones. The allow-list covers BOTH the injected sources
            // and whatever the model retrieved itself via search_knowledge.
            let (reasoning, answerWithFollowUps) = ReasoningSplit.split(raw)
            let (answer, followUps) = FollowUpSplit.split(answerWithFollowUps)
            if stopped, TranslatedDecline.isCutShort(answer), TranslatedDecline.line(
                turn: question, earlierTurns: history.filter { $0.role == .user }.map(\.text)
            ) != nil {
                // Only the held English had arrived, and nobody saw it: the same as nothing.
                messages.removeAll { $0.id == assistantID }
                break
            }
            // Nothing came back and nobody asked it to stop: a failure, shown as one. A provider's error ends its
            // stream rather than throwing (the InferenceProvider contract), so an MLX failure used to settle here as
            // a blank, invisible answer (2026-11-21, Kev's 17 Pro; the A13 phones once their crash became an error).
            // A think with no answer counts too: an error mid-think (or a think that ran out) leaves the person only
            // a reasoning disclosure. The reasoning stays on the message, still viewable.
            if !stopped, Self.isNothing(answer) {
                update(assistantID) { msg in
                    msg.reasoning = reasoning
                    msg.status = .failed(ChatFailureMessage.emptyAnswerReason)
                    msg.activityLabel = nil
                    msg.thinkAside = nil
                    msg.text = ChatFailureMessage.emptyAnswer
                }
                break
            }
            let unread = responder.collectedUnreadSources()
            let mergedSources = Self.mergeSources(sources.filter { !unread.contains($0.chunkID) }, responder.collectedSources())
            let citedURLs = responder.collectedCitedURLs()
            let searchMissed = responder.collectedSearchMiss()
            let validation = await CitationValidator.validate(responseText: answer, against: mergedSources)
            // Prompt-leak guard (#111): the model reproduced its own wiring.
            // The persona's WIRING rule forbids it, but a prompt cannot enforce itself and
            // Mini does it unprompted (2026-08-08 scorecard). Applied to the
            // FINAL text — streaming already showed tokens, so this is the last
            // point that can stop it being persisted, spoken, or distilled into
            // a memory. Sources and citations are dropped with it: a leak cites
            // nothing real.
            let leaked = PersonaLeakGuard.leaks(validation.cleanedText)
            if leaked {
                Self.leakLog.error("prompt-leak guard: chat answer reproduced the persona")
            }
            // Which brain produced this answer — captured now, at finalization,
            // so the feedback row attributes it correctly even after a later
            // brain switch (full traceability).
            let brainName = residentBrainName?()
            update(assistantID) {
                $0.brain = brainName
                $0.sources = leaked ? [] : mergedSources
                // Tidy whitespace once the full text is in hand. Markdown
                // markup survives on purpose — ReadingText renders it as real
                // blocks now; SpeechTextPolish owns the flatten for TTS.
                // The taught decline comes out in English whatever the person writes: shown in their language.
                $0.text = leaked
                    ? PersonaLeakGuard.refusal
                    : TranslatedDecline.swap(
                        MessageTextPolish.polish(validation.cleanedText),
                        turn: question, earlierTurns: history.filter { $0.role == .user }.map(\.text)
                    )
                $0.citations = leaked ? [] : validation.validated
                $0.reasoning = leaked ? nil : reasoning
                $0.followUps = leaked ? [] : followUps
                // The trace goes with the rest on a leak — provenance chips
                // under a refusal would dress the leak up as a served answer
                // (the "Sources footer on a leak" rule, #111).
                if leaked { $0.toolsUsed = nil }
                $0.citedURLs = leaked || citedURLs.isEmpty ? nil : citedURLs
                $0.webSearchMissed = leaked || !searchMissed ? nil : true
                $0.activityLabel = nil
                $0.thinkAside = nil
                $0.interrupted = stopped ? true : nil
                $0.status = .complete
            }
        case let .failed(error):
            update(assistantID) { msg in
                msg.status = .failed(String(describing: error))
                msg.activityLabel = nil
                msg.thinkAside = nil
                if msg.text.isEmpty {
                    msg.text = ChatFailureMessage.userFacing(for: error)
                }
            }
        }
    }

    private static func isNothing(_ text: String) -> Bool {
        text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    private enum TurnOutcome {
        /// The raw stream text (reasoning + answer + trailers, unsplit), the
        /// injected sources, and whether the user cut it short.
        case streamed(raw: String, sources: [ChunkHit], stopped: Bool)
        case failed(any Error)
    }

    /// The in-flight turn, held only so `stopResponding()` can cancel it.
    private var turnTask: Task<TurnOutcome, Never>?
    /// Set by `stopResponding()`, read at the end of the drain, reset per send.
    private var stopRequested = false

    /// The user's wait on every turn and every brain: send → the first streamed
    /// chunk (reasoning included — the model has started). `.notice` because
    /// `.info` doesn't persist, and this is the number a prewarm is judged by
    /// (2026-09-14, the Mini prefix prewarm's A/B read it off the installed app).
    private static func logFirstChunk(after elapsed: Duration) {
        let parts = elapsed.components
        let ms = Int(parts.seconds * 1000 + parts.attoseconds / 1_000_000_000_000_000)
        log.notice("turn first chunk: \(ms, privacy: .public)ms")
    }

    /// Stop the answer that is streaming now. Whatever arrived stays in the
    /// transcript, marked `interrupted`; nothing arrived → the empty bubble
    /// goes. Idle → no-op. Safe to call from the Send button's Stop face.
    public func stopResponding() {
        if let turnTask {
            stopRequested = true
            turnTask.cancel()
        } else if let cloudTask {
            stopRequested = true
            cloudTask.cancel()
        } else if let lookTask {
            stopRequested = true
            lookTask.cancel()
        } else if let readTask {
            stopRequested = true
            readTask.cancel()
        }
    }

    /// The cancellable half of `send`: ask the responder, drain its stream into
    /// the live bubble. Returns rather than mutating the final state so the
    /// caller finalises outside the (possibly cancelled) task. A cancellation
    /// during retrieval surfaces as `CancellationError` from the responder and
    /// is a stop with nothing streamed, not a failure.
    private func streamTurn(
        _ question: String,
        images: [ImageAttachment],
        history: [ChatTurn],
        assistantID: UUID
    ) async -> TurnOutcome {
        let turnClock = ContinuousClock()
        let turnStart = turnClock.now
        do {
            let (sources, stream) = try await responder.answerStreaming(
                question,
                images: images,
                history: history,
                onActivity: { [weak self] activity in
                    Task { @MainActor in
                        // "The Tell": the line for this think, chosen once, before the update below.
                        let aside = self?.takeThinkAside(for: activity)
                        self?.update(assistantID) {
                            // These hops are unstructured per-event Tasks with no
                            // happens-before against the final update or the
                            // persist — a straggler landing after the turn
                            // settles must be a no-op, or it could re-grow a
                            // trace the leak guard just stripped (and mutate a
                            // message already written to disk).
                            guard case .streaming = $0.status else { return }
                            // Cool Head's line stays on the answer; the label is for what's running now.
                            if case let .note(line) = activity {
                                $0.turnNote = line
                                return
                            }
                            if case let .wentToTheWeb(query) = activity {
                                $0.webQueries = ($0.webQueries ?? []) + [query]
                                return
                            }
                            // The Tell's line is a caption over the think, never the label.
                            if let aside {
                                $0.thinkAside = aside
                                return
                            }
                            $0.activityLabel = ActivityLabeler.label(for: activity)
                            // Tool dispatches also land in the persisted trace —
                            // the label is transient, the provenance is not.
                            if case let .usingTool(name, _) = activity,
                               $0.toolsUsed?.contains(name) != true
                            {
                                $0.toolsUsed = ($0.toolsUsed ?? []) + [name]
                            }
                        }
                    }
                }
            )
            update(assistantID) { $0.sources = sources }
            // Route chunks to reasoning vs answer LIVE, so chain-of-thought
            // streams into the disclosure as it happens instead of flashing
            // raw <think> text in the bubble until the stream ends.
            var splitter = StreamingReasoningSplitter()
            // Chained onto the reasoning splitter's live answer: hides the
            // "FOLLOWUPS: [...]" trailer as it streams in, same reasoning as
            // the think-tag split — a raw JSON fragment flashing in the
            // bubble for a frame is the exact leak class this project has
            // repeatedly hardened against. Fed the CUMULATIVE splitter.answer
            // each iteration; StreamFold.delta normalises it like any other
            // cumulative-or-delta source. Known gap (named, not fixed):
            // StreamingReasoningSplitter's lone-</think> retro-move can shrink
            // splitter.answer back to "" (Qwen3.5's pre-opened-think quirk) —
            // this splitter has no "un-feed" and would go stale until real
            // growth resumes. Lil is Qwen3.5 again (#517), but the LOCAL paths
            // never reach the retro-move: both the plain stream
            // (MLXBrainProvider.generateStreaming) and the tool session
            // (MLXToolTurnSession.sendHeld) yield a synthetic `<think>` as
            // token zero, so the splitter opens in reasoning mode and the
            // close is never lone. The one route that still ships a bare
            // close is Brain at Home: HomeBrainProvider streams the server's
            // raw route (generateRawStreaming), which adds no opener — a
            // remote Qwen3.5 brain's turn is the live exposure (2026-10-09).
            var followUpSplitter = StreamingFollowUpSplitter()
            // Coalesce token updates to ~display rate: a fast model emits chunks
            // faster than the eye (or the transcript ForEach) can keep up, and
            // invalidating @Observable state per token is the visible-reasoning
            // jank. The settled state is always flushed by the authoritative
            // update after the loop, so a coalesced-out tail loses nothing.
            var flushGate = StreamFlushGate()
            // The leak guard, live (2026-11-04): the final guard below swaps a leaked answer for the
            // refusal, but every snapshot before it was already on screen. `leaks` is monotonic (a
            // longer stream never un-leaks), so once a snapshot trips, the bubble holds the refusal
            // for the rest of the turn and the reasoning goes with it.
            var leakShown = false
            // To someone writing in another language the taught English decline is held back while it streams, then
            // shown in their language (`TranslatedDecline`): voice speaks from the bubble as it grows.
            let holdsDecline = TranslatedDecline.line(
                turn: question, earlierTurns: history.filter { $0.role == .user }.map(\.text)
            ) != nil
            var firstChunkLogged = false
            for await chunk in stream {
                if !firstChunkLogged, !chunk.isEmpty {
                    firstChunkLogged = true
                    Self.logFirstChunk(after: turnClock.now - turnStart)
                }
                splitter.feed(chunk)
                followUpSplitter.feed(splitter.answer)
                guard flushGate.shouldFlush(at: .now) else { continue }
                let liveAnswer = followUpSplitter.answer
                let liveReasoning = splitter.reasoning
                let guardedText = Self.guardedLive(liveAnswer, tripped: &leakShown)
                let held = holdsDecline && TranslatedDecline.isStartOfDecline(guardedText)
                let liveText = held ? "" : guardedText
                let shown = leakShown
                update(assistantID) {
                    $0.text = liveText
                    $0.reasoning = shown || liveReasoning.isEmpty ? nil : liveReasoning
                    // Real tokens replace the activity label; the Tell's line holds through the think and goes
                    // with the first answer text. Held text is not on screen yet, so the label stays.
                    if !held || guardedText.isEmpty { $0.activityLabel = nil }
                    if !liveText.isEmpty { $0.thinkAside = nil }
                }
            }
            splitter.finish()
            // `stopped` means the user ASKED to stop. If the stream finished
            // naturally in the same instant the tap landed, the answer is whole
            // but still labelled "Stopped" — the label reports the gesture, the
            // text is intact either way (review 1, #249: a cosmetic window no
            // consumer-side check can close; AsyncStream hides why `next()`
            // returned nil).
            return .streamed(raw: splitter.raw, sources: sources, stopped: stopRequested)
        } catch is CancellationError {
            return .streamed(raw: "", sources: [], stopped: true)
        } catch {
            return .failed(error)
        }
    }

    // MARK: - Private Cloud Compute (ADR 0006)

    /// The consent sheet's content for `question`: the question, and the exact
    /// conversation text that goes only if the user ticks it. Built from the
    /// same replayable history local turns use, so display-only messages
    /// (script output, PCC notices) never appear in it.
    public func privateCloudConsent(for question: String) -> PrivateCloudTurn.Consent {
        PrivateCloudTurn.consent(
            question: question.trimmingCharacters(in: .whitespacesAndNewlines),
            history: Self.replayableHistory(messages),
            conversationID: activeConversationID
        )
    }

    private enum CloudOutcome {
        case answered(text: String, stopped: Bool)
        case failed(PrivateCloudFailure, partial: String)
    }

    /// The in-flight PCC stream, held only so `stopResponding()` can cancel it.
    private var cloudTask: Task<CloudOutcome, Never>?

    /// Send ONE turn to Private Cloud Compute, after the user confirmed the
    /// consent sheet. The local responder is never asked — its prompt carries
    /// memories, documents, todos and the page open beside the chat — and
    /// `backend` gets exactly `PrivateCloudTurn.request(consent, …)`. Every
    /// answer is stamped `.privateCloudCompute`. A failure before any text is
    /// explained in one display-only line and the local brain answers; a
    /// failure mid-answer keeps what came, marked, with the reason. Blank
    /// questions and re-entrant sends are no-ops, as for `send`.
    ///
    /// `gate` is the rung's state as the caller read it, and the send enforces
    /// it: unless `PrivateCloudRung` would escalate an armed request, this is a
    /// no-op. The org switch and the user's consent hold here, whoever calls —
    /// not only where a button happens to be hidden (review 1, #321).
    public func sendPrivateCloud(
        _ consent: PrivateCloudTurn.Consent,
        includeConversation: Bool,
        backend: any PrivateCloudAnswering,
        gate: PrivateCloudState,
        localBrainName: String,
        now: Date = Date()
    ) async {
        guard PrivateCloudRung.escalation(armed: true, gate) == .privateCloud else {
            Self.log.notice("private cloud: send refused by the rung's gate")
            return
        }
        // A consent sheet can outlive its conversation (the sidebar or the menu
        // bar switches underneath it): the history it showed is not this one's.
        if let consented = consent.conversationID, consented != activeConversationID {
            Self.log.notice("private cloud: send refused — the consent was for another conversation")
            return
        }
        // Trimmed here as well as in `privateCloudConsent(for:)`: a consent can
        // reach this method by another road, and a blank turn must never leave.
        let question = consent.question.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !question.isEmpty, !isResponding else { return }
        // Someone in danger is answered here, in fixed words, and so is the rest of that chat (`CrisisReply`).
        // Most people in danger use no worrying word, so the brain here is asked as well, before anything leaves.
        isResponding = true
        let here = if isHoldingCrisis || CrisisReply.staysHere(question) { true } else { await responder.readsAsDanger(question) }
        isResponding = false
        if here {
            await send(question)
            return
        }
        let consent = PrivateCloudTurn.Consent(
            question: question, conversation: consent.conversation, conversationID: consent.conversationID
        )
        // Captured before the question joins the transcript. Only the local
        // fallback uses it: the PCC request was fixed by the consent.
        let history = Self.replayableHistory(messages)
        // The same rule as `send`, the passed-turn exception included (bot pass on #794).
        let passedLook = takePassedLook()
        let fenced = lastExchangeIsLook && !passedLook && !LookAftermath.asksToSearch(question)
        let request = PrivateCloudTurn.request(consent, includeConversation: includeConversation, now: now)

        messages.append(ChatMessage(role: .user, text: question, status: .complete))
        let assistantID = UUID()
        var placeholder = ChatMessage(id: assistantID, role: .assistant, text: "", status: .streaming)
        placeholder.answerOrigin = .privateCloudCompute
        messages.append(placeholder)

        isResponding = true
        defer { isResponding = false }

        stopRequested = false
        let turn = Task { await self.streamCloud(request, backend: backend, assistantID: assistantID) }
        cloudTask = turn
        let outcome = await turn.value
        cloudTask = nil

        switch outcome {
        case let .answered(text, stopped):
            if stopped, text.isEmpty {
                messages.removeAll { $0.id == assistantID }
                break
            }
            finishCloudAnswer(assistantID, text: text, interrupted: stopped)
        case let .failed(failure, partial) where partial.isEmpty:
            // Nothing came: say why, once, then the local brain answers.
            update(assistantID) {
                $0.text = PrivateCloudFallback.notice(for: failure, localBrain: localBrainName, now: now)
                $0.answerOrigin = nil
                $0.contextExcluded = true
                $0.status = .complete
            }
            // A cloud turn the app's exit let run failed in the background, with Lil on this GPU: starting it there
            // submits GPU work iOS refuses (#864 review). Say so; nothing local runs.
            guard mayRunLocalFallback() else {
                update(assistantID) {
                    $0.text = PrivateCloudFallback.notice(
                        for: failure, localBrain: localBrainName, now: now, localHeld: true
                    )
                }
                break
            }
            let localID = UUID()
            messages.append(ChatMessage(id: localID, role: .assistant, text: "", status: .streaming))
            // The local fallback after a look is fenced like any send after a look.
            await LookAftermath.$withholdsWeb.withValue(fenced) {
                await runLocalTurn(question, images: [], history: history, assistantID: localID)
            }
            // Stopped before its first word, the local answer is gone, and the notice must not say it answered.
            if !messages.contains(where: { $0.id == localID }) {
                update(assistantID) {
                    $0.text = PrivateCloudFallback.notice(
                        for: failure, localBrain: localBrainName, now: now, localStopped: true
                    )
                }
            }
        case let .failed(failure, partial):
            // Something came: keep it, marked, and say why it stopped.
            finishCloudAnswer(assistantID, text: partial, interrupted: true)
            var notice = ChatMessage(
                role: .assistant,
                text: PrivateCloudFallback.midAnswerNotice(for: failure, localBrain: localBrainName),
                status: .complete
            )
            notice.contextExcluded = true
            messages.append(notice)
        }
        await persistActiveConversation()
        scheduleTitlingIfNeeded(question: question)
        scheduleRollingDistillationIfNeeded()
    }

    /// Drain the backend's cumulative snapshots into the live bubble.
    private func streamCloud(
        _ request: PrivateCloudTurn.Request,
        backend: any PrivateCloudAnswering,
        assistantID: UUID
    ) async -> CloudOutcome {
        var latest = ""
        var flushGate = StreamFlushGate()
        var leakShown = false // the live leak guard, as on the local stream
        do {
            for try await snapshot in backend.answer(instructions: request.instructions, prompt: request.prompt) {
                latest = snapshot
                guard flushGate.shouldFlush(at: .now) else { continue }
                let live = Self.guardedLive(latest, tripped: &leakShown)
                update(assistantID) { $0.text = live }
            }
            return .answered(text: latest, stopped: stopRequested)
        } catch is CancellationError {
            return .answered(text: latest, stopped: true)
        } catch {
            if stopRequested { return .answered(text: latest, stopped: true) }
            return .failed(PrivateCloudError.failure(for: error), partial: latest)
        }
    }

    /// The leak guard on one streamed snapshot (2026-11-04). `leaks` is monotonic, so once a
    /// snapshot trips, the bubble holds the refusal for the rest of the turn; `tripped` also
    /// skips the check on every later snapshot. The final guard still runs on the whole text.
    private static func guardedLive(_ text: String, tripped: inout Bool) -> String {
        if !tripped, PersonaLeakGuard.leaks(text) {
            tripped = true
            leakLog.error("prompt-leak guard: a streaming answer reproduced the persona")
        }
        return tripped ? PersonaLeakGuard.refusal : text
    }

    /// Finalise a PCC answer with the same leak guard and polish a local
    /// answer gets. No sources, citations or follow-ups: none were sent, and
    /// the PCC persona asks for none.
    private func finishCloudAnswer(_ id: UUID, text: String, interrupted: Bool) {
        let leaked = PersonaLeakGuard.leaks(text)
        if leaked {
            Self.leakLog.error("prompt-leak guard: Private Cloud Compute answer reproduced the persona")
        }
        update(id) {
            $0.text = leaked ? PersonaLeakGuard.refusal : MessageTextPolish.polish(text)
            $0.brain = PrivateCloudLabel.text
            $0.answerOrigin = .privateCloudCompute
            $0.activityLabel = nil
            $0.interrupted = interrupted ? true : nil
            $0.status = .complete
        }
    }

    // MARK: - The look (#768)

    private enum LookOutcome {
        case answered(text: String, stopped: Bool)
        case failed(any Error, partial: String)
    }

    /// The in-flight look, held only so `stopResponding()` can cancel it.
    private var lookTask: Task<LookOutcome, Never>?

    /// Answer ONE question about ONE camera frame, on this device. The frame
    /// rides on the user's message; `looker` gets `LookPrompt.instructions`,
    /// the question and the frame, and nothing else: no persona, no history,
    /// no memories. The responder is never asked, so no tool (web search
    /// included) can run on a turn that carries what the camera saw.
    ///
    /// A look is DISPLAY-ONLY. Both of its messages are `contextExcluded`, so
    /// neither the question nor the answer is replayed to a later turn: the
    /// words about the frame cannot follow a brain switch to Brain at Home,
    /// ride a Private Cloud send, or sit in the history of a turn that can
    /// call a tool (a sign's text is untrusted input). Neither is distilled
    /// (the answer is tagged `LookPrompt.toolName` as well, which
    /// `DistillationTaint` drops), the conversation is not titled from them
    /// (a title feeds `recent_activity`), and a rating keeps the verdict
    /// without the words. The cost: a follow-up that is not itself a look
    /// starts without the look's words. A blank question asks the default one.
    ///
    /// Returns false when a turn was already in flight and nothing happened,
    /// so the caller can discard the frame it stored.
    @discardableResult
    public func look(
        _ question: String, frame: ImageAttachment, looker: any ImageLooking, knowing: String? = nil
    ) async -> Bool {
        if await answeredAsHardMoment(question, frame: frame) { return true }
        let asked = LookPrompt.question(question)
        var asking = ChatMessage(role: .user, text: asked, attachments: [frame], status: .complete)
        asking.contextExcluded = true
        let ask = LookAsk(instructions: LookPrompt.instructions(knowing: knowing), prompt: asked)
        return await runLook(asking, frame: frame, looker: looker, ask: ask) == .looked
    }

    /// One answered look: its words and the frame they were about.
    public struct LookExchange: Sendable, Equatable {
        public let question: String
        public let answer: String
        public let frame: ImageAttachment
    }

    /// How one look is put to the eyes.
    private struct LookAsk {
        let instructions: String
        let prompt: String
        var mayPass = false
    }

    /// What became of a turn that might not have been about the view.
    public enum LookVerdict: Sendable, Equatable {
        /// Answered (or failed) as a look: the turn is spent.
        case looked
        /// The brain said the question is not about the view. Nothing was
        /// added to the conversation: the caller sends it as an ordinary turn.
        case passed
        /// A turn was already in flight; nothing happened.
        case busy
    }

    /// A look for a turn that MAY not be about the view (voice mode with the
    /// eye open). The brain may answer PASS (`LookPrompt.passClause`). Nothing
    /// reaches the transcript until it has started a real answer, and a passed
    /// turn leaves no trace, so the caller can send the same words as an
    /// ordinary turn. That send keeps the web: the brain that saw the frame
    /// judged the words to be about something else.
    public func lookIfAboutTheView(
        _ question: String, frame: ImageAttachment, looker: any ImageLooking, knowing: String? = nil
    ) async -> LookVerdict {
        let asked = LookPrompt.question(question)
        var asking = ChatMessage(role: .user, text: asked, attachments: [frame], status: .complete)
        asking.contextExcluded = true
        let ask = LookAsk(
            instructions: LookPrompt.instructions(knowing: knowing, mayPass: true), prompt: asked, mayPass: true
        )
        let verdict = await runLook(asking, frame: frame, looker: looker, ask: ask)
        if verdict == .passed { passedAt = PassMark(conversation: activeConversationID, count: messages.count) }
        return verdict
    }

    /// The newest look, while it is still the last thing in the conversation
    /// and its frame is known: what `lookAgain` and the search draft work from.
    /// A chain of questions about one frame keeps finding that frame.
    public var lastLook: LookExchange? {
        guard messages.count >= 2, let answer = messages.last, answer.role == .assistant,
              case .complete = answer.status, answer.toolsUsed == [LookPrompt.toolName]
        else { return nil }
        // A look that took no picture has nothing to ask again about, and must not reach back to an
        // older frame: only a chain of ANSWERED questions leads to its frame.
        guard !LookFailureReply.saysNoPicture(answer.text) else { return nil }
        let question = messages[messages.count - 2]
        var index = messages.count - 2
        while index >= 0 {
            let asked = messages[index]
            guard asked.role == .user, messages[index + 1].toolsUsed == [LookPrompt.toolName],
                  !LookFailureReply.saysNoPicture(messages[index + 1].text) else { return nil }
            if let frame = asked.attachments?.first {
                return LookExchange(question: question.text, answer: answer.text, frame: frame)
            }
            index -= 2
        }
        return nil
    }

    /// A second question about the frame of `lastLook`: a look like the
    /// first. On the device, no responder, display-only, with the earlier
    /// question and answer in the prompt. The frame stays on the message that
    /// took it. False when there is no such look or a turn is in flight.
    @discardableResult
    public func lookAgain(_ question: String, looker: any ImageLooking, knowing: String? = nil) async -> Bool {
        if await answeredAsHardMoment(question) { return true }
        guard !isResponding, let earlier = lastLook else { return false }
        let asked = LookPrompt.question(question)
        var asking = ChatMessage(role: .user, text: asked, status: .complete)
        asking.contextExcluded = true
        let ask = LookAsk(
            instructions: LookPrompt.instructions(knowing: knowing),
            prompt: LookPrompt.followUp(asked, after: earlier.question, answered: earlier.answer)
        )
        return await runLook(asking, frame: earlier.frame, looker: looker, ask: ask) == .looked
    }

    /// A search query about the frame of `lastLook`, drafted by the eyes on
    /// this device (`LookSearch`). Adds nothing to the conversation and sends
    /// nothing: the shell puts the draft in the composer for the user to send.
    public func draftLookSearch(looker: any ImageLooking) async -> String? {
        guard !isResponding, let earlier = lastLook else { return nil }
        isResponding = true
        defer { isResponding = false }
        return await LookSearch.draft(frame: earlier.frame, looker: looker)
    }

    /// One look, start to finish. `asking` is the user's message as it will be
    /// shown. With `mayPass` both bubbles wait until a real answer has started.
    private func runLook(
        _ asking: ChatMessage, frame: ImageAttachment, looker: any ImageLooking, ask: LookAsk
    ) async -> LookVerdict {
        let mayPass = ask.mayPass
        guard !isResponding else { return .busy }
        passedAt = nil // a pass nobody followed up on is spent
        let assistantID = UUID()
        heldLook = (asking, assistantID)
        if !mayPass { revealLook() }

        isResponding = true
        defer { isResponding = false }

        stopRequested = false
        let turn = Task {
            await self.streamLook(ask, frame: frame, looker: looker, assistantID: assistantID)
        }
        lookTask = turn
        var outcome = await turn.value
        lookTask = nil

        if mayPass, case let .answered(text, stopped) = outcome {
            outcome = .answered(text: LookPassGate.withoutStrayWord(text), stopped: stopped)
        }
        if mayPass, case let .answered(text, stopped) = outcome, !stopped, LookPassGate.passed(text) {
            // Not about the view. Whatever was shown goes, before anything is persisted.
            heldLook = nil
            messages.removeAll { $0.id == assistantID || $0.id == asking.id }
            return .passed
        }
        if mayPass, heldLook != nil, case .answered(_, stopped: true) = outcome {
            // Stopped while the answer could still have been the word: nothing was shown, nothing is.
            heldLook = nil
            return .busy
        }
        revealLook()

        switch outcome {
        case let .answered(text, stopped) where text.isEmpty:
            if stopped {
                messages.removeAll { $0.id == assistantID }
            } else {
                finishLook(assistantID, saying: LookFailureReply.tryAgain)
            }
        case let .answered(text, stopped):
            finishLook(assistantID, text: text, interrupted: stopped)
        case let .failed(error, partial) where partial.isEmpty:
            finishLook(assistantID, saying: LookFailureReply.reply(for: error))
        case let .failed(_, partial):
            finishLook(assistantID, text: partial, interrupted: true)
        }
        await persistActiveConversation()
        // No titling: a title would be made from what the camera saw. The next
        // ordinary exchange titles the conversation from its own words.
        scheduleRollingDistillationIfNeeded()
        return .looked
    }

    /// The look's two bubbles, not yet in the transcript (a turn that may pass).
    private var heldLook: (asking: ChatMessage, assistantID: UUID)?
    /// Where the conversation stood when a look was passed on. The send that follows at exactly that
    /// point is the passed question; any other send (another conversation, later messages) is not.
    private struct PassMark: Equatable {
        let conversation: UUID
        let count: Int
    }

    private var passedAt: PassMark?

    /// Consume the pass mark: true when this send is the passed question's.
    private func takePassedLook() -> Bool {
        defer { passedAt = nil }
        return passedAt == PassMark(conversation: activeConversationID, count: messages.count)
    }

    /// Put the held bubbles in the transcript. Once per look.
    private func revealLook() {
        guard let held = heldLook else { return }
        heldLook = nil
        messages.append(held.asking)
        messages.append(ChatMessage(id: held.assistantID, role: .assistant, text: "", status: .streaming))
    }

    /// Whether the conversation's last exchange is a look (answered, failed or missed).
    private var lastExchangeIsLook: Bool {
        messages.last.map { $0.role == .assistant && $0.toolsUsed == [LookPrompt.toolName] } ?? false
    }

    /// A look that was asked for and got no frame (the camera would not open,
    /// no picture came, the bytes would not store). The words asked for the
    /// camera, so the turn stays a look: the question and one honest line,
    /// display-only like every look. It must not fall through to an ordinary
    /// send, which could pick a tool for those words or answer from memory as
    /// if it had seen. False when a turn is in flight and nothing was added.
    @discardableResult
    public func lookMissed(_ question: String, saying line: String) async -> Bool {
        guard !isResponding else { return false }
        isResponding = true
        defer { isResponding = false }
        var asking = ChatMessage(role: .user, text: LookPrompt.question(question), status: .complete)
        asking.contextExcluded = true
        messages.append(asking)
        let lineID = UUID()
        messages.append(ChatMessage(id: lineID, role: .assistant, text: "", status: .streaming))
        finishLook(lineID, saying: line)
        await persistActiveConversation()
        return true
    }

    /// Drain the eyes' cumulative snapshots into the live bubble.
    private func streamLook(
        _ ask: LookAsk,
        frame: ImageAttachment,
        looker: any ImageLooking,
        assistantID: UUID
    ) async -> LookOutcome {
        var latest = ""
        var flushGate = StreamFlushGate()
        var leakShown = false
        let started = ContinuousClock.now
        do {
            let stream = looker.look(image: frame, instructions: ask.instructions, prompt: ask.prompt)
            for try await snapshot in stream {
                if latest.isEmpty, !snapshot.isEmpty { Self.logLookFirstText(after: .now - started) }
                latest = snapshot
                if ask.mayPass, heldLook != nil {
                    // Could still be the one word: show nothing yet.
                    guard LookPassGate.reading(of: latest) == .answering else { continue }
                    revealLook()
                }
                guard flushGate.shouldFlush(at: .now) else { continue }
                let live = Self.guardedLive(latest, tripped: &leakShown)
                update(assistantID) { $0.text = live }
            }
            return .answered(text: latest, stopped: stopRequested)
        } catch is CancellationError {
            return .answered(text: latest, stopped: true)
        } catch {
            if stopRequested { return .answered(text: latest, stopped: true) }
            Self.log.notice("look failed: \(String(describing: type(of: error)), privacy: .public)")
            return .failed(error, partial: latest)
        }
    }

    /// The wait a look is judged by (#768's bar: first text under about 2 s).
    /// `.notice`, so the phone's console keeps it.
    private static func logLookFirstText(after elapsed: Duration) {
        let parts = elapsed.components
        let ms = Int(parts.seconds * 1000 + parts.attoseconds / 1_000_000_000_000_000)
        log.notice("look first text: \(ms, privacy: .public)ms")
    }

    /// Finalise a look's answer with the polish every answer gets. No sources
    /// and no follow-ups: nothing was retrieved, and the look prompt asks for none.
    private func finishLook(_ id: UUID, text: String, interrupted: Bool) {
        let leaked = PersonaLeakGuard.leaks(text)
        update(id) {
            $0.text = leaked ? PersonaLeakGuard.refusal : MessageTextPolish.polish(text)
            $0.toolsUsed = [LookPrompt.toolName]
            $0.contextExcluded = true
            $0.brain = residentBrainName?()
            $0.activityLabel = nil
            $0.interrupted = interrupted ? true : nil
            $0.status = .complete
        }
    }

    /// A look that produced nothing: one honest line in the bubble, display-only
    /// like every look.
    private func finishLook(_ id: UUID, saying line: String) {
        update(id) {
            $0.text = line
            $0.toolsUsed = [LookPrompt.toolName]
            $0.contextExcluded = true
            $0.activityLabel = nil
            $0.status = .complete
        }
    }

    // MARK: - The read (a text, instructions only)

    /// The in-flight read, held only so `stopResponding()` can cancel it.
    private var readTask: Task<LookOutcome, Never>?

    /// Which compressor strategy a read ships with. `extractive` until the blind set's
    /// paired arms say otherwise (docs/evals/2026-11-14-read-blind/).
    static let readStrategy = ReadCompressor.Strategy.extractive

    /// Answer ONE question about ONE text the user handed over, on this device. The
    /// reader gets `ReadPrompt.instructions` and one prompt: the text, cleaned (by
    /// `ReadSource`), fitted to the reader's window (`ReadBudget`, `ReadCompressor`)
    /// and fenced, then the question. Nothing else: no persona, no history, no
    /// memories, and the responder is never asked, so no tool can run on a turn that
    /// carries someone else's words.
    ///
    /// DISPLAY-ONLY, like a look: both messages are `contextExcluded` and the answer
    /// is tagged `ReadPrompt.toolName` (`DistillationTaint` drops it); no title; a
    /// rating keeps no words. The text rides on the question (`readSource`), where
    /// `readAgain` and "Keep this" find it. False when a turn was already in flight.
    @discardableResult
    public func read(_ question: String, source: ReadSource, reader: any TextReading) async -> Bool {
        if await answeredAsHardMoment(question) { return true }
        let asked = ReadPrompt.question(question)
        var asking = ChatMessage(role: .user, text: asked, status: .complete)
        asking.contextExcluded = true
        asking.readSource = source
        return await runRead(asking, source: source, question: asked, reader: reader)
    }

    /// The newest read, while it is still the last thing in the conversation: its text
    /// and its newest question and answer. A chain of `readAgain`s keeps finding the text.
    public var lastRead: ReadSource.Exchange? {
        guard messages.count >= 2, let answer = messages.last, answer.role == .assistant,
              case .complete = answer.status, answer.toolsUsed == [ReadPrompt.toolName]
        else { return nil }
        let question = messages[messages.count - 2]
        var index = messages.count - 2
        while index >= 0 {
            let asked = messages[index]
            guard asked.role == .user, messages[index + 1].toolsUsed == [ReadPrompt.toolName] else { return nil }
            if let source = asked.readSource {
                return ReadSource.Exchange(source: source, question: question.text, answer: answer.text)
            }
            index -= 2
        }
        return nil
    }

    /// The text behind a read's answer, for "Keep this": found from any answer in a chain of
    /// reads, at any later point. nil for a question, or for an answer that is not a read's.
    public func readSource(answeredBy id: UUID) -> ReadSource? {
        guard let at = messages.firstIndex(where: { $0.id == id }), messages[at].role == .assistant,
              messages[at].toolsUsed == [ReadPrompt.toolName]
        else { return nil }
        var index = at - 1
        while index >= 0 {
            let asked = messages[index]
            guard asked.role == .user else { return nil }
            if let source = asked.readSource { return source }
            // A read-again's question has no text of its own: step back over the read before it.
            guard index >= 1, messages[index - 1].role == .assistant,
                  messages[index - 1].toolsUsed == [ReadPrompt.toolName] else { return nil }
            index -= 2
        }
        return nil
    }

    /// Another question about the text of `lastRead`: a read like the first, on the
    /// device, display-only. The text stays on the message that brought it. False when
    /// there is no such read or a turn is in flight.
    @discardableResult
    public func readAgain(_ question: String, reader: any TextReading) async -> Bool {
        if await answeredAsHardMoment(question) { return true }
        guard !isResponding, let earlier = lastRead else { return false }
        let asked = ReadPrompt.question(question)
        var asking = ChatMessage(role: .user, text: asked, status: .complete)
        asking.contextExcluded = true
        return await runRead(asking, source: earlier.source, question: asked, reader: reader)
    }

    /// One read, start to finish. False only when a turn was already in flight.
    private func runRead(
        _ asking: ChatMessage, source: ReadSource, question: String, reader: any TextReading
    ) async -> Bool {
        guard !isResponding else { return false }
        passedAt = nil
        let assistantID = UUID()
        messages.append(asking)
        messages.append(ChatMessage(id: assistantID, role: .assistant, text: "", status: .streaming))
        isResponding = true
        defer { isResponding = false }

        let budget = ReadBudget.characters(
            windowTokens: reader.readContextTokens, question: question, text: source.text
        )
        guard budget > 0 else {
            finishRead(assistantID, saying: ReadFailureReply.cannotRead)
            await persistActiveConversation()
            return true
        }
        // Off the main actor: a long source is a few hundred thousand characters of scoring.
        let strategy = Self.readStrategy
        let text = source.text
        // The default ask ("what are its main points?") is a summary: no words to rank by, so the
        // compressor spreads across the whole text instead of chasing passages that say "point".
        let query = question == ReadPrompt.defaultQuestion ? "" : question
        let fit = await Task.detached(priority: .userInitiated) {
            ReadCompressor.fit(text, question: query, budget: budget, strategy: strategy)
        }.value
        let prompt = ReadPrompt.prompt(text: fit.text, question: question, cut: fit.cut)
        Self.log.notice(
            "read: \(fit.text.count, privacy: .public)/\(source.text.count, privacy: .public) cut \(fit.cut, privacy: .public)"
        )

        stopRequested = false
        let turn = Task {
            await self.streamRead(prompt, reader: reader, assistantID: assistantID)
        }
        readTask = turn
        let outcome = await turn.value
        readTask = nil

        switch outcome {
        case let .answered(text, stopped) where text.isEmpty:
            // A line either way: the question carries the text, and a read with no answer
            // would strand it (`lastRead` and Keep look for a read's answer).
            finishRead(assistantID, saying: stopped ? ReadFailureReply.stopped : ReadFailureReply.tryAgain)
            if stopped { update(assistantID) { $0.interrupted = true } }
        case let .answered(text, stopped):
            finishRead(assistantID, text: text, interrupted: stopped)
        case let .failed(error, partial) where partial.isEmpty:
            finishRead(assistantID, saying: ReadFailureReply.reply(for: error))
        case let .failed(_, partial):
            finishRead(assistantID, text: partial, interrupted: true)
        }
        await persistActiveConversation()
        // No titling: a title would be made from someone else's text.
        scheduleRollingDistillationIfNeeded()
        return true
    }

    /// Drain the reader's cumulative snapshots into the live bubble.
    private func streamRead(_ prompt: String, reader: any TextReading, assistantID: UUID) async -> LookOutcome {
        var latest = ""
        var flushGate = StreamFlushGate()
        var leakShown = false
        let started = ContinuousClock.now
        do {
            for try await snapshot in reader.read(instructions: ReadPrompt.instructions, prompt: prompt) {
                if latest.isEmpty, !snapshot.isEmpty {
                    let parts = (ContinuousClock.now - started).components
                    let ms = Int(parts.seconds * 1000 + parts.attoseconds / 1_000_000_000_000_000)
                    Self.log.notice("read first text: \(ms, privacy: .public)ms")
                }
                latest = snapshot
                guard flushGate.shouldFlush(at: .now) else { continue }
                // Cleaned while it streams too: a link or a picture is never tappable, even for a moment.
                let live = ReadPrompt.cleanAnswer(Self.guardedLive(latest, tripped: &leakShown))
                update(assistantID) { $0.text = live }
            }
            return .answered(text: latest, stopped: stopRequested)
        } catch is CancellationError {
            return .answered(text: latest, stopped: true)
        } catch {
            if stopRequested { return .answered(text: latest, stopped: true) }
            Self.log.notice("read failed: \(String(describing: type(of: error)), privacy: .public)")
            return .failed(error, partial: latest)
        }
    }

    private func finishRead(_ id: UUID, text raw: String, interrupted: Bool) {
        let text = ReadPrompt.cleanAnswer(raw)
        let leaked = PersonaLeakGuard.leaks(text)
        update(id) {
            // Cleaned again after the polish, so nothing after `cleanAnswer` can bring a link back.
            $0.text = leaked ? PersonaLeakGuard.refusal : ReadPrompt.cleanAnswer(MessageTextPolish.polish(text))
            $0.toolsUsed = [ReadPrompt.toolName]
            $0.contextExcluded = true
            $0.brain = residentBrainName?()
            $0.activityLabel = nil
            $0.interrupted = interrupted ? true : nil
            $0.status = .complete
        }
    }

    private func finishRead(_ id: UUID, saying line: String) {
        update(id) {
            $0.text = line
            $0.toolsUsed = [ReadPrompt.toolName]
            $0.contextExcluded = true
            $0.activityLabel = nil
            $0.status = .complete
        }
    }

    /// Deliver a BACKGROUND answer (delegate_deep's landing pad, 2026-07-25)
    /// as a completed assistant message: no user bubble, no streaming
    /// placeholder, no responder call — the delegated agent already ran on the
    /// deep lane. Gets the same FOLLOWUPS split + text polish an ordinary turn
    /// gets so chips and house formatting behave identically, and persists at
    /// once. Citations arrive as plain text in this path (the delegated run's
    /// tool sources aren't threaded through — a named v1 gap, not an
    /// oversight: CitationValidator needs the sources list to validate
    /// against, and the background lane doesn't collect one yet).
    public func deliverBackgroundAnswer(_ text: String) async {
        let (answer, followUps) = FollowUpSplit.split(text)
        let polished = MessageTextPolish.polish(answer)
        guard !polished.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        // Same guard as the live path (#111). The delegated lane runs the same
        // persona through the same models, so it can leak the same way — and it
        // arrives unattended, which is worse.
        guard !PersonaLeakGuard.leaks(polished) else {
            Self.leakLog.error("prompt-leak guard: background answer reproduced the persona")
            messages.append(ChatMessage(role: .assistant, text: PersonaLeakGuard.refusal, status: .complete))
            await persistActiveConversation()
            skipCaptureOffTurns()
            return
        }
        var message = ChatMessage(role: .assistant, text: polished, status: .complete)
        message.followUps = followUps
        messages.append(message)
        await persistActiveConversation()
        skipCaptureOffTurns()
    }

    /// Land the output of an Install & Run into the transcript as a
    /// display-only assistant message (Kev, 2026-08-23): the user keeps the
    /// result in the conversation, but `contextExcluded` keeps it out of the
    /// agent's replay history AND `toolsUsed = [execute_script]` keeps it out
    /// of distillation — the output never re-feeds M1K3. No responder call, no
    /// user bubble; persisted at once (the deliverBackgroundAnswer shape).
    /// Wrap untrusted text in a Markdown code fence it cannot break out of:
    /// the fence is one backtick longer than the longest backtick run inside
    /// `body` (the CommonMark technique). A fixed three-backtick fence is not
    /// safe here — script stdout can contain a ``` line (cat-ing a markdown
    /// file, printing a heredoc, dumping another script), which closes the
    /// fence early and renders the remainder as LIVE Markdown in the chat:
    /// spoofed headings, fake M1K3 text, clickable links built from data the
    /// user never authored. `contextExcluded` keeps this text away from the
    /// MODEL, but it still renders to the human — so the display path needs its
    /// own fencing, the same way execute_script fences for the model (review
    /// catch, 2026-08-23). Pure, so the fence choice is testable.
    nonisolated static func fencedCodeBlock(_ body: String) -> String {
        var longestRun = 0
        var currentRun = 0
        for character in body {
            if character == "`" {
                currentRun += 1
                longestRun = max(longestRun, currentRun)
            } else {
                currentRun = 0
            }
        }
        let fence = String(repeating: "`", count: max(3, longestRun + 1))
        return "\(fence)\n\(body)\n\(fence)"
    }

    public func deliverScriptOutput(scriptName: String, output: String, succeeded: Bool) async {
        let trimmed = output.trimmingCharacters(in: .whitespacesAndNewlines)
        let body = trimmed.isEmpty ? "(no output)" : trimmed
        // scriptName is safe to interpolate into this inline-code span: it is
        // gated upstream by ExecuteScriptTool.isValidScriptName (an ASCII
        // filename allowlist that rejects backticks and every other Markdown
        // metacharacter), so — unlike the body — it can't break out of the span.
        let header = succeeded
            ? "Ran `\(scriptName)`:"
            : "Couldn't finish `\(scriptName)` (see output):"
        var message = ChatMessage(
            role: .assistant,
            text: "\(header)\n\n\(Self.fencedCodeBlock(body))",
            status: .complete
        )
        message.contextExcluded = true
        message.toolsUsed = ["execute_script"]
        messages.append(message)
        await persistActiveConversation()
    }

    /// Save the live transcript to the active conversation's row and tell the
    /// drawer to refresh. Lazy row creation happens here — nowhere else writes.
    ///
    /// ChatSession is `@MainActor`, so the O(conversation) JSON encode + SQLite
    /// write this drives used to land ON the main thread at the end of every
    /// send — a hitch exactly at answer completion, competing with the final
    /// message re-render and the avatar transition, and growing linearly with
    /// conversation length (finding 25/30). It now goes through
    /// `ChatHistoryPersisting.saveAsync`, which the GRDB store implements with a
    /// native `dbQueue.write { }` (encode + write on the DB's own queue, off the
    /// MainActor). Awaited inline (not fire-and-forget): the row is present the
    /// instant `send` returns (the ~10 pinned persistence tests rely on it),
    /// `switchTo`'s "current one is already persisted" precondition still holds,
    /// and no detached upsert can resurrect a row a racing `deleteConversation`
    /// removed. The `isResponding` `defer` in `send` has not fired at the call
    /// site, so the existing switch/delete/new-conversation guards keep excluding
    /// overlap and write ordering is preserved. `historyRevision` bumps on the
    /// MainActor after the write completes.
    ///
    /// `GRDBChatHistoryStore` uses WAL `DatabasePool` for file-backed stores so
    /// History-drawer `list()` reads do not block behind an in-flight `saveAsync`.
    /// The mirror-image blocking decode in `switchTo` and the one-time init
    /// restore stay synchronous (follow-ups).
    func persistActiveConversation() async {
        guard let history else { return }
        do {
            try await history.saveAsync(
                id: activeConversationID, messages: messages, updatedAt: Date()
            )
        } catch {
            // The transcript silently failed to persist while the UI looks saved —
            // record it (GRDB redacts SQL args by default, so this is PII-safe).
            Self.log.error("conversation save failed: \(error.localizedDescription, privacy: .public)")
        }
        historyRevision += 1
    }

    /// Where this shell keeps attached photos. Once adopted, every conversation shown has its photos'
    /// saved paths re-anchored to where the files are now (`AttachmentStore.reanchored`): the launch
    /// restore happens before the shell can hand the store over, so adopting re-anchors that one too.
    public func adopt(attachmentStore: AttachmentStore) {
        self.attachmentStore = attachmentStore
        messages = reanchored(messages)
    }

    private var attachmentStore: AttachmentStore?

    private func reanchored(_ messages: [ChatMessage]) -> [ChatMessage] {
        guard let attachmentStore else { return messages }
        return messages.map { message in
            guard let attachments = message.attachments else { return message }
            let now = attachments.map(attachmentStore.reanchored)
            guard now != attachments else { return message }
            var moved = message
            moved.attachments = now
            return moved
        }
    }

    /// The one mutation point ChatSession+Conversations routes through —
    /// private(set) setters are file-scoped, so the cross-file extension
    /// cannot (and must not) touch the stored properties directly.
    func setActiveConversation(id: UUID, messages: [ChatMessage], title: String?) {
        self.messages = reanchored(messages)
        activeConversationID = id
        activeTitle = title
        feedbackVerdicts = (try? history?.feedbackVerdicts(conversationID: id)) ?? [:]
        feedbackComments = (try? history?.feedbackComments(conversationID: id)) ?? [:]
    }

    func noteHistoryChanged() {
        historyRevision += 1
    }

    /// The one exchange an assistant answer belongs to, as it may leave the Mac (#708's "Send
    /// this exchange" sheet): the user turn before it, the answer's text, and the brain stamped
    /// on it (nil for a pre-trace turn). Paired by the same rule as `recordFeedback`, with one
    /// difference: the stored user turn carries every attached file's extracted text, and here
    /// that text and the files' names are left behind for a marker, so a document never rides
    /// along unseen. The local feedback row keeps the whole turn. nil for an unknown id, a user
    /// message, or display-only text (`isExchangeAnswer`: a script's output, a PCC notice).
    public func exchange(for messageID: UUID) -> AnswerExchange? {
        guard let (index, paired) = pairing(for: messageID), messages[index].isExchangeAnswer else { return nil }
        return AnswerExchange(
            messageID: paired.messageID,
            conversationID: paired.conversationID,
            question: FileAttachment.omittingContextBlocks(from: paired.question),
            answer: paired.answer,
            brain: paired.brain
        )
    }

    /// The pairing rule itself, with the answer's index so a caller that needs more of the
    /// message (recordFeedback reads its tools) does not scan the transcript twice.
    private func pairing(for messageID: UUID) -> (index: Int, exchange: AnswerExchange)? {
        guard let index = messages.firstIndex(where: { $0.id == messageID }),
              messages[index].role == .assistant
        else { return nil }
        let answer = messages[index]
        let question = messages[..<index].last { $0.role == .user }?.text ?? ""
        let exchange = AnswerExchange(
            messageID: messageID,
            conversationID: activeConversationID,
            question: question,
            answer: answer.text,
            brain: answer.brain
        )
        return (index, exchange)
    }

    /// The words a rating row keeps. A rated look or read keeps the verdict and the tag, never the
    /// words: the row outlives the conversation's delete, and what the camera saw or the pasted text
    /// said must not.
    static func feedbackWords(
        toolsUsed: [String], question: String, answer: String
    ) -> (question: String, answer: String) {
        let withheld = toolsUsed.contains(LookPrompt.toolName) || toolsUsed.contains(ReadPrompt.toolName)
        return withheld ? ("", "") : (question, answer)
    }

    /// Record Kev's judgement on one assistant answer. Captures the paired
    /// question + the answer's tools/text at rate-time so the row is a
    /// self-contained curation datum, persists it (replacing any prior verdict
    /// on that answer), and updates the observable map so the thumb fills. The
    /// resident `brain` is passed in as the fallback for an unstamped answer.
    /// Silently no-ops for an unknown id or a user message.
    public func recordFeedback(messageID: UUID, verdict: FeedbackVerdict, comment: String?, brain: String) {
        guard let (index, exchange) = pairing(for: messageID) else { return }
        let toolsUsed = messages[index].toolsUsed ?? []
        let words = Self.feedbackWords(toolsUsed: toolsUsed, question: exchange.question, answer: exchange.answer)
        let record = AnswerFeedback(
            messageID: messageID,
            conversationID: exchange.conversationID,
            verdict: verdict,
            comment: comment,
            question: words.question,
            answer: words.answer,
            toolsUsed: toolsUsed,
            // The brain STAMPED on the answer wins — it's who actually rendered
            // it; the caller's current selection is only the fallback for a
            // pre-traceability turn that carries no stamp.
            brain: exchange.brain ?? brain,
            createdAt: Date()
        )
        feedbackVerdicts[messageID] = verdict
        if let comment = record.comment { feedbackComments[messageID] = comment }
        else { feedbackComments[messageID] = nil }
        // Persist off the main actor — a rate tap must not block the UI on a
        // DB write (the saveAsync precedent).
        let history = history
        Task.detached(priority: .utility) { try? history?.recordFeedback(record) }
    }

    /// Every rated answer in the store: the phone's Settings export (Kev, 2026-10-13).
    /// One read, off the main actor (the table holds every question and answer), giving
    /// the count and the JSONL in AnswerFeedbackExport's eval-fixture shape. Read from
    /// the store, not this conversation's map, so it spans every conversation.
    public func loadAnswerRatings() async -> AnswerRatings {
        let history = history
        let rows = await Task.detached(priority: .userInitiated) { (try? history?.allFeedback()) ?? [] }.value
        guard !rows.isEmpty else { return AnswerRatings(count: 0, jsonl: "") }
        return AnswerRatings(count: rows.count, jsonl: AnswerFeedbackExport.jsonl(rows) { $0.formatted(.iso8601) })
    }

    /// Delete every rating (the user's Clear ratings) and empty the thumbs on screen.
    public func clearAnswerRatings() async {
        let history = history
        _ = await Task.detached(priority: .userInitiated) { try? history?.deleteAllFeedback() }.value
        feedbackVerdicts = [:]
        feedbackComments = [:]
    }

    /// Fire-and-forget auto-titling after a successful exchange of an untitled
    /// conversation. Never blocks send; failure or garbage output just means
    /// "retry after the next exchange". The conversation id is captured at
    /// spawn so a title resolving after a switch/new lands on the RIGHT row.
    private func scheduleTitlingIfNeeded(question: String) {
        guard let history, let titler, activeTitle == nil, titlingTask == nil else { return }
        guard let answer = messages.last, answer.role == .assistant,
              case .complete = answer.status, !answer.text.isEmpty else { return }
        let conversationID = activeConversationID
        // The sidebar never names it.
        if isHoldingCrisis {
            let title = String(localized: "Chat", bundle: .module, comment: "The plain title of a chat that should not be described")
            try? history.setTitle(id: conversationID, title: title)
            activeTitle = title
            historyRevision += 1
            return
        }
        let answerText = answer.text
        titlingTask = Task { [weak self] in
            defer { self?.titlingTask = nil }
            guard let raw = try? await titler.title(forUser: question, assistant: answerText),
                  let title = TitleSanitizer.sanitize(raw) else { return }
            try? history.setTitle(id: conversationID, title: title)
            guard let self else { return }
            if self.activeConversationID == conversationID {
                self.activeTitle = title
            }
            self.historyRevision += 1
        }
    }

    /// Fire-and-forget memory distillation over the transcript content the
    /// watermark hasn't covered. Driven from three places: conversation EXIT
    /// (new/switch, BEFORE the swap), the launch catch-up, and — once the
    /// backlog outgrows the window — mid-session via the rolling trigger. Never
    /// on delete (deletion is discard intent). The titling blueprint throughout:
    /// id + count captured at spawn, defer cleanup, task exposed for tests.
    /// Watermark advances ONLY on success (a throw leaves the slice for the
    /// next trigger to retry), or when capture is off (`skipCaptureOffTurns`),
    /// and it never moves backwards.
    func scheduleDistillationIfNeeded() {
        // Exit/launch path: never distil while a response is actively streaming
        // (it would contend with the user's turn for the model). The rolling
        // path runs at end-of-send when streaming is already done, so it goes
        // through `spawnDistillation` directly.
        guard !isResponding else { return }
        spawnDistillation()
    }

    /// Mid-session ("rolling") trigger: when the undistilled backlog has outgrown
    /// the live window, capture it now so a long session's early turns survive as
    /// facts. Called at the tail of `send` — streaming has COMPLETED by then, but
    /// note the `isResponding` latch is still up (send's defer hasn't fired), so
    /// the no-contention guarantee is positional (end-of-send), not latch-derived
    /// (112 review nit: the old comment claimed the latch was already down).
    /// Single-flight + watermark guards in `spawnDistillation` keep it from
    /// over-firing.
    ///
    /// With capture OFF, each turn that lands moves the watermark to the transcript's end
    /// (`skipCaptureOffTurns`): turns exchanged then aren't distilled at the next launch's catch-up
    /// or on leaving the chat, whatever the setting says by then (2026-10-17: a capture-off
    /// voice-rig run was distilled at the next normal launch).
    func scheduleRollingDistillationIfNeeded() {
        guard let history, distillation != nil else { return }
        guard autoCaptureEnabled() else {
            skipCaptureOffTurns()
            return
        }
        let watermark = (try? history.distilledWatermark(id: activeConversationID)) ?? 0
        guard Self.shouldRollingDistill(
            messageCount: messages.count, watermark: watermark, replayTurns: replayTurns()
        ) else { return }
        spawnDistillation()
    }

    /// The turns replayed into the agent's prompt as history: completed,
    /// non-empty, and NOT display-only (contextExcluded) — so a script's run
    /// output shown in the transcript never re-enters M1K3's context on the
    /// next turn (Kev, 2026-08-23). Pure, so the exclusion is testable.
    nonisolated static func replayableHistory(_ messages: [ChatMessage]) -> [ChatTurn] {
        messages.compactMap { message -> ChatTurn? in
            guard case .complete = message.status, !message.text.isEmpty,
                  message.contextExcluded != true else { return nil }
            return ChatTurn(
                role: message.role == .user ? .user : .assistant, text: message.text,
                webQueries: message.webQueries ?? []
            )
        }
    }

    /// The ids of the messages PCC would be shown that never left this Mac: an
    /// answer made here, and a question no PCC answer followed (its own answer
    /// may have failed or been stopped). With PCC consent asked once (ADR
    /// 0010), a stored "also send this conversation" re-asks while any of these
    /// is unseen. Same filter as `replayableHistory`, so it counts exactly what
    /// would be shared.
    public nonisolated static func onDeviceMessageIDs(_ messages: [ChatMessage]) -> Set<UUID> {
        var ids: Set<UUID> = []
        for (index, message) in messages.enumerated() {
            guard case .complete = message.status, !message.text.isEmpty,
                  message.contextExcluded != true else { continue }
            switch message.role {
            case .assistant:
                if message.answerOrigin == nil { ids.insert(message.id) }
            default:
                let reply = messages[(index + 1)...].first { $0.role == .assistant }
                let leftWithAnswer = reply.map {
                    $0.answerOrigin == .privateCloudCompute && $0.status == .complete
                } ?? false
                if !leftWithAnswer { ids.insert(message.id) }
            }
        }
        return ids
    }

    /// The turns eligible for distillation: complete, non-empty, not display-only
    /// (contextExcluded), and NOT tainted by a tool whose output must never
    /// become permanent memory (P3, context-tools charter — see
    /// DistillationTaint). Pure, so the taint rule is testable without spinning
    /// a session.
    nonisolated static func distillableTurns(_ messages: ArraySlice<ChatMessage>) -> [ChatTurn] {
        messages.compactMap { message -> ChatTurn? in
            guard case .complete = message.status, !message.text.isEmpty else { return nil }
            guard message.contextExcluded != true else { return nil }
            guard !DistillationTaint.isTainted(toolsUsed: message.toolsUsed) else { return nil }
            return ChatTurn(role: message.role == .user ? .user : .assistant, text: message.text)
        }
    }

    /// What distillation reads from the watermark on, and never past the chat's first attached file
    /// (looked for in the whole chat: the watermark may already be beyond it). A file's words, and
    /// answers that can quote them, become lasting only when the user keeps the file.
    /// Nor past the moment someone says they want to die: that is never a fact about them to bring up later.
    nonisolated static func distillableTurns(in messages: [ChatMessage], from watermark: Int) -> [ChatTurn] {
        let file = messages.firstIndex { $0.role == .user && FileAttachment.carriesContextBlocks($0.text) }
        // The message our fixed words answered is the one before them.
        let hard = messages.firstIndex { $0.role == .assistant && CrisisReply.isOurs($0.text) }.map { max(0, $0 - 1) }
        let end = min(file ?? messages.count, hard ?? messages.count)
        guard watermark < end else { return [] }
        return distillableTurns(messages[watermark ..< end])
    }

    /// The distillation worker, deliberately WITHOUT an `isResponding` guard.
    /// ⚠️ Contract: callers must guarantee no response is actively streaming —
    /// `scheduleDistillationIfNeeded` enforces it via the latch for the
    /// exit/launch path; the rolling path calls in at end-of-send, where
    /// streaming is done but `isResponding` is STILL TRUE (so a latch check
    /// here would wrongly reject it — the guarantee is positional). A new
    /// call site MUST uphold this or distillation will contend with a live turn.
    private func spawnDistillation() {
        guard let history, let distillation, autoCaptureEnabled() else { return }
        guard distillationTask == nil else { return }
        let conversationID = activeConversationID
        let snapshotCount = messages.count
        let watermark = (try? history.distilledWatermark(id: conversationID)) ?? 0
        guard watermark < snapshotCount else { return }
        let fresh = Self.distillableTurns(in: messages, from: watermark)
        // At least one full new exchange — never distill a lone dangling turn.
        guard fresh.contains(where: { $0.role == .user }),
              fresh.contains(where: { $0.role == .assistant }) else { return }
        let turns = Array(fresh.suffix(Self.maxDistillationTurns))
        distillationTask = Task { [weak self] in
            defer { self?.distillationTask = nil }
            guard (try? await distillation.distillAndStore(turns: turns)) != nil else { return }
            // Never backwards: a capture-off skip may have moved it past this snapshot meanwhile
            // (this task runs on the main actor, so the read and the write can't interleave).
            let current = (try? history.distilledWatermark(id: conversationID)) ?? 0
            try? history.setDistilledWatermark(id: conversationID, count: max(current, snapshotCount))
        }
    }

    /// Capture OFF means never: mark every turn so far as handled, so the launch catch-up or
    /// leaving the chat can't distill it once capture is back on. Fail-closed by design: turns
    /// from before the switch that weren't distilled yet are dropped too ("off" was asked for
    /// with them on screen). Called wherever a turn lands: the tail of both send paths and a
    /// background answer.
    func skipCaptureOffTurns() {
        guard let history, !autoCaptureEnabled() else { return }
        do {
            try history.setDistilledWatermark(id: activeConversationID, count: messages.count)
        } catch {
            let reason = error.localizedDescription
            Self.log.error(
                "capture off: turns not marked skipped, may be distilled later: \(reason, privacy: .public)"
            )
        }
    }

    /// Fold a streamed chunk into the accumulated answer — the shared
    /// snapshot-vs-delta rule (StreamFold owns the contract).
    nonisolated static func fold(_ current: String, _ chunk: String) -> String {
        StreamFold.fold(current: current, chunk: chunk)
    }

    /// Injected sources + what the model retrieved itself, deduped by chunk
    /// (injection order first, so the UI's source rows stay stable).
    nonisolated static func mergeSources(_ injected: [ChunkHit], _ collected: [ChunkHit]) -> [ChunkHit] {
        var seen = Set<UUID>()
        return (injected + collected).filter { seen.insert($0.chunkID).inserted }
    }

    private func update(_ id: UUID, _ mutate: (inout ChatMessage) -> Void) {
        guard let index = messages.firstIndex(where: { $0.id == id }) else { return }
        mutate(&messages[index])
    }

    /// Stamp the most recent assistant message with a completed turn's generation
    /// stats (the in-app testing readout). Called as each MLX generation within a
    /// turn finishes — an agent turn can generate several times (think, tool call,
    /// answer), so the LAST call wins: the badge shows the peak prompt/context and
    /// the answer's throughput. A no-op if there's no assistant message yet.
    public func recordMetrics(_ metrics: GenerationMetrics) {
        guard let index = messages.lastIndex(where: { $0.role == .assistant }) else { return }
        messages[index].metrics = metrics
    }

    /// Replace any <artifact>…</artifact> blocks in the last assistant message with a
    /// breadcrumb — call AFTER the document has been detected + opened in the panel, so
    /// the transcript stays clean while the document lives in the panel.
    public func stripArtifactTagsFromLastMessage() {
        guard let index = messages.lastIndex(where: { $0.role == .assistant }) else { return }
        messages[index].text = ChatArtifactDisplay.stripArtifactTags(messages[index].text)
    }
}

/// The ratings export as Settings shows it: how many answers carry a thumb, and the
/// JSONL the share sheet sends.
public struct AnswerRatings: Sendable, Equatable {
    public let count: Int
    public let jsonl: String

    public init(count: Int, jsonl: String) {
        self.count = count
        self.jsonl = jsonl
    }
}
