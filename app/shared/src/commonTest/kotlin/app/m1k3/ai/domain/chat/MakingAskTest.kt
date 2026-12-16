package app.m1k3.ai.domain.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file).
 * Context: Kev: "Coding also has not been worked on for Android, and we have a good
 * implementation on iOS to draw from". On the Mac "build me a website" went from 0 of 4 to 4 of 4
 * on a small brain once it was told to write the page as one complete html block. The phone's
 * persona is held to 60 words, so here the words ride under the ask, and only under such an ask.
 * Confidence: 0.6.
 */
class MakingAskTest {
    @Test
    fun `asking for a web page to be made is a making ask`() {
        for (said in listOf(
            "Build me a website about my dog",
            "make a web page for my band",
            "can you create a landing page for a bakery?",
            "Write me a simple HTML page with a recipe on it",
            "code me a tiny webpage that says hello",
            "please design a homepage for a cat cafe",
            "knock up a one page site for the club",
            "generate an html birthday card for Ann",
        )) {
            assertTrue(MakingAsk.page(said), said)
        }
    }

    @Test
    fun `a question about pages - or a page that is only mentioned - is not`() {
        for (said in listOf(
            "How do I make a website?",
            "what makes a good landing page",
            "which website builder is best",
            "Is html a programming language?",
            "my website is down, why",
            "open bbc.co.uk",
            "write a poem about the web",
            "Summarise this web page for me",
            "I built a website last year",
            "make me a sandwich",
            "don't build me a website",
        )) {
            assertFalse(MakingAsk.page(said), said)
        }
    }

    @Test
    fun `the brain is told how under the ask - and nothing is added to any other message`() {
        val asked = MakingAsk.ask("Build me a website about my dog")
        assertTrue(asked.startsWith("Build me a website about my dog\n\n("))
        assertTrue("```html" in asked)
        assertEquals("What is the capital of Australia?", MakingAsk.ask("What is the capital of Australia?"))
    }
}
