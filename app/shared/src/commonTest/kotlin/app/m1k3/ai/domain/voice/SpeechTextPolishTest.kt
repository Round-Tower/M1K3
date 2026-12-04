package app.m1k3.ai.domain.voice

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Port of the Mac's SpeechTextPolish: what TTS actually SAYS should never be
 * the raw markdown/citation-laden chat text. Pure text transform so it's
 * unit-testable without a speech engine.
 */
class SpeechTextPolishTest {
    @Test
    fun `plain text passes through unchanged`() {
        assertEquals("Half nine.", SpeechTextPolish.polish("Half nine."))
    }

    @Test
    fun `strips bold and italic emphasis markers`() {
        assertEquals("The answer is 42.", SpeechTextPolish.polish("The answer is **42**."))
        assertEquals("A dry wit.", SpeechTextPolish.polish("A *dry* wit."))
        assertEquals("Underlined word.", SpeechTextPolish.polish("_Underlined_ word."))
    }

    @Test
    fun `strips inline code backticks`() {
        assertEquals("Run npm install first.", SpeechTextPolish.polish("Run `npm install` first."))
    }

    @Test
    fun `drops fenced code blocks entirely`() {
        val raw = "Here you go:\n```kotlin\nval x = 1\n```\nDone."
        assertEquals("Here you go:\n\nDone.", SpeechTextPolish.polish(raw))
    }

    @Test
    fun `markdown links speak the label only`() {
        assertEquals("See the docs for more.", SpeechTextPolish.polish("See the [docs](https://example.com/x) for more."))
    }

    @Test
    fun `bare urls speak the host only`() {
        assertEquals(
            "Find it at example.com.",
            SpeechTextPolish.polish("Find it at https://example.com/path?x=1."),
        )
    }

    @Test
    fun `drops think blocks`() {
        assertEquals(
            "The answer is 42.",
            SpeechTextPolish.polish("<think>let me reason about this</think>The answer is 42."),
        )
    }

    @Test
    fun `collapses excess whitespace left behind by stripping`() {
        assertEquals("One two.", SpeechTextPolish.polish("One **  ** two."))
    }

    @Test
    fun `blank input polishes to blank`() {
        assertEquals("", SpeechTextPolish.polish(""))
        assertEquals("", SpeechTextPolish.polish("   "))
    }

    // Kev, listening to Big on the Pixel 9a (2026-12-04): "it's speaking some
    // markdown formatting". The answer was a bulleted list with bold leads.

    @Test
    fun `list markers are not spoken`() {
        val raw = "I can help with:\n*   **Research:** finding things out.\n-   Writing.\n+ Planning."
        assertEquals("I can help with:\nResearch: finding things out.\nWriting.\nPlanning.", SpeechTextPolish.polish(raw))
    }

    @Test
    fun `numbered lists keep their numbers`() {
        assertEquals("1. Tea.\n2. Toast.", SpeechTextPolish.polish("1. **Tea.**\n2. Toast."))
    }

    @Test
    fun `heading markers go and the heading stays`() {
        assertEquals("Rain\nWater falling from clouds.", SpeechTextPolish.polish("## Rain\nWater falling from clouds."))
    }

    @Test
    fun `a rule between sections is dropped`() {
        assertEquals("One.\n\nTwo.", SpeechTextPolish.polish("One.\n\n---\n\nTwo."))
        assertEquals("One.\n\nTwo.", SpeechTextPolish.polish("One.\n***\nTwo."))
    }

    @Test
    fun `bold italic and a bold cut off mid-stream leave no asterisks`() {
        assertEquals("Very important.", SpeechTextPolish.polish("***Very important.***"))
        assertEquals("Key point: it rains.", SpeechTextPolish.polish("**Key point: it rains."))
    }

    @Test
    fun `arithmetic and names with underscores are left alone`() {
        assertEquals("2 * 3 is 6.", SpeechTextPolish.polish("2 * 3 is 6."))
        assertEquals("Call get_current_time first.", SpeechTextPolish.polish("Call get_current_time first."))
    }

    @Test
    fun `a table is spoken as sentences, without its pipes or separator row`() {
        val raw = "| Drink | Caffeine |\n|---|---|\n| Tea | less |\n| Coffee | more. |"
        assertEquals("Drink, Caffeine.\nTea, less.\nCoffee, more.", SpeechTextPolish.polish(raw))
    }

    @Test
    fun `a quoted line loses its marker`() {
        assertEquals("Stay hungry.", SpeechTextPolish.polish("> Stay hungry."))
    }

    @Test
    fun `strikethrough marks go`() {
        assertEquals("Not this, that.", SpeechTextPolish.polish("~~Not this~~, that."))
    }
}
