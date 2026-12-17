package app.m1k3.ai.domain.avatar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * Review: Kev + claude-opus-5.5, 2026-12-17 — the fox's way back after a short reading is pinned.
 * Prior: Unknown (the file was unsigned).
 */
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
            Companion3DPolicy.decide(healthy().copy(availableMemMb = Companion3DPolicy.barMb(healthy()) - 1)),
        )
    }

    @Test
    fun `exactly the headroom floor shows 3D`() {
        assertEquals(
            Companion3DDecision.SHOW_3D,
            Companion3DPolicy.decide(healthy().copy(availableMemMb = Companion3DPolicy.barMb(healthy()))),
        )
    }

    // ── the bar, measured (Kev + claude-opus-5.5, 2026-12-05) ──
    // Read off Kev's Pixel 9a's own log with Big loaded: the forced fox cost about 120-135 MB, and
    // the worst moment (fox plus a whole turn) fell from 583 MB free to 219 MB, Android's
    // low-memory line being 216 MB. Nothing was killed. The bar is that line plus 500 MB.

    @Test
    fun `the bar is the phone's own low-memory line plus room for the fox and a turn`() {
        assertEquals(716L, Companion3DPolicy.barMb(healthy().copy(lowMemoryLineMb = 216)))
        assertEquals(1_000L, Companion3DPolicy.barMb(healthy().copy(lowMemoryLineMb = 500)))
    }

    @Test
    fun `a Pixel with Big loaded shows the fox when it has the room, and not when it does not`() {
        val pixel = healthy().copy(lowMemoryLineMb = 216)
        assertEquals(Companion3DDecision.SHOW_3D, Companion3DPolicy.decide(pixel.copy(availableMemMb = 756)))
        assertEquals(Companion3DDecision.FALLBACK_2D, Companion3DPolicy.decide(pixel.copy(availableMemMb = 643)))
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
            for (gles in listOf(2, 3)) for (mem in listOf(700L, Companion3DPolicy.barMb(healthy()), 4096L)) {
                val inputs = Companion3DInputs(mem, lowRam, gles, brain, user, forced)
                val shows = Companion3DPolicy.decide(inputs) == Companion3DDecision.SHOW_3D

                assertEquals(shows, Companion3DPolicy.reason(inputs).startsWith("3D"), "$inputs")
                assertEquals(!shows, Companion3DPolicy.reason(inputs).startsWith("2D"), "$inputs")
            }
        }
    }

    @Test
    fun `the reason names the check that said no, with the numbers`() {
        val reason = Companion3DPolicy.reason(healthy().copy(availableMemMb = 700, lowMemoryLineMb = 216))

        assertTrue("700" in reason && "716" in reason, reason)
        assertTrue(Companion3DPolicy.reason(healthy()).startsWith("3D"), Companion3DPolicy.reason(healthy()))
        assertTrue("forced" in Companion3DPolicy.reason(healthy().copy(availableMemMb = 700, forced = true)))
    }

    // Kev's Pixel, 15 to 17 Dec: the reading after a brain loads ran 267 to 1,045 MB against a 716 MB bar,
    // so the face changed between the fox and the stand-in from one screen to the next (Kev + claude-opus-5.5).
    @Test
    fun `once memory said no, the fox needs room to spare before it comes back`() {
        val pixel = healthy().copy(lowMemoryLineMb = 216)
        val bar = Companion3DPolicy.barMb(pixel)

        assertEquals(Companion3DDecision.SHOW_3D, Companion3DPolicy.decide(pixel.copy(availableMemMb = bar + 50)))
        assertEquals(Companion3DDecision.FALLBACK_2D, Companion3DPolicy.decide(pixel.copy(availableMemMb = bar + 50, shortBefore = true)))
        assertEquals(
            Companion3DDecision.SHOW_3D,
            Companion3DPolicy.decide(pixel.copy(availableMemMb = bar + Companion3DPolicy.RISE_MB, shortBefore = true)),
        )
    }

    @Test
    fun `short of memory is said only when memory was the reason`() {
        val short = healthy().copy(availableMemMb = 300)

        assertTrue(Companion3DPolicy.shortOfMemory(short))
        assertTrue(!Companion3DPolicy.shortOfMemory(healthy()))
        assertTrue(!Companion3DPolicy.shortOfMemory(short.copy(brainResident = false)), "no brain yet is not a reading")
        assertTrue(!Companion3DPolicy.shortOfMemory(short.copy(userEnabled = false)))
        assertTrue(!Companion3DPolicy.shortOfMemory(short.copy(forced = true)))
    }

    @Test
    fun `the reason and the decision agree after a short reading too`() {
        for (mem in listOf(700L, 800L, 900L, 4096L)) {
            val inputs = healthy().copy(availableMemMb = mem, lowMemoryLineMb = 216, shortBefore = true)
            val shows = Companion3DPolicy.decide(inputs) == Companion3DDecision.SHOW_3D
            assertEquals(shows, Companion3DPolicy.reason(inputs).startsWith("3D"), Companion3DPolicy.reason(inputs))
        }
    }

    // Code review, 2026-12-17: the memory of a short reading never cleared, so after one dip the bar to KEEP the fox
    // was 866 too, and the face flipped around 866 as it had around 716. It clears once the fox shows.
    // Final review of #995: and it is set only once the fox has shown in this process. The first reading after a brain
    // loads is the lowest (267 MB in Kev's log): remembered then, a phone settling at 716 to 866 never saw the fox.
    @Test
    fun `a short reading is remembered only after the fox has shown, until it shows again`() {
        val pixel = healthy().copy(lowMemoryLineMb = 216)

        val neverShown = Companion3DPolicy.nextShortBefore(pixel.copy(availableMemMb = 267), foxShown = false)
        assertTrue(!neverShown, "never shown: not held against it")
        assertTrue(Companion3DPolicy.nextShortBefore(pixel.copy(availableMemMb = 600), foxShown = true), "shown, then short: remembered")
        assertTrue(Companion3DPolicy.nextShortBefore(pixel.copy(availableMemMb = 800, shortBefore = true), foxShown = true), "not yet back")
        val back = Companion3DPolicy.nextShortBefore(pixel.copy(availableMemMb = 900, shortBefore = true), foxShown = true)
        assertTrue(!back, "back: cleared")
        assertTrue(
            Companion3DPolicy.nextShortBefore(pixel.copy(availableMemMb = 900, shortBefore = true, brainResident = false), foxShown = true),
            "no brain yet says nothing about memory: kept",
        )
    }
}
