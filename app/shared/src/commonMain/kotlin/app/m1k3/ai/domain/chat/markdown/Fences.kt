// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file).
// Context: MarkdownParser and CodeBlockDetector each decided "a line starting with ``` closes the fence", so a page
// with a ```js line inside a <pre> ended early, in two places that could disagree. One rule, shared: a fence opens on
// a run of backticks and closes only on a line of at least that many and nothing else. Confidence: 0.85.
package app.m1k3.ai.domain.chat.markdown

object Fences {
    private const val TICK = '`'
    private const val MIN = 3

    /** An opening fence line: how many backticks it opened with, and the words after them (the tag), trimmed. */
    data class Opening(val ticks: Int, val tag: String)

    /** [line] as an opening fence, or null when it is not one (fewer than three backticks, after any indent). */
    fun opening(line: String): Opening? {
        val trimmed = line.trim()
        val ticks = trimmed.takeWhile { it == TICK }.length
        return if (ticks >= MIN) Opening(ticks, trimmed.drop(ticks).trim()) else null
    }

    /** Whether [line] closes a fence opened with [ticks] backticks: that many or more, and nothing else but blanks. */
    fun closes(
        line: String,
        ticks: Int,
    ): Boolean {
        val trimmed = line.trim()
        return trimmed.length >= ticks && trimmed.all { it == TICK }
    }
}
