package app.m1k3.ai.assistant.design.tokens

import androidx.compose.ui.graphics.Color

/**
 * M1K3's colours.
 *
 * The rule is the Mac and iPhone app's (macos/docs/DESIGN_DOCTRINE.md,
 * principle 1), read for this platform: the container is Android's, the
 * creature is M1K3's.
 * - Black, always. One scheme, no light mode.
 * - Controls take the system's own accent (Material You on Android 12+,
 *   see [accent]), the way the iPhone app takes the system tint. M1K3 has
 *   no brand colour for buttons.
 * - The face, the wordmark and the download bar are white on black; colour
 *   on the face means a mood, never a brand.
 * - White at low alpha for depth.
 */
object MaColors {
    // ============================================
    // Foundation Colors
    // ============================================

    /** Pure AMOLED black - Maximum battery savings on OLED displays */
    val Black = Color(0xFF000000)

    /** Pure white - Used sparingly for maximum contrast */
    val White = Color(0xFFFFFFFF)

    // ============================================
    // The face (M1K3's layer)
    // ============================================

    /** The face, the wordmark and lit pixels at rest: the site's ink, a soft white. */
    val Ink = Color(0xFFE8E8E8)

    /** Mood colours on the pixel face, as on the iPhone app (`AvatarEmotion+SwiftUI.swift`). */
    val MoodThinking = Color(0xFFBF5AF2)
    val MoodExcited = Color(0xFFFF9900)
    val MoodHappy = Color(0xFF30D158)
    val MoodAngry = Color(0xFFFF453A)

    // ============================================
    // Background Layers
    // (Transparent White on Black)
    // Creates depth through subtle transparency
    // ============================================

    /** The window floor: black, as on the iPhone app (the system background in dark). */
    val BgPrimary = Color(0xFF000000)

    /** Secondary background - 2% white transparency */
    val BgSecondary = Color(0x15FFFFFF) // rgba(255,255,255,0.02)

    /** Tertiary background - 4% white transparency */
    val BgTertiary = Color(0x0AFFFFFF) // rgba(255,255,255,0.04)

    /** Elevated surface - 8% white transparency */
    val BgElevated = Color(0x14FFFFFF) // rgba(255,255,255,0.08)

    /** Glassmorphic surface - 3% white transparency (for blur effects) */
    val BgGlass = Color(0x08FFFFFF) // rgba(255,255,255,0.03)

    /** Highly elevated surface - 12% white transparency */
    val BgHighElevated = Color(0x1FFFFFFF) // rgba(255,255,255,0.12)

    // ============================================
    // Text Hierarchy
    // ============================================

    /** Primary text - 98% white (nearly pure but softer) */
    val TextPrimary = Color(0xFAFFFFFF) // rgba(255,255,255,0.98)

    /** Secondary text - 75% white (for less important content) */
    val TextSecondary = Color(0xBFFFFFFF) // rgba(255,255,255,0.75)

    /** Muted text - 45% white (for hints, placeholders) */
    val TextMuted = Color(0x73FFFFFF) // rgba(255,255,255,0.45)

    /** Disabled text - 30% white (for inactive elements) */
    val TextDisabled = Color(0x4DFFFFFF) // rgba(255,255,255,0.30)

    // ============================================
    // Border Colors
    // ============================================

    /** Subtle border - 6% white (barely visible separation) */
    val BorderSubtle = Color(0x0FFFFFFF) // rgba(255,255,255,0.06)

    /** Light-weight border - 10% white (standard dividers) */
    val BorderLight = Color(0x1AFFFFFF) // rgba(255,255,255,0.10)

    /** Medium-weight border - 15% white (emphasized dividers) */
    val BorderMedium = Color(0x26FFFFFF) // rgba(255,255,255,0.15)

    /** Strong border - 25% white (strong visual separation) */
    val BorderStrong = Color(0x40FFFFFF) // rgba(255,255,255,0.25)

    // ============================================
    // Status Colors
    // ============================================

    /** Success state - Material Green 500 */
    val Success = Color(0xFF4CAF50)

    /** Success background - 15% alpha */
    val SuccessBg = Color(0x264CAF50)

    /** Error state - Material Red 500 */
    val Error = Color(0xFFF44336)

    /** Error background - 15% alpha */
    val ErrorBg = Color(0x26F44336)

    /** Warning state - Material Orange 400 */
    val Warning = Color(0xFFFFA726)

    /** Warning background - 15% alpha */
    val WarningBg = Color(0x26FFA726)

    /** Info state - Material Light Blue 400 */
    val Info = Color(0xFF29B6F6)

    /** Info background - 15% alpha */
    val InfoBg = Color(0x2629B6F6)

    // ============================================
    // Interactive States
    // ============================================

    /** Hover overlay - 8% white */
    val HoverOverlay = Color(0x14FFFFFF)

    /** Pressed overlay - 16% white */
    val PressedOverlay = Color(0x29FFFFFF)


    // ============================================
    // Scrim & Overlays
    // ============================================

    /** Light scrim - 40% black (for overlays) */
    val ScrimLight = Color(0x66000000)

    /** Medium scrim - 60% black (for modals) */
    val ScrimMedium = Color(0x99000000)

    /** Dark scrim - 80% black (for full overlays) */
    val ScrimDark = Color(0xCC000000)

    /**
     * Role getters.
     *
     * These used to branch on `isSystemInDarkTheme()`; the app is dark-only
     * now (finding #1 — no theme decision), so they're plain accessors over
     * the single token set above. Kept as functions (not vals) so every
     * existing `MaColors.textPrimary()` call site keeps compiling unchanged.
     */

    /**
     * The accent for controls: the theme's primary. On Android 12+ that is the
     * system's own (Material You); below it, [Ink]. Never a fixed brand colour.
     */
    @androidx.compose.runtime.Composable
    @androidx.compose.runtime.ReadOnlyComposable
    fun accent(): Color = androidx.compose.material3.MaterialTheme.colorScheme.primary

    /** What sits on a surface filled with [accent]. */
    @androidx.compose.runtime.Composable
    @androidx.compose.runtime.ReadOnlyComposable
    fun onAccent(): Color = androidx.compose.material3.MaterialTheme.colorScheme.onPrimary

    @androidx.compose.runtime.Composable
    fun textPrimary(): Color = TextPrimary

    @androidx.compose.runtime.Composable
    fun textSecondary(): Color = TextSecondary

    @androidx.compose.runtime.Composable
    fun textMuted(): Color = TextMuted

    @androidx.compose.runtime.Composable
    fun textDisabled(): Color = TextDisabled

    @androidx.compose.runtime.Composable
    fun bgPrimary(): Color = BgPrimary

    @androidx.compose.runtime.Composable
    fun bgSecondary(): Color = BgSecondary

    @androidx.compose.runtime.Composable
    fun bgTertiary(): Color = BgTertiary

    @androidx.compose.runtime.Composable
    fun bgElevated(): Color = BgElevated

    @androidx.compose.runtime.Composable
    fun bgGlass(): Color = BgGlass

    @androidx.compose.runtime.Composable
    fun bgHighElevated(): Color = BgHighElevated

    @androidx.compose.runtime.Composable
    fun borderSubtle(): Color = BorderSubtle

    @androidx.compose.runtime.Composable
    fun borderLight(): Color = BorderLight

    @androidx.compose.runtime.Composable
    fun borderMedium(): Color = BorderMedium

    @androidx.compose.runtime.Composable
    fun borderStrong(): Color = BorderStrong

    @androidx.compose.runtime.Composable
    fun hoverOverlay(): Color = HoverOverlay

    @androidx.compose.runtime.Composable
    fun pressedOverlay(): Color = PressedOverlay

    @androidx.compose.runtime.Composable
    fun selectionBg(): Color = accent().copy(alpha = 0.12f)

    @androidx.compose.runtime.Composable
    fun scrimLight(): Color = ScrimLight

    @androidx.compose.runtime.Composable
    fun scrimMedium(): Color = ScrimMedium

    @androidx.compose.runtime.Composable
    fun scrimDark(): Color = ScrimDark
}
