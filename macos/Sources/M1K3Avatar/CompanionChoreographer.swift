//
//  CompanionChoreographer.swift
//  M1K3Avatar
//
//  The pure brain behind a 3D companion's body language. AvatarState changes,
//  elapsed time and surface presence go in; `.loop` / `.oneShot` clip commands
//  come out. The view (CompanionAvatarView.sync) only executes them.
//
//  Why it exists: the old state→clip map was a single "which loop" lookup, so a
//  streaming reply (derived emotion .excited) looped Jump/Run for the whole
//  answer and the move clip, Sit, Clicked and Fear were effectively dead —
//  Kev: "only really see 2/3". The fixes live here:
//   1. Loops follow the ACTIVITY (generating/speaking → the dialect's move
//      clip); the react clip is a one-shot BEAT when the answer starts landing.
//   2. Idle life: a fidget one-shot 12–25 s apart (one at most before the sit), then Sit after a quiet spell
//      (20 s, the dialect's `restSchedule`), then for the
//      fox Lie, until the next activity or beat.
//   3. Explicit emotions get clips: sad/angry → distress loop, sleepy → Sit
//      loop, surprised / sparkle → react one-shot, love → Clicked one-shot.
//
//  Time is passed IN (`at now`, seconds on any monotonic clock) and randomness
//  is injected (`nextUnit`, 0…1), so every rule is a plain test. Idle timers
//  run only while the surface is `.animating` and resting — `nextWake` is nil
//  otherwise, so the view arms ONE sleeping task (never a per-frame clock) and
//  a hidden/paused companion costs nothing (the 2026-09-12 thermal audit).
//
//  Signed: Kev + claude-opus-5-5, 2026-10-01, Confidence 0.75 (rules pinned in
//  CompanionChoreographerTests; how it FEELS — beat length, fidget cadence — is
//  verify-by-launch), Prior: none (new file)
//  Review: Kev + claude-opus-5.5, 2026-12-05 — Kev: "port the new animations … over to iOS & Mac". Rest
//  is two stages now, timed by the dialect (`restSchedule`): sit, then lie down (the fox, at 20 s and
//  75 s as on Android; the others sit at 120 s and have no Lie). Sitting down, lying down and getting up
//  take `ClipMapper.postureFade`. A sitting companion hidden and shown again counts only shown time
//  toward lying down. Confidence 0.8 (rules pinned; the feel is verify-by-launch).
//  Review: Kev + claude-opus-5.5, 2026-12-05 (pre-push review fold) — three fixes: getting up from a Sit
//  the sleepy EMOTION caused also takes the posture fade (it is read off the loop gait, not `sleeping`);
//  a beat on a sitting or lying companion is a wake-up, as on Android (FoxChoreography): it rises over
//  the posture fade, comes back to its rest clip and the wait starts over (it used to swing up in 0.15 s
//  and drop straight back down); and a hide while sitting keeps the sitting done before it (it was
//  reset). Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-12-05 — zoomies, for the turntable: a hard flick (`zoom`) runs the
//  dialect's react clip for `zoomSeconds`, whatever M1K3 is doing, then back to the state's loop. It gets
//  a resting companion up (the posture fade) and the rest wait starts after the run. No zoomies while
//  paused; a state change ends them. A second flick during zoomies runs them longer without restarting the clip.
//  Confidence 0.8.
//  Review: Kev + claude-opus-5.5, 2026-12-06 — Kev took "the others sit at 20 s too, no Lie": they share the
//  fox's sit timing, and `sleepAfter` (which never meant sleep) is `sitAfter`. A beat on a standing companion
//  now restarts the wait too, as Android does (the pre-push review: a sparkle just before 20 s would land
//  and sit at once). With a 20 s sit and 12–25 s fidgets, the others fidget at most once before sitting.
//  Confidence 0.85.
//  Review: Kev + antigravity, 2026-12-27 — #721 `pocket(at:)`: one-shot affection/react beat that wakes a
//  resting companion over `ClipMapper.postureFade` and restarts its sit clock. Confidence 0.85.

public struct CompanionChoreographer {
    public enum Command: Equatable, Sendable {
        /// Crossfade to `clip` and repeat it.
        case loop(clip: String, crossfade: Double)
        /// Play `clip` once, then crossfade to `thenLoop` (the view calls
        /// `oneShotFinished` when it completes and executes what comes back).
        case oneShot(clip: String, thenLoop: String, crossfade: Double)
    }

    /// Quiet seconds at rest before any companion settles into Sit (`CompanionDialect.restSchedule`):
    /// Android's fox timing, for every companion since 2026-12-06 (it was two minutes).
    public static let sitAfter: Double = 20
    /// How long a hard flick's zoomies run: about two of the fox's strides (Android's 2.25 s).
    public static let zoomSeconds: Double = 2.25
    /// Fidget cadence, seconds: `nextUnit` 0 → min, 1 → max.
    public static let fidgetInterval: ClosedRange<Double> = 12 ... 25

    private let dialect: CompanionDialect
    private let nextUnit: () -> Double

    private var state: AvatarState = .idle
    private var presence: AvatarPresence = .animating
    /// The loop that is (or, after a one-shot ends, will be) playing.
    private var targetLoop: String
    private var oneShotActive = false
    /// Settled into Sit after a quiet spell (`restSchedule.sitAfter`). Sitting, not sleep: the name is older.
    private var sleeping = false
    /// Settled further, lying down (only while `sleeping`).
    private var lying = false
    private var wasResting = true
    private var restingSince: Double = 0
    private var nextFidgetAt: Double = 0
    /// Zoomies are running until then (a hard flick on the turntable).
    private var zoomUntil: Double?
    /// When the surface stopped animating, so a sitting companion can carry its sitting time over.
    private var hiddenAt: Double?
    private var started = false

    public init(dialect: CompanionDialect, nextUnit: @escaping () -> Double) {
        self.dialect = dialect
        self.nextUnit = nextUnit
        targetLoop = dialect.clipName(for: .rest) // the view starts every creature on its rest clip
    }

    // MARK: - Inputs

    /// The avatar state changed (or the view is syncing to the current one —
    /// an unchanged state is a no-op, so calling every update is fine).
    public mutating func stateChanged(_ new: AvatarState, at now: Double) -> Command? {
        guard new != state || !started else { return nil }
        let old = state
        let oldGait = currentLoopGait()
        zoomUntil = nil // the state's own loop takes over
        let firstSync = !started
        started = true
        state = new

        let resting = Self.isResting(new)
        if resting, !wasResting || firstSync { armRest(at: now) }
        if !resting {
            sleeping = false
            lying = false
        }
        wasResting = resting

        let beat = beatClip(from: old, to: new)
        if beat != nil, resting {
            // A beat is a wake-up (Android's FoxChoreography): up if it was down, and the wait to
            // sit starts over either way, so a sparkle at 19 s doesn't land and sit straight down.
            sleeping = false
            lying = false
            armRest(at: now)
        }
        // Sitting or lying, by the timer or the sleepy emotion, and now not: the whole body moves.
        let gettingUp = Self.isPosture(oldGait) && !Self.isPosture(currentLoopGait())
        let desired = desiredLoop()
        if let beat {
            oneShotActive = true
            targetLoop = desired
            return .oneShot(clip: beat.clip, thenLoop: desired, crossfade: gettingUp ? ClipMapper.postureFade : beat.fade)
        }
        guard desired != targetLoop else { return nil }
        // A different loop wins over a beat in flight (error, back to idle…).
        oneShotActive = false
        targetLoop = desired
        let fade = gettingUp ? ClipMapper.postureFade : ClipMapper.crossfadeDuration(to: currentLoopGait())
        return .loop(clip: desired, crossfade: fade)
    }

    /// The scheduled wake (`nextWake`) arrived. Returns the fidget, the settle
    /// into Sit, or the further settle into Lie; nil when nothing is due or the
    /// surface isn't live.
    public mutating func tick(at now: Double) -> Command? {
        if let until = zoomUntil {
            guard presence == .animating, now >= until else { return nil }
            zoomUntil = nil
            targetLoop = desiredLoop()
            return .loop(clip: targetLoop, crossfade: ClipMapper.crossfadeDuration(to: currentLoopGait()))
        }
        guard presence == .animating, !oneShotActive, !lying, Self.isResting(state) else { return nil }
        let schedule = dialect.restSchedule
        if sleeping {
            guard let lieAfter = schedule.lieAfter, canLie, now - restingSince >= lieAfter else { return nil }
            lying = true
            targetLoop = dialect.clipName(for: .lie)
            return .loop(clip: targetLoop, crossfade: ClipMapper.postureFade)
        }
        let sit = dialect.clipName(for: .sleepy)
        if now - restingSince >= schedule.sitAfter, canSit {
            sleeping = true
            targetLoop = sit
            return .loop(clip: sit, crossfade: ClipMapper.postureFade)
        }
        guard now >= nextFidgetAt, let fidget = fidgetClip else { return nil }
        oneShotActive = true
        nextFidgetAt = now + interval()
        return .oneShot(clip: fidget, thenLoop: targetLoop, crossfade: ClipMapper.crossfadeDuration(to: .fidget))
    }

    /// The running one-shot completed (the view guards against stale completions
    /// from interrupted clips). Returns the loop to settle back onto.
    public mutating func oneShotFinished(at now: Double) -> Command? {
        guard oneShotActive else { return nil }
        oneShotActive = false
        if Self.isResting(state), !sleeping { nextFidgetAt = now + interval() }
        return .loop(clip: targetLoop, crossfade: ClipMapper.crossfadeDuration(to: currentLoopGait()))
    }

    /// A hard flick on the turntable: run the react clip for `zoomSeconds`, whatever M1K3 is
    /// doing. A sitting or lying companion gets up (the posture fade). Nil while paused.
    public mutating func zoom(at now: Double) -> Command? {
        guard presence == .animating else { return nil }
        if zoomUntil != nil {
            // Already running: run longer, without restarting the clip (a hitch).
            zoomUntil = now + Self.zoomSeconds
            if Self.isResting(state) { armRest(at: now + Self.zoomSeconds) }
            return nil
        }
        let wasPosture = Self.isPosture(currentLoopGait())
        sleeping = false
        lying = false
        oneShotActive = false
        let end = now + Self.zoomSeconds
        zoomUntil = end
        if Self.isResting(state) { armRest(at: end) } // the wait to sit starts after the run
        targetLoop = dialect.clipName(for: .react)
        let fade = wasPosture ? ClipMapper.postureFade : ClipMapper.crossfadeDuration(to: .react)
        return .loop(clip: targetLoop, crossfade: fade)
    }

    /// Play the one-shot "tuck a memory away" beat (#721), waking a sitting or
    /// lying companion smoothly over `postureFade`. No-op while paused or in error.
    public mutating func pocket(at now: Double) -> Command? {
        guard presence == .animating, ClipMapper.gait(for: state) != .distress else { return nil }
        let oldGait = currentLoopGait()
        let resting = Self.isResting(state)
        if resting {
            sleeping = false
            lying = false
            armRest(at: now)
        }
        let gettingUp = Self.isPosture(oldGait) && !Self.isPosture(currentLoopGait())
        let affection = dialect.clipName(for: .affection)
        let usesAffection = affection != dialect.clipName(for: .rest)
        let clip = usesAffection ? affection : dialect.clipName(for: .react)
        let fade = gettingUp
            ? ClipMapper.postureFade
            : ClipMapper.crossfadeDuration(to: usesAffection ? .affection : .react)
        oneShotActive = true
        targetLoop = desiredLoop()
        return .oneShot(clip: clip, thenLoop: targetLoop, crossfade: fade)
    }

    /// The surface went live / paused / unmounted. Only `.animating` runs idle
    /// timers; coming back re-arms from `now` so hidden time never counts as
    /// quiet time (and a long-hidden companion doesn't fidget the instant it shows).
    public mutating func presenceChanged(_ new: AvatarPresence, at now: Double) {
        guard new != presence else { return }
        let was = presence
        presence = new
        if was == .animating { hiddenAt = now }
        guard new == .animating else { return }
        let hidden = hiddenAt.map { now - $0 } ?? 0
        hiddenAt = nil
        guard Self.isResting(state) else { return }
        if !sleeping {
            armRest(at: now)
        } else if !lying {
            // Sitting, back in view: the sitting done before the hide still counts, the hide does not.
            restingSince += hidden
        }
    }

    // MARK: - Output

    /// When the view should next call `tick`, or nil for "no timer": paused,
    /// unmounted, busy, mid one-shot, asleep, or a dialect with nothing to do.
    public var nextWake: Double? {
        if let zoomUntil { return presence == .animating ? zoomUntil : nil }
        guard presence == .animating, !oneShotActive, !lying, Self.isResting(state) else { return nil }
        let schedule = dialect.restSchedule
        if sleeping {
            guard let lieAfter = schedule.lieAfter, canLie else { return nil }
            return restingSince + lieAfter
        }
        var wakes: [Double] = []
        if fidgetClip != nil { wakes.append(nextFidgetAt) }
        if canSit { wakes.append(restingSince + schedule.sitAfter) }
        return wakes.min()
    }

    // MARK: - Rules

    private static func isResting(_ state: AvatarState) -> Bool {
        ClipMapper.gait(for: state) == .rest
    }

    /// Sitting or lying down: leaving one moves the whole body.
    private static func isPosture(_ gait: CompanionGait) -> Bool {
        gait == .sleepy || gait == .lie
    }

    /// The dialect has a sit distinct from its rest clip.
    private var canSit: Bool {
        dialect.clipName(for: .sleepy) != dialect.clipName(for: .rest)
    }

    /// The dialect has a lie distinct from its sit clip.
    private var canLie: Bool {
        dialect.clipName(for: .lie) != dialect.clipName(for: .sleepy)
    }

    private var fidgetClip: String? {
        let clip = dialect.clipName(for: .fidget)
        return clip == dialect.clipName(for: .rest) ? nil : clip
    }

    private func interval() -> Double {
        let unit = min(max(nextUnit(), 0), 1)
        return Self.fidgetInterval.lowerBound + unit * (Self.fidgetInterval.upperBound - Self.fidgetInterval.lowerBound)
    }

    private mutating func armRest(at now: Double) {
        restingSince = now
        nextFidgetAt = now + interval()
    }

    private func currentLoopGait() -> CompanionGait {
        zoomUntil != nil ? .react : lying ? .lie : sleeping ? .sleepy : ClipMapper.gait(for: state)
    }

    private func desiredLoop() -> String {
        dialect.clipName(for: currentLoopGait())
    }

    /// The one-shot (if any) this transition earns. Derived emotions never
    /// qualify — `.excited` under generating/speaking is `fromActivity`'s doing;
    /// the answer-landing beat comes from the ACTIVITY change instead.
    private func beatClip(from old: AvatarState, to new: AvatarState) -> (clip: String, fade: Double)? {
        let gait = ClipMapper.gait(for: new)
        guard gait != .distress else { return nil } // Fear is a loop; no beat on top of it
        let react = (dialect.clipName(for: .react), ClipMapper.crossfadeDuration(to: .react))

        if new.emotion != old.emotion {
            switch new.emotion {
            case .surprised:
                return react
            case .love:
                return (dialect.clipName(for: .affection), ClipMapper.crossfadeDuration(to: .affection))
            case .excited where new.activity != .generating && new.activity != .speaking:
                return react // a sparkle: HelloView, the companion picker, wake setup
            default: break
            }
        }
        let landing = new.activity == .generating && old.activity != .generating && old.activity != .speaking
        return landing ? react : nil
    }
}
