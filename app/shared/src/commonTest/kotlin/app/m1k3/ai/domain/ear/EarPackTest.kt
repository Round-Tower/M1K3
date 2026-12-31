package app.m1k3.ai.domain.ear

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.85. */
class EarPackTest {
    @Test
    fun `every file is pinned to one commit and a hash and its name carries the commit`() {
        for (file in EarPack.files) {
            assertTrue(file.url.startsWith("https://huggingface.co/TelegramMessenger/TinyASR/resolve/${EarPack.REVISION}/models/"), file.url)
            assertTrue(Regex("[0-9a-f]{64}").matches(file.sha256))
            assertTrue(EarPack.REVISION.take(8) in file.localName)
        }
        assertEquals("34 MB", EarPack.sizeLabel)
    }

    @Test
    fun `it listens in the phone's language where it knows it`() {
        assertEquals("es", EarPack.languageFor(listOf("es-ES")))
        assertEquals("pt", EarPack.languageFor(listOf("pt_BR")))
        assertEquals("en", EarPack.languageFor(listOf("en-IE", "es-ES")))
    }

    @Test
    fun `a phone in a language it does not know has no language for it, whatever comes second`() {
        // The phone's own recogniser may well know Irish or German: the ears must not take the listen from it.
        assertEquals(null, EarPack.languageFor(listOf("de-DE", "en-GB")))
        assertEquals(null, EarPack.languageFor(emptyList()))
    }
}
