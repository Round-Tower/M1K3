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

    @Test
    fun `only a missing language sends a listen from the phone's own recogniser to the default`() {
        assertTrue(SttErrorPolicy.onDeviceLacksLanguage(12)) // language not supported
        assertTrue(SttErrorPolicy.onDeviceLacksLanguage(13)) // language pack not installed
        for (code in listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 14, 15)) {
            assertFalse(SttErrorPolicy.onDeviceLacksLanguage(code), "code $code")
        }
    }

    // From the pre-push review, 2026-12-09: with only the two language codes, a phone whose own
    // recogniser is broken some other way lost voice input altogether, where its default had worked.

    private fun leaves(
        code: Int,
        everReady: Boolean = false,
        heard: Boolean = false,
        retriesLeft: Boolean = false,
    ) = SttErrorPolicy.leavesOnDevice(code, everReady = everReady, heard = heard, retriesLeft = retriesLeft)

    @Test
    fun `a missing language leaves the phone's own recogniser whenever it is said`() {
        assertTrue(leaves(12, everReady = true, heard = true, retriesLeft = true))
        assertTrue(leaves(13))
    }

    @Test
    fun `a recogniser that has never once been ready gives way when it fails outright`() {
        assertTrue(leaves(3)) // audio
        assertTrue(leaves(11)) // dropped, and its one retry is spent
        assertTrue(leaves(2)) // "network", from a recogniser that should have none
    }

    @Test
    fun `it is given its one retry first`() {
        assertFalse(leaves(11, retriesLeft = true))
        assertFalse(leaves(8, retriesLeft = true))
    }

    @Test
    fun `one that has worked on this phone keeps its place through a later failure`() {
        assertFalse(leaves(11, everReady = true))
        assertFalse(leaves(3, everReady = true))
    }

    @Test
    fun `hearing nothing, a missing permission and words already heard move nothing`() {
        assertFalse(leaves(6))
        assertFalse(leaves(7))
        // The default recogniser would say the same, and the phone would be left on it for good.
        assertFalse(leaves(9))
        assertFalse(leaves(11, heard = true))
    }

    // Kev's Pixel, 2026-12-17: the phone's default recogniser listened, perhaps over the network. A listen asks
    // it to stay offline; where it cannot (no offline pack, or it needs the network), it is asked again without.
    @Test
    fun `a default recogniser that cannot listen offline is asked again without, before anything is heard`() {
        // Once it has heard words offline here, only the language and network codes say it cannot.
        assertTrue(drops(code = 13, everHeard = true))
        assertTrue(drops(code = 12, everHeard = true))
        assertTrue(drops(code = 2, everHeard = true))
        assertFalse(drops(code = 7, everHeard = true), "hearing nothing is not a refusal")
        // Never once heard words offline (final review of #995: a recogniser with no pack may say "ready" and then
        // hear nothing, for good), hearing nothing says it cannot.
        assertTrue(drops(code = 7, everHeard = false))
        assertTrue(drops(code = 6, everHeard = false))
        // The bot's review of #995: a busy or dropped service is not "cannot listen offline". It is retried with the
        // offline ask still on; only once its retries are spent, never having heard a word offline, is it asked
        // without (else a phone whose "no pack" is a dropped service would never hear at all).
        assertFalse(drops(code = 8, everHeard = false), "busy")
        assertFalse(drops(code = 5, everHeard = false), "client")
        assertFalse(drops(code = 11, everHeard = false), "service dropped, with a retry to come")
        assertTrue(drops(code = 11, everHeard = false, retriesLeft = false), "service dropped, retries spent")
        assertFalse(drops(code = 11, everHeard = true, retriesLeft = false), "one that has heard words offline keeps it")
        assertFalse(drops(code = 3, everHeard = false), "the microphone failed")
        assertFalse(drops(code = 9, everHeard = false), "nor is a missing permission")
        assertFalse(drops(code = 2, heard = true, everHeard = false), "words heard are kept instead")
    }

    private fun drops(
        code: Int,
        heard: Boolean = false,
        everHeard: Boolean,
        retriesLeft: Boolean = true,
    ) = SttErrorPolicy.dropsOfflineOnly(code = code, heard = heard, everHeard = everHeard, retriesLeft = retriesLeft)
}
