package app.m1k3.ai.domain.stt

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file)
 * Context: the Pixel's mic ended in "Recognition error (11)" a few seconds into every use.
 * Confidence: 0.85
 */
class SttErrorPolicyTest {
    @Test
    fun `a lost connection to the recogniser is retried, not shown`() {
        assertEquals(SttErrorKind.RECONNECT, SttErrorPolicy.kind(11))
        assertEquals(SttErrorKind.RECONNECT, SttErrorPolicy.kind(8)) // busy
        assertEquals(SttErrorKind.RECONNECT, SttErrorPolicy.kind(5)) // client
    }

    @Test
    fun `hearing nothing is silence, not a failure`() {
        assertEquals(SttErrorKind.SILENCE, SttErrorPolicy.kind(6))
        assertEquals(SttErrorKind.SILENCE, SttErrorPolicy.kind(7))
    }

    @Test
    fun `a missing permission or language is final`() {
        assertEquals(SttErrorKind.FATAL, SttErrorPolicy.kind(9))
        assertEquals(SttErrorKind.FATAL, SttErrorPolicy.kind(12))
        assertEquals(SttErrorKind.FATAL, SttErrorPolicy.kind(13))
        assertEquals(SttErrorKind.FATAL, SttErrorPolicy.kind(3))
    }

    @Test
    fun `network trouble is its own kind`() {
        assertEquals(SttErrorKind.NETWORK, SttErrorPolicy.kind(1))
        assertEquals(SttErrorKind.NETWORK, SttErrorPolicy.kind(2))
        assertEquals(SttErrorKind.NETWORK, SttErrorPolicy.kind(10))
    }

    @Test
    fun `every message is plain words with the code for the log`() {
        assertEquals("The speech service dropped out", SttErrorPolicy.message(11))
        assertEquals("Microphone permission required", SttErrorPolicy.message(9))
        assertTrue(SttErrorPolicy.message(99).contains("99"))
        assertEquals("server_disconnected", SttErrorPolicy.name(11))
    }
}
