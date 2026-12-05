package app.m1k3.ai.domain.stt

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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

    // #945's follow-up (pre-push review finding 7): a cancel's ERROR_CLIENT can reach the next
    // listen's listener, which session numbers cannot tell apart. Kev + claude-opus-5.5, 2026-12-05.
    @Test
    fun `a client error before ready, on a listen started over a cancel, is the cancel's echo`() {
        assertTrue(SttErrorPolicy.isCancelEcho(5, readyYet = false, msSinceCancel = 200, echoesDropped = 0))
    }

    @Test
    fun `anything else is a real error`() {
        assertFalse(SttErrorPolicy.isCancelEcho(5, readyYet = true, msSinceCancel = 200, echoesDropped = 0), "after ready")
        assertFalse(SttErrorPolicy.isCancelEcho(5, readyYet = false, msSinceCancel = null, echoesDropped = 0), "no cancel before")
        assertFalse(SttErrorPolicy.isCancelEcho(5, readyYet = false, msSinceCancel = 200, echoesDropped = 1), "only one echo")
        assertFalse(SttErrorPolicy.isCancelEcho(8, readyYet = false, msSinceCancel = 200, echoesDropped = 0), "busy is real")
        assertFalse(SttErrorPolicy.isCancelEcho(5, readyYet = false, msSinceCancel = 5_000, echoesDropped = 0), "a cancel long ago")
    }
}
