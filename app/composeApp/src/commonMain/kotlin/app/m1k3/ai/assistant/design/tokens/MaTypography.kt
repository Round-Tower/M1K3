package app.m1k3.ai.assistant.design.tokens

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.m1k3.ai.domain.chat.ChatTypography
import app.m1k3.ai.domain.chat.ReadingMode
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * M1K3 AI Typography System
 *
 * Custom branded typography with local fonts:
 * - Silkscreen: M1K3 brand font (regular weight for optimal legibility)
 * - Roboto: Android default for body text (optimal readability)
 * - JetBrains Mono: Technical monospace for stats/code
 * - Doto: Caption font for secondary text and descriptions
 *
 * Material3 type scale optimized for mobile readability and terminal aesthetic.
 * Scale: 7 levels from 12sp (label) to 57sp (display)
 * Line heights: 1.25-1.5x for optimal readability
 */
val MaTypography =
    Typography(
        // ============================================
        // Display Styles - Large marketing/hero text
        // Uses Silkscreen (brand font) for strong visual identity
        // ============================================
        displayLarge =
            TextStyle(
                fontFamily = MaFontFamilyBrand,
                fontWeight = FontWeight.Normal,
                fontSize = 57.sp,
                lineHeight = 64.sp,
                letterSpacing = (-0.25).sp,
            ),
        displayMedium =
            TextStyle(
                fontFamily = MaFontFamilyBrand,
                fontWeight = FontWeight.Normal,
                fontSize = 45.sp,
                lineHeight = 52.sp,
                letterSpacing = 0.sp,
            ),
        displaySmall =
            TextStyle(
                fontFamily = MaFontFamilyBrand,
                fontWeight = FontWeight.Normal,
                fontSize = 36.sp,
                lineHeight = 44.sp,
                letterSpacing = 0.sp,
            ),
        // ============================================
        // Headline Styles - Section headers
        // Uses Silkscreen for branded section headers
        // ============================================
        headlineLarge =
            TextStyle(
                fontFamily = MaFontFamilyBrand,
                fontWeight = FontWeight.Normal,
                fontSize = 32.sp,
                lineHeight = 40.sp,
                letterSpacing = 0.sp,
            ),
        headlineMedium =
            TextStyle(
                fontFamily = MaFontFamilyBrand,
                fontWeight = FontWeight.Normal,
                fontSize = 28.sp,
                lineHeight = 36.sp,
                letterSpacing = 0.sp,
            ),
        // headlineSmall carries multi-line copy (onboarding taglines, error
        // text) — never the blocky brand font at that length; Silkscreen
        // stays for headlineMedium/Large's short, single-line moments.
        headlineSmall =
            TextStyle(
                fontFamily = MaFontFamilyBody,
                fontWeight = FontWeight.Normal,
                fontSize = 24.sp,
                lineHeight = 32.sp,
                letterSpacing = 0.sp,
            ),
        // ============================================
        // Title Styles - Component headers, app bars
        //
        // Normal type, not the brand pixel font. The pixel font is a
        // costume M1K3 wears (his face, the wordmark, waking-up moments) —
        // never Apple/Android's own chrome (screen titles, dialog titles,
        // rendered markdown headings). See macos/docs/DESIGN_DOCTRINE.md
        // principles 1–2. Screen titles ("Settings", "Memories",
        // "Conversations") default to this role via TopAppBar.
        // ============================================
        titleLarge =
            TextStyle(
                fontFamily = MaFontFamilyBody,
                fontWeight = FontWeight.SemiBold,
                fontSize = 22.sp,
                lineHeight = 28.sp,
                letterSpacing = 0.sp,
            ),
        titleMedium =
            TextStyle(
                fontFamily = MaFontFamilyBody,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                lineHeight = 24.sp,
                letterSpacing = 0.15.sp,
            ),
        titleSmall =
            TextStyle(
                fontFamily = MaFontFamilyBody,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                letterSpacing = 0.1.sp,
            ),
        // ============================================
        // Body Styles - Main content text
        // Uses system Roboto for optimal readability
        // ============================================
        bodyLarge =
            TextStyle(
                fontFamily = MaFontFamilyBody,
                fontWeight = FontWeight.Normal,
                fontSize = 16.sp,
                lineHeight = 24.sp,
                letterSpacing = 0.5.sp,
            ),
        bodyMedium =
            TextStyle(
                fontFamily = MaFontFamilyBody,
                fontWeight = FontWeight.Normal,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                letterSpacing = 0.25.sp,
            ),
        bodySmall =
            TextStyle(
                fontFamily = MaFontFamilyBody,
                fontWeight = FontWeight.Normal,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                letterSpacing = 0.4.sp,
            ),
        // ============================================
        // Label Styles - Buttons, chips, badges
        // Uses system Roboto for UI consistency
        // ============================================
        labelLarge =
            TextStyle(
                fontFamily = MaFontFamilyBody,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                letterSpacing = 0.1.sp,
            ),
        labelMedium =
            TextStyle(
                fontFamily = MaFontFamilyBody,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                letterSpacing = 0.5.sp,
            ),
        labelSmall =
            TextStyle(
                fontFamily = MaFontFamilyBody,
                fontWeight = FontWeight.Medium,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                letterSpacing = 0.5.sp,
            ),
    )

// ============================================
// Chat text - the user's bubble and M1K3's answer
// ============================================

/**
 * How chat text is set. The numbers live in the domain's [ChatTypography];
 * this is the one place the chat reads them, so a specimen (or one day a
 * reading setting) can swap the whole table.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-05, for this block only. Prior: Unknown
 * (the rest of the file is unsigned). The default draws exactly what
 * `bodyLarge` drew. Confidence 0.85.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-05 (later) — Kev picked the iPhone's
 * setting, so the default no longer equals `bodyLarge`, and the composition
 * local that let a specimen swap the table is gone with the specimens.
 */
/** The body style for chat text in one setting: `bodyLarge` with that setting's size, line height and letter spacing. */
fun chatBodyStyle(type: ChatTypography = ChatTypography.default): TextStyle =
    MaTypography.bodyLarge.copy(
        fontSize = type.bodySizeSp.sp,
        lineHeight = type.lineHeightSp.sp,
        letterSpacing = type.trackingSp.sp,
    )

// ============================================
// M1K3's answers - set in the reading mode the person picked
// ============================================

/**
 * The reading mode M1K3's answers are drawn in. The chat provides the saved
 * pick; anything outside it (a preview, the welcome line) gets Default.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-05, for this block only. Prior: Unknown.
 * Kev: "in parity with the iPhone on text - we also need our Default Serif font,
 * dyslexia, bionic reader". Confidence 0.8.
 */
val LocalReadingMode = staticCompositionLocalOf { ReadingMode.default }

/** The typeface an answer is drawn in. Bionic keeps the default face: its change is the bold word starts. */
fun replyFontFamily(mode: ReadingMode): FontFamily =
    when (mode) {
        ReadingMode.STANDARD, ReadingMode.BIONIC -> MaFontFamilyBody
        ReadingMode.SERIF -> FontFamily.Serif
        ReadingMode.DYSLEXIA -> MaFontFamilyDyslexia
    }

/** The body style of an answer in [mode]. Default is exactly what the person's own bubble is drawn in. */
fun replyBodyStyle(mode: ReadingMode): TextStyle =
    when (mode) {
        ReadingMode.STANDARD, ReadingMode.BIONIC -> chatBodyStyle(mode.typography)
        ReadingMode.SERIF, ReadingMode.DYSLEXIA -> chatBodyStyle(mode.typography).copy(fontFamily = replyFontFamily(mode))
    }

/** The gap between two blocks of an answer in the current reading mode. */
@Composable
@ReadOnlyComposable
fun replyParagraphGap(): Dp = LocalReadingMode.current.typography.paragraphGapDp.dp

// ============================================
// Caption Styles - Secondary text, descriptions
// Uses Doto font for distinctive, readable captions
// ============================================

val MaTypographyCaptionLarge =
    TextStyle(
        fontFamily = MaFontFamilyCaption,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    )

val MaTypographyCaptionMedium =
    TextStyle(
        fontFamily = MaFontFamilyCaption,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.25.sp,
    )

val MaTypographyCaptionSmall =
    TextStyle(
        fontFamily = MaFontFamilyCaption,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp,
    )

/**
 * Typography Usage Guidelines
 *
 * Display: Hero sections, splash screens (displayLarge/Medium/Small)
 * Headline: Section headers, page titles (headlineLarge/Medium/Small)
 * Title: Component headers, dialog titles, app bar (titleLarge/Medium/Small)
 * Body: Paragraph text, list items, chat messages (bodyLarge/Medium/Small)
 * Label: Buttons, chips, metadata, badges (labelLarge/Medium/Small)
 * Caption: Secondary text, descriptions, metadata (captionLarge/Medium/Small)
 *
 * Example Usage:
 * ```kotlin
 * Text(
 *     text = "M1K3 AI",
 *     style = MaterialTheme.typography.displayLarge
 * )
 *
 * Text(
 *     text = "Secondary description",
 *     style = MaterialTheme.typography.captionMedium
 * )
 * ```
 */
