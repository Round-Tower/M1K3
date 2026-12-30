//
//  BrainRestoreConsentTests.swift
//  M1K3InferenceTests
//
//  #237: the launch restore may EASE a persisted Mini to pocket on a device where
//  Apple Intelligence is blocked — and the warm that followed pulled 630 MB with
//  nobody tapping anything. The tap IS the download consent everywhere else
//  (VoiceTierRestore, the brain cards), so the restore must obey the same rule:
//  warm what the user chose or what is already on disk; an eased pick that would
//  download waits for a tap.
//
//  Signed: Kev + claude-fable-5.1, 2026-09-06, Confidence 0.9 (pure table; Kev's
//  ruling "prompt once"). Prior: none (new file).
//  Review: Kev + claude-sonnet-5-6, 2026-12-30 — the restore also records a pick where none was stored (`recording`).
//

import Foundation
@testable import M1K3Inference
import Testing

struct BrainRestoreConsentTests {
    @Test("eased Mini → pocket with no weights on disk asks first, and keeps Mini meanwhile")
    func easedOntoMissingPocketAsks() {
        let outcome = BrainRestoreConsent.resolve(persisted: .mini, eased: .pocket, staged: { _ in false })
        #expect(outcome == .askFirst(.pocket, keep: .mini))
    }

    @Test("eased Mini → pocket with the weights already staged warms — no download, no question")
    func easedOntoStagedPocketWarms() {
        let outcome = BrainRestoreConsent.resolve(persisted: .mini, eased: .pocket, staged: { $0 == .pocket })
        #expect(outcome == .warm(.pocket))
    }

    @Test("the user's own pick warms even when it must download — that tap was the consent")
    func ownPickWarms() {
        #expect(BrainRestoreConsent.resolve(persisted: .pocket, eased: .pocket, staged: { _ in false }) == .warm(.pocket))
        #expect(BrainRestoreConsent.resolve(persisted: .lil, eased: .lil, staged: { _ in false }) == .warm(.lil))
    }

    @Test("easing back to Mini (Apple Intelligence returned) never asks — Mini has nothing to download")
    func easedBackToMiniWarms() {
        #expect(BrainRestoreConsent.resolve(persisted: .pocket, eased: .mini, staged: { _ in false }) == .warm(.mini))
    }

    @Test("a fresh install (nothing persisted) eased onto pocket asks, keeping the Mini default")
    func freshInstallAsks() {
        #expect(BrainRestoreConsent.resolve(persisted: nil, eased: .pocket, staged: { _ in false }) == .askFirst(.pocket, keep: .mini))
    }

    @Test("a memory-floor ease onto Mini is a warm, whatever was persisted")
    func floorEaseWarms() {
        #expect(BrainRestoreConsent.resolve(persisted: .lil, eased: .mini, staged: { _ in false }) == .warm(.mini))
    }

    /// The responder's per-turn closures read the KEY, not the live brain. A first run that picks Mini is a no-op
    /// pick on the phone (Mini is already selected), so a launch that found nothing stored has to write it: without
    /// it `OpeningReply`, Mini's crisis gate and the brain-sized budgets all saw no brain (2026-12-30).
    @Test("a restore that found no stored pick records the brain it landed on")
    func nothingStoredIsRecorded() {
        #expect(BrainRestoreConsent.recording(stored: nil, restored: .mini) == "mini")
    }

    @Test("a restore that eased the pick records the eased one")
    func easedPickIsRecorded() {
        #expect(BrainRestoreConsent.recording(stored: "lil", restored: .mini) == "mini")
    }

    @Test("a restore that kept the stored pick writes nothing")
    func keptPickWritesNothing() {
        #expect(BrainRestoreConsent.recording(stored: "lil", restored: .lil) == nil)
    }

    @Test(
        "both shells' restore goes through the rule",
        arguments: ["M1K3iOSApp/AppCore.swift", "M1K3App/AppEnvironment.swift"]
    )
    func shellsRecordThroughTheRule(shell: String) throws {
        var root = URL(filePath: #filePath).deletingLastPathComponent()
        while !FileManager.default.fileExists(atPath: root.appending(path: "Package.swift").path) {
            root = root.deletingLastPathComponent()
            try #require(root.path != "/", "no Package.swift above the test")
        }
        let source = try String(contentsOf: root.appending(path: shell), encoding: .utf8)
        #expect(source.contains("BrainRestoreConsent.recording(stored: storedBrainRaw"))
    }
}
