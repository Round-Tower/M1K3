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

    // Kev, 2026-12-16: "this could be a really nice feature for interactive learning, visualization, and
    // content summarisation". A quiz, a set of flashcards and a guide are pages too, each with a brief of its own.
    @Test
    fun `a quiz, flashcards and a guide are each asked for in their own words`() {
        for (said in listOf("Quiz me on the planets", "quiz me about Irish history please", "make me a quiz on photosynthesis", "test me on my times tables", "Can you write a quick quiz about volcanoes?", "give me a quiz on world capitals")) {
            assertEquals(MakingAsk.Kind.QUIZ, MakingAsk.kind(said), said)
        }
        for (said in listOf("flashcards for French verbs", "make flashcards on the bones of the hand", "Create some flash cards about the periodic table", "give me flashcards for my biology test")) {
            assertEquals(MakingAsk.Kind.CARDS, MakingAsk.kind(said), said)
        }
        for (said in listOf("make a cheat sheet for git", "study guide for the French Revolution", "Create a timeline of the space race", "write me a one-pager on sourdough", "build an explainer about how vaccines work", "make a revision sheet for trigonometry")) {
            assertEquals(MakingAsk.Kind.GUIDE, MakingAsk.kind(said), said)
        }
        assertEquals(MakingAsk.Kind.PAGE, MakingAsk.kind("Build me a website about my dog"))
    }

    @Test
    fun `talk about a quiz or a set of cards is not an ask for one`() {
        for (said in listOf(
            "I failed my quiz today",
            "how do I make flashcards that stick",
            "what is a cheat sheet",
            "is a pub quiz on tonight",
            "what's the timeline for the release",
            "don't quiz me on this",
            "the quiz was hard",
            "who invented flashcards",
            "write a function that shuffles flashcards",
            "test the login page",
            "What is the capital of Australia?",
        )) {
            assertEquals(null, MakingAsk.kind(said), said)
        }
    }

    @Test
    fun `every brief asks for a page's body in one block - and for no styling, picture or script`() {
        for (kind in MakingAsk.Kind.entries) {
            val brief = MakingAsk.brief(kind)
            for (told in listOf("```html", "no <html>, <head> or <style>", "no CSS", "no images", "no scripts")) {
                assertTrue(told in brief, "$kind: $told")
            }
        }
        assertTrue("<section>" in MakingAsk.brief(MakingAsk.Kind.PAGE))
        // A quiz marks itself by the app's sheet, from value="right" on the right answer (ArtifactHouseStyle).
        assertTrue("value=\"right\"" in MakingAsk.brief(MakingAsk.Kind.QUIZ) && "<fieldset>" in MakingAsk.brief(MakingAsk.Kind.QUIZ))
        assertTrue("<details><summary>" in MakingAsk.brief(MakingAsk.Kind.CARDS))
        assertTrue("<progress" in MakingAsk.brief(MakingAsk.Kind.GUIDE) && "<time>" in MakingAsk.brief(MakingAsk.Kind.GUIDE))
    }

    @Test
    fun `a page written bare is put in a block - an answer with a block, or with no page, is left alone`() {
        assertEquals("```html\n<header><h1>Rise</h1></header>\n<section><h2>Menu</h2></section>\n```", MakingAsk.fenced("<header><h1>Rise</h1></header>\n<section><h2>Menu</h2></section>\n"))
        val blocked = "```html\n<h1>Rise</h1>\n```"
        assertEquals(blocked, MakingAsk.fenced(blocked))
        assertEquals("I can't make that.", MakingAsk.fenced("I can't make that."))
        assertEquals("2 < 3 and 4 > 1", MakingAsk.fenced("2 < 3 and 4 > 1"))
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
