//
//  RealVoiceOfferTests.swift
//  M1K3VoiceTests
//
//  M1K3 Voice offered where it matters: the first time someone opens voice mode in the built-in voice.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-02, Confidence 0.85. Prior: none (new file).
//

import M1K3Voice
import Testing

struct RealVoiceOfferTests {
    @Test("offered once, in the built-in voice, where M1K3 Voice can run, and only from a quiet voice state")
    func whenToOffer() {
        #expect(RealVoiceOffer.shouldOffer(selected: .builtin, neuralAvailable: true, alreadyOffered: false, voiceLoadIdle: true))
        #expect(!RealVoiceOffer.shouldOffer(selected: .m1k3Voice, neuralAvailable: true, alreadyOffered: false, voiceLoadIdle: true))
        #expect(!RealVoiceOffer.shouldOffer(selected: .builtin, neuralAvailable: false, alreadyOffered: false, voiceLoadIdle: true))
        #expect(!RealVoiceOffer.shouldOffer(selected: .builtin, neuralAvailable: true, alreadyOffered: true, voiceLoadIdle: true))
        // Review: a download under way, or a stale failure from Settings, would have shown in the card instead of
        // the offer, and spent the one chance.
        #expect(!RealVoiceOffer.shouldOffer(selected: .builtin, neuralAvailable: true, alreadyOffered: false, voiceLoadIdle: false))
    }

    @Test("the offer quotes the size the download really is")
    func quotesTheRealSize() throws {
        let megabytes = try #require(VoiceTier.m1k3Voice.approxDownloadMB)
        #expect(RealVoiceOffer.detail.contains("\(megabytes) MB"))
    }
}
