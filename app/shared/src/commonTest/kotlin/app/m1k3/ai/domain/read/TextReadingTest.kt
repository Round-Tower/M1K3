package app.m1k3.ai.domain.read

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-17. Prior: ports the Mac's TextReadingTests.swift
 * (Kev + claude-opus-5.5, 2026-11-14, Confidence 0.85; its numeric floor reviewed the same day).
 * Context: Kev, 17 Dec: Android reads documents. The Mac pins its budget at 4,096 and 8,192 tokens; those
 * windows are kept here as inputs, and the Android windows (Gemma 4 E2B on LiteRT: 3,072 on Kev's Pixel,
 * 2,048 on the budget tier) are added beside them. The façade-forwarding cases are Swift protocol plumbing
 * and are not ported. Confidence: 0.85.
 */
class TextReadingTest {
    private class FakeReader(
        override val readContextTokens: Int,
    ) : TextReading {
        override fun read(
            instructions: String,
            prompt: String,
        ): Flow<String> = flowOf("read", "read|$instructions|$prompt")
    }

    @Test
    fun `a reader streams cumulative snapshots and reports the window it reads in`() =
        runTest {
            val reader = FakeReader(readContextTokens = 3072)
            assertEquals(listOf("read", "read|i|p"), reader.read("i", "p").toList())
            assertEquals(3072, reader.readContextTokens)
            assertTrue(reader.canRead)
            assertTrue(!FakeReader(0).canRead)
        }

    @Test
    fun `blank instructions are the caller's bug and fail loudly`() {
        assertEquals("Read.", TextReadingError.instructions(" Read.\n"))
        assertFailsWith<IllegalArgumentException> { TextReadingError.instructions("  ") }
    }

    @Test
    fun `the text budget leaves room for the instructions, the question and the answer`() {
        val question = "When does the ferry leave?"
        val small = ReadBudget.characters(windowTokens = 4096, question = question)
        val large = ReadBudget.characters(windowTokens = 8192, question = question)
        assertTrue(small > 8000 && small < 4096 * 4, "small $small")
        assertTrue(large > small)
        assertEquals(0, ReadBudget.characters(windowTokens = 200, question = "q"))
        // A long question costs text budget.
        val wordy = ReadBudget.characters(windowTokens = 4096, question = "why ".repeat(200))
        assertTrue(wordy < small)
    }

    @Test
    fun `the Android windows get a smaller budget in order, and a window with no room for the answer gets none`() {
        val question = "When does the ferry leave?"
        val windows = listOf(2048, 3072, 4096, 6144, 8192)
        val budgets = windows.map { ReadBudget.characters(windowTokens = it, question = question) }
        assertEquals(budgets.sorted(), budgets)
        assertEquals(budgets.distinct(), budgets)
        // 3,072 tokens: about 2,500 of them are free after the answer and the wiring, at 3.5 characters and the 0.85 margin.
        val pixel = ReadBudget.characters(windowTokens = 3072, question = question)
        assertTrue(pixel in 6000..9000, "pixel $pixel")
        assertEquals(0, ReadBudget.characters(windowTokens = 0, question = question))
        assertEquals(0, ReadBudget.characters(windowTokens = ReadBudget.ANSWER_TOKENS, question = question))
    }

    @Test
    fun `the budget is the Mac's formula to the digit, with the question costed at its own density`() {
        // fixed = instructions + the cut frame at 3.5 a token rounded up, the question at its own density
        // rounded up ("q" alone measures a character a token), plus 32 for the template. The Mac costs the
        // question as prose; Android does not (a CJK question, code review 2026-12-17).
        val question = "q"
        val fixedChars = ReadPrompt.INSTRUCTIONS.length + ReadPrompt.prompt("", "", cut = true).length
        val questionTokens = kotlin.math.ceil(question.length / ReadBudget.charsPerToken(question)).toInt()
        val fixedTokens = kotlin.math.ceil(fixedChars / 3.5).toInt() + questionTokens + 32
        val free = 4096 - 400 - fixedTokens
        assertEquals((free * 3.5 * 0.85).toInt(), ReadBudget.characters(windowTokens = 4096, question = question))
    }

    @Test
    fun `dense text - numbers and punctuation - is budgeted at fewer characters a token than prose`() {
        val prose = "The ferry leaves the north pier at nine each morning, weather permitting. ".repeat(40)
        val csv = "2026-10-03,Cordless drill,M. Okafor,returned,0.00,14,3\n".repeat(60)
        assertTrue(ReadBudget.charsPerToken(prose) >= 3.3)
        assertTrue(ReadBudget.charsPerToken(csv) < 2.5)
        val proseBudget = ReadBudget.characters(windowTokens = 4096, question = "q", text = prose)
        val csvBudget = ReadBudget.characters(windowTokens = 4096, question = "q", text = csv)
        assertTrue(csvBudget < proseBudget * 3 / 4)
    }

    @Test
    fun `a numbers-only CSV is budgeted at a character a token - three brains tokenizers measured one on fresh CSVs`() {
        // docs/evals/2026-11-14-read-blind/README.md, "The density constants on fresh text": sklearn's wine and
        // breast-cancer CSVs ran 1.00 to 1.003 characters a token on Qwen3.5, Gemma 4 and Mini.
        val numeric = "14.23,1.71,2.43,15.6,127,2.8,3.06,.28,2.29,5.64,1.04,3.92,1065,0\n".repeat(60)
        assertTrue(ReadBudget.charsPerToken(numeric) * 0.85 <= 1.0, "the budget's margin")
        assertTrue(ReadBudget.charsPerToken(numeric) >= 1.0)
    }

    @Test
    fun `the estimate is clamped to one to three and a half, and empty text is prose`() {
        assertEquals(3.5, ReadBudget.charsPerToken(""))
        assertEquals(3.5, ReadBudget.charsPerToken("abcdefghij ".repeat(500)))
        assertEquals(1.0, ReadBudget.charsPerToken("1234567890".repeat(100)))
    }

    @Test
    fun `letters outside Latin cost nearly a token each`() {
        val russian = "Паром уходит в девять ".repeat(60)
        val english = "The ferry leaves the pier at nine ".repeat(60)
        assertTrue(ReadBudget.charsPerToken(russian) < ReadBudget.charsPerToken(english))
    }

    @Test
    fun `a failed read says try again, a declined brain says it cannot read, and a cancel is not a decline`() {
        assertEquals(ReadFailureReply.TRY_AGAIN, ReadFailureReply.reply(IllegalStateException("boom")))
        assertEquals(ReadFailureReply.CANNOT_READ, ReadFailureReply.reply(CannotReadException()))
        assertEquals(ReadFailureReply.TRY_AGAIN, ReadFailureReply.reply(CancellationException("stop")))
    }

    @Test
    fun `a question in a dense script is costed at its own density, not as English`() {
        val english = "a".repeat(600)
        val dense = "読".repeat(600)
        assertTrue(ReadBudget.characters(3072, dense) < ReadBudget.characters(3072, english))
    }
}
