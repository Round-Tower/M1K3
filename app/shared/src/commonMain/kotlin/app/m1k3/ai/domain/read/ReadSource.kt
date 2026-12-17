package app.m1k3.ai.domain.read

import kotlin.math.min

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-17. Prior: ports the Mac's ReadSource.swift (ReadSource, ReadRoute)
 * (Kev + claude-opus-5.5, 2026-11-14, Confidence 0.85, reviewed on #833 and for localisation, 2026-11-19) and the
 * composition ChatSession.runRead does around the reader.
 * Context: Kev, 17 Dec: Android reads documents. A text the user handed M1K3 to read, cleaned ONCE when it is
 * made (what is stored, re-read and kept is what the brain saw), and the rule for when a send is a read
 * rather than a chat turn: only prose and tabular files, and only when the words ask ABOUT them. ReadPlan is
 * the rest of the route as pure data: budget, fit, fence; the screen and the model call come later.
 * Confidence: 0.8. Not ported: the Mac's Codable (Android stores a source its own way; `restore` is the
 * decode path and runs the same re-clean), `keptStatus` (UI copy, localised with the screen) and the
 * `FileAttachment` type (ReadFile is the two fields the route reads).
 * Review: Kev + claude-opus-5.5, 2026-12-17 — ReadPlan fits again at the kept text's own density (a table after
 *   prose overflowed the window) and asks nothing when nothing was kept.
 */

/** A file the user attached: its name and the text extracted from it. */
data class ReadFile(
    val filename: String,
    val extractedText: String,
)

/** What a text read is called, its cleaned text, and whether the cap cut it. */
class ReadSource private constructor(
    /** What to call it: a filename, a page title, or "Pasted text". */
    val title: String,
    /** The cleaned text. */
    val text: String,
    /** True when the cap cut the text: Keep files only the first [CHARACTER_CAP] characters. */
    val capped: Boolean,
) {
    override fun equals(other: Any?): Boolean = other is ReadSource && title == other.title && text == other.text && capped == other.capped

    override fun hashCode(): Int = (title.hashCode() * 31 + text.hashCode()) * 31 + capped.hashCode()

    override fun toString(): String = "ReadSource(title=$title, ${text.length} characters, capped=$capped)"

    companion object {
        /**
         * The most text a source keeps after cleaning. A read sees a few thousand characters of it, and the
         * source is stored with the conversation it was read in, so the cap is about twice a composer file's.
         */
        const val CHARACTER_CAP = 100_000

        /** A title reaches grounding (the brain reads it), so it stays plain English. */
        const val PASTED_TITLE = "Pasted text"
        const val TITLE_CAP = 120

        /** A source from raw text, cleaned and capped; null when nothing readable is left. */
        fun create(
            title: String,
            raw: String,
        ): ReadSource? {
            val bounded = if (raw.length > CHARACTER_CAP * 2) raw.takeWhole(CHARACTER_CAP * 2) else raw
            val whole = ReadSanitizer.clean(bounded)
            val cleaned = whole.takeWhole(CHARACTER_CAP)
            if (cleaned.isBlank()) return null
            return ReadSource(
                title = cleanTitle(ReadSanitizer.clean(title)),
                text = cleaned,
                capped = bounded.length < raw.length || whole.length > CHARACTER_CAP,
            )
        }

        /**
         * The composer's attached files as one source: one file keeps its name; several are each headed by
         * their name, and the source is named for the first. Null when none has text.
         */
        fun fromFiles(files: List<ReadFile>): ReadSource? {
            val first = files.firstOrNull() ?: return null
            val raw =
                if (files.size == 1) {
                    first.extractedText
                } else {
                    files.joinToString("\n\n") { "${it.filename}\n\n${it.extractedText}" }
                }
            val title =
                if (files.size == 1) first.filename else "${first.filename} and ${grouped(files.size - 1)} more"
            return create(title, raw)
        }

        /**
         * A stored source, cleaned AGAIN on the way back in: the payload is a file on disk, and everything
         * downstream ("Ask more", Keep) trusts `text` to be clean. Only the injection stages run
         * ([ReadSanitizer.recleaned]), which leave clean text unchanged, so an honest record restores to
         * itself. A record from before `capped` existed passes null and reads false.
         */
        fun restore(
            title: String,
            text: String,
            capped: Boolean?,
        ): ReadSource =
            ReadSource(
                title = cleanTitle(ReadSanitizer.recleaned(title)),
                text = ReadSanitizer.recleaned(text).takeWhole(CHARACTER_CAP),
                capped = capped ?: false,
            )

        /** The title reaches grounding and the banner: cleaned like the text, one line, capped. */
        private fun cleanTitle(cleaned: String): String {
            val name = cleaned.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
            return if (name.isEmpty()) PASTED_TITLE else name.takeWhole(TITLE_CAP)
        }

        /** A count grouped the English way ("1,000"), whatever the device's region: the title is model-facing. */
        private fun grouped(number: Int): String =
            number
                .toString()
                .reversed()
                .chunked(3)
                .joinToString(",")
                .reversed()
    }
}

/**
 * When a composer send is a READ rather than a chat turn. A read answers questions briefly from the text; it
 * cannot write code, draft an email or translate. So a file is read only when every file is prose and the
 * words ask ABOUT it (blank, a question, a summary). Anything else keeps the chat turn, so a wrong call costs
 * nothing new.
 */
object ReadRoute {
    /**
     * Prose and tabular text. Code and markup (html, xml, kt, js...) stay chat: the read's sanitiser would
     * strip their tags, and their asks are usually "write" or "fix".
     */
    val proseExtensions: Set<String> = setOf("txt", "text", "md", "markdown", "csv", "tsv", "log")

    private val askingWords =
        setOf(
            "what",
            "when",
            "where",
            "who",
            "whom",
            "whose",
            "which",
            "why",
            "how",
            "is",
            "are",
            "was",
            "were",
            "does",
            "do",
            "did",
            "can",
            "could",
            "should",
            "would",
            "will",
            "has",
            "have",
            "list",
            "summarise",
            "summarize",
            "summary",
            "tl",
            "tldr",
            "explain",
            "find",
            "any",
            "give",
        )

    fun reads(
        files: List<ReadFile>,
        draft: String,
    ): Boolean {
        if (files.isEmpty() || !files.all { fileExtension(it.filename) in proseExtensions }) return false
        return asks(draft)
    }

    /** Blank, ending in a question mark, or opening with a word that asks. */
    internal fun asks(draft: String): Boolean {
        val trimmed = draft.trim()
        if (trimmed.isEmpty() || trimmed.endsWith("?")) return true
        val first = trimmed.lowercase().split(Regex("[^\\p{L}]")).firstOrNull { it.isNotEmpty() } ?: ""
        return first in askingWords
    }

    /** What follows the last dot of the last path component, lowercased; a name that only starts with a dot has none. */
    private fun fileExtension(name: String): String {
        val last = name.substringAfterLast('/')
        val dot = last.lastIndexOf('.')
        return if (dot <= 0) "" else last.substring(dot + 1).lowercase()
    }
}

/**
 * One read, ready for a brain: the instructions, the fenced prompt, the question as asked, and how the text
 * was fitted. The route's composition without the session or the model: [prepare] is what the Mac's
 * `ChatSession.runRead` does between "the user asked" and "the reader is called".
 */
class ReadPlan private constructor(
    val instructions: String,
    val prompt: String,
    val question: String,
    val fit: ReadCompressor.Fit,
) {
    companion object {
        /** Which compressor strategy a read ships with: EXTRACTIVE until a paired eval arm beats it. */
        val strategy = ReadCompressor.Strategy.EXTRACTIVE

        /**
         * The plan for [question] about [source] in a [windowTokens] window, or null when the window leaves
         * no room for any text (the brain cannot read here, and is never asked).
         */
        fun prepare(
            source: ReadSource,
            question: String,
            windowTokens: Int,
        ): ReadPlan? {
            val asked = ReadPrompt.question(question)
            val budget = ReadBudget.characters(windowTokens, asked, source.text)
            if (budget <= 0) return null
            // The default ask ("what are its main points?") is a summary: no words to rank by, so the
            // compressor spreads across the whole text instead of chasing passages that say "point".
            val query = if (asked == ReadPrompt.DEFAULT_QUESTION) "" else asked
            var fit = ReadCompressor.fit(source.text, query, budget, strategy)
            // The density was read from the text's opening; the passages kept may be denser (a table after
            // prose). Fit again at the kept text's own density, and at worst at a token a character.
            for (attempt in 0 until 3) {
                val room = ReadBudget.characters(windowTokens, asked, fit.text)
                if (fit.text.length <= room) break
                fit = ReadCompressor.fit(source.text, query, min(room, fit.text.length - 1), strategy)
            }
            if (fit.text.length > ReadBudget.characters(windowTokens, asked, fit.text)) {
                fit = ReadCompressor.fit(source.text, query, ReadBudget.charactersAtWorst(windowTokens, asked), strategy)
            }
            // Room for so little that nothing was kept: the brain is not asked about an empty fence.
            if (fit.text.isBlank()) return null
            return ReadPlan(ReadPrompt.INSTRUCTIONS, ReadPrompt.prompt(fit.text, asked, fit.cut), asked, fit)
        }
    }
}

/**
 * A question about one document, for the turn to read it ([ReadPlan]): the document is the turn's only source. No
 * persona, chat, memory, note or tool rides with it, and the answer is never said back in a later turn.
 * Signed: Kev + claude-opus-5.5, 2026-12-17. Prior: none (Android's own).
 */
data class DocumentAsk(
    val source: ReadSource,
    val question: String,
)
