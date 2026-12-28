//
//  AppCore+Screengrab.swift
//  M1K3iOS / M1K3visionOS
//
//  The mobile half of the App Store screengrab harness (M1K3Screengrab) — the
//  mirror of AppEnvironment+Screengrab on the Mac: seed the demo persona into
//  the isolated store root, hand the voice plates the open mic, and fire the
//  plate's launch beat (voice mode) once the brain is ready. Every entry point
//  is a no-op unless M1K3_SCREENGRAB=1 is in the launch environment.
//
//  Signed: Kev + claude-fable-5.1, 2026-09-07, Confidence 0.8 (seed pinned in
//  M1K3ScreengrabTests; the beat is verify-by-launch through the
//  M1K3iOSScreengrabUITests suite on a device), Prior: Unknown
//  Review: Kev + claude-fable-5.1, 2026-09-09 — the open mic comes to the phone (`screengrabTranscriber`, the Mac's seam): the
//  speaking plate is a REAL turn through the loop — a direct `speak` never reached `.speaking`, so the phone's
//  first run shot "Listening…" for it. Confidence now 0.8.
//  Review: Kev + claude-opus-5.5, 2026-10-23 — the ask-documents beat: once the seed is indexed, a new chat and a
//  typed question (frame 05). Verify-by-capture on the Simulator. Confidence 0.8.
//  Review: Kev + claude-fable-5.2, 2026-11-11 — the `look` plate (Kev: "we might need to add a screenshot of the
//  vision too"): a real look at a still the capture run names, in chat. Run by hand on an iPhone 17 Pro Max
//  simulator through tools/screengrab/capture-look.sh. Confidence 0.7.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — the 2.0 answer plates: the ask-pdf plate imports the run's PDF through `ingest(url:)`
//  before it asks; the home-answer plate (Debug builds only) adopts the run's throwaway pairing link and fronts that
//  Mac. Verify-by-capture on the Simulator. Confidence 0.8.

import Foundation
import M1K3BrainLink
import M1K3Chat
import M1K3LogCore
import M1K3Screengrab
import M1K3Voice
import os

/// The harness's Brain at Home key store: in-memory, process-lifetime, so a
/// capture never reads the device's real PSK. `@unchecked Sendable`: every
/// mutable member is read and written under `lock`.
final class ScreengrabBrainKeyStore: BrainKeyStoring, @unchecked Sendable {
    private let lock = NSLock()
    private var keys: [String: Data] = [:]

    func setKey(_ key: Data, identity: String) throws {
        lock.withLock { keys[identity] = key }
    }

    func key(identity: String) -> Data? {
        lock.withLock { keys[identity] }
    }

    func removeKey(identity: String) {
        lock.withLock { _ = keys.removeValue(forKey: identity) }
    }
}

extension AppCore {
    private nonisolated static let screengrabLog = M1K3Log.logger(.screengrab)

    /// The voice plates' recogniser: an open mic, no TCC, the hero question as a
    /// live partial (listening) or a submitted turn (speaking). Nil otherwise.
    nonisolated static func screengrabTranscriber() -> (any TranscriptionProvider)? {
        let harness = ScreengrabHarness.current
        guard harness.isActive, harness.entersVoiceMode else { return nil }
        return OpenMicTranscriber(partial: harness.livePartial, submits: harness.submitsHeroQuestion)
    }

    /// Pairing persistence: the real defaults + Keychain, or — under the harness —
    /// a throwaway defaults suite and an in-memory key store, so neither the
    /// owner's paired Mac nor its key can reach a plate.
    static func makeBrainLinkStore() -> PairedBrainStore {
        guard ScreengrabHarness.current.isActive else { return PairedBrainStore() }
        let defaults = UserDefaults(suiteName: "app.m1k3.screengrab") ?? .standard
        return PairedBrainStore(defaults: defaults, keys: ScreengrabBrainKeyStore())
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

    /// Memories + documents ride the embedder, so they land as a launch task.
    func seedScreengrabKnowledgeIfActive(root: URL) {
        guard ScreengrabHarness.current.isActive, ScreengrabHarness.current.seedsPersona else { return }
        // Detached, off the main actor — see the Mac twin: the embedder's first
        // embed must never block the main thread during launch.
        let memory = memoryStore, ingester = ingester, embedder = embedder
        Task.detached(priority: .utility) {
            do {
                try await DemoSeeder.seedKnowledge(memory: memory, ingester: ingester, embedder: embedder, root: root)
                Self.screengrabLog.notice("demo persona seeded under \(root.lastPathComponent, privacy: .public)")
            } catch {
                Self.screengrabLog.error("knowledge seed failed: \(error.localizedDescription, privacy: .public)")
            }
        }
    }

    /// The plate's launch beat, fired by ChatScreen once the brain is ready.
    /// The speaking plate needs no beat of its own: the open mic submits the
    /// hero question and the loop answers and speaks it (karaoke and all).
    func performScreengrabBeat() {
        let harness = ScreengrabHarness.current
        guard harness.isActive else { return }
        if harness.entersVoiceMode {
            enterVoiceMode()
        } else if let question = harness.chatQuestion {
            Task {
                if harness.plate == .homeAnswer, !frontScreengrabMac(harness.pairingLink) { return }
                await askScreengrabQuestion(question, about: harness.documentPath)
            }
        } else if let question = harness.lookQuestion {
            Task { await lookAtScreengrabStill(question, path: harness.lookFramePath) }
        }
    }

    /// The ask-documents plate: wait for the seeded documents to reach the corpus (the
    /// seed is a detached launch task, so a turn sent at brain-ready retrieves nothing),
    /// then type the question into a NEW chat, so the frame is the question, the answer
    /// and its source chip rather than the hero exchange.
    private func askScreengrabQuestion(_ question: String, about document: String?) async {
        // 180 s, the bound every other iOS plate waits: the seed embeds the memories first.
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
        let plate = ScreengrabHarness.current.plate
        if let document { await ingest(url: URL(fileURLWithPath: document)) }
        // `ingest` reports a refusal in the banner, not here. With no file the brain would make the lease up.
        if plate == .askPDF, (try? store.itemCount()) ?? 0 == 0 {
            Self.screengrabLog.error("plate: failed, the PDF was not imported")
            return
        }
        chat.startNewConversation()
        await send(question)
        // A Mac that is busy or out of reach answers in words, so the text can't tell; the host is only
        // remembered once a whole answer has come from it.
        let answered = chat.messages.last.map { $0.role == .assistant && $0.status == .complete && !$0.text.isEmpty } ?? false
        guard answered, plate != .homeAnswer || brainLinkStore.load()?.lastKnownHost != nil else {
            Self.screengrabLog.error("plate: failed, no whole answer")
            return
        }
        Self.screengrabLog.notice("plate: answered")
    }

    /// The home-answer plate: adopt the run's throwaway pairing and front that Mac, so the answer in the
    /// frame came over Brain at Home. The key goes to the harness's in-memory store. False (and an empty
    /// chat, never this device's own answer) when the link is missing or refused. Debug builds only: a
    /// shipped app pairs through the ceremony and its Approve, whatever its launch environment says.
    private func frontScreengrabMac(_ link: String?) -> Bool {
        #if DEBUG
            guard let payload = link.flatMap(PairingPayload.parse) else {
                Self.screengrabLog.error("plate: failed, the run gave no pairing link")
                return false
            }
            let brain = PairedBrain(
                identity: payload.identity, name: payload.macName, hosts: payload.hosts, mainPort: payload.mainPort,
                lastKnownHost: nil, addedAt: Date()
            )
            guard adoptPairedBrain(brain, key: payload.psk) else { return false }
            selectHomeBrain()
            return homeBrainActive
        #else
            return false
        #endif
    }

    /// The look plate: a REAL look at the still the capture run named, through the shipping chat path
    /// (`ChatSession.look`), in a new chat. No camera is opened (a simulator has none): the still is copied
    /// into the screengrab root's attachment store as the frame. With no still, or a brain that cannot
    /// see, the plate says so in the log and shows an empty chat; it never fakes an answer.
    private func lookAtScreengrabStill(_ question: String, path: String?) async {
        guard let path else {
            Self.screengrabLog.error("look: the run named no still (\(ScreengrabHarness.lookFrameKey, privacy: .public))")
            return
        }
        guard let jpeg = FileManager.default.contents(atPath: path) else {
            Self.screengrabLog.error("look: the still the run named could not be read (it must be inside the app's container)")
            return
        }
        guard imagesAccepted else {
            Self.screengrabLog.error("look: the brain in front cannot see here")
            return
        }
        guard let frame = try? Self.attachmentStore.store(data: jpeg, fileExtension: "jpg") else {
            Self.screengrabLog.error("look: the still could not be stored")
            return
        }
        chat.startNewConversation()
        let answered = await chat.look(question, frame: frame, looker: looker, knowing: LookGrounding.now())
        Self.screengrabLog.notice("look: answered=\(answered, privacy: .public)")
    }
}
