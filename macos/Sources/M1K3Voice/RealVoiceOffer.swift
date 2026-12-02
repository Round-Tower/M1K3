//
//  RealVoiceOffer.swift
//  M1K3Voice
//
//  The first time someone opens voice mode in the built-in voice, M1K3 offers its own (Kev, 2026-12-02: "should we
//  enable voice … for a better first experience?"). Asked in context rather than as an onboarding step: voice mode is
//  the moment the voice matters, and onboarding stays two steps. Offered once; Settings ▸ Voice keeps the choice after.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-02, Confidence 0.8 (the rule is tested; the card is verify-in-the-hand).
//  Prior: none (new file).
//

import Foundation

public enum RealVoiceOffer {
    /// Set once the offer has been shown, whatever the answer.
    public static let shownKey = "voice.realVoiceOffer.shown"

    /// `voiceLoadIdle`: the voice download is idle, so the card opens on the offer, not on a download under way or a
    /// stale failure from Settings (which would spend the one chance on the wrong card).
    public static func shouldOffer(selected: VoiceTier, neuralAvailable: Bool, alreadyOffered: Bool, voiceLoadIdle: Bool) -> Bool {
        selected == .builtin && neuralAvailable && !alreadyOffered && voiceLoadIdle
    }

    public static var title: String {
        String(localized: "Want to hear my real voice?", bundle: .module,
               comment: "M1K3 offering its neural voice the first time voice mode opens. M1K3 speaks in the first person.")
    }

    public static var detail: String {
        let megabytes = VoiceTier.m1k3Voice.approxDownloadMB ?? 0
        return String(localized: "One \(megabytes) MB download, then it works offline.", bundle: .module,
                      comment: "Under the real-voice offer. %lld is the download size in decimal megabytes.")
    }
}
