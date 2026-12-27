//
//  EffectfulSpeechProvider+Streaming.swift
//  M1K3Voice
//
//  Chunked playback with word timing: PCM chunks (Kokoro sentences, or the
//  Apple render as one chunk) are scheduled progressively onto the ONE player
//  session, so speech starts after the first sentence instead of the whole
//  answer. Each chunk's timeline anchors into a global utterance timeline at
//  schedule time (UtteranceTimelineAccumulator — estimation drift resets at
//  every chunk join), and a ~33 ms clock polls the player's sample position,
//  firing onWordSpoken only on word CHANGE (~3 events/s reach the UI).
//
//  The timeline maths is pure + unit-tested; this file is the thin
//  AVFoundation glue around it — verify-by-launch, per the main file's rule.
//
//  Signed: Kev + claude-fable-5, 2026-06-11, Confidence 0.7 (probe-verified
//  playerTime semantics; scheduling/cancel paths verify-at-⌘R). Prior:
//  Kev + claude-sonnet-4-6 (EffectfulSpeechProvider.swift).
//  Review: Kev + claude-opus-5-5, 2026-10-02 (PR #471 round 2) — speak(stream:) hands the utterance back
//  (returns false) while the engine path is in plain fallback; a COMPLETED wait clears the stall streak;
//  a late .dataPlayedBack after a cancel is inert (it used to re-run complete() and could stop() the next
//  utterance's playback on the shared player). Confidence now 0.75.
//  Review: Kev + claude-fable-5.2, 2026-11-12 — the player's start goes through `AudioPlayerStart`: a refused start
//  (an NSException, "player did not see an IO cycle", seen when the phone left for the background) ends the utterance
//  and rebuilds the engine for the next, where it aborted the app. Confidence 0.75 (the catch is pinned; the refusal
//  itself is device-only, drilled on the iPhone).
//  Review: Kev + claude-fable-5.2, 2026-12-04 (concurrency audit, finding 27) — the word clock's 30 Hz tick no longer
//  reads the player (`isPlaying`, `lastRenderTime`, `playerTime` each take the engine lock the render thread holds).
//  It asks `SpokenWordClock`, anchored when playback starts and again at each chunk join, where `schedule` already
//  reads the player once. The arithmetic and the headless session are test-pinned; that the highlight still lands on
//  the spoken word is a device listen, NOT yet done. Confidence 0.65. Pre-push review fold, same day: words only move
//  forward (a re-anchor can land behind the extrapolation), and one calibrating read 200 ms in removes the lead a
//  clock started at `play()` has over the first rendered sample. That read is believed only within half a second
//  of the clock's own estimate: further off, it is the player counting from another utterance.
//

import AVFoundation
import Foundation

/// One piece of an utterance's audio plus (optionally) its word timing.
/// `timeline` times are relative to the CHUNK's start; ranges index the full
/// utterance text.
public struct TimedPCMChunk: Sendable {
    public let samples: [Float]
    public let timeline: SpokenWordTimeline?

    public init(samples: [Float], timeline: SpokenWordTimeline?) {
        self.samples = samples
        self.timeline = timeline
    }
}

public extension AsyncThrowingStream where Element == TimedPCMChunk, Failure == Error {
    /// A finished one-chunk stream — the degenerate case for pre-rendered audio.
    static func single(_ chunk: TimedPCMChunk) -> Self {
        AsyncThrowingStream { continuation in
            continuation.yield(chunk)
            continuation.finish()
        }
    }
}

/// Builds the Apple path's exact timeline from offline-render word onsets:
/// each word runs from its onset to the next word's onset (the last to the end
/// of the audio).
enum AppleWordTiming {
    static func timeline(
        text: String,
        onsets: [WordOnset],
        totalSamples: Int,
        sampleRate: Double
    ) -> SpokenWordTimeline {
        let totalDuration = Double(totalSamples) / sampleRate
        let words = onsets.enumerated().map { index, onset -> SpokenWord in
            let start = Double(onset.sampleOffset) / sampleRate
            let end = index + 1 < onsets.count
                ? Double(onsets[index + 1].sampleOffset) / sampleRate
                : totalDuration
            return SpokenWord(textRange: onset.textRange, start: start, duration: max(end - start, 0))
        }
        return SpokenWordTimeline(text: text, words: words, totalDuration: totalDuration)
    }
}

public extension EffectfulSpeechProvider {
    /// Play a stream of PCM chunks as ONE utterance through the effect chain:
    /// buffers schedule as chunks arrive, lifecycle fires once at each end, word
    /// timing flows out through `onTimelineReady`/`onWordSpoken`. Returns `false`
    /// when no audio was ever scheduled (the caller should fall back).
    ///
    /// This is the public, GATED entry point — the Kokoro / "M1K3 Voice" tier calls
    /// it directly (`KokoroSpeechProvider.synthesize`), so it MUST honour the same
    /// one-render-at-a-time invariant as `speak(_:)`/`speak(rawPCM:)`. It claims an
    /// entry generation and runs `renderStream` through `entryGate`, so a stream can
    /// never overlap another render on the shared `player`/`streamingSession`, and a
    /// stream superseded while queued bails via the generation guard. (Before this,
    /// the highest-traffic voice path bypassed the #52 gate entirely.)
    @discardableResult
    func speak(stream: AsyncThrowingStream<TimedPCMChunk, Error>, sampleRate: Double) async -> Bool {
        let entry = await claimEntry()
        // Default TRUE = "handled, don't fall back". `runRender` bails WITHOUT running
        // the closure when this entry was superseded (a newer speak() bumped the
        // generation, or a stop() landed, while we queued behind the gate) — leaving `spoke` at its
        // default. The caller (KokoroSpeechProvider.synthesize) reads a `false` return
        // as "nothing synthesised → speak it in the Apple voice"; falling back for an
        // utterance we DELIBERATELY abandoned would re-speak stale text and stop() the
        // newer render — the #52 barge-in bug, via the gate's own early-return. Only a
        // render that actually ran and scheduled nothing sets this false.
        let outcome = StreamOutcome(spoke: true)
        await entryGate.run { [self] in
            await runRender(entry) {
                // In plain fallback (consecutive stalls), decline: the caller treats
                // `false` as "speak it in the Apple voice", which lands in renderText
                // and routes to plainSpeak. Peek only — renderText owns the probe cycle.
                if self.stallRoute == .plain {
                    outcome.spoke = false
                    return
                }
                outcome.spoke = await self.renderStream(stream: stream, sampleRate: sampleRate)
            }
        }
        return outcome.spoke
    }
}

extension EffectfulSpeechProvider {
    /// The un-gated streaming worker: schedule PCM chunks onto the one player
    /// session with word timing. A mid-stream synthesis error ends gracefully —
    /// whatever is scheduled finishes playing; returns `false` when nothing was
    /// scheduled (lifecycle stays silent then).
    ///
    /// Internal, not the gated `speak(stream:)`: `renderText` (the Apple path) is
    /// ALREADY running inside the gate via `runRender`, so it calls this directly —
    /// routing it back through the gated entry would self-deadlock on its own
    /// predecessor task. External callers must use `speak(stream:)`.
    @MainActor
    @discardableResult
    func renderStream(stream: AsyncThrowingStream<TimedPCMChunk, Error>, sampleRate: Double) async -> Bool {
        guard let format = AVAudioFormat(
            commonFormat: .pcmFormatFloat32, sampleRate: sampleRate, channels: 1, interleaved: false
        ) else { return false }

        let session = StreamingPlaybackSession(
            player: player,
            sampleRate: sampleRate,
            onTimeline: { [weak self] in self?.onTimelineReady?($0) },
            onWord: { [weak self] in self?.onWordSpoken?($0) }
        )
        streamingSession = session

        var started = false
        var startRefused = false
        var heard = false // a start has succeeded, so some of this utterance reached the speaker
        do {
            for try await chunk in stream {
                guard !session.isCancelled else { break }
                guard !chunk.samples.isEmpty else { continue }
                let processed = chain.process(chunk.samples, sampleRate: sampleRate)
                do { try configureEngineIfNeeded(format: format) } catch { break }
                if !started {
                    started = true
                    fireSpeakingStarted()
                }
                session.schedule(samples: processed, timeline: chunk.timeline, format: format)
                // No-op while already playing; restarts after engine reconfig. The start can be REFUSED with
                // an exception Swift cannot catch (the phone leaving for the background): end the utterance.
                if let refused = AudioPlayerStart.play(player) {
                    notePlayerStartRefused(refused)
                    session.cancel()
                    startRefused = true
                    break
                }
                session.playbackStarted()
                heard = true
            }
        } catch {
            // Synthesis failed mid-utterance — keep what's already scheduled.
        }
        // A refused start already cancelled the session (which completes it): ending the stream as well would
        // complete it twice and queue a second deferred stop that can land on the next utterance.
        if !startRefused { session.markStreamEnded() }
        if started, !startRefused {
            let outcome = await session.awaitCompletion(policy: PlaybackDeadlinePolicy(), sleep: playbackSleeper)
            if outcome == .timedOut {
                // The engine is running but not delivering audio (live 2026-10-02:
                // TooManyFramesToProcess on a BLE headset). Rebuild it so the NEXT
                // utterance re-reads the device's IO size, and count the stall so the
                // MCP caller is told the line did not play.
                noteEnginePlaybackStalled(scheduledSamples: session.scheduledSamples, sampleRate: sampleRate)
            } else if outcome == .completed {
                notePlaybackCompleted()
            }
        }
        if streamingSession === session { streamingSession = nil }
        if started { fireSpeakingEnded() }
        // Refused before anything was heard: say "not spoken", so the caller's fallback voice gets its turn on
        // the rebuilt engine (a route change in front recovers; in the background it is refused again, guarded).
        // Refused after some audio: the utterance stands as spoken; re-speaking it whole would repeat it.
        // Stopped while the first chunk was still being made: handled, not "not spoken". The fallback would read the
        // whole of an answer the person had just stopped.
        if !started, session.isCancelled { return true }
        return started && (heard || !startRefused)
    }
}

/// A Sendable box to carry `renderStream`'s Bool out of the `@Sendable` gate
/// closure (which can't capture a mutable local). The gate serialises access and
/// `speak(stream:)` reads it only after `entryGate.run` returns, so the plain
/// `var` is safe — hence `@unchecked Sendable`. Seeded `true` by the caller so a
/// superseded entry (whose render closure never runs) reports "don't fall back";
/// see `speak(stream:)`.
private final class StreamOutcome: @unchecked Sendable {
    var spoke: Bool
    init(spoke: Bool) {
        self.spoke = spoke
    }
}

/// Per-utterance state for one chunked playback: pending-buffer accounting, the
/// growing global timeline, and the word clock. Main-actor-only — every
/// mutation (schedule, buffer completion, cancel, clock tick) hops here, so no
/// locks. Created by speak(stream:); cancelled by stop().
@MainActor
final class StreamingPlaybackSession {
    private let player: AVAudioPlayerNode
    private let sampleRate: Double
    private let onTimeline: (SpokenWordTimeline) -> Void
    private let onWord: (Range<Int>) -> Void

    private var accumulator: UtteranceTimelineAccumulator?
    private var pendingBuffers = 0
    private(set) var scheduledSamples = 0
    private var streamEnded = false
    private var deadlineTask: Task<Void, Never>?
    private var timedOut = false
    /// How many times `complete()` ran — a test seam for "a late buffer callback
    /// after a cancel must not tear the shared player down again".
    private(set) var teardownCount = 0
    private var completion: CheckedContinuation<Void, Never>?
    private var clockTask: Task<Void, Never>?
    /// Where playback is, extrapolated from the last real reading: the 30 Hz tick asks this, never the engine.
    private var wordClock: SpokenWordClock
    /// The player's sample position, or `nil` when it is not playing. Read once per chunk join and once per
    /// utterance (`calibrate`), never on the 30 Hz path. Tests replace it; `nil` means the real player.
    private let readPlayerSample: (() -> Int64?)?
    private var playbackStartedAt: ContinuousClock.Instant?
    private var calibrated = false
    private var lastWordIndex: Int?
    private(set) var isCancelled = false

    init(
        player: AVAudioPlayerNode,
        sampleRate: Double,
        onTimeline: @escaping (SpokenWordTimeline) -> Void,
        onWord: @escaping (Range<Int>) -> Void,
        readPlayerSample: (() -> Int64?)? = nil
    ) {
        self.player = player
        self.sampleRate = sampleRate
        self.readPlayerSample = readPlayerSample
        wordClock = SpokenWordClock(sampleRate: sampleRate)
        self.onTimeline = onTimeline
        self.onWord = onWord
    }

    func schedule(samples: [Float], timeline: SpokenWordTimeline?, format: AVAudioFormat) {
        guard let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: AVAudioFrameCount(samples.count))
        else { return }
        buffer.frameLength = AVAudioFrameCount(samples.count)
        if let channel = buffer.floatChannelData {
            samples.withUnsafeBufferPointer { source in
                if let base = source.baseAddress {
                    channel[0].update(from: base, count: samples.count)
                }
            }
        }

        if let timeline {
            // The one engine read per chunk: it anchors the timeline and, from the second chunk on, the clock.
            anchor(timeline, sampleCount: samples.count, playerSample: playerSampleNow(), now: .now)
        }

        accountScheduled(sampleCount: samples.count)
        player.scheduleBuffer(buffer, at: nil, options: [], completionCallbackType: .dataPlayedBack) { [weak self] _ in
            Task { @MainActor in self?.bufferCompleted() }
        }
        startClockIfNeeded()
    }

    /// Fold a chunk's timeline in at the moment it is scheduled. Split out of `schedule` so the word-clock tests
    /// can drive the session headless (an unattached player node cannot schedule).
    func anchor(_ timeline: SpokenWordTimeline, sampleCount: Int, playerSample: Int64?, now: ContinuousClock.Instant) {
        // Anchor at schedule time: back-to-back chunks queue at the scheduled
        // boundary; after a dry gap the player's clock has run on, so the
        // accumulator re-anchors at NOW (probe-verified player behavior).
        var anchored = accumulator ?? UtteranceTimelineAccumulator(text: timeline.text, sampleRate: sampleRate)
        let isFirstChunk = anchored.scheduledSamples == 0
        anchored.append(chunk: timeline, sampleCount: sampleCount, playerSampleNow: playerSample)
        accumulator = anchored
        // The same reading re-anchors the word clock, so its drift never outlives a chunk. Not the first
        // chunk's: the accumulator ignores that one too (a stale clock from the last utterance).
        if !isFirstChunk, let playerSample {
            wordClock.reanchor(sample: playerSample, at: now)
        }
        onTimeline(anchored.global)
    }

    /// The player has started (or was already playing): sample zero of this utterance is `now`. Called after
    /// every successful `play()`; only the first counts.
    func playbackStarted(at now: ContinuousClock.Instant = .now) {
        wordClock.playbackStarted(at: now)
        if playbackStartedAt == nil { playbackStartedAt = now }
    }

    /// How long after the start the one calibrating read is taken: long enough for the first audio to render.
    static let calibrateAfter: Duration = .milliseconds(200)

    /// `play()` returns before the first sample renders (an IO period or more, longer on Bluetooth), so a clock
    /// started there runs that much ahead of the audio. One real reading, a moment in, takes the lead out.
    /// A single-chunk utterance (every Apple-voice answer) has no chunk join to do it.
    private func calibrateOnce(now: ContinuousClock.Instant) {
        guard !calibrated, let playbackStartedAt, playbackStartedAt.duration(to: now) >= Self.calibrateAfter
        else { return }
        calibrated = true
        if let sample = playerSampleNow(), isPlausible(sample, at: now) {
            wordClock.reanchor(sample: sample, at: now)
        }
    }

    /// How far a real reading may sit from the clock's own estimate and still be believed.
    static let plausibleDriftSeconds = 0.5

    /// A reading far from the estimate is not a correction, it is another clock: the player still counting
    /// from the utterance before (its deferred stop lost a race), or restarted from zero by an engine rebuild.
    /// Taking one would run the highlight to the last word, or freeze it. Start-up latency and a dry gap
    /// both move the two clocks apart by far less than this.
    private func isPlausible(_ sample: Int64, at now: ContinuousClock.Instant) -> Bool {
        guard let estimate = wordClock.sample(at: now) else { return true } // before the start: the clock ignores it
        return abs(sample - estimate) <= Int64(sampleRate * Self.plausibleDriftSeconds)
    }

    func markStreamEnded() {
        streamEnded = true
        finishIfDone()
    }

    /// Books one scheduled buffer. Split out of `schedule` so the bounded-wait
    /// tests can drive the session headless (an unattached player node cannot
    /// schedule).
    func accountScheduled(sampleCount: Int) {
        pendingBuffers += 1
        scheduledSamples += sampleCount
    }

    /// Suspends until the last buffer plays back, the session is cancelled, or the
    /// deadline (scheduled audio duration + grace) passes. A tripped deadline
    /// cancels the session — `.dataPlayedBack` is never coming — and reports
    /// `.timedOut` so the caller can rebuild the engine.
    func awaitCompletion(
        policy: PlaybackDeadlinePolicy,
        sleep: @escaping @Sendable (Duration) async throws -> Void
    ) async -> PlaybackOutcome {
        if isCancelled { return .cancelled }
        if streamEnded, pendingBuffers == 0 { return .completed }
        let deadline = policy.deadline(scheduledSamples: scheduledSamples, sampleRate: sampleRate)
        deadlineTask = Task { [weak self] in
            do { try await sleep(deadline) } catch { return }
            self?.deadlineElapsed()
        }
        await withCheckedContinuation { completion = $0 }
        deadlineTask?.cancel()
        deadlineTask = nil
        if timedOut { return .timedOut }
        return isCancelled ? .cancelled : .completed
    }

    private func deadlineElapsed() {
        guard completion != nil else { return } // already resolved
        timedOut = true
        cancel()
    }

    /// From stop(): buffers are killed (their .dataPlayedBack never fires after
    /// player.stop()), so resume the wait directly.
    func cancel() {
        isCancelled = true
        complete()
    }

    func bufferCompleted() {
        pendingBuffers -= 1
        // After a cancel (stop, route change or a tripped deadline) the wait is
        // already resolved and the player belongs to whoever speaks next. A late
        // .dataPlayedBack — the engine rebuild can flush them — is bounded by the
        // number of buffers scheduled, so the assert below cannot trip, but it must
        // not run `complete()` again: that would `stop()` the NEXT utterance.
        guard !isCancelled else { return }
        // `== 0` (not `<= 0`) everywhere so an extra completion callback
        // can't be masked — surface the imbalance in debug builds instead.
        assert(pendingBuffers >= 0, "buffer completions exceeded schedules")
        finishIfDone()
    }

    private func finishIfDone() {
        guard streamEnded, pendingBuffers == 0 else { return }
        complete()
    }

    private func complete() {
        // Halt the node: a drained player otherwise keeps "playing" forever
        // (probe-verified), leaving isSpeaking() stuck true — the next speak()
        // would fire a spurious ended event and inherit a stale clock. At
        // natural completion nothing is queued; after stop() this is a no-op.
        // Deferred off this call's priority: complete() can run on a high-QoS
        // caller (a user-triggered stop()), and AVAudioPlayerNode.stop() takes
        // an internal engine lock the audio render thread also touches — a
        // direct call here is a priority-inversion hang risk. Nothing below
        // depends on the stop completing first.
        teardownCount += 1
        let node = player
        Task(priority: .utility) { @MainActor in node.stop() }
        clockTask?.cancel()
        clockTask = nil
        // Consume the continuation: a buffer callback already in flight when
        // cancel() resumed us must find nil here, not a second resume (a
        // CheckedContinuation traps on double-resume).
        completion?.resume()
        completion = nil
    }

    // MARK: - Word clock

    private func startClockIfNeeded() {
        guard clockTask == nil else { return }
        clockTask = Task { [weak self] in
            while !Task.isCancelled {
                self?.tick()
                try? await Task.sleep(for: .milliseconds(33))
            }
        }
    }

    /// One step of the word highlight. It asks the clock, not the engine: `player.isPlaying`, `lastRenderTime`
    /// and `playerTime(forNodeTime:)` take a lock the render thread holds, and asking 30 times a second from
    /// the main actor was the priority inversion `SpeakingState` exists to avoid (concurrency audit, finding
    /// 27). The one exception is `calibrateOnce`: a single read per utterance.
    func tick(now: ContinuousClock.Instant = .now) {
        guard !isCancelled, let accumulator else { return }
        calibrateOnce(now: now)
        guard let sample = wordClock.sample(at: now) else { return }
        let seconds = Double(sample) / sampleRate
        // Forward only. A real reading can put the clock a little BEHIND the extrapolation it replaces; without
        // this the previous word would fire again and the highlight would flick back.
        guard let index = accumulator.global.wordIndex(at: seconds), index > (lastWordIndex ?? -1) else { return }
        lastWordIndex = index
        onWord(accumulator.global.words[index].textRange)
    }

    private func playerSampleNow() -> Int64? {
        if let readPlayerSample { return readPlayerSample() }
        guard player.isPlaying,
              let nodeTime = player.lastRenderTime,
              let playerTime = player.playerTime(forNodeTime: nodeTime)
        else { return nil }
        return playerTime.sampleTime
    }
}
