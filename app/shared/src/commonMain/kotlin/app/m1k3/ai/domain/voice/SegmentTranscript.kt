package app.m1k3.ai.domain.voice

/**
 * One voice turn's words, heard across several recogniser segments.
 *
 * Android's recogniser ends a segment on its own pause detection, and its partials are the whole
 * segment so far ("what", "what is", "what is the time"), not new words. So a partial REPLACES the
 * live segment, and only a finished segment is added to what the turn already holds.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file)
 * Context: voice mode showed each word twice on Kev's Pixel: the loop appended every partial.
 * Confidence: 0.9
 */
class SegmentTranscript {
    private var committed = ""
    private var live = ""

    /** The recogniser's latest guess for the segment it is still hearing. */
    fun partial(text: String): String {
        live = text.trim()
        return text()
    }

    /** The segment's final words; the next partial starts a new segment. */
    fun commit(finalText: String): String {
        val words = finalText.trim().ifEmpty { live }
        committed = join(committed, words)
        live = ""
        return text()
    }

    /** The segment ended without a final (an error, a timeout): keep what it last heard. */
    fun commitLive(): String = commit("")

    fun text(): String = join(committed, live)

    fun reset() {
        committed = ""
        live = ""
    }

    private fun join(
        a: String,
        b: String,
    ): String =
        when {
            a.isEmpty() -> b
            b.isEmpty() -> a
            else -> "$a $b"
        }
}
