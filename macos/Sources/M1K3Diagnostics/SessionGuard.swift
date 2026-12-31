//
//  SessionGuard.swift
//  M1K3Diagnostics
//
//  Did the last session close cleanly? (#750) The trigger for "I hit a snag last time" and for
//  the rating ask's crash quiet window. MetricKit delivered nothing on Kev's Mac in eight days of
//  logs (2026-10-29, the challenger's check), so the trigger is M1K3's own mark: set when a
//  session begins, cleared when it ends cleanly. The shells say what "clean" is: a normal quit on
//  the Mac (applicationShouldTerminate), a trip to the background on iPhone and iPad (the system
//  may then end the app without a crash). A mark still set at the next launch means the session
//  ended in a crash, an out-of-memory kill or a force-quit, or, on a Mac, a power cut, a kernel
//  panic or a held-power-button reboot. Kev ruled this the trigger ("Didn't close cleanly"),
//  knowing it counts a force-quit, which is usually a hang given up on. If power-loss false
//  positives show up after the freeze, store kern.boottime beside the mark.
//
//  Signed: Kev + claude-opus-5.5, 2026-10-29, Confidence 0.8 (pure, every path pinned in
//  SessionGuardTests; the shells' clean-exit wiring is verify-by-launch). Prior: none (new file).
//  Review: Kev + claude-opus-5.5, 2026-10-29 (pre-push review fold) — end() before the first begin() keeps the
//  mark, and a mark dated after now is reported as now. Confidence 0.8.
//  Review: claude-opus-5-6, 2026-12-26 — keeps a `SessionNote` beside the mark (what M1K3 was doing, on which brain,
//  the memory), written only when it changes and only while the mark stands. Confidence 0.85.
//  Review: Kev + claude-sonnet-5-6, 2026-12-30 — `unclosedSession()` reads the last session without marking this one,
//  and the note carries the shell's build stamp. Confidence 0.85.
//

import Foundation
import Observation

/// What the guard needs from its store. `UserDefaults` conforms unchanged.
public protocol SessionMarkStorage: AnyObject {
    func object(forKey key: String) -> Any?
    func set(_ value: Any?, forKey key: String)
}

extension UserDefaults: SessionMarkStorage {}

@MainActor
public final class SessionGuard {
    public static let openKey = "session.openSince"
    public static let noteKey = "session.lastNote"

    /// What the last session was doing when it stopped, read by the first `begin()`. Nil when it closed cleanly,
    /// or when its version kept no note.
    public private(set) var previousNote: SessionNote?
    /// What this session is doing now.
    public var currentMoment: SessionMoment {
        current.moment
    }

    private let storage: SessionMarkStorage
    private let inert: Bool
    private let now: () -> Date
    private let freeMemoryMB: () -> Int?
    private var begun = false
    private var previousUnclosed = false
    /// The mark stands: between a begin and an end. Notes reach the store only then.
    private var isOpen = false
    private var current: SessionNote

    /// `inert` reads and writes nothing: the screengrab harness, and Debug builds unless asked
    /// (a Debug run shares the live defaults, and Xcode's Stop is not a snag).
    public init(
        storage: SessionMarkStorage, inert: Bool, now: @escaping () -> Date = { Date() },
        freeMemoryMB: @escaping () -> Int? = { nil }, stamp: String? = nil
    ) {
        self.storage = storage
        self.inert = inert
        self.now = now
        self.freeMemoryMB = freeMemoryMB
        current = SessionNote(moment: .startingUp, since: now())
        current.stamp = stamp
    }

    /// The note of a previous session that never closed, without marking anything: read before the shell restores
    /// a brain (`LocalBrainCrashBreaker`). Nil after a clean close, and always when inert.
    public func unclosedSession() -> SessionNote? {
        guard !inert else { return nil }
        if begun { return previousUnclosed ? previousNote : nil }
        guard storage.object(forKey: Self.openKey) != nil else { return nil }
        return storedNote()
    }

    private func storedNote() -> SessionNote? {
        (storage.object(forKey: Self.noteKey) as? Data)
            .flatMap { try? JSONDecoder().decode(SessionNote.self, from: $0) }
    }

    /// Mark this session open. The FIRST call in a process returns when the previous session began
    /// if it never closed (nil otherwise), so each snag is reported once, by the launch after it.
    /// Later calls (the app back in front) only mark open.
    public func begin() -> Date? {
        guard !inert else { return nil }
        defer {
            // Control Center closing makes the app active again without ever having left: still the same session.
            if !isOpen {
                isOpen = true
                let opened = now()
                storage.set(opened.timeIntervalSince1970, forKey: Self.openKey)
                current.since = opened
                current.memoryWarnings = 0
                current.freeMemoryMB = freeMemoryMB()
                writeNote()
            }
        }
        guard !begun else { return nil }
        begun = true
        previousNote = storedNote()
        previousUnclosed = storage.object(forKey: Self.openKey) != nil
        // A clock that ran ahead must not date the report after its own notice.
        return (storage.object(forKey: Self.openKey) as? Double).map { min(Date(timeIntervalSince1970: $0), now()) }
    }

    /// The session ended cleanly, or reached a state the system may end without a crash. Before this
    /// process's first begin it does nothing: a standing mark belongs to that begin (a self-test run
    /// quits without ever beginning, and must not erase a real snag).
    public func end() {
        guard !inert, begun else { return }
        isOpen = false
        storage.set(nil, forKey: Self.openKey)
        storage.set(nil, forKey: Self.noteKey)
    }

    /// What M1K3 is doing now. The same moment again is ignored: a download reports many times a second.
    public func note(_ moment: SessionMoment) {
        guard moment != current.moment else { return }
        current.moment = moment
        current.since = now()
        current.freeMemoryMB = freeMemoryMB()
        writeNote()
    }

    /// A model started or stopped running on the GPU, whatever asked for it.
    public func noteModelRunning(_ running: Bool) {
        guard running != current.modelRunning else { return }
        current.modelRunning = running
        current.freeMemoryMB = freeMemoryMB()
        writeNote()
    }

    /// The system asked for memory back. A session that ends soon after was probably killed for it.
    public func noteMemoryWarning() {
        current.memoryWarnings += 1
        current.freeMemoryMB = freeMemoryMB()
        writeNote()
    }

    /// Follow the shell's own observable state: `moment` is read now, and again after anything it read changes.
    public func watch(_ moment: @escaping @MainActor () -> SessionMoment) {
        guard !inert else { return }
        note(withObservationTracking(moment) { [weak self] in
            Task { @MainActor in self?.watch(moment) }
        })
    }

    private func writeNote() {
        guard !inert, isOpen, let data = try? JSONEncoder().encode(current) else { return }
        storage.set(data, forKey: Self.noteKey)
    }
}
