import M1K3Voice
import Testing

/// Pins the degenerate-format gate that keeps `AppleSpeechTranscriber` from
/// installing a dead audio tap. The live STT mic reads
/// `inputNode.outputFormat(forBus:0)` and, when the audio route hasn't settled
/// (a Bluetooth/HFP mic engaging, or TCC not yet granted), that call returns a
/// degenerate 0-Hz / 0-channel format. Handing THAT to `installTap` invalidates
/// the HAL AudioUnit (kAudioUnitErr_InvalidElement, -10877) and the recogniser
/// captures NOTHING — the "mic won't capture over BLE" bug. The gate is the same
/// `sampleRate > 0` guard StereoCallRecorder already carries, made pure + shared
/// so both capture paths refuse a dead format instead of silently going deaf.
///
/// Review: Kev + claude-sonnet-5-6, 2026-12-30 — `canTapNode`, the gate for the format-nil tap.
struct MicTapFormatGateTests {
    @Test("a normal built-in mic format is usable")
    func builtInIsUsable() {
        #expect(MicTapFormatGate.isUsable(sampleRate: 48000, channelCount: 1))
    }

    @Test("a Bluetooth HFP format (16kHz mono) is usable")
    func bluetoothHFPIsUsable() {
        // The exact format a BLE headset negotiates once HFP engages — it must
        // pass, or dictation over Bluetooth never installs a tap at all.
        #expect(MicTapFormatGate.isUsable(sampleRate: 16000, channelCount: 1))
    }

    @Test("a degenerate 0-Hz format is rejected — the -10877 trigger")
    func zeroHzRejected() {
        #expect(!MicTapFormatGate.isUsable(sampleRate: 0, channelCount: 1))
    }

    @Test("a 0-channel format is rejected")
    func zeroChannelRejected() {
        #expect(!MicTapFormatGate.isUsable(sampleRate: 48000, channelCount: 0))
    }

    @Test("a fully degenerate format (route not ready) is rejected")
    func fullyDegenerateRejected() {
        #expect(!MicTapFormatGate.isUsable(sampleRate: 0, channelCount: 0))
    }

    /// 2026-09-13 11:45, the Mac in voice mode: the node reported 44.1 kHz (the
    /// rate a just-finished 44.1 kHz TTS queue left behind) while the mic's
    /// hardware ran at 48 kHz. AVAudioEngine raised an uncaught NSException —
    /// "Failed to create tap due to format mismatch" — and the app aborted. The
    /// tap must carry the HARDWARE rate; the node's read-back only fills in
    /// when the hardware reports nothing.
    @Test("the tap takes the hardware rate when the node's read-back is stale")
    func staleNodeRateYieldsToHardware() {
        #expect(MicTapFormatGate.tapSampleRate(nodeRate: 44100, hardwareRate: 48000) == 48000)
    }

    @Test("matching rates pass through unchanged")
    func matchingRates() {
        #expect(MicTapFormatGate.tapSampleRate(nodeRate: 48000, hardwareRate: 48000) == 48000)
    }

    @Test("a silent hardware read falls back to the node's rate")
    func hardwareUnreported() {
        #expect(MicTapFormatGate.tapSampleRate(nodeRate: 16000, hardwareRate: 0) == 16000)
    }

    @Test("no usable rate on either side means no tap")
    func bothDegenerate() {
        #expect(MicTapFormatGate.tapSampleRate(nodeRate: 0, hardwareRate: 0) == nil)
    }

    /// 2026-09-27 (375, Kev: "voice first mode always failing"): speakers at 44.1 kHz, mic
    /// at 48 kHz. The engine's I/O bound an aggregate at the OUTPUT rate; re-pinned to the
    /// mic, the node's client format stayed 44.1 kHz, and the format-nil tap inherited it:
    /// `start()` threw -10868 on every listen. Realigning the client rate to the mic's fixed
    /// it (reproduced both ways outside the app).
    @Test("a node rate that lags the mic is realigned to the hardware rate")
    func staleClientRateRealigns() {
        #expect(MicTapFormatGate.clientRateToRealign(nodeRate: 44100, hardwareRate: 48000) == 48000)
    }

    @Test("matching rates, or a side that reports nothing, leave the client format alone")
    func noRealignWhenAgreedOrUnknown() {
        #expect(MicTapFormatGate.clientRateToRealign(nodeRate: 48000, hardwareRate: 48000) == nil)
        #expect(MicTapFormatGate.clientRateToRealign(nodeRate: 0, hardwareRate: 48000) == nil)
        #expect(MicTapFormatGate.clientRateToRealign(nodeRate: 44100, hardwareRate: 0) == nil)
    }

    /// The tap is installed with `format: nil`, so it takes the NODE's format: a node at 0 Hz aborts the app however
    /// healthy the hardware reads ("Failed to initialize active nodes in input chain", -10868). Seen 2026-12-30 on an
    /// iOS 27.2 Simulator entering voice mode after voice processing failed: node 0 Hz, hardware 44.1 kHz.
    @Test("a node with no clock refuses the tap even when the hardware reports one")
    func silentNodeRefusesTheTap() {
        #expect(!MicTapFormatGate.canTapNode(nodeRate: 0, hardwareRate: 44100, channelCount: 2))
    }

    @Test("a stale but real node rate still taps: the hardware rate check covers the rest")
    func staleNodeStillTaps() {
        #expect(MicTapFormatGate.canTapNode(nodeRate: 44100, hardwareRate: 48000, channelCount: 1))
        #expect(MicTapFormatGate.canTapNode(nodeRate: 16000, hardwareRate: 0, channelCount: 1))
        #expect(!MicTapFormatGate.canTapNode(nodeRate: 48000, hardwareRate: 48000, channelCount: 0))
    }
}
