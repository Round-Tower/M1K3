//
//  NotchHUDPolicyTests.swift
//  M1K3VoiceTests
//
//  Pins the notch HUD's debounce (Kokoro's own `speaking` flag genuinely flaps
//  true/false every ~150-300ms BETWEEN spoken sentences — the jam prototype
//  discovered this live; a naive edge-triggered show/hide reads as permanently
//  mid-fade) and the marquee travel/duration math, both proven first in
//  scratch/jam-2026-08-31-2314/notch-hud.swift.
//

import Foundation
@testable import M1K3Voice
import Testing

struct NotchHUDVisibilityTests {
    @Test("the first true reports a show action")
    func firstSpeakingShows() {
        var visibility = NotchHUDVisibility()
        let action = visibility.update(speaking: true, atSeconds: 0)
        #expect(action == .show)
        #expect(visibility.isShown)
    }

    @Test("a repeat true while already shown is a no-op")
    func repeatTrueIsNoop() {
        var visibility = NotchHUDVisibility()
        _ = visibility.update(speaking: true, atSeconds: 0)
        let action = visibility.update(speaking: true, atSeconds: 0.1)
        #expect(action == nil)
        #expect(visibility.isShown)
    }

    @Test("a brief false gap (shorter than the grace) between sentences does not hide")
    func briefGapDoesNotHide() {
        var visibility = NotchHUDVisibility(hideGraceSeconds: 0.7)
        _ = visibility.update(speaking: true, atSeconds: 0)
        // Kokoro's real flap shape: false for ~150-300ms, then true again.
        let midGap = visibility.update(speaking: false, atSeconds: 0.2)
        let resumed = visibility.update(speaking: true, atSeconds: 0.25)
        #expect(midGap == nil)
        #expect(resumed == nil) // still shown throughout — never dipped
        #expect(visibility.isShown)
    }

    @Test("false held past the grace window hides")
    func sustainedFalseHides() {
        var visibility = NotchHUDVisibility(hideGraceSeconds: 0.7)
        _ = visibility.update(speaking: true, atSeconds: 0)
        _ = visibility.update(speaking: false, atSeconds: 0.1)
        let action = visibility.update(speaking: false, atSeconds: 0.9)
        #expect(action == .hide)
        #expect(!visibility.isShown)
    }

    @Test("false while already hidden is a no-op")
    func falseWhileHiddenIsNoop() {
        var visibility = NotchHUDVisibility()
        let action = visibility.update(speaking: false, atSeconds: 0)
        #expect(action == nil)
        #expect(!visibility.isShown)
    }

    @Test("re-speaking after a hide shows again fresh")
    func reSpeakingAfterHideShowsAgain() {
        var visibility = NotchHUDVisibility(hideGraceSeconds: 0.7)
        _ = visibility.update(speaking: true, atSeconds: 0)
        _ = visibility.update(speaking: false, atSeconds: 0.1)
        _ = visibility.update(speaking: false, atSeconds: 0.9) // hides
        let action = visibility.update(speaking: true, atSeconds: 5)
        #expect(action == .show)
        #expect(visibility.isShown)
    }

    @Test("the grace clock resets on every fresh false — a second short gap doesn't inherit the first's elapsed time")
    func graceClockResetsPerGap() {
        var visibility = NotchHUDVisibility(hideGraceSeconds: 0.7)
        _ = visibility.update(speaking: true, atSeconds: 0)
        _ = visibility.update(speaking: false, atSeconds: 0.5) // gap starts
        _ = visibility.update(speaking: true, atSeconds: 0.6) // resumes before grace elapses
        // A second gap starting fresh at t=1.0 must need its OWN 0.7s, not
        // inherit time already spent in the first gap.
        let stillShown = visibility.update(speaking: false, atSeconds: 1.0)
        #expect(stillShown == nil)
        #expect(visibility.isShown)
    }
}

struct MarqueeMetricsTests {
    @Test("text that already fits the viewport needs no scrolling")
    func fittingTextDoesNotScroll() {
        #expect(MarqueeMetrics.plan(textWidth: 200, viewportWidth: 300) == nil)
    }

    @Test("text exactly as wide as the viewport needs no scrolling")
    func exactFitDoesNotScroll() {
        #expect(MarqueeMetrics.plan(textWidth: 300, viewportWidth: 300) == nil)
    }

    @Test("overflowing text scrolls the overflow plus a small trailing pad")
    func overflowingTextScrolls() throws {
        let plan = try #require(MarqueeMetrics.plan(textWidth: 500, viewportWidth: 300, pointsPerSecond: 50))
        #expect(plan.travel == 216) // (500 - 300) + 16pt trailing pad
        #expect(plan.duration == 216.0 / 50)
    }

    @Test("a non-positive scroll speed refuses to plan rather than divide by zero")
    func nonPositiveSpeedRefuses() {
        #expect(MarqueeMetrics.plan(textWidth: 500, viewportWidth: 300, pointsPerSecond: 0) == nil)
        #expect(MarqueeMetrics.plan(textWidth: 500, viewportWidth: 300, pointsPerSecond: -10) == nil)
    }

    // The follow marquee (2026-09-12): the caption keeps the word being spoken
    // inside a reading zone instead of bouncing at a fixed rate — Kev's
    // screenshot showed mid-word hard clips on both edges of a bouncing line.

    @Test("text that fits never scrolls, wherever the spoken word is")
    func followFittingTextStaysPut() {
        #expect(MarqueeMetrics.followOffset(wordEnd: 30, lineLength: 40, textWidth: 200, viewportWidth: 300) == 0)
        #expect(MarqueeMetrics.followOffset(wordEnd: 40, lineLength: 40, textWidth: 300, viewportWidth: 300) == 0)
    }

    @Test("the line holds at its start until the spoken word passes the reading zone")
    func followHoldsUntilTheWordCrossesTheZone() {
        // Word ends at 20% of a 600pt line = 120pt, inside a 300pt viewport's 72% zone (216pt).
        #expect(MarqueeMetrics.followOffset(wordEnd: 20, lineLength: 100, textWidth: 600, viewportWidth: 300) == 0)
    }

    @Test("past the zone the line scrolls so the word sits at the zone's edge")
    func followKeepsTheWordAtTheZoneEdge() {
        // Word ends at 50% of 600pt = 300pt; zone edge 216pt → scroll by 84pt.
        #expect(MarqueeMetrics.followOffset(wordEnd: 50, lineLength: 100, textWidth: 600, viewportWidth: 300) == -84)
    }

    @Test("the scroll never runs past the end of the text plus the trailing pad")
    func followClampsAtTheEnd() {
        // Word ends at 100%: 600pt against a 216pt zone would be -384; the
        // travel cap (600 - 300 + 16) is -316.
        #expect(MarqueeMetrics.followOffset(wordEnd: 100, lineLength: 100, textWidth: 600, viewportWidth: 300) == -316)
    }

    @Test("a degenerate line length or a word past the line is treated as the line's end")
    func followDegenerateInputs() {
        #expect(MarqueeMetrics.followOffset(wordEnd: 5, lineLength: 0, textWidth: 600, viewportWidth: 300) == -316)
        #expect(MarqueeMetrics.followOffset(wordEnd: 250, lineLength: 100, textWidth: 600, viewportWidth: 300) == -316)
        #expect(MarqueeMetrics.followOffset(wordEnd: -3, lineLength: 100, textWidth: 600, viewportWidth: 300) == 0)
    }
}

/// The drive loop's cadence (2026-09-12 thermal audit): the controller used to
/// poll the speech signal at 10 Hz for the app's whole lifetime. The signal is
/// `@Observable`, so the loop now WAITS on it and polls only while a hide
/// grace is pending — the one interval the state machine can't be woken for.
struct NotchHUDVisibilityCadenceTests {
    @Test("hidden and silent: nothing pending — the driver should sleep on the signal")
    func hiddenSilentIsNotPending() {
        let visibility = NotchHUDVisibility()
        #expect(!visibility.awaitsGrace)
    }

    @Test("shown and speaking: nothing pending — a change in the signal wakes the driver")
    func shownSpeakingIsNotPending() {
        var visibility = NotchHUDVisibility()
        _ = visibility.update(speaking: true, atSeconds: 0)
        #expect(!visibility.awaitsGrace)
    }

    @Test("shown and gone quiet: the hide grace is pending — the driver must tick on a clock")
    func shownQuietAwaitsGrace() {
        var visibility = NotchHUDVisibility(hideGraceSeconds: 0.7)
        _ = visibility.update(speaking: true, atSeconds: 0)
        _ = visibility.update(speaking: false, atSeconds: 0.1)
        #expect(visibility.awaitsGrace)
    }

    @Test("once the grace elapses and the HUD hides, nothing is pending again")
    func hiddenAfterGraceIsNotPending() {
        var visibility = NotchHUDVisibility(hideGraceSeconds: 0.7)
        _ = visibility.update(speaking: true, atSeconds: 0)
        _ = visibility.update(speaking: false, atSeconds: 0.1)
        _ = visibility.update(speaking: false, atSeconds: 0.9)
        #expect(!visibility.awaitsGrace)
    }

    @Test("speech resuming inside the grace clears the pending clock")
    func resumedSpeechClearsGrace() {
        var visibility = NotchHUDVisibility(hideGraceSeconds: 0.7)
        _ = visibility.update(speaking: true, atSeconds: 0)
        _ = visibility.update(speaking: false, atSeconds: 0.1)
        _ = visibility.update(speaking: true, atSeconds: 0.3)
        #expect(!visibility.awaitsGrace)
    }

    /// The Settings toggle is NOT an observed input of the drive loop (it is
    /// `@AppStorage`), so while speech is live the loop re-reads it on a short
    /// valve; idle, the valve is only a safety net (#293 review 7).
    @Test("while speech is live the wake valve is 1 s — a toggle flip mid-utterance shows or hides within a second")
    func speakingValveIsShort() {
        #expect(NotchHUDVisibility.wakeValve(speaking: true) == .seconds(1))
    }

    @Test("idle, the wake valve is the 30 s safety net — the next speech change wakes the loop by observation")
    func idleValveIsTheSafetyNet() {
        #expect(NotchHUDVisibility.wakeValve(speaking: false) == .seconds(30))
    }
}

/// One fox at a time (2026-10-01): the HUD is a second RealityView, and on
/// Kev's M1 Max the main window's own avatar already costs 18–54% CPU visible.
/// While that window is on screen it is the narration surface; the HUD is for
/// when you are elsewhere.
struct NotchHUDDemandTests {
    @Test("speaking with the main window off screen wants the HUD")
    func speakingElsewhereWantsHUD() {
        #expect(NotchHUDDemand.wantsHUD(enabled: true, speaking: true, mainWindowOnScreen: false))
    }

    @Test("speaking over a visible main window does not — one fox at a time")
    func visibleMainWindowSuppresses() {
        #expect(!NotchHUDDemand.wantsHUD(enabled: true, speaking: true, mainWindowOnScreen: true))
    }

    @Test("silence or the Settings toggle off never wants it")
    func silenceOrDisabledNever() {
        #expect(!NotchHUDDemand.wantsHUD(enabled: true, speaking: false, mainWindowOnScreen: false))
        #expect(!NotchHUDDemand.wantsHUD(enabled: false, speaking: true, mainWindowOnScreen: false))
    }

    @Test("the main window appearing mid-utterance hides the HUD after the usual grace")
    func windowAppearingMidUtteranceHidesWithGrace() {
        var visibility = NotchHUDVisibility()
        let demand = { (onScreen: Bool) in
            NotchHUDDemand.wantsHUD(enabled: true, speaking: true, mainWindowOnScreen: onScreen)
        }
        #expect(visibility.update(speaking: demand(false), atSeconds: 0) == .show)
        #expect(visibility.update(speaking: demand(true), atSeconds: 1.0) == nil)
        #expect(visibility.update(speaking: demand(true), atSeconds: 1.0 + visibility.hideGraceSeconds) == .hide)
    }

    /// Kev's log, 2026-12-27: 1.0 to 1.5 s of synthesis between the sentences of one answer, past the 0.7 s grace, so
    /// the HUD folded away and rebuilt its fox at every full stop.
    @Test("the gap between an answer's sentences keeps a shown HUD up, and never opens one")
    func sentenceGapKeepsTheHUD() {
        #expect(NotchHUDDemand.isSpeaking(utteranceActive: true, hudShown: false, answerStillSpoken: false))
        #expect(NotchHUDDemand.isSpeaking(utteranceActive: false, hudShown: true, answerStillSpoken: true))
        // Before the first word: the answer is on its way, but nobody is talking yet.
        #expect(!NotchHUDDemand.isSpeaking(utteranceActive: false, hudShown: false, answerStillSpoken: true))
        #expect(!NotchHUDDemand.isSpeaking(utteranceActive: false, hudShown: true, answerStillSpoken: false))
    }
}
