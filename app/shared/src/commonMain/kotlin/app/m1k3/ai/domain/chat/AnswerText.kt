package app.m1k3.ai.domain.chat

/**
 * What a person sees of an answer: the model's text without its reasoning
 * block or its artifact markup. One function, so the screen, Copy and any
 * other reader of "the answer" agree. Before this, the bubble stripped the
 * text it drew but Copy took the raw string, reasoning included (found in
 * review, 2026-12-04).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.8 (pure and
 * tested; the patterns are the two the bubble already used). Prior: none
 * (new file).
 */
object AnswerText {
    private val reasoning = Regex("< *think *>[\\s\\S]*?</ *think *>", RegexOption.IGNORE_CASE)
    private val artifact = Regex("<artifact[^>]*>[\\s\\S]*?</artifact>", RegexOption.IGNORE_CASE)

    fun displayed(raw: String): String = raw.replace(reasoning, "").replace(artifact, "").trim()
}
