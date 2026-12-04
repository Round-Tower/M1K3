//
//  SpeechCallbackBox.swift
//  M1K3Voice
//
//  The four speech callbacks behind one lock. `EffectfulSpeechProvider` kept them as bare `var`s
//  on an `@unchecked Sendable` class: `SwappableSpeechProvider.applyCallbacks` writes them from
//  whatever context called the façade (its own Mutex orders façade callers, not this provider's
//  readers), while the main actor and the streaming session read them. Every production writer
//  happens to be on the main actor today, so the race was latent; nothing enforced it, and
//  `AVSpeechProvider` locked the same four properties for the same reason on 2026-06-09.
//
//  A class, not four locked properties inline, so the lock has a headless unit test: the provider
//  itself owns an AVAudioEngine.
//
//  Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.8, Prior: none (new file; finding 3
//  of the 2026-07-16 concurrency audit). KokoroSpeechProvider forwards its setters to the
//  effectful renderer, so this one seam covers both.

import Foundation
import Synchronization

final class SpeechCallbackBox: Sendable {
    private struct Callbacks {
        var onSpeakingStarted: (@Sendable () -> Void)?
        var onSpeakingEnded: (@Sendable () -> Void)?
        var onTimelineReady: (@Sendable (SpokenWordTimeline) -> Void)?
        var onWordSpoken: (@Sendable (Range<Int>) -> Void)?
    }

    private let callbacks = Mutex(Callbacks())

    /// Store `new` and hand back what it replaced, so the old closure is released by the caller, OUTSIDE the
    /// lock. A closure can hold the last reference to an object whose deinit clears a callback on this same
    /// provider; released inside the lock, that would re-enter a mutex that is not recursive.
    private func swapOut<T>(_ slot: inout T, for new: T) -> T {
        let old = slot
        slot = new
        return old
    }

    var onSpeakingStarted: (@Sendable () -> Void)? {
        get { callbacks.withLock { $0.onSpeakingStarted } }
        set { _ = callbacks.withLock { swapOut(&$0.onSpeakingStarted, for: newValue) } }
    }

    var onSpeakingEnded: (@Sendable () -> Void)? {
        get { callbacks.withLock { $0.onSpeakingEnded } }
        set { _ = callbacks.withLock { swapOut(&$0.onSpeakingEnded, for: newValue) } }
    }

    var onTimelineReady: (@Sendable (SpokenWordTimeline) -> Void)? {
        get { callbacks.withLock { $0.onTimelineReady } }
        set { _ = callbacks.withLock { swapOut(&$0.onTimelineReady, for: newValue) } }
    }

    var onWordSpoken: (@Sendable (Range<Int>) -> Void)? {
        get { callbacks.withLock { $0.onWordSpoken } }
        set { _ = callbacks.withLock { swapOut(&$0.onWordSpoken, for: newValue) } }
    }
}
