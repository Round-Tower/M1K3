package app.m1k3.ai.domain.memory

import app.m1k3.ai.domain.ai.M1K3Tier
import app.m1k3.ai.domain.chat.EnrichedContext
import app.m1k3.ai.domain.rag.Intent

/**
 * Memories the person asked for, on the phone.
 *
 * M1K3 keeps a memory only when the person says so ("remember that I'm vegetarian") or types
 * one on the Memories screen, and keeps it in their words. Nothing is distilled from a chat: on
 * the Mac a small brain left to do that kept "The user wants a story of length 500 words" as a
 * fact about the person, and credited its own notes to them (#284 to #286, the fence of #288).
 * Words the person chose to have kept need no fence.
 *
 * What is kept rides a later turn as a short block ahead of the question ([MemoryLines]), and
 * only on a plain turn: never one that searches the web or offers a tool, so a remembered fact
 * cannot be written into a search or handed to another app (ChatWithToolsUseCase decides that).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07
 * Prior: none (new file). The older memory types beside this one (Memory, MemoryChunk,
 * MemoryManagerInterface, the embedding path) were never wired on the phone and are untouched.
 * Context: Kev, 2026-12-07: "no memories either..", then "Let's do all 3 pal" to memories on
 * Android, a street address for places and the History screen's look.
 * Confidence: 0.7. The matcher and the pick are tested; what the block does to a small brain's
 * answers is measured by the eval arm in tools/eval/android (fixtures/memory.json), and the
 * numbers are in the PR. The cues are English only.
 * Open: a say-so with a second ask in it ("remember that I'm vegetarian and suggest a dinner")
 * is kept whole; the reply shows exactly what was kept so the person can delete it.
 * Open: a name M1K3 misheard in voice mode is kept as it was heard.
 */
data class KeptMemory(
    val id: String,
    val text: String,
    val savedAt: Long,
) {
    companion object {
        /** The longest a memory may be: a sentence or two. Longer belongs in Documents. */
        const val MAX_CHARS = 240

        private val notPrintable = Regex("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]+")
        private val spaces = Regex("\\s+")

        /**
         * [raw] as one clean line of at most [MAX_CHARS], or null when nothing is left. A memory
         * goes into later prompts, so a newline or a control character in one could forge lines
         * of the block it rides in.
         */
        fun clean(raw: String): String? =
            raw
                // A phone's keyboard types a curly apostrophe: kept plain, so "I’m" and "I'm" are one memory.
                .replace('\u2019', '\'')
                .replace('\u2018', '\'')
                .replace(notPrintable, " ")
                .replace(spaces, " ")
                .trim()
                .take(MAX_CHARS)
                .trimEnd()
                .ifEmpty { null }

        /** Whether two texts are the same memory: case, spacing and a closing full stop apart. */
        fun same(
            a: String,
            b: String,
        ): Boolean = key(a) == key(b)

        private fun key(text: String): String =
            text
                .replace('\u2019', '\'')
                .replace('\u2018', '\'')
                .lowercase()
                .replace(spaces, " ")
                .trim()
                .trimEnd('.', '!', '?', ' ')
    }
}

/** Where memories are kept. One book per project: an eval run's own never touches the person's. */
interface MemoryBook {
    /** Everything kept, newest first. */
    fun all(): List<KeptMemory>

    /**
     * Keeps [text] (cleaned). Returns the memory and whether it was already there; null when
     * there was nothing to keep.
     */
    fun keep(text: String): Kept?

    fun forget(id: String)

    data class Kept(
        val memory: KeptMemory,
        val alreadyKept: Boolean,
    )
}

/** The person telling M1K3 to remember something, in so many words. */
object SaidToRemember {
    // "remember", "don't forget", "keep in mind": at the start, after an optional name (typed, or
    // as voice mode hears it) and an optional polite opening. Not "note that": a pasted paragraph
    // often starts that way. "that" is taken only as a joining word ("that I work nights"), never
    // from "that's" or "that film".
    private val cue =
        Regex(
            """^(?:(?:hey|ok|okay)[, ]+)?(?:(?:m1k3|mike)[,:]?\s+)?(?:please\s+)?(?:(can|could|would|will)\s+you\s+(?:please\s+)?)?(?:remember|don'?t\s+forget|do\s+not\s+forget|keep\s+in\s+mind)(?:\s*[,:]\s*|\s+|$)(?:that\s+|this\s*:\s*)?(.*)$""",
            RegexOption.IGNORE_CASE,
        )

    /** A say-so that opens one of these asks for something else: a reminder, a how-to, a question, a memory of a time. */
    private val notAFact =
        Regex(
            """^(?:to|how|what|when|why|who|whom|whose|where|which|whether|if|me|us|it|this|that|these|those|the\s+time)\b""",
            RegexOption.IGNORE_CASE,
        )

    /**
     * What makes the rest a statement and not the name of a thing: it speaks of the person ("I",
     * "my", "we", "our") or says that something is so ("is", "are", "has", "'s"). "the milk", "that
     * film with Tom Hanks" and "the name of the film" have none of these.
     */
    private val statement = Regex("""\b(?:i|my|mine|me|we|our|ours|is|are|am|was|were|has|have|had)\b|'(?:s|m|re|ve|d|ll)\b""", RegexOption.IGNORE_CASE)

    /**
     * What the person asked to have kept, in their words, or null when [message] is not a say-so.
     * Strict on purpose: a miss sends the message to the brain as any other, and a false catch
     * would keep something nobody asked for.
     *
     * Review: Kev + claude-fable-5.2, 2026-12-07 (pre-push review) — the first matcher kept "the
     * milk" from "don't forget the milk", "the name of the film" from a polite question, and
     * "'s where I parked". The rest must now read as a statement, "that" is taken only as a
     * joining word, and voice mode's "Mike" and a keyboard's curly apostrophe are understood.
     */
    fun fact(message: String): String? {
        val said = message.trim().replace('\u2019', '\'').replace('\u2018', '\'')
        if (said.isEmpty() || said.contains('\n')) return null
        val match = cue.find(said) ?: return null
        val polite = match.groupValues[1].isNotEmpty()
        // "remember that film?" asks; "can you remember that my bike is a Trek?" tells.
        if (said.endsWith("?") && !polite) return null
        val rest = match.groupValues[2].trim().trimEnd('.', '!', '?').trim()
        if (rest.length > KeptMemory.MAX_CHARS || notAFact.containsMatchIn(rest)) return null
        if (!statement.containsMatchIn(rest)) return null
        return KeptMemory.clean(rest)
    }

    /**
     * What M1K3 says back: the words that were kept, and where they can be taken away.
     * [unusedBy] names the brain in use when it does not carry memories ([MemoryRide]): "I'll
     * remember" from a brain that will never use it would be a promise M1K3 does not keep.
     */
    fun reply(
        fact: String,
        alreadyKept: Boolean,
        unusedBy: String? = null,
    ): String =
        when {
            alreadyKept -> "I already have that: \"$fact\"."
            unusedBy != null -> "Kept: \"$fact\". $unusedBy is too small to use what's kept when it answers; Big does. It's in Memories, where you can delete it."
            else -> "I'll remember that: \"$fact\". It's kept in Memories, where you can delete it."
        }
}

/**
 * Which brains answer with what is kept: the ones a paired run showed can carry it. Measured on
 * the emulator, 2026-12-07 (ADR 0012): with five memories behind 24 questions that have nothing
 * to do with them, Big named a memory in none (four runs, llama.cpp and LiteRT), and got every
 * memory question right in every run.
 * Mini broke three, recited memories into an answer about photosynthesis and suggested chicken
 * to a vegetarian (5 of 11). Lil was not measured, and a brain that was not measured does not
 * carry them. Every brain still keeps a say-so; the reply and the
 * Memories screen say when the one in use will not answer with it.
 */
object MemoryRide {
    fun carries(tier: M1K3Tier?): Boolean = tier == M1K3Tier.Big

    /** What [tier] answers with: [all] of the book, or nothing, without the book being read. */
    fun forBrain(
        tier: M1K3Tier?,
        all: () -> List<KeptMemory>,
    ): List<KeptMemory> = if (carries(tier)) all() else emptyList()

    /** The name to say for a brain that keeps but does not use ("Mini"), or null for one that uses. */
    fun unusedBy(tier: M1K3Tier?): String? =
        if (carries(tier)) null else tier?.displayName?.removeSuffix(" M1K3") ?: "This brain"
}

/** Which memories ride a turn. */
object MemoryPick {
    /**
     * The most a turn's memory lines may take, in characters, each counted as it rides (its
     * quotes and bullet included; the header's about 230 more are not). About 200 tokens in all.
     * A phone brain's window is 4,096 tokens and the block rides every plain turn.
     */
    const val BUDGET_CHARS = 600

    /**
     * Whether a turn of this kind carries memories at all. Small talk does not: a greeting is not
     * about them, and a brain handed them with one recites them (Big, on the emulator: "Hey. I
     * remember: Tea black, Work nights..."). [intentCategory] is the turn's
     * [app.m1k3.ai.domain.rag.Intent] category, the same reading that keeps the person's documents
     * out of small talk.
     */
    fun carries(intentCategory: String): Boolean = intentCategory != Intent.CONVERSATIONAL.category

    private val notWord = Regex("[^a-z0-9]+")

    // Words too common to say what a sentence is about.
    private val little =
        setOf(
            "the", "and", "for", "are", "was", "were", "what", "who", "how", "why", "when", "where", "which", "this", "that",
            "with", "you", "your", "have", "has", "had", "not", "can", "could", "should", "would", "will", "does", "did",
            "about", "from", "into", "they", "them", "their", "there", "here", "its", "like", "one", "any", "some", "best",
            // Verbs that are in every other sentence: sharing one ties a question to nothing
            // ("a function called fizzbuzz" and "my dog is called Biscuit").
            "take", "takes", "took", "taken", "call", "calls", "called", "make", "makes", "made", "get", "gets", "got", "give", "gives",
            "use", "uses", "used", "work", "works", "worked", "want", "wants", "need", "needs", "know", "knows", "live", "lives",
            "name", "named", "support", "supports",
        )

    // The person speaking of themselves. "me" and "us" count only where they are what the
    // question is about ("about me", "for us"), never in "tell me" or "give me".
    private val ofThemselves =
        Regex(
            """\b(?:i|i'm|i've|i'd|i'll|my|mine|myself|we|we're)\b|\b(?:about|for|with|suit|suits|know|knows|remember)\s+(?:me|us)\b""",
            RegexOption.IGNORE_CASE,
        )

    // "How do I...", "where can I...", "so I can...": a how-to, where "I" is anybody. Taken out
    // before the person is looked for. Not "should I" or "can I" on their own: "what should I
    // cook tonight?" is the person asking about themselves. ("our" is left out above for the
    // same reason as the how-to: our planet.)
    private val anybody =
        Regex(
            """\b(?:how|where)\s+(?:do|can|could|would|should|did)\s+(?:i|we)\b|\bso\s+(?:i|we)\s+can\b""",
            RegexOption.IGNORE_CASE,
        )

    // Asking for a suggestion, a plan or a pick: "suggest a dinner", "any ideas for a quick lunch",
    // "what's a good film for tonight", "something nice to cook this weekend". The manners in
    // front ("can you", "please") are stepped over.
    private val asksForOne =
        Regex(
            """^\W*(?:(?:hey|hi|ok|okay|so|right|please|m1k3|mike)\b[\s,]*)*(?:(?:can|could|would|will)\s+you\s+(?:please\s+)?)?(?:""" +
                """suggest|recommend|plan|pick|choose|""" +
                """(?:give|get|find|show)\s+(?:me\s+)?(?:some\s+|a\s+few\s+|an?\s+)?(?:\w+\s+)?(?:ideas?|suggestions?|recommendations?|options?)|""" +
                """(?:any|got\s+any|some)\s+(?:\w+\s+)?(?:ideas?|suggestions?|recommendations?|tips)|(?:\w+\s+){0,3}ideas?\s+for|""" +
                """any\s+(?:good|nice|decent|great|fun)|what(?:'s|s|\s+is)\s+for\s+(?:dinner|tea|lunch|breakfast|supper|dessert)|""" +
                """need\s+(?:an?\s+|some\s+)?(?:\w+\s+){0,2}(?:ideas?|suggestions?|inspiration)|""" +
                """what(?:'s|\s+is|\s+are|\s+would\s+be|s)\s+(?:an?\s+|some\s+)?(?:good|nice|great|decent|easy|quick|fun)|""" +
                // "what to cook", "where to go": the doings of a day. Not "what to do when a div won't centre".
                """(?:what|where)\s+to\s+(?:cook|eat|make|have|drink|watch|read|wear|buy|get|go|visit|do\s+(?:this|at|on|in|for|tonight|today|tomorrow))|""" +
                """something\s+(?:\w+\s+)?(?:to|for)""" +
                // The asking word ends there: "fun" is not "fungi", "plan" is not "plants".
                """)\b""",
            RegexOption.IGNORE_CASE,
        )

    // A suggestion for a piece of work or a story is not for the person's own life.
    private val forAPieceOfWork =
        Regex(
            """\b(?:function|variable|class|method|algorithm|database|migration|schema|query|api|code|script|regex|repo|commit|branch|sprint|roadmap|backlog|release|""" +
                """app|website|site|logo|palette|font|slide|deck|spreadsheet|essay|thesis|paper|report|headline|slogan|tagline|title|""" +
                """novel|story|poem|song|lyrics?|character|plot|chapter|scene|villain|hero|company|startup|brand|product|business|client|customers?)\b""",
            RegexOption.IGNORE_CASE,
        )

    /**
     * Whether [question] asks for a suggestion for the person's own life, without saying "I":
     * "Suggest a dinner" carried nothing, and a vegetarian's dinner should know it. Scored on a
     * set written without sight of this (docs/evals/2026-12-16-memory-asks).
     */
    private fun forThemselves(question: String): Boolean = asksForOne.containsMatchIn(question) && !forAPieceOfWork.containsMatchIn(question)

    /** Whether [question] asks for a suggestion, a plan or a pick for the person's own life ("suggest a dinner"). */
    fun wantsASuggestion(question: String): Boolean = forThemselves(question.replace('\u2019', '\''))

    /**
     * Whether [question] is one a memory could bear on: the person speaks of themselves in it, or
     * it shares a word with something kept. A question about the world carries none. Measured
     * (ADR 0012): with five memories behind 24 unrelated questions, one in 24 went wrong on each
     * engine ("What is the capital of Australia?" answered "Can't find that info."; "Tell me
     * something interesting." answered "Nights are when I work."). A miss here costs a personal
     * touch; a memory riding where it does not belong can break an answer.
     *
     * Scored afterwards on a set it was not tuned on (170 questions from the Mac's eval fixtures,
     * the same five memories): the first cut carried memories on 44, eight of them through a
     * word like "called" or "take" and several through "how do I". With little verbs ignored, a
     * how-to's "I" read as anybody and "our" left out, 29 carry, one through a shared word ("tea")
     * and the rest with the person in them ("my notes", "I'm overwhelmed", "my boss"), a handful
     * of those an "I" that only states an opinion about the world.
     */
    private fun concerns(
        question: String,
        asked: Set<String>,
        memories: List<KeptMemory>,
    ): Boolean =
        ofThemselves.containsMatchIn(anybody.replace(question.replace('\u2019', '\''), " ")) ||
            forThemselves(question.replace('\u2019', '\'')) ||
            memories.any { (words(it.text) intersect asked).isNotEmpty() }

    private fun words(text: String): Set<String> = text.lowercase().split(notWord).filter { it.length >= 3 && it !in little }.toSet()

    // A message that opens by carrying on: "and a dessert?", "what about lunch", "something quicker?".
    private val carriesOn =
        Regex(
            """^\W*(?:(?:ok|okay|yeah|yes|no|hmm|right|sure|cool|nice)\b[\s,.!]*)?(?:and|or|but|so|then|also|maybe|any|anything|something|nothing|what\s+about|how\s+about|what\s+if|what\s+else)\b""",
            RegexOption.IGNORE_CASE,
        )

    // A word that points back at what was just said.
    private val pointsBack = Regex("""\b(?:it|that|those|these|them|ones?|instead|else|another|other|others|same|again|more|less)\b""", RegexOption.IGNORE_CASE)

    // A message that opens like this asks something of its own: "Who wrote Hamlet?", "Explain photosynthesis."
    private val asksAnew =
        Regex(
            """^\W*(?:who|whom|whose|what|when|where|which|how|explain|define|describe|tell|write|translate|convert|calculate|is|are|was|were|does|do|did|can|could|should|will|would)\b""",
            RegexOption.IGNORE_CASE,
        )

    /** The most words a message may have and be read as a follow-up for pointing back ("could you make that spicier?"). */
    private const val POINTING_WORDS = 6

    /** The most words a message with neither may have and still be one ("Vegetarian options?", "Why not?"). */
    private const val SHORT_WORDS = 3

    /**
     * Whether [question] leans on the ask before it: it opens by carrying on; or it is a few words
     * that point back; or it is two or three words that ask nothing of their own. A whole question
     * ("Who wrote Hamlet?", "Is it true that Pluto is a planet?") does not: the first cut took
     * both for follow-ups (pre-push review, 2026-12-16).
     */
    private fun leansOn(question: String): Boolean {
        val said = question.replace('\u2019', '\'').trim()
        val count = said.split(Regex("\\s+")).count { it.isNotBlank() }
        if (carriesOn.containsMatchIn(said)) return true
        if (count <= SHORT_WORDS && (!asksAnew.containsMatchIn(said) || said.startsWith("why", ignoreCase = true))) return true
        // "Could you make that spicier?" is asked as a favour: the favour is stepped over.
        return count <= POINTING_WORDS && pointsBack.containsMatchIn(said) && !asksAnew.containsMatchIn(favour.replace(said, ""))
    }

    private val favour = Regex("""^\W*(?:can|could|would|will)\s+you\s+(?:please\s+)?""", RegexOption.IGNORE_CASE)

    /** The ask before this one, where it still rides as a turn of the chat, and whether memories rode it. */
    data class Before(
        val ask: String,
        val carried: Boolean,
    )

    /**
     * [memories] in the order they should ride, or none when [question] is not one a memory could
     * bear on ([concerns]). The ones sharing a word with it go first, then the newest, taken
     * until [budgetChars] is used; one that does not fit is passed over for a smaller one. When
     * the person asks about themselves, a memory the question does not touch still rides:
     * "I'm vegetarian" shares no word with "what should I cook tonight?".
     *
     * [before] is the person's last ask that still rides as a turn of the chat, when there is one.
     * A follow-up to an ask that carried memories carries them too ([leansOn]): the answer it
     * follows was made with them, and without them "Something quicker?" after "What should I cook
     * tonight?" offered a vegetarian "tofu or chicken" (Big, 2026-12-15). A question that stands
     * on its own is judged on its own, whatever came before.
     *
     * Review: Kev + claude-fable-5.2, 2026-12-16 — [before] and [leansOn]. Confidence 0.6: the
     * rule is tested, and what it does to answers is the eval's
     * (docs/evals/2026-12-15-multi-turn, the "follow-up memories" run).
     * Review: Kev + claude-fable-5.2, 2026-12-16 (pre-push review) — the asking words end on a word
     * ("fun" read "fungi"); "what should" and a bare "what to" are gone; a follow-up is narrower
     * and goes by whether the ask before CARRIED, not by reading it again, so a chain of
     * follow-ups holds past its second step.
     */
    fun forTurn(
        memories: List<KeptMemory>,
        question: String,
        budgetChars: Int = BUDGET_CHARS,
        before: Before? = null,
    ): List<KeptMemory> {
        val own = words(question)
        val alone = concerns(question, own, memories)
        val follows = !alone && before != null && before.carried && leansOn(question)
        if (!alone && !follows) return emptyList()
        val asked = if (follows) own + words(before?.ask.orEmpty()) else own
        val ranked = memories.sortedWith(compareByDescending<KeptMemory> { (words(it.text) intersect asked).size }.thenByDescending { it.savedAt })
        val picked = mutableListOf<KeptMemory>()
        var used = 0
        for (memory in ranked) {
            val cost = memory.text.length + MemoryLines.LINE_OVERHEAD
            if (used + cost > budgetChars) continue
            picked += memory
            used += cost
        }
        return picked
    }
}

/**
 * The block a turn's memories ride in.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 (after three measured wordings, ADR 0012) — the
 * first was a header and the person's bare lines ("- I'm vegetarian"): Mini read "I" as itself
 * and Big listed the lines back when greeted. The second marked each line "They said:": Big then
 * echoed the question back (1 of 4 on picking one fact among five) and answered "Biscuit" to
 * "what is my sister's name?" (1 of 4). This one quotes each line, says whose facts they are, and
 * says what to do when the answer is not among them: Big, 11 of 11 memory questions in every run
 * on both engines. One unrelated answer in 24 still went wrong, which the rule in
 * [MemoryPick.forTurn] (only a question about the person carries them) took to none in 96.
 * Change a word here only with those runs repeated.
 */
object MemoryLines {
    const val HEADER =
        "Facts the person told you about themselves earlier, in their own words. Use one only when the question is about it. " +
            "Never list them unasked. If the question is about the person and the answer is not here, say you do not know."

    /** What a line adds to a memory's own words: the bullet, the space and the two quotes, and the line's end. */
    const val LINE_OVERHEAD = 5

    /**
     * The opening of [turn]: the person speaking, so "I" is theirs from the first word. It says the
     * same three things the block's header did (use one when it bears on the question, do not
     * list them, say when you do not know), in the person's voice.
     *
     * Signed: Kev + claude-opus-5.5, 2026-12-15, for [TURN_HEAD], [turn] and [withMemoryTurn] only.
     * Context: Kev: "it's referencing memories oddly - calling itself an AI researcher, when
     * that's actually me ... seems to be parroting memories and lines in the system prompt". On
     * the emulator Big, handed the block, answered "They told me their dog is called Biscuit and
     * that they are an AI researcher" and "I don't know what they told me about themselves
     * earlier": the header's own words, said back. A chat model is trained on turns, so the
     * memories are now a turn the person said earlier, answered "Got it.", and then the question.
     * Confidence: see docs/evals/2026-12-15-memory-turn for the runs; [block] stays for the comparison.
     */
    const val TURN_HEAD =
        "A few things about me, so you know them. Use one only when it bears on what I ask, and don't list them back to me. " +
            "If I ask about something of mine that isn't here, say you don't know."

    /**
     * Said under a question that asks for a suggestion while memories ride the turn: that they are limits is said
     * again, beside the ask.
     *
     * Signed: Kev + claude-fable-5.2, 2026-12-16, for [SUIT_ME], [suiting] and [MemoryPick.wantsASuggestion] only.
     * Context: with "I'm allergic to peanuts" kept, Big offered "a little peanut butter if you're not allergic",
     * and a vegetarian a turkey sandwich. On twenty suggestion asks with a hard limit kept (an allergy, a diet, no
     * alcohol, no gluten: fixtures/memory-limits.json), read answer by answer, it broke the limit in 5 and then 4
     * or 5 of 20 (a beef Wellington and salmon for a vegetarian, wine for a non-drinker, wheat crackers for a
     * coeliac). The memory was in the prompt each time, a turn back. With this line under the ask: 2 of 20 on each of three runs.
     * A sentence in [TURN_HEAD] instead ("anything you suggest for me has to fit them") gave 3 of 20, and both
     * together 2 of 20 with memories said back unasked ("Biscuit might like something crunchy"), so this alone.
     * Confidence: 0.6. One brain (Big, LiteRT CPU), an emulator, twenty asks, two runs an arm; two asks still miss.
     * Write-up: docs/evals/2026-12-16-memory-limits. Change a word only with that set run again and read.
     * Review: Kev + claude-fable-5.2, 2026-12-16. The count under the ask corrected to the write-up's: three runs (2, 2, 2),
     * not two. Nothing else changed.
     * Review: Kev + claude-fable-5.2, 2026-12-16 (later). Six more runs: 1 to 4 of 20, not a steady 2. The hour in the
     * prompt's context line moves single answers ("craft beer" for a non-drinker at 16:40 only), and two runs a second
     * apart gave 1 and 3. Still better than without (5, 4 or 5). Confidence in "2 of 20" is gone; in "it helps", 0.6.
     */
    const val SUIT_ME = "(Whatever you suggest has to suit what I told you about me.)"

    /** [question] with [SUIT_ME] under it. */
    fun suiting(question: String): String = "$question\n$SUIT_ME"

    /** The memories as the person's own earlier words: [TURN_HEAD], then a line each. Null for none. */
    fun turn(memories: List<KeptMemory>): String? {
        val lines = memories.mapNotNull { KeptMemory.clean(it.text) }.map { "- $it" }
        if (lines.isEmpty()) return null
        return (listOf(TURN_HEAD) + lines).joinToString("\n")
    }

    fun block(memories: List<KeptMemory>): String? {
        // The line is quoted, so a quote mark inside it becomes a plain one: it cannot end the quote early.
        val lines = memories.mapNotNull { KeptMemory.clean(it.text) }.map { "- \"${it.replace('"', '\'')}\"" }
        if (lines.isEmpty()) return null
        return (listOf(HEADER) + lines).joinToString("\n")
    }
}

/** [turn] carried beside the context, for a turn of its own in the prompt; null changes nothing. */
fun EnrichedContext.withMemoryTurn(turn: String?): EnrichedContext {
    if (turn.isNullOrBlank()) return this
    return copy(memoryTurn = turn, hasMemoryContext = true)
}

/** [block] ahead of whatever context the turn already has; null changes nothing. */
fun EnrichedContext.withMemories(block: String?): EnrichedContext {
    if (block.isNullOrBlank()) return this
    val joined = if (context.isBlank()) block else "$block\n\n$context"
    return copy(context = joined, hasMemoryContext = true)
}
