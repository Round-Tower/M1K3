package app.m1k3.ai.domain.memory

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Memories screen's words: plain ones (the design doctrine's closed vocabulary, as
 * SettingsCopyTest holds Settings to), and true ones.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.8. Prior: none (new file).
 */
class MemoriesCopyTest {
    private val banned = listOf("model", "engine", "runtime", "tier", "eco", "embedding", "weights", "gguf", "llm", "token", "tokens", "prompt", "context")

    @Test
    fun `no word on the screen is an engineer's`() {
        val lines = MemoriesCopy.all + MemoriesCopy.savedLine("3 Dec") + MemoriesCopy.forgetBody("x") + MemoriesCopy.forgetLabel("x")
        for (text in lines) {
            assertTrue(text.isNotBlank())
            val words = text.lowercase().split(Regex("[^a-z0-9]+"))
            for (word in banned) assertTrue(word !in words, "\"$word\" in: $text")
        }
    }

    // The screen once said "memories build up as you chat". They never did, and they do not now.
    @Test
    fun `the screen promises only what is true - M1K3 keeps what it is asked to`() {
        assertTrue("only what you ask" in MemoriesCopy.INTRO)
        for (text in MemoriesCopy.all) {
            assertTrue("build up" !in text && "learns" !in text && "learned" !in text, text)
        }
    }

    @Test
    fun `a row says when it was kept and the question names what goes`() {
        assertEquals("Kept 3 Dec", MemoriesCopy.savedLine("3 Dec"))
        assertEquals("\"I'm vegetarian\" will be deleted. M1K3 will no longer know it.", MemoriesCopy.forgetBody("I'm vegetarian"))
        assertEquals("Forget: I'm vegetarian", MemoriesCopy.forgetLabel("I'm vegetarian"))
    }

    @Test
    fun `the screen says so when the brain in use does not answer with what is kept`() {
        assertEquals(
            "Mini is too small to use these when it answers. Big does. They are kept either way.",
            MemoriesCopy.unusedBy("Mini"),
        )
    }
}
