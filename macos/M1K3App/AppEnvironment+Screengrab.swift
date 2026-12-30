//
//  AppEnvironment+Screengrab.swift
//  M1K3App
//
//  The Mac half of the App Store screengrab harness (M1K3Screengrab): seed the
//  demo persona into the isolated store root, and answer the per-plate launch
//  beats ContentView fires once the brain is ready (voice mode, the spoken
//  hero answer). Every entry point is a no-op unless
//  M1K3_SCREENGRAB=1 is in the launch environment.
//
//  Signed: Kev + claude-fable-5.1, 2026-09-07, Confidence 0.8 (seed pinned in
//  M1K3ScreengrabTests; the launch beats are verify-by-launch through the
//  M1K3ScreengrabUITests suite), Prior: Unknown
//  Review: Kev + claude-opus-5.5, 2026-11-25 — the ask-documents beat on the Mac (iOS's since 10-23):
//  Mac frame 05 shows a real grounded answer, not an empty Documents list. TDD_SKIP: launch beat,
//  verified by capture. Confidence 0.75.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — home-answer asks nothing on the Mac: it is the serving side. Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-30 — the Mac honours `seedsPersona` as the phone does: an answer plate starts with
//  nothing kept, so the demo notes can't turn up in an answer that isn't about them. Confidence 0.8.
//

import Foundation
import M1K3Calls
import M1K3Chat
import M1K3LogCore
import M1K3Screengrab
import M1K3Voice
import os

/// The harness's key store: in-memory, process-lifetime. The Keychain items the
/// live app owns (call key, script approvals, Brain at Home keys) are ACL'd to its
/// signing identity, so a test build reading them gets a password prompt IN the
/// frame — and none of them is a plate. `@unchecked Sendable`: every mutable
/// member is read and written under `lock`.
final class ScreengrabKeyStore: KeyStore, @unchecked Sendable {
    private let lock = NSLock()
    private var items: [String: Data] = [:]

    func data(forAccount account: String) throws -> Data? {
        lock.withLock { items[account] }
    }

    func setData(_ data: Data, forAccount account: String) throws {
        lock.withLock { items[account] = data }
    }

    func removeData(forAccount account: String) throws {
        _ = lock.withLock { items.removeValue(forKey: account) }
    }
}

extension AppEnvironment {
    private nonisolated static let screengrabLog = M1K3Log.logger(.screengrab)
    private nonisolated static let screengrabKeys = ScreengrabKeyStore()

    /// The Keychain for every ordinary launch; the in-memory store under the harness.
    nonisolated static func makeKeyStore(protection: KeychainKeyStore.Protection = .afterFirstUnlock) -> any KeyStore {
        ScreengrabHarness.current.isActive ? screengrabKeys : KeychainKeyStore(protection: protection)
    }

    /// The voice plates' recogniser: an open mic, no TCC, the hero question as a
    /// live partial on the listening plate. Nil (real recognisers) otherwise.
    nonisolated static func screengrabTranscriber() -> (any TranscriptionProvider)? {
        let harness = ScreengrabHarness.current
        guard harness.isActive, harness.entersVoiceMode else { return nil }
        return OpenMicTranscriber(partial: harness.livePartial, submits: harness.submitsHeroQuestion)
    }

    /// Synchronous, from init, BEFORE `ChatSession` reads the most recent row.
    static func seedScreengrabHistory(into history: (any ChatHistoryPersisting)?, root: URL) {
        guard ScreengrabHarness.current.isActive, ScreengrabHarness.current.seedsPersona, let history else { return }
        do {
            try DemoSeeder.seedHistory(into: history, root: root)
        } catch {
            screengrabLog.error("history seed failed: \(error.localizedDescription, privacy: .public)")
        }
    }

    /// Memories + documents ride the embedder, so they land as a launch task;
    /// the Documents/Memories plates wait on their rows appearing.
    func seedScreengrabKnowledgeIfActive(root: URL) {
        guard ScreengrabHarness.current.isActive, ScreengrabHarness.current.seedsPersona else { return }
        // DETACHED: a plain Task here inherits the main actor, and the MLX
        // embedder's first embed (model load) would then block the main thread
        // for tens of seconds — long enough for XCTest's launch to give up on
        // the app ever coming foreground.
        let memory = memoryStore, ingester = ingester, embedder = embedder
        Task.detached(priority: .utility) { [weak self] in
            do {
                try await DemoSeeder.seedKnowledge(memory: memory, ingester: ingester, embedder: embedder, root: root)
                await self?.refreshCounts()
                Self.screengrabLog.notice("demo persona seeded under \(root.lastPathComponent, privacy: .public)")
            } catch {
                Self.screengrabLog.error("knowledge seed failed: \(error.localizedDescription, privacy: .public)")
            }
        }
    }

    /// The plate's launch beat, fired by ContentView once `isReady` flips.
    func performScreengrabBeat() async {
        let harness = ScreengrabHarness.current
        guard harness.isActive else { return }
        if harness.entersVoiceMode {
            // The speaking plate needs no beat of its own: the open mic submits
            // the hero question and the loop speaks the answer (karaoke and all).
            enterVoiceMode()
        } else if harness.plate != .homeAnswer, let question = harness.chatQuestion {
            // home-answer is the PHONE's question: this Mac only serves it (BrainServeController).
            await askScreengrabQuestion(question)
        }
        // brain-at-home: the suite opens Settings ▸ M1K3 ▸ Brain at Home, whose
        // section starts the pairing ceremony itself — no beat needed here.
    }

    /// The ask-documents plate (Mac frame 05, as on iOS): wait for the seeded documents to reach the
    /// corpus (the seed is a detached launch task, so a turn sent at ready retrieves nothing), then
    /// type the question into a NEW chat, so the frame is a real grounded answer and its source.
    private func askScreengrabQuestion(_ question: String) async {
        let seeded = ScreengrabHarness.current.seedsPersona ? DemoPersona.documents.count : 0
        func indexed() -> Bool {
            ((try? store.itemCount()) ?? 0) >= seeded
        }
        var waited = 0
        while !indexed(), waited < 180 {
            try? await Task.sleep(for: .seconds(1))
            waited += 1
        }
        if !indexed() { Self.screengrabLog.error("ask-documents: the seed never landed; asking anyway") }
        chat.startNewConversation()
        await send(question)
    }
}
