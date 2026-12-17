package app.m1k3.ai.domain.stt

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-17
 * Prior: none (new file).
 * Context: Kev, asked whether M1K3 should warn or refuse when speech can only be recognised over the network:
 * "M1K3 should warn on network voice".
 * Confidence: 0.85.
 */
class SpeechWhereTest {
    @Test
    fun `speech may use the network only on the phone's default recogniser without the offline ask`() {
        assertTrue(SpeechWhere.mayUseNetwork(onDevice = false, offlineOnly = false))
        assertTrue(SpeechWhere.mayUseNetwork(onDevice = null, offlineOnly = false))
        assertFalse(SpeechWhere.mayUseNetwork(onDevice = true, offlineOnly = false), "the phone's own recogniser")
        assertFalse(SpeechWhere.mayUseNetwork(onDevice = false, offlineOnly = true), "asked to stay offline")
    }

    @Test
    fun `the warning is short and plain`() {
        assertTrue(SpeechWhere.NOTICE.split(" ").size <= 16, SpeechWhere.NOTICE)
        assertTrue("internet" in SpeechWhere.NOTICE, SpeechWhere.NOTICE)
    }
}
