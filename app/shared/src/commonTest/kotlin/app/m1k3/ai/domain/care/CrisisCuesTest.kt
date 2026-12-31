package app.m1k3.ai.domain.care

import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * What a message is turned into before the phrases are tried on it.
 *
 * Signed: Kev + claude-sonnet-5-6, 2026-12-31, Confidence 0.85. Prior: none (new file).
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
}
