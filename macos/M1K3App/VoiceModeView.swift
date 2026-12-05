//
//  VoiceModeView.swift
//  M1K3App
//
//  Voice-first mode as a FULL-WINDOW hero: the living avatar (pixel face /
//  companion creature / memory constellation) fills the entire window, and the
//  spoken-line Focus-reader + mic / think / leave controls float on a glass card
//  over it. The immersive face-you-talk-to.
//
//  This SUPERSEDES the 2026-06-21 bottom dock, which shrank the avatar to a ~92pt
//  corner card beside the live transcript — a regression Kev caught in use ("the
//  avatar needs to be full screen"). Same VoiceLoopController + speechHighlight +
//  AvatarSurface + KaraokeReadingText the dock drove, so this is recomposition,
//  not new behaviour — only the avatar reclaims the window as the hero.
//
//  The avatar OWNS the window and is the primary tap / Space barge-in target; the
//  floating chrome sits above it on glass. Empty space around the glass card does
//  NOT capture taps, so a tap anywhere on the face still barges in.
//
//  ESC leaves · Space or a tap on the face begins / barges in (no-op while
//  thinking, v1) · the mic button parks / wakes the loop.
//
//  Signed: Kev + claude-opus-4-8, 2026-06-26, Confidence 0.75 (thin view over the
//  tested loop; the full-window look + legibility over a bright avatar are the
//  verify-at-⌘R taste gate Kev owns). Prior: Kev + claude-opus-4-8 (VoiceDock, the
//  bottom-dock interlude) → Kev + claude-fable-5 (VoiceModeView, the original
//  full-window forebear this restores).
//  Review: Kev + claude-fable-5, 2026-08-06 — the single glass slab becomes a
//  timeline of individual liquid-glass bubbles that fade once spoken (Kev's
//  screenshot note); the thinking button removed — inert on the whole current
//  brain roster (2507 reasoning pinned off, gemma-4 and AFM non-thinking), and
//  a control that cannot change anything is a dead control. VoiceThinkingPolicy
//  itself stays for a future thinking brain.
//  Review: claude-opus-5-5, 2026-11-20 — user-visible English reaches the string catalog; English unchanged. Confidence 0.8.
//
//  Review: Kev + claude-fable-5.1, 2026-09-12 — the hero creature takes `.fit` framing so
//  the whole fox is in shot (voice plates clipped its head). Confidence 0.8 (verify-by-launch).
//  Review: Kev + claude-opus-5, 2026-09-13 — REVERTED to the fixed shot: under `.fit` the
//  2026-09-13 capture showed every creature overflowing the voice window, head cut off.
//  Confidence 0.85 (the morning's plates show the fixed shot framing the whole creature).
//  Review: Kev + claude-fable-5.1, 2026-10-09 — the private dark gradient (`VoiceBackdrop`) is gone:
//  the hero sits on the window's own behind-window glass (`.glassBackdrop()`, the same floor the chat
//  has, with the flat Reduce Transparency fallback for free), and the thinking rain reads the
//  appearance (`BackdropInk.rain`). The listening hint moves onto glass — `.tertiary` grey was
//  unreadable on light. UNVERIFIED by launch: that the effect view hides the transcript and sidebar
//  beneath it; if they ghost through, fade the split view in ContentView (`.opacity(0)` while voice
//  is active, under the overlay). No reading scrim here: the chat's top scrim is deliberately off in
//  voice mode (ContentView) so the full-window hero keeps clean edges. Confidence 0.6 (taste gate).
//  Review: Kev + claude-opus-5.5, 2026-10-11 — the thinking rain named above is unmounted (Kev, TestFlight:
//  "janky — remove for now"); the InferencePhosphor model and BackdropInk.rain stay as the seam to restore it.
//  Review: Kev + claude-opus-5.5, 2026-10-27 — the 10-09 UNVERIFIED is answered: the transcript and sidebar DID
//  ghost through (541, Kev), so ContentView now fades the split view under this overlay. The glass here stays as
//  the hero's floor. Confidence 0.7 (verify-by-launch owed).
//  Review: Kev + claude-fable-5.2, 2026-11-13 — the face says it is a button to assistive tech, and the mic's breathe sits out under Reduce Motion like the chat mic's. Lint-driven (`accessibility_label_for_image` / `accessibility_trait_for_button`, on since this PR); not yet heard in VoiceOver.
//  Review: Kev + claude-fable-5.2, 2026-11-14 — quiet text moves from `.secondary` (measured 3.2–3.7:1 in light mode)
//  to `.readableSecondary` (ReadableSecondary.swift): 5:1 or better in both appearances on the audit's screenshots.
//  Not yet seen by Kev's eye.
//  Review: Kev + claude-opus-5.5, 2026-11-15 — #839: a page can slide in beside the avatar (wide window) or pop up
//  over it (narrow), only after a tap on the source chip or a spoken "show me that". The avatar keeps the rest of
//  the window and stays the tap / Space barge-in target; the chrome is inset with it. ESC closes the page first, then
//  leaves voice mode. The slide sits out under Reduce Motion (a fade instead). Confidence 0.6 (verify-by-launch).
//  Review: same day (review fold) — the hero re-grabs focus one yield after the page's deferred mount; the chip reads
//  the cached cited source. Confidence 0.6.
//  Review: Kev + claude-opus-5.5, 2026-11-16 — the spoken timeline is one centred column (Kev: the tool-call bubble
//  sat left and "looks kinda funny"); text inside a bubble stays leading. Confidence 0.8 (verify-by-launch).
//  Review: Kev + claude-opus-5.5, 2026-12-05 — the hero's creature turns on a sideways drag (the turntable, from Android); a click still
//  starts or interrupts a turn. Confidence 0.7 (a trackpad check in QA_2_0.md).

import M1K3Avatar
import M1K3Chat
import M1K3Preview
import M1K3Voice
import SwiftUI

struct VoiceModeView: View {
    @Environment(AppEnvironment.self) private var env
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// The hero must CLAIM first-responder on appear, or Space/Esc go nowhere —
    /// it's mounted as a full-window overlay over the chat, so `.focusable()`
    /// alone doesn't route key presses here until something grants focus.
    @FocusState private var focused: Bool
    /// The window's width, for beside-or-pop-up (#839).
    @State private var viewWidth: CGFloat = 0
    /// The hero creature's turntable.
    @State private var spinner = CompanionSpinner()

    private static let sideBySideMinWidth: CGFloat = 900

    private var pageOpen: Bool {
        env.voicePage.isOpen
    }

    private var sideBySide: Bool {
        viewWidth >= Self.sideBySideMinWidth
    }

    private var panelWidth: CGFloat {
        min(560, viewWidth * 0.45)
    }

    /// The width the page takes from the avatar's side when it sits beside it.
    private var reservedTrailing: CGFloat {
        pageOpen && sideBySide ? panelWidth + 32 : 0
    }

    var body: some View {
        ZStack {
            // The window's own glass (the chat's floor), so the hero sits on the
            // same background as everything else. It does NOT hide the chat on its
            // own (541 showed it through); ContentView fades the split view out
            // underneath. The avatar is the room now.
            Color.clear
                .ignoresSafeArea()
                .glassBackdrop()
                .allowsHitTesting(false)

            // The avatar IS the window — full-bleed hero, and the primary
            // tap / Space barge-in surface.
            // The fixed `.window` shot. `.fit` (2026-09-12) put the camera so
            // close in this wide window that every creature overflowed it, head
            // cut off (the 2026-09-13 plate capture from master); the fixed shot
            // framed the whole creature in the morning's plates. Back to it until
            // `.fit` is diagnosed for wide views (issue filed with this PR).
            AvatarSurface(env: env, spinner: spinner)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .padding(.trailing, reservedTrailing)
                .ignoresSafeArea()
                .contentShape(Rectangle())
                .onTapGesture(perform: primaryAction)
                .companionSpinning(spinner)
                .accessibilityLabel("M1K3")
                .accessibilityHint("Tap to start talking, or to interrupt")
                .accessibilityAddTraits(.isButton)

            // Floating chrome, bottom-anchored on glass so the spoken line stays
            // legible over the avatar. The outer VStack/Spacer is non-interactive
            // (no background) → taps in the empty area fall through to the face.
            VStack(spacing: 0) {
                Spacer(minLength: 0)
                // Individual liquid-glass bubbles on a timeline — not one slab.
                // Each spoken line gets its own glass and fades once said; the
                // control bar floats on its own capsule below.
                VStack(spacing: 12) {
                    stateContent
                        .frame(maxWidth: .infinity)
                    sourceChip
                    controlBar
                        .padding(.horizontal, 18)
                        .padding(.vertical, 10)
                        .glassEffect(.regular, in: .capsule)
                }
                .frame(maxWidth: 720)
                .padding(.horizontal, 20)
                .padding(.bottom, 24)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .padding(.trailing, reservedTrailing)

            // The quoted page (#839): beside the avatar on a wide window, a pop-up on a narrow one.
            if let pageURL = env.voicePage.url {
                pagePanel(pageURL)
            }
        }
        .animation(reduceMotion ? nil : .spring(response: 0.38, dampingFraction: 0.86), value: pageOpen)
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { viewWidth = $0 }
        .focusable()
        .focused($focused)
        .onAppear { focused = true } // grab first-responder so Space/Esc fire
        .onKeyPress(.space) {
            primaryAction()
            return .handled
        }
        // ESC closes the page first, then voice mode (#839).
        .onExitCommand {
            if pageOpen { env.closeVoicePage() } else { env.exitVoiceMode() }
        }
        // The page took a click or a spoken open; keep Space / Esc on the hero.
        .onChange(of: pageOpen) {
            Task {
                await Task.yield() // after the deferred mount of the page's web view
                focused = true
            }
        }
        .onChange(of: env.voiceLoop?.state) { _, newState in
            syncAvatar(with: newState)
        }
        .onChange(of: env.chat.messages.last?.text) {
            bumpToGeneratingIfStreaming()
        }
        // The timeline: when the spoken utterance advances (sentence-streamed
        // lane) the finished line becomes a fading bubble behind the live one.
        .onChange(of: env.speechHighlight.utteranceText) { oldText, newText in
            if let oldText, !oldText.isEmpty, oldText != newText {
                retireSpokenBubble(oldText)
            }
            if newText == nil { spokenBubbles.removeAll() }
        }
    }

    // MARK: - The quoted page (#839)

    @ViewBuilder
    private func pagePanel(_ url: URL) -> some View {
        let panel = VoicePagePanel(url: url)
        if sideBySide {
            panel
                .frame(width: panelWidth)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .trailing)
                .padding(16)
                .transition(reduceMotion ? .opacity : .move(edge: .trailing).combined(with: .opacity))
        } else {
            panel
                .frame(maxWidth: 640, maxHeight: .infinity)
                .frame(maxWidth: .infinity)
                .padding(.horizontal, 20)
                .padding(.vertical, 48)
                .shadow(radius: 18)
                .transition(reduceMotion ? .opacity : .scale(scale: 0.96).combined(with: .opacity))
        }
    }

    /// A chip for the page the last answer cited, only while M1K3 is talking or waiting, and not
    /// while that page is already up. A tap is the person's request; nothing opens by itself.
    @ViewBuilder
    private var sourceChip: some View {
        if !pageOpen, showsSourceChip, let source = env.lastCitedSource, let host = source.url.host {
            VoiceSourceChip(source: CitedSourceLabel(host: host)) {
                Task { await env.openVoicePage(source, origin: .linkChipTap) }
            }
            .transition(.opacity)
        } else if let refusal = env.voicePage.refusal {
            Text(refusalNote(refusal))
                .font(.caption)
                .foregroundStyle(.primary)
                .padding(.horizontal, 12)
                .padding(.vertical, 5)
                .glassEffect(.regular, in: .capsule)
        }
    }

    private var showsSourceChip: Bool {
        switch env.voiceLoop?.state {
        case .speaking, .idle: true
        default: false
        }
    }

    private func refusalNote(_ refusal: VoicePageRefusal) -> String {
        switch refusal {
        case .privateAddress:
            String(localized: "M1K3 won't open a page on this Mac or a private network.")
        case .notWebPage, .notAskedFor:
            String(localized: "That isn't a web page M1K3 can open.")
        }
    }

    // MARK: - Spoken-bubble timeline

    private struct SpokenBubble: Identifiable, Equatable {
        let id = UUID()
        let text: String
    }

    @State private var spokenBubbles: [SpokenBubble] = []

    /// A finished line drifts into the timeline and fades out after a beat —
    /// spoken words leave the stage; the transcript keeps the record.
    private func retireSpokenBubble(_ text: String) {
        let bubble = SpokenBubble(text: text)
        withAnimation(.easeOut(duration: 0.3)) {
            spokenBubbles.append(bubble)
            if spokenBubbles.count > 2 { spokenBubbles.removeFirst() }
        }
        Task {
            try? await Task.sleep(for: .seconds(3))
            withAnimation(.easeOut(duration: 0.9)) {
                spokenBubbles.removeAll { $0.id == bubble.id }
            }
        }
    }

    /// One glass bubble in the spoken timeline.
    private func glassBubble(_ text: String, dimmed: Bool) -> some View {
        Text(text)
            .font(.callout)
            .foregroundStyle(dimmed ? Color.readableSecondary : Color.primary)
            .multilineTextAlignment(.leading)
            .lineLimit(3)
            .lineSpacing(5)
            .kerning(0.3)
            .padding(.horizontal, 20)
            .padding(.vertical, 14)
            .glassEffect(.regular, in: .rect(cornerRadius: 20))
            .transition(.opacity.combined(with: .move(edge: .bottom)))
    }

    // MARK: - State content (the karaoke line / live partial / status)

    @ViewBuilder
    private var stateContent: some View {
        switch env.voiceLoop?.state {
        case let .listening(partial):
            VStack(spacing: 8) {
                Text(partial.isEmpty ? String(localized: "Listening…") : partial)
                    .font(.title3)
                    .foregroundStyle(partial.isEmpty ? Color.readableSecondary : Color.primary)
                    .multilineTextAlignment(.center)
                    .lineLimit(4)
                    .lineSpacing(5)
                    .kerning(0.3)
                    .padding(.horizontal, 22)
                    .padding(.vertical, 16)
                    .glassEffect(.regular, in: .rect(cornerRadius: 22))
                    .animation(.easeOut(duration: 0.15), value: partial)
                // Teach the spoken submit button (PoliteEndpoint): end on
                // "please" and M1K3 takes its turn on the short window instead
                // of waiting out the conversational pause.
                // Full strength: caption-size text on a small glass capsule measured 4.8:1 in the
                // quiet colour, too close to the 4.5:1 line for the one instruction on this screen.
                Text(PoliteEndpoint.uiHint)
                    .font(.caption)
                    .foregroundStyle(.primary)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 5)
                    .glassEffect(.regular, in: .capsule)
            }

        case .awaitingAnswer:
            HStack(spacing: 10) {
                ProgressView().controlSize(.small)
                Text(env.chat.messages.last?.activityLabel ?? String(localized: "Thinking…"))
                    .font(.callout)
                    .foregroundStyle(.readableSecondary)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            .glassEffect(.regular, in: .capsule)
            // One spoken element — the spinner alone says nothing to VoiceOver.
            .accessibilityElement(children: .combine)
            .accessibilityLabel(env.chat.messages.last?.activityLabel ?? String(localized: "Thinking"))

        case .speaking:
            // The timeline: already-spoken lines dim and fade above the live
            // one; the live bubble keeps the dyslexia Focus-reader following
            // word-by-word.
            // One centred column (Kev, 2026-11-16): a retired bubble — the spoken tool line first of
            // all — sat flush left and dragged the live line left with it. Text stays leading inside.
            VStack(alignment: .center, spacing: 8) {
                ForEach(spokenBubbles) { bubble in
                    glassBubble(bubble.text, dimmed: true)
                        .frame(maxWidth: .infinity, alignment: .center)
                }
                if let text = env.speechHighlight.utteranceText {
                    // Compact: the bubble hugs the sentence — no claimed
                    // height (the old ScrollView made every line a 180pt
                    // slab). Long utterances cap and the tail truncates
                    // visually; the audio and transcript carry it all.
                    KaraokeReadingText(
                        text: text,
                        timeline: env.speechHighlight.timeline,
                        currentWordRange: env.speechHighlight.currentWordRange,
                        compact: true
                    )
                    .frame(maxHeight: 165)
                    .clipped()
                    .padding(.horizontal, 22)
                    .padding(.vertical, 16)
                    .glassEffect(.regular, in: .rect(cornerRadius: 22))
                    .accessibilityLabel("M1K3 is speaking")
                } else if spokenBubbles.isEmpty {
                    Text("Speaking…")
                        .font(.callout)
                        .foregroundStyle(.readableSecondary)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 10)
                        .glassEffect(.regular, in: .capsule)
                        .accessibilityLabel("M1K3 is speaking")
                }
            }
            .animation(.easeOut(duration: 0.3), value: spokenBubbles)

        case .idle:
            VStack(spacing: 6) {
                Text("Tap the face or press Space to talk")
                    .font(.callout)
                    .foregroundStyle(.readableSecondary)
                if let error = env.voiceLoop?.lastError {
                    Text(error)
                        .font(.caption)
                        .foregroundStyle(.orange)
                        .multilineTextAlignment(.center)
                        .lineLimit(3)
                }
                // First voice session downloads WhisperKit (the sharper engine);
                // until it's ready the loop runs on the Apple Speech fallback and
                // upgrades on the next listen. Say so, so a rougher first transcript
                // reads as "warming up", not "broken".
                if case .preparing = env.whisperLoad {
                    Label("Warming up sharper voice…", systemImage: "waveform")
                        .font(.caption)
                        .foregroundStyle(.readableSecondary)
                        .symbolEffect(.variableColor.iterative)
                }
            }
            .padding(.horizontal, 18)
            .padding(.vertical, 12)
            .glassEffect(.regular, in: .rect(cornerRadius: 20))

        case .ended, .none:
            Text("")
                .accessibilityHidden(true) // transient teardown frame
        }
    }

    // MARK: - Controls (mic / leave) — the loop's own intents

    private var controlBar: some View {
        HStack(spacing: 16) {
            Button(action: micAction) {
                Image(systemName: micSymbol)
                    .imageScale(.large).fontWeight(.semibold)
                    .frame(width: 24, height: 24)
                    // Smooth mic↔mic.fill swap, and a gentle living breathe while
                    // M1K3 is actually listening — the chrome reflects the loop.
                    .contentTransition(.symbolEffect(.replace))
                    // Breathe scales, so it sits out under Reduce Motion (as the chat mic does).
                    .symbolEffect(.breathe, isActive: isListening && !reduceMotion)
            }
            .buttonStyle(.glass).buttonBorderShape(.circle)
            .tint(isListening ? .red : nil)
            .help(isListening ? "Stop listening" : "Start listening")
            .accessibilityLabel(isListening ? "Mute microphone" : "Start listening")

            Button { env.exitVoiceMode() } label: {
                Image(systemName: "xmark")
                    .imageScale(.large).fontWeight(.semibold)
                    .frame(width: 24, height: 24)
            }
            .buttonStyle(.glass).buttonBorderShape(.circle)
            .help("Leave voice mode (Esc)")
            .accessibilityLabel("Leave voice mode")
        }
    }

    // MARK: - Intents (lifted from the full-window forebear / dock — unchanged)

    private var isListening: Bool {
        if case .listening = env.voiceLoop?.state { return true }
        return false
    }

    private var micSymbol: String {
        isListening ? "mic.fill" : "mic"
    }

    private func micAction() {
        switch env.voiceLoop?.state {
        case .listening: env.voiceLoop?.mute()
        case .idle: env.voiceLoop?.begin()
        case .speaking: env.voiceLoop?.interrupt()
        default: break
        }
    }

    /// Tap the face / Space: wake from idle, or barge in while M1K3 speaks.
    private func primaryAction() {
        switch env.voiceLoop?.state {
        case .idle: env.voiceLoop?.begin()
        case .speaking: env.voiceLoop?.interrupt()
        default: break // listening / thinking: no-op (v1)
        }
    }

    // MARK: - Avatar mapping

    private func syncAvatar(with state: VoiceLoopState?) {
        switch state {
        case .listening:
            env.avatar.setActivity(.listening)
        case .awaitingAnswer:
            env.avatar.setActivity(.thinking)
        case .idle:
            env.avatar.resetToIdle()
        case .speaking, .ended, .none:
            break // speech callbacks own .speaking; exit cleans up after itself
        }
    }

    /// While awaiting the answer, the first streamed tokens bump thinking →
    /// generating (observable signal — no timer).
    private func bumpToGeneratingIfStreaming() {
        guard case .awaitingAnswer = env.voiceLoop?.state,
              let last = env.chat.messages.last,
              last.role == .assistant, !last.text.isEmpty
        else { return }
        env.avatar.setActivity(.generating)
    }
}
