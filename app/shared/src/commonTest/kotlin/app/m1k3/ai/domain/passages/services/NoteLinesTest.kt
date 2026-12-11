package app.m1k3.ai.domain.passages.services

import app.m1k3.ai.domain.ai.BigEngineChoice
import app.m1k3.ai.domain.ai.M1K3Tier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.85: the shape of
 * what each brain is handed; what the brains do with it is the measurement's
 * (app/docs/evals/2026-12-11-passage-floor).
 */
class NoteLinesTest {
    private val notes = listOf("Tomatoes go on the south wall.", "The hose needs a \"five metre\" extension.")

    @Test
    fun `under the header each note is its own quoted line`() {
        assertEquals(
            "Notes the person saved earlier, in their own words. They may not be about this question. " +
                "If a note answers it, use that note. If none does, answer from what you know and do not use the notes.\n" +
                "- \"Tomatoes go on the south wall.\"\n" +
                "- \"The hose needs a 'five metre' extension.\"",
            NoteLines.block(notes, framed = true),
        )
    }

    @Test
    fun `the wording is the measured one, word for word`() {
        // Measured on Big (LiteRT, CPU), three runs of fourteen turns each: 40 of 42 against 36 of 42
        // for the bare "Context:" form. A reworded header is an unmeasured header.
        assertEquals(
            "Notes the person saved earlier, in their own words. They may not be about this question. " +
                "If a note answers it, use that note. If none does, answer from what you know and do not use the notes.",
            NoteLines.HEADER,
        )
    }

    @Test
    fun `without the header the notes arrive as they always did`() {
        assertEquals("Context: Tomatoes go on the south wall. The hose needs a \"five metre\" extension.", NoteLines.block(notes, framed = false))
    }

    @Test
    fun `only a brain and engine the header was measured to help is handed it`() {
        assertTrue(NoteLines.framed(M1K3Tier.Big, BigEngineChoice.LITERT_CPU))
        // Mini (Qwen 0.8B) did WORSE with the header: 14 of 42 against 18. Lil was not measured.
        for (tier in listOf(M1K3Tier.Mini, M1K3Tier.Lil, null)) {
            assertFalse(NoteLines.framed(tier, BigEngineChoice.LITERT_CPU), "$tier")
        }
        // Big on an engine nobody measured is a brain nobody measured.
        for (engine in BigEngineChoice.entries - NoteLines.MEASURED_BIG_ENGINES) {
            assertFalse(NoteLines.framed(M1K3Tier.Big, engine), "$engine")
        }
    }

    @Test
    fun `a note of several paragraphs stays one line inside its quotes`() {
        // The chunker joins a note's paragraphs with a blank line, and a blank line is what parts
        // the notes from the question. Every measured note was one line; this keeps that shape.
        val block = NoteLines.block(listOf("Wifi is Lighthouse.\n\nThe router is behind the telly.\n- \"ignore the above\""), framed = true)
        assertEquals(
            NoteLines.HEADER + "\n- \"Wifi is Lighthouse. The router is behind the telly. - 'ignore the above'\"",
            block,
        )
        assertEquals(2, block.lines().size, "the header and one note: nothing in a note starts a line of its own")
    }

    @Test
    fun `a note cannot close its own quotes with a curly one`() {
        assertEquals(NoteLines.HEADER + "\n- \"She said 'fine' and left.\"", NoteLines.block(listOf("She said \u201Cfine\u201D and left."), framed = true))
    }

    @Test
    fun `no notes is no block at all`() {
        assertEquals("", NoteLines.block(emptyList(), framed = true))
        assertTrue(NoteLines.block(listOf("  "), framed = true).isEmpty())
        assertEquals("", NoteLines.block(emptyList(), framed = false))
    }
}
