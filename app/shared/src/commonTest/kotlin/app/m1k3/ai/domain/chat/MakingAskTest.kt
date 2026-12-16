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

    // On the emulator a page ran to 92 lines and stopped at the tier's 768-token cap, half way down.
    @Test
    fun `a page is given the room its window has left - and never less than the turn already had`() {
        assertEquals(1536, MakingAsk.budget(maxTokens = 768, windowTokens = 2048, promptChars = 900))
        assertEquals(984, MakingAsk.budget(maxTokens = 768, windowTokens = 2048, promptChars = 3000))
        assertEquals(1536, MakingAsk.budget(maxTokens = 0, windowTokens = 4096, promptChars = 900))
        assertEquals(2048, MakingAsk.budget(maxTokens = 2048, windowTokens = 4096, promptChars = 900))
        assertEquals(836, MakingAsk.budget(maxTokens = 768, windowTokens = 900))
        assertEquals(768, MakingAsk.budget(maxTokens = 768, windowTokens = 900, promptChars = 900))
    }

    // Pre-push review, 2026-12-16: with no window known the sum came to 0, which one engine reads as "no words at all".
    @Test
    fun `with no window known there is no budget to give - the turn keeps its own`() {
        assertEquals(null, MakingAsk.budget(maxTokens = 768, windowTokens = null))
        assertEquals(null, MakingAsk.budget(maxTokens = 0, windowTokens = null))
    }

    // Pre-push review, 2026-12-16: these were all read as asks for a page.
    @Test
    fun `making something else with a page in it - or changing a page that exists - is not an ask for a page`() {
        for (said in listOf(
            "write a function that parses html",
            "make sure the html validates",
            "write a python script that scrapes a website",
            "make my website load faster",
            "write a test for the landing page",
            "create a regex to match html tags",
            "write an email about the new website",
        )) {
            assertFalse(MakingAsk.page(said), said)
        }
    }

    @Test
    fun `an answer that stopped before its page did is known for it`() {
        assertTrue(MakingAsk.cutShort("```html\n<!DOCTYPE html>\n<html><head><style>\nbody { color:"))
        assertTrue(MakingAsk.cutShort("Here you go:\n```html\n<html><body><h1>Rise</h1>"))
        assertFalse(MakingAsk.cutShort("```html\n<html><body>x</body></html>\n```\nThat's the page."))
        assertFalse(MakingAsk.cutShort("```html\n<html><body>x</body></html>"))
        assertFalse(MakingAsk.cutShort("I can't make that."))
        assertFalse(MakingAsk.cutShort("```python\nprint('hi')"))
        // A block that was shut is finished, with or without a closing html tag, and so is a page with a snippet after it.
        assertFalse(MakingAsk.cutShort("```html\n<h1>Rise</h1>\n<p>Bread.</p>\n```\nThat's the page."))
        assertFalse(MakingAsk.cutShort("```html\n<html><body>x</body></html>\n```\nTo change the colour:\n```html\n<h1 style=\"color:red\">\n```"))
    }

    @Test
    fun `a cut page is said to be cut - with its block shut so the words sit under it`() {
        val said = MakingAsk.finished("```html\n<html><body><h1>Rise</h1>")
        assertEquals("```html\n<html><body><h1>Rise</h1>\n```\n\n${MakingAsk.CUT_SHORT}", said)
        val whole = "```html\n<html><body>x</body></html>\n```\nThat's the page."
        assertEquals(whole, MakingAsk.finished(whole))
    }
}
