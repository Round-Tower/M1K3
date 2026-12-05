package app.m1k3.ai.domain.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file). The first seven tests are the Mac's
 * (macos/Tests/M1K3ChatTests/BionicTextFormatterTests.swift), case for case; the last two are
 * Android's own, because a Kotlin Char is not a whole character the way a Swift Character is.
 * Context: Kev, 2026-12-05: "in parity with the iPhone on text - we also need our Default Serif
 * font, dyslexia, bionic reader".
 * Confidence: 0.85.
 */
class BionicTextTest {
    @Test
    fun `the bold prefix follows the word's length`() {
        assertEquals(1, BionicText.boldPrefixCount(1))
        assertEquals(1, BionicText.boldPrefixCount(3))
        assertEquals(2, BionicText.boldPrefixCount(4))
        assertEquals(2, BionicText.boldPrefixCount(6))
        assertEquals(3, BionicText.boldPrefixCount(7)) // ceil(7 * 0.4)
        assertEquals(5, BionicText.boldPrefixCount(11)) // ceil(11 * 0.4)
        assertEquals(0, BionicText.boldPrefixCount(0))
    }

    @Test
    fun `a single word bolds its leading letters`() {
        assertEquals(listOf(BionicRun("he", "llo")), BionicText.runs("hello"))
    }

    @Test
    fun `whitespace passes through with nothing bold`() {
        assertEquals(
            listOf(BionicRun("h", "i"), BionicRun("", "  "), BionicRun("th", "ere")),
            BionicText.runs("hi  there"),
        )
    }

    @Test
    fun `trailing punctuation stays in the rest`() {
        assertEquals(listOf(BionicRun("wo", "rld!")), BionicText.runs("world!"))
    }

    @Test
    fun `putting the runs back together gives the original text`() {
        for (text in listOf("Hello, M1K3 — how are you?", "  spaced  out  ", "single", "", "\nnewlines\nhere", "café 🦊 naïve")) {
            assertEquals(text, BionicText.runs(text).joinToString("") { it.bold + it.rest })
        }
    }

    @Test
    fun `empty input gives no runs`() {
        assertTrue(BionicText.runs("").isEmpty())
    }

    @Test
    fun `the same text gives the same runs`() {
        assertEquals(BionicText.runs("The quick brown fox."), BionicText.runs("The quick brown fox."))
    }

    @Test
    fun `an accent written as a separate mark is never cut from its letter`() {
        // "é" as e + U+0301. The word is one letter long before the mark; the bold part must take the mark with it.
        val runs = BionicText.runs("été")

        assertEquals(1, runs.size)
        assertEquals("é", runs[0].bold)
        assertEquals("té", runs[0].rest)
    }

    @Test
    fun `a token with no letters has nothing bold`() {
        assertEquals(listOf(BionicRun("", "2026"), BionicRun("", " "), BionicRun("", "🦊")), BionicText.runs("2026 🦊"))
    }
}
