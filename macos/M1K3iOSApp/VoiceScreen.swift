//
//  VoiceScreen.swift
//  M1K3iOS / M1K3visionOS
//
//  Voice-first mode, full screen: the avatar IS the interface. A big live face
//  (or a pulsing waveform when the None companion is chosen), one caption line
//  that tracks the loop state — the live partial while listening, thinking,
//  speaking — and two glass controls: tap the face to barge in, X to leave.
//  Everything routes through the package-TDD'd VoiceLoopController the Mac
//  ships; this view renders its state and forwards intents.
//
//  Signed: Kev + claude-fable-5, 2026-07-29, Confidence 0.75 (pure rendering of
//  test-pinned loop state; the felt beat — echo, endpointing, barge-in — is
//  verify-by-launch on a real device). Prior: none (new file, patterned on the
//  Mac's VoiceModeView).
//  Review: Kev + claude-fable-5.1, 2026-09-03 — the voice-first pass: the
//  spoken line is now the Mac's KaraokeReadingText (follow-the-word Focus
//  reader) over a timeline of fading spoken bubbles; the thinking caption
//  names the live activity (tool in flight) instead of a flat "Thinking…";
//  mic button mutes while listening; a tap on the face wakes a parked loop;
//  first streamed tokens bump the avatar thinking → generating; an
//  interruption's pause note replaces the idle caption. Same day, later: the
//  parked caption reads "carry on" — the mode is hands-free, and parking now
//  takes a long quiet spell (EndpointCadence.emptyListensBeforeParking), not
//  a few seconds. And the bubble timeline no longer wipes itself at every
//  sentence boundary (the per-chunk nil hop); it resets on a new answer.
//  Review: Kev + claude-fable-5.1, 2026-10-09 — the floor is the shared `WindowField`
//  (the window's own `.background` on iOS; visionOS keeps its deep gradient — the
//  challenger's NO-GO on `Color.clear` there), matching ChatScreen; the screen's own
//  navy gradient is gone. Still forced dark for 1.1, so the change is near-invisible
//  until light mode is allowed. Pinned by VoiceModeFloorTests + WindowFieldTests
//  (source scans). Confidence 0.7 (verify-by-launch).
//  Review: Kev + claude-fable-5.1, 2026-10-09 (2) — the face is full-bleed like the Mac hero (no 340-pt box or 44-pt
//  inset); tap still wakes/barges in; caption and hint float on glass; the face pauses under Low Power. The waveform
//  (None) branch is unchanged, centred. ChatScreen unmounts its backdrop while this cover is up (one RealityView).
//  Review fold, same day (Kev's ruling): the hero must NOT freeze while M1K3 thinks or speaks — it is what the
//  user is talking to, and the Mac hero never pauses. `VoiceHeroPausePolicy`: Low Power or Reduce Motion only,
//  deliberately not the chat backdrop's recede. The creature surface ignores `paused` today (AvatarSurface's
//  logged follow-up), so this bites the pixel face first.
//  Review: Kev + claude-fable-5.1, 2026-10-09 (PR #525 fold) — Low Power is observed (`@State lowPower` fed by
//  `NSProcessInfoPowerStateDidChange`, hopped to the main run loop), not read at render: a toggle mid-session
//  triggered no render, so the hero kept its old clock. Pinned in VoiceModeFloorTests. Confidence 0.75.
//  Review: Kev + claude-fable-5.2, 2026-11-09 — #768: an eye toggle top-leading, with the camera's view under it while
//  it is on. Open, every voice turn is a look; closed, a spoken ask takes one glance (AppCore+Look). Confidence 0.6
//  (compile-checked; the placement and the feel are verify-on-device).
//  Review: Kev + claude-fable-5.2, 2026-11-09 (review fold) — a refused camera shows on the eye (a slashed eye and
//  an accessibility value): the caption that says so is only on screen while voice mode is parked.
//  Review: Kev + claude-fable-5.2, 2026-11-13 — the "end with please" hint is plain white at 0.82, not `.secondary`
//  (it failed Xcode's contrast audit over the avatar). Measured on a Simulator; the look is verify-on-device. Confidence 0.7.
//  Review: Kev + claude-fable-5.2, 2026-11-14 — quiet text moves from `.secondary` to `.readableSecondary`
//  (ReadableSecondary.swift), as on the Mac in #831. Not yet measured on the phone at the time of writing.
//  Review: Kev + claude-opus-5.5, 2026-11-15 — #839: a source chip on a spoken answer that cited a page, and the
//  page itself (VoicePageCard): a pop-up over the top of the face on a phone, beside it on a wide screen. Opened
//  only by the chip or a spoken "show me that". Compile-checked; the layout and Reduce Motion are verify-on-device.
//  Review: Kev + claude-opus-5.5, 2026-11-16 — the spoken timeline is one centred column, like the Mac's (Kev: the
//  tool-call bubble sat left). Text inside a bubble stays leading. Confidence 0.8 (verify-on-device).
//  Review: claude-opus-5-5, 2026-11-19 — localisation Phase 0: the String-typed caption fallbacks and the face's
//  VoiceOver state label are String(localized:). English unchanged.
//  Review: Kev + claude-opus-5.5, 2026-12-02 — the real-voice offer: the first time voice mode opens in the built-in voice,
//  a card offers M1K3 Voice (`RealVoiceOffer`, once), with its download in the card. Confidence 0.7 (verify-in-the-hand).
//  Review: Kev + claude-opus-5.5, 2026-12-05 — the hero's creature turns on a sideways drag (the turntable, from Android); a tap still
//  starts or interrupts a turn. The creature takes `paused` now too (AvatarSurface), so the Low Power / Reduce
//  Motion stop above reaches it; the "ignores `paused` today" note in the earlier review is closed. Confidence 0.7
//  (a phone check in QA_2_0.md).
//
import M1K3Avatar
import M1K3Chat
import M1K3Preview
import M1K3Voice
import SwiftUI

struct VoiceScreen: View {
    @Environment(AppCore.self) private var core
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @AppStorage(CompanionDefaults.companionKey) private var companion = CompanionDefaults.houseCompanion.id
    /// Low Power Mode, observed: a toggle mid-session triggers no render on its
    /// own, so a render-time read would miss it until something else moved.
    @State private var lowPower = ProcessInfo.processInfo.isLowPowerModeEnabled
    /// The screen's width, for beside-or-pop-up (#839).
    @State private var viewWidth: CGFloat = 0
    /// The real-voice card (`RealVoiceOffer`): up while offered or while the voice it started is coming.
    @State private var offeringRealVoice = false
    /// The hero creature's turntable.
    @State private var spinner = CompanionSpinner()

    private static let sideBySideMinWidth: CGFloat = 700

    private var pageOpen: Bool {
        core.voicePage.isOpen
    }

    private var sideBySide: Bool {
        viewWidth >= Self.sideBySideMinWidth
    }

    private var panelWidth: CGFloat {
        min(520, viewWidth * 0.45)
    }

    private var reservedTrailing: CGFloat {
        pageOpen && sideBySide ? panelWidth + 32 : 0
    }

    private var state: VoiceLoopState {
        core.voiceLoop?.state ?? .ended
    }

    var body: some View {
        ZStack {
            // The window's own field (Kev, 2026-10-09), not a private navy: the same
            // floor as the chat, so the hero sits on one surface (visionOS keeps
            // its gradient — see WindowField).
            WindowField()
                .ignoresSafeArea()

            // The hero fills the screen like the Mac's; caption and controls float over it.
            face
                .padding(.trailing, reservedTrailing)
                .ignoresSafeArea()

            VStack(spacing: 28) {
                Spacer()
                caption
                sourceChip
                if offeringRealVoice {
                    realVoiceCard
                        .transition(.opacity.combined(with: .move(edge: .bottom)))
                }
                controls
            }
            .padding(.bottom, 36)
            .padding(.trailing, reservedTrailing)

            // The quoted page (#839): beside the face on a wide screen, a pop-up over its top on a phone.
            if let pageURL = core.voicePage.url {
                pageCard(pageURL)
            }
        }
        .animation(reduceMotion ? nil : .spring(response: 0.38, dampingFraction: 0.86), value: pageOpen)
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { viewWidth = $0 }
        .overlay(alignment: .topTrailing) {
            Button {
                core.exitVoiceMode()
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 17, weight: .semibold))
                    .padding(12)
                    .m1k3Glass(cornerRadius: 22)
            }
            .buttonStyle(.plain)
            .padding(20)
            .accessibilityLabel("Leave voice mode")
        }
        .overlay(alignment: .topLeading) {
            eyes
                .padding(20)
        }
        .preferredColorScheme(.dark)
        .onAppear(perform: offerRealVoiceIfDue)
        .onChange(of: core.voiceLoad) { _, load in
            // The voice it fetched is on: say so for a moment, then step aside.
            guard offeringRealVoice, load == .ready else { return }
            Task {
                try? await Task.sleep(for: .seconds(2.5))
                withAnimation { offeringRealVoice = false }
            }
        }
        // While awaiting the answer, the first streamed tokens bump thinking →
        // generating (observable signal — no timer). Same as the Mac.
        .onChange(of: core.chat.messages.last?.text) {
            bumpToGeneratingIfStreaming()
        }
        // The timeline: when the spoken utterance advances (sentence-streamed
        // lane) the finished line becomes a fading bubble behind the live one.
        // `clear()` fires after EVERY chunk (one utterance per sentence), so
        // the nil hop is a sentence boundary, not the end of the answer — a
        // wipe keyed on it erased each bubble before its first frame (three
        // reviews, 2026-09-03). Bubbles expire on their own clock; the
        // timeline resets when a NEW answer starts.
        .onChange(of: core.speechHighlight.utteranceText) { oldText, newText in
            if let oldText, !oldText.isEmpty, oldText != newText {
                retireSpokenBubble(oldText)
            }
        }
        .onChange(of: state) { _, newState in
            if case .awaitingAnswer = newState { spokenBubbles.removeAll() }
        }
        // The power-state notification arrives off the main thread.
        .onReceive(
            NotificationCenter.default.publisher(for: .NSProcessInfoPowerStateDidChange)
                .receive(on: RunLoop.main)
        ) { _ in
            lowPower = ProcessInfo.processInfo.isLowPowerModeEnabled
        }
    }

    // MARK: - The quoted page (#839)

    @ViewBuilder
    private func pageCard(_ url: URL) -> some View {
        let card = VoicePageCard(url: url, control: core.pageControl) { core.closeVoicePage() }
        if sideBySide {
            card
                .frame(width: panelWidth)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .trailing)
                .padding(16)
                .transition(reduceMotion ? .opacity : .move(edge: .trailing).combined(with: .opacity))
        } else {
            card
                .containerRelativeFrame(.vertical) { height, _ in height * 0.55 }
                .frame(maxHeight: .infinity, alignment: .top)
                .padding(.horizontal, 12)
                .padding(.top, 72)
                .transition(reduceMotion ? .opacity : .scale(scale: 0.96, anchor: .top).combined(with: .opacity))
        }
    }

    /// A chip for the page the last answer cited, only while M1K3 is talking or parked, and not while
    /// that page is up. A tap is the person's request; nothing opens by itself.
    @ViewBuilder
    private var sourceChip: some View {
        if !pageOpen, showsSourceChip, let source = core.lastCitedSource, let host = source.url.host {
            Button {
                Task { await core.openVoicePage(source, origin: .linkChipTap) }
            } label: {
                Label(host, systemImage: "safari")
                    .font(.callout)
                    .lineLimit(1)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 8)
                    .m1k3Glass(cornerRadius: 18)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Open source: \(host)")
            .accessibilityHint("Shows the page beside M1K3")
        } else if let refusal = core.voicePage.refusal {
            Text(refusalNote(refusal))
                .font(.caption)
                .foregroundStyle(.white.opacity(0.82))
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .m1k3Glass(cornerRadius: 14)
        }
    }

    private var showsSourceChip: Bool {
        switch state {
        case .speaking, .idle: true
        default: false
        }
    }

    private func refusalNote(_ refusal: VoicePageRefusal) -> String {
        switch refusal {
        case .privateAddress:
            String(localized: "M1K3 won't open a page on a private network.")
        case .notWebPage, .notAskedFor:
            String(localized: "That isn't a web page M1K3 can open.")
        }
    }

    // MARK: - The eyes (#768)

    /// The eye toggle and, while the camera is on, what it sees. Open, every
    /// turn is a look at the newest frame; closed, a spoken "what am I looking
    /// at?" still takes one glance. The preview is the standing sign that the
    /// camera is on, beside the system's own green dot.
    @ViewBuilder
    private var eyes: some View {
        let open = core.lookCamera.isOpen
        // A refused camera shows on the eye itself: the caption only has room for it while parked.
        let refused = core.lookCamera.state == .denied || core.lookCamera.state == .restricted
        if core.canLook || open {
            VStack(alignment: .leading, spacing: 12) {
                Button {
                    Task { await core.toggleEyes() }
                } label: {
                    Image(systemName: open ? "eye.fill" : refused ? "eye.slash" : "eye")
                        .font(.system(size: 17, weight: .semibold))
                        .frame(width: 22, height: 22)
                        .padding(12)
                        .m1k3Glass(cornerRadius: 22, tint: open ? .accentColor.opacity(0.25) : nil)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(open ? "Close M1K3's eyes" : "Open M1K3's eyes")
                .accessibilityValue(refused ? "Camera access is off for M1K3" : "")
                .accessibilityHint(
                    open
                        ? "Turns the camera off"
                        : "Turns the camera on so M1K3 answers about what you point it at"
                )
                if open {
                    LookPreview(camera: core.lookCamera)
                        .frame(width: 96, height: 128)
                        .clipShape(.rect(cornerRadius: 14))
                        .accessibilityLabel("Camera view")
                }
            }
        }
    }

    // MARK: - The face

    private var face: some View {
        Group {
            if CompanionDefaults.hidesAvatar(companion) {
                // The None companion: a quiet waveform stands in so the mode
                // still has a visual anchor for its state.
                Image(systemName: "waveform")
                    .font(.system(size: 96, weight: .light))
                    .foregroundStyle(.tint)
                    .symbolEffect(.variableColor.iterative, isActive: isLive)
                    .frame(maxHeight: 320)
            } else {
                // Full-bleed, like the Mac hero. Never paused by the turn — the face
                // is what the user is talking to — only by Low Power (the GPU is
                // shared with MLX, ASR and TTS) or Reduce Motion (VoiceHeroPausePolicy).
                AvatarSurface(controller: core.avatar, paused: heroPaused, spinner: spinner)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .contentShape(.rect)
        .onTapGesture { primaryAction() }
        .companionSpinning(spinner)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(accessibilityStateLabel)
        .accessibilityHint("Double-tap to start talking, or to interrupt while M1K3 is speaking.")
    }

    /// The hero's clock stop (VoiceHeroPausePolicy, package-tested): Low Power or
    /// Reduce Motion, never the turn. Low Power is the observed `lowPower` state
    /// (NSProcessInfoPowerStateDidChange), so a toggle mid-session pauses or
    /// resumes the face at once — nothing else re-renders this screen on its own.
    private var heroPaused: Bool {
        VoiceHeroPausePolicy.paused(
            lowPower: lowPower,
            reduceMotion: reduceMotion
        )
    }

    /// Mic or speech actively moving — drives the waveform's variable-color pulse.
    private var isLive: Bool {
        switch state {
        case .listening, .speaking: true
        case .idle, .awaitingAnswer, .ended: false
        }
    }

    // MARK: - Caption

    private var caption: some View {
        VStack(spacing: 10) {
            if case .speaking = state {
                spokenTimeline
            } else {
                Text(captionText)
                    .font(.title3.weight(.medium))
                    .foregroundStyle(.primary)
                    .multilineTextAlignment(.center)
                    .lineLimit(4)
                    .padding(.horizontal, 18)
                    .padding(.vertical, 12)
                    .m1k3Glass(cornerRadius: 18)
                    .opacity(captionText.isEmpty ? 0 : 1)
                    .animation(.easeInOut(duration: 0.15), value: captionText)
            }
            if let error = core.voiceLoop?.lastError {
                Text(error)
                    .font(.caption)
                    .foregroundStyle(.orange)
                    .multilineTextAlignment(.center)
            }
            // Teach the spoken submit button (PoliteEndpoint): end on "please"
            // and M1K3 takes its turn on the short window.
            if case .listening = state {
                Text(PoliteEndpoint.uiHint)
                    .font(.caption)
                    // Not `.secondary`: over the avatar it failed Xcode's contrast audit (2026-11-13).
                    .foregroundStyle(.white.opacity(0.82))
                    .padding(.horizontal, 14)
                    .padding(.vertical, 8)
                    .m1k3Glass(cornerRadius: 14)
            }
        }
        .padding(.horizontal, 32)
        .frame(minHeight: 96, alignment: .top)
    }

    private var captionText: String {
        switch state {
        case .idle:
            // Parked (a long quiet spell, a failure, or not yet awake) — the
            // mode is hands-free, so this reads as "carry on", never "talk".
            core.voicePauseNote ?? String(localized: "Tap the face to carry on.")
        case let .listening(partial):
            partial.isEmpty ? String(localized: "Listening…") : partial
        case .awaitingAnswer:
            // The live activity (a tool in flight) beats a flat "Thinking…" —
            // the Mac shows the same label.
            core.chat.messages.last?.activityLabel ?? String(localized: "Thinking…")
        case .speaking:
            "" // unreachable by construction: `caption` renders spokenTimeline here
        case .ended:
            ""
        }
    }

    // MARK: - Spoken timeline (the Mac's bubbles, phone-sized)

    private struct SpokenBubble: Identifiable, Equatable {
        let id = UUID()
        let text: String
    }

    @State private var spokenBubbles: [SpokenBubble] = []

    /// Already-spoken sentences dim and fade above the live one; the live
    /// bubble keeps the dyslexia Focus-reader following word-by-word.
    private var spokenTimeline: some View {
        // One centred column, like the Mac's (Kev, 2026-11-16): the spoken tool line sat flush left.
        VStack(alignment: .center, spacing: 8) {
            ForEach(spokenBubbles) { bubble in
                Text(bubble.text)
                    .font(.callout)
                    .foregroundStyle(.readableSecondary)
                    .lineLimit(2)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                    .m1k3Glass(cornerRadius: 16)
                    .frame(maxWidth: .infinity, alignment: .center)
                    .transition(.opacity.combined(with: .move(edge: .bottom)))
            }
            if let text = core.speechHighlight.utteranceText {
                KaraokeReadingText(
                    text: text,
                    timeline: core.speechHighlight.timeline,
                    currentWordRange: core.speechHighlight.currentWordRange,
                    compact: true
                )
                .frame(maxHeight: 165)
                .clipped()
                .padding(.horizontal, 18)
                .padding(.vertical, 14)
                .m1k3Glass(cornerRadius: 18)
                .accessibilityLabel("M1K3 is speaking")
            } else if spokenBubbles.isEmpty {
                Text("Speaking…")
                    .font(.callout)
                    .foregroundStyle(.readableSecondary)
            }
        }
        .animation(.easeOut(duration: 0.3), value: spokenBubbles)
    }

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

    private var accessibilityStateLabel: String {
        switch state {
        case .idle: String(localized: "Voice mode, microphone parked")
        case .listening: String(localized: "Listening")
        case .awaitingAnswer: String(localized: "Thinking")
        case .speaking: String(localized: "Speaking")
        case .ended: String(localized: "Voice mode ended")
        }
    }

    // MARK: - Controls

    /// Once per install, as voice mode opens in the built-in voice where M1K3 Voice can run.
    private func offerRealVoiceIfDue() {
        let defaults = UserDefaults.standard
        guard RealVoiceOffer.shouldOffer(
            selected: core.selectedVoiceTier,
            neuralAvailable: AppCore.neuralVoiceAvailable,
            alreadyOffered: defaults.bool(forKey: RealVoiceOffer.shownKey),
            voiceLoadIdle: core.voiceLoad == .idle
        ) else { return }
        defaults.set(true, forKey: RealVoiceOffer.shownKey)
        offeringRealVoice = true
    }

    private var realVoiceCard: some View {
        VStack(spacing: 10) {
            switch core.voiceLoad {
            case let .downloading(fraction):
                Text("Fetching my voice")
                    .font(.pixel(14))
                ProgressView(value: fraction)
                    .frame(maxWidth: 220)
                Text(BrainArrival.percentLabel(fraction))
                    .font(.caption)
                    .foregroundStyle(.readableSecondary)
            case .preparing:
                Text("Fetching my voice").font(.pixel(14))
                ProgressView()
            case .ready:
                Text("That's me now").font(.pixel(14))
            case .failed:
                Text("Couldn't fetch my voice. Settings ▸ Voice can try again.")
                    .font(.callout)
                    .multilineTextAlignment(.center)
                Button("OK") { withAnimation { offeringRealVoice = false } }
                    .buttonStyle(.bordered)
            case .idle:
                Text(RealVoiceOffer.title)
                    .font(.pixel(14))
                    .multilineTextAlignment(.center)
                Text(RealVoiceOffer.detail)
                    .font(.callout)
                    .foregroundStyle(.readableSecondary)
                    .multilineTextAlignment(.center)
                HStack(spacing: 12) {
                    Button("Not now") { withAnimation { offeringRealVoice = false } }
                        .buttonStyle(.bordered)
                    Button("Get my voice") { core.selectVoiceTier(.m1k3Voice) }
                        .buttonStyle(.borderedProminent)
                }
            }
        }
        .padding(16)
        .frame(maxWidth: 340)
        .overlay(alignment: .topTrailing) {
            // Every state can be put away (review): the download carries on, and Settings ▸ Voice shows it.
            if core.voiceLoad != .idle {
                Button { withAnimation { offeringRealVoice = false } } label: {
                    Image(systemName: "xmark").font(.caption.weight(.semibold)).padding(10)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Close")
            }
        }
        .m1k3Glass(cornerRadius: 20)
        .padding(.horizontal, 24)
    }

    @ViewBuilder
    private var controls: some View {
        switch state {
        case .idle:
            // Parked (muted, empty listens, an interruption, or an error) —
            // tap-to-talk re-arms and clears any pause note.
            Button {
                core.resumeVoiceListening()
            } label: {
                Image(systemName: "mic.fill")
                    .font(.system(size: 26))
                    .padding(22)
                    .m1k3Glass(cornerRadius: 40, tint: .accentColor.opacity(0.25))
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Start listening")
        case .speaking:
            Button {
                bargeIn()
            } label: {
                Label("Interrupt", systemImage: "stop.fill")
                    .font(.callout.weight(.semibold))
                    .padding(.horizontal, 18)
                    .padding(.vertical, 12)
                    .m1k3Glass(cornerRadius: 24)
            }
            .buttonStyle(.plain)
        case .listening:
            // Mute parks the mic without leaving the mode (the Mac's mic button).
            Button {
                core.voiceLoop?.mute()
            } label: {
                Image(systemName: "mic.fill")
                    .font(.system(size: 26))
                    .foregroundStyle(.red)
                    .symbolEffect(.breathe, isActive: true)
                    .padding(22)
                    .m1k3Glass(cornerRadius: 40)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Mute microphone")
        case .awaitingAnswer, .ended:
            // The live states carry their own feedback; no extra chrome.
            Color.clear.frame(height: 52)
        }
    }

    /// Tap the face: wake from a parked idle, or barge in while M1K3 speaks.
    private func primaryAction() {
        switch state {
        case .idle: core.resumeVoiceListening()
        case .speaking: bargeIn()
        default: break // listening / thinking: no-op (v1)
        }
    }

    /// While awaiting the answer, the first streamed tokens bump thinking →
    /// generating (observable signal — no timer).
    private func bumpToGeneratingIfStreaming() {
        guard case .awaitingAnswer = state,
              let last = core.chat.messages.last,
              last.role == .assistant, !last.text.isEmpty
        else { return }
        core.avatar.setActivity(.generating)
    }

    /// Barge-in: only meaningful while speaking (the machine ignores it
    /// elsewhere, but gating here keeps stray taps from surprising the loop).
    private func bargeIn() {
        guard case .speaking = state else { return }
        core.voiceLoop?.interrupt()
    }
}
