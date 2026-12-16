package app.m1k3.ai.domain.chat

/**
 * The person asking M1K3 to make a web page: "build me a website about my dog".
 *
 * Told nothing, a phone brain answers such an ask with advice about website builders. On the Mac
 * the same ask went from 0 of 4 to 4 of 4 on its small brain once the prompt said "write the page:
 * one complete html block" (`M1K3Persona.swift`, the making bullet). The phone's persona is held
 * to 60 words and one sentence added to it shifts every answer, so the words ride under the ask
 * ([ask]), as the length pick does ([AnswerStyle]), and only under an ask this reads.
 *
 * The page opens sealed: no script runs and nothing is loaded from the web
 * ([app.m1k3.ai.domain.chat.artifact]), so the brain is told to write neither.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file).
 * Context: Kev: "Coding also has not been worked on for Android, and we have a good
 * implementation on iOS to draw from here too - artifacts".
 * Confidence: 0.5. The rule is tested; whether a phone brain finishes a page inside its budget,
 * and what the words do to it, is the eval's (docs/evals/2026-12-16-pages). English only.
 */
object MakingAsk {
    /** Under a making ask, in the person's voice. Change a word only with the eval run again. */
    const val CLAUSE =
        "(Write the page itself: one complete ```html block, from <!DOCTYPE html> to </html>, with its CSS in a <style> tag. " +
            "No images, no JavaScript and nothing loaded from the web. Keep it small, about 40 lines, so it is finished. " +
            "One line after the block saying what you made.)"

    // A doing word at the start, after manners: "how do I make" and "I built" are not asks.
    private val making =
        Regex(
            """^\W*(?:(?:hey|hi|ok|okay|so|right|please|m1k3|mike)\b[\s,]*)*(?:(?:can|could|would|will)\s+you\s+(?:please\s+)?)?""" +
                """(?:build|make|create|write|code|design|generate|draft|knock\s+up|put\s+together|whip\s+up|mock\s+up)\b""",
            RegexOption.IGNORE_CASE,
        )

    // What is to be made: a page of the web. "html" alone counts ("an html birthday card").
    private val page =
        Regex(
            """\b(?:web\s?pages?|web\s?sites?|landing\s+pages?|home\s?pages?|html|(?:one|single)[\s-]page\s+site|site\s+for)\b""",
            RegexOption.IGNORE_CASE,
        )

    /** The page must be the thing asked for: within this many words of the doing word. */
    private const val REACH = 8

    /** Whether [message] asks for a web page to be made. */
    fun page(message: String): Boolean {
        val said = message.trim()
        val verb = making.find(said) ?: return false
        val after = said.substring(verb.range.last + 1).trim().split(Regex("\\s+")).take(REACH).joinToString(" ")
        return page.containsMatchIn(after)
    }

    /** [question] as the brain reads it: with [CLAUSE] under a making ask, and untouched otherwise. */
    fun ask(question: String): String = if (page(question)) "$question\n\n$CLAUSE" else question
}
