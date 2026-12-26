//
//  AnswerAudioSessionPolicyTests.swift
//  M1K3VoiceTests
//
//  Who lets go of the phone's ducking speech session, as truth tables. The iPhone shell (AppCore+Voice's
//  onSpeakingEnded and AppCore+AutoSpeak's session end) asks these; IOSAutoSpeakWiringScanTests pins that it does.
//  How the music sounds coming back is verify-by-ear on the phone.
//
//  Signed: Kev + claude-opus-5.5, 2026-10-15, Confidence 0.85 (pure rules; the review of the merged branch found the
//  races they close by reading the shell). Prior: none (new file).
//

import M1K3Voice
import Testing

struct AnswerAudioSessionPolicyTests {
    @Test("an utterance's end releases the session, unless voice mode, an auto-spoken answer or the next readout has it")
    func utteranceEnd() {
        for voice in [false, true] {
            for holds in [false, true] {
                for waiting in [false, true] {
                    let release = AnswerAudioSessionPolicy.releaseWhenUtteranceEnds(
                        voiceModeActive: voice, answerHoldsSession: holds, readoutWaiting: waiting
                    )
                    // Only one row releases, so the music comes back: a readout or the sample simply ending. Voice
                    // mode's session carries the mic, an auto-spoken answer has more sentences, and a tap on
                    // another answer's speaker has asked for the session next.
                    let row: Comment = "voice \(voice) holds \(holds) waiting \(waiting)"
                    #expect(release == (!voice && !holds && !waiting), row)
                }
            }
        }
    }

    @Test("an answer's end releases only when it is current, took the session, and nothing else has claimed it")
    func answerEnd() {
        for isCurrent in [false, true] {
            for holds in [false, true] {
                for voice in [false, true] {
                    for waiting in [false, true] {
                        let release = AnswerAudioSessionPolicy.releaseWhenAnswerEnds(
                            isCurrent: isCurrent, holdsSession: holds, voiceModeActive: voice, readoutWaiting: waiting
                        )
                        // Only one row releases: a superseded answer's late end belongs to its successor, an answer
                        // that never spoke holds nothing, and voice mode or the next readout keeps the session.
                        let row: Comment = "current \(isCurrent) holds \(holds) voice \(voice) waiting \(waiting)"
                        #expect(release == (isCurrent && holds && !voice && !waiting), row)
                    }
                }
            }
        }
    }
}
