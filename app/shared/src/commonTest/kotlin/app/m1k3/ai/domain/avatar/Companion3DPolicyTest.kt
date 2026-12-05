package app.m1k3.ai.domain.avatar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class Companion3DPolicyTest {
    private fun healthy() =
        Companion3DInputs(
            availableMemMb = 4096,
            isLowRamDevice = false,
            glesMajorVersion = 3,
            brainResident = true,
            userEnabled = true,
        )

    @Test
    fun `healthy device with resident brain shows 3D`() {
        assertEquals(Companion3DDecision.SHOW_3D, Companion3DPolicy.decide(healthy()))
    }

    @Test
    fun `user opt-out falls back to 2D`() {
        assertEquals(
            Companion3DDecision.FALLBACK_2D,
            Companion3DPolicy.decide(healthy().copy(userEnabled = false)),
        )
    }

    @Test
    fun `low-RAM device falls back to 2D`() {
        assertEquals(
            Companion3DDecision.FALLBACK_2D,
            Companion3DPolicy.decide(healthy().copy(isLowRamDevice = true)),
        )
    }

    @Test
    fun `GL ES below 3 falls back to 2D`() {
        assertEquals(
            Companion3DDecision.FALLBACK_2D,
            Companion3DPolicy.decide(healthy().copy(glesMajorVersion = 2)),
        )
    }

    @Test
    fun `brain not yet resident falls back to 2D (never GL during model load)`() {
        assertEquals(
            Companion3DDecision.FALLBACK_2D,
            Companion3DPolicy.decide(healthy().copy(brainResident = false)),
        )
    }

    @Test
    fun `insufficient free memory falls back to 2D`() {
        assertEquals(
            Companion3DDecision.FALLBACK_2D,
            Companion3DPolicy.decide(healthy().copy(availableMemMb = Companion3DPolicy.MIN_HEADROOM_MB - 1)),
        )
    }

    @Test
    fun `exactly the headroom floor shows 3D`() {
        assertEquals(
            Companion3DDecision.SHOW_3D,
            Companion3DPolicy.decide(healthy().copy(availableMemMb = Companion3DPolicy.MIN_HEADROOM_MB)),
        )
    }

    // ── the debug switch, for measuring what the fox costs on a real phone ──
    // 2026-12-05: Kev's Pixel 9a had about 0.7 GB available with a brain loaded, so the 2 GB
    // bar never let the fox show. Before the bar moves, the fox's cost has to be read off a phone.

    @Test
    fun `forcing the fox shows it on a phone the memory bar would refuse`() {
        val pixelWithBigLoaded = healthy().copy(availableMemMb = 700, forced = true)

        assertEquals(Companion3DDecision.SHOW_3D, Companion3DPolicy.decide(pixelWithBigLoaded))
    }

    @Test
    fun `forcing never starts the 3D view while a brain is still loading`() {
        // That co-start is what got the app killed in April; a debug switch must not bring it back.
        assertEquals(
            Companion3DDecision.FALLBACK_2D,
            Companion3DPolicy.decide(healthy().copy(brainResident = false, forced = true)),
        )
    }

    @Test
    fun `forcing cannot make a phone without GL 3 draw the fox`() {
        assertEquals(
            Companion3DDecision.FALLBACK_2D,
            Companion3DPolicy.decide(healthy().copy(glesMajorVersion = 2, forced = true)),
        )
    }

    @Test
    fun `forcing does not overrule a person who picked another face`() {
        assertEquals(
            Companion3DDecision.FALLBACK_2D,
            Companion3DPolicy.decide(healthy().copy(userEnabled = false, forced = true)),
        )
    }

    @Test
    fun `forcing does not put the fox on a low-RAM device`() {
        // The switch skips the memory READING. A low-RAM device is a class of phone, not a reading.
        assertEquals(
            Companion3DDecision.FALLBACK_2D,
            Companion3DPolicy.decide(healthy().copy(isLowRamDevice = true, forced = true)),
        )
    }

    @Test
    fun `the logged reason never disagrees with the decision`() {
        val flags = listOf(true, false)
        for (user in flags) for (lowRam in flags) for (brain in flags) for (forced in flags) {
            for (gles in listOf(2, 3)) for (mem in listOf(700, Companion3DPolicy.MIN_HEADROOM_MB, 4096)) {
                val inputs = Companion3DInputs(mem, lowRam, gles, brain, user, forced)
                val shows = Companion3DPolicy.decide(inputs) == Companion3DDecision.SHOW_3D

                assertEquals(shows, Companion3DPolicy.reason(inputs).startsWith("3D"), "$inputs")
                assertEquals(!shows, Companion3DPolicy.reason(inputs).startsWith("2D"), "$inputs")
            }
        }
    }

    @Test
    fun `the reason names the check that said no, with the numbers`() {
        val reason = Companion3DPolicy.reason(healthy().copy(availableMemMb = 700))

        assertTrue("700" in reason && "2048" in reason, reason)
        assertTrue(Companion3DPolicy.reason(healthy()).startsWith("3D"), Companion3DPolicy.reason(healthy()))
        assertTrue("forced" in Companion3DPolicy.reason(healthy().copy(availableMemMb = 700, forced = true)))
    }
}
