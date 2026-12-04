//
//  StereoCallRecorder.swift
//  M1K3Calls
//
//  Capture a call as TWO channels — near-end mic (left) + far-end system audio
//  (right, via a Core Audio process tap) — muxed into one stereo file. The
//  StereoChannelDiarizer then reads channel == speaker, so a live recording is
//  speaker-attributed with no ML. If the system-audio tap can't start, it
//  degrades GRACEFULLY to a mono mic recording (diarizer returns no turns →
//  unattributed transcript, never a failure); a refused System Audio Recording
//  permission leaves the far channel silent (see SystemAudioTap).
//
//  Verify-by-launch: the process tap + the mic engine + the audio-capture TCC prompt
//  need a real device and a live call — none of it runs headless. The file write
//  is now in CallAudioWriter (atomic + validated, unit-tested). This adapter is the
//  OS glue, kept defensive (mono fallback) so a capture fault can't lose a recording.
//
//  start()/stop() stay async: the mic permission request is async, and callers
//  already await them.
//
//  Signed: Kev + claude-opus-4-8, 2026-06-07, Confidence 0.55, Prior: Unknown
//  Review: claude-opus-4-8, 2026-06-09 (PR #10) — stop() now atomically claims the
//  stop inside the lock before async teardown, so two concurrent stops can't both
//  reach removeTap(onBus:) and trap; writeFile guards rather than force-unwraps.
//  Review: claude-opus-4-8, 2026-06-21 — the inline writeFile handed AVAudioFile an
//  INTERLEAVED buffer that didn't match its processingFormat, so every recording
//  wrote ZERO frames (captured audio, saved silence — the "recorded, nothing
//  appeared" bug). Write moved to CallAudioWriter: deinterleaved buffer in the file's
//  processingFormat, written to a .partial, frame-count validated, then atomically
//  renamed — so an empty or interrupted write never surfaces as a recording.
//  Review: Kev + claude-opus-5.5, 2026-09-23 — the far end moves from ScreenCaptureKit
//  to a Core Audio process tap (SystemAudioTap). SCK held the SCREEN RECORDING
//  permission and ran a throwaway 2×2 video stream just to hear system audio; App
//  Review asked what M1K3 does with screen recordings. The tap asks only for System
//  Audio Recording (NSAudioCaptureUsageDescription), excludes M1K3's own process, and
//  is converted to 48 kHz mono like the mic. Confidence now 0.7 (verify-by-launch).
//  Review: Kev + claude-fable-5.2, 2026-12-04 (concurrency audit, finding 18) — a failed `engine.start()` removes
//  the tap it just installed; left in place, the retry's `installTap` on the same bus trapped. Confidence 0.7: no
//  test can make the engine refuse to start.
//  Review: Kev + claude-fable-5.2, 2026-12-04 (concurrency audit, findings 11 and 26) — the call no longer lives in
//  two arrays until stop (about 1.4 GB an hour, doubled while the stereo buffer was built). Each recording has a
//  `CallCaptureBuffer`: the taps append to it, a utility task flushes it to a per-channel spool about once a
//  second, and stop() merges the spool a piece at a time through the same validate-and-rename gate. The buffer,
//  spool and merge are test-pinned; this wiring is verify-by-launch and NOT yet tried on a real call.
//  Confidence 0.6. Pre-push review fold, same day: a stop that captured audio but could not save it reports
//  why (`lastStopFailure`), so the shell stops blaming the microphone, and `recoverKeptRecordings()` finishes
//  calls a failed merge or a crash left as channel files.
//  Review: Kev + claude-fable-5.2, 2026-12-04 (bot review of the PR) — `lastStopFailure` now says whether the audio is
//  kept on disk or lost (a call that was only ever in memory and could not be written leaves nothing to finish),
//  `lastStopDroppedTail` reports a recording saved without its last samples, and each stop reports only itself.
//  Confidence 0.6, unchanged: still not tried on a real call.

// NOT @preconcurrency (dropped 2026-07-16, proven dead by full-SIL compile on all
// three SDKs): the attribute was blanket-suppressing Sendable diagnostics in the
// one file that smuggles AVAudioPCMBuffer/AVAudioEngine (non-Sendable in SDK 26)
// across a Sendable boundary — exactly where the next careless capture needs the
// compiler to shout, not stay silent.
import AVFoundation
import Foundation
import os

// Far-end (system-audio) capture is a Core Audio process tap, which is macOS-only — it
// has no iOS/visionOS equivalent (ReplayKit is a different, foreground-consent model).
// The whole recorder is guarded so the M1K3Calls library compiles on iOS/visionOS;
// the shared adaptive shell reaches call-recording only on macOS. On mobile the
// feature is simply absent (a Phase-2 decision, not a silent stub).
// Signed: Kev + claude-opus-4-8, 2026-07-06, Confidence 0.8, Prior: Kev + claude-opus-4-8
// Review: claude-opus-5-5, 2026-11-19 — localisation Phase 0: `RecorderError`'s text resolves from M1K3Calls'
// catalog (`bundle: .module`). English unchanged.
#if os(macOS)

    /// Records a stereo call (mic + system audio). `@unchecked Sendable`: mutable
    /// capture state is guarded by `lock`. The tap/engine callbacks append to the recording's
    /// `CallCaptureBuffer`, which a flush task moves to disk about once a second.
    public final class StereoCallRecorder: NSObject, @unchecked Sendable {
        /// Common capture format both sources are normalised to before interleaving.
        private static let sampleRate: Double = 48000
        /// Diagnostic trail for QA — `log stream --predicate 'subsystem == "app.m1k3"'`.
        /// Metadata only (formats, counts, sizes, errors); never the audio itself.
        private static let log = Logger(subsystem: "app.m1k3", category: "calls")

        private let lock = NSLock()
        private let engine = AVAudioEngine()
        private var tap: SystemAudioTap?
        private var farConverter: AVAudioConverter?
        /// How often staged audio moves to the spool: what a crash can cost, and how big the staged arrays get.
        private static let flushInterval: Duration = .seconds(1)
        /// This recording's audio: staged in memory for about a second, then on disk. One per recording.
        private var capture: CallCaptureBuffer?
        private var flushTask: Task<Void, Never>?
        private var stopFailure: CallSaveFailure?
        private var stopDroppedTail = false
        private var recording = false
        private var micConverter: AVAudioConverter?

        public var isRecording: Bool {
            lock.withLock { recording }
        }

        /// Why the last `stop()` returned no file although audio was captured (a full disk, most likely), or
        /// `nil` when it saved a recording or captured nothing. The shell reads it to say what happened: the
        /// mic was fine, the save was not. `.keptForRecovery` means `recoverKeptRecordings()` can still
        /// finish the call; `.lost` means nothing is left.
        public var lastStopFailure: CallSaveFailure? {
            lock.withLock { stopFailure }
        }

        /// Whether the last `stop()` saved a recording that is missing audio: samples still in memory when
        /// the final write failed. The file ends early, or lacks part of one side.
        public var lastStopDroppedTail: Bool {
            lock.withLock { stopDroppedTail }
        }

        /// Finish recordings an earlier stop could not save (no room to merge) and ones a crash or a
        /// force-quit left mid-call. File work: call it off the main actor. NEVER call it while this
        /// recorder is recording: it cannot tell a live call whose writes have been failing for ten minutes
        /// from an abandoned one. Files written within the last ten minutes are left alone.
        /// - Returns: the recovered recordings, in the temporary directory like a fresh one.
        public nonisolated func recoverKeptRecordings() -> [URL] {
            CallAudioSpool.recoverKept()
        }

        /// Start both captures. The mic is required; system audio is best-effort —
        /// if it can't start, we still record mono (so the call is never lost).
        /// - Returns: whether the far-end (system audio) channel is being captured.
        @discardableResult
        public func start() async throws -> Bool {
            Self.log.notice("start requested")
            _ = await stop() // reset any prior session

            let capture = CallCaptureBuffer(sampleRate: Self.sampleRate)
            try await startMic(into: capture)
            // The flush is its own task, never an audio callback: no file I/O on a capture thread.
            let flush = Task.detached(priority: .utility) {
                while !Task.isCancelled {
                    try? await Task.sleep(for: Self.flushInterval)
                    guard !Task.isCancelled, capture.flush() else { return }
                }
            }
            let stale = lock.withLock { () -> Task<Void, Never>? in
                defer {
                    self.capture = capture
                    flushTask = flush
                    stopFailure = nil
                    recording = true
                }
                return flushTask
            }
            stale?.cancel() // a second start() that slipped past the shell's guard must not leak a flush loop

            do {
                try await startSystemAudio(into: capture)
                // A stop() that raced this start leaves no far channel to report.
                guard lock.withLock({ recording }) else { throw SystemAudioTap.TapError.stopped }
                Self.log.notice("capturing stereo (mic + system audio)")
                return true
            } catch {
                // The tap couldn't be built (no output device, Core Audio refusal), or a
                // stop() won the race → mono mic only. Either way, dispose of whatever tap
                // this start published: a stop() that claimed before the publish never saw
                // it, and nothing else will ever stop it (its IO proc outlives the object).
                disposeTap()
                Self.log.notice("system audio unavailable → mono mic only: \(error, privacy: .public)")
                return false
            }
        }

        /// Stop both captures and write the interleaved stereo (or mono) file.
        public func stop() async -> URL? {
            // Atomically claim the stop before any async teardown. Two concurrent stops
            // (double-tap, or a consent-timeout racing a user tap) must not both reach
            // removeTap(onBus:) — removing a tap from a bus with none installed traps.
            let claimed = lock.withLock { () -> Bool in
                guard recording else { return false }
                recording = false
                return true
            }
            guard claimed else {
                disposeTap() // never leave a live tap behind, even on an unclaimed stop
                return nil
            }

            disposeTap()
            engine.stop()
            engine.inputNode.removeTap(onBus: 0)

            let (capture, flush) = lock.withLock { () -> (CallCaptureBuffer?, Task<Void, Never>?) in
                defer {
                    self.capture = nil
                    flushTask = nil
                    micConverter = nil
                }
                // This stop's own outcome only: an earlier call's failure must not answer for this one.
                stopFailure = nil
                stopDroppedTail = false
                return (self.capture, flushTask)
            }
            flush?.cancel()
            // Every tap clear goes through disposeTap (take + stop under one rule): a tap
            // a racing start() published after the first dispose is stopped here, or —
            // if published later still — by that start's own catch (it sees recording=false).
            disposeTap()
            do {
                // The last second still in memory joins the spool, then the two channels merge into the
                // validated stereo file a piece at a time.
                guard let url = try capture?.finish() else {
                    Self.log.error("nothing captured — no file written (mic delivered 0 samples)")
                    return nil
                }
                if let dropped = capture?.droppedTailSamples, dropped > 0 {
                    lock.withLock { stopDroppedTail = true }
                }
                let bytes = (try? FileManager.default.attributesOfItem(atPath: url.path)[.size] as? Int) ?? nil
                Self.log.notice("wrote \(bytes ?? -1, privacy: .public) bytes → \(url.lastPathComponent, privacy: .public)")
                return url
            } catch {
                // Keep the specific cause (.formatUnavailable vs .writeFailed) — a disk
                // fault must not be mis-reported to the user as a mic-permission problem.
                Self.log.error("write failed at stop: \(error, privacy: .public)")
                let failure = capture?.failure ?? .lost
                lock.withLock { stopFailure = failure }
                return nil
            }
        }

        // MARK: - Mic (near-end, left)

        private func startMic(into capture: CallCaptureBuffer) async throws {
            // Mic permission must be SETTLED before we touch the inputNode. On the first
            // launch under a new signing identity the TCC grant isn't established yet, and
            // `outputFormat(forBus:)` in that state returns a degenerate 0-Hz format.
            // Handing that to `installTap` invalidates the HAL AudioUnit
            // (kAudioUnitErr_InvalidElement, -10877) and the recording captures nothing —
            // so request first, then read the format.
            guard await Self.micAuthorized() else {
                Self.log.error("mic permission denied — recording aborted")
                throw RecorderError.micPermissionDenied
            }

            let input = engine.inputNode
            let inFormat = input.outputFormat(forBus: 0)
            Self.log.notice("mic input format \(inFormat.sampleRate, privacy: .public)Hz ch=\(inFormat.channelCount, privacy: .public)")
            // Even with permission granted, refuse a degenerate format rather than crash
            // the HAL — installTap with a 0-Hz clock is the direct trigger for -10877.
            guard inFormat.sampleRate > 0 else {
                Self.log.error("degenerate 0-Hz input format — refusing to install tap (would throw -10877)")
                throw RecorderError.formatUnavailable
            }
            guard let target = AVAudioFormat(
                commonFormat: .pcmFormatFloat32,
                sampleRate: Self.sampleRate, channels: 1, interleaved: false
            ) else { throw RecorderError.formatUnavailable }
            // AVAudioConverter is nil for an invalid format pair; a silently-nil converter
            // would drop every buffer and yield an empty recording.
            guard let converter = AVAudioConverter(from: inFormat, to: target) else {
                throw RecorderError.formatUnavailable
            }
            lock.withLock { micConverter = converter }

            input.installTap(onBus: 0, bufferSize: 4096, format: inFormat) { [weak self] buffer, _ in
                guard let self else { return }
                let samples = Self.convert(buffer, to: target, using: self.converter())
                guard !samples.isEmpty else { return }
                capture.appendNear(samples)
            }
            engine.prepare()
            do {
                try engine.start()
            } catch {
                // The tap is installed but `recording` is still false, so stop()'s claim guard returns before its
                // removeTap. Left in place, the retry's installTap on the same bus traps: a route error during a
                // live call became a crash on the second tap of Record. Removing a tap we just installed is safe
                // under either belief about removing one that is absent.
                input.removeTap(onBus: 0)
                lock.withLock { micConverter = nil }
                Self.log.error("mic engine did not start; tap removed: \(error, privacy: .public)")
                throw error
            }
        }

        /// Stop and forget the published tap (SystemAudioTap.stop is idempotent).
        private func disposeTap() {
            let stale = lock.withLock { () -> SystemAudioTap? in
                defer { tap = nil; farConverter = nil }
                return tap
            }
            stale?.stop()
        }

        private func converter() -> AVAudioConverter? {
            lock.withLock { micConverter }
        }

        /// Microphone authorization (macOS TCC). Requests on first use; the prompt uses
        /// NSMicrophoneUsageDescription. Returns false if denied/restricted so the caller
        /// surfaces a readable error instead of recording silence.
        private static func micAuthorized() async -> Bool {
            switch AVCaptureDevice.authorizationStatus(for: .audio) {
            case .authorized: return true
            case .notDetermined: return await AVCaptureDevice.requestAccess(for: .audio)
            default: return false
            }
        }

        // MARK: - System audio (far-end, right)

        private func startSystemAudio(into capture: CallCaptureBuffer) async throws {
            guard let target = AVAudioFormat(
                commonFormat: .pcmFormatFloat32,
                sampleRate: Self.sampleRate, channels: 1, interleaved: false
            ) else { throw RecorderError.formatUnavailable }
            // Publish BEFORE starting: a stop() racing this start then finds the tap
            // and tears it down (SystemAudioTap makes the later start a no-op),
            // instead of missing a device that went live a few instructions later.
            // Mic first (start() runs startMic before this), so the HAL already knows
            // our process and the tap can exclude M1K3's own voice. tap.start is a few
            // synchronous HAL calls — fast, and never gated on the TCC dialog.
            let tap = SystemAudioTap()
            lock.withLock { self.tap = tap }
            try tap.start { [weak self] buffer in
                guard let self else { return }
                let samples = Self.convert(buffer, to: target, using: self.farConverter(for: buffer.format, to: target))
                guard !samples.isEmpty else { return }
                capture.appendFar(samples)
            }
        }

        /// The tap's format is only known once it runs (the output device's rate):
        /// build the converter on the first buffer, reuse it after. Allocation happens
        /// OUTSIDE the lock the mic tap also takes (the mic path's own rule).
        private func farConverter(for format: AVAudioFormat, to target: AVAudioFormat) -> AVAudioConverter? {
            if let cached = lock.withLock({ farConverter }), cached.inputFormat == format { return cached }
            let built = AVAudioConverter(from: format, to: target)
            lock.withLock { farConverter = built }
            return built
        }

        // MARK: - File output

        /// Convert a captured PCM buffer to mono Float32 at the common rate → samples.
        private static func convert(
            _ buffer: AVAudioPCMBuffer,
            to format: AVAudioFormat,
            using converter: AVAudioConverter?
        ) -> [Float] {
            guard let converter else { return [] }
            let ratio = format.sampleRate / buffer.format.sampleRate
            let capacity = AVAudioFrameCount(Double(buffer.frameLength) * ratio) + 1
            guard let out = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: capacity) else { return [] }

            // Hand the converter the buffer exactly once. A reference box dodges the
            // Swift 6 "captured var in concurrent code" warning (the block runs
            // synchronously inside convert(), but its type is treated as Sendable).
            let pending = InputBox(buffer)
            var error: NSError?
            converter.convert(to: out, error: &error) { _, status in
                guard let next = pending.take() else { status.pointee = .noDataNow; return nil }
                status.pointee = .haveData
                return next
            }
            guard error == nil, let channel = out.floatChannelData?[0] else { return [] }
            return Array(UnsafeBufferPointer(start: channel, count: Int(out.frameLength)))
        }

        public enum RecorderError: Error, Sendable, LocalizedError {
            case formatUnavailable
            case micPermissionDenied

            public var errorDescription: String? {
                switch self {
                case .formatUnavailable:
                    String(localized: "The microphone isn’t ready yet — try again in a moment.", bundle: .module)
                case .micPermissionDenied:
                    String(localized: "Microphone access is off. Enable it in System Settings → Privacy & Security → Microphone.", bundle: .module)
                }
            }
        }

        /// One-shot holder for the converter's input buffer (Sendable so the input
        /// block can capture it without a strict-concurrency warning).
        private final class InputBox: @unchecked Sendable {
            private var buffer: AVAudioPCMBuffer?
            init(_ buffer: AVAudioPCMBuffer) {
                self.buffer = buffer
            }

            func take() -> AVAudioPCMBuffer? {
                defer { buffer = nil }
                return buffer
            }
        }
    }

#endif
