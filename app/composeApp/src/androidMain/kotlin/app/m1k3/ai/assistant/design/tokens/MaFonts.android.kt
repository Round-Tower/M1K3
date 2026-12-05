package app.m1k3.ai.assistant.design.tokens

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import app.m1k3.ai.assistant.R

/**
 * Android Font Implementation
 *
 * Uses local fonts for branded, accessible typography:
 * - Silkscreen: M1K3 brand font (geometric, distinctive)
 * - Roboto: Android default (body text)
 * - JetBrains Mono: Technical monospace (stats/code)
 * - Doto: Caption font (readable, distinctive)
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-05, for JetBrains Mono's bundling only.
 * Prior: Unknown (unsigned file). Every font is now in the APK; nothing is
 * fetched. Confidence 0.85: built and seen on an emulator, not on a phone.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-05 (later) — OpenDyslexic is bundled
 * (Regular and Bold, v0.920, OFL 1.1), the same two files the Mac and iPhone
 * apps ship (macos/M1K3App/Resources/Fonts), for the dyslexia-friendly
 * reading mode.
 */

// Silkscreen font for M1K3 branding
private val silkscreenFontFamily =
    FontFamily(
        Font(R.font.silkscreen_regular, FontWeight.Normal),
        Font(R.font.silkscreen_bold, FontWeight.Bold),
    )

// JetBrains Mono for technical content. Bundled (OFL 1.1, v2.304, from the JetBrains/JetBrainsMono
// repository): it used to be asked of Google Play services' font provider at run time, which is a
// request off the device the person never made, and gave no mono at all on a phone without Play services.
private val jetbrainsMonoFontFamily =
    FontFamily(
        Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
        Font(R.font.jetbrains_mono_medium, FontWeight.Medium),
        Font(R.font.jetbrains_mono_bold, FontWeight.Bold),
    )

// Doto font for captions
private val dotoFontFamily =
    FontFamily(
        Font(R.font.doto_regular, FontWeight.Normal),
        Font(R.font.doto_medium, FontWeight.Medium),
        Font(R.font.doto_bold, FontWeight.Bold),
    )

// OpenDyslexic for the dyslexia-friendly reading mode. Its Bold is weight 800; it stands in for Bold.
private val openDyslexicFontFamily =
    FontFamily(
        Font(R.font.opendyslexic_regular, FontWeight.Normal),
        Font(R.font.opendyslexic_bold, FontWeight.Bold),
    )

// Actual font family implementations
actual val MaFontFamilyBrand: FontFamily = silkscreenFontFamily
actual val MaFontFamilyBody: FontFamily = FontFamily.Default // Roboto on Android
actual val MaFontFamilyMono: FontFamily = jetbrainsMonoFontFamily
actual val MaFontFamilyCaption: FontFamily = dotoFontFamily
actual val MaFontFamilyDyslexia: FontFamily = openDyslexicFontFamily
