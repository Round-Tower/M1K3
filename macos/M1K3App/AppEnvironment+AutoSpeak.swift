//
//  AppEnvironment+AutoSpeak.swift
//  M1K3
//
//  Chat auto-speak (Kev, 2026-08-13): with the toggle on, M1K3 speaks its
//  answers IN THE CHAT SURFACE, sentence-by-sentence as they stream, while the
//  karaoke band above the input bar follows the spoken words — reading and
//  listening at the same time, without entering voice mode.
//
//  The session is the voice adapter's sentence-streaming shape (poll the
//  @Observable message, fold forward, speak serially) with the fold-forward
//  guard now shared via StreamedAnswerFolder rather than duplicated. Speaking
//  goes through `speak(_:)`, which polishes for speech (markdown flattened —
//  the #93 lesson) and feeds SpeechHighlight, so the karaoke band works with
//  zero new plumbing.
//
//  Lifecycle rules:
//  • One session at a time — a new send supersedes the old (stop + cancel):
//    typing IS the barge-in.
//  • Never during voice-first mode (the loop owns speech) — checked at start
//    AND each poll tick, so entering the mode mid-answer goes quiet too.
//  • The toggle is live: flipping it off mid-answer stops the voice on the
//    next tick (the UI also stops current speech directly, for immediacy).
//  • A failed turn speaks nothing further — the error earcon carries it.
//
//  Signed: Kev + claude-fable-5, 2026-08-13, Confidence 0.8 (glue over
//  test-pinned folder/polish/highlight seams; the felt beat — does hearing
//  every answer delight or grate — is Kev's ⌘R to settle). Prior: Unknown.
//  Review: Kev + claude-fable-5.1, 2026-09-30 — the folder carries `spokenLeakGuard` (see
//  AppEnvironment+VoiceMode): a leaked prompt is refused live, not after it was spoken. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-15 (iPhone auto-speak review fold) — each streamed sentence goes through
//  `SpeechTextPolish.spokenSentence`: a Sources trailer arrives as its own sentence, polishes to nothing, and
//  `speak(_:)`'s whole-answer fallback then read its raw URLs aloud. Now it is skipped. Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-10-25 — speech stops at SpokenAnswerEnd: the follow-ups trailer OR a sources
//  header, whichever is first (voice read "Web sources:" URLs aloud line by line, Kev). Confidence 0.8.
//  Review: claude-opus-5-5, 2026-11-20 — a non-English answer is spoken by the best installed on-device voice, not Kokoro's English G2P: the language is decided once per answer (SpokenAnswerLanguage) and rides the utterance. English is byte-identical. Confidence 0.7; verify-by-launch owed.
//  Review: claude-opus-5-6, 2026-12-27 — the session names the answer it speaks (`autoSpokenMessage`), so that answer's
//  speaker button is Stop, and it lasts until the built-in voice's queue is done. Confidence 0.75.
//  Review: Kev + claude-opus-5-6, 2026-12-27 — the avatar keeps its speaking look across an answer's sentences and rests at the answer's end
//  (`restAfterAnswer`): it flashed Christmas red at every full stop on Kev's Mac. Confidence 0.85.

import Foundation
import M1K3Chat
import M1K3Inference
import M1K3Voice

extension AppEnvironment {
    /// Whether a send should start an auto-speak session right now.
    var autoSpeakWouldServe: Bool {
        VoiceModeDefaults.autoSpeakEnabled && !VoiceModeDefaults.isActive
    }

    /// Begin speaking the answer to the send that is about to stream. Call
    /// BEFORE `chat.send` so the baseline pins this turn's assistant message
    /// (the same never-read-`messages.last` rule as the voice adapter —
    /// a delegate_deep delivery must not be spoken as this answer).
    func beginAutoSpeakSession() {
        guard autoSpeakWouldServe else { return }
        // A send while a turn is already streaming NO-OPS in ChatSession
        // (`guard !isResponding`), so starting a session here would cancel the
        // in-flight answer's speech and pin a baseline no message will ever
        // cross — leave the live session alone instead (review catch, PR #124;
        // reachable via dictation, whose mic button doesn't disable mid-turn).
        guard !chat.isResponding else { return }
        let superseding = autoSpeakTask != nil || readout.message != nil
        cancelAutoSpeak()
        let baselineCount = chat.messages.count
        autoSpeakTask = Task { @MainActor [weak self] in
            // Clear the handle on NATURAL completion so the next session
            // doesn't mistake a finished task for a live one and fire a
            // needless stopSpeaking (round-2 review nit). Cancellation-guarded:
            // a superseded task was cancelled first, and by then the handle is
            // nil or already the successor's — never clobber that.
            defer {
                if let self, !Task.isCancelled {
                    self.autoSpeakTask = nil
                    self.autoSpokenMessage = nil
                    self.restAfterAnswer()
                }
            }
            // Typing is the barge-in: silence a superseded session's in-flight
            // utterance BEFORE this one speaks, sequenced inside this task so
            // the stop can't race past and kill the new answer's first line.
            if superseding, !Task.isCancelled { await self?.stopSpeaking() }
            var folder = StreamedAnswerFolder(
                stopMatcher: { SpokenAnswerEnd.start(in: $0, followUps: FollowUpSplit.trailerStart(in:)) },
                leakGuard: Self.spokenLeakGuard
            )
            var pinnedID: UUID?
            let answerLanguage = SpokenAnswerLanguage() // one spoken language per answer, never per sentence
            answerLanguage.begin(seed: self?.spokenSeed() ?? SpokenLanguage.seed) // the person's language
            // Poll ticks before the first assistant message appears; ~10s at
            // 150ms. Generous — a message normally appears within one tick.
            let firstMessageTickBudget = 66
            var ticks = 0

            /// Nested funcs in a @MainActor closure are NONISOLATED by default
            /// (Swift 6) — the annotation is load-bearing, not decoration.
            @MainActor func pinnedMessage() -> ChatMessage? {
                guard let self else { return nil }
                if let pinnedID { return self.chat.messages.first { $0.id == pinnedID } }
                guard self.chat.messages.count > baselineCount else { return nil }
                let candidate = self.chat.messages[baselineCount...].first { $0.role == .assistant }
                pinnedID = candidate?.id
                return candidate
            }

            while !Task.isCancelled {
                guard let self, self.autoSpeakWouldServe else { return }
                let message = pinnedMessage()
                if let message {
                    if self.autoSpokenMessage != message.id { self.autoSpokenMessage = message.id }
                    // Speaking inside the poll loop IS the serial drain: the
                    // next fold happens after this sentence finishes, and the
                    // cumulative ingest picks up everything streamed meanwhile.
                    for sentence in folder.ingest(message.text) {
                        guard !Task.isCancelled else { return }
                        // A Sources trailer streams in as a sentence of its own and polishes to
                        // nothing; `speak(_:)` would fall back to its raw URLs.
                        guard let spoken = SpeechTextPolish.spokenSentence(sentence) else { continue }
                        answerLanguage.observe(spoken)
                        await self.speak(spoken, language: answerLanguage.current)
                    }
                    switch message.status {
                    case .failed:
                        return // the error earcon carries it; speak nothing more
                    case .complete:
                        // The loop above already ingested the settled text —
                        // only the unterminated tail remains.
                        // Leak swapped for the refusal between two polls (see the
                        // voice loop's twin): say what the screen says, and not
                        // the pre-swap tail.
                        if !folder.tripped, message.text == PersonaLeakGuard.refusal {
                            if !Task.isCancelled { await self.speak(PersonaLeakGuard.refusal, language: "en") }
                            await self.builtInVoiceFinished()
                            return
                        }
                        if !Task.isCancelled, let spoken = folder.flush().flatMap(SpeechTextPolish.spokenSentence) {
                            answerLanguage.observe(spoken)
                            await self.speak(spoken, language: answerLanguage.current)
                        }
                        await self.builtInVoiceFinished()
                        return
                    default:
                        break // still streaming
                    }
                } else if ticks > firstMessageTickBudget {
                    // No assistant message ever crossed the baseline — a send
                    // that silently no-opped somewhere this file can't see.
                    // Give up rather than spin every 150ms indefinitely.
                    return
                }
                ticks += 1
                try? await Task.sleep(for: .milliseconds(150))
            }
        }
    }

    /// Stop the session and any speech it started. Safe to call when idle.
    func cancelAutoSpeak() {
        autoSpeakTask?.cancel()
        autoSpeakTask = nil
        autoSpokenMessage = nil
        restAfterAnswer()
    }

    /// The avatar held its speaking look between the answer's sentences; with the answer over, nothing else ends it.
    private func restAfterAnswer() {
        guard avatar.state.activity == .speaking else { return }
        Task { @MainActor [weak self] in
            guard let self else { return }
            let busy = await speech.isSpeaking()
            if AvatarSpeechRest.whenAnswerEnds(
                looksSpeaking: avatar.state.activity == .speaking, voiceBusy: busy,
                voiceModeActive: voiceLoop != nil, answerStillSpoken: autoSpokenMessage != nil
            ) { avatar.resetToIdle() }
        }
    }

    /// The built-in voice queues its sentences and returns at once, so the answer is still being read when the last
    /// one is handed over: Stop stays up, and a new send still hushes it. A visitor's line after it is not the answer.
    private func builtInVoiceFinished() async {
        while !Task.isCancelled, speechHighlight.narrator == .m1k3, await speech.isSpeaking() {
            try? await Task.sleep(for: .milliseconds(150))
        }
    }
}
