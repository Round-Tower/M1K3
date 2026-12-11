package app.m1k3.ai.domain.passages.services

import app.m1k3.ai.domain.ai.M1K3Tier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.85: the shape of
 * what each brain is handed; what the brains do with it is the measurement's
 * (app/docs/evals/2026-12-11-passage-floor).
 */
class NoteLinesTest {
    private val notes = listOf("Tomatoes go on the south wall.", "The hose needs a \"five metre\" extension.")

    @Test
    fun `Big is told the notes may not be about the question, and each note is its own line`() {
        assertEquals(
            "Notes the person saved earlier, in their own words. They may not be about this question. " +
                "If a note answers it, use that note. If none does, answer from what you know and do not use the notes.\n" +
                "- \"Tomatoes go on the south wall.\"\n" +
                "- \"The hose needs a 'five metre' extension.\"",
            NoteLines.block(notes, M1K3Tier.Big),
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
    fun `a brain the wording was not measured on, or lost on, keeps the old form`() {
        // Mini (Qwen 0.8B) did WORSE with the header: 14 of 42 against 18. Lil was not measured.
        for (tier in listOf(M1K3Tier.Mini, M1K3Tier.Lil, null)) {
            assertEquals("Context: Tomatoes go on the south wall. The hose needs a \"five metre\" extension.", NoteLines.block(notes, tier), "$tier")
        }
    }

    @Test
    fun `no notes is no block at all`() {
        assertEquals("", NoteLines.block(emptyList(), M1K3Tier.Big))
        assertTrue(NoteLines.block(listOf("  "), M1K3Tier.Big).isEmpty())
    }
}
