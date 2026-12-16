package app.m1k3.ai.domain.chat

import app.m1k3.ai.domain.chat.artifact.ArtifactParser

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

    /**
     * Review: Kev + claude-fable-5.2, 2026-12-07 — an artifact with no page in it is words, and
     * they are shown ([ArtifactParser.unwrapWords]): an answer wrapped whole in the tag had
     * shown as nothing. Confidence unchanged.
     */
    fun displayed(raw: String): String =
        ArtifactParser
            .unwrapWords(raw.replace(reasoning, ""))
            .replace(artifact, "")
            .trim()

    /**
     * The answer's markup with only its reasoning taken off: an `<artifact>` page stays, for the page cards
     * ([app.m1k3.ai.domain.chat.artifact.ArtifactOpenPolicy.pageCards]), so thinking about a page never draws one.
     *
     * Review: Kev + claude-fable-5.2, 2026-12-16 — added with the page cards (pages are found from the text now).
     */
    fun withoutReasoning(raw: String): String = raw.replace(reasoning, "")
}
