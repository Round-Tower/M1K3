//
//  LocalBrainCrashBreaker.swift
//  M1K3Diagnostics
//
//  The crash-loop breaker for an on-device brain: if the app stopped without closing while the brain was loading or
//  working, the next launch must not walk straight back into it. It reads what the snag report already leaves
//  (`SessionGuard`'s mark and note), so what counts as a clean close is decided in one place: the shell ends the
//  session on a trip to the background and on termination, and a Debug run is inert. Over-trips are possible (a
//  flat battery or a hard reboot with Lil mid-answer) and cost one tap; a kill behind another app never trips it.
//
//  Signed: Kev + claude-sonnet-5-6, 2026-12-30, Confidence 0.75 (pure and pinned; that a swipe from the app switcher
//  reaches the background or terminate callback on a phone is unverified). Prior: none (new file).
//  Review: Kev + claude-opus-5-6, 2026-12-31 — M1K3's voice loading beside an idle Lil counts as Lil at work: that kill
//  left no trace, and every launch would have walked back into it. Confidence 0.75.
//

public enum LocalBrainCrashBreaker {
    /// - Parameters:
    ///   - note: the unclosed session's note (`SessionGuard.unclosedSession()`), nil after a clean close.
    ///   - tier: the brain to hold back, by its stored raw value.
    ///   - stamp: this launch's build and system; an update between the two says nothing about the brain.
    public static func trips(_ note: SessionNote?, tier: String, stamp: String) -> Bool {
        guard let note, note.stamp == stamp, let brain = note.moment.localBrain, brain.tier == tier else {
            return false
        }
        return brain.loading || brain.answering || brain.voiceLoading == true || note.modelRunning
    }
}
