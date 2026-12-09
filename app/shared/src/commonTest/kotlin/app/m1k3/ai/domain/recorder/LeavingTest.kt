package app.m1k3.ai.domain.recorder

import kotlin.test.Test
import kotlin.test.assertEquals

class LeavingTest {
    @Test
    fun `a turn of the phone leaves nothing`() {
        assertEquals(Leaving.STAYING, Leaving.whenTheAppStops(turning = true))
        assertEquals(Leaving.STAYING, Leaving.whenTheScreenGoes(turning = true, appInSight = true))
        assertEquals(Leaving.STAYING, Leaving.whenTheScreenGoes(turning = true, appInSight = false))
    }

    @Test
    fun `M1K3 going out of sight is not the person closing the recorder`() {
        assertEquals(Leaving.OUT_OF_SIGHT, Leaving.whenTheAppStops(turning = false))
    }

    @Test
    fun `the screen taken down with M1K3 still in front is the person closing it`() {
        assertEquals(Leaving.CLOSED, Leaving.whenTheScreenGoes(turning = false, appInSight = true))
    }

    @Test
    fun `the screen taken down behind the person's back is only out of sight`() {
        // The phone reclaiming the window while M1K3 is in the background: the recording under its card goes on.
        assertEquals(Leaving.OUT_OF_SIGHT, Leaving.whenTheScreenGoes(turning = false, appInSight = false))
    }
}
