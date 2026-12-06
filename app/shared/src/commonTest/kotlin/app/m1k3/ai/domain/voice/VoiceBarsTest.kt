package app.m1k3.ai.domain.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "when no avatar is enabled - voice mode should used out auto visualizer
 * too - the pixel face seems to default there". With the face set to None, voice mode draws a row
 * of bars: the microphone's level while it listens, a drawn swell while M1K3 speaks.
 * Confidence: 0.7 (the recogniser's decibel range is Android's usual one, not measured on the Pixel).
 */
class VoiceBarsTest {
    @Test
    fun `each state of the loop has its own way of moving`() {
        assertEquals(VoiceBars.Mode.REST, VoiceBars.mode(VoiceLoopState.Idle))
        assertEquals(VoiceBars.Mode.REST, VoiceBars.mode(VoiceLoopState.Ended))
        assertEquals(VoiceBars.Mode.LISTENING, VoiceBars.mode(VoiceLoopState.Listening("")))
        assertEquals(VoiceBars.Mode.THINKING, VoiceBars.mode(VoiceLoopState.AwaitingAnswer("why?")))
        assertEquals(VoiceBars.Mode.SPEAKING, VoiceBars.mode(VoiceLoopState.Speaking("because")))
    }

    @Test
    fun `the recogniser's level runs from nothing to full and never outside`() {
        assertEquals(0f, VoiceBars.micLevel(-2f))
        assertEquals(0f, VoiceBars.micLevel(-40f))
        assertEquals(1f, VoiceBars.micLevel(10f))
        assertEquals(1f, VoiceBars.micLevel(99f))
        assertEquals(0.5f, VoiceBars.micLevel(4f))
        assertEquals(0f, VoiceBars.micLevel(Float.NaN))
    }

    @Test
    fun `listening keeps the newest level on the right and the row's length`() {
        val row = VoiceBars.heard(List(VoiceBars.BARS) { 0f }, 0.8f)

        assertEquals(VoiceBars.BARS, row.size)
        assertEquals(0.8f, row.last())
        assertEquals(0f, row.first())
        // A row of the wrong length is put right, not trusted.
        assertEquals(VoiceBars.BARS, VoiceBars.heard(listOf(0.3f), 0.1f).size)
    }

    @Test
    fun `at rest the row is flat, whatever the tick`() {
        assertTrue(VoiceBars.drawn(VoiceBars.Mode.REST, tick = 7).all { it == 0f })
        assertTrue(VoiceBars.drawn(VoiceBars.Mode.LISTENING, tick = 7).all { it == 0f })
    }

    @Test
    fun `speaking swells and moves, thinking ripples low, and both stay in range`() {
        val speaking = (0 until 40).map { VoiceBars.drawn(VoiceBars.Mode.SPEAKING, it) }
        val thinking = (0 until 40).map { VoiceBars.drawn(VoiceBars.Mode.THINKING, it) }

        for (row in speaking + thinking) {
            assertEquals(VoiceBars.BARS, row.size)
            assertTrue(row.all { it in 0f..1f }, row.toString())
        }
        assertTrue(speaking[0] != speaking[1], "speaking does not move")
        assertTrue(thinking[0] != thinking[1], "thinking does not move")
        assertTrue(speaking.flatten().average() > 2 * thinking.flatten().average(), "speaking is not the louder")
        assertTrue(thinking.flatten().max() <= 0.3f, "thinking is not low")
        // The same tick draws the same row: nothing random to flicker.
        assertEquals(VoiceBars.drawn(VoiceBars.Mode.SPEAKING, 12), VoiceBars.drawn(VoiceBars.Mode.SPEAKING, 12))
    }
}
