//
//  SessionNoteTests.swift
//  M1K3DiagnosticsTests
//
//  What the note beside the session mark can say, and the device model the report names. The note's life
//  (written, cleared, read back) is SessionGuardTests'.
//
//  Signed: claude-opus-5-6, 2026-12-26, Confidence 0.85. Prior: none (new file).
//

import Foundation
@testable import M1K3Diagnostics
import Testing

struct SessionNoteTests {
    @Test("answering outranks loading, loading outranks idle: the riskiest thing under way is the one named")
    func activityPrecedence() {
        #expect(SessionMoment.Activity(answering: true, downloading: true, loading: true) == .answering)
        #expect(SessionMoment.Activity(answering: false, longTask: true, downloading: true, loading: false)
            == .longTask)
        #expect(SessionMoment.Activity(answering: false, downloading: true, loading: false) == .downloadingBrain)
        #expect(SessionMoment.Activity(answering: false, downloading: false, loading: true) == .loadingBrain)
        #expect(SessionMoment.Activity(answering: false, downloading: false, loading: false) == .idle)
    }

    @Test("a Private Cloud pick is added to the brain on this device, never put in its place")
    func privateCloudIsAPickNotTheBrain() {
        // Voice, attachments and a cloud that isn't ready all answer on the device while the pick stands.
        #expect(SessionMoment.brainLabel("Lil", privateCloudPicked: true) == "Lil (Private Cloud Compute picked)")
        #expect(SessionMoment.brainLabel("Lil", privateCloudPicked: false) == "Lil")
    }

    @Test("the device model is a hardware model, never the device's own name")
    func deviceModelIsHardware() {
        let model = DeviceModel.identifier
        #expect(model.wholeMatch(of: /[A-Za-z]+\d+,\d+/) != nil, "read \(model)")
        #expect(!model.contains(ProcessInfo.processInfo.hostName))
    }

    @Test("a note promises memory only when it has some")
    func saysMemory() {
        let bare = SessionNote(moment: .startingUp, since: .now)
        #expect(!bare.saysMemory)
        #expect(SessionNote(moment: .startingUp, since: .now, freeMemoryMB: 80).saysMemory)
        #expect(SessionNote(moment: .startingUp, since: .now, memoryWarnings: 1).saysMemory)
    }

    @Test("a note comes back from storage as it went in")
    func roundTrips() throws {
        let note = SessionNote(
            moment: .init(activity: .longTask, inVoiceMode: true, brain: "Mini"),
            since: Date(timeIntervalSince1970: 1_800_000_000), freeMemoryMB: 80, memoryWarnings: 2, modelRunning: true
        )
        #expect(try JSONDecoder().decode(SessionNote.self, from: JSONEncoder().encode(note)) == note)
    }
}
