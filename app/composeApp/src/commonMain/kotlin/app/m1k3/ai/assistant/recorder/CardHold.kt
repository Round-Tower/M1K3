package app.m1k3.ai.assistant.recorder

/**
 * Whether the phone is holding the microphone open for a recording that has gone out of sight:
 * its card is up, or has been asked for and is on its way.
 *
 * "On its way" matters because the card goes up a moment after it is asked for: a person who
 * presses Record and then Home at once would otherwise find the recording stopped. If the card
 * is then refused, whoever asked says so ([refused]) and the recording is let go.
 *
 * Each card says who it is ([up], [gone]), so a goodbye from an earlier recording's card,
 * arriving late, takes nothing from the one that followed it.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file).
 * Context: the pre-push read of recording out of sight (Kev: "Yes pal, background recording is
 * what I meant") found Record-then-Home stopping the recording, and one static flag shared by
 * every card.
 * Confidence: 0.75. The rules are tested; the Android service that calls them is not.
 */
class CardHold {
    @Volatile
    private var asked = false

    @Volatile
    private var card: Any? = null

    val holds: Boolean get() = asked || card != null

    /** A card has been asked for. */
    fun asked() {
        asked = true
    }

    /** The card that was asked for will not come. */
    fun refused() {
        asked = false
    }

    /** [by] has its card up. */
    fun up(by: Any) {
        card = by
        asked = false
    }

    /**
     * [by]'s card has gone. True when that leaves nothing holding the microphone open, which is
     * when a recording out of sight must be let go.
     */
    fun gone(by: Any): Boolean {
        if (card === by) card = null
        return !holds
    }
}
