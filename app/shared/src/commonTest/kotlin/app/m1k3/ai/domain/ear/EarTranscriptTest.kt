package app.m1k3.ai.domain.ear

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The events are in the shapes tinyasr.h gives, and the first test's are ones the library really sent (Mac, 2026-12-31).
 * Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.85.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (asking recordings) — the words' times.
 */
class EarTranscriptTest {
    private fun words(vararg said: String) = said.joinToString(",", "[", "]") { """{"text":"$it","start":0.5,"end":0.9}""" }

    private fun partial(
        open: String,
        tail: String = "[]",
    ) = """[{"type":"partial","open":$open,"tail":$tail}]"""

    @Test
    fun `words still open replace the ones before them`() {
        val heard = EarTranscript()
        heard.hear(partial(words("What"), words("is")))
        assertEquals("What is", heard.text)
        heard.hear(partial(words("What", "is", "the"), words("time?")))
        assertEquals("What is the time?", heard.text)
    }

    @Test
    fun `committed words stay and later open words follow them`() {
        val heard = EarTranscript()
        heard.hear(partial(words("Hello,")))
        heard.hear("""[{"type":"commit","words":${words("Hello,", "Mike.")}},{"type":"partial","open":${words("What")},"tail":[]}]""")
        assertEquals("Hello, Mike. What", heard.text)
        heard.hear("""[{"type":"commit","words":${words("What", "now?")}}]""")
        assertEquals("Hello, Mike. What now?", heard.text)
    }

    @Test
    fun `a replacement takes the place of everything committed`() {
        val heard = EarTranscript()
        heard.hear("""[{"type":"commit","words":${words("oat", "milt")}}]""")
        heard.hear("""[{"type":"replace","words":${words("Oat", "milk.")}}]""")
        assertEquals("Oat milk.", heard.text)
    }

    // The library ends a pause it expects to go on with "...": read as a full stop, voice mode would cut in.
    @Test
    fun `dots that mean the speaker goes on are not shown as an ending`() {
        val heard = EarTranscript()
        heard.hear(partial(words("Remind", "me", "to...")))
        assertEquals("Remind me to", heard.text)
        heard.hear(partial(words("Remind", "me", "to…")))
        assertEquals("Remind me to", heard.text)
        // And when the listen ends there (tinyasr.h: "its last word ends '...'").
        heard.hear("""[{"type":"commit","words":${words("Remind", "me", "to...")}},{"type":"eou","at":3.1,"p":0.2}]""")
        assertEquals("Remind me to", heard.text)
    }

    @Test
    fun `the end of a turn is a likely one, with words heard`() {
        val heard = EarTranscript()
        heard.hear("""[{"type":"eou","at":3.1,"p":0.93}]""")
        assertFalse(heard.turnEnded, "nothing was said")
        heard.hear(partial(words("Set", "a...")) .dropLast(1) + """,{"type":"eou","at":3.1,"p":0.2}]""")
        assertFalse(heard.turnEnded)
        heard.hear("""[{"type":"commit","words":${words("Yes.")}},{"type":"eou","at":3.1,"p":0.93}]""")
        assertTrue(heard.turnEnded)
        val short = EarTranscript()
        short.hear("""[{"type":"eou","at":0.6,"p":0.9},{"type":"commit","words":${words("Yes.")}}]""")
        assertTrue(short.turnEnded, "the end can come before the words")
        // They went on after all.
        heard.hear(partial(words("And")))
        assertFalse(heard.turnEnded)
    }

    @Test
    fun `quotes, accents and escapes come through`() {
        val heard = EarTranscript()
        heard.hear("""[{"type":"commit","words":[{"text":"¿Qué","start":0,"end":1},{"text":"\"mañana\"?","start":1,"end":2}]}]""")
        assertEquals("¿Qué \"mañana\"?", heard.text)
    }

    @Test
    fun `an event it does not know is passed over, and nothing at all changes nothing`() {
        val heard = EarTranscript()
        heard.hear("""[{"type":"commit","words":${words("Hi.")}}]""")
        heard.hear("""[{"type":"weather","words":${words("rain")}}]""")
        heard.hear("[]")
        heard.hear("")
        assertEquals("Hi.", heard.text)
    }

    @Test
    fun `a whole recording is its parts in order`() {
        val heard = EarTranscript.whole("[${words("I", "need", "oat", "milk.")},${words("And", "bread.")}]")
        assertEquals("I need oat milk. And bread.", heard.text)
        assertEquals(List(6) { 500 }, heard.starts)
        assertEquals(listOf(1_250, 1_250, -1), EarTranscript.whole("""[[{"text":"New York","start":1.25,"end":2},{"text":"now"}]]""").starts)
        assertEquals("", EarTranscript.whole("[]").text)
        assertEquals("", EarTranscript.whole("[[]]").text)
        assertFailsWith<IllegalArgumentException> { EarTranscript.whole("not json") }
    }
}
