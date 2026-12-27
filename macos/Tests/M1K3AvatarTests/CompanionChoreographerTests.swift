//
//  CompanionChoreographerTests.swift
//  M1K3AvatarTests
//
//  Signed: Kev + claude-opus-5-5, 2026-10-01, Confidence 0.8, Prior: none (new file)
//  Review: Kev + claude-opus-5.5, 2026-12-05 — the fox sits and lies down (Android's schedule, Kev: "port
//  the new animations … over to iOS & Mac"); getting up from a posture takes the posture fade.
//  Review: Kev + claude-opus-5.5, 2026-12-06 — `sleepAfter` is `sitAfter` (20 s, every companion).
//  Review: Kev + antigravity, 2026-12-27 — #721 adds tests for `pocket(at:)` beat selection, waking a
//  sitting/lying companion over `ClipMapper.postureFade`, and resetting the sit clock. Confidence 0.85.
//

import M1K3Avatar
import Testing

/// The pure choreography layer: AvatarState + time + presence in, clip commands
/// out. RealityKit playback is verify-by-launch; every decision is pinned here.
struct CompanionChoreographerTests {
    /// A fixed-value RNG so fidget intervals are exact: 0 → 12 s, 1 → 25 s.
    private func make(
        _ dialect: CompanionDialect = .quaternius, random: Double = 0
    ) -> CompanionChoreographer {
        CompanionChoreographer(dialect: dialect, nextUnit: { random })
    }

    private func state(_ activity: AvatarActivity, _ emotion: AvatarEmotion = .neutral) -> AvatarState {
        AvatarState(emotion: emotion, activity: activity)
    }

    private func fade(_ gait: CompanionGait) -> Double {
        ClipMapper.crossfadeDuration(to: gait)
    }

    // MARK: - Reply streaming plays the move clip (the bug)

    @Test("generating plays the MOVE loop, not the react loop, with a one-shot beat first")
    func generatingBeatThenMove() {
        var c = make()
        _ = c.stateChanged(state(.thinking, .thinking), at: 0)
        let cmd = c.stateChanged(state(.generating, .excited), at: 1)
        #expect(cmd == .oneShot(clip: "Jump", thenLoop: "Walk", crossfade: fade(.react)))
    }

    @Test("after the beat finishes, the loop continues on the move clip")
    func beatFinishesIntoMove() {
        var c = make()
        _ = c.stateChanged(state(.thinking, .thinking), at: 0)
        _ = c.stateChanged(state(.generating, .excited), at: 1)
        #expect(c.oneShotFinished(at: 2) == .loop(clip: "Walk", crossfade: fade(.move)))
    }

    @Test("generating → speaking keeps walking: no restart, no second beat")
    func generatingToSpeakingIsQuiet() {
        var c = make()
        _ = c.stateChanged(state(.generating, .excited), at: 0)
        _ = c.oneShotFinished(at: 1)
        #expect(c.stateChanged(state(.speaking, .happy), at: 2) == nil)
    }

    @Test("a state change that keeps the same loop while a beat plays does not interrupt it")
    func beatSurvivesSameLoopChange() {
        var c = make()
        _ = c.stateChanged(state(.generating, .excited), at: 0) // beat
        #expect(c.stateChanged(state(.speaking, .happy), at: 0.3) == nil)
    }

    @Test("a state change to a different loop interrupts the beat")
    func beatInterruptedByDifferentLoop() {
        var c = make()
        _ = c.stateChanged(state(.generating, .excited), at: 0)
        #expect(c.stateChanged(.idle, at: 0.3) == .loop(clip: "Idle_A", crossfade: fade(.rest)))
    }

    @Test("react beat then move loop, per dialect")
    func beatAndMovePerDialect() {
        let expected: [(CompanionDialect, String, String)] = [
            (.quaternius, "Jump", "Walk"), (.fox, "Run", "Walk"),
            (.aquatic, "Fly", "Swim"), (.avian, "Jump", "Fly"),
        ]
        for (dialect, beat, move) in expected {
            var c = make(dialect)
            #expect(
                c.stateChanged(state(.generating, .excited), at: 0)
                    == .oneShot(clip: beat, thenLoop: move, crossfade: fade(.react)),
                "\(dialect)"
            )
        }
    }

    // MARK: - Explicit emotions → clips

    @Test("sad and angry loop the distress clip; fox falls back to Run")
    func distressEmotions() {
        for emotion in [AvatarEmotion.sad, .angry] {
            var c = make()
            #expect(c.stateChanged(state(.idle, emotion), at: 0) == .loop(clip: "Fear", crossfade: fade(.distress)))
            var fox = make(.fox)
            #expect(fox.stateChanged(state(.idle, emotion), at: 0) == .loop(clip: "Run", crossfade: fade(.distress)))
        }
    }

    @Test("error activity shows distress")
    func errorIsDistress() {
        var c = make()
        #expect(c.stateChanged(.error, at: 0) == .loop(clip: "Fear", crossfade: fade(.distress)))
    }

    @Test("sleepy at idle loops Sit, the fox's own Sit included")
    func sleepyEmotion() {
        var c = make()
        #expect(c.stateChanged(state(.idle, .sleepy), at: 0) == .loop(clip: "Sit", crossfade: fade(.sleepy)))
        var fox = make(.fox)
        #expect(fox.stateChanged(state(.idle, .sleepy), at: 0) == .loop(clip: "Sit", crossfade: fade(.sleepy)))
    }

    @Test("surprised is a react one-shot back to the rest loop")
    func surprisedOneShot() {
        var c = make()
        #expect(
            c.stateChanged(state(.idle, .surprised), at: 0)
                == .oneShot(clip: "Jump", thenLoop: "Idle_A", crossfade: fade(.react))
        )
    }

    @Test("love is a Clicked one-shot; the fox falls back to its react clip")
    func loveOneShot() {
        var c = make()
        #expect(
            c.stateChanged(state(.idle, .love), at: 0)
                == .oneShot(clip: "Clicked", thenLoop: "Idle_A", crossfade: fade(.affection))
        )
        var fox = make(.fox)
        #expect(
            fox.stateChanged(state(.idle, .love), at: 0)
                == .oneShot(clip: "Run", thenLoop: "Survey", crossfade: fade(.affection))
        )
    }

    @Test("a sparkle (excited at idle) is a react one-shot, once")
    func excitedSparkle() {
        var c = make()
        #expect(
            c.stateChanged(state(.idle, .excited), at: 0)
                == .oneShot(clip: "Jump", thenLoop: "Idle_A", crossfade: fade(.react))
        )
        #expect(c.stateChanged(state(.idle, .excited), at: 1) == nil) // unchanged state, no replay
    }

    @Test("happy, neutral and thinking keep the activity-driven loop")
    func calmEmotionsFollowActivity() {
        for emotion in [AvatarEmotion.happy, .neutral, .thinking] {
            var c = make()
            #expect(c.stateChanged(state(.speaking, emotion), at: 0) == .loop(clip: "Walk", crossfade: fade(.move)))
        }
    }

    @Test("an explicit distress emotion suppresses the answer-landing beat")
    func distressSuppressesBeat() {
        var c = make()
        _ = c.stateChanged(state(.thinking, .sad), at: 0)
        #expect(c.stateChanged(state(.generating, .sad), at: 1) == nil) // still Fear
    }

    // MARK: - Idle life

    @Test("at rest, a fidget one-shot fires after the randomised interval, then returns to rest")
    func fidgetFires() {
        var c = make(random: 0) // 12 s
        _ = c.stateChanged(.idle, at: 0)
        #expect(c.nextWake == 12)
        #expect(c.tick(at: 11.9) == nil)
        #expect(c.tick(at: 12) == .oneShot(clip: "Idle_B", thenLoop: "Idle_A", crossfade: fade(.fidget)))
        #expect(c.nextWake == nil) // nothing scheduled while the one-shot plays
        #expect(c.oneShotFinished(at: 14) == .loop(clip: "Idle_A", crossfade: fade(.rest)))
        // The next fidget would be at 26, but the sit (20 s, every companion since 2026-12-06) comes first.
        #expect(c.nextWake == CompanionChoreographer.sitAfter)
    }

    @Test("the RNG sets the interval between 12 and 25 seconds; a wait longer than the sit's never fidgets")
    func fidgetIntervalRange() {
        #expect(CompanionChoreographer.fidgetInterval == 12 ... 25)
        var low = make(random: 0)
        _ = low.stateChanged(.idle, at: 100)
        #expect(low.nextWake == 112)
        var mid = make(random: 0.5)
        _ = mid.stateChanged(.idle, at: 100)
        #expect(mid.nextWake == 118.5)
        var high = make(random: 1) // 25 s: the sit, at 20, comes first
        _ = high.stateChanged(.idle, at: 100)
        #expect(high.nextWake == 100 + CompanionChoreographer.sitAfter)
        #expect(high.tick(at: 120) == .loop(clip: "Sit", crossfade: ClipMapper.postureFade))
    }

    @Test("a quiet spell settles into Sit, and stays there")
    func settlesToSit() {
        var c = make(random: 0) // a fidget at 12 s, then the sit at 20
        _ = c.stateChanged(.idle, at: 0)
        var now = 0.0
        var sat: Double?
        var fidgets = 0
        while let wake = c.nextWake, now < 400 {
            now = wake
            switch c.tick(at: now) {
            case let .loop(clip, _)?:
                #expect(clip == "Sit")
                sat = now
            case .oneShot?:
                fidgets += 1
                _ = c.oneShotFinished(at: now + 1)
            case nil: break
            }
            if sat != nil { break }
        }
        #expect(fidgets == 1)
        #expect(sat == CompanionChoreographer.sitAfter)
        #expect(c.nextWake == nil) // asleep: nothing more to schedule
    }

    @Test("a fidget still playing when the sit falls due finishes first, then it sits")
    func fidgetThenSit() {
        var c = make(random: 0.5) // a fidget at 18.5 s, running past the 20 s sit
        _ = c.stateChanged(.idle, at: 0)
        #expect(c.tick(at: 18.5) == .oneShot(clip: "Idle_B", thenLoop: "Idle_A", crossfade: fade(.fidget)))
        #expect(c.nextWake == nil)
        #expect(c.tick(at: 20) == nil) // never cuts into the fidget
        #expect(c.oneShotFinished(at: 21) == .loop(clip: "Idle_A", crossfade: fade(.rest)))
        #expect(c.nextWake == CompanionChoreographer.sitAfter) // already due: the view ticks at once
        #expect(c.tick(at: 21) == .loop(clip: "Sit", crossfade: ClipMapper.postureFade))
    }

    @Test("a beat on a standing companion starts the wait to sit over, as on Android")
    func beatRestartsTheWait() {
        var c = make(random: 0)
        _ = c.stateChanged(.idle, at: 0)
        let beat = c.stateChanged(state(.idle, .excited), at: 18) // a sparkle, just before the sit
        #expect(beat != nil)
        _ = c.oneShotFinished(at: 19)
        #expect(c.tick(at: 20) == nil) // it does not land and sit straight down
        #expect(c.nextWake == 31) // the next fidget, 12 s after the beat ended; the sit is due at 38
        _ = c.stateChanged(.idle, at: 19.5) // the emotion fades back: still resting, no new beat
        var sat: Double?
        for _ in 0 ..< 10 {
            guard sat == nil, let wake = c.nextWake else { break }
            switch c.tick(at: wake) {
            case .oneShot?: _ = c.oneShotFinished(at: wake + 1)
            case let .loop(clip, _)?: if clip == "Sit" { sat = wake }
            case nil: break
            }
        }
        #expect(sat == 18 + CompanionChoreographer.sitAfter)
    }

    @Test("activity wakes the sleeper into the right loop; going idle again re-arms")
    func wakesOnActivity() {
        var c = make(random: 0)
        _ = c.stateChanged(.idle, at: 0)
        _ = c.tick(at: 130) // well past sitAfter → Sit
        // Getting up moves the whole body: the posture fade, not the alert snap.
        let getUp = c.stateChanged(state(.listening, .thinking), at: 200)
        #expect(getUp == .loop(clip: "Idle_B", crossfade: ClipMapper.postureFade))
        #expect(c.stateChanged(.idle, at: 210) == .loop(clip: "Idle_A", crossfade: fade(.rest)))
        #expect(c.nextWake == 222)
    }

    @Test("paused or unmounted: no fidget schedule, no commands; resuming re-arms from now")
    func presenceGatesTimers() {
        var c = make(random: 0)
        _ = c.stateChanged(.idle, at: 0)
        c.presenceChanged(.paused, at: 5)
        #expect(c.nextWake == nil)
        #expect(c.tick(at: 500) == nil)
        c.presenceChanged(.unmounted, at: 6)
        #expect(c.nextWake == nil)
        c.presenceChanged(.animating, at: 1000)
        #expect(c.nextWake == 1012) // paused time counts toward neither fidget nor sleep
    }

    @Test("no fidgets while active, listening, or distressed")
    func noFidgetWhenBusy() {
        for s in [state(.thinking, .thinking), state(.generating, .happy), .error, state(.idle, .sad)] {
            var c = make()
            _ = c.stateChanged(s, at: 0)
            _ = c.oneShotFinished(at: 1)
            #expect(c.nextWake == nil, "\(s)")
        }
    }

    @Test("fox: no fidget, but it sits after 20 quiet seconds and lies down after 75")
    func foxSitsThenLies() {
        var c = make(.fox, random: 0)
        _ = c.stateChanged(.idle, at: 0)
        #expect(c.nextWake == 20) // no fidget clip: the only wake is the sit
        #expect(c.tick(at: 19) == nil)
        #expect(c.tick(at: 20) == .loop(clip: "Sit", crossfade: ClipMapper.postureFade))
        #expect(c.nextWake == 75)
        #expect(c.tick(at: 75) == .loop(clip: "Lie", crossfade: ClipMapper.postureFade))
        #expect(c.nextWake == nil) // lying down: nothing more to schedule
    }

    @Test("fox gets up from lying the moment M1K3 does anything, with the posture fade")
    func foxGetsUp() {
        var c = make(.fox, random: 0)
        _ = c.stateChanged(.idle, at: 0)
        _ = c.tick(at: 20)
        _ = c.tick(at: 75)
        let getUp = c.stateChanged(state(.listening, .thinking), at: 80)
        #expect(getUp == .loop(clip: "Survey", crossfade: ClipMapper.postureFade))
        #expect(c.stateChanged(.idle, at: 90) == nil) // Survey again: already playing
        #expect(c.nextWake == 110) // the wait starts over
    }

    @Test("a hidden sitting fox keeps the sitting it has done; hidden time does not count")
    func hiddenTimeDoesNotCountWhileSitting() {
        var c = make(.fox, random: 0)
        _ = c.stateChanged(.idle, at: 0)
        _ = c.tick(at: 20) // sits
        c.presenceChanged(.paused, at: 70) // 50 of its 55 sitting seconds done
        #expect(c.nextWake == nil)
        c.presenceChanged(.unmounted, at: 80) // still hidden: the hide began at 70
        c.presenceChanged(.animating, at: 500)
        #expect(c.nextWake == 505)
    }

    @Test("a lying fox brought back into view stays lying, with nothing to schedule")
    func lyingStaysLyingAcrossAHide() {
        var c = make(.fox, random: 0)
        _ = c.stateChanged(.idle, at: 0)
        _ = c.tick(at: 20)
        _ = c.tick(at: 75)
        c.presenceChanged(.paused, at: 80)
        c.presenceChanged(.animating, at: 500)
        #expect(c.nextWake == nil)
        #expect(c.tick(at: 600) == nil)
    }

    @Test("getting up from a Sit the sleepy emotion caused takes the posture fade too")
    func sleepyEmotionGetsUpSlowly() {
        for (dialect, alert) in [(CompanionDialect.fox, "Survey"), (.quaternius, "Idle_B")] {
            var c = make(dialect)
            _ = c.stateChanged(state(.idle, .sleepy), at: 0)
            let up = c.stateChanged(state(.listening, .thinking), at: 5)
            #expect(up == .loop(clip: alert, crossfade: ClipMapper.postureFade), "\(dialect)")
        }
        var c = make(.fox)
        _ = c.stateChanged(state(.idle, .sleepy), at: 0)
        #expect(c.stateChanged(.idle, at: 5) == .loop(clip: "Survey", crossfade: ClipMapper.postureFade))
    }

    @Test("a beat while lying is a wake-up: it rises slowly, then rests standing, and the wait starts over")
    func beatWakesALyingFox() {
        var c = make(.fox, random: 0)
        _ = c.stateChanged(.idle, at: 0)
        _ = c.tick(at: 20)
        _ = c.tick(at: 75)
        let beat = c.stateChanged(state(.idle, .excited), at: 80) // a sparkle
        #expect(beat == .oneShot(clip: "Run", thenLoop: "Survey", crossfade: ClipMapper.postureFade))
        #expect(c.oneShotFinished(at: 81) == .loop(clip: "Survey", crossfade: fade(.rest)))
        #expect(c.nextWake == 100) // sits again 20 s after the wake-up at 80, not straight away
    }

    @Test("an answer landing on a sitting fox gets it up slowly into the move loop")
    func answerWakesASittingFox() {
        var c = make(.fox, random: 0)
        _ = c.stateChanged(.idle, at: 0)
        _ = c.tick(at: 20)
        let beat = c.stateChanged(state(.generating, .excited), at: 30)
        #expect(beat == .oneShot(clip: "Run", thenLoop: "Walk", crossfade: ClipMapper.postureFade))
    }

    @Test("a companion with no Lie clip sits and stays sitting")
    func noLieClipStaysSitting() {
        var c = make(random: 1)
        _ = c.stateChanged(.idle, at: 0)
        _ = c.tick(at: CompanionChoreographer.sitAfter)
        #expect(c.nextWake == nil)
        #expect(c.tick(at: 10000) == nil)
    }

    // MARK: - Zoomies (a hard flick on the turntable)

    @Test("zoomies get a lying fox up and running, slowly up, then back to rest; the wait starts after the run")
    func zoomiesFromLying() {
        var c = make(.fox, random: 0)
        _ = c.stateChanged(.idle, at: 0)
        _ = c.tick(at: 20)
        _ = c.tick(at: 75)
        #expect(c.zoom(at: 80) == .loop(clip: "Run", crossfade: ClipMapper.postureFade))
        let end = 80 + CompanionChoreographer.zoomSeconds
        #expect(c.nextWake == end)
        #expect(c.tick(at: end - 0.1) == nil)
        #expect(c.tick(at: end) == .loop(clip: "Survey", crossfade: fade(.rest)))
        #expect(c.nextWake == end + 20)
    }

    @Test("zoomies on a standing companion snap into its react clip")
    func zoomiesFromRest() {
        var fox = make(.fox)
        _ = fox.stateChanged(.idle, at: 0)
        #expect(fox.zoom(at: 1) == .loop(clip: "Run", crossfade: fade(.react)))
        var gecko = make(.quaternius)
        _ = gecko.stateChanged(.idle, at: 0)
        #expect(gecko.zoom(at: 1) == .loop(clip: "Jump", crossfade: fade(.react)))
    }

    @Test("zoomies while it speaks run, then go back to the move loop")
    func zoomiesWhileSpeaking() {
        var c = make(.fox)
        _ = c.stateChanged(state(.speaking, .happy), at: 0)
        _ = c.oneShotFinished(at: 0.5)
        _ = c.zoom(at: 1)
        let end = 1 + CompanionChoreographer.zoomSeconds
        #expect(c.nextWake == end)
        #expect(c.tick(at: end) == .loop(clip: "Walk", crossfade: fade(.move)))
        #expect(c.nextWake == nil)
    }

    @Test("a state change during zoomies ends them with the new state's loop")
    func stateChangeEndsZoomies() {
        var c = make(.fox, random: 0)
        _ = c.stateChanged(.idle, at: 0)
        _ = c.zoom(at: 1)
        #expect(c.stateChanged(state(.listening, .thinking), at: 2) == .loop(clip: "Survey", crossfade: fade(.alert)))
        #expect(c.nextWake == nil)
    }

    @Test("no zoomies while paused; a run cut short by a pause ends when it is shown again")
    func zoomiesAndPresence() {
        var c = make(.fox, random: 0)
        _ = c.stateChanged(.idle, at: 0)
        c.presenceChanged(.paused, at: 1)
        #expect(c.zoom(at: 2) == nil)
        c.presenceChanged(.animating, at: 3)
        _ = c.zoom(at: 4)
        c.presenceChanged(.paused, at: 5)
        #expect(c.nextWake == nil)
        c.presenceChanged(.animating, at: 100)
        #expect(c.nextWake == 4 + CompanionChoreographer.zoomSeconds) // already due: back to rest at once
        #expect(c.tick(at: 100) == .loop(clip: "Survey", crossfade: fade(.rest)))
    }

    @Test("a second hard flick during zoomies runs them longer without restarting the clip")
    func zoomExtends() {
        var c = make(.fox)
        _ = c.stateChanged(.idle, at: 0)
        _ = c.zoom(at: 1)
        #expect(c.zoom(at: 2) == nil)
        #expect(c.nextWake == 2 + CompanionChoreographer.zoomSeconds)
    }

    @Test("zoomies end a beat in flight: its late finish changes nothing")
    func zoomEndsABeat() {
        var c = make(.fox)
        _ = c.stateChanged(.idle, at: 0)
        _ = c.stateChanged(state(.idle, .surprised), at: 1) // a react one-shot
        _ = c.zoom(at: 1.2)
        #expect(c.oneShotFinished(at: 1.5) == nil)
    }

    @Test("zoomies from a sleepy sit get up slowly, and settle back into the sit slowly")
    func zoomFromSleepyEmotion() {
        var c = make(.fox)
        _ = c.stateChanged(state(.idle, .sleepy), at: 0)
        #expect(c.zoom(at: 1) == .loop(clip: "Run", crossfade: ClipMapper.postureFade))
        #expect(c.tick(at: 1 + CompanionChoreographer.zoomSeconds) == .loop(clip: "Sit", crossfade: ClipMapper.postureFade))
    }

    @Test("a stale finish with nothing playing is ignored")
    func staleFinishIgnored() {
        var c = make()
        #expect(c.oneShotFinished(at: 1) == nil)
    }

    // MARK: - Invariant: only bundled clips are ever emitted

    @Test("every command names a clip its companion ships")
    func commandsAreBundled() {
        let states: [AvatarState] = AvatarActivity.allCases.flatMap { a in
            AvatarEmotion.allCases.map { AvatarState(emotion: $0, activity: a) }
        }
        for spec in CompanionSpec.all {
            var c = CompanionChoreographer(dialect: spec.dialect, nextUnit: { 0.5 })
            func check(_ cmd: CompanionChoreographer.Command?) {
                switch cmd {
                case let .loop(clip, _)?:
                    #expect(spec.clips.contains(clip), "\(spec.id) \(clip)")
                case let .oneShot(clip, then, _)?:
                    #expect(spec.clips.contains(clip), "\(spec.id) \(clip)")
                    #expect(spec.clips.contains(then), "\(spec.id) \(then)")
                case nil: break
                }
            }
            var now = 0.0
            for s in states {
                now += 300
                check(c.stateChanged(s, at: now))
                check(c.oneShotFinished(at: now + 0.5))
                check(c.tick(at: now + 200))
            }
            // Lie is reachable, and named only where it is bundled.
            var rest = CompanionChoreographer(dialect: spec.dialect, nextUnit: { 0.5 })
            _ = rest.stateChanged(.idle, at: 0)
            var lieSeen = false
            for _ in 0 ..< 50 {
                guard let wake = rest.nextWake else { break }
                let cmd = rest.tick(at: wake)
                check(cmd)
                if case .loop("Lie", _)? = cmd { lieSeen = true }
                if case .oneShot? = cmd { check(rest.oneShotFinished(at: wake + 1)) }
            }
            #expect(lieSeen == (spec.dialect == .fox), "\(spec.id)")
            // Zoomies name only bundled clips, going and coming back.
            check(rest.zoom(at: 10000))
            check(rest.tick(at: 10000 + CompanionChoreographer.zoomSeconds))
            // Pocketing beats also name only bundled clips.
            check(rest.pocket(at: 10100))
            check(rest.oneShotFinished(at: 10101))
        }
    }

    @Test("pocket(at:) wakes a sitting fox over postureFade, respects paused/error, and returns to rest")
    func pocketBeatLifecycle() {
        var fox = make(.fox)
        _ = fox.stateChanged(.idle, at: 0)
        // Advance past sitAfter (20 s) so the fox sits.
        _ = fox.tick(at: CompanionChoreographer.sitAfter + 1)
        let cmd = fox.pocket(at: CompanionChoreographer.sitAfter + 2)
        let restClip = CompanionDialect.fox.clipName(for: .rest)
        #expect(cmd == .oneShot(clip: "Run", thenLoop: restClip, crossfade: ClipMapper.postureFade))
        let settled = fox.oneShotFinished(at: CompanionChoreographer.sitAfter + 3)
        #expect(settled == .loop(clip: restClip, crossfade: fade(.rest)))

        var paused = make()
        _ = paused.stateChanged(.idle, at: 0)
        paused.presenceChanged(.paused, at: 1)
        #expect(paused.pocket(at: 2) == nil)

        var err = make()
        _ = err.stateChanged(.error, at: 0)
        #expect(err.pocket(at: 1) == nil)
    }
}
