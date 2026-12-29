//
//  AppEnvironment+VoiceMode.swift
//  M1K3
//
//  Voice-first mode's adapter: builds the VoiceLoopController against the
//  app's existing seams. `runTurn` wraps `chat.send` DIRECTLY (not env.send —
//  its idle-reset would fight the loop's avatar ownership) and reads the
//  answer off `chat.messages.last`. The mic closure caches the provider
//  instance it started (mirroring `dictationProvider`) so stop hits the same
//  engine. While the mode is active, the in-mode brain toggle replaces the
//  global Reasoning setting entirely — off (default) forces fast even over an
//  explicit Always, on yields auto (see VoiceThinkingPolicy).
//
//  Signed: Kev + claude-fable-5, 2026-06-11, Confidence 0.8 (adapter glue over
//  test-pinned loop + seams; verify-at-⌘R for the full beat). Prior: Unknown.
//  Review: claude-fable-5, 2026-07-28 — companion/shading/constellation keys
//  aliased through CompanionDefaults (M1K3Avatar) so the Mac and iOS shells
//  read the same UserDefaults slots (same string values — no migration).
//  Review: Kev + claude-fable-5.1, 2026-09-08 — the screengrab cadence (maxWait 600 s) under the harness, so a slow
//  XCTest snapshot cannot flip the listening plate into an answer. Confidence unchanged.
//  Review: Kev + claude-fable-5.1, 2026-09-08 — `speak(_:narrator:)` — the MCP path names its client; every
//  other caller stays M1K3 by default. Confidence now 0.85.
//  Review: Kev + claude-fable-5.1, 2026-09-08 — the synthesised vocabulary lands on the voice loop: listenStart when the
//  mic opens, endpointHeard when a turn starts (both turn closures), voiceExit on leaving; enter keeps
//  its (now synthesised) materialise. Confidence now 0.8 (felt beats are Kev's; the gate mutes over speech).
//  Review: Kev + claude-fable-5.1, 2026-09-11 — `stopSpeaking()` — #283: clears `visitorSpeechQueue`
//  FIRST (dropping any visitor requests still waiting; their `wait: true` callers see Cancelled), THEN
//  stops whatever is actually playing — so a stop never leaves a queued visitor line to speak next.
//  Confidence now 0.8.
//  Review: claude-opus-5-5, 2026-11-20 — user-visible English reaches the string catalog; English unchanged. Confidence 0.8.
//
//  Review: claude-opus-5-5, 2026-11-16 (#852) — the polish pass: at the endpoint, before `VoiceTurnPreparer.prepare`, the
//  listen's captured audio is re-run through SpeechTranscriber in accurate mode (VoicePolisher; Apple's analyzer only, a 1 s
//  budget, live text on any failure) and its text becomes the turn. OFF unless `-voicePolishPass YES`. Verify-by-launch owed.
//  Confidence 0.7.
//  Review: Kev + claude-fable-5.1, 2026-09-12 — `exitVoiceMode` releases the transcriber's audio
//  hardware so a headset leaves its call profile when the conversation ends. Confidence 0.85.
//  Same pass: a wordless listen the transcriber FAILED reports `lastFailure` through
//  `listenFailed` (the phone's rule) instead of counting as silence.
//  Review: Kev + claude-fable-5.1, 2026-09-15 — #311: `lastFailure` is read through
//  `any TranscriptionProvider` (the protocol requirement), not an `as? AppleSpeechTranscriber`
//  downcast, so a WhisperKit start failure parks the loop with its reason instead of counting
//  as an empty listen. Confidence 0.8 (verify-on-device: a real start failure on a real route).
//  Review: Kev + claude-fable-5.1, 2026-09-15 (2) — both voice turn shapes feed the rating ledger (they bypass send(), so the ask never saw a spoken win).
//  Review: Kev + claude-fable-5.1, 2026-09-30 — `spokenLeakGuard`: both speech paths' folders now run
//  PersonaLeakGuard on the live stream, so a leaked prompt is never read aloud (it was: the guard ran only
//  at end of turn, after the sentences were spoken). Confidence 0.85; verify-by-launch owed for the
//  refusal's timing against the on-screen swap.
//  Review: Kev + claude-opus-5.5, 2026-10-11 — the Phosphor Fox (white lattice) is the house default via CompanionDefaults.registeredDefaults / houseCompanion (Kev, TestFlight 499). Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-12 — voice mode opens on the onboarding's wake chime (VoiceModeEarcons; Kev, on the
//  iPhone: "use our new onboarding sound"); its first listen skips the tick. Same on both shells. Verify-by-ear.
//  Review: Kev + claude-opus-5-5, 2026-10-13 — `speak(_:narrator:mood:)`: the speak tool's emotion reaches the voice
//  as a VoiceMood (pace + pitch) on the utterance, not only the face (#576 §1). Neutral, the default, is today's
//  utterance. Confidence 0.8 (pinned by VoiceMoodTests; the sound is verify-by-launch).
//  Review: Kev + claude-opus-5-5, 2026-10-16 — every voice turn goes through VoiceTurnPreparer (Kev: "let's
//  wire what we've built"): NameRepair toward the names in memory (KnownNames, learned at voice-mode entry),
//  and the room line the listen heard (read at stop, before the provider is dropped) as a per-turn clause
//  through `voiceTurnClause`, never in the question. The song verdict is logged in shadow. Confidence 0.7:
//  verify-by-launch owed.
//  Review: Kev + claude-opus-5-5, 2026-10-16 (follow-up) — `lastHeard` clears when a listen starts, so a turn can
//  never carry the previous listen's room (#618 review).
//  Review: Kev + claude-opus-5-5, 2026-10-25 — spoken barge-in (#640) wired behind `-macVoiceProcessing YES`:
//  `startBargeInWatch` opens the echo-cancelling recogniser while M1K3 speaks, only where VoiceProcessingPolicy
//  would run VPIO (never Bluetooth), and `echoCancellationLive` reads the transcriber's watchdog. Off without the
//  opt-in: the loop stays half-duplex. A voice turn asked over a still-generating answer now stops that
//  generation first (it was dropped as "No answer arrived", click barge-in included). Confidence 0.6:
//  verify-by-launch owed (speak over M1K3, with and without music, and mid-generation).
//  Review: same day (3) — barge-in is on by default with Mac voice processing (`macEnabled`; Kev: "enable the
//  barge in all the time"); `-macVoiceProcessing NO` turns both off. Confidence 0.7.
//  Review: same day (2), Kev's first live run — the watch now listens with `.watches` (as `.keepsListening` the
//  8 s silent-listen limit closed it every 8.2 s, three closes and it gave up, so "hang on" fell on a closed mic),
//  and speech stops at SpokenAnswerEnd (the "Web sources:" block was read aloud line by line). Confidence 0.65.
//  Review: Kev + claude-opus-5.5, 2026-11-15 — #839: a turn that is a spoken page command ("show me that", "scroll
//  down", "close it") is answered by `handleVoicePageCommand` before the chat sees it, and leaving voice mode closes
//  the page. Both turn lanes (whole-answer and streaming) check first. Confidence 0.7 (verify-by-launch).
//  Review: claude-opus-5-5, 2026-11-20 — localisation wave one: the polish pass transcribes in `SpeechLocalePolicy.forThisApp`, English
//  whatever the interface language (a translated app turns `Locale.current` German; voice stays English until
//  Phase 2). English locales unchanged. Confidence 0.85.
//  Review: claude-opus-5-5, 2026-11-20 — a non-English answer is spoken by the best installed on-device voice, not Kokoro's English G2P: the language is decided once per answer (SpokenAnswerLanguage) and rides the utterance. English is byte-identical. Confidence 0.7; verify-by-launch owed.
//  Review: claude-opus-5-5, 2026-11-20 (pre-push review fold) — the streaming turn begins the answer latch
//  before anything awaits again; a page command re-begins it with the interface's language. Confidence 0.8.
//  Review: claude-opus-5-5, 2026-11-20 — "The Tell": voice mode says the turn's `thinkAside` once through `onChunk`,
//  ahead of the think's quiet (only when the voice-thinking toggle let the turn think). Verify-by-ear. Confidence 0.7.
//  Review: Kev + claude-opus-5-5, 2026-11-20 — the line is said only after `ThinkAside.spokenDelay` (6 s) of real quiet
//  (Kev took the steer); a think that answers sooner is never announced aloud. Confidence 0.75.
//  Review: Kev + claude-opus-5-5, 2026-11-23 — a landed voice turn opens its page like a typed one (`surfaceLandedAnswerArtifact`). Verify-by-launch. Confidence 0.75.
//  Review: Kev + claude-opus-5-6, 2026-12-27 — an utterance's end rests the avatar only when the answer is over (`AvatarSpeechRest`). Confidence 0.85.

import AppKit
import AVFoundation
import Foundation
import M1K3Avatar
import M1K3Chat
import M1K3Inference
import M1K3Screengrab
import M1K3Voice
import os
import Speech

extension AppEnvironment {
    /// Which recogniser served a listen, and whether it could keep the room out of
    /// the mic — `stt` is the registered category for that (see M1K3LogCore).
    private nonisolated static let voiceLog = Logger(subsystem: "app.m1k3", category: "stt")

    /// Transient flag consulted by thinkingModeProvider (voice mode swaps the
    /// global Reasoning setting for the in-mode thinking toggle) and by the
    /// grounding budget (a spoken turn is trimmed for time-to-first-audio).
    /// The literal now lives in the package so the iOS shell reads the SAME
    /// slot — same string, no migration.
    nonisolated static let voiceModeActiveKey = VoiceModeDefaults.activeKey

    /// Flipped on the first successful voice-mode entry — the toolbar button
    /// stays LABELED until then (discoverability for the headline feature).
    nonisolated static let hasEnteredVoiceModeKey = "voiceMode.hasEntered"

    /// M1K3 Voice earned-moment counters (VoiceUpgradeOfferPolicy's inputs):
    /// completed spoken exchanges on the built-in voice, offers dismissed, and
    /// exchanges since the last dismissal (the re-offer currency).
    nonisolated static let voiceUpgradeExchangesKey = "voiceUpgrade.exchanges"
    nonisolated static let voiceUpgradeDismissalsKey = "voiceUpgrade.dismissals"
    nonisolated static let voiceUpgradeSinceDismissalKey = "voiceUpgrade.exchangesSinceDismissal"

    /// Voice-first mode prefers a recogniser we can put echo cancellation and
    /// other-audio ducking on (Apple Speech) over the sharper one we can't
    /// (WhisperKit builds its own audio engine inside the package). Default ON.
    ///
    /// Kev, 2026-08-11: with music playing, M1K3 and the music "both compete as
    /// opposed to ducking", and the mic hears the room — so a hands-free
    /// conversation over speakers is the wrong place to spend the last points of
    /// word accuracy. Off restores the sharper-engine-always behaviour; chat
    /// dictation is unaffected either way (it never sets the preference).
    nonisolated static let voiceEchoCancellationKey = "voiceMode.preferEchoCancellation"

    /// Live read of the echo-cancellation preference (absent key = ON).
    var prefersEchoCancellingRecogniser: Bool {
        let defaults = UserDefaults.standard
        return defaults.object(forKey: Self.voiceEchoCancellationKey) == nil
            || defaults.bool(forKey: Self.voiceEchoCancellationKey)
    }

    /// Persisted voice-mode thinking toggle (default off = fast replies).
    /// While voice mode is active this REPLACES the Settings Reasoning picker
    /// (see VoiceThinkingPolicy). The VoiceDock's brain button writes it.
    /// The resolver's key (#198): the iOS shell reads the same one.
    nonisolated static let voiceModeThinkingKey = ThinkingModeResolver.voiceThinkingKey

    /// Persisted voice-mode avatar choice. Empty string = the pixel face (an explicit
    /// pick); otherwise a CompanionSpec id (e.g. "Colobus"). A never-touched install
    /// resolves to the Phosphor Fox through `CompanionDefaults.registeredDefaults`.
    /// The picker writes it; the VoiceDock (via AvatarSurface) reads it.
    /// The string lives in `CompanionDefaults` (M1K3Avatar) so the shared
    /// CompanionAvatarView + the iOS AppCore read the same slot — same value as before.
    nonisolated static let voiceCompanionKey = CompanionDefaults.companionKey

    /// Sentinel `voiceCompanion` value selecting the live 3D memory constellation
    /// as the companion (not a CompanionSpec id — it's procedural, not a USDZ
    /// creature). Distinct from "" (pixel face) and any spec id.
    nonisolated static let voiceCompanionConstellation = CompanionDefaults.constellationID

    /// Shading style for 3D creature companions (off / phosphor / cel). Stores a
    /// `CompanionShadingStyle` rawValue. One source of truth shared by
    /// CompanionAvatarView (applies it) and Settings (picks it) — house default off
    /// (`CompanionDefaults.houseShading`, the Phosphor Fox's white lattice).
    nonisolated static let companionShadingKey = CompanionDefaults.shadingStyleKey

    /// The notch HUD — a heads-up narration pill (companion + live spoken
    /// text) that appears while M1K3 is talking, from any surface, even a
    /// closed/menu-bar-only window. OFF by default (a new floating overlay
    /// earns its opt-in, same as the screensaver install being a button
    /// rather than automatic) — switchable in Settings ▸ General.
    static let notchHUDEnabledKey = "notchHUD.enabled"

    /// UI earcons (error / memory-saved / voice-mode-enter) — ON by default,
    /// switchable in Settings. Absent key reads as enabled.
    static let soundEffectsEnabledKey = "soundEffects.enabled"

    /// The persisted earcon preference (absent key = ON). Drives the lazy
    /// `soundEffects` player's initial enabled state.
    static var soundEffectsEnabledDefault: Bool {
        let defaults = UserDefaults.standard
        return defaults.object(forKey: soundEffectsEnabledKey) == nil
            || defaults.bool(forKey: soundEffectsEnabledKey)
    }

    /// The dial-up "connecting…" loop (played while a brain downloads/loads) —
    /// ON by default, but SEPARATELY switchable. It's the one earcon that can
    /// grate (a sustained ~29s loop, not a blip), so it earns its own opt-out.
    /// Nested under the master `soundEffects` gate: BOTH must be on to play.
    static let dialUpSoundEnabledKey = "soundEffects.dialUp"

    /// Live read of the dial-up preference (absent key = ON). Read at the load
    /// call site to decide whether to start the loop.
    var dialUpSoundEnabled: Bool {
        let defaults = UserDefaults.standard
        return defaults.object(forKey: Self.dialUpSoundEnabledKey) == nil
            || defaults.bool(forKey: Self.dialUpSoundEnabledKey)
    }

    /// One-time wiring (from init): speech lifecycle drives the avatar's speaking
    /// state, and the word-timing callbacks feed the karaoke highlight. Lives here
    /// (with speak/stopSpeaking) so the swap façade re-applies everything onto
    /// whichever tier is active and AppEnvironment.swift stays under its ceilings.
    func wireSpeechCallbacks() {
        speech.onSpeakingStarted = { [weak self] in
            Task { @MainActor [weak self] in
                guard let self else { return }
                avatar.setActivity(.speaking)
                readout.speechStarted()
                // The only point that knows when sound actually reached the
                // user — the number the voice latency line is built around.
                voiceLoop?.speechDidStart()
            }
        }
        speech.onSpeakingEnded = { [weak self] in
            Task { @MainActor [weak self] in
                guard let self else { return }
                speechHighlight.clear()
                readout.speechEnded()
                if let voiceLoop {
                    // The loop owns the next state (auto-relisten) — no idle flash.
                    voiceLoop.speechDidEnd()
                } else if AvatarSpeechRest.whenUtteranceEnds(answerStillSpoken: autoSpokenMessage != nil) {
                    avatar.resetToIdle()
                }
            }
        }
        speech.onTimelineReady = { [weak self] timeline in
            Task { @MainActor [weak self] in self?.speechHighlight.apply(timeline: timeline) }
        }
        speech.onWordSpoken = { [weak self] range in
            Task { @MainActor [weak self] in self?.speechHighlight.wordSpoken(range) }
        }
    }

    /// The output-side prompt-leak guard, applied to the stream as it is spoken:
    /// ChatSession's end-of-turn check replaces a leaked answer on SCREEN, but
    /// speech had already folded the leaking sentences out of the stream and
    /// said them (2026-09-29 review). Same predicate, same refusal, live.
    static let spokenLeakGuard = StreamedAnswerFolder.LeakGuard(
        leaks: { PersonaLeakGuard.leaks($0) }, refusal: PersonaLeakGuard.refusal
    )

    /// Speak text via the TTS provider. The onSpeakingStarted/Ended delegate
    /// callbacks drive avatar .speaking → .idle; no manual state change needed here.
    ///
    /// Text is sanitized for speech (URLs → hosts, citation tokens and the
    /// Web-sources block dropped) BEFORE the providers see it, so every
    /// downstream word timeline is built against the same string the karaoke
    /// view displays. `mood` (the speak tool's emotion) shades the pace and, on
    /// Apple voices, the pitch; the default, neutral, is the plain utterance.
    ///
    /// `language` is the answer's spoken language: a streamed answer passes its latch's (one decision per answer);
    /// nil decides from this text, for the whole-text paths (read aloud, the speak tool).
    func speak(
        _ text: String, narrator: Narrator = .m1k3, mood: VoiceMood = .neutral, language: String? = nil
    ) async {
        let polished = SpeechTextPolish.polish(text)
        // A message that is ONLY a sources block polishes to empty; never hand
        // providers "" — the voice loop waits on a speechDidEnd that would
        // not arrive.
        let spoken = polished.isEmpty ? text : polished
        speechHighlight.beginUtterance(text: spoken, narrator: narrator)
        let spokenLanguage = language ?? SpokenLanguage.decide(text: spoken)
        await speech.speak(SpokenVoice.utterance(text: spoken, mood: mood, language: spokenLanguage))
    }

    func stopSpeaking() async {
        readout.clear()
        await haltSpeech()
    }

    /// The sound alone: a speaker button's Stop has already given up its own claim, and must not take a later one.
    func haltSpeech() async {
        await visitorSpeechQueue.clear()
        await speech.stop()
        avatar.resetToIdle()
        speechHighlight.clear()
    }

    /// Launch-time hygiene (from init): voice mode is never restored across
    /// launches, so a stale `true` here — a crash/force-quit while the mode was
    /// active — would silently force fast-mode thinking on every normal chat
    /// turn until the user happened to enter and leave voice mode again.
    nonisolated static func resetVoiceModeFlagAtLaunch() {
        VoiceModeDefaults.resetAtLaunch()
    }

    var isVoiceModeActive: Bool {
        voiceLoop != nil
    }

    /// The live TCC grants, in the policy's platform-neutral terms. Synchronous
    /// reads — no prompt is triggered by reading a status.
    nonisolated static func currentVoiceAuthStates()
        -> (speech: VoicePermissionPolicy.AuthState, mic: VoicePermissionPolicy.AuthState)
    {
        let speech: VoicePermissionPolicy.AuthState = switch SFSpeechRecognizer.authorizationStatus() {
        case .authorized: .authorized
        case .denied: .denied
        case .restricted: .restricted
        case .notDetermined: .notDetermined
        @unknown default: .notDetermined
        }
        let mic: VoicePermissionPolicy.AuthState = switch AVCaptureDevice.authorizationStatus(for: .audio) {
        case .authorized: .authorized
        case .denied: .denied
        case .restricted: .restricted
        case .notDetermined: .notDetermined
        @unknown default: .notDetermined
        }
        return (speech, mic)
    }

    /// Pre-flight for any voice gesture: a known-denied grant gets the recovery
    /// banner immediately instead of a silent empty listen. `.notDetermined`
    /// passes through — the system dialog fires naturally mid-gesture.
    func voicePermissionPreflight() -> Bool {
        let auth = Self.currentVoiceAuthStates()
        if let recovery = VoicePermissionPolicy.preflightRecovery(speechAuth: auth.speech, micAuth: auth.mic) {
            voicePermissionRecovery = recovery
            return false
        }
        return true
    }

    /// Open the exact System Settings pane the recovery names.
    func openVoicePermissionSettings() {
        guard let recovery = voicePermissionRecovery,
              let url = URL(string: recovery.settingsPaneURL) else { return }
        NSWorkspace.shared.open(url)
    }

    /// Enter voice-first mode and start listening. Refuses while a typed turn
    /// is streaming or chat-mode dictation is live (the toolbar button is
    /// disabled in both states — this guard is the belt to that suspender).
    func enterVoiceMode() {
        guard voiceLoop == nil, !chat.isResponding, !isListening else { return }
        guard voicePermissionPreflight() else { return }
        // The loop owns speech from here; a chat auto-speak session mid-answer
        // would talk over it (its poll-tick guard also bails, but the in-flight
        // utterance needs the explicit stop). Both calls, same as the toggle-off
        // handler: cancel kills future sentences, stop silences the one
        // currently rendering — otherwise M1K3's trailing voice bleeds into the
        // mic the loop is about to open (round-3 review catch, PR #124). The
        // stop stays OUT of cancelAutoSpeak itself: the supersede path needs it
        // sequenced inside the new session, not fire-and-forget.
        cancelAutoSpeak()
        Task { await stopSpeaking() }
        UserDefaults.standard.set(true, forKey: Self.hasEnteredVoiceModeKey)
        UserDefaults.standard.set(true, forKey: Self.voiceModeActiveKey)
        // The onboarding's wake chime opens voice mode, and stands in for the first listen's tick (Kev, 2026-10-12).
        soundEffects.play(VoiceModeEarcons.enter)
        voiceFirstListenPending = true
        // Conversational endpointing lives in EndpointCadence now — ONE preset,
        // shared with the iOS shell, which used to carry its own drifted copy of
        // these numbers from the same complaint. The endpointer also learns Kev's
        // own pause rhythm on top of the preset (2026-08-11), so these values only
        // have to be right for the first pause of a session.
        setHearsRoom(true)
        let controller = VoiceLoopController(
            dependencies: makeVoiceLoopDependencies(),
            cadence: ScreengrabHarness.current.isActive ? .screengrab : .conversational
        )
        voiceLoop = controller
        controller.begin()
        // Voice deserves the sharper engine — UNLESS we've chosen a clean duplex
        // channel over raw accuracy for this mode, in which case pulling a
        // WhisperKit model down is work whose result we'd then decline to use.
        // NON-blocking either way: the loop re-resolves its provider at the start
        // of EACH listen, so it upgrades on the next cycle once ready.
        if !isWhisperKitActive, !prefersEchoCancellingRecogniser {
            Task { [weak self] in await self?.enableWhisperKit() }
        }
    }

    /// Leave the mode: tears down mic + speech. An in-flight turn is NOT
    /// cancelled — its answer still lands in the chat transcript, unspoken.
    func exitVoiceMode() {
        guard let controller = voiceLoop else { return }
        controller.exit()
        voiceLoop = nil
        closeVoicePage()
        setHearsRoom(false)
        // Close the input device: the exit above stops the LISTEN, but the
        // engine stayed prepared with voice processing on, which held a
        // Bluetooth headset in its 16 kHz call profile until the app quit
        // (launch snag list, 2026-09-12). Any listen still winding down keeps
        // its hardware — the transcriber checks ownership.
        transcription.releaseAudioHardware()
        UserDefaults.standard.set(false, forKey: Self.voiceModeActiveKey)
        avatar.resetToIdle()
        speechHighlight.clear()
        soundEffects.play(.voiceExit) // dematerialising — the enter sweep, mirrored
        // An exit mid-turn evaluates on a tally that misses that turn's
        // exchange (recordSpokenExchange fires when the answer lands) — the
        // exchange banks for the NEXT exit. Deliberate: an undercount can
        // only delay the offer, never mis-fire it.
        evaluateVoiceUpgradeOffer()
    }

    // MARK: - M1K3 Voice earned moment

    /// A completed spoken exchange on the BUILT-IN voice — the currency that
    /// earns the M1K3 Voice offer. Called from the loop's successful turns.
    func recordSpokenExchange() {
        guard selectedVoiceTier == .builtin else { return }
        let defaults = UserDefaults.standard
        defaults.set(defaults.integer(forKey: Self.voiceUpgradeExchangesKey) + 1,
                     forKey: Self.voiceUpgradeExchangesKey)
        defaults.set(defaults.integer(forKey: Self.voiceUpgradeSinceDismissalKey) + 1,
                     forKey: Self.voiceUpgradeSinceDismissalKey)
    }

    /// On leaving voice mode: the honest pitch moment — the user has just
    /// HEARD the everyday voice in real conversation. Never mid-session.
    private func evaluateVoiceUpgradeOffer() {
        let defaults = UserDefaults.standard
        voiceUpgradeOffered = VoiceUpgradeOfferPolicy.shouldOffer(
            spokenExchanges: defaults.integer(forKey: Self.voiceUpgradeExchangesKey),
            m1k3VoiceActiveOrStaged: selectedVoiceTier == .m1k3Voice || voiceLoad.isActive,
            dismissals: defaults.integer(forKey: Self.voiceUpgradeDismissalsKey),
            exchangesSinceLastDismissal: defaults.integer(forKey: Self.voiceUpgradeSinceDismissalKey)
        )
    }

    /// "Get M1K3 Voice" — rides the existing prepareM1K3Voice path (voiceLoad
    /// drives Settings' progress; the speech façade swaps when ready). The
    /// toast goes through showBrainUpgradeNotice for its auto-clear — a
    /// directly-set notice would mask the ingest banner forever.
    func acceptVoiceUpgrade() {
        voiceUpgradeOffered = false
        showBrainUpgradeNotice(String(localized: "Fetching my proper voice — I'll switch over when it's ready."))
        prepareM1K3Voice()
    }

    func dismissVoiceUpgrade() {
        let defaults = UserDefaults.standard
        defaults.set(defaults.integer(forKey: Self.voiceUpgradeDismissalsKey) + 1,
                     forKey: Self.voiceUpgradeDismissalsKey)
        defaults.set(0, forKey: Self.voiceUpgradeSinceDismissalKey)
        voiceUpgradeOffered = false
    }

    /// The spoken answer's seed (2026-11-20): the person's own language from this turn or their last readable one,
    /// English when unknown, so a German question's answer is German from its first short sentence.
    @MainActor func spokenSeed(for turn: String? = nil) -> String {
        let earlier = chat.messages.filter { $0.role == .user }.map(\.text)
        let current = turn ?? earlier.last ?? ""
        return ReplyLanguage.personLanguage(turn: current, earlierTurns: earlier) ?? SpokenLanguage.seed
    }

    /// The voice turn's room line (VoiceTurnPreparer), read by the responder's `voiceClauseProvider`.
    nonisolated static let voiceTurnClause = TurnClauseSlot()

    /// The room classifier (SoundContext) runs only in voice mode: dictation and the MCP listen
    /// don't need it, and turning it off frees its 63 MB. The polish pass's audio capture (#852,
    /// behind `-voicePolishPass YES`) follows the same scope.
    func setHearsRoom(_ on: Bool) {
        for case let apple as AppleSpeechTranscriber in transcription.providers {
            apple.hearsRoom = on
            apple.capturesUtteranceAudio = on && VoicePolishPolicy.enabled()
        }
    }

    private func makeVoiceLoopDependencies() -> VoiceLoopController.Dependencies {
        // Cache the recogniser each listen started, so stop hits that engine
        // even if the router's preference changes mid-session.
        var activeProvider: (any TranscriptionProvider)?
        // NameRepair + the room line (VoiceTurnPreparer). What the listen heard is read when it
        // stops, because the provider is dropped there and the turn runs after.
        let turns = VoiceTurnPreparer()
        turns.learnNames(KnownNames.from(
            facts: ((try? memoryStore?.allMemories()) ?? []).map(\.text),
            userName: UserDefaults.standard.string(forKey: Self.userDisplayNameKey)
        ))
        var lastHeard: SoundContext?
        // The polish pass (#852): the accurate re-run of the listen's audio at the endpoint, Apple's
        // analyzer only and OFF unless `-voicePolishPass YES`. The audio is read when the listen
        // stops, like the room. A barge-in watch records nothing (its audio holds M1K3's own echo), so a
        // barge-in turn finds no audio and keeps its live text.
        let polisher = VoicePolisher.apple(locale: SpeechLocalePolicy.forThisApp)
        var lastAudio: UtteranceAudio?
        // One voice turn into the chat. The room line only counts as said once a turn really
        // carried it (a send that still finds the chat answering returns at once).
        let sendVoiceTurn: @MainActor (String) async -> Void = { [weak self] question in
            // This turn's audio, taken first so no early return can leave it for the next turn.
            let audio = lastAudio
            lastAudio = nil
            guard let self else { return }
            // A question asked over the answer (barge-in, spoken or clicked) replaces it: stop
            // the generation still running, or `send` would return at once and the question be
            // lost as "No answer arrived" (#640 review). Bounded: a wedged stop must not hang voice.
            if chat.isResponding {
                chat.stopResponding()
                for _ in 0 ..< 40 where chat.isResponding {
                    try? await Task.sleep(for: .milliseconds(50))
                }
            }
            let heardQuestion = await polisher.polished(live: question, audio: audio)
            let prepared = turns.prepare(heardQuestion, heard: lastHeard)
            let token = chat.isResponding ? nil : Self.voiceTurnClause.set(prepared.soundClause)
            if token != nil { turns.delivered(prepared) }
            let lastBeforeSend = chat.messages.last?.id
            await chat.send(prepared.question)
            if let token { Self.voiceTurnClause.clear(token) }
            surfaceLandedAnswerArtifact(after: lastBeforeSend)
        }
        // Spoken barge-in (#640), only behind the Mac voice-processing opt-in: the watch
        // opens the mic while M1K3 speaks, and only where VPIO will run (never a Bluetooth
        // input, which would drop the headset into its 16 kHz call profile mid-answer) on
        // the echo-cancelling recogniser. No earcon: nothing should tick over M1K3's voice.
        let startBargeInWatch: @MainActor () throws -> AsyncStream<TranscriptSegment>? = { [weak self] in
            guard let self,
                  VoiceProcessingPolicy.shouldEnable(
                      platform: VoiceProcessingPolicy.current,
                      inputIsBluetooth: InputDeviceTransport.defaultInputIsBluetooth(),
                      macEnabled: true
                  ),
                  let provider = transcription.activeProvider(preferringEchoCancellation: true),
                  provider.attemptsEchoCancellation
            else { return nil }
            // `.watches`: silence never ends it (as `.keepsListening` it closed every 8.2 s).
            let stream = try provider.startListening(finality: .watches)
            activeProvider = provider
            Self.voiceLog.notice("voice barge-in watch on \(provider.name, privacy: .public)")
            return stream
        }
        let echoCancellationLive: @MainActor () -> Bool = {
            (activeProvider as? AppleSpeechTranscriber)?.echoCancellationLive ?? false
        }
        return VoiceLoopController.Dependencies(
            startListening: { [weak self] in
                // Strong-bind up front: nested @Sendable closures below may not
                // reference a weak (mutable) capture under strict concurrency,
                // and holding the app-lifetime environment for a listen is fine.
                guard let self,
                      let provider = transcription.activeProvider(
                          preferringEchoCancellation: prefersEchoCancellingRecogniser
                      )
                else {
                    throw VoiceTurnFailure(message: "No speech recogniser is available.")
                }
                // Voice-first owns its turn boundary: recognizer finality is a
                // segment boundary, not the end of the listen (FinalityPolicy).
                // Chat dictation and the MCP listen tool keep the default —
                // their submit-on-finality is a feature there.
                let stream = try provider.startListening(finality: .keepsListening)
                activeProvider = provider
                lastHeard = nil // this listen's room, not the last one's
                lastAudio = nil
                // Which engine served, and whether it can keep the room out of the
                // mic, is the first question when someone reports M1K3 talking over
                // the music or answering something they didn't say.
                Self.voiceLog.notice(
                    "voice listening on \(provider.name, privacy: .public) (echo cancellation attempted: \(provider.attemptsEchoCancellation, privacy: .public))"
                )
                // Zero-segment backstop (the silent-denial fix's second layer):
                // a listen that drains with NO segments while a grant reads
                // blocked means the user hit notDetermined→deny mid-gesture or
                // revoked mid-session. Voice mode can't work at all then — exit
                // it and raise the recovery banner instead of looping silently.
                let firstListen = voiceFirstListenPending
                voiceFirstListenPending = false
                if let tick = VoiceModeEarcons.listenStart(isFirstListen: firstListen) {
                    soundEffects.play(tick) // the mic is open — an eyebrow going up
                }
                return AsyncStream { continuation in
                    let forwarder = Task {
                        var sawSegments = false
                        for await segment in stream {
                            sawSegments = true
                            continuation.yield(segment)
                        }
                        // A listen that ended without a word because the
                        // TRANSCRIBER failed (engine start, route, recogniser)
                        // parks the loop ONCE with the reason on screen — the
                        // phone's 2026-09-03 rule, now on the Mac too: reported
                        // BEFORE finish(), so the machine never counts it as an
                        // empty listen and re-arms into the same wall (twelve
                        // 30 ms listens on a Bluetooth headset, 2026-09-12).
                        if !sawSegments, !Task.isCancelled,
                           let failure = provider.lastFailure
                        {
                            await MainActor.run { self.voiceLoop?.listenFailed(failure) }
                        }
                        continuation.finish()
                        // finish() fires onTermination → forwarder.cancel() on
                        // THIS task — safe because there's deliberately no
                        // cancellation checkpoint between here and the backstop
                        // below. Adding Task.checkCancellation() here would
                        // silently disable the silent-denial backstop.
                        let auth = Self.currentVoiceAuthStates()
                        if let recovery = VoicePermissionPolicy.backstopRecovery(
                            speechAuth: auth.speech, micAuth: auth.mic, sawSegments: sawSegments
                        ) {
                            Task { @MainActor in
                                self.voicePermissionRecovery = recovery
                                self.exitVoiceMode()
                            }
                        }
                    }
                    continuation.onTermination = { _ in forwarder.cancel() }
                }
            },
            stopListening: {
                // A second stop (the machine sends several) must not wipe what the listen heard.
                if let activeProvider { lastHeard = (activeProvider as? SoundContextProviding)?.soundContext }
                activeProvider?.stopListening()
                // After the stop, so the tap's last buffers are in. Taking clears the capture, so a
                // second stop finds nothing and keeps what the first read.
                if let audio = (activeProvider as? UtteranceAudioProviding)?.takeUtteranceAudio() {
                    lastAudio = audio
                }
                activeProvider = nil
            },
            runTurn: { [weak self] question in
                guard let self else {
                    return .failure(VoiceTurnFailure(message: "M1K3 is shutting down."))
                }
                soundEffects.play(.endpointHeard) // got it — one soft tick down
                if let reply = await handleVoicePageCommand(question) {
                    spokenAnswerLanguage.begin(seed: SpokenLanguage.interfaceLanguage()) // a catalog string
                    return .success(reply)
                }
                await sendVoiceTurn(question)
                guard let last = chat.messages.last, last.role == .assistant else {
                    return .failure(VoiceTurnFailure(message: "No answer arrived."))
                }
                if case let .failed(message) = last.status {
                    return .failure(VoiceTurnFailure(message: message))
                }
                guard !last.text.isEmpty else {
                    return .failure(VoiceTurnFailure(message: "The model had nothing to say."))
                }
                spokenAnswerLanguage.begin(seed: spokenSeed(for: question))
                spokenAnswerLanguage.observe(last.text)
                if !chat.isHoldingCrisis { recordSpokenExchange() }
                // The rating ask counts spoken wins too — voice turns bypass send().
                if !chat.isHoldingCrisis, ReviewPromptPolicy.isWin(answerFailed: false, interrupted: last.interrupted == true) {
                    reviewLedger.recordCompletedTurn()
                }
                return .success(last.text)
            },
            speak: { [weak self] answer in
                guard let self else { return }
                // Narration and the refusal stay English; answer sentences take the answer's latched language.
                let language = SpokenLanguage.language(forChunk: answer, answerLanguage: spokenAnswerLanguage.current,
                                                       fixedEnglish: [PersonaLeakGuard.refusal])
                await speak(answer, language: language)
            },
            stopSpeaking: { [weak self] in
                // The highlight clears via wireSpeechCallbacks' onSpeakingEnded
                // (stop() guarantees exactly one); exitVoiceMode covers the
                // not-speaking case. No clear needed here.
                await self?.speech.stop()
            },
            // Sentence-streamed speech (2026-07-25): watch the assistant
            // message WHILE chat.send streams into it and fold complete
            // sentences out (SentenceStreamFolder) — first audio arrives at
            // the first sentence, not after the whole ~25s Big generation.
            // Poll-based on purpose: ChatSession already streams into the
            // @Observable message; a 150ms cadence is far below speech
            // latency and needs no new seams in the TDD'd chat machinery.
            runTurnStreaming: { [weak self] question, onChunk in
                guard let self else {
                    return .failure(VoiceTurnFailure(message: "M1K3 is shutting down."))
                }
                soundEffects.play(.endpointHeard) // got it — one soft tick down
                // Begin before anything awaits, so a tail of the previous answer never reads a stale latch.
                spokenAnswerLanguage.begin(seed: spokenSeed(for: question)) // one language per answer, read off its first sentences
                // A spoken page command is the person's, never the model's: answer it here (#839). Its reply is a
                // catalog string, so it speaks the interface's language, not the speaker's: re-begin with that.
                if let reply = await handleVoicePageCommand(question) {
                    spokenAnswerLanguage.begin(seed: SpokenLanguage.interfaceLanguage())
                    onChunk(reply)
                    return .success(())
                }
                // StreamedAnswerFolder carries the fold-forward guard (only
                // prefix-extending updates — a FOLLOWUPS/polish shrink must
                // never re-speak the answer, the 2026-07-25 finding) as a
                // tested M1K3Voice seam shared with chat auto-speak.
                var folder = StreamedAnswerFolder(
                    stopMatcher: { SpokenAnswerEnd.start(in: $0, followUps: FollowUpSplit.trailerStart(in:)) },
                    leakGuard: Self.spokenLeakGuard
                )
                // Spoken tool transparency (2026-08-16): tool dispatches used to
                // be dead air in voice mode — the visual activity label lives on
                // a screen a hands-free user isn't watching. Announce each
                // dispatch once, as a short interstitial, through the SAME
                // onChunk lane as answer sentences: it inherits the serial
                // speak queue and the turn-generation guard for free, and tools
                // run before tokens stream so it lands ahead of the answer.
                // (VoiceTurnTimeline's "first sentence" now stamps at the
                // interstitial on tool turns — that IS the first audio the
                // user hears, so the felt-latency number stays honest.)
                var toolAnnouncer = ToolAnnouncementTracker()
                // Pin to THIS turn's assistant message by id — never read
                // `messages.last`. A delegate_deep delivery (or any out-of-band
                // append) lands as a NEW last message; folding THAT as the
                // voice answer would speak the deep-dive instead (2026-07-25
                // review finding). `send` appends [user, assistant] at the
                // baseline, so the assistant is the first assistant at/after
                // baselineCount; capture its id once it exists.
                let baselineCount = chat.messages.count
                var pinnedID: UUID?
                @MainActor func foldForward(_ text: String) {
                    for sentence in folder.ingest(text) {
                        spokenAnswerLanguage.observe(sentence)
                        onChunk(sentence)
                    }
                }
                @MainActor func pinnedMessage() -> ChatMessage? {
                    if let pinnedID { return chat.messages.first { $0.id == pinnedID } }
                    guard chat.messages.count > baselineCount else { return nil }
                    let candidate = chat.messages[baselineCount...].first { $0.role == .assistant }
                    pinnedID = candidate?.id
                    return candidate
                }
                var announcedAnyTool = false
                // "The Tell": the line said once a think's quiet is real (`ThinkAside.spokenDelay` with the caption
                // up and no answer text), never at the decision. Through the same onChunk lane, so it queues behind
                // nothing and the turn-generation guard drops a stale one.
                var saidAside = false
                var asideSince: ContinuousClock.Instant?
                @MainActor func sayAside(on message: ChatMessage) {
                    guard !saidAside, let aside = message.thinkAside else { return }
                    let since = asideSince ?? .now
                    asideSince = since
                    guard ThinkAside.shouldSay(shownFor: since.duration(to: .now)) else { return }
                    saidAside = true
                    onChunk(aside)
                }
                @MainActor func announceTools(on message: ChatMessage) {
                    for name in toolAnnouncer.newAnnouncements(from: message.toolsUsed ?? []) {
                        announcedAnyTool = true
                        onChunk(ToolNarration.phrase(forTool: name))
                    }
                }
                let poller = Task { @MainActor [weak self] in
                    while !Task.isCancelled {
                        try? await Task.sleep(for: .milliseconds(150))
                        guard self != nil, let message = pinnedMessage() else { continue }
                        sayAside(on: message)
                        announceTools(on: message)
                        foldForward(message.text)
                    }
                }
                await sendVoiceTurn(question)
                poller.cancel()
                guard let settled = pinnedMessage() else {
                    return .failure(VoiceTurnFailure(message: "No answer arrived."))
                }
                // A tool that fired inside the final poll window (a near-instant
                // datetime call) is persisted but was never ticked — announce it
                // BEFORE the answer tail so the spoken order matches dispatch
                // order, and BEFORE the failed-turn return so the spoken record
                // matches the visual footer on a failed turn too (a turn that
                // searched the web and then failed is exactly when "what left
                // the device" must be audible — PR #132 re-review).
                announceTools(on: settled)
                if case let .failed(message) = settled.status {
                    // Chunks may already have spoken; the loop drains them and
                    // re-listens (machine-pinned) while the error surfaces.
                    return .failure(VoiceTurnFailure(message: message))
                }
                foldForward(settled.text)
                // The leak can complete and be swapped for the refusal on screen
                // between two polls: the folder never saw the leaking snapshot,
                // the swap is a non-prefix update it skips, and the turn would end
                // silent ("nothing to say"). Speak the refusal the screen shows —
                // BEFORE the flush, whose tail is from the pre-swap text.
                if !folder.tripped, settled.text == PersonaLeakGuard.refusal {
                    onChunk(PersonaLeakGuard.refusal)
                    return .success(())
                }
                if let tail = folder.flush() {
                    spokenAnswerLanguage.observe(tail)
                    onChunk(tail)
                }
                guard folder.emittedAny else {
                    // The machine drains fine either way (answerFailed while
                    // .speaking is pinned) — but the on-screen error must not
                    // contradict what the user just HEARD: after a spoken
                    // "Checking the web." interstitial, "nothing to say" reads
                    // as a lie.
                    return .failure(VoiceTurnFailure(message: announcedAnyTool
                            ? "I checked, but no answer came back."
                            : saidAside ? "I thought it over, but no answer came back."
                            : "The model had nothing to say."))
                }
                // A refused turn is not a spoken exchange to record, nor a win to rate.
                guard !folder.tripped else { return .success(()) }
                if !chat.isHoldingCrisis { recordSpokenExchange() }
                if !chat.isHoldingCrisis, ReviewPromptPolicy.isWin(answerFailed: false, interrupted: settled.interrupted == true) {
                    reviewLedger.recordCompletedTurn()
                }
                return .success(())
            },
            startBargeInWatch: VoiceProcessingPolicy.macEnabled() ? startBargeInWatch : nil,
            echoCancellationLive: echoCancellationLive
        )
    }
}
