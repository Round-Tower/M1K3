package app.m1k3.ai.domain.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file)
 * Context: a voice turn on Kev's Pixel ran 250 tokens, about 19 s to write and a minute to say. A spoken
 * answer is asked for in a few sentences, capped, and a cut answer ends on a whole sentence.
 * Confidence: 0.8 on the rules; whether Big keeps to the clause is read off the phone's turn lines.
 */
class SpokenTurnTest {
    @Test
    fun `a spoken turn asks for a few sentences after the question`() {
        val asked = SpokenTurn.ask("what's the tallest mountain in Ireland")

        assertTrue(asked.startsWith("what's the tallest mountain in Ireland"))
        assertTrue(asked.endsWith(SpokenTurn.CLAUSE))
    }

    @Test
    fun `the clause is short and asks for no lists or links`() {
        assertTrue(SpokenTurn.CLAUSE.length < 120, "a turn clause, not a second system prompt")
        assertTrue("sentences" in SpokenTurn.CLAUSE)
    }

    @Test
    fun `the cap only ever lowers a turn's budget`() {
        assertEquals(SpokenTurn.MAX_TOKENS, SpokenTurn.cap(null))
        assertEquals(SpokenTurn.MAX_TOKENS, SpokenTurn.cap(1024))
        assertEquals(64, SpokenTurn.cap(64))
    }

    @Test
    fun `an answer cut off by the cap ends on its last whole sentence`() {
        val cut = "Carrauntoohil is the tallest. It stands at 1,039 metres. It sits in the Mac"

        assertEquals("Carrauntoohil is the tallest. It stands at 1,039 metres.", SpokenTurn.wholeSentences(cut))
    }

    @Test
    fun `an answer that finished is left alone`() {
        assertEquals("All done!", SpokenTurn.wholeSentences("All done!"))
        assertEquals("Is it? Yes.", SpokenTurn.wholeSentences("Is it? Yes."))
    }

    @Test
    fun `a cut answer with no whole sentence keeps what it has`() {
        // Better a fragment than silence.
        assertEquals("Carrauntoohil, at 1,039 metres, in the", SpokenTurn.wholeSentences("Carrauntoohil, at 1,039 metres, in the"))
    }

    @Test
    fun `a decimal point is not the end of a sentence`() {
        assertEquals("It is 3.5 km long.", SpokenTurn.wholeSentences("It is 3.5 km long. And then the"))
    }

    // Pre-push review of polish-2: GenerationConfigBuilder sends 0 ("engine decides"), which the cap
    // passed through, so the app's spoken turns were never capped.
    @Test
    fun `a budget of zero means the engine decides, and is capped too`() {
        assertEquals(SpokenTurn.MAX_TOKENS, SpokenTurn.cap(0))
        assertEquals(SpokenTurn.MAX_TOKENS, SpokenTurn.cap(-1))
    }

    @Test
    fun `an answer near the cap counts as cut, and so does a long one`() {
        assertTrue(SpokenTurn.ranIntoCap(tokens = 150, chars = 300, cap = 160))
        assertTrue(SpokenTurn.ranIntoCap(tokens = 40, chars = 600, cap = 160), "an engine that streams chunks under-counts")
        assertFalse(SpokenTurn.ranIntoCap(tokens = 60, chars = 250, cap = 160))
    }

    @Test
    fun `abbreviations are not sentence ends`() {
        assertEquals("I saw him.", SpokenTurn.wholeSentences("I saw him. Then Dr. Smith at the"))
        assertEquals("It's lovely.", SpokenTurn.wholeSentences("It's lovely. On St. Patrick's Day the"))
        assertEquals("Try fruit.", SpokenTurn.wholeSentences("Try fruit. Like apples, e.g. the"))
        assertEquals("I said no.", SpokenTurn.wholeSentences("I said no. And then"), "no. ends a sentence")
    }

    @Test
    fun `a list number is not a sentence end`() {
        assertEquals("Three places.", SpokenTurn.wholeSentences("Three places.\n1. Cork\n2. Kerry is"))
    }

    @Test
    fun `a bolded or bracketed end counts`() {
        assertEquals("**It is open.**", SpokenTurn.wholeSentences("**It is open.** And the"))
        assertEquals("_Yes._", SpokenTurn.wholeSentences("_Yes._ And"))
        assertEquals("**Done.**", SpokenTurn.wholeSentences("**Done.**"))
    }
}
