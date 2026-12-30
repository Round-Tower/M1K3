//
//  MessageView.swift
//  M1K3App
//
//  One turn in the transcript. User turns are tinted glass on the trailing edge;
//  assistant turns lead with the answer, a speak button, and a disclosure of the
//  grounding sources (the [ChunkHit]s ChatSession attached) so provenance is one
//  tap away — honest RAG, the M1K3 way.
//
//  Signed: Kev + claude-opus-4-8, 2026-06-06, Confidence 0.8, Prior: Unknown
//  Review: Kev + claude-fable-5.1, 2026-09-08 — a "Stopped" caption under an answer the user cut short
//  (`interrupted`); status stays .complete so share/speak/follow-ups behave. Confidence now 0.8.
//  Review: Kev + claude-fable-5.1, 2026-09-08 — the thinking/reasoning header wears `.pixel(13)` (a fixed
//  two-string enum); the activity label stays caption — it carries the search query / page host (dynamic content,
//  review 1 catch on #248); the reasoning body stays ReadingText. Confidence now 0.8 (verify-by-launch).
//  Review: Kev + claude-opus-5, 2026-09-14 — a "Private Cloud Compute" label under every answer PCC produced
//  (`answerOrigin`, ADR 0006). Confidence 0.85 (verified by launch with the Debug echo backend: a PCC answer,
//  a stopped PCC partial, and no label on the local answer after a fallback).
//  Review: Kev + claude-opus-4-6, 2026-09-22 — toolTraceFooter now visible DURING streaming (was gated
//  on status != .streaming); tools show live as each dispatches, with a content transition. Confidence 0.85.
//  Review: Kev + claude-fable-5.1, 2026-10-09 — "Remember this photo" under a sent image (RememberPhotoButton).
//  TDD_SKIP: view body.
//  Review: Kev + claude-opus-5.5, 2026-10-11 — avatarDisplay reads through AvatarDisplay(persisted:) (panel retired; the legibility card keys on the backdrop). Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-10-20 — the live reasoning panel shows the thought's tail
//  (ReasoningTail) with no cross-fade; Kev saw jank on a 1,024-token thought. Confidence 0.75: verify-by-eye.
//  Review: Kev + claude-opus-5.5, 2026-10-26 — Cool Head's line (#697) as a caption above the answer (`turnNote`),
//  apart from the text the speak, copy and share buttons read (placement pinned by CoolHeadNoteCallSiteTests).
//  Confidence 0.75: verify-by-launch.
//  Review: Kev + claude-opus-5.5, 2026-10-27 — a tapped option in a typed `m1k3-choices` block (#717) sends
//  through `onSendFollowUp`, set on the answer's ReadingText only once the turn is `.complete` (the chips'
//  gate). TDD_SKIP: view body. Confidence 0.75 (verify-by-launch owed).
//  Review: Kev + claude-opus-5.5, 2026-10-27 (self-review fold) — the answer's ReadingText says when the turn
//  is still streaming, so an open typed fence is a skeleton only then. Confidence 0.75.
//  Review: Kev + claude-opus-5.5, 2026-10-27 (code-quality review fold) — only the answer's ReadingText opts
//  into typed blocks (the user bubble and the reasoning panel render as before), and a choices card is live
//  only when ContentView says so (`acceptsChoices`: the newest message, no turn responding). Blocks derive
//  from the persisted text, so without it every reloaded or earlier card sent a stale option into a chat
//  that had moved on (the chips' 2026-07-14 ruling, ChatSession.followUps). Confidence 0.75.
//  Review: Kev + claude-fable-5.1, 2026-10-26 — #708: "Send this exchange…" in the thumbs-down editor commits the
//  verdict + note exactly as Done does, then hands the note up through `onSendExchange`; the sheet, the draft and
//  the mailto live in ContentView / FieldReporter, never here. Confidence 0.8 (verify-by-launch).
//  Review: Kev + claude-fable-5.1, 2026-10-26 (pre-push review fold) — the sheet is raised from the popover's
//  close (`pendingExchangeNote` flushed on `showComment` → false), not inside the button, so an NSPopover
//  dismissal and a window sheet never start in one update. Confidence 0.75 (verify-by-launch).
//  Review: Kev + claude-opus-5.5, 2026-10-26 (code-review fold) — `onSendExchange` is optional and the button
//  exists only when ContentView wires it, which it does only for an age band allowed the field report
//  (`AgeAppropriateness.fieldReportAllowed`). Unwired means hidden. Confidence 0.8 (verify-by-launch).
//  Review: Kev + claude-fable-5.2, 2026-11-12 — the bubbles' inset grows with the larger Mac text
//  (`ReadingTypography`: 18 by 14 behind an answer, 16 by 12 on the user's own bubble). Kev: "more
//  padding on the border". Confidence 0.7 (judged on one screen by launch).
//  Review: Kev + claude-fable-5.2, 2026-11-14 — quiet text moves from `.secondary` (measured 3.2–3.7:1 in light mode)
//  to `.readableSecondary` (ReadableSecondary.swift): 5:1 or better in both appearances on the audit's screenshots.
//  Not yet seen by Kev's eye.
//  Review: Kev + claude-opus-5.5, 2026-11-14 — `onKeep`: a read's answer offers "Keep this" (files its text in Documents).
//  Review: Kev + claude-opus-5.5, 2026-11-14 (follow-ups) — no link chips under a read's answer: a chip fetches the page
//  in the side panel, so a planted link would be one tap from sending its query. Confidence 0.8.
//  Review: claude-opus-5-5, 2026-11-19 — localisation Phase 0: the sources count is one inflected key, not an English
//  plural ternary. English unchanged (renders byte-identical for 0, 1, 2, 21, 1234).
//  Review: claude-opus-5-5, 2026-11-20 — "The Tell": `thinkAside` shows as a caption over the live reasoning
//  (announced once to VoiceOver) until the answer starts; the THINKING… dots stay still under Reduce Motion.
//  Verify-by-launch: a Lil puzzle turn. Confidence 0.75.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — a web answer's sources show once, as buttons in a row; the text list is gone here. Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-30 — the trace line says when the web search brought nothing back.
//  Confidence 0.85: compiled, not seen.

import AppKit
import M1K3AnswerBlocks
import M1K3Avatar
import M1K3Chat
import M1K3Knowledge
import M1K3LanguageModel
import M1K3Preview
import SwiftUI

struct MessageView: View {
    let message: ChatMessage
    /// The current feedback verdict on this answer (nil = unrated), so the
    /// thumb shows filled across reloads.
    var verdict: FeedbackVerdict?
    /// An existing note on this answer, prefilled when re-opening the field.
    var existingComment: String?
    /// Record Kev's judgement — verdict + optional comment.
    var onFeedback: (FeedbackVerdict, String?) -> Void = { _, _ in }
    /// Raise the "Send this exchange to Round Tower…" sheet (#708) with the thumbs-down note.
    /// The view never builds or sends anything — ContentView composes the draft and the sheet.
    /// nil hides the button: ContentView wires it only for an age band allowed the offer.
    var onSendExchange: ((String?) -> Void)?
    /// "Keep this": file the text this read answered about in Documents. nil (the default, and
    /// every answer that is not a read's) hides the button.
    var onKeep: (() async -> Bool)?
    /// Called with the message text when the user taps speak.
    let onSpeak: (String) -> Void
    /// This answer is being spoken: its speaker button is Stop.
    var isSpoken = false
    /// Called with a link found in the turn when the user taps its chip — opens it
    /// in the review panel rather than launching an external browser.
    var onOpenLink: (URL) -> Void = { _ in }
    /// Called with a suggested follow-up's text when the user taps its chip —
    /// sends it as the next turn immediately, no typing required. The
    /// accessibility win FOLLOWUPS exists for: fewer keystrokes, fewer chances
    /// to mistype, a tap instead of a sentence.
    var onSendFollowUp: (String) -> Void = { _ in }
    /// A typed `m1k3-choices` card in this answer may send (#717): the caller
    /// passes true only for the newest message while no turn is responding, so an
    /// earlier or reloaded card stays readable but never sends a stale option.
    var acceptsChoices = false
    /// The active brain's context window, so the stats footer can show how full it
    /// got. 0 = unknown (the footer then shows the raw token count).
    var contextWindow: Int = 0

    /// Testing aid: show per-turn generation stats under each answer (Settings).
    @AppStorage(AppEnvironment.showGenerationStatsKey) private var showGenerationStats = false
    /// When the full-window avatar is the backdrop, M1K3's flat turns need a readability
    /// scrim to stay legible; on the plain backdrop they stay card-free.
    @AppStorage(AppEnvironment.avatarDisplayKey) private var avatarDisplayRaw = AvatarDisplay.defaultValue.rawValue
    private var avatarDisplay: AvatarDisplay {
        AvatarDisplay(persisted: avatarDisplayRaw)
    }

    /// The http(s) links mentioned in this turn, surfaced as one-click chips.
    /// Memoised in @State and recomputed only when the turn's text changes (via
    /// `.task(id:)`), off the synchronous render path — NSDataDetector shouldn't
    /// run on every body pass, which matters under the ~20Hz streaming throttle.
    @State private var links: [URL] = []

    @State private var showSources = false
    @State private var showReasoning = false
    @State private var didCopy = false
    @State private var didKeep = false
    @State private var showComment = false
    @State private var commentDraft = ""
    /// A "Send this exchange…" waiting for the popover to close before the sheet is raised (#708).
    @State private var pendingExchangeNote: String?
    /// Monotonic token for the Speak button's acknowledge bounce — an Int, not a
    /// Bool, so repeat taps re-fire (Bool value effects double-fire; the
    /// speakDownbeat precedent in VoiceModeView).
    @State private var speakTaps = 0
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        rows
            // Detect off the MainActor: NSDataDetector is synchronous, and under the
            // ~20Hz stream throttle this re-runs on every partial — keep the regex
            // engine off the main thread so a long streamed answer can't drop frames.
            .task(id: message.text) {
                let text = message.text
                links = await Task.detached(priority: .utility) { LinkDetector.detect(in: text) }.value
            }
    }

    @ViewBuilder
    private var rows: some View {
        switch message.role {
        case .user:
            VStack(alignment: .trailing, spacing: 6) {
                if let attachments = message.attachments, !attachments.isEmpty {
                    HStack(alignment: .bottom, spacing: 8) {
                        Spacer(minLength: 60)
                        ForEach(attachments, id: \.url) { attachment in
                            VStack(alignment: .trailing, spacing: 4) {
                                AsyncImage(url: attachment.url) { image in
                                    image.resizable().aspectRatio(contentMode: .fill)
                                } placeholder: {
                                    Color.secondary.opacity(0.2)
                                }
                                .frame(width: 120, height: 120)
                                .clipShape(RoundedRectangle(cornerRadius: 14))
                                .accessibilityLabel("Attached image")
                                RememberPhotoButton(attachment: attachment)
                            }
                        }
                    }
                }
                HStack {
                    Spacer(minLength: 60)
                    bubble
                        .glassEffect(.regular.tint(.accentColor.opacity(0.2)), in: .rect(cornerRadius: 18))
                }
                linkChips
            }
        case .assistant:
            HStack(alignment: .top, spacing: 10) {
                VStack(alignment: .leading, spacing: 8) {
                    assistantBody
                    if let reasoning = message.reasoning, !reasoning.isEmpty {
                        reasoningDisclosure(reasoning)
                            // Scale + fade the reasoning panel in (anchored at the
                            // top so it grows downward from the answer, not jumps).
                            .transition(.scale(scale: 0.96, anchor: .top).combined(with: .opacity))
                    }
                    if !citedSources.isEmpty {
                        sourcesDisclosure
                    }
                    toolTraceFooter
                    linkChips
                    followUpChips
                    statsFooter
                }
                // Animate the panel's insertion/removal + the live think→answer
                // collapse. Paired with the ~20Hz stream throttle so it eases, not stutters.
                .animation(.easeOut(duration: 0.22), value: message.reasoning != nil)
                .animation(.easeOut(duration: 0.22), value: isThinkingLive)
                Spacer(minLength: 40)
            }
        }
    }

    private var bubble: some View {
        ReadingText(message.text)
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
    }

    /// Per-turn generation stats (context tokens · output · tok/s) — a testing aid,
    /// shown only when the Settings toggle is on and the turn reported metrics
    /// (MLX tiers; Mini reports none). The context figure shows the fraction of the
    /// window used when known, else the raw prompt-token count.
    @ViewBuilder
    private var statsFooter: some View {
        if showGenerationStats, let metrics = message.metrics {
            let context: String = {
                if let fraction = metrics.contextFraction(window: contextWindow) {
                    return "\(metrics.promptTokens.formatted()) / \(contextWindow.formatted()) ctx "
                        + "(\(Int((fraction * 100).rounded()))%)"
                }
                return "\(metrics.promptTokens.formatted()) tok ctx"
            }()
            Text("\(context) · \(metrics.generationTokens.formatted()) out · "
                + "\(Int(metrics.tokensPerSecond.rounded())) tok/s")
                .font(.caption2.monospacedDigit())
                .foregroundStyle(.readableSecondary)
                .textSelection(.enabled)
        }
    }

    /// Persisted provenance: which tools served this turn. Visible LIVE as
    /// each tool dispatches — the activity label vanishes the moment tokens
    /// stream, but this line stays so tool use (and what left the device) is
    /// never invisible, during OR after the turn. Rendered on failed turns
    /// too — a turn that searched the web and THEN failed is exactly when
    /// "what left the device" matters most (bot review, PR #132). Leaked
    /// turns can't reach here with a trace: the guard nils it with the rest.
    @ViewBuilder
    private var toolTraceFooter: some View {
        if let tools = message.toolsUsed, !tools.isEmpty {
            let line = ActivityLabeler.traceLabel(for: tools, searchMissed: message.webSearchMissed == true)
            Label(line, systemImage: "wrench.and.screwdriver")
                .font(.caption2)
                .foregroundStyle(.readableSecondary)
                .textSelection(.enabled)
                .animation(.easeOut(duration: 0.2), value: tools)
        }
    }

    private var assistantBody: some View {
        VStack(alignment: .leading, spacing: 8) {
            // Cool Head's line (#697): why this answer took fewer steps, said once per hot spell.
            // A caption, not the answer: speak, copy and share read `message.text`, which never holds it.
            if let note = message.turnNote {
                Text(note)
                    .font(.caption)
                    .foregroundStyle(.readableSecondary)
                    .textSelection(.enabled)
            }

            // "The Tell": the line M1K3 said before this think, over the live reasoning until the answer starts.
            // Readable caption type, not the pixel face: it is a sentence, and the one plain-language "what's
            // happening" a dyslexic reader gets without parsing the (often English) scratchpad below.
            if isThinkingLive, let aside = message.thinkAside {
                Text(aside)
                    .font(.caption)
                    .foregroundStyle(.readableSecondary)
                    .onAppear { AccessibilityNotification.Announcement(aside).post() }
            }

            if !message.text.isEmpty {
                // NO .contentTransition(.opacity)/.animation(value: message.text) here:
                // contentTransition cross-fades the WHOLE Text on every value change,
                // so a growing streamed answer flashes ALL words on each token (worse
                // at the ~20Hz stream cadence). Plain append reads as live; a true
                // per-word fade-in would need per-word views (not worth the frame cost).
                // Without the app's own sources block: the link buttons below carry the same addresses.
                ReadingText(CitedSource.prose(of: message), answerBlocks: true, streaming: message.status == .streaming)
                    .environment(\.answerChoiceAction, answerChoiceAction)
            } else if case .streaming = message.status {
                // While the agent works (thinking, searching the web…) show what
                // it's doing — the label doubles as the privacy surface for any
                // query that leaves the device.
                HStack(spacing: 8) {
                    ProgressView().controlSize(.small)
                    if let activity = message.activityLabel {
                        // NOT the pixel face: web_search / fetch_page labels
                        // interpolate the query and host — dynamic content the
                        // house rule keeps off the bitmap font (review 1, #248).
                        Text(activity)
                            .font(.caption)
                            .foregroundStyle(.readableSecondary)
                            .contentTransition(.opacity)
                    }
                }
            } else if case .complete = message.status {
                // A completed-but-empty reply (the model returned nothing) reads
                // as a state, not a hollow glass bubble.
                Text("No response.")
                    .italic()
                    .foregroundStyle(.readableSecondary)
            }

            if message.interrupted == true {
                Label("Stopped", systemImage: "stop.fill")
                    .symbolRenderingMode(.hierarchical)
                    .font(.caption)
                    .foregroundStyle(.readableSecondary)
                    .accessibilityLabel("Answer stopped early")
            }

            // ADR 0006: every answer Private Cloud Compute produced says so, on
            // every render, including after a reload (`answerOrigin` persists).
            if message.answerOrigin == .privateCloudCompute {
                Label(PrivateCloudLabel.text, systemImage: PrivateCloudLabel.symbolName)
                    .symbolRenderingMode(.hierarchical)
                    .font(.caption)
                    .foregroundStyle(.readableSecondary)
                    .accessibilityLabel(PrivateCloudLabel.accessibilityLabel)
            }

            if case let .failed(reason) = message.status {
                Label(reason, systemImage: "exclamationmark.triangle")
                    .symbolRenderingMode(.hierarchical)
                    .font(.caption)
                    .foregroundStyle(.orange)
            }

            if case .complete = message.status, !message.text.isEmpty {
                HStack(spacing: 6) {
                    Button {
                        speakTaps += 1
                        onSpeak(message.text)
                    } label: {
                        // The bounce acknowledges the tap — TTS spin-up has real
                        // latency (especially Kokoro), so the button answers first.
                        // Pinning the token to 0 under Reduce Motion means the
                        // effect simply never fires (bounce is motion).
                        Image(systemName: isSpoken ? "stop.fill" : "speaker.wave.2")
                            .symbolRenderingMode(.hierarchical)
                            .font(.caption)
                            .symbolEffect(.bounce, value: reduceMotion ? 0 : speakTaps)
                    }
                    .buttonStyle(.glass)
                    .accessibilityLabel(isSpoken ? "Stop speaking" : "Speak this answer")
                    .help(isSpoken ? "Stop speaking" : "Speak this answer")

                    Button {
                        copyAnswer(message.text)
                    } label: {
                        Image(systemName: didCopy ? "checkmark" : "doc.on.doc")
                            .symbolRenderingMode(.hierarchical)
                            .font(.caption)
                            .contentTransition(.symbolEffect(.replace))
                    }
                    .buttonStyle(.glass)
                    .accessibilityLabel("Copy this answer")
                    .help(didCopy ? "Copied" : "Copy this answer")

                    ShareLink(item: shareText) {
                        Image(systemName: "square.and.arrow.up")
                            .symbolRenderingMode(.hierarchical)
                            .font(.caption)
                    }
                    .buttonStyle(.glass)
                    .accessibilityLabel("Share this answer")
                    .help("Share this answer")

                    if let onKeep {
                        Button {
                            // The check shows only once the text is in Documents.
                            Task { didKeep = await onKeep() }
                        } label: {
                            Image(systemName: didKeep ? "checkmark" : "tray.and.arrow.down")
                                .symbolRenderingMode(.hierarchical)
                                .font(.caption)
                                .contentTransition(.symbolEffect(.replace))
                        }
                        .buttonStyle(.glass)
                        .disabled(didKeep)
                        .accessibilityLabel(didKeep ? "Kept in Documents" : "Keep this text in Documents")
                        .help(didKeep ? "Kept in Documents" : "Keep this text in Documents, where M1K3 can search it later")
                    }

                    Divider().frame(height: 14).opacity(0.4)

                    // Feedback: one-tap thumbs-up; thumbs-down commits the bad
                    // verdict and opens a comment field (optional) — the note is
                    // what makes a bad answer actionable ("should've searched").
                    Button {
                        onFeedback(.good, nil)
                    } label: {
                        Image(systemName: verdict == .good ? "hand.thumbsup.fill" : "hand.thumbsup")
                            .symbolRenderingMode(.hierarchical)
                            .font(.caption)
                            .contentTransition(.symbolEffect(.replace))
                    }
                    .buttonStyle(.glass)
                    .tint(verdict == .good ? .green : nil)
                    .accessibilityLabel("Good answer")
                    .help("Good answer")

                    Button {
                        // Open the field prefilled; DON'T commit yet — a commit
                        // on tap with a stale/blank comment would clobber a saved
                        // note. The verdict + note commit together on Done.
                        commentDraft = existingComment ?? ""
                        showComment = true
                    } label: {
                        Image(systemName: verdict == .bad ? "hand.thumbsdown.fill" : "hand.thumbsdown")
                            .symbolRenderingMode(.hierarchical)
                            .font(.caption)
                            .contentTransition(.symbolEffect(.replace))
                    }
                    .buttonStyle(.glass)
                    .tint(verdict == .bad ? .orange : nil)
                    .accessibilityLabel("Needs work")
                    .help("Needs work — add a note on why")
                    .popover(isPresented: $showComment, arrowEdge: .bottom) {
                        feedbackCommentEditor
                    }
                    // The sheet is raised once the popover has closed, never in the same update
                    // as its dismissal (#708): the editor only parks the note.
                    .onChange(of: showComment) { _, shown in
                        guard !shown, let note = pendingExchangeNote else { return }
                        pendingExchangeNote = nil
                        onSendExchange?(note)
                    }
                }
            }
        }
        // M1K3's turns sit flat on the backdrop — minimal, no glass card (the user's
        // own turns keep the tinted glass bubble, so the two speakers stay legible
        // apart). When the full-window avatar is the backdrop, a subtle scrim fades in
        // behind the text so it stays readable over the moving image.
        .modifier(LegibilityScrim(active: avatarDisplay == .background))
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// What actually goes out the share sheet: the answer plus a plain-text
    /// signature. No links, no encoded payload — just so a reader who gets this
    /// forwarded knows where it came from. See the deep-link design thread
    /// (challenger + security-auditor, 2026-07-22) for why this is the whole
    /// feature for now rather than a Universal Link.
    private var shareText: String {
        message.text + ShareSignature.answerSuffix
    }

    /// The thumbs-down note field — optional, but focused so a quick "why" is
    /// one keystroke away. Save persists the note against the already-committed
    /// bad verdict; a blank note is fine (the verdict stands on its own).
    private var feedbackCommentEditor: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("What was off?")
                .font(.headline)
            Text("A quick note — e.g. \"should have searched the web\" — so this can be fixed later. Optional.")
                .font(.caption)
                .foregroundStyle(.readableSecondary)
                .fixedSize(horizontal: false, vertical: true)
            TextField("Note (optional)", text: $commentDraft, axis: .vertical)
                .lineLimit(2 ... 5)
                .textFieldStyle(.roundedBorder)
                .frame(width: 260)
            HStack {
                // Opt-in field report (#708): commits the bad verdict + note exactly as Done does,
                // parks the note, and closes; the sheet follows from the popover's close. Nothing
                // leaves from here, and nothing leaves at all until that sheet's Send. Only shown
                // when ContentView wires it (the age-band gate).
                if onSendExchange != nil {
                    Button("Send this exchange…") {
                        onFeedback(.bad, commentDraft)
                        pendingExchangeNote = commentDraft
                        showComment = false
                    }
                    .help("Email this one exchange to Round Tower — you see the exact text first")
                }
                Spacer()
                Button("Done") {
                    onFeedback(.bad, commentDraft)
                    showComment = false
                }
                .buttonStyle(.borderedProminent)
                .keyboardShortcut(.defaultAction)
            }
        }
        .padding(16)
    }

    /// Copy the answer to the clipboard, with a brief checkmark confirmation.
    /// Copies the message's markdown SOURCE, not the rendered look — same deal
    /// as every chat app's copy button; paste into a markdown-aware target and
    /// the structure survives.
    private func copyAnswer(_ text: String) {
        NSPasteboard.general.clearContents()
        NSPasteboard.general.setString(text, forType: .string)
        didCopy = true
        Task {
            try? await Task.sleep(for: .seconds(1.6))
            didCopy = false
        }
    }

    /// True while the model is thinking out loud: still streaming, reasoning
    /// arriving, no answer text yet.
    private var isThinkingLive: Bool {
        if case .streaming = message.status { return message.text.isEmpty }
        return false
    }

    /// The model's chain-of-thought, surfaced (collapsed by default) for
    /// transparency — the answer stays clean, the reasoning is one tap away.
    /// While the model is still thinking it auto-expands and streams live, so
    /// a long think phase reads as visible work, not a silent stall; it
    /// collapses again the moment the answer starts (unless the user opened it).
    private func reasoningDisclosure(_ reasoning: String) -> some View {
        DisclosureGroup(isExpanded: Binding(
            get: { showReasoning || isThinkingLive },
            set: { showReasoning = $0 }
        )) {
            // While it streams, only the thought's tail, and no cross-fade: the fade
            // re-drew the WHOLE thought for 0.18 s on every 50 ms flush (three or four
            // overlapping), over a re-parse that grew with every token. The rule the
            // answer body states below; the settled panel shows the full thought.
            ReadingText(isThinkingLive ? ReasoningTail.live(reasoning) : reasoning)
                .foregroundStyle(.readableSecondary)
                .padding(.top, 4)
                .frame(maxWidth: .infinity, alignment: .leading)
        } label: {
            // App-controlled, short: the one place M1K3's thoughts get the
            // house pixel face (hit list 2026-09-08, item 4). The reasoning
            // BODY stays ReadingText — long, model-authored, and the text a
            // dyslexic reader works hardest on.
            Label(isThinkingLive ? "THINKING…" : "MODEL REASONING", systemImage: "ellipsis.bubble")
                .font(.pixel(13))
                .kerning(0.5)
                .foregroundStyle(.readableSecondary)
                .contentTransition(.opacity)
                // The bubble's dots iterate like a typing indicator while the
                // model reasons; the collapsed resting state stays still.
                .symbolEffect(.variableColor.iterative, isActive: isThinkingLive && !reduceMotion)
        }
        .padding(.horizontal, 6)
    }

    /// One-click chips for any links in the turn — tap to review in the side
    /// panel (stays on-device, no jump to an external browser).
    @ViewBuilder
    private var linkChips: some View {
        // Never under a read: its words came from someone else's text, and a chip opens the page in
        // the side panel, which fetches the address a planted link chose (`ChatMessage.isRead`).
        if !message.isRead {
            // The pages the app itself read or found first, then any link the model wrote: the two never mix.
            let sources = CitedSource.urls(in: message)
            linkRow(sources, titled: true)
            linkRow(CitedSource.otherLinks(links, in: message), titled: false)
        }
    }

    /// One row when the buttons fit, else a column. `titled`: these are the answer's sources, and it says so.
    @ViewBuilder
    private func linkRow(_ urls: [URL], titled: Bool) -> some View {
        if !urls.isEmpty {
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 6) { linkButtons(urls, titled: titled) }
                VStack(alignment: .leading, spacing: 4) { linkButtons(urls, titled: titled) }
            }
            .padding(.horizontal, 6)
        }
    }

    @ViewBuilder
    private func linkButtons(_ urls: [URL], titled: Bool) -> some View {
        if titled {
            Text("Sources")
                .font(.caption.weight(.medium))
                .foregroundStyle(.readableSecondary)
        }
        ForEach(urls, id: \.self) { url in
            LinkChip(url: url) { onOpenLink(url) }
        }
    }

    /// Where a tapped option in a typed `m1k3-choices` block goes: the follow-up
    /// send, so it lands as the next user message. Only on the newest finished
    /// answer (`acceptsChoices`); nil leaves the card read-only.
    private var answerChoiceAction: AnswerChoiceAction? {
        guard acceptsChoices, case .complete = message.status else { return nil }
        return AnswerChoiceAction(onSendFollowUp)
    }

    /// Up to 3 tap-to-send follow-up questions (FollowUpSplit parsed them from
    /// the model's trailing FOLLOWUPS: line — see ChatSession.send). Gated on
    /// `.complete`: they're only ever populated once the stream finishes, but
    /// this is the same explicit belt-and-braces the reasoning disclosure and
    /// citation footer already use rather than relying on that alone.
    @ViewBuilder
    private var followUpChips: some View {
        if case .complete = message.status, !message.followUps.isEmpty {
            VStack(alignment: .leading, spacing: 4) {
                ForEach(message.followUps, id: \.self) { question in
                    FollowUpChip(question: question) { onSendFollowUp(question) }
                }
            }
            .padding(.horizontal, 6)
        }
    }

    /// Only the sources the answer actually cited. Retrieval is promiscuous (top-K
    /// over the grounding floor), so an off-topic chunk can ride along; show what
    /// was REFERENCED, not everything read — matching HeadlessAsk's footer. The
    /// message keeps the full `.sources` (retrieved) for diagnostics; this is the
    /// honest display set.
    private var citedSources: [ChunkHit] {
        CitationFooter.referencedSources(from: message.sources, citedBy: message.citations)
    }

    private var sourcesDisclosure: some View {
        DisclosureGroup(isExpanded: $showSources) {
            VStack(alignment: .leading, spacing: 6) {
                ForEach(citedSources) { hit in
                    SourceRow(hit: hit)
                }
            }
            .padding(.top, 4)
        } label: {
            Label("^[\(citedSources.count) source](inflect: true)",
                  systemImage: "doc.text.magnifyingglass")
                .font(.caption.weight(.medium).monospacedDigit())
                .foregroundStyle(.readableSecondary)
        }
        .padding(.horizontal, 6)
    }
}

private struct SourceRow: View {
    let hit: ChunkHit

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(label)
                .font(.caption.weight(.semibold))
            Text(hit.content)
                .font(.caption2)
                .foregroundStyle(.readableSecondary)
                .lineLimit(2)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(8)
        .glassEffect(.regular, in: .rect(cornerRadius: 10))
    }

    private var label: String {
        if let heading = hit.heading, !heading.isEmpty {
            "\(hit.itemTitle) · \(heading)"
        } else {
            hit.itemTitle
        }
    }
}

/// A tappable link found in a turn — opens in the review panel, not an external
/// browser, so the review stays on this Mac.
private struct LinkChip: View {
    let url: URL
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 6) {
                Image(systemName: "safari").imageScale(.small)
                Text(label)
                    .lineLimit(1)
                    .truncationMode(.middle)
                Image(systemName: "arrow.up.forward.app")
                    .imageScale(.small)
                    .foregroundStyle(.readableSecondary)
            }
            .font(.caption.weight(.medium))
        }
        .buttonStyle(.glass)
        .help("Review \(url.absoluteString) in the side panel")
        .accessibilityLabel("Review link \(label)")
    }

    /// Host without a leading "www.", falling back to the full string.
    private var label: String {
        guard let host = url.host else { return url.absoluteString }
        return host.hasPrefix("www.") ? String(host.dropFirst(4)) : host
    }
}

/// A tap-to-send suggested follow-up question — the accessibility win is
/// fewer keystrokes, so the button's own label says what tapping it DOES
/// ("Ask: <question>"), not just the question text, matching the #30 a11y
/// sweep's "say the action, not just the content" idiom.
private struct FollowUpChip: View {
    let question: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 6) {
                Image(systemName: "arrow.turn.down.right").imageScale(.small)
                Text(question)
                    .lineLimit(1)
                    .truncationMode(.tail)
            }
            .font(.caption.weight(.medium))
        }
        .buttonStyle(.glass)
        .help("Ask this")
        .accessibilityLabel("Ask: \(question)")
    }
}

/// A readability scrim for M1K3's flat turns when the full-window avatar is the
/// backdrop. Off → the text stays truly card-free (a little inset only). On → a soft
/// dark scrim hugs the text so it reads over the moving avatar. Far lighter than the
/// old .glassEffect card; opacity is the knob if it wants tuning.
private struct LegibilityScrim: ViewModifier {
    let active: Bool
    /// The inset is the same for every face; it grew on the Mac with the text (2026-11-12).
    private let inset = ReadingTypography.resolve(.standard)

    func body(content: Content) -> some View {
        content
            .padding(.horizontal, active ? inset.insetHorizontal : 0)
            .padding(.vertical, active ? inset.insetVertical : 4)
            .background {
                if active {
                    // .thinMaterial, not a flat black fill: the old
                    // .black.opacity(0.3) read fine over a dark backdrop but
                    // rendered as a muddy off-brand slab in light mode (Kev's
                    // 07-25 report). Material adapts to the scheme and keeps
                    // the scrim in the app's glass language; legibility over
                    // the moving avatar is what it exists for either way.
                    RoundedRectangle(cornerRadius: 16)
                        .fill(.thinMaterial)
                }
            }
            .animation(.easeInOut(duration: 0.2), value: active)
    }
}
