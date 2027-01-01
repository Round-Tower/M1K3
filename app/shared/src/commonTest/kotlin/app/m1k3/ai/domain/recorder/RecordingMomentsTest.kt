package app.m1k3.ai.domain.recorder

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.85.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (its pre-push review) — the question said back, and a long stretch with no times.
 */
class RecordingMomentsTest {
    private val title = "Voice note, 9 Dec, 21:05"
    private val said =
        "Right so the shopping first. We need oat milk and bread. Then ring Dermot about the invoice, it is due on Friday. " +
            "The boiler man is coming on Tuesday at ten."

    /** A word every half second, from the start of the recording. */
    private val times = List(said.split(" ").size) { it * 500 }

    private fun heard(text: String = "$title. $said") = RecordingMoments.passages(startedAt = 1_000, title = title, passages = listOf(text))

    private fun pick(
        question: String,
        answer: String,
        heard: List<RecordingMoments.Heard> = heard(),
        times: List<Int>? = this.times,
    ) = RecordingMoments.pick(question, answer, heard) { times }

    private fun at(word: String) = said.split(" ").indexOf(word) * 500L - RecordingMoments.LEAD_MS

    @Test
    fun `it is the sentence the answer came from and starts just before it`() {
        val moment = pick("What did I say about the invoice?", "It is due on Friday, and you wanted to ring Dermot.")
        assertEquals(Moment(1_000, title, at("Then")), moment)
        assertEquals(at("The"), pick("when is the boiler being looked at", "Tuesday at ten.")?.atMs)
    }

    @Test
    fun `the first sentence starts at the beginning and never before it`() {
        assertEquals(0L, pick("what about shopping", "The shopping comes first.")?.atMs)
    }

    @Test
    fun `an answer that shares nothing with a recording is not said to be from it`() {
        assertNull(pick("What is the capital of France?", "Paris."))
        // One word in common is chance.
        assertNull(pick("Is Friday a holiday?", "No, it is an ordinary working day."))
        assertNull(pick("anything", "at all", heard = emptyList()))
    }

    // The pre-push review: two words of the question were enough, so "I couldn't find it" was said to be from the recording.
    @Test
    fun `an answer that only says the question back is not from a recording`() {
        assertNull(pick("What did I say about ringing Dermot about the invoice?", "I couldn't find anything about ringing Dermot or an invoice."))
    }

    @Test
    fun `a long stretch with no times gives none, not the end of the stretch before`() {
        val holes = times.mapIndexed { i, ms -> if (i in 8..40) RecordingMoments.UNKNOWN else ms }
        assertEquals(Moment(1_000, title, null), pick("the boiler man", "He is coming on Tuesday at ten.", times = holes))
    }

    @Test
    fun `a recording with no times is still found and plays from its start`() {
        assertEquals(Moment(1_000, title, null), pick("the invoice", "Due on Friday.", times = null))
        // Times for another number of words are not these words' times.
        assertNull(pick("the invoice", "Due on Friday.", times = times.dropLast(3))?.atMs)
    }

    @Test
    fun `words keep their place when the recording was filed in several passages`() {
        val words = "$title. $said".split(" ")
        val cut = 15
        val parts = listOf(words.take(cut).joinToString(" "), words.drop(cut).joinToString(" "))
        val heard = RecordingMoments.passages(1_000, title, parts)
        assertEquals(at("The"), pick("the boiler man", "He is coming on Tuesday at ten.", heard = heard.drop(1))?.atMs)
    }

    @Test
    fun `a word whose moment is not known takes the nearest before it`() {
        val holes = times.mapIndexed { i, ms -> if (said.split(" ")[i] == "Then") RecordingMoments.UNKNOWN else ms }
        assertEquals(at("Then") - 500, pick("the invoice", "Due on Friday, ring Dermot.", times = holes)?.atMs)
    }

    @Test
    fun `speech with no full stops is taken a stretch at a time`() {
        val flat = said.replace(".", "").replace(",", "")
        val moment = pick("the boiler man", "Tuesday at ten.", heard = heard("$title. $flat"))
        val boiler = flat.split(" ").indexOf("boiler") * 500L
        assertEquals(true, moment?.atMs!! in boiler - RecordingMoments.STRETCH_WORDS * 500L - RecordingMoments.LEAD_MS..boiler)
    }
}
