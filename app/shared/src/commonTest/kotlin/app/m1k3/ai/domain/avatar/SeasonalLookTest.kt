package app.m1k3.ai.domain.avatar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file; the dates are the Mac's, macos/Sources/M1K3Avatar/SeasonalLook.swift).
 * Context: M1K3 Home, for Christmas (Kev: "deeply integrate M1K3 into my Android device for
 * Christmas"). The Mac's Christmas look runs 2 December to 7 January; Android's pixel face wears a
 * hat for the same days. Only Christmas so far.
 * Confidence: 0.9.
 */
class SeasonalLookTest {
    @Test
    fun `christmas runs from the second of December to Twelfth Night, as on the Mac`() {
        assertNull(SeasonalLook.on(month = 12, day = 1))
        assertEquals(SeasonalLook.CHRISTMAS, SeasonalLook.on(month = 12, day = 2))
        assertEquals(SeasonalLook.CHRISTMAS, SeasonalLook.on(month = 12, day = 25))
        assertEquals(SeasonalLook.CHRISTMAS, SeasonalLook.on(month = 1, day = 7))
        assertNull(SeasonalLook.on(month = 1, day = 8))
        assertNull(SeasonalLook.on(month = 7, day = 14))
    }

    @Test
    fun `the hat fits the face's width and has a brim, a body and a bobble`() {
        val hat = SeasonalLook.CHRISTMAS.hat
        assertTrue(hat.all { it.col in 0 until PixelFace.COLS && it.row in 0 until SeasonalLook.HAT_ROWS })
        assertTrue(hat.any { it.trim && it.row == SeasonalLook.HAT_ROWS - 1 }, "a white brim on the bottom row")
        assertTrue(hat.any { !it.trim }, "a red body")
        assertTrue(hat.any { it.trim && it.row == 0 }, "a white bobble on top")
    }
}
