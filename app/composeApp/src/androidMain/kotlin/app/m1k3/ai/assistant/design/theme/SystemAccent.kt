package app.m1k3.ai.assistant.design.theme

import android.os.Build
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * The system's own accent, for M1K3's controls: Material You's dark roles on
 * Android 12 and later, [MaAccent.ink] before that. Only the accent roles are
 * taken; the surfaces stay M1K3's black (see [maColorScheme]).
 *
 * Verify-by-launch: there is nothing to unit-test in a read of the system
 * palette, and the look is a hand check on a phone.
 */
@Composable
fun rememberSystemAccent(): MaAccent {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return MaAccent.ink
    val context = LocalContext.current
    return remember(context) {
        val system = dynamicDarkColorScheme(context)
        MaAccent(
            primary = system.primary,
            onPrimary = system.onPrimary,
            primaryContainer = system.primaryContainer,
            onPrimaryContainer = system.onPrimaryContainer,
        )
    }
}
