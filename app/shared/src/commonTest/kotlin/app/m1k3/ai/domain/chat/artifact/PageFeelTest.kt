package app.m1k3.ai.domain.chat.artifact

import app.m1k3.ai.domain.sound.Earcon
import app.m1k3.ai.domain.sound.Haptic
import app.m1k3.ai.domain.sound.Touch
import app.m1k3.ai.domain.sound.TouchFeedback
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file).
 * Context: Kev: "please don't forget ear cons, and haptics for these also - they should feel alive". A sealed page
 * runs no script and has no bridge, so it cannot tell the app an answer was tapped. The app's own sheet can: a rule
 * that applies when an answer is ticked asks for a picture at an address only the app answers, and the app plays the
 * touch. These pin which addresses count, what each feels like, and that a page cannot make the phone buzz by itself.
 * Confidence: 0.7.
 */
class PageFeelTest {
    @Test
    fun `only the sheet's own few signals are read - anything else is nothing`() {
        assertEquals(Touch.PAGE_RIGHT, PageFeel.signal("m1k3-felt:right/1"))
        assertEquals(Touch.PAGE_RIGHT, PageFeel.signal("m1k3-felt:right/12"))
        assertEquals(Touch.PAGE_NOT_QUITE, PageFeel.signal("m1k3-felt:wrong/3"))
        assertEquals(Touch.PAGE_NOT_QUITE, PageFeel.signal("m1k3-felt:wrong/48"))
        assertEquals(Touch.PAGE_TURN, PageFeel.signal("m1k3-felt:turn/8"))
        assertEquals(Touch.PAGE_TICK, PageFeel.signal("m1k3-felt:tick/2"))
        assertEquals(Touch.PAGE_FINISHED, PageFeel.signal("m1k3-felt:finished"))
        assertEquals(Touch.PAGE_PERFECT, PageFeel.signal("m1k3-felt:perfect"))
        for (not in listOf("", "m1k3-felt:", "m1k3-felt:right", "m1k3-felt:right/", "m1k3-felt:right/1/2", "m1k3-felt:right/abc", "m1k3-felt://evil.example/right/1",
            "m1k3-felt:shout/1", "https://evil.example/m1k3-felt:right/1", "M1K3-FELT:RIGHT/1 ", "m1k3-felt:right/1?d=secret", "m1k3-felt:right/999999", "m1k3-felt:right/13", "m1k3-felt:wrong/49")) {
            assertEquals(null, PageFeel.signal(not), not)
        }
    }

    @Test
    fun `right is a small win and not quite is gentle - learning is encouraged, never punished`() {
        assertEquals(Haptic.SUCCESS, TouchFeedback.cue(Touch.PAGE_RIGHT).haptic)
        assertEquals(Earcon.SAVE, TouchFeedback.cue(Touch.PAGE_RIGHT).earcon)
        // Not the error buzz: a wrong answer in a quiz is not a failure of anything.
        assertNotEquals(Earcon.ERROR, TouchFeedback.cue(Touch.PAGE_NOT_QUITE).earcon)
        assertNotEquals(Haptic.ERROR, TouchFeedback.cue(Touch.PAGE_NOT_QUITE).haptic)
        assertEquals(Earcon.CARD_TURN, TouchFeedback.cue(Touch.PAGE_TURN).earcon)
        assertEquals(Earcon.DONE_CHORD, TouchFeedback.cue(Touch.PAGE_PERFECT).earcon)
    }

    @Test
    fun `one touch is one cue - the biggest thing that happened`() {
        assertEquals(Touch.PAGE_PERFECT, PageFeel.strongest(listOf(Touch.PAGE_RIGHT, Touch.PAGE_FINISHED, Touch.PAGE_PERFECT)))
        assertEquals(Touch.PAGE_FINISHED, PageFeel.strongest(listOf(Touch.PAGE_NOT_QUITE, Touch.PAGE_FINISHED)))
        assertEquals(Touch.PAGE_RIGHT, PageFeel.strongest(listOf(Touch.PAGE_RIGHT)))
        assertEquals(null, PageFeel.strongest(emptyList()))
    }

    @Test
    fun `a page cannot make the phone sound by itself - a signal counts only just after a touch`() {
        val gate = PageFeel.Gate()
        assertFalse(gate.allows(nowMs = 10_000), "no touch yet: a page that loads a signal picture is not heard")
        gate.touched(nowMs = 20_000)
        assertTrue(gate.allows(nowMs = 20_200))
        assertTrue(gate.allows(nowMs = 20_900))
        assertFalse(gate.allows(nowMs = 20_000 + PageFeel.Gate.WINDOW_MS + 1), "long after the touch")
    }

    @Test
    fun `a touch is good for a few signals and no more`() {
        val gate = PageFeel.Gate()
        gate.touched(nowMs = 1_000)
        repeat(PageFeel.Gate.PER_TOUCH) { assertTrue(gate.allows(nowMs = 1_100)) }
        assertFalse(gate.allows(nowMs = 1_100))
        gate.touched(nowMs = 2_000)
        assertTrue(gate.allows(nowMs = 2_050))
    }

    @Test
    fun `the sheet raises a signal for a ticked answer, a turned card and a finished quiz - each at an address of its own`() {
        val css = ArtifactHouseStyle.css()
        assertTrue("""label:has(input[name="q1"][value="right"]:checked) { background-image: url(m1k3-felt:right/1); }""" in css)
        // The view asks once for an address: each answer of each question has its own, or a second wrong one is silent.
        assertTrue("""label:nth-of-type(1):has(input[name="q1"]:checked:not([value="right"])) { background-image: url(m1k3-felt:wrong/1); }""" in css)
        assertTrue("""label:nth-of-type(3):has(input[name="q2"]:checked:not([value="right"])) { background-image: url(m1k3-felt:wrong/7); }""" in css)
        assertEquals(PageFeel.SLOTS * PageFeel.ANSWERS, Regex("""url\(m1k3-felt:wrong/\d+\)""").findAll(css).map { it.value }.toSet().size)
        assertTrue("url(m1k3-felt:turn/1)" in css && "url(m1k3-felt:finished)" in css && "url(m1k3-felt:perfect)" in css)
        // Every signal address in the sheet is one the app reads.
        for (address in Regex("""url\((m1k3-felt:[^)]*)\)""").findAll(css).map { it.groupValues[1] }) {
            assertTrue(PageFeel.signal(address) != null, address)
        }
    }

    @Test
    fun `the CSP lets a picture be asked for at the signal's address and nowhere on a network`() {
        assertTrue("img-src data: m1k3-felt:;" in ArtifactSandboxPolicy.CONTENT_SECURITY_POLICY)
        assertFalse(ArtifactSandboxPolicy.allowsRequest("m1k3-felt:right/1"), "a signal is answered empty by the app: it is never let through")
    }
}
