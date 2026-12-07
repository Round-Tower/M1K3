package app.m1k3.ai.domain.ai

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A pinned model is one exact file: fetched at one commit, of one size, with one hash.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07. Prior: none. Confidence 0.85: the pin's three
 * values were read from Hugging Face's API and a HEAD on the pinned address the same day, and
 * the size matches the file already on the Pixel.
 */
class ModelPinTest {
    private val litert = LlmModel.Gemma4_E2B_LiteRt

    @Test
    fun `Big's LiteRT file is pinned to a commit, a size and a hash`() {
        val pin = assertNotNull(litert.pin)
        assertTrue(Regex("[0-9a-f]{40}").matches(pin.revision), pin.revision)
        assertTrue(Regex("[0-9a-f]{64}").matches(pin.sha256), pin.sha256)
        assertTrue(pin.bytes >= litert.minFileSizeMb.toLong() * 1024 * 1024)
    }

    @Test
    fun `a pinned file one byte short is not the file`() {
        val pin = assertNotNull(litert.pin)
        assertTrue(litert.isWholeFile(pin.bytes))
        assertFalse(litert.isWholeFile(pin.bytes - 1))
        assertFalse(litert.isWholeFile(pin.bytes + 1))
        // The old rule passed anything over 2,300 MB: a download cut at 95% loaded and failed.
        assertFalse(litert.isWholeFile(litert.minFileSizeMb.toLong() * 1024 * 1024))
    }

    @Test
    fun `an unpinned model keeps its floor`() {
        val lil = LlmModel.Qwen35_2B
        assertEquals(null, lil.pin)
        val floor = lil.minFileSizeMb.toLong() * 1024 * 1024
        assertTrue(lil.isWholeFile(floor))
        assertTrue(lil.isWholeFile(floor + 123))
        assertFalse(lil.isWholeFile(floor - 1))
    }

    @Test
    fun `a pinned model is fetched at its commit, an unpinned one at main`() {
        assertEquals(litert.pin?.revision, litert.downloadRevision)
        assertEquals("main", LlmModel.Qwen35_2B.downloadRevision)
    }
}
