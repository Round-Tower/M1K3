package app.m1k3.ai.domain.launch

/**
 * Text another app hands to M1K3. There are two ways in: Share (Android's SEND), and "Ask M1K3" in the menu
 * that comes up over a text selection in any app (Android's PROCESS_TEXT, since Android 6).
 *
 * Whichever way it came, it is another app's text, not the person's own words. It is asked as it stands
 * and answered, and nothing more: no tool runs from it, no page is made from it, its links are not tapped
 * and it is never kept as a memory (the chat's `ownWords = false`). M1K3 hands nothing back to the app it
 * came from, so a selection in a text field is never replaced.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file; the SEND reading was `MainActivity`'s).
 * Context: Kev, 2026-12-16: "any new android apis you think would add to the application".
 * Confidence: 0.75. The reading is tested ([SharedInTest]); the menu entry is a phone check.
 */
object SharedIn {
    const val SEND = "android.intent.action.SEND"
    const val PROCESS_TEXT = "android.intent.action.PROCESS_TEXT"
    const val PLAIN_TEXT = "text/plain"

    /**
     * The most of another app's text M1K3 takes: about what a brain on a phone can read in one go. Android
     * lets an app hand over about a megabyte, which would stall the brain and all be kept in the chat.
     */
    const val MAX_CHARS = 8_000

    /** Ends a text that was cut at [MAX_CHARS], so the person and the brain both see it is not the whole. */
    const val CUT_MARK = " […]"

    /**
     * The text a launch carries, or null: [sent] is Share's (`EXTRA_TEXT`), [selected] is the selection
     * menu's (`EXTRA_PROCESS_TEXT`). Each way in reads its own and no other, plain text only, and blank
     * is nothing. A text longer than [MAX_CHARS] is cut there and marked.
     */
    fun text(
        action: String?,
        mimeType: String?,
        sent: String?,
        selected: CharSequence?,
    ): String? {
        if (mimeType != PLAIN_TEXT) return null
        val text =
            when (action) {
                SEND -> sent
                PROCESS_TEXT -> selected?.toString()
                else -> null
            }
        return text?.takeIf { it.isNotBlank() }?.let(::cut)
    }

    private fun cut(text: String): String {
        if (text.length <= MAX_CHARS) return text
        // Not through the middle of an emoji (two units long): half of one is drawn as a broken character.
        val end = if (text[MAX_CHARS - 1].isHighSurrogate()) MAX_CHARS - 1 else MAX_CHARS
        return text.take(end) + CUT_MARK
    }
}
