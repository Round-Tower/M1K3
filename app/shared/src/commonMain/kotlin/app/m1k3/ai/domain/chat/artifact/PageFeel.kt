// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file).
// Context: Kev: "please don't forget ear cons, and haptics for these also - they should feel alive". A page M1K3
// wrote is sealed: no script, no bridge, so nothing in it can call the app. This is how a tap in one is still felt.
// Confidence: 0.6. The rules are tested; that the WebView asks again for the same address on a second card or a
// second wrong answer was NOT so on the emulator (it asks once an address), so each card and each answer has its
// own. Signals were read from the log there; nothing has been felt or heard on a phone.
package app.m1k3.ai.domain.chat.artifact

import app.m1k3.ai.domain.sound.Touch

/**
 * How a tap inside a sealed page reaches the app, so it can be felt and heard.
 *
 * The app's own sheet ([ArtifactHouseStyle]) has rules that come to apply only when something is done: an answer
 * ticked, a card opened, the last question answered. Each such rule sets a background picture at an address in
 * the scheme [SCHEME]. No picture is there: the view is asked for it, reads which signal it is ([signal]), plays
 * that [Touch], and answers with nothing. The CSP lets a picture be asked for at that scheme and at no network
 * address, and the view never passes the request on.
 *
 * What a page can do with this is bounded on purpose. The page is untrusted, and could carry such an address of its
 * own: it would get one of six sounds, only within [Gate.WINDOW_MS] of a touch on the page, and at most
 * [Gate.PER_TOUCH] times a touch. Nothing is sent anywhere, and nothing about the page reaches the app but which of
 * the six it was.
 */
object PageFeel {
    const val SCHEME = "m1k3-felt"

    /** The most questions, cards or lines the sheet gives an address of its own. */
    const val SLOTS = 12

    /** The most answers to a question that each get an address of their own. */
    const val ANSWERS = 4

    private val numbered = mapOf("right" to Touch.PAGE_RIGHT, "wrong" to Touch.PAGE_NOT_QUITE, "turn" to Touch.PAGE_TURN, "tick" to Touch.PAGE_TICK)
    private val bare = mapOf("finished" to Touch.PAGE_FINISHED, "perfect" to Touch.PAGE_PERFECT)
    private val address = Regex("""^$SCHEME:([a-z]+)(?:/(\d{1,2}))?$""")

    /** A wrong answer's address counts every answer of every question. */
    private const val WRONG_SLOTS = SLOTS * ANSWERS

    /** The address the sheet asks for when [word] happens, at [slot] for the numbered ones. */
    fun url(
        word: String,
        slot: Int? = null,
    ): String = "$SCHEME:$word" + (slot?.let { "/$it" } ?: "")

    /** The touch [url] stands for, or null when it is not exactly one of the sheet's own addresses. */
    fun signal(url: String): Touch? {
        val match = address.matchEntire(url) ?: return null
        val word = match.groupValues[1]
        val slot = match.groupValues[2]
        return if (slot.isEmpty()) bare[word] else numbered[word]?.takeIf { slot.toInt() in 1..(if (word == "wrong") WRONG_SLOTS else SLOTS) }
    }

    private val rank = listOf(Touch.PAGE_TICK, Touch.PAGE_TURN, Touch.PAGE_NOT_QUITE, Touch.PAGE_RIGHT, Touch.PAGE_FINISHED, Touch.PAGE_PERFECT)

    /** One tap can raise several signals (the last right answer is also the end, and a perfect score): the one that is played. */
    fun strongest(signals: List<Touch>): Touch? = signals.maxByOrNull { rank.indexOf(it) }

    /** Signals raised by one tap arrive within this of each other, and are played as one ([strongest]). */
    const val GATHER_MS = 90L

    /** Whether a signal counts: only just after a touch on the page, and only a few a touch. Not thread-safe: one thread's. */
    class Gate {
        private var touchedAt = Long.MIN_VALUE
        private var used = 0

        fun touched(nowMs: Long) {
            touchedAt = nowMs
            used = 0
        }

        fun allows(nowMs: Long): Boolean {
            if (touchedAt == Long.MIN_VALUE || nowMs - touchedAt !in 0..WINDOW_MS || used >= PER_TOUCH) return false
            used++
            return true
        }

        companion object {
            const val WINDOW_MS = 1_500L
            const val PER_TOUCH = 3
        }
    }
}
