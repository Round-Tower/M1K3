package app.m1k3.ai.domain.recorder

/**
 * What it means for the recorder when its screen stops being shown. There are three cases, and
 * they are told apart by whether M1K3's own window is still in sight:
 *
 * - [STAYING]: the phone was turned. Nothing has been left; the recorder outlives it.
 * - [OUT_OF_SIGHT]: M1K3 itself went (Home, another app, the screen off). A recording carries
 *   on under its card.
 * - [CLOSED]: the person closed the recorder (Leave, Back) with M1K3 still in front. A recording
 *   stops and is kept: it never runs behind another of M1K3's screens.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file).
 * Context: Kev, 2026-12-09: "It does cancel when recording and M1K3 moved to the background";
 * then, "Yes pal, background recording is what I meant". The choice sat inside the screen's
 * Compose code, where nothing could test it; the pre-push read asked for it to be pulled out.
 * Confidence: 0.8 for the table. That Android reports "turning" and "in sight" as the screen
 * reads them is seen on the emulator only.
 */
enum class Leaving {
    STAYING,
    OUT_OF_SIGHT,
    CLOSED,
    ;

    companion object {
        /** M1K3's window has stopped being shown. */
        fun whenTheAppStops(turning: Boolean): Leaving = if (turning) STAYING else OUT_OF_SIGHT

        /** The recorder's screen has been taken down. */
        fun whenTheScreenGoes(
            turning: Boolean,
            appInSight: Boolean,
        ): Leaving =
            when {
                turning -> STAYING
                appInSight -> CLOSED
                else -> OUT_OF_SIGHT
            }
    }
}
