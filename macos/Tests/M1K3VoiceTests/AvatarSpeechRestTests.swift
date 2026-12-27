//
//  AvatarSpeechRestTests.swift
//  M1K3VoiceTests
//
//  Signed: Kev + claude-opus-5-6, 2026-12-27, Confidence 0.9, Prior: none (new file)
//

@testable import M1K3Voice
import Testing

struct AvatarSpeechRestTests {
    @Test("the avatar rests when an utterance ends, unless it was one sentence of an answer still being read")
    func utteranceEnd() {
        #expect(AvatarSpeechRest.whenUtteranceEnds(answerStillSpoken: false))
        #expect(!AvatarSpeechRest.whenUtteranceEnds(answerStillSpoken: true))
    }

    @Test("a finished answer lets go only of a speaking look nobody else owns")
    func answerEnd() {
        for speakingLook in [false, true] {
            for voiceBusy in [false, true] {
                for voiceMode in [false, true] {
                    for next in [false, true] {
                        let rests = AvatarSpeechRest.whenAnswerEnds(
                            looksSpeaking: speakingLook, voiceBusy: voiceBusy, voiceModeActive: voiceMode,
                            answerStillSpoken: next
                        )
                        #expect(rests == (speakingLook && !voiceBusy && !voiceMode && !next))
                    }
                }
            }
        }
    }
}
