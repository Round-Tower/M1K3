package app.m1k3.ai.domain.sound

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Ports of the Mac's `EarconSynthTests` (macos/Tests/M1K3AvatarTests), plus two pins on the instrument itself. */
class EarconSynthTest {
    private fun seconds(effect: Earcon): Double = EarconSynth.render(effect).size / EarconSynth.SAMPLE_RATE

    @Test
    fun everyEarconRendersANonSilentClipThatNeverClips() {
        for (effect in Earcon.entries) {
            val samples = EarconSynth.render(effect)
            assertTrue(samples.size > 1000, "$effect is too short")
            val peak = samples.maxOf { abs(it) }
            assertTrue(peak <= 1.0f, "$effect clips")
            val rms = sqrt(samples.sumOf { (it * it).toDouble() } / samples.size)
            assertTrue(rms > 0.005, "$effect is silent")
            assertTrue(peak < 0.75f, "$effect peaks at $peak")
        }
    }

    @Test
    fun everyVoicesEnvelopeIsContinuousAndAlwaysReleases() {
        for (effect in Earcon.entries) {
            for (voice in EarconSynth.recipe(effect).voices) {
                val total = voice.duration + voice.release
                var previous = 0.0
                var t = 0.0
                val step = 1.0 / EarconSynth.SAMPLE_RATE
                while (t < total) {
                    val now = EarconSynth.envelope(voice, t)
                    assertTrue(abs(now - previous) < 0.02, "$effect jumps at $t")
                    previous = now
                    t += step
                }
                assertTrue(EarconSynth.envelope(voice, total) < 0.001, "$effect never releases")
            }
        }
    }

    @Test
    fun rendersAreDeterministicBecauseTheNoiseVoiceIsSeeded() {
        assertContentEquals(EarconSynth.render(Earcon.VOICE_ENTER), EarconSynth.render(Earcon.VOICE_ENTER))
        assertContentEquals(EarconSynth.render(Earcon.CARD_TURN), EarconSynth.render(Earcon.CARD_TURN))
    }

    @Test
    fun theOnboardingEarconsAreShortAndAllDifferent() {
        val onboarding = listOf(Earcon.DOOR_PICK, Earcon.CARD_TURN, Earcon.SELECTION_TICK, Earcon.WAKE_CHIME, Earcon.DONE_CHORD)
        val renders = onboarding.map { EarconSynth.render(it).toList() }
        for (effect in onboarding) assertTrue(seconds(effect) <= 1.0, "$effect outstays its welcome")
        assertEquals(renders.size, renders.toSet().size)
    }

    @Test
    fun thePerStepTicksAreQuickerThanTheArrivalSounds() {
        for (tick in listOf(Earcon.DOOR_PICK, Earcon.CARD_TURN, Earcon.SELECTION_TICK)) {
            assertTrue(seconds(tick) <= 0.4, "$tick is not a tick")
        }
        assertTrue(seconds(Earcon.SELECTION_TICK) < seconds(Earcon.DONE_CHORD))
    }

    @Test
    fun everyClipEndsInSilenceSoThereIsNoClickOnTheTail() {
        for (effect in Earcon.entries) {
            val samples = EarconSynth.render(effect)
            val tail = samples.takeLast(64)
            assertTrue(tail.maxOf { abs(it) } < 0.02f, "$effect ends hot")
        }
    }

    @Test
    fun pcm16IsTheRenderScaledToSixteenBits() {
        val samples = EarconSynth.render(Earcon.ANSWER_LANDED)
        val pcm = EarconSynth.pcm16(Earcon.ANSWER_LANDED)
        assertEquals(samples.size, pcm.size)
        val loudest = samples.indices.maxBy { abs(samples[it]) }
        assertEquals((samples[loudest].coerceIn(-1f, 1f) * 32767).toInt().toShort(), pcm[loudest])
    }

    @Test
    fun theHouseKeyIsAPentatonic() {
        assertEquals(220.0, EarconSynth.A3)
        assertEquals(440.0, EarconSynth.A4)
        assertEquals(880.0, EarconSynth.A5, 1e-9)
        assertEquals(554.3653, EarconSynth.CS5, 1e-3)
        assertEquals(659.2551, EarconSynth.E5, 1e-3)
    }

    @Test
    fun theNoiseGeneratorMatchesTheMacsSeededSequence() {
        // state = state * 6364136223846793005 + 1442695040888963407 (wrapping), from seed 0x4D314B33;
        // value = (state >> 11) / 2^53 * 2 - 1. The first value is worked by hand here so a
        // signed-shift slip in the port cannot pass.
        val noise = EarconSynth.Lcg(0x4D314B33L)
        val state = 0x4D314B33L * 6364136223846793005L + 1442695040888963407L
        val expected = (state ushr 11).toDouble() / (1L shl 53).toDouble() * 2 - 1
        assertEquals(expected, noise.next())
        val more = List(1000) { noise.next() }
        assertTrue(more.all { it >= -1.0 && it < 1.0 })
        assertTrue(more.any { it < -0.5 } && more.any { it > 0.5 })
    }

    @Test
    fun aCrushedSampleOnATieRoundsAwayFromZeroAsOnTheMac() {
        assertEquals(1.0, EarconSynth.roundHalfAway(0.5))
        assertEquals(3.0, EarconSynth.roundHalfAway(2.5))
        assertEquals(-1.0, EarconSynth.roundHalfAway(-0.5))
        assertEquals(-3.0, EarconSynth.roundHalfAway(-2.5))
        assertEquals(2.0, EarconSynth.roundHalfAway(2.4))
    }

    @Test
    fun theOnboardingNoiseLayersAreAudibleAfterBitCrushing() {
        for (effect in listOf(Earcon.DOOR_PICK, Earcon.CARD_TURN)) {
            val recipe = EarconSynth.recipe(effect)
            val noiseOnly = EarconSynth.Recipe(recipe.voices.filter { it.wave == EarconSynth.Wave.NOISE }, recipe.length)
            assertTrue(noiseOnly.voices.isNotEmpty(), "$effect lost its noise voice")
            val samples = EarconSynth.render(noiseOnly)
            val rms = sqrt(samples.sumOf { (it * it).toDouble() } / samples.size)
            assertTrue(rms > 0.002, "$effect noise contributes $rms RMS")
        }
    }
}
