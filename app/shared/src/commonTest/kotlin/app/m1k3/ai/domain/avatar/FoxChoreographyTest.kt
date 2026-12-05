package app.m1k3.ai.domain.avatar

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file)
 * Context: Kev: "can you add more animations pal? Like sit, and lay down?" and "we'll take your
 * recommendations". The fox settles the longer it is left alone, gets up the moment M1K3 has
 * something to do, and a hard spin sends it running.
 * Confidence: 0.75 on the rules; the timings are a first guess for the phone.
 */
class FoxChoreographyTest {
    private fun FoxChoreography.restFor(seconds: Float): FoxChoreography {
        var c = this
        var left = seconds
        while (left > 0f) {
            val step = minOf(0.1f, left)
            c = c.advance(step, LifeMood.REST)
            left -= step
        }
        return c
    }

    @Test
    fun `left alone the fox looks around, then sits, then lies down`() {
        val start = FoxChoreography()
        assertEquals(FoxClip.SURVEY, start.clip)

        val sitting = start.restFor(FoxChoreography.SIT_AFTER_SECONDS + 0.5f)
        assertEquals(FoxClip.SIT, sitting.clip)

        val lying = start.restFor(FoxChoreography.LIE_AFTER_SECONDS + 0.5f)
        assertEquals(FoxClip.LIE, lying.clip)
    }

    @Test
    fun `M1K3 talking gets it up and walking at once`() {
        val lying = FoxChoreography().restFor(FoxChoreography.LIE_AFTER_SECONDS + 1f)

        assertEquals(FoxClip.WALK, lying.advance(0.05f, LifeMood.SPEAKING).clip)
    }

    @Test
    fun `thinking or listening stands it up, attentive`() {
        val sitting = FoxChoreography().restFor(FoxChoreography.SIT_AFTER_SECONDS + 1f)

        assertEquals(FoxClip.SURVEY, sitting.advance(0.05f, LifeMood.THINKING).clip)
    }

    @Test
    fun `anything M1K3 does starts the wait to sit again`() {
        val sitting = FoxChoreography().restFor(FoxChoreography.SIT_AFTER_SECONDS + 1f)
        val back = sitting.advance(0.05f, LifeMood.SPEAKING).advance(0.05f, LifeMood.REST)

        assertEquals(FoxClip.SURVEY, back.clip)
        assertEquals(FoxClip.SURVEY, back.restFor(FoxChoreography.SIT_AFTER_SECONDS - 1f).clip)
    }

    @Test
    fun `a hard spin sends it running for a moment, whatever it was doing`() {
        val lying = FoxChoreography().restFor(FoxChoreography.LIE_AFTER_SECONDS + 1f)
        val zooming = lying.zoom().advance(0.05f, LifeMood.REST)

        assertEquals(FoxClip.RUN, zooming.clip)
        assertEquals(FoxClip.RUN, zooming.advance(0.05f, LifeMood.SPEAKING).clip)

        var after = zooming
        repeat(((FoxChoreography.RUN_SECONDS + 0.2f) / 0.1f).toInt()) { after = after.advance(0.1f, LifeMood.REST) }
        assertEquals(FoxClip.SURVEY, after.clip, "the run wakes it: it looks around, it does not drop back down")
    }

    @Test
    fun `a long gap between frames counts as one short step`() {
        // A return from the background must not find the fox already lying down.
        val c = FoxChoreography().advance(600f, LifeMood.REST)

        assertEquals(FoxClip.SURVEY, c.clip)
    }
}
