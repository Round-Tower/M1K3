package app.m1k3.ai.domain.read

import kotlinx.coroutines.flow.Flow
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-17. Prior: ports the Mac's TextReading.swift
 * (Kev + claude-opus-5.5, 2026-11-14, Confidence 0.8; the numeric floor reviewed the same day, 0.85).
 * Context: Kev, 17 Dec: Android reads documents. The seam for "read this and answer me": the caller's
 * instructions (ReadPrompt.INSTRUCTIONS, a task, never the persona) and one prompt holding the fenced text
 * and the question; no tools, no grounding, no history, thinking off, streamed. The window is an INPUT to the
 * budget (the Mac hard-codes 2,560 and 4,096 per brain; Android's brains differ by device tier: Big on LiteRT
 * reads in 3,072 tokens on Kev's Pixel), and the Mac's 400-token answer reserve and 0.85 margin stay, the
 * numbers its tokenizer check measured (docs/evals/2026-11-14-read-blind/).
 * Confidence: 0.8. Unmeasured on Android: whether Gemma's tokenizer sits under the Mac's chars-per-token
 * estimate on the blind set's texts; the on-device eval decides, and the margin is the one knob.
 * DEVIATION: ReadFailureReply drops the Mac's Apple-only failure classes (LookDeclined, AFMFailure), and its
 * "cannot read" sentence no longer names Mini and Lil, which are Mac brains.
 * Review: Kev + claude-opus-5.5, 2026-12-17 — CANNOT_READ now says what failed (no room for the text
 *   and an answer) and the two ways out; the old copy blamed the device. Confidence 0.75.
 * Review: Kev + claude-opus-5.5, 2026-12-17 — the question is costed at its own density (a CJK question ate the
 *   margin); charactersAtWorst, a token a character, for ReadPlan's last resort.
 */

/** A brain that can read a text and answer about it as a stream, outside a chat turn. */
interface TextReading {
    /**
     * CUMULATIVE snapshots of the answer (each element is the whole answer so far). The flow fails when the
     * backend cannot read or the model fails; cancelling the collector stops the generation.
     */
    fun read(
        instructions: String,
        prompt: String,
    ): Flow<String>

    /** The context window a read gets on this backend, in tokens; 0 when it cannot read. */
    val readContextTokens: Int
}

val TextReading.canRead: Boolean get() = readContextTokens > 0

/** What a flow throws when the active backend cannot read on this device. */
class CannotReadException : IllegalStateException("active backend cannot read on this device")

object TextReadingError {
    /** The system turn of a read, trimmed. NEVER the persona: blank instructions fail loudly. */
    fun instructions(text: String): String {
        val trimmed = text.trim()
        require(trimmed.isNotEmpty()) { "a read needs instructions" }
        return trimmed
    }
}

/** How many characters of text a read can carry in a window. */
object ReadBudget {
    /** The answer's room. A read is usually a sentence or two; a list or a summary needs more. */
    const val ANSWER_TOKENS = 400

    /** Prose's chars-per-token estimate, the one the history budget uses. */
    const val PROSE_CHARS_PER_TOKEN = 3.5

    /** Tokenizers differ: keep a margin. */
    const val MARGIN = 0.85

    /** The template's own turns, in tokens. */
    private const val TEMPLATE_TOKENS = 32

    /** Letters under U+0250 are Latin (and its extensions): about four and a half to a token. */
    private const val LATIN_LIMIT = 0x0250

    /**
     * Characters a token for THIS text, estimated from its make-up: letters run about four and a half to a
     * token, digits and punctuation about one each (tokenizers split numbers, some digit by digit). Prose
     * comes out at about 3.5; a CSV export near 2. Clamped to 1.0 to 3.5 (a numbers-only CSV measured a
     * character a token on three brains), read from the first 20,000 characters.
     */
    fun charsPerToken(text: String): Double {
        var letters = 0.0
        var wide = 0.0
        var dense = 0.0
        var spaces = 0.0
        var count = 0.0
        for (character in text.takeWhole(20000)) {
            count += 1
            when {
                character.isWhitespace() -> spaces += 1

                // A letter outside Latin (CJK, Arabic, Devanagari) is nearer a token a character.
                character.isLetter() -> if (character.code < LATIN_LIMIT) letters += 1 else wide += 1

                else -> dense += 1
            }
        }
        if (count <= 0) return PROSE_CHARS_PER_TOKEN
        val tokens = letters / 4.5 + wide / 1.2 + dense + spaces / 10
        return min(PROSE_CHARS_PER_TOKEN, max(1.0, count / max(tokens, 1.0)))
    }

    /**
     * How many characters of [text] (or of prose, when no text is given) fit beside the instructions, the
     * question and the answer in [windowTokens]. 0 when nothing fits (the brain cannot read here).
     */
    fun characters(
        windowTokens: Int,
        question: String,
        text: String? = null,
    ): Int = room(windowTokens, question, text?.let(::charsPerToken) ?: PROSE_CHARS_PER_TOKEN)

    /** [characters] for a text a token a character: the room that holds whatever was kept. */
    fun charactersAtWorst(
        windowTokens: Int,
        question: String,
    ): Int = room(windowTokens, question, 1.0)

    private fun room(
        windowTokens: Int,
        question: String,
        ratio: Double,
    ): Int {
        // The frame is the app's own English; the question is costed at its own density (a pasted CJK
        // question runs near a token a character: code review, 2026-12-17).
        val fixedChars = ReadPrompt.INSTRUCTIONS.length + ReadPrompt.prompt("", "", cut = true).length
        val questionTokens = ceil(question.length / charsPerToken(question)).toInt()
        val fixedTokens = ceil(fixedChars / PROSE_CHARS_PER_TOKEN).toInt() + questionTokens + TEMPLATE_TOKENS
        val free = windowTokens - ANSWER_TOKENS - fixedTokens
        if (free <= 0) return 0
        return (free * ratio * MARGIN).toInt()
    }
}

/** What M1K3 says when a read fails: never a guess at what the text says. */
object ReadFailureReply {
    const val TRY_AGAIN = "I couldn't read that just now. Try again in a moment."

    /** A read stopped before its first word: a line, so the text it was about stays reachable. */
    const val STOPPED = "Stopped before an answer."

    /** No room to read once the instructions and the question are in: a shorter ask, or a bigger brain. */
    const val CANNOT_READ = "This brain hasn't room to read that and answer. Try a shorter question, or switch to Big in Settings."

    fun reply(error: Throwable): String =
        when (error) {
            is CannotReadException -> CANNOT_READ
            else -> TRY_AGAIN
        }
}
