package app.m1k3.ai.domain.ear

import app.m1k3.ai.domain.recorder.RecordingMoments
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * One listen's words, from tinyasr's events (third_party/tinyasr/include/tinyasr.h): words that are final are
 * added, words still open replace the last open ones, and a likely end of turn is noted.
 *
 * Signed: Kev + claude-opus-5-6, 2026-12-31
 * Prior: none (new file).
 * Confidence: 0.85. Voice mode still ends a turn by its own clock (SilenceEndpointer); [turnEnded] ends a segment.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (asking recordings) — [whole] keeps when each word began.
 */
class EarTranscript {
    /** What was said in a piece of sound, and when each word of it began, in milliseconds from the piece's start. */
    data class Heard(
        val text: String,
        val starts: List<Int>,
    )

    private var committed = ""
    private var open = ""

    private var ended = false

    /** Whether the library thinks the speaker has finished: over a half, by its own header's rule, and something was said. */
    val turnEnded: Boolean get() = ended && text.isNotEmpty()

    val text: String get() = listOf(committed, open).filter { it.isNotEmpty() }.joinToString(" ")

    fun hear(events: String) {
        if (events.isBlank()) return
        for (event in array(events)) {
            val fields = event as? JsonObject ?: continue
            when (fields["type"]?.jsonPrimitive?.content) {
                "commit" -> {
                    committed = listOf(committed, undotted(said(fields["words"]))).filter { it.isNotEmpty() }.joinToString(" ")
                    open = ""
                }

                "replace" -> {
                    committed = undotted(said(fields["words"]))
                    open = ""
                }

                "partial" -> {
                    val now = listOf(said(fields["open"]), said(fields["tail"])).filter { it.isNotEmpty() }.joinToString(" ")
                    open = undotted(now)
                    if (open.isNotEmpty()) ended = false
                }

                "eou" -> {
                    ended = (fields["p"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0) > 0.5
                }
            }
        }
    }

    companion object {
        /** What was said in a whole piece of sound, from the parts [json] holds in order. */
        fun whole(json: String): Heard {
            val words = mutableListOf<String>()
            val starts = mutableListOf<Int>()
            for (part in array(json)) {
                for (word in (part as? JsonArray).orEmpty()) {
                    val fields = word as? JsonObject ?: continue
                    val at = fields["start"]?.jsonPrimitive?.content?.toDoubleOrNull()?.let { (it * 1000).toInt() } ?: RecordingMoments.UNKNOWN
                    // One of the library's words can hold a space: each word as it will be counted has a time.
                    for (spoken in RecordingMoments.words(fields["text"]?.jsonPrimitive?.content.orEmpty())) {
                        words += spoken
                        starts += at
                    }
                }
            }
            return Heard(words.joinToString(" "), starts)
        }

        /** "..." is the library's word that the speaker goes on. Kept, it would read as a full stop. */
        private fun undotted(words: String): String = words.removeSuffix("...").removeSuffix("…").trimEnd()

        private fun array(json: String): JsonArray = Json.parseToJsonElement(json) as? JsonArray ?: throw IllegalArgumentException("not a list")

        private fun said(words: JsonElement?): String =
            (words as? JsonArray)
                .orEmpty()
                .mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.content?.trim() }
                .filter { it.isNotEmpty() }
                .joinToString(" ")
    }
}
