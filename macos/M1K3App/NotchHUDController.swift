//
//  NotchHUDController.swift
//  M1K3App
//
//  Drives the notch HUD's show/hide from `env.speechHighlight.isActive` —
//  the SAME in-process signal ContentView's auto-speak karaoke gate already
//  reads (see AppEnvironment.speechHighlight), so no MCP polling or `defaults`
//  shell-out is needed (both were jam-only workarounds for living outside the
//  app process). Owns one NotchHUDWindow for the app's lifetime.
//
//  Two gotchas carried forward from the jam prototype, load-bearing:
//
//  1. Kokoro's own `speaking` status genuinely flaps true/false every
//     ~150-300ms BETWEEN spoken sentences within one answer (confirmed live,
//     repeatedly) — reacting to the raw signal directly makes a fading-in HUD
//     retreat before its own animation can finish. `NotchHUDVisibility`
//     (M1K3Voice, unit-pinned) debounces this: it only reports an action on an
//     actual state CHANGE, after `hideGraceSeconds` of continuous silence.
//
//  2. `NSAnimationContext`/`.animator()` silently never reached the
//     WindowServer for this exact window config (accessory app +
//     `ignoresMouseEvents` + `.screenSaver` level) — internal state read
//     "shown, alpha 1" for 38+ seconds while a live WindowServer probe
//     (`CGWindowListCopyWindowInfo`) read alpha=0 the whole time. Root cause
//     unconfirmed; worked around with a manual per-frame interpolation
//     instead (this file's `animate`), which the same probe DID prove visible.
//
//  Both poll/animate loops use this repo's `Task` + `Task.sleep` idiom (see
//  `AppEnvironment+AutoSpeak.swift`) rather than `Timer` — no other file in
//  this codebase uses `Timer.scheduledTimer`, and a bare Timer closure needs
//  extra ceremony to prove MainActor isolation under Swift 6 strict
//  concurrency that a `@MainActor` Task already gets for free.
//
//  Signed: Kev + claude-fable-5, 2026-09-01, Confidence 0.8 (the debounce and
//  window plumbing are the jam's proven shapes, ported to this repo's Task
//  idiom instead of Timer; the on-screen feel — entrance/exit beats, the
//  72px avatar's legibility — is verify-by-launch, unheard/unseen by me).
//  Prior: the jam prototype (Kev + claude-fable-5, same session).
//  Review: Kev + claude-fable-5.1, 2026-09-12 — the drive loop no longer polls
//  at 10 Hz for the app's lifetime: it sleeps on the `@Observable` speech
//  signal (withObservationTracking) and ticks on a clock ONLY while the hide
//  grace is pending (`NotchHUDVisibility.awaitsGrace`, test-pinned). At idle
//  this task holds no timer. Confidence now 0.85 (wake-on-speech verify-by-launch).
//  Review: Kev + claude-fable-5.1, 2026-09-12 (#293 pass 2) — the 30 s valve Task is registered on the
//  `ResumeOnce` and cancelled the instant the wait resolves (or, if it resolved first, on attach), so
//  a wake-up leaves no sleeping task behind it. Confidence now 0.85.
//  Review: Kev + claude-fable-5.1, 2026-09-12 (#293 pass 3) — the cancel hook is published before the
//  wait arms and `Task.isCancelled` is re-checked after, closing the window where a `stop()` racing the
//  setup found no hook and the loop slept on to the valve. Confidence now 0.85.
//  Review: Kev + claude-fable-5.1, 2026-09-12 (#293 pass 6) — the wait itself is now
//  `ObservedSignal.waitForChange` (M1K3Voice, five tests: change / valve / cancel / cancel-before-arm /
//  resume-once); this file keeps only the call. Confidence now 0.85.
//  Review: Kev + claude-fable-5.1, 2026-09-12 (#293 pass 7) — the wait's valve is `NotchHUDVisibility.wakeValve`
//  (1 s while speaking): the Settings toggle is not an observed input, and a flip mid-utterance used to wait
//  for the speech to end (up to 30 s) before the HUD followed it. Confidence now 0.85.
//  Review: Kev + claude-opus-5, 2026-09-14 — under a notch the HUD grows in: the window sits in place
//  and SwiftUI springs the panel out of the notch's rectangle, then folds it back before `orderOut`.
//  Docked panels keep the slide. Confidence 0.75 (verify-by-launch).
//  Review: Kev + claude-opus-5, 2026-09-14 — a stop button: while shown, a 20 Hz pointer poll flips
//  `ignoresMouseEvents` so the panel is clickable only under the pointer (and click-through otherwise);
//  hiding restores click-through. Confidence 0.75 (verify-by-launch).
//  Review: Kev + claude-opus-5-5, 2026-10-01 — one fox at a time: the demand is
//  `NotchHUDDemand.wantsHUD` (no HUD while the main window is on screen; its
//  coming or going wakes the loop). Two RealityViews ran the M1 Max hot.
//  Confidence 0.8 (the rule is pinned; the wiring is verify-by-launch).
//  Review: Kev + claude-opus-5.5, 2026-11-05 — a Debug-only demo entry (`startDemo`, NotchHUDDemo.swift)
//  shows the HUD at launch on a chosen screen for hud-capture.sh; Release has none of it. Confidence 0.7.
//
//  Review: Kev + claude-opus-5.5, 2026-11-05 — review fold: startDemo logs an out-of-range -hudDemoScreen. Confidence 0.7.
//  Review: Kev + claude-opus-5-6, 2026-12-27 — a shown HUD stays up between an answer's sentences: 1 to 1.5 s of synthesis outran the
//  0.7 s grace and rebuilt the fox each time. Confidence 0.8, by eye still.

import AppKit
import Foundation
import M1K3Voice
import SwiftUI

@MainActor
final class NotchHUDController {
    private unowned let env: AppEnvironment
    private var window: NotchHUDWindow?
    private var visibility = NotchHUDVisibility()
    private var driveTask: Task<Void, Never>?
    private var animTask: Task<Void, Never>?
    /// Polls the pointer while the HUD is up (~20 Hz): the panel takes clicks
    /// only while the pointer is over it, so it never blocks the menu bar or
    /// the app underneath otherwise.
    private var hoverTask: Task<Void, Never>?
    /// The origin resolved at show time — reused on hide so a display change
    /// mid-utterance doesn't re-derive geometry against a different screen (#327).
    private var shownOrigin: NSPoint?
    private let clockStart = Date()
    #if DEBUG
        /// The screen the demo pins the HUD to (`-hudDemoScreen`); nil outside demo mode.
        private var demoScreen: NSScreen?

        /// Demo mode: pin the appearance, speak the sample line into the highlight state and show the HUD
        /// now, ignoring the main-window demand. No drive loop runs, so nothing hides it again.
        func startDemo(_ config: HUDDemoConfig) {
            NSApp.appearance = NSAppearance(named: config.appearanceName)
            demoScreen = config.screen
            if let index = config.screenIndex, demoScreen == nil {
                NSLog("hudDemo: -hudDemoScreen %d is out of range (%d screens); using the main screen",
                      index, NSScreen.screens.count)
            }
            env.speechHighlight.beginUtterance(text: config.text)
            showWindow()
        }
    #endif

    init(env: AppEnvironment) {
        self.env = env
    }

    /// Start the drive loop. Safe to call once at launch — the Settings toggle
    /// (`AppEnvironment.notchHUDEnabledKey`, read every tick) gates whether
    /// the HUD can ever actually show, so this runs for the app's whole
    /// lifetime with no separate wiring needed when the toggle flips: it is
    /// re-read on every wake, and while speech is live the loop wakes at least
    /// once a second (`NotchHUDVisibility.wakeValve`), so a flip mid-utterance
    /// shows or hides the HUD within a second; idle, a flip changes nothing
    /// until the next speech change wakes the loop anyway.
    ///
    /// The loop is event-driven: it suspends on the observable speech signal
    /// and only ticks on a clock while a hide grace is pending — the one
    /// interval no signal change will arrive for. No lifetime 10 Hz poll.
    func start() {
        guard driveTask == nil else { return }
        driveTask = Task { @MainActor [weak self] in
            while !Task.isCancelled {
                guard let self else { return }
                tick()
                if visibility.awaitsGrace {
                    try? await Task.sleep(for: .milliseconds(100))
                } else {
                    await awaitSpeechChange()
                }
            }
        }
    }

    /// Suspend until `env.speechHighlight.isActive`, the main window's visibility
    /// or the auto-spoken answer changes, the wake valve
    /// elapses (`NotchHUDVisibility.wakeValve`: 1 s while speech is live so a
    /// Settings toggle flip lands within a second, 30 s idle as a safety net),
    /// or the drive task is cancelled — `ObservedSignal` (M1K3Voice,
    /// test-pinned) owns the one-shot resume and the valve's cancellation.
    private func awaitSpeechChange() async {
        let signal = env.speechHighlight
        let env = env
        await ObservedSignal.waitForChange(valve: NotchHUDVisibility.wakeValve(speaking: signal.isActive)) {
            _ = signal.isActive
            _ = env.mainWindowOnScreen // the window coming or going also wakes the loop
            _ = env.autoSpokenMessage // and so does the end of an answer it was held up for
        }
    }

    func stop() {
        driveTask?.cancel()
        driveTask = nil
        animTask?.cancel()
        animTask = nil
        hoverTask?.cancel()
        hoverTask = nil
        shownOrigin = nil
        window?.orderOut(nil)
        window = nil
    }

    private func tick() {
        let enabled = UserDefaults.standard.bool(forKey: AppEnvironment.notchHUDEnabledKey)
        // One fox at a time: no HUD while the main window (and its avatar) is up.
        let speaking = NotchHUDDemand.wantsHUD(
            enabled: enabled,
            speaking: NotchHUDDemand.isSpeaking(
                utteranceActive: env.speechHighlight.isActive, hudShown: visibility.isShown,
                answerStillSpoken: env.autoSpokenMessage != nil
            ),
            mainWindowOnScreen: env.mainWindowOnScreen
        )
        let now = Date().timeIntervalSince(clockStart)
        guard let action = visibility.update(speaking: speaking, atSeconds: now) else { return }
        switch action {
        case .show: showWindow()
        case .hide: hideWindow()
        }
    }

    // MARK: - Show / hide

    private func targetScreen() -> NSScreen? {
        #if DEBUG
            if let demoScreen { return demoScreen }
        #endif
        return NSScreen.main
    }

    private func showWindow() {
        guard let screen = targetScreen() else { return }
        let window = resolveWindow()
        let shown = window.targetOrigin(on: screen)
        shownOrigin = shown
        if window.geometry.growsFromNotch {
            // Only the notched HUD has a stop button; the docked pill stays
            // click-through for its whole life (review, #326 pass 4).
            startHoverTracking(window)
            growIn(window, at: shown)
            return
        }
        window.geometry.expanded = true
        let hidden = window.hiddenOrigin(shownAt: shown)
        window.setFrameOrigin(hidden)
        window.alphaValue = 0
        window.orderFrontRegardless() // never activates the app — ignoresMouseEvents + accessory collection behavior
        animate(
            from: AnimationFrame(origin: hidden, alpha: 0),
            to: AnimationFrame(origin: shown, alpha: 1),
            duration: 0.45, ease: Self.easeOutBack
        )
    }

    private func hideWindow() {
        guard let window else { return }
        stopHoverTracking(window)
        if window.geometry.growsFromNotch {
            foldOut(window)
            return
        }
        let shown = shownOrigin ?? window.frame.origin
        let hidden = window.hiddenOrigin(shownAt: shown)
        animate(
            from: AnimationFrame(origin: shown, alpha: 1),
            to: AnimationFrame(origin: hidden, alpha: 0),
            duration: 0.3, ease: { $0 * $0 }
        ) { [weak self] in
            self?.window?.orderOut(nil)
        }
    }

    /// Under a notch the panel swells out of it: the window sits in place at
    /// full size and SwiftUI scales the panel up from the notch's own
    /// rectangle (`NotchHUDGeometry.expanded`).
    private func growIn(_ window: NotchHUDWindow, at shown: NSPoint) {
        animTask?.cancel()
        animTask = nil
        if !window.isVisible {
            window.geometry.expanded = false
            window.setFrameOrigin(shown)
            window.alphaValue = 1
            window.orderFrontRegardless()
        }
        // Next runloop turn, so the folded state renders once before the spring.
        // GCD, not a MainActor Task: a Task can run before the run loop commits
        // the folded frame, and the spring would start from the wrong state.
        DispatchQueue.main.async { [weak window] in
            withAnimation(.spring(response: 0.42, dampingFraction: 0.74)) {
                window?.geometry.expanded = true
            }
        }
    }

    private func foldOut(_ window: NotchHUDWindow) {
        animTask?.cancel()
        withAnimation(.easeIn(duration: 0.22)) {
            window.geometry.expanded = false
        }
        animTask = Task { @MainActor [weak window] in
            try? await Task.sleep(for: .milliseconds(260))
            // A show that landed during the fold owns the window now.
            guard !Task.isCancelled, let window, !window.geometry.expanded else { return }
            window.orderOut(nil)
        }
    }

    private func startHoverTracking(_ window: NotchHUDWindow) {
        hoverTask?.cancel()
        hoverTask = Task { @MainActor [weak window] in
            while !Task.isCancelled, let window {
                let inside = window.panelHitRect.contains(NSEvent.mouseLocation)
                if window.ignoresMouseEvents == inside { window.ignoresMouseEvents = !inside }
                if window.geometry.hovered != inside {
                    withAnimation(.easeOut(duration: 0.15)) { window.geometry.hovered = inside }
                }
                try? await Task.sleep(for: .milliseconds(50))
            }
        }
    }

    private func stopHoverTracking(_ window: NotchHUDWindow) {
        hoverTask?.cancel()
        hoverTask = nil
        window.ignoresMouseEvents = true
        window.geometry.hovered = false
    }

    private func resolveWindow() -> NotchHUDWindow {
        if let window { return window }
        let window = NotchHUDWindow(env: env)
        self.window = window
        return window
    }

    // MARK: - Manual animation (NSAnimationContext is a proven no-op here — see header)

    private struct AnimationFrame {
        let origin: NSPoint
        let alpha: CGFloat
    }

    private func animate(
        from: AnimationFrame,
        to: AnimationFrame,
        duration: TimeInterval,
        ease: @escaping (CGFloat) -> CGFloat,
        completion: (() -> Void)? = nil
    ) {
        guard let window else { return }
        animTask?.cancel()
        animTask = Task { @MainActor [weak window] in
            let startedAt = Date()
            while !Task.isCancelled {
                let progress = min(1, Date().timeIntervalSince(startedAt) / duration)
                let eased = ease(CGFloat(progress))
                window?.setFrameOrigin(NSPoint(
                    x: from.origin.x + (to.origin.x - from.origin.x) * eased,
                    y: from.origin.y + (to.origin.y - from.origin.y) * eased
                ))
                window?.alphaValue = from.alpha + (to.alpha - from.alpha) * eased
                if progress >= 1 { break }
                try? await Task.sleep(for: .milliseconds(8)) // ~120Hz
            }
            // If a newer animate() cancelled this task, the successor now owns the
            // window — snapping to THIS animation's final frame (and firing its
            // completion, e.g. hide's orderOut) would clobber it, leaving the HUD
            // stuck at the superseded destination. Only settle if we finished.
            guard !Task.isCancelled else { return }
            window?.setFrameOrigin(to.origin)
            window?.alphaValue = to.alpha
            completion?()
        }
    }

    /// Overshoot-then-settle entrance — a plain linear slide read as flat in
    /// the jam.
    private static func easeOutBack(_ x: CGFloat) -> CGFloat {
        let c1: CGFloat = 1.70158
        let c3 = c1 + 1
        return 1 + c3 * pow(x - 1, 3) + c1 * pow(x - 1, 2)
    }
}
