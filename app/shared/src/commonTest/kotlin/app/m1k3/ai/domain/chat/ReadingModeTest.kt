package app.m1k3.ai.domain.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file).
 * Context: Kev, 2026-12-05: "in parity with the iPhone on text - we also need our Default Serif
 * font, dyslexia, bionic reader". These pin the list to the iPhone's
 * (macos/M1K3App/ReadingMode.swift) and its numbers to the iPhone's touch table
 * (macos/Sources/M1K3AnswerBlocks/ReadingTypography.swift).
 * Confidence: 0.85.
 */
class ReadingModeTest {
    @Test
    fun `the four modes, their order and their names are the iPhone's`() {
        assertEquals(
            listOf("System", "Serif", "Dyslexia-friendly", "Bionic reader"),
            ReadingMode.entries.map { it.displayName },
        )
    }

    @Test
    fun `a mode is saved under the iPhone's key and values`() {
        assertEquals("readingMode", ReadingMode.PREF_KEY)
        assertEquals(listOf("standard", "serif", "dyslexia", "bionic"), ReadingMode.entries.map { it.key })
    }

    @Test
    fun `nothing saved, or something unknown, reads as Serif`() {
        // Kev, 2026-12-05: "I do think Serif should be the default Chat Font".
        assertEquals(ReadingMode.SERIF, ReadingMode.default)
        assertEquals(ReadingMode.SERIF, ReadingMode.fromKey(null))
        assertEquals(ReadingMode.SERIF, ReadingMode.fromKey("comic-sans"))
        assertEquals(ReadingMode.STANDARD, ReadingMode.fromKey("standard"), "a saved choice of the system font stays")
        assertEquals(ReadingMode.BIONIC, ReadingMode.fromKey("bionic"))
    }

    @Test
    fun `every mode says in one line what it does`() {
        for (mode in ReadingMode.entries) assertTrue(mode.detail.isNotBlank(), mode.name)
        assertTrue("OpenDyslexic" in ReadingMode.DYSLEXIA.detail)
    }

    @Test
    fun `Default, Serif and Bionic are set as the iPhone sets body text`() {
        for (mode in listOf(ReadingMode.STANDARD, ReadingMode.SERIF, ReadingMode.BIONIC)) {
            assertEquals(ChatTypography.IPHONE, mode.typography, mode.name)
        }
    }

    @Test
    fun `the dyslexia face is smaller with looser lines and letters, as on the iPhone`() {
        val type = ReadingMode.DYSLEXIA.typography

        assertEquals(15f, type.bodySizeSp)
        assertEquals(0.5f, type.trackingSp)
        assertEquals(8f, type.paragraphGapDp)
        // OpenDyslexic's own line is 1.82 em (hhea 1300 + 520 on 1000); the iPhone adds 6 pt between lines.
        assertEquals(33f, type.lineHeightSp)
    }

    @Test
    fun `only Bionic bolds word starts`() {
        assertEquals(listOf(ReadingMode.BIONIC), ReadingMode.entries.filter { it.boldsWordStarts })
    }
}
