//
//  AppCore+Voice.swift
//  M1K3iOS / M1K3visionOS
//
//  Voice-first mode's mobile adapter — the iOS sibling of the Mac's
//  AppEnvironment+VoiceMode. Builds the package-TDD'd VoiceLoopController
//  against the shell's real seams: AppleSpeechTranscriber (on-device STT),
//  AVSpeechProvider (system TTS), and `chat.send` DIRECTLY as the turn (NOT
//  `core.send` — its idle-reset would fight the loop's avatar ownership, the
//  same trap the Mac adapter documents).
//
//  Mobile-specific ground the Mac never needed:
//  • AVAudioSession — iOS/visionOS require an explicit .playAndRecord session
//    before the mic engine starts; activated on entry, released on exit. Both
//    run OFF the main actor: setActive can block for hundreds of ms while the
//    media server reconfigures (the #85 watchdog suspect).
//  • Interruptions — a call, Siri, headphones pulled, a media-services reset.
//    AudioInterruptionPolicy (pure, pinned) decides; this file only maps the
//    AVAudioSession notifications into its events and applies the action.
//  • Endpointing came from `EndpointCadence.conversational` as of 2026-08-11 —
//    shared with the Mac. This file used to carry its own gentler pair (2.0/3.5)
//    while the Mac carried 2.0/4.5, both written for the SAME complaint ("it
//    closes before the thought is done"), which is how a tuning fix could land on
//    one surface and leave the other clipping you.
//  • Sentence-streamed turns (2026-09-03): the same poller the Mac runs —
//    fold complete sentences out of the streaming assistant message and speak
//    each as it lands, so first audio arrives at the first sentence rather than
//    after the whole generation. AVSpeechProvider.speak returns as soon as the
//    utterance is QUEUED, so the speak dependency here waits for the
//    utterance's end before returning: one chunk in the synthesizer at a time,
//    and the karaoke highlight always shows the sentence being heard.
//
//  Signed: Kev + claude-fable-5, 2026-07-29, Confidence 0.75 (adapter glue over
//  the test-pinned loop/endpointer/providers; AVAudioSession behaviour, TCC
//  dialogs, and the full spoken beat are verify-by-launch on a real device —
//  the simulator has no usable mic path for this). Prior: none (new file,
//  patterned on M1K3App/AppEnvironment+VoiceMode.swift).
//  Review: Kev + claude-fable-5.1, 2026-09-03 — the voice-first pass: sentence
//  streaming + tool interstitials (ported from the Mac adapter), the karaoke
//  SpeechHighlight wiring, serialized speak, AudioInterruptionPolicy observers,
//  and off-main audio-session activation. Confidence 0.75 (compile + simulator
//  launch; the spoken beat, interruptions, and route changes are Kev's phone).
//  Same day, later: the listen stream is wrapped so a listen that ends without
//  a word reports the transcriber's `lastFailure` through `listenFailed` — the
//  loop parks with the reason on screen instead of re-arming into the wall.
//
//  Review: claude-opus-5-5, 2026-11-16 (#852) — the polish pass: at the endpoint, before `VoiceTurnPreparer.prepare`, the
//  listen's captured audio is re-run through SpeechTranscriber in accurate mode (VoicePolisher; Apple's analyzer only, a 1 s
//  budget, live text on any failure) and its text becomes the turn. OFF unless `-voicePolishPass YES`. Verify-by-launch owed.
//  Confidence 0.7.
//  Review: Kev + claude-opus-5, 2026-09-12 — #195: `activateVoiceAudioSession()` returns
//  whether the session came up; `armOrPark` arms the loop only on true and otherwise
//  parks with "Couldn't open the microphone — tap the face to try again." Both
//  entry points (enter, tap-to-resume) share it. Confidence 0.8: verify-by-launch glue.
//  Review: Kev + claude-opus-5, 2026-09-14 — #301: `armOrPark` asks VoiceActivationPolicy;
//  a result landing after the loop left idle (the other tap's activation) is ignored, so a
//  late failure no longer captions a listening mic. Confidence 0.85 (policy pinned; the
//  double tap itself is verify-on-device). Review fold: a per-activation generation joins the
//  idle check (a stalled activation landing at a re-settled idle), and an ignored result logs.
//  Review: Kev + claude-fable-5.1, 2026-09-15 — #311: `lastFailure` read through the protocol
//  (`any TranscriptionProvider`), no `AppleSpeechTranscriber` downcast — the phone's transcriber is
//  still the Apple one, so this is parity with the Mac shell, byte-identical in behaviour today.
//  Confidence 0.85.
//  Review: Kev + claude-fable-5.1, 2026-09-15 (2) — both voice turn shapes feed the rating ledger — a voice-only phone user could never earn the ask before.
//  Review: Kev + claude-opus-5.5, 2026-10-12 — earcons on the iPhone (Kev's list): voiceEnter / voiceExit at the mode's
//  edges, listenStart when the mic opens, endpointHeard when a question is taken, the Mac's cues. Verify-on-device.
//  Review: Kev + claude-opus-5.5, 2026-10-12 — voice mode opens on the onboarding's wake chime (VoiceModeEarcons; Kev: "use our
//  new onboarding sound"), its first listen skips the tick; entering stops an auto-spoken answer. `speakAndWait` is internal
//  now (chat auto-speak shares it).
//  Review: Kev + claude-opus-5-5, 2026-10-13 (#597 follow-up) — speech that ends outside voice mode releases the
//  audio session (.notifyOthersOnDeactivation), so music a readout ducked comes back; entering voice mode stops a
//  readout before the mic opens. Confidence 0.8 (verify-by-launch, with music playing).
//  Review: Kev + claude-opus-5.5, 2026-10-15 — merging the branch's chat auto-speak with that release: an auto-spoken
//  answer is one utterance per sentence, so the release waits while `autoSpeakTask` holds the session (it releases its
//  own when the answer ends). Read from the code, not heard: without it ducked music would come back up between
//  sentences. Confidence 0.75 (verify-by-ear on the phone, music playing, Speak answers on).
//  Review: Kev + claude-opus-5.5, 2026-10-15 (pre-push review fold) — that release asks
//  `AnswerAudioSessionPolicy.releaseWhenUtteranceEnds` (pure, truth-tabled) with `answerAudioHeld`, which an answer
//  sets at its first sentence: a sample played during a generation now releases its own duck.
//  `deactivateVoiceAudioSession` is internal so the answer's release reuses it. Confidence 0.75.
//  Review: Kev + claude-opus-5-5, 2026-10-16 — voice turns go through VoiceTurnPreparer, as on the Mac: NameRepair
//  toward the names in memory, the room line as a per-turn clause (`voiceTurnClause`), the song verdict in shadow.
//  Confidence 0.7: verify-by-launch on the phone owed.
//  Review: Kev + claude-opus-5-5, 2026-10-16 (follow-up) — `lastHeard` clears when a listen starts (#618 review).
//  Review: Kev + claude-opus-5-5, 2026-10-25 — speech stops at SpokenAnswerEnd: the follow-ups trailer OR a sources
//  header, whichever is first (voice read "Web sources:" URLs aloud line by line, Kev). Confidence 0.8.
//  Review: Kev + claude-opus-5.5, 2026-11-02 — voice mode's folder carries `Self.spokenLeakGuard`, a refusal swapped
//  in between two polls is spoken before the flush, and a tripped turn returns before the rating ledger counts a win:
//  all three were on the Mac and missing here, so a leak could be read aloud and then rated. Confidence 0.75
//  (IOSVoiceModeLeakGuardScanTests pins the shape; the spoken refusal is verify-on-device).
//  Review: Kev + claude-fable-5.2, 2026-11-09 — #768: a voice turn tries the look first (`voiceLook`, AppCore+Look),
//  and leaving the mode closes the eye. Confidence 0.65 (voice + camera together is unverified until it is on the
//  phone).
//  Review: Kev + claude-opus-5.5, 2026-11-15 — #839: a turn that is a spoken page command is answered by
//  `handleVoicePageCommand` before the chat sees it (both lanes), and leaving the mode closes the page.
//  Compile-checked; the spoken commands are verify-on-device.
//  Review: claude-opus-5-5, 2026-11-19 — localisation Phase 0: the pause notes and the voice-turn failure lines (shown,
//  never spoken or replayed to a brain) are String(localized:). English unchanged.
//  Review: claude-opus-5-5, 2026-11-20 — localisation wave one: the polish pass transcribes in `SpeechLocalePolicy.forThisApp`, English
//  whatever the interface language (a translated app turns `Locale.current` German; voice stays English until
//  Phase 2). English locales unchanged. Confidence 0.85.
//  Review: claude-opus-5-5, 2026-11-20 — a non-English answer is spoken by the best installed on-device voice, not Kokoro's English G2P: the language is decided once per answer (SpokenAnswerLanguage) and rides the utterance. English is byte-identical. Confidence 0.7; verify-by-launch owed.
//  Review: claude-opus-5-5, 2026-11-20 (pre-push review fold) — the streaming turn begins the answer latch
//  before anything awaits again; a page command re-begins it with the interface's language. Confidence 0.8.
//  Review: Kev + claude-opus-5-5, 2026-11-23 — a landed voice turn opens its page (`surfaceLandedAnswerArtifact`, AppCore+Artifact; only the answer its own send produced). Device try owed. Confidence 0.7.
//  Review: Kev + claude-opus-5.5, 2026-11-26 — voice behind the lock: the loop's beats (listen, speech heard, turn
//  sent and ended, speaking) feed `voiceBehindLock` (silence and the Lock Screen face), an interruption that ends
//  behind the lock resumes the listen, and every exit stops the mic engine the lock kept running. Confidence 0.7:
//  the phone run is the proof. #909 second pass: the flag clears before the guard and the card ends with the
//  conversation (VoiceBehindLockWiringScanTests pins both).
//  Review: Kev + claude-opus-5-6, 2026-12-27 — an utterance's end rests the avatar only when the answer is over (`AvatarSpeechRest`). Confidence 0.8.

import AVFoundation
import Foundation
import M1K3Avatar
import M1K3Chat
import M1K3Inference
import M1K3Voice
import os

extension AppCore {
    private nonisolated static let voiceLog = Logger(subsystem: "app.m1k3", category: "stt")

    var isVoiceModeActive: Bool {
        voiceLoop != nil
    }

    /// One-time wiring (from init): speech lifecycle drives the avatar's speaking
    /// state, closes the voice loop's speak step (speechDidEnd), releases the
    /// serialized speak dependency, and feeds the karaoke highlight. Outside
    /// voice mode the end callback just settles the avatar back to idle.
    func wireSpeechCallbacks() {
        speech.onSpeakingStarted = { [weak self] in
            Task { @MainActor [weak self] in
                guard let self else { return }
                avatar.setActivity(.speaking)
                readout.speechStarted()
                voiceBehindLock.speakingStarted()
                // Same latency mark as the Mac shell — mobile is the surface
                // where the wait is felt most, so it must not be the one
                // surface that goes unmeasured.
                voiceLoop?.speechDidStart()
            }
        }
        speech.onSpeakingEnded = { [weak self] in
            Task { @MainActor [weak self] in
                guard let self else { return }
                speechHighlight.clear()
                readout.speechEnded()
                voiceBehindLock.speakingEnded()
                // Let the loop's drainer queue the next sentence the moment
                // this one ends (natural finish or a stop's didCancel).
                resumePendingSpeech()
                if let voiceLoop {
                    // The loop owns the next state (auto-relisten) — no idle flash.
                    voiceLoop.speechDidEnd()
                } else {
                    if AvatarSpeechRest.whenUtteranceEnds(answerStillSpoken: autoSpokenMessage != nil) {
                        avatar.resetToIdle()
                    }
                    // A readout or a sample ended outside voice mode: give the audio back so
                    // music ducked by the playback session returns (#597 follow-up). Not between
                    // the sentences of an auto-spoken answer: that session releases itself at the end.
                    if AnswerAudioSessionPolicy.releaseWhenUtteranceEnds(
                        voiceModeActive: voiceLoop != nil, answerHoldsSession: answerAudioHeld,
                        readoutWaiting: readout.message != nil
                    ) {
                        releaseSpeechSession()
                    }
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

    /// Enter voice-first mode and start listening. Refuses while a typed turn is
    /// streaming or the brain isn't ready. Permission dialogs (mic + speech) fire
    /// naturally on the first listen; a denied grant drains the listen empty and
    /// the loop parks idle rather than looping silently.
    func enterVoiceMode() {
        guard voiceLoop == nil, !chat.isResponding, isReady else { return }
        // A readout must not keep talking into the mic that is about to open.
        Task { await speech.stop() }
        // The responder's @Sendable budget closure cannot see `voiceLoop`, so
        // the mode announces itself through the shared defaults slot — the same
        // one the Mac shell has written since voice-first shipped.
        UserDefaults.standard.set(true, forKey: VoiceModeDefaults.activeKey)
        // The room classifier (SoundContext) runs only in voice mode; off frees its 63 MB.
        (transcriber as? AppleSpeechTranscriber)?.hearsRoom = true
        // The polish pass keeps the listen's audio for its accurate re-run (#852; `-voicePolishPass YES`).
        (transcriber as? AppleSpeechTranscriber)?.capturesUtteranceAudio = VoicePolishPolicy.enabled()
        let controller = VoiceLoopController(
            dependencies: makeVoiceLoopDependencies(),
            cadence: .conversational
        )
        voiceLoop = controller
        voicePauseNote = nil
        // Voice mode owns speech: an auto-spoken answer stops here (the Mac's order).
        cancelAutoSpeak()
        Task { await stopSpeakingAnswer() }
        // The onboarding's wake chime opens voice mode, and stands in for the first listen's tick (Kev, 2026-10-12).
        soundEffects.play(VoiceModeEarcons.enter)
        voiceFirstListenPending = true
        installAudioSessionObservers()
        // The mic engine needs the record-capable session first; activate it off
        // the main actor and only then arm the loop. A leave in between wins.
        voiceActivationGeneration += 1
        let generation = voiceActivationGeneration
        Task { [weak self] in
            let active = await Self.activateVoiceAudioSession()
            guard let self, voiceLoop === controller else { return }
            armOrPark(controller, sessionActive: active, generation: generation)
        }
    }

    /// Leave the mode: tears down mic + speech. An in-flight turn is NOT
    /// cancelled — its answer still lands in the chat transcript, unspoken.
    func exitVoiceMode() {
        // Behind the lock (or ahead of it) the mic engine runs between listens; an exit must stop it whether or
        // not a listen is live (the listen's own teardown stops it only once this is off; the release covers the
        // gaps between). Cleared before the guard, so no path can leave the flag on.
        let mic = transcriber as? AppleSpeechTranscriber
        mic?.keepsMicRunningBetweenListens = false
        // The Lock Screen face comes down with the conversation: never "listening" with the mic off.
        voiceBehindLock.conversationEnded()
        guard let controller = voiceLoop else { return }
        soundEffects.play(.voiceExit) // dematerialising: the enter sweep, mirrored
        controller.exit()
        mic?.releaseAudioHardware()
        voiceLoop = nil
        closeVoicePage()
        lookCamera.close() // the eye never outlives the mode (#768)
        (transcriber as? AppleSpeechTranscriber)?.hearsRoom = false
        (transcriber as? AppleSpeechTranscriber)?.capturesUtteranceAudio = false
        voicePauseNote = nil
        removeAudioSessionObservers()
        UserDefaults.standard.set(false, forKey: VoiceModeDefaults.activeKey)
        avatar.resetToIdle()
        speechHighlight.clear()
        // A speak still waiting on an utterance that will never end (stopped
        // before it started) must not hold its drainer task forever.
        resumePendingSpeech()
        Task { await Self.deactivateVoiceAudioSession() }
    }

    /// Tap-to-talk from a parked idle (also after an interruption's pause).
    func resumeVoiceListening() {
        voicePauseNote = nil
        guard let controller = voiceLoop else { return }
        // A pause can park MID-TURN (the answer lands unspoken while the turn
        // keeps running). Re-arming the mic before that turn settles would send
        // the next question into ChatSession.send's re-entrancy guard and fail
        // it as "No answer arrived" (review, 2026-09-03). Say why instead.
        guard !chat.isResponding else {
            voicePauseNote = String(localized: "Finishing the last answer — tap the face again in a moment.")
            return
        }
        // Same gate as enterVoiceMode: a tap inside the activation window (or
        // after a pause left the session in an unknown state) must not arm the
        // engine against a session that isn't record-capable yet. Re-activating
        // an active session is cheap (code-quality review, 2026-09-03).
        voiceActivationGeneration += 1
        let generation = voiceActivationGeneration
        Task { [weak self] in
            let active = await Self.activateVoiceAudioSession()
            guard let self, voiceLoop === controller else { return }
            armOrPark(controller, sessionActive: active, generation: generation)
        }
    }

    /// Arm the mic only on a record-capable session (#195). A failed
    /// activation used to be logged and then ignored: `begin()` armed the engine
    /// against a session that might not record, and the only safety net was the
    /// tap refusing a dead route downstream. Now the loop stays parked with a
    /// calm line, and tapping the face retries the activation.
    private func armOrPark(_ controller: VoiceLoopController, sessionActive: Bool, generation: Int) {
        // Two quick taps race two activations (#301): a result from a superseded
        // activation, or landing after the loop left idle, is ignored, so a late
        // failure can't caption a live mic.
        let isLatest = generation == voiceActivationGeneration
        switch VoiceActivationPolicy.outcome(sessionActive: sessionActive, loop: controller.state, isLatest: isLatest) {
        case .arm:
            // A losing tap's failure may have parked first; don't let its
            // note resurface at the next unrelated park.
            voicePauseNote = nil
            controller.begin()
        case .park:
            avatar.resetToIdle()
            voicePauseNote = String(localized: "Couldn't open the microphone — tap the face to try again.")
        case .ignore:
            Self.voiceLog.notice(
                "voice activation result ignored: active=\(sessionActive, privacy: .public) latest=\(isLatest, privacy: .public)"
            )
        }
    }

    // MARK: - Loop dependencies

    /// The spoken answer's seed (2026-11-20): the person's own language from this turn or their last readable one,
    /// English when unknown, so a German question's answer is German from its first short sentence.
    @MainActor func spokenSeed(for turn: String? = nil) -> String {
        let earlier = chat.messages.filter { $0.role == .user }.map(\.text)
        let current = turn ?? earlier.last ?? ""
        return ReplyLanguage.personLanguage(turn: current, earlierTurns: earlier) ?? SpokenLanguage.seed
    }

    /// The voice turn's room line (VoiceTurnPreparer), read by the responder's `voiceClauseProvider`.
    nonisolated static let voiceTurnClause = TurnClauseSlot()

    private func makeVoiceLoopDependencies() -> VoiceLoopController.Dependencies {
        // NameRepair toward the names in memory, and the room line the listen heard (read at stop).
        let turns = VoiceTurnPreparer()
        turns.learnNames(KnownNames.from(
            facts: ((try? memoryStore?.allMemories()) ?? []).map(\.text), userName: nil
        ))
        var lastHeard: SoundContext?
        // The polish pass (#852): the accurate re-run of the listen's audio at the endpoint, Apple's
        // analyzer only and OFF unless `-voicePolishPass YES`. Read when the listen stops, like the room.
        let polisher = VoicePolisher.apple(locale: SpeechLocalePolicy.forThisApp)
        var lastAudio: UtteranceAudio?
        // One voice turn into the chat. A turn superseded by barge-in finds the chat still
        // answering and its send returns at once: it must not touch the room line, and the
        // line only counts as said once a turn really carried it.
        let sendVoiceTurn: @MainActor (String) async -> Void = { [weak self] question in
            // This turn's audio, taken first so the look path's early return can't leave it for the next turn.
            let audio = lastAudio
            lastAudio = nil
            guard let self else { return }
            // #768: with the eye open (or on a spoken ask to look) the turn is a look. It carries the frame to
            // the on-device brain and nothing else, so it takes no room line and no name repair.
            if await voiceLook(question) { return }
            let heardQuestion = await polisher.polished(live: question, audio: audio)
            let prepared = turns.prepare(heardQuestion, heard: lastHeard)
            let token = chat.isResponding ? nil : Self.voiceTurnClause.set(prepared.soundClause)
            if token != nil { turns.delivered(prepared) }
            let lastBeforeSend = chat.messages.last?.id
            // Behind the lock the slot may still be on its way off Lil (the shed waits on a stopped GPU step):
            // a quick next question waits for it, so it never starts on the GPU.
            await voiceBehindLock.slotPointed()
            voiceBehindLock.turnSent()
            await chat.send(prepared.question)
            voiceBehindLock.turnEnded()
            if let token { Self.voiceTurnClause.clear(token) }
            surfaceLandedAnswerArtifact(after: lastBeforeSend)
        }
        return VoiceLoopController.Dependencies(
            startListening: { [weak self] in
                guard let self else {
                    throw VoiceTurnFailure(message: String(localized: "M1K3 is shutting down."))
                }
                // Voice-first owns its turn boundary: recognizer finality is a
                // segment boundary, not the end of the listen (FinalityPolicy).
                let upstream = try transcriber.startListening(finality: .keepsListening)
                lastHeard = nil // this listen's room, not the last one's
                lastAudio = nil
                avatar.setActivity(.listening)
                voiceBehindLock.listening()
                let firstListen = voiceFirstListenPending
                voiceFirstListenPending = false
                if let tick = VoiceModeEarcons.listenStart(isFirstListen: firstListen) {
                    soundEffects.play(tick) // the mic is open
                }
                // Forward the segments, and when a listen ends without a word
                // ask the transcriber whether that was silence or a failure.
                // Report BEFORE finishing so the loop cancels the pending listen
                // rather than counting it empty and re-arming into the same
                // wall (2026-09-03: the simulator's recogniser failed to
                // initialise every ~170ms and the screen said nothing).
                return AsyncStream { continuation in
                    let forwarder = Task { [weak self] in
                        var sawSegments = false
                        for await segment in upstream {
                            sawSegments = true
                            if !segment.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                                Task { @MainActor in self?.voiceBehindLock.heardSpeech() }
                            }
                            continuation.yield(segment)
                        }
                        if !sawSegments, !Task.isCancelled,
                           let failure = self?.transcriber.lastFailure
                        {
                            self?.voiceLoop?.listenFailed(failure)
                        }
                        continuation.finish()
                    }
                    continuation.onTermination = { _ in forwarder.cancel() }
                }
            },
            stopListening: { [weak self] in
                lastHeard = (self?.transcriber as? SoundContextProviding)?.soundContext
                self?.transcriber.stopListening()
                // After the stop, so the tap's last buffers are in; a second stop finds nothing and keeps this.
                if let audio = (self?.transcriber as? UtteranceAudioProviding)?.takeUtteranceAudio() {
                    lastAudio = audio
                }
            },
            runTurn: { [weak self] question in
                guard let self else {
                    return .failure(VoiceTurnFailure(message: String(localized: "M1K3 is shutting down.")))
                }
                avatar.setActivity(.thinking)
                soundEffects.play(.endpointHeard) // got it: one soft tick down
                if let reply = await handleVoicePageCommand(question) {
                    spokenAnswerLanguage.begin(seed: SpokenLanguage.interfaceLanguage()) // a catalog string
                    return .success(reply)
                }
                await sendVoiceTurn(question)
                guard let last = chat.messages.last, last.role == .assistant else {
                    return .failure(VoiceTurnFailure(message: String(localized: "No answer arrived.")))
                }
                if case let .failed(message) = last.status {
                    return .failure(VoiceTurnFailure(message: message))
                }
                guard !last.text.isEmpty else {
                    return .failure(VoiceTurnFailure(message: String(localized: "The model had nothing to say.")))
                }
                spokenAnswerLanguage.begin(seed: spokenSeed(for: question))
                spokenAnswerLanguage.observe(last.text)
                // The rating ask counts spoken wins — the phone's main signal.
                if !chat.isHoldingCrisis, ReviewPromptPolicy.isWin(answerFailed: false, interrupted: last.interrupted == true) {
                    reviewLedger.recordCompletedTurn()
                }
                return .success(last.text)
            },
            speak: { [weak self] answer in
                guard let self else { return }
                // Sanitize for speech (URLs → hosts, citation tokens dropped);
                // an answer that polishes to empty is spoken raw — the loop
                // waits on a speechDidEnd that "" would never deliver.
                let polished = SpeechTextPolish.polish(answer)
                let spoken = polished.isEmpty ? answer : polished
                speechHighlight.beginUtterance(text: spoken)
                // Narration and the refusal stay English; answer sentences take the answer's latched language.
                let language = SpokenLanguage.language(forChunk: answer, answerLanguage: spokenAnswerLanguage.current,
                                                       fixedEnglish: [PersonaLeakGuard.refusal])
                await speakAndWait(spoken, language: language)
            },
            stopSpeaking: { [weak self] in
                // A stop can run before the chunk's enqueue Task has — cancel
                // that too, or the chunk speaks AFTER "paused for the call"
                // (code-quality review, 2026-09-03).
                self?.pendingSpeak?.cancel()
                self?.pendingSpeak = nil
                await self?.speech.stop()
                // stop() before the utterance ever started yields no didCancel
                // on some OS builds — never leave the drainer parked on it.
                self?.resumePendingSpeech()
            },
            // Sentence-streamed speech: watch the assistant message WHILE
            // chat.send streams into it and fold complete sentences out
            // (StreamedAnswerFolder) — first audio at the first sentence, not
            // after the whole generation. Poll-based on purpose: ChatSession
            // already streams into the @Observable message; a 150ms cadence is
            // far below speech latency and needs no new seams. Same shape as the
            // Mac adapter, minus its Mac-only earned-moment counter.
            runTurnStreaming: { [weak self] question, onChunk in
                guard let self else {
                    return .failure(VoiceTurnFailure(message: String(localized: "M1K3 is shutting down.")))
                }
                avatar.setActivity(.thinking)
                soundEffects.play(.endpointHeard) // got it: one soft tick down
                // Begin before anything awaits, so a tail of the previous answer never reads a stale latch.
                spokenAnswerLanguage.begin(seed: spokenSeed(for: question)) // one language per answer, read off its first sentences
                // A spoken page command is the person's, never the model's: answer it here (#839). Its reply is a
                // catalog string, so it speaks the interface's language, not the speaker's: re-begin with that.
                if let reply = await handleVoicePageCommand(question) {
                    spokenAnswerLanguage.begin(seed: SpokenLanguage.interfaceLanguage())
                    onChunk(reply)
                    return .success(())
                }
                // The fold-forward guard (only prefix-extending updates — a
                // FOLLOWUPS/polish shrink must never re-speak the answer), and
                // the persona leak guard on the stream as it is spoken, as on the
                // Mac and in auto-speak: without it a leaked prompt was read
                // aloud before ChatSession swapped the text (2026-11-02).
                var folder = StreamedAnswerFolder(
                    stopMatcher: { SpokenAnswerEnd.start(in: $0, followUps: FollowUpSplit.trailerStart(in:)) },
                    leakGuard: Self.spokenLeakGuard
                )
                // Spoken tool transparency: each dispatch is announced once as
                // a short interstitial through the SAME onChunk lane, so it
                // inherits the serial speak queue and the turn-generation guard.
                var toolAnnouncer = ToolAnnouncementTracker()
                // Pin to THIS turn's assistant message by id — never read
                // `messages.last` (an out-of-band append would be spoken as the
                // answer). `send` appends [user, assistant] at the baseline.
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
                        announceTools(on: message)
                        foldForward(message.text)
                    }
                }
                await sendVoiceTurn(question)
                poller.cancel()
                guard let settled = pinnedMessage() else {
                    return .failure(VoiceTurnFailure(message: String(localized: "No answer arrived.")))
                }
                // A tool that fired inside the final poll window is persisted
                // but was never ticked — announce it BEFORE the answer tail and
                // BEFORE a failed-turn return, so the spoken record matches the
                // visual footer either way.
                announceTools(on: settled)
                if case let .failed(message) = settled.status {
                    return .failure(VoiceTurnFailure(message: message))
                }
                foldForward(settled.text)
                // The leak can complete and be swapped for the refusal on screen
                // between two polls: the folder never saw the leaking snapshot,
                // the swap is a non-prefix update it skips, and the turn would end
                // silent. Speak the refusal the screen shows, BEFORE the flush,
                // whose tail is from the pre-swap text (the Mac's fallback).
                if !folder.tripped, settled.text == PersonaLeakGuard.refusal {
                    onChunk(PersonaLeakGuard.refusal)
                    return .success(())
                }
                if let tail = folder.flush() {
                    spokenAnswerLanguage.observe(tail)
                    onChunk(tail)
                }
                guard folder.emittedAny else {
                    return .failure(VoiceTurnFailure(message: announcedAnyTool
                            ? String(localized: "I checked, but no answer came back.")
                            : String(localized: "The model had nothing to say.")))
                }
                // A refused turn is not a win to rate (the Mac's rule): the folder
                // tripped, spoke the refusal, and the leak never counts toward the ask.
                guard !folder.tripped else { return .success(()) }
                if !chat.isHoldingCrisis, ReviewPromptPolicy.isWin(answerFailed: false, interrupted: settled.interrupted == true) {
                    reviewLedger.recordCompletedTurn()
                }
                return .success(())
            }
        )
    }

    // MARK: - Serialized speak

    /// Queue ONE utterance and return when it ends. The provider fires
    /// onSpeakingEnded once per utterance (finish or cancel), which resumes
    /// this; exit/stop paths resume it explicitly as a belt.
    /// Speak and wait for the end (the callbacks are wired once at launch, so it works outside voice mode too:
    /// chat auto-speak uses it).
    /// `language` is the answer's spoken language (its latch's, one decision per answer); nil decides from this text.
    func speakAndWait(_ text: String, language: String? = nil) async {
        let spokenLanguage = language ?? SpokenLanguage.decide(text: text)
        await withCheckedContinuation { (continuation: CheckedContinuation<Void, Never>) in
            resumePendingSpeech() // never strand an earlier waiter
            pendingSpeechEnd = continuation
            pendingSpeak = Task { [weak self] in
                guard !Task.isCancelled else { return }
                await self?.speech.speak(SpokenVoice.utterance(text: text, language: spokenLanguage))
            }
        }
    }

    func resumePendingSpeech() {
        pendingSpeechEnd?.resume()
        pendingSpeechEnd = nil
    }

    // MARK: - Audio session (mobile-only ground)

    /// iOS/visionOS need an explicit record-capable session before AVAudioEngine
    /// can tap the mic. `.voiceChat` mode brings echo cancellation — M1K3 speaks
    /// out of the same device it listens on, and the loop's echoGrace alone
    /// can't unhear a speakerphone. Runs off the main actor (see file header).
    /// True when the session is active and record-capable; false after logging
    /// why not — the callers park instead of arming the mic (#195).
    private nonisolated static func activateVoiceAudioSession() async -> Bool {
        await Task.detached(priority: .userInitiated) {
            let session = AVAudioSession.sharedInstance()
            do {
                #if os(iOS)
                    try session.setCategory(
                        .playAndRecord, mode: .voiceChat,
                        options: [.defaultToSpeaker, .duckOthers]
                    )
                #else
                    try session.setCategory(.playAndRecord, mode: .voiceChat, options: [.duckOthers])
                #endif
                try session.setActive(true)
                return true
            } catch {
                voiceLog.error(
                    "voice audio session activation failed: \(error.localizedDescription, privacy: .public)"
                )
                return false
            }
        }.value
    }

    /// Every release of the speech session goes through here (voice mode's exit, a readout's end, an auto-spoken
    /// answer's end), so ducked music comes back up.
    nonisolated static func deactivateVoiceAudioSession() async {
        await Task.detached(priority: .utility) {
            do {
                try AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
            } catch {
                // Non-fatal: iOS deactivation routinely errors while audio IO drains.
                voiceLog.notice(
                    "voice audio session deactivation: \(error.localizedDescription, privacy: .public)"
                )
            }
        }.value
    }

    // MARK: - Interruptions (AudioInterruptionPolicy's app-side half)

    private func installAudioSessionObservers() {
        removeAudioSessionObservers()
        let center = NotificationCenter.default
        let session = AVAudioSession.sharedInstance()
        let handle: @Sendable (AudioInterruptionPolicy.Event, String) -> Void = { [weak self] event, note in
            Task { @MainActor [weak self] in
                self?.applyAudioSessionEvent(event, note: note)
            }
        }
        audioSessionObservers = [
            center.addObserver(
                forName: AVAudioSession.interruptionNotification, object: session, queue: .main
            ) { notification in
                guard let event = Self.interruptionEvent(from: notification.userInfo) else { return }
                handle(event, String(localized: "Paused for the call — tap the face to carry on."))
            },
            center.addObserver(
                forName: AVAudioSession.routeChangeNotification, object: session, queue: .main
            ) { notification in
                handle(
                    Self.routeChangeEvent(from: notification.userInfo),
                    String(localized: "Paused — headphones came out. Tap the face to carry on.")
                )
            },
            center.addObserver(
                forName: AVAudioSession.mediaServicesWereResetNotification, object: session, queue: .main
            ) { _ in
                handle(.mediaServicesReset, "")
            },
        ]
    }

    private func removeAudioSessionObservers() {
        for observer in audioSessionObservers {
            NotificationCenter.default.removeObserver(observer)
        }
        audioSessionObservers.removeAll()
    }

    private func applyAudioSessionEvent(_ event: AudioInterruptionPolicy.Event, note: String) {
        guard let voiceLoop else { return }
        if case let .interruptionEnded(shouldResume) = event {
            voiceBehindLockInterruptionEnded(shouldResume: shouldResume)
        }
        switch AudioInterruptionPolicy.action(for: event, in: voiceLoop.state) {
        case .none:
            break
        case .pause:
            Self.voiceLog.notice("voice mode paused: \(String(describing: event), privacy: .public)")
            voiceLoop.pause()
            avatar.resetToIdle()
            // As defensive as exit: a stop before the utterance started yields
            // no didCancel on some OS builds, so onSpeakingEnded's clear() may
            // never run — and the stale sentence would be "retired" as a bubble
            // when the next real utterance begins (review, 2026-09-03).
            speechHighlight.clear()
            voicePauseNote = note
        case .exit:
            Self.voiceLog.notice("voice mode exited: media services reset")
            exitVoiceMode()
        }
    }

    private nonisolated static func interruptionEvent(
        from userInfo: [AnyHashable: Any]?
    ) -> AudioInterruptionPolicy.Event? {
        guard let raw = userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt,
              let type = AVAudioSession.InterruptionType(rawValue: raw)
        else { return nil }
        switch type {
        case .began:
            return .interruptionBegan
        case .ended:
            let optionsRaw = userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt ?? 0
            let options = AVAudioSession.InterruptionOptions(rawValue: optionsRaw)
            return .interruptionEnded(shouldResume: options.contains(.shouldResume))
        @unknown default:
            return nil
        }
    }

    private nonisolated static func routeChangeEvent(
        from userInfo: [AnyHashable: Any]?
    ) -> AudioInterruptionPolicy.Event {
        let raw = userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt ?? 0
        switch AVAudioSession.RouteChangeReason(rawValue: raw) {
        case .oldDeviceUnavailable: return .routeChanged(reason: .oldDeviceUnavailable)
        case .newDeviceAvailable: return .routeChanged(reason: .newDeviceAvailable)
        default: return .routeChanged(reason: .other)
        }
    }
}
