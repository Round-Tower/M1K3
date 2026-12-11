package app.m1k3.ai.domain.passages.services

import app.m1k3.ai.domain.ai.BigEngineChoice
import app.m1k3.ai.domain.ai.M1K3Tier

/**
 * How saved notes are put in front of a brain.
 *
 * A relevance floor ([PassageRelevance]) stops notes that are near nothing. It cannot stop a note
 * on the question's own subject that does not hold the answer: on the measured sets those passed 18
 * times in 21. What the brain then does is this wording's job. Until 2026-12-11 the notes arrived
 * as a bare "Context: …" run together, and Big wrote a note's cat into a poem, a note's curry into
 * a lentil soup, and a flat's address into a checklist.
 *
 * **[HEADER] is measured, word for word** (app/docs/evals/2026-12-11-passage-floor): fourteen
 * turns (five a note answers, five on a note's subject that it does not answer, two near nothing,
 * two asking for a fact the notes lack), three runs each, through the app's own chat path on the
 * m1k3_dev emulator.
 *
 * - Big (Gemma 4 E2B) on LiteRT · CPU: 40 of 42 with the header, 36 of 42 without. Every turn a
 *   note answers still used it (15 of 15 both ways).
 * - Big on llama.cpp (the same model, other weights): 33 of 42 with the header, 39 of 42 without.
 *   Worse with it. Measured after a pre-push review asked why an engine nobody had measured was
 *   being handed the header; until then every Big was.
 * - Mini (Qwen3.5 0.8B): 14 of 42 with the header, 18 of 42 without. It leans on any note it is
 *   handed, and the longer block made that worse. So Mini keeps the old form.
 * - Lil was not measured, and neither was Big on LiteRT · GPU (the emulator cannot run it). A brain
 *   that was not measured keeps the old form ([MEASURED_BIG_ENGINES]): the llama.cpp result shows
 *   the same name on other weights is not the brain that was measured.
 * - Every measured note was one line. A note is flattened to one line here so that stays true.
 *
 * Do not reword [HEADER] unmeasured (the memories' block is held the same way: MemoryLines).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.6: measured,
 * three runs, on an emulator and on invented notes; no phone, and not llama.cpp's Big.
 * Context: Kev, 2026-12-11: "let's do a measured threshold and resolve the unrelated answers".
 */
object NoteLines {
    const val HEADER =
        "Notes the person saved earlier, in their own words. They may not be about this question. " +
            "If a note answers it, use that note. If none does, answer from what you know and do not use the notes."

    /** The engines Big was measured on with [HEADER] and did better with it. On llama.cpp it did worse; LiteRT · GPU is unmeasured. */
    val MEASURED_BIG_ENGINES: Set<BigEngineChoice> = setOf(BigEngineChoice.LITERT_CPU)

    /** Whether the brain answering is handed the header: only one it was measured to help. */
    fun framed(
        tier: M1K3Tier?,
        bigEngine: BigEngineChoice,
    ): Boolean = tier == M1K3Tier.Big && bigEngine in MEASURED_BIG_ENGINES

    /** The notes as the brain is handed them, or "" with no notes. */
    fun block(
        notes: List<String>,
        framed: Boolean,
    ): String {
        val kept = notes.map(String::trim).filter(String::isNotEmpty)
        if (kept.isEmpty()) return ""
        if (!framed) return "Context: " + kept.joinToString(" ")
        return HEADER + "\n" + kept.joinToString("\n") { "- \"${oneLine(it)}\"" }
    }

    /**
     * A note as one quoted line. Its line breaks become spaces (the chunker joins paragraphs with a
     * blank line, and a blank line is what parts the notes from the question), and its own double
     * quotes, straight or curly, become single ones so they cannot close the line's. This keeps a
     * note the shape that was measured. It is tidiness, not a wall: a note is still text the brain
     * reads, and a saved document can still try to talk to it.
     */
    private fun oneLine(note: String): String = note.replace(Regex("\\s+"), " ").replace(Regex("[\"\u201C\u201D\u201E\u201F]"), "'")
}
