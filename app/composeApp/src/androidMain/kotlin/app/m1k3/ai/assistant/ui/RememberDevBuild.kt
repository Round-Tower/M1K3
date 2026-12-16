package app.m1k3.ai.assistant.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.m1k3.ai.assistant.utils.DevBuild

/*
 * Whether this is a debuggable build, for the rows that say more in Debug: the model behind each brain
 * (Kev, 2026-12-06: "name the models on each brain tier - at least in Debug so it's easy for me to see").
 * Read from the installed app's FLAG_DEBUGGABLE, as the eval harness and FoxSteer do: it reflects the
 * build that is actually on the phone.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06, Confidence 0.85. Prior: none (new file).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — reads DevBuild.isDev: the R8 `optimized` build is a
 * developer's build too, and had lost these rows (Kev: "it's back to just basic namings").
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — renamed from `rememberDebugBuild` (and the file from
 * DebugBuild.kt): it has answered "a developer's build" since the review above, and the old name
 * read as the debuggable flag. The first paragraph's "debuggable" is the history, not the rule.
 */
@Composable
internal fun rememberDevBuild(): Boolean {
    val context = LocalContext.current
    return remember(context) { DevBuild.isDev(context) }
}
