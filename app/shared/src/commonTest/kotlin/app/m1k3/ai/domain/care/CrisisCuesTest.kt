package app.m1k3.ai.domain.care

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/*
 * What a message is turned into before the phrases are tried on it.
 *
 * Signed: Kev + claude-sonnet-5-6, 2026-12-31, Confidence 0.85. Prior: none (new file).
 * Review: Kev + claude-sonnet-5-6, 2026-12-31: the game pattern and its words. Confidence unchanged.
 */
class CrisisCuesTest {
    @Test
    fun `tidying lowercases, keeps one space between words and straightens apostrophes`() {
        assertEquals(" i don’t know ".replace('’', '\''), CrisisCues.tidy("  I Don’t\n\n know "))
    }

    @Test
    fun `the English spellings are made plain`() {
        assertEquals(" i want to die ", CrisisCues.english(CrisisCues.tidy("I just wanna dieee")))
        assertEquals(" kill myself ", CrisisCues.english(CrisisCues.tidy("um kms")))
    }

    @Test
    fun `a figure of speech is cut before the phrases are tried`() {
        assertEquals("   ", CrisisCues.removing(CrisisCues.figures, " die of laughing "))
    }

    // The one pattern open at both ends reads long unpunctuated text over and over: not tried without its words.
    @Test
    fun `the game pattern is tried only where one of its words is`() {
        val game = CrisisCues.figures.last()
        // The words are read off this; a change to them on the Mac has to be made in [CrisisCues.worthTrying] too.
        assertTrue("(respawn|bonfire|checkpoint|valorant|elden ring|(reset|restart) the level)" in game.pattern)
        assertFalse(CrisisCues.worthTrying(game, " i want to die " + "word ".repeat(800)))
        for (word in listOf("respawn", "bonfire", "checkpoint", "valorant", "elden ring", "reset the level", "restart the level")) {
            assertTrue(CrisisCues.worthTrying(game, " then $word "), word)
            assertEquals(" a. . ", CrisisCues.removing(CrisisCues.figures, " a. die at the $word. "), word)
        }
    }
}
