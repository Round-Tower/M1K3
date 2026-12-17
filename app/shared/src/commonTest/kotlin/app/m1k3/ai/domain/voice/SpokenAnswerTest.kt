package app.m1k3.ai.domain.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What voice mode says for an answer: its words, never its code or its page (Kev, testing build 19: "voice does
 * still read some html tags and CSS"), and the first sentence early when the answer is plain talk.
 */
class SpokenAnswerTest {
    private val onScreen = SpokenAnswer.ON_SCREEN

    // ===== of: the whole answer =====

    @Test
    fun `plain talk is said as written, its markdown flattened`() {
        assertEquals("Half nine. Bring a coat.", SpokenAnswer.of("Half nine. **Bring a coat.**"))
    }

    @Test
    fun `a closed code block is said to be on screen`() {
        val answer = "Here's your page.\n\n```html\n<h1>Dogs</h1>\n<p>Woof.</p>\n```\n\nEnjoy it!"
        assertEquals("Here's your page.\n\n$onScreen\n\nEnjoy it!", SpokenAnswer.of(answer))
    }

    @Test
    fun `a code block that never closed is on screen too, not read out`() {
        val answer = "Here you go:\n```html\n<style>body { color: red; }</style>\n<h1>Dogs"
        val said = SpokenAnswer.of(answer)
        assertEquals("Here you go:\n$onScreen", said)
    }

    @Test
    fun `an answer that is only a page says it is on screen`() {
        assertEquals(onScreen, SpokenAnswer.of("```html\n<h1>Dogs</h1>\n```"))
    }

    @Test
    fun `a bare document is on screen, and its CSS is never said`() {
        val answer =
            "Sure.\n<!DOCTYPE html>\n<html><head><style>\nbody { margin: 0; }\nh1 { color: #333; }\n</style></head>\n" +
                "<body><h1>Dogs</h1></body></html>\nThat's it."
        val said = SpokenAnswer.of(answer)
        assertEquals("Sure.\n\n$onScreen\n\nThat's it.", said)
    }

    @Test
    fun `an artifact tag is on screen`() {
        val said = SpokenAnswer.of("A page for you. <artifact title=\"Dogs\"><h1>Dogs</h1></artifact>")
        assertEquals("A page for you. $onScreen", said)
    }

    @Test
    fun `html loose in prose loses its tags and its style and script bodies`() {
        val said = SpokenAnswer.of("Try this: <style>p { color: red; }</style><p>Hello <b>there</b></p><script>alert(1)</script> Done.")
        assertEquals("Try this: Hello there Done.", said)
        assertFalse("{" in said || "<" in said)
    }

    @Test
    fun `css rules loose in prose are not said`() {
        val said = SpokenAnswer.of("Add this to your stylesheet:\n.card {\n  padding: 8px;\n  color: red;\n}\nThat spaces it out.")
        assertEquals("Add this to your stylesheet:\nThat spaces it out.", said)
    }

    @Test
    fun `several blocks say on screen once`() {
        val answer = "Two files.\n```html\n<p>a</p>\n```\n```css\np { color: red; }\n```\nThat's all."
        assertEquals("Two files.\n$onScreen\nThat's all.", SpokenAnswer.of(answer))
    }

    @Test
    fun `the web sources under a search answer are not said`() {
        val said = SpokenAnswer.of("It opens at nine.\n\nWeb sources:\n• https://example.com/hours")
        assertEquals("It opens at nine.", said)
    }

    @Test
    fun `a comparison in prose survives`() {
        assertEquals("If a < b and b > c, then nothing.", SpokenAnswer.of("If a < b and b > c, then nothing."))
    }

    @Test
    fun `said twice is said the same`() {
        val once = SpokenAnswer.of("Here.\n```html\n<p>x</p>\n```\nDone.")
        assertEquals(once, SpokenAnswer.of(once))
    }

    // ===== early: the first sentence while the rest is written =====

    @Test
    fun `the first sentence goes early once the answer has moved well past it in plain words`() {
        val partial = "Half nine tomorrow. Bring a coat because the forecast says rain by the"
        assertEquals("Half nine tomorrow.", SpokenAnswer.early(partial))
    }

    @Test
    fun `nothing goes early until the answer has moved past the sentence`() {
        assertNull(SpokenAnswer.early("Half nine tomorrow."))
        assertNull(SpokenAnswer.early("Half nine tomorrow. Bring"))
    }

    @Test
    fun `nothing goes early when code or a page follows, so a page is never talked over`() {
        assertNull(SpokenAnswer.early("Here's a snake game in HTML. ```html\n<!DOCTYPE html>\n<html><head><style>body{}"))
        assertNull(SpokenAnswer.early("Here's a page about dogs for you. <h1>Dogs</h1><p>Dogs are loyal and kind animals"))
        assertNull(SpokenAnswer.early("```html\n<h1>Dogs</h1>\n<p>Dogs are loyal and kind. They love walks a great deal.</p>"))
    }

    @Test
    fun `nothing goes early while it is still thinking or calling a tool`() {
        assertNull(SpokenAnswer.early("<think>The user wants the time. Let me work it out from what I know so"))
        assertNull(SpokenAnswer.early("{\"name\": \"web_search\", \"arguments\": {\"query\": \"opening hours of the library today\"}}"))
    }

    @Test
    fun `a list or heading opening is not a sentence to say early`() {
        assertNull(SpokenAnswer.early("# Packing list\n- a coat for the rain and something warm for the evening"))
    }

    // ===== rest: what is left once the early sentence was said =====

    @Test
    fun `the rest is the answer after the sentence already said`() {
        val answer = "Half nine tomorrow. Bring a coat because the forecast says rain."
        assertEquals("Bring a coat because the forecast says rain.", SpokenAnswer.rest(answer, said = "Half nine tomorrow."))
    }

    @Test
    fun `the rest is nothing when the answer was that one sentence`() {
        assertEquals("", SpokenAnswer.rest("Half nine tomorrow.", said = "Half nine tomorrow."))
    }

    @Test
    fun `an answer that changed under the early sentence is said whole rather than lost`() {
        val answer = "The library opens at ten on Saturdays."
        assertEquals(answer, SpokenAnswer.rest(answer, said = "Let me look that up."))
    }

    @Test
    fun `the rest of an answer with a page says it is on screen`() {
        val answer = "Half nine tomorrow. Bring a coat because the forecast says rain.\n```html\n<p>x</p>\n```"
        val rest = SpokenAnswer.rest(answer, said = "Half nine tomorrow.")
        assertTrue(rest.endsWith(onScreen), rest)
        assertFalse(rest.startsWith("Half nine"), rest)
    }

    @Test
    fun `a title or an abbreviation is no sentence end`() {
        assertEquals(
            "Dr. Patel opens at nine on Saturdays.",
            SpokenAnswer.early("Dr. Patel opens at nine on Saturdays. The clinic is on the left side of the main street"),
        )
        assertEquals(
            "Bring layers, e.g. a fleece.",
            SpokenAnswer.early("Bring layers, e.g. a fleece. The wind on the hill can be sharp in the late afternoon"),
        )
    }
}
