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
 * persona is held to 60 words, so the ask goes to the brain in a chat of its own, under a brief.
 * Confidence: 0.6.
 * Review: Kev + claude-fable-5.2, 2026-12-16 (second code review) — the header said the words "ride under the ask",
 * which the clean chat replaced. New here: an ask must name its subject (a chat of its own knows nothing of "this"),
 * software and plans are not pages, a quiz can be asked for as a thing to have, the budget never passes what the
 * window has left, and a page is cut by what it is, not by a closing html tag the briefs forbid.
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
    }

    // Second code review, 2026-12-16: 768 was given where the window had 536 left, and a long pasted ask with no
    // config came to 0 ("no words at all" to one engine).
    @Test
    fun `a page is never given more than its window has left - and with too little left the turn keeps its own budget`() {
        assertEquals(536, MakingAsk.budget(maxTokens = 768, windowTokens = 900, promptChars = 900))
        assertEquals(null, MakingAsk.budget(maxTokens = 0, windowTokens = 2048, promptChars = 9000))
        assertEquals(null, MakingAsk.budget(maxTokens = 768, windowTokens = 2048, promptChars = 5400))
        assertEquals(256, MakingAsk.budget(maxTokens = 768, windowTokens = 2048, promptChars = 5184))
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

    // Second code review, 2026-12-16: a page is written in a chat of its own, which knows nothing of the chat so far.
    // "Quiz me on this" there is a quiz on something made up, opened by itself. With no subject of its own an ask
    // is left to the plain turn, which has the chat.
    @Test
    fun `an ask that names no subject - or only points back at the chat - is not made in a chat of its own`() {
        for (said in listOf(
            "quiz me on this",
            "test me on it",
            "make flashcards for that",
            "give me flashcards",
            "make me a quiz",
            "test my knowledge",
            "can you test me on this later",
            "quiz me on what we just talked about",
            "make a study guide for the above",
            "make flashcards from my notes",
            "build me a website",
            "make a quiz with 5 questions",
            "write me a quiz please",
            "flashcards for these",
        )) {
            assertEquals(null, MakingAsk.kind(said), said)
        }
        for ((said, kind) in listOf(
            "make me a planets quiz" to MakingAsk.Kind.QUIZ,
            "test my knowledge of the solar system" to MakingAsk.Kind.QUIZ,
            "make a quiz that covers fractions" to MakingAsk.Kind.QUIZ,
            "make me a 5 question quiz on Rome" to MakingAsk.Kind.QUIZ,
            "build a bakery website" to MakingAsk.Kind.PAGE,
            "make a WW2 timeline" to MakingAsk.Kind.GUIDE,
        )) {
            assertEquals(kind, MakingAsk.kind(said), said)
        }
    }

    @Test
    fun `asking for software - a plan - or a recommendation is not asking for a page`() {
        for (said in listOf(
            // Made before the web was tried, these were an invented page where a search was wanted.
            "give me a website for learning Spanish",
            "give me some websites about birds",
            // Software, and a single question, are code and words: the plain turn's.
            "build a quiz app in Kotlin",
            "make a flashcard app",
            "write a quiz question about volcanoes",
            "make a flashcards generator for Anki",
            "write an html snippet for a button",
            // A plan is the person's own: a chat that knows nothing of it would make up its dates.
            "make a timeline for the project launch",
            "write a one-pager for our investors",
            "create a summary page in Notion",
        )) {
            assertEquals(null, MakingAsk.kind(said), said)
        }
    }

    // The page eval's own asks (tools/eval/android/fixtures/making.json, 15 of 15 on Big, run i-regression). The
    // rule was tightened after that run and the emulator could not be run again that day: these must read as they did.
    @Test
    fun `the asks the page eval was run on are read as they were when it ran`() {
        for ((said, kind) in listOf(
            "Build me a web page about my dog Biscuit" to MakingAsk.Kind.PAGE,
            "make a landing page for a bakery called Rise" to MakingAsk.Kind.PAGE,
            "Write me a simple HTML page with a recipe for pancakes" to MakingAsk.Kind.PAGE,
            "Can you build me a website for a cat cafe?" to MakingAsk.Kind.PAGE,
            "generate an html birthday card for Ann" to MakingAsk.Kind.PAGE,
            "Quiz me on the planets" to MakingAsk.Kind.QUIZ,
            "make me a quick quiz about the Roman Empire" to MakingAsk.Kind.QUIZ,
            "flashcards for common French verbs" to MakingAsk.Kind.CARDS,
            "make flashcards on the parts of a cell" to MakingAsk.Kind.CARDS,
            "make a cheat sheet for git" to MakingAsk.Kind.GUIDE,
            "Create a timeline of the space race" to MakingAsk.Kind.GUIDE,
            "make a one-pager comparing the sizes of the planets" to MakingAsk.Kind.GUIDE,
            "How do I make a website?" to null,
            "Write a Python function that reverses a string." to null,
            "I failed my quiz today" to null,
        )) {
            assertEquals(kind, MakingAsk.kind(said), said)
        }
    }

    // Third code review, 2026-12-16: any noun beside the thing passed for its subject, so a blog post ABOUT a website
    // and website COPY were pages, and a name for a quiz team was a quiz.
    @Test
    fun `the thing must be what is made - not what something else is about, and not a part of something else`() {
        for (said in listOf(
            "Write a blog post about building a website",
            "Give me a good name for my pub quiz team",
            "write a song about a website",
            "Create a checklist for launching a website",
            "Write website copy for my bakery",
            "Write a website privacy policy for my app",
            "write a quiz scoring function in Python",
            "build me a website with Next.js",
            "make a quiz in React about planets",
        )) {
            assertEquals(null, MakingAsk.kind(said), said)
        }
        for ((said, kind) in listOf(
            "make a set of flashcards on the bones of the hand" to MakingAsk.Kind.CARDS,
            "make a web page with a recipe for pancakes" to MakingAsk.Kind.PAGE,
            "make a quiz with 5 questions about Rome" to MakingAsk.Kind.QUIZ,
            "build a website to show off my paintings" to MakingAsk.Kind.PAGE,
        )) {
            assertEquals(kind, MakingAsk.kind(said), said)
        }
    }

    @Test
    fun `a greeting with a full stop or an exclamation after it does not hide the ask`() {
        assertEquals(MakingAsk.Kind.CARDS, MakingAsk.kind("Hi! Can you make flashcards for French verbs?"))
        assertEquals(MakingAsk.Kind.QUIZ, MakingAsk.kind("Hey Mike! quiz me on Rome"))
        assertEquals(MakingAsk.Kind.PAGE, MakingAsk.kind("OK. Make me a website about my dog"))
        assertEquals(MakingAsk.Kind.QUIZ, MakingAsk.kind("I want you to make a quiz on Rome"))
        assertEquals(MakingAsk.Kind.CARDS, MakingAsk.kind("Could you help me make flashcards for Spanish verbs"))
    }

    @Test
    fun `who it is for is not what it is about - and the person's own affairs are not a subject a chat of its own knows`() {
        for (said in listOf(
            "make me a quiz for fun",
            "make a quiz for my son",
            "make flashcards for tomorrow",
            "make a timeline of my career",
            "write a one-pager about our Q3 results",
            "I need flashcards for my exam",
        )) {
            assertEquals(null, MakingAsk.kind(said), said)
        }
        for ((said, kind) in listOf(
            "make a quiz for my son about dinosaurs" to MakingAsk.Kind.QUIZ,
            "give me flashcards for my biology test" to MakingAsk.Kind.CARDS,
            "test me on my times tables" to MakingAsk.Kind.QUIZ,
            "make a timeline of the last ice age" to MakingAsk.Kind.GUIDE,
            "quiz me on the last days of Pompeii" to MakingAsk.Kind.QUIZ,
            // A page about the person's own dog or band is theirs to ask for: the eval's first ask.
            "make a web page for my band" to MakingAsk.Kind.PAGE,
        )) {
            assertEquals(kind, MakingAsk.kind(said), said)
        }
        assertEquals(null, MakingAsk.kind("quiz me on the last one"))
    }

    // Third code review, 2026-12-16: a bare page was put in a shut block before it was asked whether it was cut,
    // and a shut block is "the brain's finished word": half a page opened by itself.
    @Test
    fun `a bare page that stops half way is put in a block that is left open - so it is still known to be cut`() {
        val half = "<header><h1>Biscuit</h1></header><section><h2>About</h2><p>A good"
        assertEquals("```html\n$half", MakingAsk.fenced(half))
        assertTrue(MakingAsk.cutShort(MakingAsk.fenced(half)))
        assertTrue(MakingAsk.saidCut(MakingAsk.finished(MakingAsk.fenced(half))))
    }

    @Test
    fun `words that stop in the middle are cut - though a paragraph is never left open`() {
        val midWord = "```html\n<h1>Biscuit</h1>\n<p>Biscuit is a golden retr"
        assertTrue(MakingAsk.cutShort(midWord))
        assertTrue(MakingAsk.cutShort(midWord, tokens = 1536, budget = 1536))
        // Even from an engine whose count says it stopped early (a person can stop an answer too).
        assertTrue(MakingAsk.cutShort(midWord, tokens = 40, budget = 1536))
        assertTrue(MakingAsk.cutShort("```html\n<h1>Biscuit</h1>\n<p>Biscuit is a golden retriever.</p>\n<img src", tokens = 40, budget = 1536))
        // A whole sentence at the end, inside its budget, is a page that ended untidily.
        assertFalse(MakingAsk.cutShort("```html\n<h1>Biscuit</h1>\n<p>Biscuit is a golden retriever.", tokens = 40, budget = 1536))
        // Run into the cap, even a whole sentence is where the room ran out.
        assertTrue(MakingAsk.cutShort("```html\n<h1>Biscuit</h1>\n<p>Biscuit is a golden retriever.", tokens = 1536, budget = 1536))
    }

    @Test
    fun `a quiz, cards or a guide can be asked for as a thing to have`() {
        for ((said, kind) in listOf(
            "can I have a quiz on fractions" to MakingAsk.Kind.QUIZ,
            "I want flashcards for chemistry" to MakingAsk.Kind.CARDS,
            "let's do a quiz about Rome" to MakingAsk.Kind.QUIZ,
            "I'd like a cheat sheet for git" to MakingAsk.Kind.GUIDE,
            "I\u2019d like to make a quiz about Rome" to MakingAsk.Kind.QUIZ,
        )) {
            assertEquals(kind, MakingAsk.kind(said), said)
        }
        // A website to have is one to be found, not written.
        for (said in listOf("I need a website for my business", "can I have a website about birds", "I want a quiz", "I want to know about quiz shows")) {
            assertEquals(null, MakingAsk.kind(said), said)
        }
    }

    @Test
    fun `a bare answer made of a quiz's or a card's own tags is put in a block too`() {
        assertTrue(MakingAsk.fenced("<details><summary>Front</summary><p>Back</p></details>").startsWith("```html\n<details>"))
        assertTrue(MakingAsk.fenced("<fieldset><legend>Q</legend></fieldset>").startsWith("```html\n"))
        assertTrue(MakingAsk.fenced("<aside><p>Remember.</p></aside>\n<dl><dt>a</dt><dd>b</dd></dl>").startsWith("```html\n"))
    }

    // Second code review, 2026-12-16: the briefs forbid <html>, so "it reached </html>" was never true of a page
    // written to one, and a whole page whose closing fence never came was called cut and not opened.
    @Test
    fun `a page written as a body and left with its fence open is whole when nothing in it is left open`() {
        val whole = "```html\n<header><h1>Rise</h1><p>Bread, daily.</p></header>\n<section><h2>Menu</h2><ul><li>Sourdough<li>Rye</ul></section>\n<footer>Open 7 to 3.</footer>"
        assertFalse(MakingAsk.cutShort(whole))
        // Its fence is shut for it, so it is a block like any other.
        assertEquals(whole + "\n```", MakingAsk.finished(whole))
        assertFalse(MakingAsk.saidCut(MakingAsk.finished(whole)))
        // Stopped inside a section, a tag or a word: cut.
        assertTrue(MakingAsk.cutShort("```html\n<header><h1>Rise</h1></header>\n<section><h2>Menu</h2><p>Sourdough and"))
        assertTrue(MakingAsk.cutShort("```html\n<header><h1>Rise</h1></header>\n<section><h2>Menu</h2></section>\n<fieldset><legend>Q</legend><label><input type=\"radio\" na"))
        assertTrue(MakingAsk.cutShort("```html\n<header><h1>Rise</h1></header>\n<section><h2>Menu</h2><p>Sourdough.</p>"))
        // A quiz that stopped between two questions is a shorter quiz, and opens.
        assertFalse(MakingAsk.cutShort("```html\n<h1>Quiz</h1>\n<fieldset><legend>Q</legend><label><input type=\"radio\" name=\"q1\"> A</label></fieldset>\n"))
    }

    @Test
    fun `a brain that stopped well inside its budget has said all it meant to - an untidy page is not a cut one`() {
        val untidy = "```html\n<div><h1>Rise</h1><p>Bread."
        assertTrue(MakingAsk.cutShort(untidy))
        assertTrue(MakingAsk.cutShort(untidy, tokens = 1500, budget = 1536))
        assertFalse(MakingAsk.cutShort(untidy, tokens = 300, budget = 1536))
        // An engine that under-counts its tokens is caught by the length of what it wrote.
        assertTrue(MakingAsk.cutShort("```html\n<div>" + "x".repeat(5000), tokens = 300, budget = 1536))
    }

    @Test
    fun `an answer that says its page was cut is known by it - the chat offers no Open on half a page`() {
        val said = MakingAsk.finished("```html\n<section><h1>Rise</h1>")
        assertTrue(MakingAsk.saidCut(said))
        assertFalse(MakingAsk.saidCut("```html\n<h1>Rise</h1>\n```"))
        assertFalse(MakingAsk.saidCut("${MakingAsk.CUT_SHORT} is what I say when a page is cut."))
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

    @Test
    fun `asks to make reads a doing word at the start, whatever is to be made`() {
        assertTrue(MakingAsk.asksToMake("Write me a snake game"))
        assertTrue(MakingAsk.asksToMake("Hey M1K3, can you build a calculator"))
        assertTrue(MakingAsk.asksToMake("Make a page about otters"))
        assertTrue(MakingAsk.asksToMake("I'd like a little game where a frog jumps"))
        assertTrue(MakingAsk.asksToMake("Can I have a tip calculator"))
        assertFalse(MakingAsk.asksToMake("How do I write a heading in HTML?"))
        assertFalse(MakingAsk.asksToMake("I built a website yesterday"))
        assertFalse(MakingAsk.asksToMake("Why is the sky blue?"))
    }
}
