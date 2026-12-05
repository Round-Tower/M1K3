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
        /** Material 3's body-large as it ships: 16 on 24, letters spaced out by half a point. */
        val TODAY = ChatTypography("Today", bodySizeSp = 16f, lineHeightSp = 24f, trackingSp = 0.5f, paragraphGapDp = 8f)

        /** The iPhone app's default: the system's 17-point body, no added letter spacing. */
        val IPHONE = ChatTypography("As the iPhone", bodySizeSp = 17f, lineHeightSp = 24f, trackingSp = 0f, paragraphGapDp = 8f)

        /** The Mac app's proportions (15 pt with 5 pt between lines, letters a touch open, 12 pt between paragraphs). */
        val ROOMIER = ChatTypography("Roomier", bodySizeSp = 16f, lineHeightSp = 26f, trackingSp = 0.2f, paragraphGapDp = 12f)

        val candidates: List<ChatTypography> = listOf(TODAY, IPHONE, ROOMIER)

        val default: ChatTypography = TODAY
    }
}
