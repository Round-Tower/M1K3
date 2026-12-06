package app.m1k3.ai.domain.home

/**
 * How M1K3 Home hands an ask to the chat: an intent to [ENTRY], a non-exported
 * alias of MainActivity, with the text in [EXTRA_TEXT]. Only M1K3's own
 * processes can start the alias, so only they can put words in the chat this way.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: M1K3 Home (Kev picked "one field": Enter with no app match asks M1K3). The ask opens the
 * app's chat rather than a second chat on the home screen: two chats on one brain wipe each other
 * on a brain switch and stop each other's answers (challenger pass, 2026-12-06).
 * Confidence: 0.85.
 */
object HomeAsk {
    const val ENTRY = "app.m1k3.ai.assistant.HomeAsk"
    const val EXTRA_TEXT = "app.m1k3.extra.HOME_ASK_TEXT"
    const val EXTRA_FACTS = "app.m1k3.extra.HOME_ASK_FACTS"

    /** The home's facts for this turn (TurnFacts), only through [ENTRY]; else null. */
    fun factsFrom(
        component: String?,
        facts: String?,
    ): String? = facts?.takeIf { component == ENTRY && it.isNotBlank() }

    /** The asked text, trimmed, when [component] (the started class) is [ENTRY]; else null. */
    fun textFrom(
        component: String?,
        text: String?,
    ): String? = text?.trim()?.takeIf { component == ENTRY && it.isNotEmpty() }
}
