package app.m1k3.ai.domain.avatar

/**
 * Which clip the fox plays, from what M1K3 is doing and how long it has been left alone.
 *
 * Awake (thinking, listening, talking) it is [FoxClip.forMood]: Survey, or Walk while M1K3
 * talks. At rest it looks around, sits after [SIT_AFTER_SECONDS] and lies down after
 * [LIE_AFTER_SECONDS]; anything M1K3 does gets it up at once and starts the wait again.
 * A hard spin ([zoom]) sends it running for [RUN_SECONDS] whatever else is going on.
 * Time is only what the renderer hands it, one frame at a time, so a fox that is held
 * still or off screen is not counted as resting. Immutable.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file)
 * Context: Kev: "can you add more animations pal? Like sit, and lay down?" and "we'll take your
 * recommendations": settle when left alone, up the moment M1K3 has something to do, zoomies on a flick.
 * Confidence: 0.75 on the rules; the timings are a first guess for the phone.
 */
data class FoxChoreography(
    private val restSeconds: Float = 0f,
    private val runLeft: Float = 0f,
    private val mood: LifeMood = LifeMood.REST,
) {
    val clip: FoxClip
        get() =
            when {
                runLeft > 0f -> FoxClip.RUN
                mood != LifeMood.REST -> FoxClip.forMood(mood)
                restSeconds >= LIE_AFTER_SECONDS -> FoxClip.LIE
                restSeconds >= SIT_AFTER_SECONDS -> FoxClip.SIT
                else -> FoxClip.SURVEY
            }

    /** One frame on: [dtSeconds] since the last, with M1K3 in [mood]. */
    fun advance(
        dtSeconds: Float,
        mood: LifeMood,
    ): FoxChoreography {
        val step = dtSeconds.coerceIn(0f, FoxClock.MAX_STEP_SECONDS)
        val running = runLeft > 0f
        return FoxChoreography(
            // A run is a wake-up: the wait to settle starts again after it.
            restSeconds = if (mood == LifeMood.REST && !running) restSeconds + step else 0f,
            runLeft = (runLeft - step).coerceAtLeast(0f),
            mood = mood,
        )
    }

    /** A hard spin: run for a moment. */
    fun zoom(): FoxChoreography = copy(runLeft = RUN_SECONDS, restSeconds = 0f)

    companion object {
        /** Left alone this long, it sits. */
        const val SIT_AFTER_SECONDS = 20f

        /** Left alone this long, it lies down. */
        const val LIE_AFTER_SECONDS = 75f

        /** Two strides of the Run clip (1.125 s each). */
        const val RUN_SECONDS = 2.25f
    }
}
