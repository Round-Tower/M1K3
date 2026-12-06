package app.m1k3.ai.assistant.ui

import android.content.pm.ApplicationInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/*
 * Whether this is a debuggable build, for the rows that say more in Debug: the model behind each brain
 * (Kev, 2026-12-06: "name the models on each brain tier - at least in Debug so it's easy for me to see").
 * Read from the installed app's FLAG_DEBUGGABLE, as the eval harness and FoxSteer do: it reflects the
 * build that is actually on the phone.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06, Confidence 0.85. Prior: none (new file).
 */
@Composable
internal fun rememberDebugBuild(): Boolean {
    val context = LocalContext.current
    return remember(context) { (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0 }
}
