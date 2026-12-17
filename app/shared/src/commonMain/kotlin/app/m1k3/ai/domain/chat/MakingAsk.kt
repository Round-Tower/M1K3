package app.m1k3.ai.domain.chat

import app.m1k3.ai.domain.voice.SpokenTurn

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
 * Review: Kev + claude-fable-5.2, 2026-12-16 (second code review) — a chat of its own knows nothing of the chat so
 * far, so an ask must name its subject: "quiz me on this" and "make me a quiz" are left to the plain turn, which
 * has the chat. Software ("a quiz app"), a single question, the person's own plans ("a timeline for the launch")
 * and a website to be found ("give me a website for...") are not pages to write. A quiz, cards or a guide can be
 * asked for as a thing to have ("can I have", "I'd like", "let's do"). The budget never passes what the window has
 * left. A page is cut when something in it is left open, not when it lacks the `</html>` the briefs forbid.
 * Review: Kev + claude-fable-5.2, 2026-12-16 (third code review) — any noun beside the thing passed for its subject
 * ("a blog post about building a website", "website copy"): a preposition before the thing now means the thing is
 * what something else is about, and only a few words may follow it. Who it is for ("for my son", "for fun") is not
 * its subject, the person's own affairs ("my career", "our Q3 results") are not one a chat of its own knows, a
 * greeting may end in "!" or ".", and a bare page that stops half way is no longer shut into a block before it is
 * asked whether it was cut. Confidence stays 0.5: every list here is a list, and English.
 * Review: Kev + claude-opus-5.5, 2026-12-17 — [asksToMake]: any making ask, so a whole page made on a plain turn
 * ("write me a snake game") opens by itself (Kev, build 19: "Artefacts should automatically open when finished").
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

    private val markup =
        Regex("<(?:h[1-6]|p|header|section|article|main|div|ul|ol|dl|table|details|fieldset|aside|blockquote|footer|!doctype|html|body)\\b", RegexOption.IGNORE_CASE)

    /**
     * [answer] with its page in an html block: a brain told to write one block sometimes writes the page bare,
     * and bare it would be shown as a screen of tags. An answer that already has a block, or has no page in it, is
     * left as it is.
     */
    fun fenced(answer: String): String {
        if ("```" in answer || !markup.containsMatchIn(answer)) return answer
        // A page that stops half way is left in an open block: shut, it would read as the brain's finished word.
        val opened = "```html\n${answer.trim()}"
        return if (cutShort(opened)) opened else "$opened\n```"
    }

    private const val MANNERS = """^\W*(?:(?:hey|hi|hello|ok|okay|so|right|please|m1k3|mike)\b[\s,.!:;-]*)*"""
    private const val OPENING =
        MANNERS + """(?:(?:can|could|would|will)\s+you\s+(?:please\s+)?|i\s+(?:want|need)\s+you\s+to\s+|i(?:'d|\s+would)\s+like\s+you\s+to\s+)?(?:help\s+me\s+(?:to\s+)?)?"""
    private const val DOING = """build|make|create|write|code|design|generate|draft|knock\s+up|put\s+together|whip\s+up|mock\s+up"""

    // A doing word at the start, after manners: "how do I make" and "I built" are not asks. Not "give": "give me a
    // website for learning Spanish" asks for one to be found.
    private val making = Regex("""$OPENING(?:$DOING)\b""", RegexOption.IGNORE_CASE)

    // A quiz, a set of cards or a guide is also asked for as a thing to have: "give me a quiz on", "can I have",
    // "I'd like", "let's do".
    private val makingOrHaving =
        Regex(
            """$OPENING(?:$DOING|give)\b|$MANNERS(?:(?:can|could|may)\s+(?:i|we)\s+(?:have|get|do|try)|i(?:'d|\s+would)\s+(?:like|love)|i\s+(?:want|need)|let(?:'s|s|\s+us)\s+(?:do|have|make|try))""" +
                """(?:\s+to\s+(?:make|build|create|write|have|do|try|take|get))?\b""",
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
            // The thing is what something else is about, or for: "a blog post ABOUT building a website", "a name FOR my quiz team".
            "about", "for", "on", "with", "from", "in", "into",
        )

    // "a set of flashcards", "a couple of quizzes": the only "of" that may stand before the thing.
    private val A_NUMBER_OF = setOf("set", "sets", "couple", "pack", "deck", "bunch", "series", "few", "lot", "pair")

    // The page is one the person has already: "make my website load faster".
    private val THEIRS = setOf("my", "our", "your", "this", "that", "his", "her", "their", "the")

    // Right after "html", which describes what follows it ("an html birthday card"), one of these makes it a piece
    // of something else: "an html snippet", "an html email".
    private val A_PIECE_OF_WORK =
        setOf(
            "app", "apps", "game", "games", "bot", "program", "generator", "maker", "builder", "component", "feature", "plugin", "function", "class", "api",
            "script", "tool", "scraper", "template", "templates", "snippet", "snippets", "email", "emails", "parser", "tag", "tags", "element", "elements",
            "form", "forms", "table", "tables", "attribute", "attributes", "entity", "entities", "file", "files",
        )

    // What may follow any other thing: what it is about, or nothing. Anything else makes the thing a part of
    // something else: "a quiz APP", "website COPY", "a quiz QUESTION", "a summary page IN Notion".
    private val MAY_FOLLOW =
        setOf(
            "on", "about", "for", "of", "that", "which", "covering", "regarding", "called", "named", "titled", "comparing", "explaining", "showing",
            "describing", "listing", "summarising", "summarizing", "with", "to", "page", "pages", "please", "thanks", "thank", "now", "and",
        )

    // A way of building it named anywhere after the thing makes the ask one for code: "a website with Next.js".
    private val A_WAY_OF_BUILDING =
        setOf(
            "js", "javascript", "typescript", "react", "vue", "angular", "svelte", "tailwind", "bootstrap", "python", "django", "flask", "kotlin", "swift",
            "java", "php", "wordpress", "node", "css", "rails", "ruby", "flutter", "jquery", "wix", "squarespace", "notion", "figma", "anki", "excel",
        )

    // Words around the thing that say nothing of what it is about: "make me a quick 5 question quiz" has no subject.
    private val SAYS_NOTHING =
        setOf(
            "me", "us", "a", "an", "the", "some", "another", "new", "quick", "short", "little", "small", "simple", "nice", "good", "fun", "basic", "easy", "hard",
            "tricky", "tiny", "big", "long", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "twelve", "twenty", "single", "few",
            "couple", "of", "up", "please", "thanks", "thank", "you", "now", "later", "again", "then", "too", "with", "and", "question", "questions", "cards",
            "answers", "multiple", "choice", "interactive", "page", "pages", "for", "html", "web",
        )

    // What leads to the subject: "a quiz ON Rome", "flashcards FOR French verbs".
    private val leadsToSubject = Regex("""^(?:on|about|for|of|from|covering|regarding)\s+""", RegexOption.IGNORE_CASE)

    // A subject that is only a finger pointed at the chat, or at what the person keeps: "this", "it", "the above",
    // "what we talked about", "my notes". A chat of its own has none of them.
    private val pointsAtTheChat =
        Regex(
            """^(?:(?:this|that|these|those)\b|(?:it|them)\b(?:\s+(?:later|please|now|again|then|too|tomorrow|tonight|all)\b|\W*$)|the\s+(?:above|same)\b|above\b|""" +
                // "the last one" points back; "the last ice age" does not.
                """the\s+(?:previous|last)(?:\s+(?:one|thing|topic|subject|answer|message|bit|part|chat|conversation|lesson|question))?\W*$|""" +
                """what(?:'s|\s+is)?\s+(?:we|you|i|above)\b|everything\s+(?:above|we|you|so)\b|all\s+(?:of\s+)?(?:this|that|it|the\s+above)\b|""" +
                """(?:my|our)\s+(?:notes?|documents?|docs?|files?|pdfs?|recordings?|memories|chat|conversation)\b)""",
            RegexOption.IGNORE_CASE,
        )

    // The person's own affairs: a chat of its own knows nothing of them and would make them up. "my career", "our
    // Q3 results", "my exam" (which exam?). Not "my times tables" or "my biology test", which name their subject.
    private val theirOwnAffairs =
        Regex(
            """^(?:my|our)\s+(?:career|life|week|day|year|month|exams?|tests?|results|projects?|trip|holiday|job|work|company|business|cv|resume|schedule|plans?|""" +
                """goals|finances|budget|meetings?|team|family|investors|clients?|customers?|launch|wedding|birthday|q[1-4])\b""",
            RegexOption.IGNORE_CASE,
        )

    // Who it is for, or why, is not what it is about: "for my son", "for fun", "for tomorrow".
    private val whoItIsFor =
        Regex(
            """^for\s+(?:fun|free|practice|me|us|him|her|them|everyone|tomorrow|today|tonight|later|now|school|class|work|""" +
                """(?:(?:my|our|the|a|an|some)\s+)?(?:\d+[\s-]year[\s-]olds?\s*)?(?:son|daughter|kids?|child(?:ren)?|class|students?|pupils?|friends?|family|mum|mom|dad|""" +
                """wife|husband|partner|team|brother|sister|niece|nephew|grandkids?|grandchildren|beginners?|toddlers?|teens?|teenagers?|adults?|year\s+\d+|grade\s+\d+))\b[\s,]*""",
            RegexOption.IGNORE_CASE,
        )

    private val notWord = Regex("[^a-z0-9'-]+")
    private val blanks = Regex("\\s+")
    private val trailingManners = Regex("""(?:[\s,]+(?:please|thanks|thank\s+you|for\s+me|for\s+us|now|later|again|then|too))+\W*$""", RegexOption.IGNORE_CASE)

    private fun words(text: String): List<String> = text.lowercase().split(notWord).filter { it.isNotEmpty() }

    private fun saysSomething(words: List<String>): Boolean = words.any { it !in SAYS_NOTHING && !it.all(Char::isDigit) }

    /**
     * Whether what follows the thing ([after]) names a subject of its own: "on the planets", "that covers
     * fractions". Not nothing, not manners, not who it is for ("for my son"), not a finger pointed at the chat
     * ("on this", "from my notes") and, unless [theirOwn], not the person's own affairs ("of my career").
     */
    private fun namesASubject(
        after: String,
        theirOwn: Boolean = false,
    ): Boolean {
        var tail = (" " + after).replace(trailingManners, "").trim().trimStart(',', ':', '-', '.', '!', '?').trim()
        if (!theirOwn) while (true) tail = whoItIsFor.find(tail)?.let { tail.substring(it.range.last + 1).trim() } ?: break
        if (tail.isEmpty()) return false
        val lead = leadsToSubject.find(tail) ?: return saysSomething(words(tail))
        val subject = tail.substring(lead.range.last + 1).trim()
        if (subject.isEmpty() || pointsAtTheChat.containsMatchIn(subject)) return false
        if (!theirOwn && theirOwnAffairs.containsMatchIn(subject)) return false
        return saysSomething(words(subject))
    }

    /**
     * Whether [message] opens by asking for something to be made or to have, whatever it is ("write me a snake game",
     * "can I have a tip calculator"): a page
     * that comes back whole for it opens by itself, as on the Mac. Not what is made, so not a route of its own.
     */
    fun asksToMake(message: String): Boolean = makingOrHaving.containsMatchIn(message.trim().replace('’', '\''))

    /** Whether [message] asks for a web page to be made. */
    fun page(message: String): Boolean = made(message, page, making, theirOwn = true)

    /**
     * Whether the thing [named] is what the opening of [message] ([asked]) wants made, and the ask says what it is
     * to be about: before the thing ("a bakery website") or after it ("a website about my dog").
     */
    private fun made(
        message: String,
        named: Regex,
        asked: Regex,
        /** Whether the person's own affairs will do for a subject: they do for a page ("a web page for my band"). */
        theirOwn: Boolean = false,
    ): Boolean {
        val said = message.trim().replace('’', '\'')
        val verb = asked.find(said) ?: return false
        val rest = said.substring(verb.range.last + 1).trim().replace(blanks, " ")
        val near = rest.split(' ').take(REACH).joinToString(" ")
        val thing = named.find(near) ?: return false
        val between = words(near.substring(0, thing.range.first))
        if (between.any { it in SOMETHING_ELSE } || between.lastOrNull() in THEIRS) return false
        if (between.withIndex().any { (at, word) -> word == "of" && between.getOrNull(at - 1) !in A_NUMBER_OF }) return false
        val after = rest.substring(thing.range.last + 1)
        val following = words(after)
        val next = following.firstOrNull()
        val describes = thing.value.equals("html", ignoreCase = true)
        if (next != null && (if (describes) next in A_PIECE_OF_WORK else next !in MAY_FOLLOW)) return false
        if (following.any { it in A_WAY_OF_BUILDING }) return false
        // A timeline, a one-pager or an explainer FOR something is the person's own plan.
        if (next == "for" && planned.matches(thing.value)) return false
        return saysSomething(between) || namesASubject(after, theirOwn = theirOwn)
    }

    // "quiz me on the planets", "test me on my times tables": the asking is the making.
    private val quizMe = Regex("""$OPENING(?:(?:quiz|test)\s+(?:me|us)(?=\s+(?:on|about|in)\b)|test\s+my\s+knowledge\b)""", RegexOption.IGNORE_CASE)
    private val inASubject = Regex("""^\s*in\s+""", RegexOption.IGNORE_CASE)
    private val quiz = Regex("""\bquiz\b""", RegexOption.IGNORE_CASE)
    private val cards = Regex("""\bflash\s?cards?\b""", RegexOption.IGNORE_CASE)

    // "flashcards for French verbs", "study guide for the French Revolution": the thing named first, then what of.
    private val cardsFirst = Regex("""$OPENING(?:some\s+)?flash\s?cards?(?=\s+(?:for|on|about|of)\b)""", RegexOption.IGNORE_CASE)
    private const val PLANNED = """timelines?|one[\s-]pagers?|explainers?"""
    private val planned = Regex(PLANNED, RegexOption.IGNORE_CASE)
    private const val GUIDES = """(?:cheat\s?sheets?|study\s+guides?|revision\s+(?:sheets?|guides?|notes)|fact\s?sheets?|$PLANNED|infographics?|summary\s+(?:page|card|sheet))"""
    private val guide = Regex("""\b$GUIDES\b""", RegexOption.IGNORE_CASE)
    private val guideFirst = Regex("""$OPENING(?:an?\s+)?($GUIDES)(?=\s+(?:for|on|about|of)\b)""", RegexOption.IGNORE_CASE)

    /** Whether [message] opens with [opening] and what follows it names a subject. */
    private fun opensWith(
        message: String,
        opening: Regex,
        fits: (MatchResult, String) -> Boolean = { _, _ -> true },
    ): Boolean {
        val said = message.trim().replace('’', '\'')
        val opened = opening.find(said) ?: return false
        val after = said.substring(opened.range.last + 1).replace(blanks, " ")
        return fits(opened, after) && namesASubject(inASubject.replace(after, "on "))
    }

    /**
     * What [message] asks to have made, or null when it asks for nothing of the kind. A doing word at the start
     * and the thing right behind it ("make me a quiz on..."), or the few ways of asking that are the thing itself
     * ("quiz me on...", "flashcards for..."). Talk about one ("I failed my quiz") is not an ask, and neither is
     * an ask that does not say what the thing is to be about ("make me a quiz", "quiz me on this"): the page is
     * written in a chat of its own, which knows nothing of the chat so far.
     */
    fun kind(message: String): Kind? =
        when {
            opensWith(message, quizMe) || made(message, quiz, makingOrHaving) -> Kind.QUIZ
            opensWith(message, cardsFirst) || made(message, cards, makingOrHaving) -> Kind.CARDS
            opensWith(message, guideFirst) { opened, after -> !(planned.matches(opened.groupValues[1]) && after.trimStart().startsWith("for", ignoreCase = true)) } ||
                made(message, guide, makingOrHaving) -> Kind.GUIDE
            page(message) -> Kind.PAGE
            else -> null
        }

    /** The most a page is given to be written in, in tokens. */
    const val ROOM = 1536

    /** Kept clear at the end of the window. */
    private const val MARGIN = 64

    /** About how many characters of a prompt make one token: low, so a prompt is counted long and a page's room short. */
    private const val CHARS_A_TOKEN = 3

    /** With less than this left in the window a page is not worth starting: the turn keeps its own budget. */
    private const val LEAST = 256

    /**
     * A making turn's budget: what its window has left after the prompt, up to [ROOM], more than the turn already
     * had where there is room and never more than is left. A small phone's turn is held to 768 tokens, and a page
     * that ran to 92 lines stopped there half way down (the emulator, 2026-12-16). Null when the window is not
     * known, or has less than [LEAST] left after the prompt: the turn's own budget stands.
     */
    fun budget(
        maxTokens: Int,
        windowTokens: Int?,
        promptChars: Int = 0,
    ): Int? {
        val window = windowTokens ?: return null
        val left = window - promptChars / CHARS_A_TOKEN - MARGIN
        if (left < LEAST) return null
        return minOf(left, maxOf(maxTokens, minOf(ROOM, left)))
    }

    /** Said under a page that was not finished. */
    const val CUT_SHORT = "I ran out of room before that page was finished, so it won't open as one. Ask me for a smaller page and I'll write it again."

    private val htmlFence = Regex("```html\\b", RegexOption.IGNORE_CASE)

    private val tag = Regex("""<(/?)([a-zA-Z][a-zA-Z0-9-]*)[^<>]*?(/?)>""")

    // Elements that hold nothing, and ones the parser shuts by itself: neither is ever "left open".
    private val NEVER_LEFT_OPEN =
        setOf(
            "area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr",
            "p", "li", "td", "tr", "th", "option", "dt", "dd", "tbody", "thead", "tfoot",
        )

    /** Whether an element [block] opened is still open at its end. */
    private fun leftOpen(block: String): Boolean {
        val open = ArrayDeque<String>()
        for (found in tag.findAll(block)) {
            val name = found.groupValues[2].lowercase()
            if (name in NEVER_LEFT_OPEN || found.groupValues[3] == "/") continue
            if (found.groupValues[1].isEmpty()) {
                open.addLast(name)
            } else {
                val at = open.lastIndexOf(name)
                if (at >= 0) while (open.size > at) open.removeLast()
            }
        }
        return open.isNotEmpty()
    }

    private val endsASentence = Regex("""[.!?…:;)"'\u201d\u2019]$""")

    /**
     * Whether [answer] opened an html block and stopped before it was done. A block that was shut is the brain's
     * finished word, whatever is in it, and so is a page that reached its own `</html>`. A page written as a body
     * (what the briefs ask for) with its fence still open is cut when it stops in the middle of a tag or of a
     * sentence, or with something in it left open: a section, a question half written. A quiz that stopped
     * between two questions is a shorter quiz, and whole.
     *
     * Where the engine's count is known ([tokens] of [budget]): a brain that stopped well inside its budget, at
     * the end of a tag or a sentence, has said all it meant to, and an untidy page is not a cut one; and one that
     * ran into its budget with words still coming was cut, though a paragraph is never "left open".
     */
    fun cutShort(
        answer: String,
        tokens: Int? = null,
        budget: Int? = null,
    ): Boolean {
        val opened = htmlFence.findAll(answer).lastOrNull() ?: return false
        val block = answer.substring(opened.range.last + 1)
        if (block.contains("```") || block.contains("</html>", ignoreCase = true)) return false
        if (block.lastIndexOf('<') > block.lastIndexOf('>')) return true
        val ran = if (tokens != null && budget != null && budget > 0) SpokenTurn.ranIntoCap(tokens, block.length, budget) else null
        val words = block.substringAfterLast('>').trim()
        if (words.isNotEmpty() && (ran == true || !endsASentence.containsMatchIn(words))) return true
        if (ran == false) return false
        return leftOpen(block)
    }

    /** Whether [answer]'s last html block was never shut. */
    private fun fenceLeftOpen(answer: String): Boolean {
        val opened = htmlFence.findAll(answer).lastOrNull() ?: return false
        return !answer.substring(opened.range.last + 1).contains("```")
    }

    /**
     * [answer] as it is shown: a cut page has its block shut and [CUT_SHORT] under it; a whole page whose closing
     * fence never came has it shut too, so it is a block like any other (and opens); anything else is left alone.
     */
    fun finished(
        answer: String,
        tokens: Int? = null,
        budget: Int? = null,
    ): String =
        when {
            cutShort(answer, tokens, budget) -> answer.trimEnd() + "\n```\n\n" + CUT_SHORT
            fenceLeftOpen(answer) -> answer.trimEnd() + "\n```"
            else -> answer
        }

    /**
     * Whether [answer] is one that was said to be cut ([finished]): its block was shut for it, so a shut fence does
     * not make its page whole, and the chat offers no Open on it.
     */
    fun saidCut(answer: String): Boolean = answer.trimEnd().endsWith("```\n\n$CUT_SHORT")
}
