package app.m1k3.ai.domain.sound

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/**
 * M1K3's short sounds. Every one is synthesised from the same small instrument,
 * so the set shares a timbre: square and triangle cores, a touch of bit-crush,
 * pitches from A pentatonic.
 *
 * The names and what each is for come from the Mac (`SoundEffect.swift`). The
 * Mac's one bundled sound, the dial-up loop, is not here: it is a file, not a
 * recipe.
 */
enum class Earcon {
    /** The mic opens: a rising two-note. */
    LISTEN_START,

    /** You finished speaking and M1K3 got it: one soft tick down. */
    ENDPOINT_HEARD,

    /** A heartbeat while it thinks. Not wired on the Mac either. */
    THINKING_TICK,

    /** M1K3 reaches for a tool: a quick crushed blip-blip. */
    TOOL_CALL,

    /** The answer is done: three notes settling on the tonic. */
    ANSWER_LANDED,

    /** The user cut it short: a short falling slide. */
    STOP,

    /** A memory stored: two rising bright hits. */
    SAVE,

    /** Something failed: a brief minor-second buzz. */
    ERROR,

    /** Voice mode opens: a rising sweep. */
    VOICE_ENTER,

    /** Voice mode closes: the sweep mirrored. */
    VOICE_EXIT,

    /** The signature: four notes for M, 1, K, 3. */
    SOUND_MARK,

    /** First run: a choice made. */
    DOOR_PICK,

    /** First run: a card turns. */
    CARD_TURN,

    /** A row picked: one bright tick. */
    SELECTION_TICK,

    /** M1K3 stirring: A, C sharp, E, A climbing. */
    WAKE_CHIME,

    /** First run is done: an A major spread. */
    DONE_CHORD,
}

/**
 * The instrument and its recipes: a line-for-line port of the Mac's
 * `EarconSynth.swift`, so a Pixel and a Mac make the same sounds. Pure and
 * deterministic (the noise voice is a seeded generator), so renders can be
 * built once and pinned by tests.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.7. The recipes and
 * the maths are the Mac's (Kev + claude-fable-5.1, 2026-09-08, and the reviews
 * in that file); the port is mine and is checked by the Mac's own tests,
 * ported, not by ear. Prior: none (new file); source
 * macos/Sources/M1K3Avatar/EarconSynth.swift.
 */
object EarconSynth {
    const val SAMPLE_RATE = 44100.0

    enum class Wave { SINE, SQUARE, TRIANGLE, SAW, NOISE }

    /** One voice in a recipe: a waveform under an ADSR, optionally gliding in pitch, with vibrato and a bit-crush depth. */
    data class Voice(
        val startHz: Double,
        /** Gate length, before the release. */
        val duration: Double,
        val wave: Wave = Wave.SQUARE,
        val endHz: Double? = null,
        /** 1 is linear, above 1 eases out, below 1 eases in. */
        val glideCurve: Double = 1.0,
        val attack: Double = 0.005,
        val decay: Double = 0.05,
        val sustain: Double = 0.6,
        val release: Double = 0.08,
        val gain: Double = 0.3,
        val crushBits: Int? = null,
        val startAt: Double = 0.0,
        val vibratoHz: Double = 0.0,
        /** In semitones. */
        val vibratoDepth: Double = 0.0,
    )

    data class Recipe(
        val voices: List<Voice>,
        val length: Double,
    )

    // The house key: A pentatonic.
    const val A3 = 220.0
    const val E4 = 329.6276
    const val A4 = 440.0
    val CS5 = semitone(A4, 4.0)
    val E5 = semitone(A4, 7.0)
    val FS5 = semitone(A4, 9.0)
    val A5 = semitone(A4, 12.0)

    fun semitone(
        hz: Double,
        n: Double,
    ): Double = hz * 2.0.pow(n / 12)

    fun recipe(effect: Earcon): Recipe =
        when (effect) {
            Earcon.LISTEN_START ->
                Recipe(
                    listOf(
                        Voice(startHz = E5, duration = 0.06, gain = 0.2, crushBits = 6),
                        Voice(startHz = A5, duration = 0.09, release = 0.12, gain = 0.2, crushBits = 6, startAt = 0.07),
                    ),
                    length = 0.4,
                )

            Earcon.ENDPOINT_HEARD ->
                Recipe(
                    listOf(
                        Voice(wave = Wave.TRIANGLE, startHz = A5, endHz = E5, glideCurve = 0.6, duration = 0.05, release = 0.06, gain = 0.24),
                    ),
                    length = 0.25,
                )

            Earcon.THINKING_TICK ->
                Recipe(
                    listOf(
                        Voice(wave = Wave.SINE, startHz = A3, duration = 0.03, release = 0.05, gain = 0.15),
                        Voice(wave = Wave.SINE, startHz = A3, duration = 0.03, release = 0.05, gain = 0.11, startAt = 0.14),
                    ),
                    length = 0.5,
                )

            Earcon.TOOL_CALL ->
                Recipe(
                    listOf(
                        Voice(startHz = CS5, duration = 0.03, release = 0.02, gain = 0.18, crushBits = 4),
                        Voice(startHz = FS5, duration = 0.03, release = 0.03, gain = 0.18, crushBits = 4, startAt = 0.05),
                    ),
                    length = 0.3,
                )

            Earcon.ANSWER_LANDED ->
                Recipe(
                    listOf(
                        Voice(wave = Wave.TRIANGLE, startHz = E5, duration = 0.07, gain = 0.2),
                        Voice(wave = Wave.TRIANGLE, startHz = CS5, duration = 0.07, gain = 0.2, startAt = 0.08),
                        Voice(wave = Wave.TRIANGLE, startHz = A4, duration = 0.14, release = 0.2, gain = 0.24, startAt = 0.16),
                        Voice(wave = Wave.SINE, startHz = A3, duration = 0.14, release = 0.2, gain = 0.12, startAt = 0.16),
                    ),
                    length = 0.7,
                )

            Earcon.STOP ->
                Recipe(
                    listOf(
                        Voice(startHz = E5, endHz = A3, glideCurve = 1.6, duration = 0.12, release = 0.05, gain = 0.2, crushBits = 5),
                    ),
                    length = 0.3,
                )

            Earcon.SAVE ->
                Recipe(
                    listOf(
                        Voice(startHz = FS5, duration = 0.05, release = 0.04, gain = 0.18, crushBits = 6),
                        Voice(startHz = A5, duration = 0.09, release = 0.25, gain = 0.18, crushBits = 6, startAt = 0.06),
                        Voice(wave = Wave.SINE, startHz = semitone(A5, 12.0), duration = 0.09, release = 0.25, gain = 0.07, startAt = 0.06),
                    ),
                    length = 0.6,
                )

            Earcon.ERROR ->
                Recipe(
                    listOf(
                        Voice(wave = Wave.SAW, startHz = E4, duration = 0.14, release = 0.08, gain = 0.18, crushBits = 5),
                        Voice(wave = Wave.SAW, startHz = semitone(E4, 1.0), duration = 0.14, release = 0.08, gain = 0.18, crushBits = 5),
                    ),
                    length = 0.4,
                )

            Earcon.VOICE_ENTER ->
                Recipe(
                    listOf(
                        Voice(
                            wave = Wave.TRIANGLE,
                            startHz = A3,
                            endHz = A5,
                            glideCurve = 0.5,
                            duration = 0.35,
                            release = 0.3,
                            gain = 0.2,
                            vibratoHz = 6.0,
                            vibratoDepth = 0.3,
                        ),
                        Voice(
                            wave = Wave.NOISE,
                            startHz = 0.0,
                            duration = 0.35,
                            attack = 0.2,
                            decay = 0.1,
                            sustain = 0.2,
                            release = 0.3,
                            gain = 0.03,
                            crushBits = 4,
                        ),
                    ),
                    length = 0.9,
                )

            Earcon.VOICE_EXIT ->
                Recipe(
                    listOf(
                        Voice(
                            wave = Wave.TRIANGLE,
                            startHz = A5,
                            endHz = A3,
                            glideCurve = 1.8,
                            duration = 0.3,
                            release = 0.25,
                            gain = 0.18,
                            vibratoHz = 6.0,
                            vibratoDepth = 0.3,
                        ),
                    ),
                    length = 0.7,
                )

            Earcon.SOUND_MARK ->
                Recipe(
                    listOf(
                        Voice(startHz = A4, duration = 0.1, gain = 0.18, crushBits = 6),
                        Voice(startHz = E5, duration = 0.1, gain = 0.18, crushBits = 6, startAt = 0.12),
                        Voice(startHz = CS5, duration = 0.1, gain = 0.18, crushBits = 6, startAt = 0.24),
                        Voice(wave = Wave.TRIANGLE, startHz = A4, duration = 0.25, release = 0.4, gain = 0.24, startAt = 0.36),
                        Voice(wave = Wave.SINE, startHz = A3, duration = 0.25, release = 0.4, gain = 0.12, startAt = 0.36),
                    ),
                    length = 1.1,
                )

            Earcon.DOOR_PICK ->
                Recipe(
                    listOf(
                        Voice(
                            wave = Wave.NOISE,
                            startHz = 0.0,
                            duration = 0.012,
                            attack = 0.002,
                            decay = 0.01,
                            sustain = 0.1,
                            release = 0.02,
                            gain = 0.1,
                            crushBits = 5,
                        ),
                        Voice(wave = Wave.TRIANGLE, startHz = E4, endHz = A3, glideCurve = 0.6, duration = 0.04, release = 0.07, gain = 0.2),
                    ),
                    length = 0.25,
                )

            Earcon.CARD_TURN ->
                Recipe(
                    listOf(
                        Voice(
                            wave = Wave.NOISE,
                            startHz = 0.0,
                            duration = 0.07,
                            attack = 0.03,
                            decay = 0.03,
                            sustain = 0.3,
                            release = 0.05,
                            gain = 0.1,
                            crushBits = 6,
                        ),
                        Voice(wave = Wave.TRIANGLE, startHz = A4, endHz = A5, glideCurve = 0.7, duration = 0.08, release = 0.04, gain = 0.1),
                        Voice(startHz = CS5, duration = 0.02, release = 0.03, gain = 0.12, crushBits = 5, startAt = 0.09),
                    ),
                    length = 0.3,
                )

            Earcon.SELECTION_TICK ->
                Recipe(
                    listOf(Voice(startHz = E5, duration = 0.02, release = 0.04, gain = 0.14, crushBits = 5)),
                    length = 0.15,
                )

            Earcon.WAKE_CHIME ->
                Recipe(
                    listOf(
                        Voice(wave = Wave.TRIANGLE, startHz = A4, duration = 0.07, release = 0.08, gain = 0.16),
                        Voice(wave = Wave.TRIANGLE, startHz = CS5, duration = 0.07, release = 0.08, gain = 0.16, startAt = 0.08),
                        Voice(wave = Wave.TRIANGLE, startHz = E5, duration = 0.07, release = 0.08, gain = 0.16, startAt = 0.16),
                        Voice(wave = Wave.TRIANGLE, startHz = A5, duration = 0.12, release = 0.3, gain = 0.18, startAt = 0.24),
                        Voice(wave = Wave.SINE, startHz = semitone(A5, 12.0), duration = 0.12, release = 0.3, gain = 0.05, startAt = 0.24),
                    ),
                    length = 0.7,
                )

            Earcon.DONE_CHORD ->
                Recipe(
                    listOf(
                        Voice(wave = Wave.TRIANGLE, startHz = A4, duration = 0.18, release = 0.3, gain = 0.15),
                        Voice(wave = Wave.TRIANGLE, startHz = CS5, duration = 0.18, release = 0.3, gain = 0.14, startAt = 0.04),
                        Voice(wave = Wave.TRIANGLE, startHz = E5, duration = 0.18, release = 0.3, gain = 0.14, startAt = 0.08),
                        Voice(wave = Wave.SINE, startHz = A3, duration = 0.2, release = 0.3, gain = 0.1),
                        Voice(wave = Wave.SINE, startHz = A5, duration = 0.14, release = 0.3, gain = 0.06, startAt = 0.12),
                    ),
                    length = 0.6,
                )
        }

    /** Mono samples in -1..1 at [SAMPLE_RATE]. */
    fun render(effect: Earcon): FloatArray = render(recipe(effect))

    fun render(recipe: Recipe): FloatArray {
        val n = (recipe.length * SAMPLE_RATE).toInt()
        val out = FloatArray(n)
        val noise = Lcg(NOISE_SEED)
        for (v in recipe.voices) {
            var phase = 0.0
            val total = v.duration + v.release
            val start = (v.startAt * SAMPLE_RATE).toInt()
            for (i in 0 until (total * SAMPLE_RATE).toInt()) {
                if (start + i >= n) break
                val t = i / SAMPLE_RATE
                var hz = v.startHz
                if (v.endHz != null) {
                    val p = min(t / v.duration, 1.0)
                    hz = v.startHz + (v.endHz - v.startHz) * p.pow(v.glideCurve)
                }
                if (v.vibratoHz > 0) {
                    hz = semitone(hz, sin(2 * PI * v.vibratoHz * t) * v.vibratoDepth)
                }
                phase += hz / SAMPLE_RATE
                phase -= floor(phase)
                var s =
                    when (v.wave) {
                        Wave.SINE -> sin(2 * PI * phase)
                        Wave.SQUARE -> if (phase < 0.5) 1.0 else -1.0
                        Wave.TRIANGLE -> 4 * abs(phase - 0.5) - 1
                        Wave.SAW -> 2 * phase - 1
                        Wave.NOISE -> noise.next()
                    }
                s *= envelope(v, t) * v.gain
                if (v.crushBits != null) {
                    val steps = 2.0.pow(v.crushBits)
                    s = roundHalfAway(s * steps) / steps
                }
                out[start + i] += s.toFloat()
            }
        }
        // Soft clip: nothing here can exceed plus or minus one.
        for (i in out.indices) out[i] = tanh(out[i] * 1.2f)
        return out
    }

    /**
     * Attack, decay, sustain while the gate is open, then a linear release from
     * whatever level the gate reached, so a note whose gate closes mid-attack
     * has no jump.
     */
    fun envelope(
        v: Voice,
        t: Double,
    ): Double {
        fun gated(at: Double): Double =
            when {
                at < v.attack -> at / v.attack
                at < v.attack + v.decay -> 1 - (1 - v.sustain) * ((at - v.attack) / v.decay)
                else -> v.sustain
            }
        if (t < v.duration) return gated(t)
        if (v.release <= 0) return 0.0
        return gated(v.duration) * maxOf(0.0, 1 - (t - v.duration) / v.release)
    }

    /** Swift's `rounded()`: a tie goes away from zero. Kotlin's `round` sends ties to even, which would move a crushed sample. */
    internal fun roundHalfAway(x: Double): Double = if (x >= 0) floor(x + 0.5) else -floor(-x + 0.5)

    /** The render as 16-bit mono PCM, what an Android AudioTrack plays. */
    fun pcm16(effect: Earcon): ShortArray {
        val samples = render(effect)
        return ShortArray(samples.size) { (samples[it].coerceIn(-1f, 1f) * 32767).toInt().toShort() }
    }

    /** "M1K3", so renders are the same every time. */
    private const val NOISE_SEED = 0x4D314B33L

    /** Deterministic noise: the Mac's seeded linear congruential generator, on wrapping 64-bit arithmetic. */
    class Lcg(
        seed: Long,
    ) {
        private var state = seed

        fun next(): Double {
            state = state * 6364136223846793005L + 1442695040888963407L
            return (state ushr 11).toDouble() / (1L shl 53).toDouble() * 2 - 1
        }
    }
}
