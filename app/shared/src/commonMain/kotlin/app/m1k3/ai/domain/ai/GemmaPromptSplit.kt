package app.m1k3.ai.domain.ai

/**
 * Takes a prompt the app has already rendered in Gemma's turn format
 * ([app.m1k3.ai.domain.chat.format.ChatFormat.Gemma4]) apart again, into the
 * pieces a runtime with its own chat template wants: one system instruction,
 * the earlier turns, and the message to answer.
 *
 * llama.cpp takes the rendered string as it is. LiteRT-LM applies the
 * template stored in its model file, so handing it our rendered string would
 * wrap one template in another, and its tokenizer would be reading
 * `<start_of_turn>` as text. This is the same job [ChatMlPromptSplit] does for
 * Gemini Nano, and for the same reason: the persona must reach the model
 * exactly once.
 *
 * Never throws and never drops text: a string with no markers is one user
 * message.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.8 (pure and
 * tested). Prior: none (new file).
 */
object GemmaPromptSplit {
    data class Turn(
        val fromUser: Boolean,
        val content: String,
    )

    data class Split(
        val systemInstruction: String,
        /** Turns before [message], oldest first. */
        val history: List<Turn>,
        /** The user turn to answer. */
        val message: String,
    )

    fun split(rendered: String): Split {
        val system = mutableListOf<String>()
        val turns = mutableListOf<Turn>()
        var from = 0
        var sawMarker = false
        while (true) {
            val open = rendered.indexOf(OPEN, from)
            if (open == -1) break
            sawMarker = true
            val roleEnd = rendered.indexOf('\n', open + OPEN.length)
            if (roleEnd == -1) break
            val role = rendered.substring(open + OPEN.length, roleEnd).trim()
            val close = rendered.indexOf(CLOSE, roleEnd + 1)
            val content = (if (close == -1) rendered.substring(roleEnd + 1) else rendered.substring(roleEnd + 1, close)).trim()
            if (content.isNotEmpty()) {
                when (role) {
                    "system" -> system += content
                    "model" -> turns += Turn(fromUser = false, content = content)
                    else -> turns += Turn(fromUser = true, content = content)
                }
            }
            if (close == -1) break
            from = close + CLOSE.length
        }
        if (!sawMarker) return Split(systemInstruction = "", history = emptyList(), message = rendered.trim())

        val lastUser = turns.indexOfLast { it.fromUser }
        val message = if (lastUser == -1) "" else turns[lastUser].content
        val history = turns.filterIndexed { index, _ -> index != lastUser }
        return Split(systemInstruction = system.joinToString("\n\n"), history = history, message = message)
    }

    private const val OPEN = "<start_of_turn>"
    private const val CLOSE = "<end_of_turn>"
}
