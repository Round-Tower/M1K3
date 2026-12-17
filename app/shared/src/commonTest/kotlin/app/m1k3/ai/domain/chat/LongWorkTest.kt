package app.m1k3.ai.domain.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Work that takes a minute is said to, before it starts (Kev, testing build 19: "heads up when M1K3 is working or
 * starting something long form - voice announcement of coding tasks").
 */
class LongWorkTest {
    @Test
    fun `a page, a quiz, cards or a guide is long work, named for what it makes`() {
        assertEquals(LongWork.Kind.PAGE, LongWork.of("Build me a web page about my dog"))
        assertEquals(LongWork.Kind.QUIZ, LongWork.of("Quiz me on the planets"))
        assertEquals(LongWork.Kind.CARDS, LongWork.of("Make me flashcards on French verbs"))
        assertEquals(LongWork.Kind.GUIDE, LongWork.of("Make me a study guide on the water cycle"))
    }

    @Test
    fun `code asked to be made is long work`() {
        assertEquals(LongWork.Kind.CODE, LongWork.of("Write me a snake game"))
        assertEquals(LongWork.Kind.CODE, LongWork.of("Can you code a calculator app"))
        assertEquals(LongWork.Kind.CODE, LongWork.of("Write a Python script that renames my photos"))
    }

    @Test
    fun `a short thing to write, or a question about code, is not`() {
        assertNull(LongWork.of("Write me a poem about cats"))
        assertNull(LongWork.of("Make a joke about Mondays"))
        assertNull(LongWork.of("How do I write a for loop in Python?"))
        assertNull(LongWork.of("What time is it?"))
    }

    @Test
    fun `the heads-up says what is being made and that it takes a minute`() {
        assertEquals("Making your page now. It takes a minute or so.", LongWork.headsUp(LongWork.Kind.PAGE))
        assertEquals("Writing your quiz now. It takes a minute or so.", LongWork.headsUp(LongWork.Kind.QUIZ))
        assertEquals("Making your cards now. It takes a minute or so.", LongWork.headsUp(LongWork.Kind.CARDS))
        assertEquals("Writing your guide now. It takes a minute or so.", LongWork.headsUp(LongWork.Kind.GUIDE))
        assertEquals("Writing the code now. It takes a minute or so.", LongWork.headsUp(LongWork.Kind.CODE))
    }

    @Test
    fun `the background card says what is being made, and what is ready`() {
        assertEquals("Writing your page…", LongWork.working(LongWork.Kind.PAGE))
        assertEquals("Writing the code…", LongWork.working(LongWork.Kind.CODE))
        assertEquals("Your page is ready", LongWork.ready(LongWork.Kind.PAGE))
        assertEquals("Your quiz is ready", LongWork.ready(LongWork.Kind.QUIZ))
        assertEquals("Your cards are ready", LongWork.ready(LongWork.Kind.CARDS))
        assertEquals("Your code is ready", LongWork.ready(LongWork.Kind.CODE))
    }
}
