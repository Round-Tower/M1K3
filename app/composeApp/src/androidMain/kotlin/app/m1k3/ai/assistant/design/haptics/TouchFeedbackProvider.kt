package app.m1k3.ai.assistant.design.haptics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import app.m1k3.ai.assistant.design.feedback.LocalTouchFeedback
import app.m1k3.ai.assistant.sound.EarconPlayer
import app.m1k3.ai.domain.platform.PreferencesStoreInterface
import app.m1k3.ai.domain.sound.Haptic
import app.m1k3.ai.domain.sound.TouchFeedback
import app.m1k3.ai.domain.sound.TouchFeedbackRouter
import org.koin.compose.koinInject

/**
 * Gives every screen under it a way to make a touch felt and heard
 * ([LocalTouchFeedback]): the phone's haptics, and M1K3's short sounds through
 * the same [EarconPlayer] the chat uses (so "Sound effects" silences them and
 * none plays over M1K3's voice). The "Haptics" setting is read at each touch,
 * so turning it off takes effect at once.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file).
 * Context: Kev: "we need haptics / earcons on every button to make M1K3 feel alive".
 * Confidence: 0.6. Wired and run on an emulator, which has no haptics and was
 * run without sound: nothing here has been felt or heard.
 */
@Composable
fun ProvideTouchFeedback(content: @Composable () -> Unit) {
    val haptics = rememberHapticFeedback()
    val earcons: EarconPlayer = koinInject()
    val prefs: PreferencesStoreInterface = koinInject()
    val router =
        remember(haptics, earcons, prefs) {
            TouchFeedbackRouter(
                hapticsOn = { prefs.getBoolean(TouchFeedback.HAPTICS_PREF_KEY, TouchFeedback.HAPTICS_DEFAULT) },
                haptic = { haptics.performHapticFeedback(it.toType()) },
                earcon = earcons::play,
            )
        }
    CompositionLocalProvider(LocalTouchFeedback provides router::play, content = content)
}

private fun Haptic.toType(): HapticFeedbackType =
    when (this) {
        Haptic.LIGHT -> HapticFeedbackType.LIGHT
        Haptic.MEDIUM -> HapticFeedbackType.MEDIUM
        Haptic.STRONG -> HapticFeedbackType.STRONG
        Haptic.SUCCESS -> HapticFeedbackType.SUCCESS
        Haptic.ERROR -> HapticFeedbackType.ERROR
    }
