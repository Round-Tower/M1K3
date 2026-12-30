//
//  AppleSpeechTranscriber.swift
//  M1K3Voice
//
//  Live dictation via Apple's SFSpeechRecognizer + AVAudioEngine — system
//  frameworks, zero third-party dep, so this ships the speak→transcript→RAG loop
//  without a model download. On-device recognition is *required* (not just
//  preferred): M1K3 is on-device-only, so if the recogniser can't run offline we
//  report unavailable rather than silently sending audio to Apple's servers.
//
//  Yields the recogniser's *cumulative* best transcription per partial (matching
//  TranscriptAccumulator's "latest text wins" fold), then a final segment. The
//  whole class is verify-by-launch (needs a mic + Speech authorization), like
//  AVSpeechProvider — the pure pieces it feeds (segment, router, accumulator) are
//  unit-tested.
//
//  Signed: Kev + claude-opus-4-8, 2026-06-06, Confidence 0.7,
//  Prior: internal call-pipeline project, AppleSpeechTranscriber + LiveTranscriptionSession
//  (Kev) — collapsed to one live-session provider, cumulative text, on-device
//  forced, device-picker + call-domain fields dropped.
//  Review: Kev + claude-fable-5, 2026-07-16 (concurrency deep pass, findings
//  1/6/14/16) — sessions are now GENERATION-stamped. Three races closed:
//  (a) a stale recognition callback (cancel-error or late isFinal from a
//  superseded session) used to run stopListening against CURRENT state and
//  silently kill the fresh session; (b) a stop landing while begin() sat in the
//  TCC-authorization suspension let begin re-arm the engine afterwards — mic
//  hot after stop, no teardown path (the audit's worst voice finding); (c) a
//  consumer cancelling the stream (instead of pairing stopListening) leaked the
//  live mic. Now: start/stop each bump `generation` under `lock`;
//  stopListening(ifGeneration:) claims state atomically and stale callers
//  no-op; begin() re-checks liveness after every suspension and runs a
//  commit-point epilogue after engine.start(); onTermination(.cancelled) makes
//  consumer-cancel teardown structural. Verify-by-launch per this file's
//  convention (TCC dialog + real mic); the pure pieces stay unit-tested.
//  Confidence 0.8 — the interleavings are adversarially verified across three
//  rounds, not launch-tested; every AVFoundation/SFSpeech timing claim is static
//  reasoning per the metallib-wall convention. Full evidence in
//  macos/scratch/voice-session-audit-2026-07-16/.
//  Review: Kev + claude-fable-5, 2026-07-16 (round-3 metacognitive pass) — the
//  non-final result branch now generation-gates its continuation yield too,
//  matching the error branch and the WhisperKit onState sibling. A superseded
//  session's late partial (fired after a stop bumped `generation` but before its
//  finish() completed) could otherwise flicker a stale segment into the UI; the
//  yield is now skipped when `generation != self.generation`. Confidence 0.85 —
//  a mechanical symmetry fold matching an already-verified pattern.
//  Review: Kev + claude-fable-5, 2026-08-15 — recognizer finality is no longer
//  an unconditional end-of-listen: under FinalityPolicy.keepsListening (voice-
//  first), isFinal and no-speech errors on the LIVE session restart recognition
//  (fresh request+task, same generation, engine+tap untouched — the tap's
//  fresh-per-buffer request read is now load-bearing). Request config
//  centralised in makeRequest (+addsPunctuation, .dictation hint); non-final
//  confidence yields nil (Apple reports a meaningless 0.0 there). Confidence
//  0.8 — the restart glue is verify-by-launch per this file's convention; the
//  policy/accumulator halves are test-pinned.
//  Review: Kev + claude-fable-5, 2026-09-03 — `lastFailure`: the reason a
//  session ended without a word (auth, no recogniser, mic route, engine error),
//  generation-scoped, so a consumer can tell a failed listen from a silent one
//  instead of parking mutely. Found while chasing "nothing is captured" on the
//  iOS Simulator: it advertises on-device support and then fails every task
//  with "Failed to initialize recognizer" — and a simulator-only server
//  fallback was tried and REVERTED the same day: the server path dies with the
//  identical error the moment speech arrives. Apple's recogniser does not run
//  on the simulator at all; voice capture is device-only, and the loop now says
//  so on screen instead of parking mutely. The on-device floor is untouched.
//
//  Review: Kev + claude-fable-5.1, 2026-09-03 — the VPIO output bus gets a silent render source (mainMixerNode touched,
//  volume 0): the phone was throwing ~330 render errors a second on every listen with voice processing on. Verify-owed
//  by count on device (render err: -1 → 0); no behaviour change intended.
//  Review: Kev + claude-fable-5.1, 2026-09-04 (the double arm) — the
//  configuration-change handler no longer tears the tap down unconditionally:
//  `MicTapReinstallPolicy` compares the format the tap was installed at with the
//  format read back (keep / restart / reinstall), so the iPhone's same-format
//  notification ~0.5 s after the first arm stops bouncing the engine. Real route
//  changes (a new sample rate or channel count) reinstall exactly as before.
//  Review: Kev + claude-fable-5.1, 2026-09-12 — THE BLUETOOTH LISTEN (launch snag list): voice
//  processing is now `VoiceProcessingPolicy`'s call (off on the Mac for a Bluetooth input — VPIO
//  delivered zero buffers there, measured), the #205 mixer touch is mobile-only (on the Mac it
//  engaged the output device: `start()` threw -10875 on a headset, silently — now logged and
//  recorded as the listen's failure), and `releaseAudioHardware()` lets the shell close the
//  input device between engagements so a headset drops back out of its call profile.
//  Confidence 0.85 (each branch reproduced with a standalone engine probe; verify-by-launch
//  on the headset and the built-in mic).
//  Review: Kev + claude-opus-4-8, 2026-09-12 — the per-listen transport line
//  now logs only on a decision CHANGE (a storm buried it under os_log's rate
//  limiter) and the policy fails safe to VP off on an unknown transport.
//  Review: Kev + claude-opus-4-8, 2026-09-13 — install the mic tap with
//  format: nil, not the pre-pin `format` read: `pinInputToDefaultDevice`
//  changes the input device asynchronously, so the explicit format could lag
//  the settled device and `installTap` threw an UNCAUGHT avfaudio exception
//  (format mismatch) that terminated the app. `installedTapFormat` now records
//  the settled format so MicTapReinstallPolicy stays accurate. Confidence 0.85.
//  Review: Kev + claude-opus-5, 2026-09-13 — releaseAudioHardware logs "released" only when it
//  released; a listen still owning the engine now logs that it kept it (#306 review). Confidence 0.85.
//  Review: Kev + claude-opus-5, 2026-09-13 — the tap installs at the input HARDWARE rate
//  (MicTapFormatGate.tapSampleRate): a stale 44.1 kHz node read-back against a 48 kHz mic
//  raised AVAudioEngine's uncaught format-mismatch exception and aborted voice mode on the
//  Mac. Verify-by-launch owed: voice mode entered right after a spoken reply. Confidence 0.8.
//  Review: Kev + claude-opus-5, 2026-09-13 (merge of #306 + #307) — both fixes for the same abort
//  stack: the hardware-rate gate (#307) decides whether the route is ready and logs node vs hw;
//  the tap itself installs with format: nil (#306), so a mismatch is impossible by construction.
//  Review: Kev + claude-opus-5-5, 2026-09-26 — SpeechAnalyzer is the recognizer now (Kev: "do the
//  SpeechAnalyzer"), SFSpeech the fallback for a listen it can't serve on-device right now (no
//  asset yet, unsupported locale). Engine, tap, generations and ownership are shared and unchanged;
//  `beginAnalyzer` mirrors begin()'s liveness checks. Because the analyzer finalises ranges at pauses
//  as short as 0.3 s, AnalyzerTranscriptFold/AnalyzerEndpoint (tested) keep the consumer contract:
//  dictation gets cumulative partials and one final after real quiet at the mic; voice-first gets
//  per-range finals and its own endpointer. Measured on synthetic calls: WER 9.0% vs WhisperKit
//  small.en 7.3%, ~4x faster. Confidence 0.7 (verify-by-launch: chat dictation cadence, voice mode,
//  Bluetooth, iPhone).
//  Review: Kev + claude-opus-5-5, 2026-09-26 (2) — review fold: analyzer segments and the closing segment
//  yield under `lock`, and nothing yields once ending has begun, so the audio-thread end and the results
//  task can't race a segment past finish(). Confidence 0.75.
//  Review: Kev + claude-opus-5-5, 2026-09-26 (3) — PR #412 review fold: `isAvailable` asks whether the
//  analyzer can serve THIS locale (cached async check, AppleSpeechAvailability), not whether the device
//  has SpeechAnalyzer at all; otherwise the mic read ready and the listen failed at once. Confidence 0.8.
//  Review: Kev + claude-opus-5-5, 2026-09-27 — `realignClientRate`: with the speakers at 44.1 kHz and the
//  mic at 48 kHz, the node kept the speakers' rate after the input pin and `start()` threw -10868 on every
//  Mac listen (build 375, "The microphone couldn't start"). Realigned to the mic's rate before the tap.
//  Reproduced outside the app with and without the realign. Confidence 0.8 (one Mac, one rate pair).
//  Review: same day (2), #435 review — the realign runs after the voice-processing back-out (a VP toggle
//  reconfigures the unit and would discard it) and never under VPIO (unverified there). Confidence 0.8.
//  Review: Kev + claude-opus-5-5, 2026-10-16 — `hearsRoom` (off unless the shell opts in): the tap also
//  feeds a SoundContextListener, built off the audio thread on the first buffer and rebuilt on a format
//  change, reset per listen; `soundContext` is what this listen heard. Its own lock, never nested in
//  `lock`. Verify-by-launch owed (the stream path matched the file path in the eval, 60/60). Confidence 0.7.

//  Review: Kev + claude-opus-5-5, 2026-10-17 — Mac voice processing comes back behind argv
//  (`-macVoiceProcessing YES`, VoiceProcessingPolicy): decided before the device pin, which now runs only
//  without it (the pin broke VPIO by the third listen); the tap takes channel 0 of VPIO's nine identical
//  channels; and a watchdog (`VoiceProcessingWatchdog`: two looks a deadline apart, more after a
//  route-change reinstall, which restarts the count) backs a starved listen out to the plain mic for the
//  rest of the engagement (`releaseAudioHardware` re-arms). The channel-count back-out is gone: 9 channels
//  is VPIO's healthy shape. `echoCancellationLive` is `lock`-guarded so a reader never waits on an engine
//  start. Confidence 0.7: probes, verify-by-launch owed.
//  Review: Kev + claude-opus-5-5, 2026-10-25 — #640 nit: a route-change reinstall after the watchdog's
//  looks had ended cleared `echoCancellationLive` for the rest of the listen. The reinstall now starts a
//  fresh run of looks unless one is pending (`watchdogLookPendingFor`, under `engineLock`; scheduling
//  moved inside the lock). Confidence 0.75: the rule is pinned, the route change is verify-by-launch.
//  Review: same day (2) — Mac voice processing is on by default (`macEnabled`, VoiceProcessingPolicy). Confidence 0.75.
//  Review: claude-opus-5-5, 2026-11-16 (#852) — the tap also feeds an `UtteranceRecorder` when the shell opts in
//  (`capturesUtteranceAudio`, off by default): the listen's mono audio, bounded at 60 s, reset per listen, never
//  on disk, for the polish pass at the endpoint. Same tap buffer the recogniser hears; no engine or lock change
//  (the recorder has its own lock, taken outside `lock`). Verify-by-launch owed. Confidence 0.7.
//  Review: claude-opus-5-5, 2026-11-16 (review fold, #852) — the capture reads through `UtteranceRecorder.append(_:)`
//  (channels averaged, an unreadable buffer marks the audio truncated), starts per listen via `beginListen` (a
//  `.watches` listen records nothing; the switch applies at a listen's start, never mid-listen). Confidence 0.7.
//  Review: claude-opus-5-5, 2026-11-19 — localisation: the speech-permission failure resolves from M1K3Voice's
//  catalog (`bundle: .module`); `lastFailure` is display-only (voice screens + log). English unchanged.
//  Review: Kev + claude-opus-5.5, 2026-11-26 — `keepsMicRunningBetweenListens` for voice behind the lock (salvaged
//  from spike/bg-voice): iOS refuses to START the mic engine in the background (avfaudio 'what', 2026-11-17) but
//  leaves a running one alone, so while the shell holds this on, a listen's end drops only the tap and the next
//  listen reuses the running engine. `releaseAudioHardware` still stops it (the end of voice mode). Spike: 8/8
//  background re-listens, 0 errors. Confidence 0.75: verify-by-launch, per this file's convention.
//  #909 second pass: `startKeepingMicRunning()` also STARTS the engine when no listen holds it, called at `.inactive`
//  (still in front), so a lock that lands while M1K3 thinks or speaks still finds a running engine to listen on.
//  Review: Kev + claude-sonnet-5-6, 2026-12-30 — the readiness gate asks for a clock on the NODE too
//  (`MicTapFormatGate.canTapNode`): the format-nil tap aborted on a 0 Hz node. Confidence 0.7.

import AVFoundation
import Foundation
import os
import Speech

/// `@unchecked Sendable`, guarded by TWO locks with a fixed order
/// (`engineLock` outer, `lock` inner — never the reverse):
/// - `lock` guards the recognition state (`generation`, `request`, `task`,
///   `continuation`) and the audio-tap closure only appends to the (lock-held)
///   request.
/// - `engineLock` guards the shared `AVAudioEngine` and its `engineOwner: UInt64?`
///   ownership stamp: every engine mutation (install/start/teardown/route-change
///   reinstall) acts only if it still owns the engine for the current generation,
///   so a superseded session can never strip a successor's live tap. This second
///   lock is load-bearing for the whole session-lifetime race story — see the
///   `engineLock` declaration below for why it is deliberately separate from `lock`.
/// A third, `soundLock`, guards only the room classifier (`hearsRoom`) and is never
/// held together with either of the others.
public final class AppleSpeechTranscriber: TranscriptionProvider, @unchecked Sendable {
    public let name = "Apple Speech"

    /// This provider owns its own `AVAudioEngine`, so we can put voice processing
    /// on the input node (see `enableVoiceProcessing`). WhisperKit's engine lives
    /// inside that package and cannot be reached, which is the whole reason the
    /// router needs to know the difference.
    public let attemptsEchoCancellation = true

    private static let log = Logger(subsystem: "app.m1k3", category: "stt")

    private let locale: Locale
    private let audioEngine = AVAudioEngine()
    private let lock = NSLock()
    /// Serialises engine teardown/reinstall (stop + removeTap + installTap)
    /// between `stopListening` and the route-change handler, which now run on
    /// different threads. SEPARATE from `lock` on purpose: the tap closure takes
    /// `lock`, so guarding `audioEngine.stop()` with it would re-introduce the
    /// inversion `stopListening` documents. The tap closure never takes this one.
    private let engineLock = NSLock()
    private var request: SFSpeechAudioBufferRecognitionRequest?
    private var task: SFSpeechRecognitionTask?
    /// The SpeechAnalyzer session, when this listen runs on it instead of
    /// `request`/`task` (guarded by `lock`, like them). Exactly one of the two
    /// recognizers is live per listen.
    private var analyzer: AnalyzerLiveRecognition?
    /// The analyzer path's fold + endpoint (AnalyzerRecognitionPolicy, tested),
    /// reset per listen; `analyzerEnding` makes the self-ended listen fire once.
    private var analyzerFold = AnalyzerTranscriptFold(finality: .endsListen)
    private var analyzerEndpoint = AnalyzerEndpoint(finality: .endsListen)
    private var analyzerEnding = false
    /// Whether the analyzer can serve `locale` right now (guarded by `lock`):
    /// nil until the async check lands, then refreshed by every listen's outcome.
    private var analyzerServesLocale: Bool?
    private var continuation: AsyncStream<TranscriptSegment>.Continuation?
    /// One-shot breadcrumb flag (guarded by `lock`): the mono-mixdown adapter
    /// failing soft on a >2-channel device is a silent-capture risk and must
    /// log — once, not at tap-callback rate.
    private var mixdownFallbackLogged = false
    /// Room context (SoundContext). Guarded by `soundLock`, its own lock: the tap takes it
    /// only after releasing `lock`, never inside it.
    private let soundLock = NSLock()
    private var hearsRoomStored = false
    private var soundListener: SoundContextListener?
    private var soundListenerBuilding = false
    /// The listen's audio for the polish pass (#852). Its own lock; the tap feeds it outside `lock`.
    /// Off until the shell opts in (`capturesUtteranceAudio`), reset per listen, memory-only.
    private let utteranceRecorder = UtteranceRecorder()
    /// Observes `.AVAudioEngineConfigurationChange` so a route flip (a Bluetooth
    /// mic connecting, or capture forcing the A2DP→HFP profile switch) reinstalls
    /// the tap on the NEW input format instead of leaving it deaf on the old one.
    private var configObserver: NSObjectProtocol?
    /// Session identity (guarded by `lock`). Bumped by every start AND stop, so a
    /// callback or in-flight `begin()` belonging to a superseded session can prove
    /// it is stale and no-op instead of tearing down (or arming) the wrong session.
    /// AsyncStream.Continuation is not Equatable and a nil-check can't distinguish
    /// "stopped" from "restarted", so the counter is the only correct identity.
    private var generation: UInt64 = 0
    /// This session's finality policy (guarded by `lock`, set at start). Under
    /// `.keepsListening`, recognizer-initiated finality restarts recognition
    /// instead of ending the listen — see FinalityPolicy.
    private var sessionFinality: FinalityPolicy = .endsListen
    /// Whether this session has yielded any non-empty text (guarded by `lock`).
    /// The restart gate: a listen that has captured nothing ends exactly as
    /// before, preserving the consumer's empty-listen parking.
    private var sessionHasText = false
    /// Which generation's tap is currently installed on the bus / engine armed
    /// (nil = idle). Guarded by `engineLock` — mutated and read ONLY inside an
    /// engineLock hold, alongside the engine op it authorizes. This is what makes
    /// the stale-cleanup paths (a superseded begin's unwind/epilogue, a stop for a
    /// session that already handed the mic on) safe: they tear the engine down
    /// only if they still own it, so they can never strip a successor's live tap
    /// or stop its running engine. The shared `AVAudioEngine` had session identity
    /// only in its state before; now it has an explicit owner.
    private var engineOwner: UInt64?
    /// The format the live tap was installed at — `engineLock`-guarded like
    /// `engineOwner`. The configuration-change handler compares it with the
    /// format read back to decide keep / restart / reinstall.
    private var installedTapFormat: MicTapFormat?
    /// The last voice-processing decision we logged, so the per-listen line
    /// only fires when it CHANGES — a re-arm storm otherwise buries it under
    /// the os_log rate limiter (2026-09-12).
    private var lastLoggedVPDecision: String?
    /// The last input-device census we logged (dedup, same reason as
    /// `lastLoggedVPDecision`).
    private var lastLoggedInputDevice: String?
    /// Mac voice processing (on unless argv `-macVoiceProcessing NO`), read once.
    private let macVoiceProcessingEnabled = VoiceProcessingPolicy.macEnabled()
    /// VPIO starved this engagement (`VoiceProcessingWatchdog`), so listens stay on
    /// the plain mic until `releaseAudioHardware`. Guarded by `engineLock`.
    private var voiceProcessingStarved = false
    /// The watchdog saw VPIO deliver on the latest listen. Guarded by `lock`, not
    /// `engineLock`, so a reader never waits out an engine start.
    private var echoCancellationLiveStored = false
    /// Bumped by every tap install (guarded by `engineLock`), so the watchdog can
    /// tell a route-change reinstall restarted the buffer count since its last look.
    private var tapInstalls: UInt64 = 0
    /// The listen (generation) whose next watchdog look is scheduled, if any. Guarded
    /// by `engineLock`: a route-change reinstall re-arms only when no look is pending.
    private var watchdogLookPendingFor: UInt64?
    /// Buffers the tap has delivered since it was installed: the watchdog's one
    /// signal. Guarded by `lock` (the tap already takes it per buffer).
    private var tapBuffersSinceInstall = 0
    /// Why the current/most recent session ended without a word, when the
    /// recogniser (not the caller) ended it — see `lastFailure`. Guarded by `lock`.
    private var lastFailureMessage: String?
    /// See `keepsMicRunningBetweenListens`. Guarded by `engineLock`, beside the engine ops it changes.
    private var keepsEngineRunningStored = false

    /// Whether listens also run SoundAnalysis's sound classifier (about 1.4% of real time,
    /// 63 MB while on). Off by default: chat dictation and the MCP listen don't need it.
    public var hearsRoom: Bool {
        get { soundLock.withLock { hearsRoomStored } }
        set {
            soundLock.withLock {
                hearsRoomStored = newValue
                if !newValue { soundListener = nil }
            }
        }
    }

    /// True once voice processing (echo cancellation) is confirmed delivering audio
    /// on the latest listen: the one state in which the mic may hear the room while
    /// M1K3 speaks. False on a plain mic, before the watchdog's check, and after a
    /// starve. Cleared by `releaseAudioHardware`.
    public var echoCancellationLive: Bool {
        lock.withLock { echoCancellationLiveStored }
    }

    /// While on, a listen's end drops the tap and leaves the engine running, and the next listen reuses it. iOS
    /// refuses to start the mic engine in the background but leaves a running one alone, so this is what lets a
    /// voice conversation listen again behind the lock. Off by default; `releaseAudioHardware` stops the engine
    /// whatever this says, so leaving voice mode still lets go of the mic.
    public var keepsMicRunningBetweenListens: Bool {
        get { engineLock.withLock { keepsEngineRunningStored } }
        set { engineLock.withLock { keepsEngineRunningStored = newValue } }
    }

    /// Turn `keepsMicRunningBetweenListens` on AND make sure the engine is running now, while the app is still in
    /// front: called as the app goes inactive, so a lock that lands while M1K3 is thinking or speaking (no listen,
    /// engine stopped) still leaves a running engine for the next listen, which iOS would refuse to start behind
    /// the lock. A listen that holds the engine already has it running. `releaseAudioHardware` undoes it.
    public func startKeepingMicRunning() {
        engineLock.withLock {
            keepsEngineRunningStored = true
            guard engineOwner == nil, !audioEngine.isRunning else { return }
            audioEngine.prepare()
            do {
                try audioEngine.start()
                Self.log.notice("stt engine started ahead of the lock (no listen held it)")
            } catch {
                Self.log.error("stt engine would not start ahead of the lock: \(error.localizedDescription, privacy: .public)")
            }
        }
    }

    public init(locale: Locale = .current) {
        self.locale = locale
        Task { [weak self, locale] in
            let serves = await AnalyzerLiveRecognition.servesLocale(locale)
            self?.lock.withLock { self?.analyzerServesLocale = serves }
        }
    }

    /// Available when a recogniser exists for the locale, is ready, and supports
    /// on-device recognition (our privacy floor). Authorization is requested at
    /// `startListening` time, not here.
    /// The analyzer's locale + asset check is async, so it is cached (see
    /// `analyzerServesLocale`); SFSpeech's own check answers otherwise. A device
    /// that merely HAS SpeechAnalyzer no longer counts (PR #412 review).
    public var isAvailable: Bool {
        let serves = lock.withLock { analyzerServesLocale }
        if AppleSpeechAvailability.isAvailable(analyzerServesLocale: serves, legacyAvailable: false) { return true }
        guard let recognizer = SFSpeechRecognizer(locale: locale) else { return false }
        return AppleSpeechAvailability.isAvailable(
            analyzerServesLocale: serves,
            legacyAvailable: recognizer.isAvailable && recognizer.supportsOnDeviceRecognition
        )
    }

    /// Why the most recent listen ended without yielding a word, if the
    /// recogniser ended it: authorization refused, no recogniser for the locale,
    /// the mic route not ready, or the engine failing mid-listen. The stream
    /// itself can't say (AsyncStream is non-throwing), so the consumer reads
    /// this when a listen ends empty and decides whether that was silence or a
    /// failure worth putting on screen — until 2026-09-03 the simulator's
    /// "Failed to initialize recognizer" looked exactly like silence. Cleared
    /// when a new session starts; a superseded session can't overwrite it.
    public var lastFailure: String? {
        lock.withLock { lastFailureMessage }
    }

    /// Record why a session ended empty. Generation-scoped like every other
    /// late path here: a superseded begin()'s unwind must not write over the
    /// successor session's (clean) slate.
    private func recordFailure(_ message: String, ifGeneration expected: UInt64? = nil) {
        lock.withLock {
            if let expected, expected != generation { return }
            lastFailureMessage = message
        }
    }

    public func startListening() throws -> AsyncStream<TranscriptSegment> {
        try startListening(finality: .endsListen)
    }

    public func startListening(finality: FinalityPolicy) throws -> AsyncStream<TranscriptSegment> {
        stopListening()
        // A new listen hears its own room: the last listen's sounds are forgotten.
        soundLock.withLock { soundListener }?.reset()
        // A barge-in watch hears M1K3's own answer: its audio is never a turn's, so it isn't kept.
        utteranceRecorder.beginListen(recording: finality != .watches)
        return AsyncStream { continuation in
            let generation = lock.withLock {
                self.generation &+= 1
                self.continuation = continuation
                self.sessionFinality = finality
                self.sessionHasText = false
                self.lastFailureMessage = nil
                return self.generation
            }
            // Consumer cancellation (task torn down without a paired
            // stopListening) must release the mic structurally. Gated on
            // .cancelled: .finished only ever originates from stopListening
            // itself, and the generation scope keeps a cancelled OLD consumer
            // from killing a newer session.
            continuation.onTermination = { [weak self] reason in
                if case .cancelled = reason { self?.stopListening(ifGeneration: generation) }
            }
            Task { await self.begin(continuation, generation: generation) }
        }
    }

    public func stopListening() {
        stopListening(ifGeneration: nil)
    }

    /// Tear down the CURRENT session — but only if it is still the session the
    /// caller belongs to. `nil` means "whatever is live now" (the public stop);
    /// a stale generation no-ops, so a superseded session's late callbacks can
    /// never kill their successor. Claiming also bumps `generation`, which is
    /// what invalidates an in-flight `begin()` (see its re-checks).
    private func stopListening(ifGeneration expected: UInt64?) {
        let claimed = lock.withLock {
            () -> (UInt64, SFSpeechAudioBufferRecognitionRequest?, SFSpeechRecognitionTask?,
                   AsyncStream<TranscriptSegment>.Continuation?, NSObjectProtocol?)? in
            if let expected, expected != generation { return nil }
            let claimedGeneration = generation
            generation &+= 1
            let captured = (claimedGeneration, request, task, continuation, configObserver)
            request = nil
            task = nil
            continuation = nil
            configObserver = nil
            return captured
        }
        guard let (claimedGeneration, request, task, continuation, observer) = claimed else { return }
        // Only the claiming stop takes the analyzer (a stale one returned above).
        let analyzer = lock.withLock { () -> AnalyzerLiveRecognition? in
            defer { self.analyzer = nil }
            return self.analyzer
        }
        analyzer?.stop()
        // Tear the engine down only if THIS claimed session still owns it — a
        // begin() that hasn't armed yet leaves ownership with an older/nil value,
        // so this no-ops and begin's own commit-point cleans up. Prevents a stop
        // from stripping a successor that armed in the gap. Engine ops run OUTSIDE
        // `lock`: `audioEngine.stop()` blocks on in-flight tap callbacks, which
        // take `lock` — holding it would be the inversion this file documents.
        teardownEngineIfOwner(claimedGeneration)
        if let observer { NotificationCenter.default.removeObserver(observer) }
        request?.endAudio()
        task?.cancel()
        continuation?.finish()
    }

    /// Tear down the engine + tap IFF `generation` still owns them (guarded by
    /// `engineLock`). A stale caller no-ops rather than killing the live session.
    private func teardownEngineIfOwner(_ generation: UInt64) {
        engineLock.withLock {
            guard engineOwner == generation else { return }
            if !keepsEngineRunningStored { audioEngine.stop() }
            audioEngine.inputNode.removeTap(onBus: 0)
            engineOwner = nil
            installedTapFormat = nil
            lock.withLock { echoCancellationLiveStored = false }
        }
    }

    // MARK: - Private

    /// Request authorization, then wire the mic into a streaming recognition
    /// request. On any failure the stream simply finishes (the caller sees no
    /// segments and can surface "couldn't start listening").
    ///
    /// Runs off-actor from an unstructured Task, so a stop (or a restart) can
    /// land at ANY suspension — most dramatically while `authorized()` sits in
    /// the system TCC dialog for seconds. Every step therefore re-proves the
    /// session is still current before touching shared engine state, and the
    /// commit-point epilogue after `engine.start()` re-checks once more: without
    /// it, a stop landing between the task store and the start left the mic
    /// recording with no owner and no teardown path.
    private func begin(
        _ continuation: AsyncStream<TranscriptSegment>.Continuation,
        generation: UInt64
    ) async {
        // supportsOnDeviceRecognition is part of the guard, not just the
        // request config: the file's privacy floor is on-device REQUIRED, and
        // a recogniser that can't run offline must read unavailable rather
        // than fall through to a request that could reach Apple's servers
        // (review fold, #129 — previously only `isAvailable` was re-checked
        // here and in restartRecognition).
        guard await Self.authorized() else {
            // Display-only: `lastFailure` reaches `VoiceLoopController.lastError`, which only the voice screens
            // and the log read.
            recordFailure(
                String(
                    localized: "Speech recognition isn't allowed — check Settings › Privacy & Security.",
                    bundle: .module,
                    comment: "Voice mode error. Settings › Privacy & Security must match the system's own localized names for the Settings app and that pane."
                ),
                ifGeneration: generation
            )
            continuation.finish()
            return
        }
        // SpeechAnalyzer first (2026-09-26); SFSpeech below when it can't serve
        // this listen on-device right now (see AnalyzerLiveRecognition.start).
        if let analyzer = await AnalyzerLiveRecognition.start(
            locale: locale,
            onResult: { [weak self] text, isFinal in
                self?.analyzerResult(text: text, isFinal: isFinal, generation: generation, continuation: continuation)
            },
            onError: { [weak self] error in
                guard let self else { return }
                Self.log.error("speech analyzer failed mid-listen — ending: \(error.localizedDescription, privacy: .public)")
                self.recordFailure(error.localizedDescription, ifGeneration: generation)
                self.stopListening(ifGeneration: generation)
            }
        ) {
            lock.withLock { analyzerServesLocale = true }
            beginAnalyzer(analyzer, continuation, generation: generation)
            return
        }
        lock.withLock { analyzerServesLocale = false }
        guard let recognizer = SFSpeechRecognizer(locale: locale),
              recognizer.isAvailable,
              recognizer.supportsOnDeviceRecognition
        else {
            recordFailure("Speech recognition isn't available right now.", ifGeneration: generation)
            continuation.finish()
            return
        }

        let request = Self.makeRequest(recognizer: recognizer)
        // Store the request before installing the tap (so the first audio buffers
        // aren't dropped by `self.request` still being nil when the tap fires) —
        // atomically with the liveness re-check: a stop that landed during the
        // authorization suspension already bumped the generation, and a stale
        // begin must not clobber a successor session's request.
        let stillCurrent = lock.withLock {
            guard generation == self.generation else { return false }
            self.request = request
            // Re-arm the mixdown-fallback breadcrumb per SESSION: this object
            // is an app-lifetime singleton, so a launch-scoped flag would log
            // the first fallback ever and then go silent for every later
            // session — on this device or any other (post-merge review, #127).
            self.mixdownFallbackLogged = false
            return true
        }
        guard stillCurrent else {
            // Never touch the engine here: a newer session may own it.
            continuation.finish()
            return
        }

        // A Bluetooth mic engaging (or TCC settling) can leave the input format
        // degenerate at this instant; refuse a dead tap rather than capture
        // silence. The route-change observer below reinstalls once it's ready.
        // Installing also CLAIMS engine ownership for this generation (under
        // engineLock, atomically with the install) so every later teardown can
        // check it. A stale generation never installs.
        guard installTapAsOwner(generation) else {
            Self.log.error("mic input route not ready or session superseded — not listening")
            recordFailure("The microphone isn't ready yet.", ifGeneration: generation)
            stopListening(ifGeneration: generation)
            continuation.finish()
            return
        }
        observeConfigurationChanges(ifGeneration: generation)

        let task = makeRecognitionTask(
            recognizer: recognizer, request: request,
            generation: generation, continuation: continuation
        )

        let taskAccepted = lock.withLock {
            guard generation == self.generation else { return false }
            self.task = task
            return true
        }
        guard taskAccepted else {
            // A stop claimed the session while the recognition task was being
            // created: unwind this begin()'s pieces. teardownEngineIfOwner only
            // touches the engine if WE still own it — if the claiming stop (or a
            // successor) already took ownership, this no-ops, so we never strip a
            // successor's tap.
            task.cancel()
            request.endAudio()
            teardownEngineIfOwner(generation)
            continuation.finish()
            return
        }

        // Start the engine only while we still own it (guarded inside engineLock);
        // a stop that claimed us between the task store and here already flipped
        // ownership, so startEngineIfOwner no-ops and the epilogue finishes us.
        switch startEngineIfOwner(generation) {
        case .notOwner:
            // A newer session owns the engine; just release our non-engine pieces.
            request.endAudio()
            task.cancel()
            continuation.finish()
            return
        case .failed:
            recordFailure("The microphone couldn't start.", ifGeneration: generation)
            stopListening(ifGeneration: generation)
            continuation.finish()
            return
        case .started:
            armVoiceProcessingWatchdog(generation)
        }

        // COMMIT-POINT EPILOGUE: the engine is now RUNNING and we owned it through
        // the start. If a stop claimed the session in the gap between the start
        // and this check, its teardownEngineIfOwner may have run BEFORE we set
        // ownership (no-op then) — so tear our own engine down now. Guarded by
        // ownership, so if a successor has since armed, we leave it alone.
        //
        // A racing stopListening for THIS generation may have already called
        // endAudio()/cancel()/finish() on these same request/task/continuation
        // objects. The double call is INTENTIONAL and safe: the engine stop is
        // deduplicated by the ownership check in teardownEngineIfOwner, and
        // endAudio()/cancel()/finish() are each idempotent (the standard defensive
        // idiom) — so the two teardown paths coincide harmlessly rather than
        // needing a single serialised owner of the non-engine pieces too.
        let staleAfterStart = lock.withLock { generation != self.generation }
        if staleAfterStart {
            teardownEngineIfOwner(generation)
            request.endAudio()
            task.cancel()
            continuation.finish()
        }
    }

    // MARK: - SpeechAnalyzer path

    /// The analyzer twin of `begin()`'s engine stanza: the same liveness checks at
    /// the same points, with the analyzer session in place of request + task. The
    /// analyzer is already running (it waits on input), so there is no task to
    /// store; every unwind stops it.
    private func beginAnalyzer(
        _ analyzer: AnalyzerLiveRecognition,
        _ continuation: AsyncStream<TranscriptSegment>.Continuation,
        generation: UInt64
    ) {
        let stillCurrent = lock.withLock {
            guard generation == self.generation else { return false }
            self.analyzer = analyzer
            self.analyzerFold = AnalyzerTranscriptFold(finality: sessionFinality)
            self.analyzerEndpoint = AnalyzerEndpoint(finality: sessionFinality)
            self.analyzerEnding = false
            self.mixdownFallbackLogged = false
            return true
        }
        guard stillCurrent else {
            analyzer.stop()
            continuation.finish()
            return
        }
        Self.log.notice("listening on SpeechAnalyzer")
        guard installTapAsOwner(generation) else {
            Self.log.error("mic input route not ready or session superseded — not listening")
            recordFailure("The microphone isn't ready yet.", ifGeneration: generation)
            stopListening(ifGeneration: generation)
            analyzer.stop()
            continuation.finish()
            return
        }
        observeConfigurationChanges(ifGeneration: generation)
        switch startEngineIfOwner(generation) {
        case .notOwner:
            analyzer.stop()
            continuation.finish()
            return
        case .failed:
            recordFailure("The microphone couldn't start.", ifGeneration: generation)
            stopListening(ifGeneration: generation)
            analyzer.stop()
            continuation.finish()
            return
        case .started:
            armVoiceProcessingWatchdog(generation)
        }
        // Commit-point epilogue, as in begin(): a stop that landed between the
        // start and here may have run its engine teardown before we owned it.
        if lock.withLock({ generation != self.generation }) {
            teardownEngineIfOwner(generation)
            analyzer.stop()
            continuation.finish()
        }
    }

    /// One analyzer result: fold it into the consumer's contract, yield, and end
    /// the listen if the endpoint says so. Generation-gated like SFSpeech's callback.
    private func analyzerResult(
        text: String,
        isFinal: Bool,
        generation: UInt64,
        continuation: AsyncStream<TranscriptSegment>.Continuation
    ) {
        // Yield UNDER `lock`, like the closing yield in endAnalyzerListen: the
        // audio thread can end the listen at any moment, and a segment yielded
        // after that end's finish() would be dropped (review, 2026-09-26). Once
        // ending has begun, the closing segment already carries this text.
        let ends = lock.withLock { () -> Bool in
            guard generation == self.generation, !analyzerEnding else { return false }
            if let segment = analyzerFold.ingest(text: text, isFinal: isFinal) {
                sessionHasText = true
                continuation.yield(segment)
            }
            analyzerEndpoint.result(isFinal: isFinal, hasText: analyzerFold.hasText)
            return analyzerEndpoint.shouldEnd
        }
        if ends { endAnalyzerListen(generation: generation) }
    }

    /// The analyzer path ending a listen itself (AnalyzerEndpoint): yield the
    /// dictation's one final, then stop. Off the calling thread: this can fire
    /// from the tap's render callback, and stopping the engine there would
    /// block on the very callback it runs in.
    private func endAnalyzerListen(generation: UInt64) {
        // Claim + closing yield under `lock`, so no result can be yielded after
        // it; only the stop (which blocks on the engine) leaves the thread.
        let claimed = lock.withLock { () -> Bool in
            guard generation == self.generation, !analyzerEnding else { return false }
            analyzerEnding = true
            if let closing = analyzerFold.closingSegment() { continuation?.yield(closing) }
            return true
        }
        guard claimed else { return }
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            self?.stopListening(ifGeneration: generation)
        }
    }

    /// RMS of the (mono, float) tap buffer for AnalyzerEndpoint; a non-float
    /// buffer reads as loud, so it can never end a listen early.
    private static func level(of buffer: AVAudioPCMBuffer) -> Float {
        guard let channel = buffer.floatChannelData?[0], buffer.frameLength > 0 else { return 1 }
        let samples = Array(UnsafeBufferPointer(start: channel, count: Int(buffer.frameLength)))
        return AnalyzerEndpoint.rms(samples)
    }

    /// One recognition request, configured in ONE place so a mid-listen restart
    /// can't drift from the session's original settings. `addsPunctuation` +
    /// `.dictation` are deliberate (2026-08-15): punctuated partials give
    /// UtteranceCompleteness a real terminal-punctuation signal (previously the
    /// hold branch could barely engage on this engine), and the dictation hint
    /// biases the recognizer toward long-form speech.
    private static func makeRequest(recognizer: SFSpeechRecognizer) -> SFSpeechAudioBufferRecognitionRequest {
        let request = SFSpeechAudioBufferRecognitionRequest()
        request.shouldReportPartialResults = true
        request.requiresOnDeviceRecognition = recognizer.supportsOnDeviceRecognition
        request.addsPunctuation = true
        request.taskHint = .dictation
        return request
    }

    /// The recognition callback, shared by the initial task and every
    /// mid-listen restart. Non-final confidence is yielded as nil — Apple
    /// reports a meaningless 0.0 on non-final segments, and folding that into
    /// the sanitizer's gate read as "measured zero" rather than "unknown".
    private func makeRecognitionTask(
        recognizer: SFSpeechRecognizer,
        request: SFSpeechAudioBufferRecognitionRequest,
        generation: UInt64,
        continuation: AsyncStream<TranscriptSegment>.Continuation
    ) -> SFSpeechRecognitionTask {
        recognizer.recognitionTask(with: request) { [weak self] result, error in
            guard let self else { return }
            // Generation-scoped on BOTH exits: stopListening endAudio()s then
            // cancel()s the old task, so a superseded session comes back as a
            // late isFinal OR a cancel-error — either used to tear down the NEW
            // session's engine/tap/continuation. Only Apple's benign no-speech
            // error routes through the restart decision like isFinal (silence
            // wearing an error type); every OTHER error ends the listen and is
            // logged — a revoked authorization or broken model must not be
            // masked as segment-boundary churn (review fold, #129).
            if let error {
                self.recognizerReachedFinality(
                    generation: generation, continuation: continuation, error: error
                )
                return
            }
            guard let result else { return }
            let text = result.bestTranscription.formattedString
            // Generation-gate the SHARED continuation exactly as the error branch
            // above (and the WhisperKit sibling's onState) do: a superseded session's
            // late, non-final partial must not flicker into a continuation the
            // consumer has already asked to finish. Without this the two providers
            // are asymmetric in precisely the dimension this hardening pass unifies.
            // isFinal still routes through the generation-scoped decision below.
            let isCurrent = self.lock.withLock {
                guard generation == self.generation else { return false }
                if !text.isEmpty { self.sessionHasText = true }
                return true
            }
            if isCurrent, !text.isEmpty {
                continuation.yield(TranscriptSegment(
                    text: text,
                    isFinal: result.isFinal,
                    confidence: result.isFinal ? Self.confidence(of: result.bestTranscription) : nil
                ))
            }
            if result.isFinal {
                self.recognizerReachedFinality(generation: generation, continuation: continuation)
            }
        }
    }

    /// The recognizer declared finality on its own — isFinal (error nil) or a
    /// recognition error. Under `.keepsListening` with captured text, benign
    /// finality (isFinal / the no-speech error) is a SEGMENT boundary, not the
    /// end of the listen — restart recognition and keep the engine, tap, and
    /// stream open. A genuine error, or anything else, ends the listen exactly
    /// as before (a stale generation no-ops inside stopListening) — with the
    /// error logged either way, so a hard failure finally leaves its name in
    /// the trail instead of a stream of identical restarts.
    private func recognizerReachedFinality(
        generation: UInt64,
        continuation: AsyncStream<TranscriptSegment>.Continuation,
        error: Error? = nil
    ) {
        let (isCurrent, wantsRestart) = lock.withLock {
            (generation == self.generation,
             sessionFinality.shouldRestart(hasCapturedText: sessionHasText))
        }
        let benign = error.map(RecognizerFinality.isBenignNoSpeech) ?? true
        if let error, isCurrent, !benign {
            let reason = error.localizedDescription
            Self.log.error("recognizer failed mid-listen — ending: \(reason, privacy: .public)")
            recordFailure(reason, ifGeneration: generation)
        }
        guard isCurrent, benign, wantsRestart else {
            stopListening(ifGeneration: generation)
            return
        }
        restartRecognition(generation: generation, continuation: continuation)
    }

    /// Swap in a fresh request + recognition task under the SAME session: the
    /// engine and tap keep running, and the tap reads `self.request` fresh per
    /// buffer, so audio flows into the new request the moment it is stored.
    /// The accumulator's commit-and-continue fold makes the restarted session's
    /// from-empty cumulative partials safe downstream.
    private func restartRecognition(
        generation: UInt64,
        continuation: AsyncStream<TranscriptSegment>.Continuation
    ) {
        guard let recognizer = SFSpeechRecognizer(locale: locale),
              recognizer.isAvailable,
              recognizer.supportsOnDeviceRecognition
        else {
            // Say WHY before ending: the controller's stream-end line can't
            // distinguish this from a normal single-segment end, and
            // unexplained turn-endings are the bug this whole file exists to
            // end (round-2 review).
            Self.log.error("on-device recognizer unavailable at segment restart — ending listen")
            recordFailure("Speech recognition became unavailable.", ifGeneration: generation)
            stopListening(ifGeneration: generation)
            return
        }
        let request = Self.makeRequest(recognizer: recognizer)
        let previous = lock.withLock {
            () -> SFSpeechAudioBufferRecognitionRequest?? in
            guard generation == self.generation else { return nil }
            let old = self.request
            self.request = request
            return .some(old)
        }
        guard let previous else { return } // superseded while deciding — the stop owns teardown
        previous?.endAudio()
        Self.log.notice("recognizer finalized mid-listen — restarting recognition, turn stays open")
        let task = makeRecognitionTask(
            recognizer: recognizer, request: request,
            generation: generation, continuation: continuation
        )
        let accepted = lock.withLock {
            guard generation == self.generation else { return false }
            self.task = task
            return true
        }
        if !accepted {
            task.cancel()
            request.endAudio()
        }
    }

    /// Install this session's tap AND claim engine ownership atomically under
    /// `engineLock`. Refuses (false) if the session is already superseded or the
    /// mic route isn't ready (degenerate format). Installing a fresh tap first
    /// drains any stale one on the bus (idempotent), so a leftover tap can't
    /// collide.
    private func installTapAsOwner(_ generation: UInt64) -> Bool {
        engineLock.withLock {
            guard lock.withLock({ generation == self.generation }) else { return false }
            audioEngine.inputNode.removeTap(onBus: 0)
            guard installInputTap() else { return false }
            engineOwner = generation
            return true
        }
    }

    private enum EngineStartOutcome { case started, notOwner, failed }

    /// Prepare + start the engine IFF `generation` owns it (guarded by
    /// `engineLock`). On failure it relinquishes ownership so a retry/route-change
    /// can re-arm cleanly.
    private func startEngineIfOwner(_ generation: UInt64) -> EngineStartOutcome {
        engineLock.withLock {
            guard engineOwner == generation else { return .notOwner }
            // Kept running between listens (behind the lock): the new tap is already live, and a start here is
            // the one iOS refuses in the background.
            if audioEngine.isRunning { return .started }
            audioEngine.prepare()
            do {
                try audioEngine.start()
                return .started
            } catch {
                // Say so: this branch was silent, and a Bluetooth headset under
                // VPIO + the mixer touch hit it on EVERY listen (-10875) — the
                // loop read twelve empty listens in 400 ms and parked mutely.
                Self.log.error(
                    "audio engine failed to start — listen ends: \(error.localizedDescription, privacy: .public)"
                )
                audioEngine.inputNode.removeTap(onBus: 0)
                engineOwner = nil
                installedTapFormat = nil
                return .failed
            }
        }
    }

    /// Install the mic tap against the CURRENT input format, refusing a
    /// degenerate 0-Hz / 0-channel format — an unsettled route (Bluetooth mic
    /// still engaging, TCC not yet granted). Installing a tap with that format
    /// invalidates the HAL AudioUnit (-10877) and captures nothing. Returns
    /// false when the route isn't ready, so the caller can wait for the
    /// route-change observer to reinstall.
    @discardableResult
    private func installInputTap() -> Bool {
        let inputNode = audioEngine.inputNode
        // A new tap starts the watchdog's count and verdict over, even one that
        // never installs (the old tap is already gone).
        tapInstalls &+= 1
        lock.withLock {
            tapBuffersSinceInstall = 0
            echoCancellationLiveStored = false
        }
        // Keep the engine on the device the USER selected. `AVAudioEngine`
        // resolves its input device once and does not follow a later default
        // change; on this Mac (macOS 27.0) the input node inherited a
        // multi-channel system aggregate (`~:AMS2_Aggregate`, ch=7/9) that
        // STARVES the recogniser — `audioDuration 0`, the instant-endpoint
        // storm — while the selected headset sat unused. Re-pinning per listen
        // (engine stopped here) is the fix `VoiceProcessingPolicy` alone could
        // not be: no VP toggle unbinds a wrongly-chosen device. 2026-09-12.
        // Since 2026-10-17 the pin runs only WITHOUT voice processing (below): under
        // VPIO the unit reports the speakers as its device, and re-pointing it at
        // the mic broke the third listen.
        // BEFORE reading the format: voice processing CHANGES it, so a format read
        // first would install a tap that no longer matches the node. Whether to
        // have it on at all is `VoiceProcessingPolicy`'s call: mobile always; the
        // Mac only opted in, on a positively non-Bluetooth input, and never again
        // this engagement once the watchdog has seen it starve.
        let inputIsBluetooth = InputDeviceTransport.defaultInputIsBluetooth()
        let wantsVoiceProcessing = VoiceProcessingPolicy.shouldEnable(
            platform: VoiceProcessingPolicy.current, inputIsBluetooth: inputIsBluetooth,
            macEnabled: macVoiceProcessingEnabled && !voiceProcessingStarved
        )
        // The one line that says which way the policy went — a mute listen
        // with no engine error is otherwise unreadable from the log. Logged
        // only when the decision CHANGES: a re-arm storm re-enters this ~12×/s
        // and the os_log rate limiter would drop the line entirely.
        let vpDecision = "bluetooth=\(inputIsBluetooth.map { String($0) } ?? "unknown") vp=\(wantsVoiceProcessing ? "on" : "off")"
        if vpDecision != lastLoggedVPDecision {
            lastLoggedVPDecision = vpDecision
            Self.log.notice("stt input transport \(vpDecision, privacy: .public)")
        }
        if wantsVoiceProcessing {
            enableVoiceProcessing(on: inputNode)
        } else {
            disableVoiceProcessingIfOn(
                inputNode, reason: voiceProcessingStarved ? "starved this engagement" : "off for this route"
            )
        }
        let voiceProcessed = inputNode.isVoiceProcessingEnabled
        if VoiceProcessingPolicy.pinsInputDevice(voiceProcessing: voiceProcessed) {
            pinInputToDefaultDevice(inputNode)
        }
        // Give the I/O unit's OUTPUT element a render source. With voice
        // processing on, the engine's I/O unit is a VPIO whose output bus
        // renders every cycle regardless; with nothing attached to
        // `outputNode`, that render fails — the phone logged
        // `AURemoteIO … render err: -1` ~330×/s through every listen, think
        // and speak phase (2026-09-03, iPhone 17 Pro; the Mac's log shows
        // none). Touching `mainMixerNode` implicitly connects mixer → output;
        // an input-less mixer renders silence, so the bus is satisfied and
        // nothing audible changes. Volume 0 is belt-and-braces. MOBILE ONLY:
        // on the Mac the same connection engages the OUTPUT device for a
        // mic-only engine — `start()` threw -10875 on a Bluetooth headset and
        // the headset stayed in its call profile after the listen (2026-09-12).
        if VoiceProcessingPolicy.feedsSilentOutputSource(platform: VoiceProcessingPolicy.current) {
            audioEngine.mainMixerNode.outputVolume = 0
        }
        var nodeFormat = inputNode.outputFormat(forBus: 0)
        // After the voice-processing toggle: toggling reconfigures the unit and would
        // discard a realign made before it (#435 review).
        if realignClientRate(inputNode) {
            nodeFormat = inputNode.outputFormat(forBus: 0)
        }
        // The tap's rate must equal the input HARDWARE rate or AVAudioEngine
        // raises an uncaught NSException and the app aborts (2026-09-13: node
        // 44.1 kHz vs mic 48 kHz after a TTS queue, entering voice mode). The
        // tap below installs with format: nil; this is the readiness gate + log.
        let hardwareRate = inputNode.inputFormat(forBus: 0).sampleRate
        let tapRate = MicTapFormatGate.tapSampleRate(nodeRate: nodeFormat.sampleRate, hardwareRate: hardwareRate)
        let format = tapRate.flatMap { rate -> AVAudioFormat? in
            rate == nodeFormat.sampleRate
                ? nodeFormat
                : AVAudioFormat(standardFormatWithSampleRate: rate, channels: nodeFormat.channelCount)
        } ?? nodeFormat
        Self.log.notice(
            """
            stt mic input format \(format.sampleRate, privacy: .public)Hz ch=\(format.channelCount, privacy: .public) \
            (node \(nodeFormat.sampleRate, privacy: .public)Hz, hw \(hardwareRate, privacy: .public)Hz)
            """
        )
        guard MicTapFormatGate.canTapNode(
            nodeRate: nodeFormat.sampleRate, hardwareRate: hardwareRate, channelCount: nodeFormat.channelCount
        ) else {
            Self.log.error("degenerate mic format — not installing tap (route not ready)")
            installedTapFormat = nil
            return false
        }
        // The closure reads `self?.request` FRESH per buffer rather than closing
        // over the request live at install time — now LOAD-BEARING (2026-08-15):
        // a mid-listen recognition restart (FinalityPolicy.keepsListening) swaps
        // `self.request` under the running tap, and fresh-per-buffer reads are
        // exactly what routes audio into the new request without touching the
        // engine. Residual (pre-existing): removeTap(onBus:) is not guaranteed
        // to synchronously drain an in-flight render-thread callback, so a
        // trailing buffer from a just-removed tap could theoretically append a
        // few stray samples into a successor session's request; not observed in
        // practice.
        // ★ 2026-09-13: install with format: nil, NOT the `format` read above.
        // `pinInputToDefaultDevice` changes the input AudioUnit's current device
        // ASYNCHRONOUSLY; `inputNode.outputFormat(forBus:0)` lags the change, so a
        // format read right after the pin can hold the pre-pin device's shape (an
        // inherited aggregate, e.g. multi-channel) while the node settles to the
        // real device (`1 ch 48000 Float32` for the built-in mic). `installTap`
        // validates the explicit format against the node's SETTLED format and
        // throws an UNCAUGHT `com.apple.coreaudio.avfaudio` exception on a
        // mismatch — it terminated the app on launch (2026-09-13). Passing nil
        // makes AVFoundation use its own single current read for both the tap
        // format and the validation, so a mismatch is impossible by construction.
        // `format` above is still the gate + log signal; the buffer arrives in the
        // node's live format and `MonoMixdown` downmixes whatever channel count.
        let firstChannel = VoiceProcessingPolicy.takesFirstChannel(
            platform: VoiceProcessingPolicy.current, voiceProcessing: voiceProcessed
        )
        inputNode.installTap(onBus: 0, bufferSize: 1024, format: nil) { [weak self] buffer, _ in
            // Multi-channel devices go MONO before the recognizer: SFSpeech
            // accepts >2-channel buffers and silently never produces a partial
            // (the 2026-08-14 nine-channel aggregate — VPIO above doesn't
            // engage on aggregates, so the tap sees the raw device format).
            guard let self else { return }
            // Skip the mixdown copy when no session wants the audio — the
            // `self` check alone can't do that (this object is an app-lifetime
            // singleton; sessions are generation-scoped, and it's the nil'd
            // request that marks teardown — post-merge review, #127).
            let (legacyLive, analyzer) = self.lock.withLock { () -> (Bool, AnalyzerLiveRecognition?) in
                self.tapBuffersSinceInstall += 1
                return (self.request != nil, self.analyzer)
            }
            guard legacyLive || analyzer != nil else { return }
            let audible = MonoMixdown.mixIfNeeded(buffer, voiceProcessed: firstChannel)
            self.feedSoundContext(audible)
            self.captureUtterance(audible)
            if let analyzer {
                // SpeechAnalyzer path: meter the level for AnalyzerEndpoint, feed
                // the analyzer outside `lock` (it converts), end if it's time.
                let seconds = Double(audible.frameLength) / audible.format.sampleRate
                let level = Self.level(of: audible)
                let (ends, generation) = self.lock.withLock { () -> (Bool, UInt64) in
                    self.analyzerEndpoint.audio(rms: level, seconds: seconds)
                    return (self.analyzerEndpoint.shouldEnd, self.generation)
                }
                analyzer.append(audible)
                if ends { self.endAnalyzerListen(generation: generation) }
                return
            }
            self.lock.withLock {
                // The adapter fails SOFT (returns the original buffer) if it
                // can't build the mono copy — which would re-open the exact
                // listens-captures-nothing class this fix closes. Leave a
                // breadcrumb, once per session (PR #127 review).
                if audible === buffer, buffer.format.channelCount > 2, !self.mixdownFallbackLogged {
                    self.mixdownFallbackLogged = true
                    Self.log.error(
                        """
                        mono mixdown fell back — recognizer fed \
                        \(buffer.format.channelCount, privacy: .public)-channel audio \
                        (silent-capture risk)
                        """
                    )
                }
                self.request?.append(audible)
            }
        }
        // Record what was ACTUALLY installed, not the pre-pin `format` read:
        // installTap(nil) resolves the node's settled format, so re-read it here
        // (post-install it no longer lags) — otherwise MicTapReinstallPolicy
        // would compare a stale installed-format against the live one on the
        // next configuration change and reinstall the tap needlessly.
        let installed = inputNode.outputFormat(forBus: 0)
        installedTapFormat = MicTapFormat(sampleRate: installed.sampleRate, channelCount: installed.channelCount)
        return true
    }

    /// Turn on Apple's voice-processing IO for this mic: acoustic echo
    /// cancellation, noise suppression and AGC, plus speech-triggered ducking of
    /// whatever else is playing.
    ///
    /// Why it matters (Kev, 2026-08-11): with music on, M1K3 and the music "both
    /// compete as opposed to ducking", and the recogniser hears the room —
    /// including M1K3's own voice, which `echoGrace` can only paper over by
    /// waiting. VPIO's reference signal is the OUTPUT device, so it cancels
    /// anything coming out of the speakers (the music and M1K3 alike) rather than
    /// just muting us in time.
    ///
    /// `enableAdvancedDucking` ducks other audio only while it detects the user
    /// SPEAKING, which is the behaviour asked for — the music stays listenable
    /// and gets out of the way mid-sentence, instead of being flattened for the
    /// whole session.
    ///
    /// Non-fatal by design: VP is unavailable on some aggregate/virtual input
    /// devices, and a plain mic tap is strictly better than no mic. Idempotent —
    /// the route-change handler reinstalls taps and must not re-toggle a live
    /// setting (toggling requires a stopped engine).
    /// Force the engine's input AudioUnit onto the current system default
    /// input device, and log what it was vs is (deduped, so a re-arm storm
    /// can't bury the line under the os_log rate limiter). Best-effort: a
    /// failed read/set leaves the engine as-is (the pre-2026-09-12 behaviour).
    private func pinInputToDefaultDevice(_ inputNode: AVAudioInputNode) {
        #if os(macOS)
            guard let wanted = InputDeviceTransport.defaultInputDeviceID() else { return }
            guard let unit = inputNode.audioUnit else { return }
            var current = AudioDeviceID(0)
            var size = UInt32(MemoryLayout<AudioDeviceID>.size)
            let readStatus = AudioUnitGetProperty(
                unit, kAudioOutputUnitProperty_CurrentDevice, kAudioUnitScope_Global, 0, &current, &size
            )
            let census = "wanted=\(wanted)(\(InputDeviceTransport.deviceName(wanted) ?? "?")) engine=\(readStatus == noErr ? String(current) : "err\(readStatus)")"
            if census != lastLoggedInputDevice {
                lastLoggedInputDevice = census
                Self.log.notice("stt input device \(census, privacy: .public)")
            }
            guard readStatus != noErr || current != wanted else { return }
            var target = wanted
            let setStatus = AudioUnitSetProperty(
                unit, kAudioOutputUnitProperty_CurrentDevice, kAudioUnitScope_Global, 0, &target,
                UInt32(MemoryLayout<AudioDeviceID>.size)
            )
            if setStatus != noErr {
                Self.log.error("stt could not pin input device \(wanted, privacy: .public): \(setStatus, privacy: .public)")
            }
        #endif
    }

    /// Bring the input's client format up to the mic's rate when the node lags it. The
    /// engine's I/O can bind an aggregate at the SPEAKERS' rate (44.1 kHz); after
    /// `pinInputToDefaultDevice` moves it to a 48 kHz mic, the node keeps reporting
    /// 44.1 kHz, the format-nil tap inherits that, and `start()` throws -10868 on every
    /// listen: build 375's "The microphone couldn't start" (2026-09-27, Kev's MacBook).
    /// Reproduced outside the app both ways; `reset()` does not clear it, this does.
    /// Never under voice processing: VPIO does its own rate handling, and this path has
    /// only been verified on the plain HAL unit (Mac voice processing is opt-in, 2026-10-17).
    /// True when it changed the format.
    @discardableResult
    private func realignClientRate(_ inputNode: AVAudioInputNode) -> Bool {
        #if os(macOS)
            let node = inputNode.outputFormat(forBus: 0)
            guard !inputNode.isVoiceProcessingEnabled,
                  let rate = MicTapFormatGate.clientRateToRealign(
                      nodeRate: node.sampleRate, hardwareRate: inputNode.inputFormat(forBus: 0).sampleRate
                  ),
                  let unit = inputNode.audioUnit
            else { return false }
            var description = node.streamDescription.pointee
            description.mSampleRate = rate
            let status = AudioUnitSetProperty(
                unit, kAudioUnitProperty_StreamFormat, kAudioUnitScope_Output, 1, &description,
                UInt32(MemoryLayout<AudioStreamBasicDescription>.size)
            )
            if status == noErr {
                Self.log.notice("stt client rate realigned \(node.sampleRate, privacy: .public)Hz → \(rate, privacy: .public)Hz")
                return true
            }
            Self.log.error("stt could not realign the client rate to \(rate, privacy: .public)Hz: \(status, privacy: .public)")
            return false
        #else
            return false
        #endif
    }

    private func enableVoiceProcessing(on inputNode: AVAudioInputNode) {
        guard !inputNode.isVoiceProcessingEnabled else { return }
        do {
            try inputNode.setVoiceProcessingEnabled(true)
            inputNode.voiceProcessingOtherAudioDuckingConfiguration =
                AVAudioVoiceProcessingOtherAudioDuckingConfiguration(
                    enableAdvancedDucking: true, duckingLevel: .max
                )
            Self.log.notice("stt voice processing on (echo cancellation + speech-triggered ducking)")
        } catch {
            // Worth a trail: this is the difference between "the mic hears the
            // room" and "the mic hears you", and it fails silently otherwise.
            Self.log.error(
                "stt voice processing unavailable — no echo cancellation or ducking on this input: \(error.localizedDescription, privacy: .public)"
            )
        }
    }

    /// Turn voice processing OFF (engine must be stopped — every caller is
    /// under `engineLock` between a stop and a start). Idempotent.
    private func disableVoiceProcessingIfOn(_ inputNode: AVAudioInputNode, reason: String) {
        guard inputNode.isVoiceProcessingEnabled else { return }
        do {
            try inputNode.setVoiceProcessingEnabled(false)
            Self.log.notice("stt voice processing off (\(reason, privacy: .public))")
        } catch {
            Self.log.error(
                "stt voice processing could not be turned off: \(error.localizedDescription, privacy: .public)"
            )
        }
    }

    /// Check that voice processing is delivering audio (`VoiceProcessingWatchdog`).
    /// A no-op without it (the plain mic has no starve) and on iOS (`applies`).
    private func armVoiceProcessingWatchdog(_ generation: UInt64) {
        guard VoiceProcessingWatchdog.applies(platform: VoiceProcessingPolicy.current) else { return }
        engineLock.withLock {
            guard engineOwner == generation, audioEngine.inputNode.isVoiceProcessingEnabled else { return }
            scheduleVoiceProcessingCheck(generation, check: 1, installsAtLastLook: tapInstalls)
        }
    }

    /// Caller holds `engineLock`.
    private func scheduleVoiceProcessingCheck(_ generation: UInt64, check: Int, installsAtLastLook: UInt64) {
        watchdogLookPendingFor = generation
        let (seconds, attoseconds) = VoiceProcessingWatchdog.deadline.components
        let delay = Double(seconds) + Double(attoseconds) / 1e18
        DispatchQueue.global(qos: .userInitiated).asyncAfter(deadline: .now() + delay) { [weak self] in
            self?.checkVoiceProcessing(generation, check: check, installsAtLastLook: installsAtLastLook)
        }
    }

    /// One look, under `engineLock` with the same ownership checks as the
    /// route-change handler, so a stopped or superseded listen is left alone.
    /// Starved: mark the engagement, then reinstall the tap plain (VP off, the pin
    /// back on) and restart, exactly the route-change reinstall. The live session
    /// keeps its recogniser; the tap reads it fresh per buffer.
    private func checkVoiceProcessing(_ generation: UInt64, check: Int, installsAtLastLook: UInt64) {
        engineLock.withLock {
            if watchdogLookPendingFor == generation { watchdogLookPendingFor = nil }
            guard engineOwner == generation,
                  lock.withLock({ generation == self.generation }),
                  audioEngine.inputNode.isVoiceProcessingEnabled else { return }
            let seen = lock.withLock { tapBuffersSinceInstall }
            let decision = VoiceProcessingWatchdog.decision(
                buffersSeen: seen, check: check, reinstalledSinceLastCheck: tapInstalls != installsAtLastLook
            )
            switch decision {
            case .live:
                lock.withLock { echoCancellationLiveStored = true }
                Self.log.notice(
                    "stt echo cancellation live (\(seen, privacy: .public) buffers by look \(check, privacy: .public))"
                )
            case .recheck:
                Self.log.notice("stt voice processing silent at look \(check, privacy: .public) — looking again")
                scheduleVoiceProcessingCheck(generation, check: check + 1, installsAtLastLook: tapInstalls)
            case .starved:
                voiceProcessingStarved = true
                Self.log.error(
                    """
                    stt voice processing starved (no audio in \(check, privacy: .public) looks) \
                    — plain mic for this engagement
                    """
                )
                if audioEngine.isRunning { audioEngine.stop() }
                audioEngine.inputNode.removeTap(onBus: 0)
                // Route not ready: ownership stands, and the configuration-change
                // observer reinstalls when it is.
                guard installInputTap() else { return }
                if audioEngine.inputNode.isVoiceProcessingEnabled {
                    // The disable threw (logged in disableVoiceProcessingIfOn): the
                    // tap is back on the starved unit and this listen stays deaf.
                    Self.log.error("stt voice processing would not turn off — this listen may hear nothing")
                }
                restartEngineAfterConfigurationChange()
            }
        }
    }

    /// Let go of the audio hardware between engagements: no live session →
    /// stop the engine, drop the tap, turn voice processing off and reset the
    /// graph so the HAL closes the input device. Left prepared, the I/O unit
    /// kept the input open — a Bluetooth headset stayed in its 16 kHz call
    /// profile ("reduced speaker & microphone output even after M1K3's
    /// engagement", 2026-09-12). Called by the shell when voice mode or a
    /// dictation ends; a listen still running keeps its hardware.
    public func releaseAudioHardware() {
        // The guard exits the closure, not the function: report whether the
        // hardware was actually released so a listen still winding down (which
        // keeps its hardware) doesn't log "released" (#306 review).
        let released = engineLock.withLock { () -> Bool in
            guard engineOwner == nil else { return false }
            if audioEngine.isRunning { audioEngine.stop() }
            audioEngine.inputNode.removeTap(onBus: 0)
            disableVoiceProcessingIfOn(audioEngine.inputNode, reason: "session over")
            audioEngine.reset()
            installedTapFormat = nil
            // A new engagement gets a fresh try: the starve follows the system's
            // device set, which can change between engagements.
            voiceProcessingStarved = false
            lock.withLock { echoCancellationLiveStored = false }
            return true
        }
        if released {
            Self.log.notice("stt audio hardware released")
        } else {
            Self.log.notice("stt audio hardware kept — a listen still owns the engine")
        }
    }

    private func observeConfigurationChanges(ifGeneration generation: UInt64) {
        let observer = NotificationCenter.default.addObserver(
            forName: .AVAudioEngineConfigurationChange, object: audioEngine, queue: nil
        ) { [weak self] _ in
            self?.handleConfigurationChange(generation: generation)
        }
        // Store only while still the live session — a stale begin() must not
        // plant an observer the racing stop already can't see (it captured and
        // removed the PREVIOUS one when it claimed).
        let accepted = lock.withLock {
            guard generation == self.generation else { return false }
            self.configObserver = observer
            return true
        }
        if !accepted { NotificationCenter.default.removeObserver(observer) }
    }

    /// The engine posted a configuration change. Either a real route change (a
    /// Bluetooth mic connecting, or starting capture forcing the headset's
    /// A2DP→HFP profile switch) — the installed tap is bound to the OLD input
    /// format and now delivers nothing, so reinstall against the new format and
    /// restart — or the same-format notice the iPhone posts ~0.5 s after the
    /// first arm of a session (2026-09-03), where tearing the tap down bounced
    /// the engine for nothing. `MicTapReinstallPolicy` decides from the format
    /// the tap was installed at, the format read back, and whether the engine is
    /// still running (Apple's contract lets it stop itself before posting).
    /// Generation-scoped: an in-flight notification from a removed observer must
    /// not re-arm the engine for a session that has since been stopped
    /// (ownerless hot mic) or install a second tap into a starting successor (a
    /// crash). The whole decision runs under `engineLock` with the ownership
    /// check inside it, so it is atomic against every other engine op.
    private func handleConfigurationChange(generation: UInt64) {
        engineLock.withLock {
            // Only OUR session, still current, still the engine owner.
            guard engineOwner == generation,
                  lock.withLock({ generation == self.generation }) else { return }
            // Judge the read-back the way installInputTap does — at the rate a
            // tap would actually be installed (the hardware's), or a stale node
            // rate would read as a route change on every notice.
            let node = audioEngine.inputNode
            let readBack = node.outputFormat(forBus: 0)
            let currentRate = MicTapFormatGate.tapSampleRate(
                nodeRate: readBack.sampleRate, hardwareRate: node.inputFormat(forBus: 0).sampleRate
            ) ?? 0
            let action = MicTapReinstallPolicy.action(
                installed: installedTapFormat,
                current: MicTapFormat(sampleRate: currentRate, channelCount: readBack.channelCount),
                engineRunning: audioEngine.isRunning
            )
            switch action {
            case .keep:
                Self.log.notice("audio configuration notice — mic format unchanged, engine running; tap kept")
            case .restart:
                Self.log.notice("audio configuration notice — mic format unchanged, engine stopped; restarting")
                restartEngineAfterConfigurationChange()
            case .reinstall:
                Self.log.notice("audio route changed — reinstalling mic tap at the new format")
                audioEngine.inputNode.removeTap(onBus: 0)
                if audioEngine.isRunning { audioEngine.stop() }
                guard installInputTap() else {
                    // Route not ready yet; ownership stands so the next notification retries.
                    return
                }
                restartEngineAfterConfigurationChange()
                // The reinstall cleared echoCancellationLive; look again so barge-in can trust it (#640).
                if VoiceProcessingWatchdog.applies(platform: VoiceProcessingPolicy.current),
                   VoiceProcessingWatchdog.rearmsAfterReinstall(
                       voiceProcessing: audioEngine.inputNode.isVoiceProcessingEnabled,
                       lookPending: watchdogLookPendingFor == generation
                   )
                {
                    scheduleVoiceProcessingCheck(generation, check: 1, installsAtLastLook: tapInstalls)
                }
            }
        }
    }

    /// Caller holds `engineLock`.
    private func restartEngineAfterConfigurationChange() {
        audioEngine.prepare()
        do {
            try audioEngine.start()
        } catch {
            Self.log.error(
                "engine restart after route change failed: \(error.localizedDescription, privacy: .public)"
            )
        }
    }

    private static func authorized() async -> Bool {
        if SFSpeechRecognizer.authorizationStatus() == .authorized { return true }
        return await withCheckedContinuation { cont in
            SFSpeechRecognizer.requestAuthorization { cont.resume(returning: $0 == .authorized) }
        }
    }

    /// Mean per-segment confidence (0...1), or nil when the recogniser reports none.
    private static func confidence(of transcription: SFTranscription) -> Float? {
        let segments = transcription.segments
        guard !segments.isEmpty else { return nil }
        return segments.reduce(0) { $0 + $1.confidence } / Float(segments.count)
    }
}

// MARK: - Utterance audio (the polish pass, #852)

extension AppleSpeechTranscriber: UtteranceAudioProviding {
    public var capturesUtteranceAudio: Bool {
        get { utteranceRecorder.isEnabled }
        set { utteranceRecorder.isEnabled = newValue }
    }

    public func takeUtteranceAudio() -> UtteranceAudio? {
        utteranceRecorder.take()
    }

    /// From the tap: the buffer the recogniser hears, kept for the accurate pass at the endpoint.
    /// The recorder averages channels and marks a buffer it can't read as a hole in the audio.
    fileprivate func captureUtterance(_ buffer: AVAudioPCMBuffer) {
        utteranceRecorder.append(buffer)
    }
}

// MARK: - Room context

extension AppleSpeechTranscriber: SoundContextProviding {
    public var soundContext: SoundContext? {
        soundLock.withLock { soundListener }?.context
    }

    /// From the tap. The listener is built off the audio thread (it loads a 63 MB model), so
    /// the first buffers of a session, or after a route change, go unheard.
    private func feedSoundContext(_ buffer: AVAudioPCMBuffer) {
        let (enabled, listener, building) = soundLock.withLock {
            (hearsRoomStored, soundListener, soundListenerBuilding)
        }
        guard enabled else { return }
        if let listener, listener.accepts(buffer.format) {
            listener.append(buffer)
            return
        }
        guard !building else { return }
        soundLock.withLock { soundListenerBuilding = true }
        nonisolated(unsafe) let format = buffer.format
        DispatchQueue.global(qos: .utility).async { [weak self] in
            let built = SoundContextListener(format: format)
            guard let self else { return }
            soundLock.withLock {
                soundListenerBuilding = false
                guard hearsRoomStored else { return }
                soundListener = built
                // No classifier on this OS: stop trying on every buffer.
                if built == nil { hearsRoomStored = false }
            }
            if built == nil { Self.log.error("room context unavailable: the sound classifier didn't build") }
        }
    }
}
