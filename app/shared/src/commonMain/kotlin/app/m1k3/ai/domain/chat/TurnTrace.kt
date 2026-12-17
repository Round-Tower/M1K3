package app.m1k3.ai.domain.chat

/**
 * One chat turn, as one log line: which engine, which route (web, native tool call, prompt), why
 * the web gate opened or not, which tools were offered and which ran, and what came back (length,
 * tokens, time, artifacts, whether HTML was turned into text, whether the search chip shows).
 *
 * Only ids, counts and the gate's one-word reason go in: never the person's words or the answer's,
 * because the log can be shared from Settings.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file)
 * Context: Kev: "make the chat turns / tools / artefacts easier to debug via logging". A web turn
 * on his Pixel came back as an HTML page and nothing in the log said which route it took.
 * Confidence: 0.85
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 (spoken turns) — marks a voice turn, and an answer the spoken
 * cap cut back to a whole sentence (`cut=sentence`). Confidence unchanged.
 * Review: Kev + claude-opus-5.5, 2026-12-05 (#945's review) — [gate] checks the gate word against what
 * was offered, so the line never says the web was open when the filter shut it. Confidence 0.85.
 * Review: Kev + claude-opus-5.5, 2026-12-15 — the line says why the chip showed (`chip=search:world`)
 * and how a search was reached (`from=chip`, `after=plain`), so the next log can say whether the
 * wider chip saved the retyping. Counts for a shared log only: no analytics, nothing sent. Confidence 0.85.
 * Review: Kev + claude-opus-5.5, 2026-12-15 (night) — `prompt=812/3072`: how many tokens the prompt was of
 * the brain's window, when the engine counts ([app.m1k3.ai.domain.ai.PromptMeter]), with "!" past three
 * quarters. Nothing budgets the whole prompt, so the log says when one is needed. Confidence 0.85.
 * Review: Kev + claude-fable-5.2, 2026-12-17 — `chip=search:asked-first` and `<reason>>shut` for a search held
 * back from another app's text. Confidence unchanged.
 * Review: Kev + claude-opus-5.5, 2026-12-17 — `think` for a turn the brain thought through first, and `empty` for an
 * answer with nothing in it. Two silent voice turns on Kev's Pixel read `ok`, and nothing said the brain had thought.
 * Confidence unchanged.
 */
data class TurnTrace(
    val turn: Int,
    val engine: String,
    val gate: String,
    val offered: List<String>,
    val route: String = "?",
    val runs: List<ToolRun> = emptyList(),
    val answer: Answer? = null,
    val failure: String? = null,
    /** The answer will be said aloud (voice mode): asked for a few sentences, capped. */
    val spoken: Boolean = false,
    /** The spoken cap cut the answer, and it was trimmed back to its last whole sentence. */
    val cutToSentence: Boolean = false,
    /** How an asked-for search was reached ([reachedBy]): `chip`, `plain`, or null. */
    val reached: String? = null,
    /** The prompt's size and the window's, in tokens, when the engine counts them ([PromptMeter]). */
    val promptTokens: Int? = null,
    val windowTokens: Int? = null,
    /** The brain reasoned before it answered ([app.m1k3.ai.domain.ai.ThinkingPolicy]): its tokens hold the thinking too. */
    val thought: Boolean = false,
) {
    data class ToolRun(
        val id: String,
        val ok: Boolean,
        val ms: Long,
        /** How many results a search returned; null for tools that do not search. */
        val sources: Int? = null,
    )

    data class Answer(
        val chars: Int,
        val tokens: Int,
        val ms: Long,
        val artifacts: Int,
        val htmlStripped: Boolean,
        val offersSearch: Boolean,
        /** Why the chip shows (WebGrounding.offerReason); null reads as the answer's own no-live-data. */
        val chip: String? = null,
    )

    fun reached(by: String?) = copy(reached = by)

    fun routed(route: String) = copy(route = route)

    fun ran(run: ToolRun) = copy(runs = runs + run)

    fun answered(
        chars: Int,
        tokens: Int,
        ms: Long,
        artifacts: Int,
        htmlStripped: Boolean,
        offersSearch: Boolean,
        chip: String? = null,
    ) = copy(answer = Answer(chars, tokens, ms, artifacts, htmlStripped, offersSearch, chip))

    fun failed(kind: String) = copy(failure = kind)

    /** How many tokens the prompt was and how many the brain's window holds, as the engine counted them. */
    fun prompted(
        tokens: Int?,
        window: Int?,
    ) = copy(promptTokens = tokens?.takeIf { it > 0 }, windowTokens = window?.takeIf { it > 0 })

    fun trimmedToSentence() = copy(cutToSentence = true)

    companion object {
        /** The reasons that open the web (ToolFilter.webGate). */
        private val OPENS = setOf("asked", "weather", "lookup")

        /** A prompt over three quarters of the window is marked. */
        private const val FULL_OF = 3
        private const val FULL_PARTS = 4

        /**
         * How a search the person asked for was reached, from the turn before it in the same chat:
         * `chip` when the chip was showing and the message is its draft (a tap), `plain` when it
         * follows a plain answer (typed: the retyping the chip is there to save), else null.
         */
        fun reachedBy(
            gate: String,
            isChipDraft: Boolean,
            chipShownBefore: Boolean,
            routeBefore: String?,
        ): String? =
            when {
                gate != "asked" -> null
                // With no turn before it in this sitting (the app was reopened on a chat), the chip's
                // own wording is taken as the chip: nobody types "Search the web for" with that capital.
                isChipDraft && (chipShownBefore || routeBefore == null) -> "chip"
                routeBefore == "plain" -> "plain"
                else -> null
            }

        /**
         * The turn's gate word, checked against what the registry offered: [reason] when they agree,
         * `off` when web search is switched off, and `<reason>>shut` when the reason opens the web
         * but it stayed shut: the filter shut it (a device tool named alongside a lookup), or the text was
         * another app's, which is never searched for (2026-12-17).
         */
        fun gate(
            reason: String,
            webOffered: Boolean,
            webOn: Boolean,
        ): String =
            when {
                webOffered -> reason
                !webOn -> "off"
                reason in OPENS -> "$reason>shut"
                else -> reason
            }
    }

    fun line(): String =
        buildList {
            add("turn $turn")
            add("engine=$engine")
            if (thought) add("think")
            if (spoken) add("spoken")
            add("route=$route")
            add("gate=$gate")
            add("offered=[${offered.joinToString(",")}]")
            if (runs.isNotEmpty()) add("ran=[${runs.joinToString(", ") { it.text() }}]")
            promptTokens?.let { p ->
                // "!" when the prompt alone took most of the window: the answer has little room left.
                val tight = windowTokens != null && p * FULL_PARTS > windowTokens * FULL_OF
                add("prompt=$p" + (windowTokens?.let { "/$it" } ?: "") + if (tight) "!" else "")
            }
            answer?.let { a ->
                add("answer=${a.chars}c ${a.tokens}tok ${a.ms}ms")
                if (a.artifacts > 0) add("artifacts=${a.artifacts}")
                if (a.htmlStripped) add("html=stripped")
                if (a.offersSearch) add(if (a.chip == null || a.chip == "no-live-data") "chip=search" else "chip=search:${a.chip}")
            }
            when (reached) {
                "chip" -> add("from=chip")
                null -> {}
                else -> add("after=$reached")
            }
            if (cutToSentence) add("cut=sentence")
            add(
                when {
                    failure != null -> "failed:$failure"
                    answer != null && answer.chars == 0 -> "empty"
                    answer != null -> "ok"
                    else -> "open"
                },
            )
        }.joinToString(" · ")

    private fun ToolRun.text(): String =
        buildString {
            append(id)
            append(if (ok) " ok" else " failed")
            append(" ${ms}ms")
            sources?.let { append(" ${it}src") }
        }
}
