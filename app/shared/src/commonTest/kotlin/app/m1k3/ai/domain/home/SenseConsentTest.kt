package app.m1k3.ai.domain.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: the Mac's context-tools rule (macos/docs/CONTEXT_TOOLS_PLAN.md): every sense is off until
 * switched on in M1K3, and the system's grant is asked only after that. A grant given some other time
 * (or left over) does not switch a sense on.
 * Confidence: 0.9.
 */
class SenseConsentTest {
    @Test
    fun `every sense starts off`() {
        Sense.entries.forEach { assertEquals(SenseState.OFF, SenseConsent.state(switchedOn = false, granted = false)) }
    }

    @Test
    fun `a grant alone does not switch a sense on`() {
        assertEquals(SenseState.OFF, SenseConsent.state(switchedOn = false, granted = true))
        assertFalse(SenseConsent.reads(SenseConsent.state(switchedOn = false, granted = true)))
    }

    @Test
    fun `switched on without the grant waits for it`() {
        assertEquals(SenseState.NEEDS_GRANT, SenseConsent.state(switchedOn = true, granted = false))
        assertFalse(SenseConsent.reads(SenseState.NEEDS_GRANT))
    }

    @Test
    fun `switched on and granted reads`() {
        assertEquals(SenseState.ON, SenseConsent.state(switchedOn = true, granted = true))
        assertTrue(SenseConsent.reads(SenseState.ON))
    }
}
