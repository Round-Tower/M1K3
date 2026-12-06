package app.m1k3.ai.assistant.home

import android.content.Context
import android.os.Build
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.domain.home.HomeBackdrop

/**
 * The home's colours. Behind Life or black it is M1K3's own ink on black, as before. Behind the
 * phone's wallpaper it takes the phone's Material You colours (the ones Android draws from that
 * wallpaper, Android 12+), so the cards, the field, the icons and the clock sit in the picture
 * instead of on it.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, with Cartogram behind the home on his Pixel: "we need to support Material 3
 * colours - it looks amazing with Cartogram as a backdrop, but doesn't quite blend". Which role
 * takes which colour, that it is the dark scheme always (the home is light ink over a dimmed
 * picture), and that Life and black keep M1K3's own ink are my calls.
 * Confidence: 0.6 (seen on an emulator and Kev's Pixel with one wallpaper; a pale wallpaper and
 * Android 11 and below, which keep the ink, are untried).
 */
@Immutable
data class HomePalette(
    val ink: Color,
    val secondary: Color,
    val muted: Color,
    /** What the home paints behind everything, and dims the wallpaper with. */
    val base: Color,
    /** The clock, the heartbeat, the dot on an icon. */
    val accent: Color,
    val card: Color,
    val field: Color,
    val chip: Color,
    val chipLit: Color,
    val onChipLit: Color,
    /** A panel (Today, Look, Senses) over the home. */
    val sheet: Color,
    /** Behind a themed app icon, and the icon's own line. */
    val iconPlate: Color,
    val iconInk: Color,
    /** Whether these came from the phone (true) or are M1K3's own (false). */
    val fromPhone: Boolean,
) {
    companion object {
        /** M1K3's own ink on black: exactly what the home wore before this file. */
        val Mono =
            HomePalette(
                ink = MaColors.Ink,
                secondary = MaColors.TextSecondary,
                muted = MaColors.TextMuted,
                base = MaColors.Black,
                accent = MaColors.Ink,
                card = MaColors.Ink.copy(alpha = 0.06f),
                field = MaColors.Ink.copy(alpha = 0.10f),
                chip = MaColors.Ink.copy(alpha = 0.10f),
                chipLit = MaColors.Ink,
                onChipLit = MaColors.Black,
                sheet = Color(0xFF0E0E0E),
                iconPlate = Color.Transparent,
                iconInk = MaColors.Ink,
                fromPhone = false,
            )

        /** The palette for [backdrop]: the phone's colours behind its wallpaper, else [Mono]. */
        fun of(
            context: Context,
            backdrop: HomeBackdrop,
        ): HomePalette {
            if (backdrop != HomeBackdrop.WALLPAPER || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return Mono
            return runCatching {
                val scheme = dynamicDarkColorScheme(context)
                HomePalette(
                    ink = scheme.onSurface,
                    secondary = scheme.onSurfaceVariant,
                    muted = scheme.onSurfaceVariant.copy(alpha = 0.72f),
                    base = scheme.surfaceContainerLowest,
                    accent = scheme.primary,
                    card = scheme.surfaceContainer.copy(alpha = 0.80f),
                    field = scheme.surfaceContainerHigh.copy(alpha = 0.90f),
                    chip = scheme.secondaryContainer.copy(alpha = 0.88f),
                    chipLit = scheme.primary,
                    onChipLit = scheme.onPrimary,
                    sheet = scheme.surfaceContainerLow,
                    iconPlate = scheme.secondaryContainer,
                    iconInk = scheme.onSecondaryContainer,
                    fromPhone = true,
                )
            }.getOrDefault(Mono)
        }
    }
}

/**
 * The palette in use, as state: the home's composables and their draw code read colours here, and
 * redraw when it changes. One home screen, one process, so one palette.
 */
object HomeColors {
    var palette by mutableStateOf(HomePalette.Mono)

    val Ink get() = palette.ink
    val TextSecondary get() = palette.secondary
    val TextMuted get() = palette.muted
    val Black get() = palette.base
    val Accent get() = palette.accent
    val Card get() = palette.card
    val Field get() = palette.field
    val Chip get() = palette.chip
    val ChipLit get() = palette.chipLit
    val OnChipLit get() = palette.onChipLit
    val Sheet get() = palette.sheet
}
