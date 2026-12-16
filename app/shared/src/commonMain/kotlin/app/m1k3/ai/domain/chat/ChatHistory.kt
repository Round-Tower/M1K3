package app.m1k3.ai.domain.chat

/**
 * What of the chat so far is said back to the brain as its own earlier turns: the last
 * [EXCHANGES] plain exchanges of this sitting, the person's ask and M1K3's answer.
 *
 * Before this a turn carried one line of the person's recent asks ("Recent topics discussed: ...")
 * and never an answer, so M1K3 could not see what it had just said. That rule was written for a
 * 270M model; Big follows a conversation, measured in `tools/eval/android/fixtures/multi-turn.json`.
 *
 * What is kept is deliberately narrow (a challenger read of a wider first design, 2026-12-15):
 * - **Plain turns only.** An answer built from a web search, a page, a tool, or a fixed reply is
 *   never kept: said back in M1K3's own voice it would be trusted text beside the person's notes
 *   and memories (ADR 0006), and a refusal said back teaches the next turn to refuse.
 * - **Only in memory, for this sitting.** Nothing is read back from the saved chat, which does
 *   not record how a turn was answered. A new chat, or the app reopened, starts with nothing said.
 * - **It rides plain turns only** (the caller's rule): a turn that searches or offers a tool
 *   carries no earlier answer, so a remembered fact an answer used cannot reach a tool (ADR 0012).
 * - **Cut and defanged.** An ask is at most [ASK_MAX] characters and an answer [ANSWER_MAX], cut
 *   back to a sentence; angle brackets are replaced, so nothing kept can write a turn marker.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-15. Prior: none (new file).
 * Confidence: 0.7. The rules are tested; what it does to answers is the eval's
 * (docs/evals/2026-12-15-multi-turn).
 */
class ChatHistory {
    data class Turn(
        val fromUser: Boolean,
        val text: String,
    )

    private val kept = ArrayDeque<Pair<String, String>>()

    /** Whether memories rode the newest kept exchange ([lastCarried]). */
    private var carried = false

    /** A finished turn: kept only when it was answered plainly ([route] is the turn's log word). */
    fun note(
        asked: String,
        answered: String,
        route: String,
        /** Whether what the person asked M1K3 to remember rode this turn: a follow-up to it carries the same. */
        carriedMemories: Boolean = false,
    ) {
        if (route != PLAIN) return
        val ask = defang(asked).trim().take(ASK_MAX).trim()
        val answer = toSentence(defang(answered).trim())
        if (ask.isEmpty() || answer.isEmpty() || answered.trim() == PersonaLeakGuard.REFUSAL) return
        kept.addLast(ask to answer)
        carried = carriedMemories
        while (kept.size > EXCHANGES) kept.removeFirst()
    }

    /** The turns to put ahead of the question, oldest first. */
    fun turns(): List<Turn> = kept.flatMap { (asked, answered) -> listOf(Turn(fromUser = true, text = asked), Turn(fromUser = false, text = answered)) }

    /** The person's last ask that rides as a turn, or null when nothing is kept. */
    fun lastAsk(): String? = kept.lastOrNull()?.first

    /** Whether memories rode that ask. Not read back from its words: "Something quicker?" says nothing of the person, and carried. */
    fun lastCarried(): Boolean = kept.isNotEmpty() && carried

    /** Another chat is on screen: nothing of the last one is said in it. */
    fun clear() {
        kept.clear()
        carried = false
    }

    private fun defang(text: String): String = text.replace('<', '‹').replace('>', '›')

    /** [text] within [ANSWER_MAX], ending on its last whole sentence when it had to be cut. */
    private fun toSentence(text: String): String {
        if (text.length <= ANSWER_MAX) return text
        val cut = text.take(ANSWER_MAX)
        val end = cut.lastIndexOfAny(charArrayOf('.', '!', '?'))
        return if (end >= SENTENCE_MIN) cut.take(end + 1) else cut.trim()
    }

    companion object {
        const val EXCHANGES = 2
        const val ASK_MAX = 200
        const val ANSWER_MAX = 400
        private const val SENTENCE_MIN = 80
        private const val PLAIN = "plain"
    }
}

/**
 * The chat so far given as [turns], in place of the one line of earlier topics the context
 * carried ("Recent topics discussed: ..."): told both, Big answered a follow-up with "I don't
 * recall us discussing black cats". The rest of the context (notes, what Home showed) is kept.
 * The line goes even when there are no turns yet: alone it read as "Yeah, I remember you asking
 * about dinner" (docs/evals/2026-12-15-multi-turn). Kev + claude-opus-5.5, 2026-12-15.
 */
fun EnrichedContext.saidAsTurns(turns: List<ChatHistory.Turn>): EnrichedContext {
    val topics = conversationHistory?.trim().orEmpty()
    val rest =
        if (topics.isEmpty()) {
            context
        } else {
            context.replaceFirst(topics, "").replace(Regex("\\n{3,}"), "\n\n").trim()
        }
    return copy(context = rest, conversationHistory = null, hasConversationHistory = false, historyTurns = turns)
}
