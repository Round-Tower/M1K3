//
//  AvatarSpeechRest.swift
//  M1K3Voice
//
//  When the avatar stops looking like it is talking. An auto-spoken answer is one utterance per sentence, with a
//  second or so of synthesis between them. Resting at each utterance's end put the avatar down and up again at every
//  full stop: with the Christmas look, candy red to tinsel gold and back, and Survey to Walk with it (Kev's Mac,
//  2026-12-27). The answer owns the look instead: it rests once, when the answer does.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-27, Confidence 0.85 (pure rules, tabled in AvatarSpeechRestTests; the look is
//  a try by eye). Prior: none (new file).
//

public enum AvatarSpeechRest {
    /// One utterance ended. `answerStillSpoken`: it was a sentence of an auto-spoken answer that hasn't finished.
    public static func whenUtteranceEnds(answerStillSpoken: Bool) -> Bool {
        !answerStillSpoken
    }

    /// An auto-spoken answer finished, failed or was cancelled. A sentence still sounding rests it at its own end,
    /// voice mode owns its next state, and a newer answer owns the look from here.
    public static func whenAnswerEnds(
        looksSpeaking: Bool, voiceBusy: Bool, voiceModeActive: Bool, answerStillSpoken: Bool
    ) -> Bool {
        looksSpeaking && !voiceBusy && !voiceModeActive && !answerStillSpoken
    }
}
