package app.m1k3.ai.domain.chat

/**
 * How long the person likes M1K3's answers: their pick in Settings and at first run.
 *
 * The pick is a few words under the question, the way a voice turn's is ([app.m1k3.ai.domain.voice.SpokenTurn]),
 * and for [SHORT] a cap on the answer. It is not a sentence in the persona: that is held to 60
 * words, and one sentence added there changed the tone of every answer.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-15. Prior: none (new file).
 * Context: Kev: "a setting / onboarding step with our user context - user name, a little about
 * them, and chat output style".
 * Confidence: 0.6. The rules are tested; the two clauses' wording is scored in
 * docs/evals/2026-12-15-multi-turn (one run each on the emulator), not heard on a phone.
 */
enum class AnswerStyle(
    /** What is saved. */
    val key: String,
    val displayName: String,
    /** One line under the picker. */
    val footer: String,
    private val clause: String?,
) {
    SHORT(
        key = "short",
        displayName = "Short",
        footer = "A couple of sentences, and the quickest to arrive.",
        clause = "(Keep it short: two or three sentences.)",
    ),
    BALANCED(
        key = "balanced",
        displayName = "Balanced",
        footer = "As long as the question needs.",
        clause = null,
    ),
    DETAILED(
        key = "detailed",
        displayName = "Detailed",
        footer = "Room to explain. Longer answers take longer to write.",
        clause = "(Take the room to explain it properly, with an example where one helps.)",
    ),
    ;

    /** The question as the brain reads it: the pick's words under it, if it has any. */
    fun ask(question: String): String =
        clause?.takeIf { question.trim().let { it.endsWith("?") || it.split(Regex("\\s+")).size >= CLAUSE_MIN_WORDS } }?.let { "$question\n\n$it" } ?: question

    /** The turn's token budget under this pick: [SHORT] is held to [SHORT_MAX_TOKENS]; the others leave [maxTokens] alone. */
    fun cap(maxTokens: Int?): Int? =
        if (this == SHORT) (maxTokens?.takeIf { it > 0 }?.coerceAtMost(SHORT_MAX_TOKENS) ?: SHORT_MAX_TOKENS) else maxTokens

    companion object {
        const val PREF_KEY = "answer_style"
        const val SHORT_MAX_TOKENS = 200

        /** Fewer words than this, and no question mark, is a greeting or a remark ("hey", "Ugh, long day."): nothing is added to it. */
        const val CLAUSE_MIN_WORDS = 4
        val default: AnswerStyle = BALANCED

        fun fromKey(key: String?): AnswerStyle = entries.firstOrNull { it.key == key } ?: default

        /**
         * An eval run's own length for the question it is asking (null outside a run). Held here,
         * never saved, so a run cannot change the person's pick and their pick cannot skew a run.
         */
        var override: AnswerStyle? = null

        /** The length a turn is answered at: a run's own, else the saved pick. */
        fun picked(savedKey: String?): AnswerStyle = override ?: fromKey(savedKey)

        /** The order the picker lists them in. */
        fun picker(): List<AnswerStyle> = listOf(SHORT, BALANCED, DETAILED)
    }
}
