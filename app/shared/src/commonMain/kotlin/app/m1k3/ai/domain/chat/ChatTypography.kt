package app.m1k3.ai.domain.chat

/**
 * The numbers behind chat text: size, line height, letter spacing and the gap
 * between paragraphs. One table, so the user's bubble and M1K3's answer cannot
 * drift apart, and so a setting can be changed in one place.
 *
 * The Mac and iPhone apps have the same idea in `ReadingTypography`
 * (macos/Sources/M1K3AnswerBlocks). Two of the candidates below are theirs.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file; [TODAY] is what `MaTypography.bodyLarge` and
 * `MarkdownText` already drew).
 * Context: Kev, 2026-12-05: "the default text, we need to look at the
 * typography of the app". He did not say what is wrong with it, so nothing is
 * changed: [candidates] are drawn side by side for him to pick from, and
 * [default] stays [TODAY] until he does.
 * Confidence: 0.8 on the table; none on which candidate is right, that is Kev's eye.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-05 (later) — Kev saw the three drawn
 * side by side: "all look good. I think in parity with the iPhone on text".
 * [default] is [IPHONE] now. The other two candidates and the specimens that
 * drew them are gone (16 on 24 with letters +0.5, and 16 on 26 with letters
 * +0.2 and 12 between paragraphs, if they are wanted back). [DYSLEXIA] is new:
 * the iPhone's numbers for OpenDyslexic, read by [ReadingMode].
 */
data class ChatTypography(
    /** What the setting is called when it is shown to be picked. */
    val name: String,
    val bodySizeSp: Float,
    val lineHeightSp: Float,
    val trackingSp: Float,
    /** The gap between two blocks: paragraphs, list items, headings. */
    val paragraphGapDp: Float,
) {
    companion object {
        /** The iPhone app's default: the system's 17-point body, no added letter spacing. */
        val IPHONE = ChatTypography("As the iPhone", bodySizeSp = 17f, lineHeightSp = 24f, trackingSp = 0f, paragraphGapDp = 8f)

        /**
         * The iPhone's setting for OpenDyslexic: 15 pt, 6 pt between lines, letters half a point apart.
         * The font's own line is 1.82 em (27.3 at 15), so 6 more makes a line of 33.
         */
        val DYSLEXIA = ChatTypography("Dyslexia-friendly", bodySizeSp = 15f, lineHeightSp = 33f, trackingSp = 0.5f, paragraphGapDp = 8f)

        val default: ChatTypography = IPHONE
    }
}
