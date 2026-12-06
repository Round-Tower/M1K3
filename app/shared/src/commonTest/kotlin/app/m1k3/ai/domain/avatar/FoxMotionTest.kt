package app.m1k3.ai.domain.avatar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file).
 * Context: Kev, of the fox on his Pixel: "still not running smoothly". Filament's ModelViewer
 * played the model's first clip (Run) on its own clock, and behind a conversation the frames were
 * thinned to one in fifteen, so it ran at about four frames a second. These pin the fox's own
 * clock: the clip follows what M1K3 is doing (the Apple apps' choice), it never jumps, and it
 * truly holds still.
 * Confidence: 0.8 on the rules; how it looks is a phone check.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 — Kev: "can you add more animations pal? Like sit, and
 * lay down?" Two new clips (Sit, Lie), keyed on the fox's own rig, and slower, eased fades for a
 * change of posture. Confidence 0.75.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — the resting pace: about thirty frames a second for
 * the fox, and a face in view never frozen (Kev: "sometimes the avatar stops / hangs"). Confidence 0.8.
 */
class FoxMotionTest {
    @Test
    fun `the fox looks around at rest and while thinking, and walks while M1K3 talks`() {
        // macos/Sources/M1K3Avatar/CompanionSpec.swift: rest and alert are Survey, moving is Walk.
        assertEquals(FoxClip.SURVEY, FoxClip.forMood(LifeMood.REST))
        assertEquals(FoxClip.SURVEY, FoxClip.forMood(LifeMood.THINKING))
        assertEquals(FoxClip.WALK, FoxClip.forMood(LifeMood.SPEAKING))
    }

    @Test
    fun `clip names are the ones in the model`() {
        assertEquals(listOf("Survey", "Walk", "Run", "Sit", "Lie"), FoxClip.entries.map { it.modelName })
    }

    @Test
    fun `sitting down and lying down take longer than a change of step`() {
        // A change of posture moves the whole body; a 0.35 s snap reads as a fall.
        assertTrue(FoxClip.fadeSeconds(FoxClip.SURVEY, FoxClip.SIT) > FoxClock.FADE_SECONDS)
        assertTrue(FoxClip.fadeSeconds(FoxClip.LIE, FoxClip.WALK) > FoxClock.FADE_SECONDS)
        assertEquals(FoxClock.FADE_SECONDS, FoxClip.fadeSeconds(FoxClip.SURVEY, FoxClip.WALK))

        var clock = FoxClock().advance(0.1f, FoxClip.SURVEY, animating = true)
        repeat(5) { clock = clock.advance(0.1f, FoxClip.SIT, animating = true) }
        assertEquals(FoxClip.SURVEY, clock.pose.fadeFrom, "still sitting down after half a second")
        repeat(6) { clock = clock.advance(0.1f, FoxClip.SIT, animating = true) }
        assertNull(clock.pose.fadeFrom)
    }

    @Test
    fun `turning back mid-fade carries on from where the body is, with no jump`() {
        // Halfway through sitting down, M1K3 starts thinking: the fox gets back up from half-sat.
        var clock = FoxClock().advance(0.1f, FoxClip.SURVEY, animating = true)
        repeat(4) { clock = clock.advance(0.1f, FoxClip.SIT, animating = true) }
        val before = clock.pose
        val sitShare = before.weight

        val after = clock.advance(0.01f, FoxClip.SURVEY, animating = true).pose

        assertEquals(FoxClip.SURVEY, after.clip)
        assertEquals(FoxClip.SIT, after.fadeFrom)
        assertEquals(1f - sitShare, after.weight, 0.03f, "Survey's share carries on from where it was")
    }

    @Test
    fun `a third clip waits for the fade in hand to finish`() {
        var clock = FoxClock().advance(0.1f, FoxClip.SURVEY, animating = true)
        repeat(3) { clock = clock.advance(0.1f, FoxClip.SIT, animating = true) }

        val asked = clock.advance(0.1f, FoxClip.WALK, animating = true)
        assertEquals(FoxClip.SIT, asked.pose.clip, "no jump to a new fade mid-way")

        var done = asked
        repeat(10) { done = done.advance(0.1f, FoxClip.WALK, animating = true) }
        assertEquals(FoxClip.WALK, done.pose.clip)
    }

    @Test
    fun `a fade eases in and out rather than moving at one speed`() {
        var clock = FoxClock().advance(0.1f, FoxClip.SURVEY, animating = true)
        clock = clock.advance(0.1f, FoxClip.SIT, animating = true)
        val fade = FoxClip.fadeSeconds(FoxClip.SURVEY, FoxClip.SIT)

        assertTrue(clock.pose.weight < 0.1f / fade, "slower than linear at the start: ${clock.pose.weight}")
        assertTrue(clock.pose.weight > 0f)
    }

    @Test
    fun `time moves only while the fox is animating`() {
        val clock = FoxClock().advance(0.05f, FoxClip.SURVEY, animating = true)
        val held = clock.advance(0.05f, FoxClip.SURVEY, animating = false)

        assertEquals(0.05f, clock.pose.seconds, 1e-4f)
        assertEquals(clock.pose, held.pose, "a still fox holds its pose exactly")
    }

    @Test
    fun `a long gap between frames moves the fox one short step, not a leap`() {
        // A stalled main thread or a return from the background must not skip the clip ahead.
        val clock = FoxClock().advance(3f, FoxClip.SURVEY, animating = true)

        assertEquals(FoxClock.MAX_STEP_SECONDS, clock.pose.seconds, 1e-4f)
    }

    @Test
    fun `a negative gap is ignored`() {
        val clock = FoxClock().advance(0.2f, FoxClip.SURVEY, animating = true).advance(-1f, FoxClip.SURVEY, animating = true)

        assertEquals(0.1f, clock.pose.seconds, 1e-4f)
    }

    @Test
    fun `a new clip fades in from where the old one was`() {
        val surveying = FoxClock().advance(0.1f, FoxClip.SURVEY, animating = true)
        val turning = surveying.advance(0.1f, FoxClip.WALK, animating = true)

        assertEquals(FoxClip.WALK, turning.pose.clip)
        assertEquals(FoxClip.SURVEY, turning.pose.fadeFrom)
        assertEquals(0.2f, turning.pose.fadeFromSeconds, 1e-4f, "the old clip keeps moving under the fade")
        assertTrue(turning.pose.weight in 0f..1f)
        assertTrue(turning.pose.weight < 1f)
    }

    @Test
    fun `the fade finishes and the old clip is dropped`() {
        var clock = FoxClock().advance(0.1f, FoxClip.SURVEY, animating = true)
        repeat(10) { clock = clock.advance(0.1f, FoxClip.WALK, animating = true) }

        assertNull(clock.pose.fadeFrom)
        assertEquals(1f, clock.pose.weight)
    }

    @Test
    fun `a clip asked for while still is waiting when motion comes back`() {
        val clock =
            FoxClock()
                .advance(0.1f, FoxClip.SURVEY, animating = true)
                .advance(0.1f, FoxClip.WALK, animating = false)

        assertEquals(FoxClip.SURVEY, clock.pose.clip, "nothing changes on a still frame")
        assertEquals(FoxClip.WALK, clock.advance(0.05f, FoxClip.WALK, animating = true).pose.clip)
    }

    @Test
    fun `the first clip starts without a fade`() {
        val clock = FoxClock().advance(0.1f, FoxClip.WALK, animating = true)

        assertEquals(FoxClip.WALK, clock.pose.clip)
        assertNull(clock.pose.fadeFrom)
    }

    @Test
    fun `the fox draws at most sixty frames a second, on a 120 Hz screen too`() {
        val at120Hz = 8_333_333L
        val at60Hz = 16_666_666L

        assertFalse(FoxFrames.due(sinceLastDrawNanos = at120Hz), "every other 120 Hz frame is skipped")
        assertTrue(FoxFrames.due(sinceLastDrawNanos = 2 * at120Hz))
        assertTrue(FoxFrames.due(sinceLastDrawNanos = at60Hz), "a 60 Hz screen draws every frame")
        assertTrue(FoxFrames.due(sinceLastDrawNanos = at60Hz - 1_000_000L), "a frame that arrives a little early still counts")
        assertTrue(FoxFrames.due(sinceLastDrawNanos = null), "the first frame is always due")
    }

    @Test
    fun `a still fox draws a few frames to settle, then none`() {
        assertTrue(FoxFrames.wanted(animating = true, settleLeft = 0))
        assertTrue(FoxFrames.wanted(animating = false, settleLeft = 2))
        assertFalse(FoxFrames.wanted(animating = false, settleLeft = 0))
    }

    @Test
    fun `a resting fox draws about thirty frames a second`() {
        val at120Hz = 8_333_333L
        val at60Hz = 16_666_666L

        assertFalse(FoxFrames.due(sinceLastDrawNanos = at60Hz, resting = true), "every other 60 Hz frame is skipped")
        assertTrue(FoxFrames.due(sinceLastDrawNanos = 2 * at60Hz, resting = true))
        assertFalse(FoxFrames.due(sinceLastDrawNanos = 3 * at120Hz, resting = true))
        assertTrue(FoxFrames.due(sinceLastDrawNanos = 4 * at120Hz, resting = true))
        assertTrue(FoxFrames.due(sinceLastDrawNanos = null, resting = true), "the first frame is always due")
    }

    // Kev, 2026-12-06: "sometimes the avatar stops / hangs on the Launcher". It was the rule:
    // six seconds of life after a return or a touch, then a freeze mid-pose.
    @Test
    fun `a face that is being looked at never freezes, it rests`() {
        assertEquals(FacePace.LIVELY, FacePaces.of(inFront = true, covered = false, awake = true, saver = false))
        assertEquals(FacePace.RESTING, FacePaces.of(inFront = true, covered = false, awake = false, saver = false))
    }

    @Test
    fun `a face nobody can see holds still`() {
        assertEquals(FacePace.STILL, FacePaces.of(inFront = false, covered = false, awake = true, saver = false))
        assertEquals(FacePace.STILL, FacePaces.of(inFront = true, covered = true, awake = true, saver = false))
    }

    @Test
    fun `in battery saver the face answers a touch, then holds still`() {
        assertEquals(FacePace.LIVELY, FacePaces.of(inFront = true, covered = false, awake = true, saver = true))
        assertEquals(FacePace.STILL, FacePaces.of(inFront = true, covered = false, awake = false, saver = true))
    }
}
