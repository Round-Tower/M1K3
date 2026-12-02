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
    @Test("offered once, in the built-in voice, where M1K3 Voice can run, and not while it is already coming")
    func whenToOffer() {
        #expect(RealVoiceOffer.shouldOffer(selected: .builtin, neuralAvailable: true, alreadyOffered: false, preparing: false))
        #expect(!RealVoiceOffer.shouldOffer(selected: .m1k3Voice, neuralAvailable: true, alreadyOffered: false, preparing: false))
        #expect(!RealVoiceOffer.shouldOffer(selected: .builtin, neuralAvailable: false, alreadyOffered: false, preparing: false))
        #expect(!RealVoiceOffer.shouldOffer(selected: .builtin, neuralAvailable: true, alreadyOffered: true, preparing: false))
        #expect(!RealVoiceOffer.shouldOffer(selected: .builtin, neuralAvailable: true, alreadyOffered: false, preparing: true))
    }

    @Test("the offer quotes the size the download really is")
    func quotesTheRealSize() throws {
        let megabytes = try #require(VoiceTier.m1k3Voice.approxDownloadMB)
        #expect(RealVoiceOffer.detail.contains("\(megabytes) MB"))
    }
}
