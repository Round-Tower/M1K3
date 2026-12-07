package app.m1k3.ai.domain.home

import app.m1k3.ai.domain.ai.M1K3Tier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-07
 * Prior: none (new file).
 * Context: Kev, 2026-12-07: "Go for the Context Intelligence". The home runs in its own process
 * and never holds the brain, so it could not say whether an ask would be answered at once or
 * after a load. The brain's process leaves its process id beside the settings while the brain is
 * in memory; the home believes it only while that very process is alive.
 * Confidence: 0.85 (pure). No seconds are promised: a load after a reboot reads 2.6 GB cold.
 */
class BrainPresenceTest {
    @Test
    fun `the brain is awake while the process that said so is alive`() {
        assertEquals(BrainPresence.State.AWAKE, BrainPresence.state(markerPid = 4242, mainPids = setOf(4242)))
    }

    @Test
    fun `a marker left by a process that has died is a brain asleep`() {
        assertEquals(BrainPresence.State.ASLEEP, BrainPresence.state(markerPid = 4242, mainPids = emptySet()))
        // The app came back as a new process, with no brain loaded yet.
        assertEquals(BrainPresence.State.ASLEEP, BrainPresence.state(markerPid = 4242, mainPids = setOf(5151)))
    }

    @Test
    fun `no marker is a brain asleep`() {
        assertEquals(BrainPresence.State.ASLEEP, BrainPresence.state(markerPid = null, mainPids = setOf(4242)))
    }

    @Test
    fun `the row names the brain and says what an ask will meet`() {
        assertEquals("Big, awake", BrainPresence.line("big", BrainPresence.State.AWAKE))
        assertEquals("Mini, asleep: it wakes when you ask", BrainPresence.line("mini", BrainPresence.State.ASLEEP))
        assertEquals("Lil, awake", BrainPresence.line(BrainPresence.tierKeyOf(M1K3Tier.Lil), BrainPresence.State.AWAKE))
    }

    @Test
    fun `a phone that has not chosen a brain yet has no row`() {
        assertNull(BrainPresence.line(null, BrainPresence.State.ASLEEP))
        assertNull(BrainPresence.line("huge", BrainPresence.State.AWAKE))
    }

    @Test
    fun `the marker is a process id or nothing`() {
        assertEquals(4242, BrainPresence.pidFrom("4242"))
        assertNull(BrainPresence.pidFrom(null))
        assertNull(BrainPresence.pidFrom(""))
        assertNull(BrainPresence.pidFrom("-1"))
        assertNull(BrainPresence.pidFrom("4242; rm"))
    }
}
