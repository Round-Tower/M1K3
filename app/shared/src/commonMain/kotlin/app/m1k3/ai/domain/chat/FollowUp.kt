package app.m1k3.ai.domain.chat

/**
 * The one message the person might send next, offered under an answer as a chip to tap (or, in voice mode,
 * to tap or simply say). In their words, as they would type it: never a question from M1K3 to them.
 *
 * Android asks for it SEPARATELY, after the answer has landed: [INSTRUCTIONS] and [prompt] are a small,
 * persona-free ask on the brain that is loaded, with the question and the answer and nothing else. The
 * Mac and iOS ask inside the main prompt instead (`M1K3Persona.followUps`, parsed by `FollowUpSplit`); on
 * Android that would cost about a tenth of Big's 3,072-token window on every turn and risk the tone of every
 * answer (the persona is held to 60 words). [parse] is the defence against what a small brain writes back:
 * garbage in, no chip out, never a broken one.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-18. Prior: ports the shape of the Mac's FollowUpSplit (Kev +
 * claude-sonnet-5, 2026-07-14) and its one-suggestion rule (2026-10-17); the separate ask is Android's own.
 * Context: Kev, 2026-12-18: "work on followups - we can draw from iOS here - would love them in chat and
 * voice mode"; he chose the separate ask and a chip in voice mode (tap it or say it; M1K3 never speaks it).
 * Review: Kev + Claude Code, 2026-12-24: the question is shortened too, and a suggestion with a web address is dropped
 * (a tap sends at once: Kev's call).
 * Confidence: 0.65 — the rules are tested; whether a 2B's suggestions earn their chip is for the eval and
 * Kev's ear.
 */
object FollowUp {
    /** The longest a suggestion may be: a chip is read at a glance. Longer is dropped, never cut mid-thought. */
    const val MAX_LENGTH = 150

    /** The shortest a suggestion may be. */
    const val MIN_LENGTH = 4

    /** A message of fewer words is filler ("Tell me more"); more is a ramble, not something typed next (challenger, 2026-12-18). */
    const val MIN_WORDS = 4
    const val MAX_WORDS = 14

    /** Enough for one short message and nothing after it. */
    const val MAX_TOKENS = 32

    /** How much of the answer the brain is shown: its start and its end, code taken out. */
    const val ANSWER_CHARS = 1200

    /** An answer shorter than this ("Yes.") has nothing to follow. */
    const val MIN_ANSWER = 20

    /** How much of the question the brain is shown: a pasted article would fill its window by itself. */
    const val QUESTION_CHARS = 400

    const val NONE = "NONE"

    const val INSTRUCTIONS =
        "You suggest the next message a person might send to an assistant, after its answer. " +
            "Reply with ONE short message in their words, as they would type it, in the language they asked in. " +
            "Never a question from the assistant to them. " +
            "If nothing natural follows (small talk, thanks, a refusal, a finished topic), reply $NONE. " +
            "Reply with the message only."

    /** The ask: the question and the answer (each in part when long), and where the message goes. */
    fun prompt(
        question: String,
        answer: String,
    ): String = "They asked: ${shortened(question, QUESTION_CHARS)}\n\nThe answer:\n${shortened(answer, ANSWER_CHARS)}\n\nTheir next message:"

    /** Whether an answer is worth a follow-up at all. Small talk and one-word answers are not; the brain is not asked. */
    fun wanted(
        question: String,
        answer: String,
    ): Boolean {
        val asked = question.trim()
        if (asked.isEmpty() || answer.trim().length < MIN_ANSWER) return false
        return !smallTalk.matches(asked)
    }

    /** The suggestion in what the brain wrote, or null when there is none worth a chip. */
    fun parse(
        raw: String,
        question: String,
    ): String? {
        val visible = raw.replace(thinking, "")
        val line = visible.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
        var said = line.replace(label, "")
        arrayItem.find(said)?.let { said = it.groupValues[1] }
        said =
            said
                .replace(bullet, "")
                .trim('*', '_', '`', ' ')
                .trim('"', '“', '”', '\'', ' ')
                .trim()
        if (said.trimEnd('.').equals(NONE, ignoreCase = true)) return null
        if (said.length < MIN_LENGTH || said.length > MAX_LENGTH) return null
        val words = wordsOf(said)
        if (words.size < MIN_WORDS || words.size > MAX_WORDS) return null
        if (squashed(said) == squashed(question) || mostlyTheQuestion(words, question)) return null
        if (fromTheAssistant.containsMatchIn(said) || filler.matches(said)) return null
        if (thanks.containsMatchIn(said) && '?' !in said) return null
        // A tap sends it at once, and an address a brain made up is not one the person chose.
        if (address.containsMatchIn(said)) return null
        return said
    }

    private fun shortened(
        whole: String,
        most: Int,
    ): String {
        val text = whole.replace(codeBlock, "(code)").trim()
        if (text.length <= most) return text
        val head = most * 2 / 3
        return text.take(head).trimEnd() + " … " + text.takeLast(most - head).trimStart()
    }

    private fun squashed(text: String) = text.lowercase().filter { it.isLetterOrDigit() }

    private fun wordsOf(text: String) = text.lowercase().split(Regex("[^\\p{L}\\p{N}']+")).filter { it.isNotEmpty() }

    /** Three in four of its words are the question's: the question said back with a word or two changed. */
    private fun mostlyTheQuestion(
        words: List<String>,
        question: String,
    ): Boolean {
        val asked = wordsOf(question).toSet()
        return words.count { it in asked } * 4 >= words.size * 3
    }

    private val thinking = Regex("(?s)<think>.*?</think>")
    private val codeBlock = Regex("(?s)```.*?(```|$)")
    private val label =
        Regex("""(?i)^(?:\*\*)?(?:follow[ \-]?ups?|their next message|next message|suggestion)(?:\*\*)?\s*:\s*(?:\*\*)?""")
    private val thanks = Regex("""(?i)^(?:thanks|thank you|cheers)\b""")
    private val address = Regex("""(?i)\b(?:[a-z][a-z0-9+.-]*://|www\.)""")
    private val arrayItem = Regex("""^\[\s*"([^"]*)"""")
    private val bullet = Regex("""^(?:[-*•]|\d+[.)])\s+""")
    private val fromTheAssistant =
        Regex(
            """(?i)^(?:would you like|do you want|shall i|should i|want me to|can i help|is there anything|anything else|let me know|i can |i could )""",
        )
    private val filler = Regex("""(?i)^(?:tell me more|thanks?(?: you)?(?: so much)?|ok(?:ay)?|cool|got it|great|nice|sure|yes|no)[.!]*$""")
    private val smallTalk =
        Regex(
            """(?i)^(?:hi|hello|hey|hiya|thanks|thank you|thank you so much|thanks a lot|cheers|ok|okay|cool|nice|great|""" +
                """good (?:morning|night|evening|afternoon)|night|bye|goodbye|see you|lol|haha)[\s.!?,]*(?:m1k3)?[\s.!?]*$""",
        )
}
