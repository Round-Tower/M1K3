package app.m1k3.ai.domain.voice

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * What voice mode draws when the face is set to None: a row of bars. While M1K3 listens they are
 * the microphone's level, newest on the right ([heard]). While it thinks or speaks there is no
 * level to read (the voice is played by the phone, not sampled), so the row is DRAWN: a low
 * ripple, or a swell that travels ([drawn]). At rest the row is flat.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "when no avatar is enabled - voice mode should used out auto visualizer
 * too - the pixel face seems to default there".
 * Confidence: 0.7. The speaking swell is a drawing, not a measurement of M1K3's voice, and the
 * recogniser's decibel range is the one Android phones usually report, not measured on the Pixel.
 */
object VoiceBars {
    const val BARS = 32

    enum class Mode { REST, LISTENING, THINKING, SPEAKING }

    fun mode(state: VoiceLoopState): Mode =
        when (state) {
            is VoiceLoopState.Listening -> Mode.LISTENING
            is VoiceLoopState.AwaitingAnswer -> Mode.THINKING
            is VoiceLoopState.Speaking -> Mode.SPEAKING
            VoiceLoopState.Idle, VoiceLoopState.Ended -> Mode.REST
        }

    /** The recogniser's loudness ([rmsDb], about -2 in a quiet room to 10 for a raised voice) as 0 to 1. */
    fun micLevel(rmsDb: Float): Float {
        if (rmsDb.isNaN()) return 0f
        return ((rmsDb - MIC_FLOOR_DB) / (MIC_CEILING_DB - MIC_FLOOR_DB)).coerceIn(0f, 1f)
    }

    /** The row after one more [level] is heard: the oldest bar leaves on the left. */
    fun heard(
        row: List<Float>,
        level: Float,
    ): List<Float> {
        val full = if (row.size == BARS) row else List(BARS) { 0f }
        return full.drop(1) + level.coerceIn(0f, 1f)
    }

    /** The drawn row for [mode] at [tick] (one tick is one step of the motion). Flat unless thinking or speaking. */
    fun drawn(
        mode: Mode,
        tick: Int,
    ): List<Float> =
        when (mode) {
            Mode.REST, Mode.LISTENING -> List(BARS) { 0f }
            // A low ripple that crosses the row once every couple of seconds.
            Mode.THINKING -> List(BARS) { bar -> THINK_HEIGHT * abs(sin(PI * (bar - tick) / THINK_SPAN)).toFloat() }
            // Two swells of different lengths travelling at different speeds, tallest in the middle of the row.
            Mode.SPEAKING ->
                List(BARS) { bar ->
                    val long = abs(sin(PI * (bar + tick * 1.5) / LONG_SPAN))
                    val short = abs(sin(PI * (bar - tick * 2.3) / SHORT_SPAN))
                    val middle = 1.0 - abs(bar - (BARS - 1) / 2.0) / BARS
                    (SPEAK_FLOOR + (1.0 - SPEAK_FLOOR) * long * (0.45 + 0.55 * short) * middle).toFloat().coerceIn(0f, 1f)
                }
        }

    private const val MIC_FLOOR_DB = -2f
    private const val MIC_CEILING_DB = 10f
    private const val THINK_HEIGHT = 0.22f
    private const val THINK_SPAN = 9.0
    private const val LONG_SPAN = 11.0
    private const val SHORT_SPAN = 4.0
    private const val SPEAK_FLOOR = 0.12
}
