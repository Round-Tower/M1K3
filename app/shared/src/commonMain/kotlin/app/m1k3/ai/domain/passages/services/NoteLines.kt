package app.m1k3.ai.domain.passages.services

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
 * - Big (Gemma 4 E2B, LiteRT, CPU): 40 of 42 with the header, 36 of 42 without. Every turn a note
 *   answers still used it (15 of 15 both ways).
 * - Mini (Qwen3.5 0.8B): 14 of 42 with the header, 18 of 42 without. It leans on any note it is
 *   handed, and the longer block made that worse. So Mini keeps the old form.
 * - Lil was not measured, and a brain that was not measured keeps the old form.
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

    /** Whether [tier] is handed the header: only a brain it was measured to help. */
    fun framed(tier: M1K3Tier?): Boolean = tier == M1K3Tier.Big

    /** The block for [tier], or "" with no notes. */
    fun block(
        notes: List<String>,
        tier: M1K3Tier?,
    ): String {
        val kept = notes.map(String::trim).filter(String::isNotEmpty)
        if (kept.isEmpty()) return ""
        if (!framed(tier)) return "Context: " + kept.joinToString(" ")
        // A note's own double quotes would end its line's quotes early.
        return HEADER + "\n" + kept.joinToString("\n") { "- \"${it.replace('"', '\'')}\"" }
    }
}
