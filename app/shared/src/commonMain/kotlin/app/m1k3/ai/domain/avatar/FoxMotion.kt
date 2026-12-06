package app.m1k3.ai.domain.avatar

/**
 * The fox's clips, by the names they carry in `companions/fox.glb`.
 *
 * Survey, Walk and Run came with the Khronos fox. Sit and Lie are M1K3's own, keyed
 * on the same rig (`app/tools/companion/`), held loops that breathe. Which one plays
 * is [FoxChoreography]'s call; [forMood] is its awake choice, as in the Apple apps
 * (`CompanionSpec.swift`, the fox dialect): it looks around at rest and while thinking
 * (Survey reads as attentive) and walks while M1K3 talks.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 — Kev: "can you add more animations pal? Like
 * sit, and lay down?" Sit and Lie added, and a change of posture fades slower ([fadeSeconds]).
 * From the pre-push review: a change mid-fade no longer pops ([FoxClock.advance]: a turn back swaps
 * the pair, a third clip waits for the fade to finish).
 * Confidence 0.75: the clips are seen in Blender renders; on the phone they are unseen.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — Kev: "sometimes the avatar stops / hangs on the
 * Launcher". Read from the code, it was the home's own rule: the face moved for six seconds
 * after a return or a touch, then froze mid-pose. A face in view now rests instead
 * ([FacePace.RESTING]: it keeps moving, the fox at about thirty frames a second) and holds
 * still only where nobody sees it or in battery saver ([FacePaces]). The thirty is my pick.
 * Confidence 0.6: what a resting face costs the Pixel's battery is unmeasured.
 */
enum class FoxClip(
    val modelName: String,
) {
    SURVEY("Survey"),
    WALK("Walk"),
    RUN("Run"),
    SIT("Sit"),
    LIE("Lie"),
    ;

    /** A posture, not a gait: the body is down, so getting into or out of it moves the whole fox. */
    val isPosture: Boolean get() = this == SIT || this == LIE

    companion object {
        /** How long a change from [from] to [to] takes to fade in: longer when the fox sits or lies, or gets up. */
        fun fadeSeconds(
            from: FoxClip,
            to: FoxClip,
        ): Float = if (from.isPosture || to.isPosture) POSTURE_FADE_SECONDS else FoxClock.FADE_SECONDS

        /** Sitting down, lying down, getting up. */
        const val POSTURE_FADE_SECONDS = 0.9f

        fun forMood(mood: LifeMood): FoxClip =
            when (mood) {
                LifeMood.REST, LifeMood.THINKING -> SURVEY
                LifeMood.SPEAKING -> WALK
            }
    }
}

/**
 * What the fox's skeleton should show on one frame: [clip] at [seconds], and
 * while a change of clip is fading in, [fadeFrom] at [fadeFromSeconds] under it.
 * [weight] is the new clip's share, 1 when no fade is running (gltfio's
 * `applyCrossFade` alpha).
 */
data class FoxPose(
    val clip: FoxClip,
    val seconds: Float,
    val fadeFrom: FoxClip? = null,
    val fadeFromSeconds: Float = 0f,
    val weight: Float = 1f,
)

/**
 * The fox's own clock, so the renderer, not Filament's model viewer, decides
 * when time passes. Time moves only while the fox is animating, so a still fox
 * holds its pose exactly, and one frame never moves it more than
 * [MAX_STEP_SECONDS], so a stalled main thread or a return from the background
 * is a small step instead of a leap. Immutable.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file).
 * Context: Kev: "the fox is still not running smoothly on my pixel". ModelViewer
 * played Run on its own clock, and behind a conversation every fifteenth frame was
 * drawn, so it ran at about four frames a second.
 * Confidence: 0.8 on the rules (tested); the fade length is a first guess.
 */
data class FoxClock(
    private val clip: FoxClip? = null,
    private val seconds: Float = 0f,
    private val fadeFrom: FoxClip? = null,
    private val fadeFromSeconds: Float = 0f,
    private val fadeElapsed: Float = 0f,
) {
    val pose: FoxPose
        get() {
            val from = fadeFrom
            return if (from == null) {
                FoxPose(clip ?: FoxClip.SURVEY, seconds)
            } else {
                val x = (fadeElapsed / FoxClip.fadeSeconds(from, clip ?: FoxClip.SURVEY)).coerceIn(0f, 1f)
                // Eased in and out: a body that starts and stops moving, not one that jerks.
                FoxPose(clip ?: FoxClip.SURVEY, seconds, from, fadeFromSeconds, x * x * (3f - 2f * x))
            }
        }

    /** One frame on: [dtSeconds] since the last, toward [wanted]. Nothing changes unless [animating]. */
    fun advance(
        dtSeconds: Float,
        wanted: FoxClip,
        animating: Boolean,
    ): FoxClock {
        if (!animating) return this
        val step = dtSeconds.coerceIn(0f, MAX_STEP_SECONDS)
        if (clip == null) return FoxClock(clip = wanted, seconds = step)
        val from = fadeFrom
        if (wanted != clip && from != null) {
            val fade = FoxClip.fadeSeconds(from, clip)
            if (wanted == from) {
                // Turning back mid-fade: swap the pair and carry on from the same body
                // position. The fade length is the same both ways, and the ease is
                // symmetric (s(1 - x) = 1 - s(x)), so the shares carry over exactly.
                return FoxClock(
                    clip = from,
                    seconds = fadeFromSeconds + step,
                    fadeFrom = clip,
                    fadeFromSeconds = seconds + step,
                    fadeElapsed = (fade - fadeElapsed).coerceIn(0f, fade) + step,
                )
            }
            // A third clip waits for the fade in hand to finish (at most a posture's
            // fade): starting a new one now would drop the old clip's share in one frame.
        }
        if (wanted != clip && from == null) {
            return FoxClock(
                clip = wanted,
                seconds = step,
                fadeFrom = clip,
                fadeFromSeconds = seconds + step,
                fadeElapsed = step,
            )
        }
        val elapsed = fadeElapsed + step
        val fading = fadeFrom != null && elapsed < FoxClip.fadeSeconds(fadeFrom, clip)
        return FoxClock(
            clip = clip,
            seconds = seconds + step,
            fadeFrom = if (fading) fadeFrom else null,
            fadeFromSeconds = if (fading) fadeFromSeconds + step else 0f,
            fadeElapsed = if (fading) elapsed else 0f,
        )
    }

    companion object {
        /** The longest step one frame may take: a tenth of a second. */
        const val MAX_STEP_SECONDS = 0.1f

        /** How long a change of step takes to fade in (a change of posture: [FoxClip.POSTURE_FADE_SECONDS]). */
        const val FADE_SECONDS = 0.35f
    }
}

/**
 * Whether the fox's renderer should draw this display frame. While animating,
 * every frame; while still, only the few it takes to settle a change (a load, a
 * resize, a return to the app), then none at all: the view keeps showing the
 * last frame it was given.
 */
object FoxFrames {
    /** Frames drawn after a change while the fox is still. */
    const val SETTLE = 3

    fun wanted(
        animating: Boolean,
        settleLeft: Int,
    ): Boolean = animating || settleLeft > 0

    /**
     * The shortest gap between two drawn frames: a 60 Hz frame less a little
     * slack, so a 60 Hz screen draws every frame and a 120 Hz one every other.
     */
    const val MIN_INTERVAL_NANOS = 15_000_000L

    /** The gap at rest: a 30 Hz frame less the same slack, so a resting fox costs about half as much to draw. */
    const val REST_INTERVAL_NANOS = 31_000_000L

    /** Whether a display frame [sinceLastDrawNanos] after the last drawn one should be drawn; null before the first. */
    fun due(
        sinceLastDrawNanos: Long?,
        resting: Boolean = false,
    ): Boolean = sinceLastDrawNanos == null || sinceLastDrawNanos >= if (resting) REST_INTERVAL_NANOS else MIN_INTERVAL_NANOS
}

/** How much a face moves: all of it, gently, or not at all. */
enum class FacePace { LIVELY, RESTING, STILL }

object FacePaces {
    /**
     * A face somebody can see never freezes. [awake] is the moment after an arrival or a touch;
     * [covered] is a panel or the app list over the face; [saver] is the phone's battery saver.
     */
    fun of(
        inFront: Boolean,
        covered: Boolean,
        awake: Boolean,
        saver: Boolean,
    ): FacePace =
        when {
            !inFront || covered -> FacePace.STILL
            awake -> FacePace.LIVELY
            saver -> FacePace.STILL
            else -> FacePace.RESTING
        }
}
