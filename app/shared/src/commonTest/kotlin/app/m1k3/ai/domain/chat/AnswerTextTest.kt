package app.m1k3.ai.domain.chat

import kotlin.test.Test
import kotlin.test.assertEquals

class AnswerTextTest {
    @Test
    fun `plain text is shown as it is, trimmed`() {
        assertEquals("Here's the plan", AnswerText.displayed("  Here's the plan\n"))
    }

    @Test
    fun `reasoning is never shown or copied`() {
        assertEquals("Here's the plan", AnswerText.displayed("<think>the user seems anxious</think>Here's the plan"))
        assertEquals("Done.", AnswerText.displayed("< think >a\nb</ think >\nDone."))
        assertEquals("Done.", AnswerText.displayed("<THINK>x</THINK>Done."))
    }

    @Test
    fun `artifact markup is never shown or copied`() {
        assertEquals("Here it is:", AnswerText.displayed("Here it is:\n<artifact type=\"html\"><p>hi</p></artifact>"))
    }

    @Test
    fun `both are removed from one answer`() {
        assertEquals("A\n\nB", AnswerText.displayed("<think>t</think>A\n<artifact><p>x</p></artifact>\nB"))
    }

    // 2026-12-07: an answer that was all "artifact" and no page showed as nothing (ArtifactParserTest).
    @Test
    fun `an answer wrapped as an artifact with no page in it is shown as its words`() {
        assertEquals("Mercury", AnswerText.displayed("<artifact id=\"planet_name\" type=\"text\">Mercury</artifact>"))
    }

    @Test
    fun `an answer that is only reasoning shows nothing`() {
        assertEquals("", AnswerText.displayed("<think>all of it</think>"))
    }

    // Review: Kev + claude-fable-5.2, 2026-12-16 — the page cards read the answer's markup, minus its reasoning.
    @Test
    fun `without reasoning keeps an artifact tag and drops the thinking`() {
        assertEquals(
            "Here.\n<artifact id=\"t\"><p>x</p></artifact>",
            AnswerText.withoutReasoning("<think>```html\n<p>no</p>\n```</think>Here.\n<artifact id=\"t\"><p>x</p></artifact>"),
        )
    }
}
