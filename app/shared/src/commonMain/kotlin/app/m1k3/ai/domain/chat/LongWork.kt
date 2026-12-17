package app.m1k3.ai.domain.chat

import app.m1k3.ai.domain.chat.artifact.ArtifactOpenPolicy
import app.m1k3.ai.domain.chat.artifact.CodeBlockDetector

/**
 * An ask that takes the brain a minute or more: a page, a quiz, cards, a guide ([MakingAsk.kind]), or code asked to be
 * made ("write me a snake game"). M1K3 says so before it starts ([headsUp], in voice mode) and the chat makes its
 * working sound while it is written (Earcon.THINKING_TICK), so a minute of quiet does not read as a hang.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-17. Prior: none (new file).
 * Context: Kev, testing build 19: "Ear cons / heads up when M1K3 is working or starting something long form - voice
 * announcement of coding tasks". Confidence: 0.6. The code words are a list, and English; a short thing to write
 * (a poem, a joke) is left out on purpose, as it lands in seconds.
 */
object LongWork {
    enum class Kind { PAGE, QUIZ, CARDS, GUIDE, CODE }

    // Code to be made: the thing named soon after the doing word. "Write a poem" is not; "how do I write" is no ask.
    private val CODE =
        Regex(
            """\b(?:games?|apps?|app|scripts?|programs?|functions?|code|calculator|website|web\s?page|html|components?|class|tool|bot|widget|extension|plugin|api|cli|regex|sql|query)\b""",
            RegexOption.IGNORE_CASE,
        )

    /** How far after the doing word the code may be named, in words. */
    private const val REACH = 8

    /** What [question] asks to have made, when it takes a minute; null for anything quicker. */
    fun of(question: String): Kind? {
        when (MakingAsk.kind(question)) {
            MakingAsk.Kind.PAGE -> {
                return Kind.PAGE
            }

            MakingAsk.Kind.QUIZ -> {
                return Kind.QUIZ
            }

            MakingAsk.Kind.CARDS -> {
                return Kind.CARDS
            }

            MakingAsk.Kind.GUIDE -> {
                return Kind.GUIDE
            }

            null -> {}
        }
        if (!MakingAsk.asksToMake(question)) return null
        val near =
            question
                .trim()
                .split(Regex("\\s+"))
                .take(REACH + 4)
                .joinToString(" ")
        return if (CODE.containsMatchIn(near)) Kind.CODE else null
    }

    /** What voice mode says as the work starts: what is being made, and that it takes a minute. */
    fun headsUp(kind: Kind): String =
        when (kind) {
            Kind.PAGE -> "Making your page now."
            Kind.QUIZ -> "Writing your quiz now."
            Kind.CARDS -> "Making your cards now."
            Kind.GUIDE -> "Writing your guide now."
            Kind.CODE -> "Writing the code now."
        } + " It takes a minute or so."

    private fun thing(kind: Kind): String =
        when (kind) {
            Kind.PAGE -> "page"
            Kind.QUIZ -> "quiz"
            Kind.CARDS -> "cards"
            Kind.GUIDE -> "guide"
            Kind.CODE -> "code"
        }

    /** The phone's card while the work goes on out of sight ("Writing your page…"). */
    fun working(kind: Kind): String = if (kind == Kind.CODE) "Writing the code…" else "Writing your ${thing(kind)}…"

    /** The notification when it is done and M1K3 is not in front ("Your page is ready"). */
    fun ready(kind: Kind): String = "Your ${thing(kind)} ${if (kind == Kind.CARDS) "are" else "is"} ready"

    /**
     * Whether long work of [kind] came back as asked in [answer]: a whole page (not one said to be cut) for a page,
     * a quiz, cards or a guide; a block of code for code. Only then is it said to be ready.
     */
    fun landed(
        kind: Kind,
        answer: String,
    ): Boolean {
        if (MakingAsk.saidCut(answer)) return false
        return if (kind == Kind.CODE) {
            CodeBlockDetector.detect(answer).isNotEmpty()
        } else {
            ArtifactOpenPolicy.autoOpen(answer) != null
        }
    }

    /** How often the chat's working sound plays while long work is being written, in milliseconds. */
    const val HEARTBEAT_MS = 10_000L
}
