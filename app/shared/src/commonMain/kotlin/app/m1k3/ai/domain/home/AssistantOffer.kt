package app.m1k3.ai.domain.home

/**
 * The offer to make M1K3 the phone's assistant app, and its words. As the assistant, the phone's
 * own trigger (hold the power button, or swipe up from a bottom corner, as the phone is set)
 * opens M1K3's voice mode, listening.
 *
 * Android does not let an app ask for this role the way it asks for the home: the person picks
 * it under "Default digital assistant app" in the phone's settings. So the offer is a card, a
 * sheet with the steps in the phone's own words, and a door that opens the settings page the
 * picker is on. [STEPS] were read off Android 16's settings on the emulator; another phone
 * maker's page may word them differently, which is why they name what to look for.
 *
 * When the picker is used, Android warns that an assistant "will be able to read information
 * about apps in use ... including information visible on your screen". M1K3 takes none of it
 * ([PRIVACY]): it has no service that receives the screen, and it reads nothing off the launch.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07
 * Prior: none (new file).
 * Context: Kev, 2026-12-07: "we need the open to make M1K3 the default assistant on device - a
 * prompt, a nice modal with steps, and an open settings directly onto the default assistant
 * selector ... push to talk would be awesome".
 * Confidence: 0.75. The rule is tested and the path was walked on the emulator (Android 16); the
 * cadence is the home offer's and is unmeasured. Not seen on a phone.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 (night) — read off Kev's Pixel 9a (Android 17) with
 * M1K3 already its assistant: `power_button_long_press` was 1 (the power menu), SystemUI
 * reported the corner swipe off, and the gesture he had tried (Kev: "Gemini still seems to load
 * on long press of home") was Circle to Search, which is not an assistant trigger. M1K3's entry
 * was right; the sheet stopped at "choose M1K3". It now says what to switch on ([GESTURES]).
 * The two labels are Android's own strings; Kev has not yet confirmed them on his phone.
 * Confidence 0.7.
 */
object AssistantOffer {
    const val TITLE = "Make M1K3 your assistant"
    const val DETAIL = "Call your phone's assistant and M1K3 listens, from any screen."
    const val YES = "Show me how"
    const val NO = "Not now"

    /** The door's label: the sheet's button, named in the first step. */
    const val OPEN = "Open assistant settings"

    /** One step: [name] is the thing to look for on the phone, which the sheet makes stand out. */
    data class Step(
        val lead: String,
        val name: String,
        val tail: String,
    ) {
        val text: String get() = lead + name + tail
    }

    val STEPS: List<Step> =
        listOf(
            Step("Tap ", OPEN, ", below."),
            Step("Tap ", "Default digital assistant app", "."),
            Step("Choose ", "M1K3", ", then OK."),
        )

    /** The sheet's two small headings, and what sits under each. */
    const val THEN = "Then"
    const val AFTER =
        "Call the assistant as your phone is set to: hold the power button, or swipe up from a bottom corner. " +
            "M1K3 opens listening and hears when you stop."

    /**
     * What to do when neither trigger opens M1K3, which is how Kev's Pixel 9a (Android 17) came:
     * power held for the power menu, the corner swipe off. The switches are named by their
     * Android labels, to be searched for in Settings: the path to them moves between versions.
     * And the gesture that looks like the assistant but is not.
     */
    const val IF_NOT = "If neither opens M1K3"
    const val GESTURES =
        "Your phone may have both switched off. In Settings, search for \"Press & hold power button\" and choose Digital assistant, " +
            "or search for \"Swipe to invoke assistant\" and switch it on. " +
            "Holding the bar at the bottom of the screen is Google's own search: it never opens an assistant, M1K3 or any other."

    const val TAKES = "What M1K3 takes"
    const val PRIVACY =
        "Android will warn that an assistant can read your screen. M1K3 takes nothing from it. " +
            "You can switch off \"Use text from screen\" and \"Use screenshot\" on that page."

    /** Settings' row once it is the assistant. */
    const val IS_ASSISTANT = "M1K3 is your assistant"
    const val IS_ASSISTANT_DETAIL = "Call the phone's assistant and M1K3 listens. Tap to see how."

    /**
     * Whether the card shows. [isAssistant] is null on a phone that cannot say who its assistant
     * is (before Android 10): the card stays away there and Settings keeps the row. One offer at
     * a time: while the home's is showing ([homeOffered]) this one waits, and it waits out the
     * day the home's was last answered ([homeAskedDay]), so the two are never asked back to
     * back. The cadence is the home offer's ([HomeNudge]): from the second visit, a week after a
     * no, three noes in all. A no is "Not now", or the steps opened and closed without M1K3
     * being chosen ([closedSteps]).
     */
    fun shows(
        isAssistant: Boolean?,
        homeOffered: Boolean,
        opens: Int,
        seen: HomeNudge.Seen,
        today: Long,
        homeAskedDay: Long? = null,
    ): Boolean {
        if (isAssistant != false || homeOffered || homeAskedDay == today) return false
        return HomeNudge.shows(isHome = false, seen = seen.copy(opens = opens), today = today)
    }

    /** "Not now" on [today]. A second one the same day is the same answer, not another. */
    fun declined(
        seen: HomeNudge.Seen,
        today: Long,
    ): HomeNudge.Seen = if (seen.lastAskDay == today) seen else HomeNudge.declined(seen, today)

    /** The steps were closed on [today]: a no, unless M1K3 is the assistant now. */
    fun closedSteps(
        isAssistant: Boolean?,
        seen: HomeNudge.Seen,
        today: Long,
    ): HomeNudge.Seen = if (isAssistant == true) seen else declined(seen, today)
}
