package app.m1k3.ai.domain.chat

/**
 * The person asking M1K3 to make a web page: "build me a website about my dog".
 *
 * Told nothing, a phone brain answers such an ask with advice about website builders. On the Mac
 * the same ask went from 0 of 4 to 4 of 4 on its small brain once the prompt said "write the page:
 * one complete html block" (`M1K3Persona.swift`, the making bullet). The phone's persona is held
 * to 60 words and one sentence added to it shifts every answer, so the persona is left out of it
 * altogether: an ask this reads goes to the brain in a chat of its own, under [BRIEF].
 *
 * The page opens sealed: no script runs and nothing is loaded from the web
 * ([app.m1k3.ai.domain.chat.artifact]), so the brain is told to write neither.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file).
 * Context: Kev: "Coding also has not been worked on for Android, and we have a good
 * implementation on iOS to draw from here too - artifacts".
 * Confidence: 0.5. The rule is tested; whether a phone brain finishes a page inside its budget,
 * and what the words do to it, is the eval's (docs/evals/2026-12-16-pages). English only.
 * Review: Kev + claude-fable-5.2, 2026-12-16 — the first cut put a clause under the ask on a plain
 * turn (persona, memories and the chat all riding) and had the brain write its own CSS. Kev asked for
 * a style guide and a clean chat: [BRIEF] is that chat, and the look is the app's.
 */
object MakingAsk {
    /** What every brief says: one block, the body only, and none of what the app does itself or the seal forbids. */
    private const val RULES =
        "Reply with one ```html block and nothing else.\n" +
            "Write only what goes inside the body: no <html>, <head> or <style>, no CSS, classes or style attributes, no images and no scripts. The page is styled for you."

    /**
     * What the brain is told when it is asked for a page, in a chat of its own: this, then the ask, and nothing
     * else. No persona, no chat so far, no memories or notes (Kev, 2026-12-16: "we could get the model to zero
     * shot another clean chat to generate it?"). So a page is written to a page-writer's brief and not in M1K3's
     * chat voice, and there is nothing private in the prompt for a page to carry.
     *
     * The page is styled by the app ([app.m1k3.ai.domain.chat.artifact.ArtifactHouseStyle]), so the brain writes
     * what goes in the body and no CSS. Change a word only with the eval run again (docs/evals/2026-12-16-pages).
     */
    const val BRIEF =
        "You write one small web page. $RULES\n" +
            "Build it from these: a <header> holding an <h1> title and one <p> of tagline; two to four <section>s, each an <h2> and paragraphs or a list; " +
            "<details><summary> for anything worth tucking away; an <aside> for the one thing to remember; a <footer> line. <blockquote>, <table> and <hr> are there if they suit.\n" +
            "Write real, specific words for what was asked, never placeholder text. About 30 lines."

    /**
     * What is being asked for. Each is a page, written in a chat of its own to its own brief, and each is made of
     * plain elements the app's sheet knows how to set and, for a quiz, to mark
     * ([app.m1k3.ai.domain.chat.artifact.ArtifactHouseStyle]). No script anywhere: a tapped answer is marked by
     * CSS alone, so a page that teaches is as sealed as one that only reads.
     */
    enum class Kind { PAGE, QUIZ, CARDS, GUIDE }

    private const val QUIZ_BRIEF =
        "You write a short quiz as one small web page. $RULES It marks the answers itself.\n" +
            "Start with a <header> holding an <h1> title and one <p>. Then five questions. Write each one exactly like this, " +
            "with value=\"right\" on the one right answer and a new name for each question (q1, q2, q3 ...):\n" +
            "<fieldset>\n<legend>How many days are in a week?</legend>\n" +
            "<label><input type=\"radio\" name=\"q1\"> Five</label>\n" +
            "<label><input type=\"radio\" name=\"q1\" value=\"right\"> Seven</label>\n" +
            "<label><input type=\"radio\" name=\"q1\"> Nine</label>\n" +
            "<details><summary>Why</summary><p>Monday to Sunday is seven days.</p></details>\n" +
            "</fieldset>\n" +
            "That one only shows the shape: write five new questions on the subject asked for, each with its own <details> saying why. " +
            "Three answers to a question, the right one in a different place each time. Every fact must be true."

    private const val CARDS_BRIEF =
        "You write a set of flashcards as one small web page. $RULES A card shows its back when it is tapped.\n" +
            "Start with a <header> holding an <h1> title and one <p>. Then eight cards. Write each one exactly like this:\n" +
            "<details><summary>What colour do blue and yellow make?</summary><p>Green.</p></details>\n" +
            "That one only shows the shape: write eight new cards on the subject asked for. " +
            "The front is one question or one term. The back is the answer in a sentence or two. Every fact must be true."

    private const val GUIDE_BRIEF =
        "You write a one-page guide as one small web page. $RULES\n" +
            "Start with a <header> holding an <h1> title and one <p>, then an <aside> with the one thing to remember. Then use what fits the subject:\n" +
            "- key points: a <section> with an <h2> and a <ul>\n" +
            "- dates in order: <ol> of <li><time>1969</time> What happened.</li>\n" +
            "- numbers to compare: <ul> of <li>Label <progress value=\"70\" max=\"100\"></progress> 70%</li>\n" +
            "- terms: <dl> of <dt>Term</dt><dd>What it means.</dd>\n" +
            "- steps to follow: an <ol>\n" +
            "End with two questions to check yourself, each <details><summary>Question?</summary><p>Answer.</p></details>. Every fact must be true. About 40 lines."

    /** The brief for [kind]: what the brain is told, in a chat of its own, ahead of the ask. */
    fun brief(kind: Kind): String =
        when (kind) {
            Kind.PAGE -> BRIEF
            Kind.QUIZ -> QUIZ_BRIEF
            Kind.CARDS -> CARDS_BRIEF
            Kind.GUIDE -> GUIDE_BRIEF
        }

    private val markup = Regex("<(?:h[1-6]|p|header|section|div|ul|ol|table|!doctype|html|body)\\b", RegexOption.IGNORE_CASE)

    /**
     * [answer] with its page in an html block: a brain told to write one block sometimes writes the page bare,
     * and bare it would be shown as a screen of tags. An answer that already has a block, or has no page in it, is
     * left as it is.
     */
    fun fenced(answer: String): String =
        if ("```" in answer || !markup.containsMatchIn(answer)) answer else "```html\n${answer.trim()}\n```"

    // A doing word at the start, after manners: "how do I make" and "I built" are not asks.
    private val making =
        Regex(
            """^\W*(?:(?:hey|hi|ok|okay|so|right|please|m1k3|mike)\b[\s,]*)*(?:(?:can|could|would|will)\s+you\s+(?:please\s+)?)?""" +
                """(?:build|make|create|write|code|design|generate|draft|give|knock\s+up|put\s+together|whip\s+up|mock\s+up)\b""",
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

    // Between the doing word and the page, one of these means something else is being made or done:
    // "write a function that parses html", "make sure the html validates", "a script that scrapes a website".
    private val SOMETHING_ELSE =
        setOf(
            "that", "which", "who", "to", "so", "sure", "if", "when", "how", "function", "script", "regex", "parser", "scraper", "test", "tests", "email",
            "program", "class", "api", "bot", "tool", "library", "query", "essay", "poem", "story", "summary", "review",
        )

    // The page is one the person has already: "make my website load faster".
    private val THEIRS = setOf("my", "our", "your", "this", "that", "his", "her", "their", "the")

    /** Whether [message] asks for a web page to be made. */
    fun page(message: String): Boolean = made(message, page)

    /** Whether the thing [named] is what the doing word at the start of [message] makes. */
    private fun made(
        message: String,
        named: Regex,
    ): Boolean {
        val said = message.trim()
        val verb = making.find(said) ?: return false
        val after = said.substring(verb.range.last + 1).trim().split(Regex("\\s+")).take(REACH).joinToString(" ")
        val thing = named.find(after) ?: return false
        val between = after.substring(0, thing.range.first).lowercase().split(Regex("[^a-z0-9-]+")).filter { it.isNotEmpty() }
        return between.none { it in SOMETHING_ELSE } && between.lastOrNull() !in THEIRS
    }

    private const val OPENING = """^\W*(?:(?:hey|hi|ok|okay|so|right|please|m1k3|mike)\b[\s,]*)*(?:(?:can|could|would|will)\s+you\s+(?:please\s+)?)?"""

    // "quiz me on the planets", "test me on my times tables": the asking is the making.
    private val quizMe = Regex("""$OPENING(?:quiz|test)\s+(?:me|us)\s+(?:on|about|in)\b|${OPENING}test\s+my\s+knowledge\b""", RegexOption.IGNORE_CASE)
    private val quiz = Regex("""\bquiz\b""", RegexOption.IGNORE_CASE)
    private val cards = Regex("""\bflash\s?cards?\b""", RegexOption.IGNORE_CASE)

    // "flashcards for French verbs", "study guide for the French Revolution": the thing named first, then what of.
    private val cardsFirst = Regex("""$OPENING(?:some\s+)?flash\s?cards?\s+(?:for|on|about|of)\b""", RegexOption.IGNORE_CASE)
    private const val GUIDES = """(?:cheat\s?sheets?|study\s+guides?|revision\s+(?:sheets?|guides?|notes)|fact\s?sheets?|one[\s-]pagers?|explainers?|timelines?|infographics?|summary\s+(?:page|card|sheet))"""
    private val guide = Regex("""\b$GUIDES\b""", RegexOption.IGNORE_CASE)
    private val guideFirst = Regex("""$OPENING(?:an?\s+)?$GUIDES\s+(?:for|on|about|of)\b""", RegexOption.IGNORE_CASE)

    /**
     * What [message] asks to have made, or null when it asks for nothing of the kind. A doing word at the start
     * and the thing right behind it ("make me a quiz on..."), or the few ways of asking that are the thing itself
     * ("quiz me on...", "flashcards for..."). Talk about one ("I failed my quiz") is not an ask.
     */
    fun kind(message: String): Kind? =
        when {
            quizMe.containsMatchIn(message) || made(message, quiz) -> Kind.QUIZ
            cardsFirst.containsMatchIn(message) || made(message, cards) -> Kind.CARDS
            guideFirst.containsMatchIn(message) || made(message, guide) -> Kind.GUIDE
            page(message) -> Kind.PAGE
            else -> null
        }

    /** The most a page is given to be written in, in tokens. */
    const val ROOM = 1536

    /** Kept clear at the end of the window. */
    private const val MARGIN = 64

    /** About how many characters of a prompt make one token: low, so a prompt is counted long and a page's room short. */
    private const val CHARS_A_TOKEN = 3

    /**
     * A making turn's budget: what its window has left after the prompt, up to [ROOM], and never less than the
     * turn already had. A small phone's turn is held to 768 tokens, and a page that ran to 92 lines stopped there
     * half way down (the emulator, 2026-12-16). Null when the window is not known: the turn's own budget stands.
     */
    fun budget(
        maxTokens: Int,
        windowTokens: Int?,
        promptChars: Int = 0,
    ): Int? {
        val window = windowTokens ?: return null
        return maxOf(maxTokens, minOf(ROOM, window - promptChars / CHARS_A_TOKEN - MARGIN))
    }

    /** Said under a page that was not finished. */
    const val CUT_SHORT = "I ran out of room before that page was finished, so it won't open as one. Ask me for a smaller page and I'll write it again."

    private val htmlFence = Regex("```html\\b", RegexOption.IGNORE_CASE)

    /**
     * Whether [answer] opened an html block and stopped before it was done: the fence never shut and the page
     * never reached its own end. A block that was shut is the brain's finished word, whatever is in it.
     */
    fun cutShort(answer: String): Boolean {
        val opened = htmlFence.findAll(answer).lastOrNull() ?: return false
        val block = answer.substring(opened.range.last + 1)
        return !block.contains("```") && !block.contains("</html>", ignoreCase = true)
    }

    /** [answer] as it is shown: a cut page has its block shut and [CUT_SHORT] under it; a whole one is left alone. */
    fun finished(answer: String): String = if (cutShort(answer)) answer.trimEnd() + "\n```\n\n" + CUT_SHORT else answer

}
