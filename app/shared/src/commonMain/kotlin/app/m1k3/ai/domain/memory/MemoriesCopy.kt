package app.m1k3.ai.domain.memory

/**
 * The Memories screen's words.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.75 (the words are mine; Kev has not
 * read them on a phone). Prior: none (new file). The screen used to say "memories build up as you
 * chat", which was never true on the phone: nothing wrote one.
 */
object MemoriesCopy {
    const val TITLE = "Memories"
    const val INTRO = "M1K3 remembers only what you ask it to. Say \"remember that…\" in a chat, or add one here."
    const val ADD_HINT = "Add something to remember"
    const val ADD = "Add"
    const val FILTER_HINT = "Find a memory"
    const val KEPT = "Kept"
    const val EMPTY = "Nothing kept yet"
    const val EMPTY_DETAIL = "What you ask M1K3 to remember shows here, and rides along when you chat."
    const val NO_MATCH = "Nothing found"
    const val NO_MATCH_DETAIL = "Try another word."
    const val FORGET = "Forget"
    const val FORGET_TITLE = "Forget this?"
    const val CANCEL = "Cancel"
    const val FAILED = "Memories could not be read or changed just now. Nothing was lost; try again."

    /** Every fixed line, for the vocabulary test. */
    val all: List<String> =
        listOf(TITLE, INTRO, ADD_HINT, ADD, FILTER_HINT, KEPT, EMPTY, EMPTY_DETAIL, NO_MATCH, NO_MATCH_DETAIL, FORGET, FORGET_TITLE, CANCEL, FAILED)

    /** Under a memory: when it was kept, in the phone's wording of the date. */
    fun savedLine(dateText: String): String = "Kept $dateText"

    fun forgetBody(text: String): String = "\"$text\" will be deleted. M1K3 will no longer know it."

    /**
     * Shown when the brain in use does not carry memories ([MemoryRide]): the list is still true,
     * but nothing in it reaches an answer until a brain that can use it is picked.
     */
    fun unusedBy(brain: String): String = "$brain is too small to use these when it answers. Big does. They are kept either way."

    /** What the delete button is called for someone who cannot see which row it is on. */
    fun forgetLabel(text: String): String = "$FORGET: $text"
}
