package app.m1k3.ai.assistant.design.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaTypography

/**
 * M1K3's theme.
 *
 * One scheme, always dark: black, white ink, and an accent that belongs to
 * the system, not to M1K3 (macos/docs/DESIGN_DOCTRINE.md, principle 1: the
 * container is the platform's, the creature is M1K3's). The iPhone app takes
 * the system tint for its buttons; here the accent is whatever [accent] the
 * platform hands in (Material You on Android 12+), and [MaColors.Ink] where
 * there is none. There is no light mode and no accent setting (principle 4).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.7. The orange brand
 * accent this replaces was never on the Mac or iPhone app; whether the system
 * accent reads well on Kev's Pixel is a hand check. Prior: Unknown (the file
 * carried no signature; its earlier header named the orange scheme).
 */

/** The accent roles a platform may supply. Everything else in the scheme is M1K3's. */
data class MaAccent(
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
) {
    companion object {
        /** No system accent to borrow: white ink on black, as the face is drawn. */
        val ink =
            MaAccent(
                primary = MaColors.Ink,
                onPrimary = MaColors.Black,
                primaryContainer = MaColors.BgHighElevated,
                onPrimaryContainer = MaColors.Ink,
            )
    }
}

/** The dark scheme around an [accent]: black surfaces and white-alpha layers, whatever the accent is. */
fun maColorScheme(accent: MaAccent = MaAccent.ink): ColorScheme =
    darkColorScheme(
        primary = accent.primary,
        onPrimary = accent.onPrimary,
        primaryContainer = accent.primaryContainer,
        onPrimaryContainer = accent.onPrimaryContainer,
        secondary = MaColors.BgElevated,
        onSecondary = MaColors.TextPrimary,
        secondaryContainer = MaColors.BgElevated,
        onSecondaryContainer = MaColors.TextPrimary,
        tertiary = MaColors.Info,
        onTertiary = MaColors.White,
        tertiaryContainer = MaColors.InfoBg,
        onTertiaryContainer = MaColors.Info,
        background = MaColors.BgPrimary,
        onBackground = MaColors.TextPrimary,
        surface = MaColors.BgPrimary,
        onSurface = MaColors.TextPrimary,
        surfaceVariant = MaColors.BgSecondary,
        onSurfaceVariant = MaColors.TextSecondary,
        surfaceTint = Color.Transparent,
        // Menus, sheets and dialogs sit on these: near-black greys, never the accent's tint.
        surfaceContainerLowest = MaColors.BgPrimary,
        surfaceContainerLow = Color(0xFF101012),
        surfaceContainer = Color(0xFF161618),
        surfaceContainerHigh = Color(0xFF1C1C1F),
        surfaceContainerHighest = Color(0xFF242428),
        inverseSurface = MaColors.White,
        inverseOnSurface = MaColors.Black,
        inversePrimary = accent.onPrimary,
        error = MaColors.Error,
        onError = MaColors.White,
        errorContainer = MaColors.ErrorBg,
        onErrorContainer = MaColors.Error,
        outline = MaColors.BorderLight,
        outlineVariant = MaColors.BorderSubtle,
        scrim = MaColors.ScrimMedium,
    )

@Composable
fun MaTheme(
    accent: MaAccent = MaAccent.ink,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = maColorScheme(accent),
        typography = MaTypography,
        content = content,
    )
}
