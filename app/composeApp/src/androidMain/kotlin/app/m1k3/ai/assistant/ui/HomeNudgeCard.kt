package app.m1k3.ai.assistant.ui

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.m1k3.ai.domain.sound.Touch
import app.m1k3.ai.assistant.design.feedback.feel
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaSpacing
import app.m1k3.ai.domain.home.HomeNudge
import app.m1k3.ai.domain.platform.PreferencesStoreInterface
import org.koin.compose.koinInject
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean

/*
 * "Make M1K3 your home": the small offer under the face on an empty chat, and the same door in
 * Settings. When to offer, and the words, are HomeNudge's (shared, tested); this file is the
 * Android half: whether M1K3 holds the home role, the system's own request for it, and what the
 * app remembers about the offer (visits, times declined, the day of the last one).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "We need a small prompt UI for users to set the launcher or nudge
 * them towards using it". The choice itself is always the system's sheet: M1K3 only opens it.
 * Confidence: 0.7 (the role request is tried on the emulator; a phone maker's own home picker
 * is unproven, so the fallback is the phone's Home app setting).
 */
internal object HomeRole {
    /** Whether M1K3 is the phone's home screen now. */
    fun isHome(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roles = context.getSystemService(RoleManager::class.java)
            if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME)) return roles.isRoleHeld(RoleManager.ROLE_HOME)
        }
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return context.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == context.packageName
    }

    /** The system's request to make M1K3 the home (Android 10+), or the phone's Home app setting. */
    fun request(context: Context): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roles = context.getSystemService(RoleManager::class.java)
            if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME) && !roles.isRoleHeld(RoleManager.ROLE_HOME)) {
                return roles.createRequestRoleIntent(RoleManager.ROLE_HOME)
            }
        }
        return Intent(Settings.ACTION_HOME_SETTINGS)
    }
}

/** What the app keeps about the offer, in its own preferences. */
internal object HomeNudgeStore {
    private const val OPENS = "home_nudge_opens"
    private const val ASKS = "home_nudge_asks"
    private const val LAST_DAY = "home_nudge_last_day"
    private val counted = AtomicBoolean(false)

    fun read(prefs: PreferencesStoreInterface): HomeNudge.Seen =
        HomeNudge.Seen(
            opens = prefs.getInt(OPENS, 0),
            asks = prefs.getInt(ASKS, 0),
            lastAskDay = prefs.getString(LAST_DAY, null)?.toLongOrNull(),
        )

    /** One visit per start of the app, however often the chat is drawn. */
    fun visit(prefs: PreferencesStoreInterface): HomeNudge.Seen {
        if (counted.compareAndSet(false, true)) prefs.setInt(OPENS, (prefs.getInt(OPENS, 0) + 1).coerceAtMost(MAX_COUNTED))
        return read(prefs)
    }

    fun decline(
        prefs: PreferencesStoreInterface,
        today: Long,
    ): HomeNudge.Seen {
        val next = HomeNudge.declined(read(prefs), today)
        prefs.setInt(ASKS, next.asks)
        prefs.setString(LAST_DAY, today.toString())
        return next
    }

    private const val MAX_COUNTED = 1_000
}

/** The offer and its state: [isHome] is re-read each time the screen comes back to the front. */
internal class HomeNudgeState(
    val isHome: Boolean,
    val offered: Boolean,
    val accept: () -> Unit,
    val decline: () -> Unit,
)

@Composable
internal fun rememberHomeNudge(): HomeNudgeState {
    val context = LocalContext.current
    val prefs: PreferencesStoreInterface = koinInject()
    var isHome by remember { mutableStateOf(HomeRole.isHome(context)) }
    var seen by remember { mutableStateOf(HomeNudgeStore.read(prefs)) }
    // The visit is counted once the screen is up, not while it is being drawn.
    LaunchedEffect(Unit) { seen = HomeNudgeStore.visit(prefs) }
    // Read each time: a chat left open past midnight is on a new day.
    val today = LocalDate.now().toEpochDay()
    // Whether what was opened was the system's own request. The Home app setting (older phones, or
    // no home role) answers "cancelled" at once and means nothing by it.
    var askedSystem by remember { mutableStateOf(false) }
    // Back from the system's sheet (or the phone's settings): read the answer off the system.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { isHome = HomeRole.isHome(context) }
    var askedAt by remember { mutableStateOf(0L) }
    val ask =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            isHome = HomeRole.isHome(context)
            val quick = android.os.SystemClock.elapsedRealtime() - askedAt < NO_SHEET_MS
            // Closing the system's sheet without choosing M1K3 is a "Not now".
            if (!isHome && askedSystem && !quick) seen = HomeNudgeStore.decline(prefs, today)
            // After "Don't ask again" the system answers no at once and shows nothing. An answer
            // that quick was no one's choice, so the phone's own Home app setting opens instead.
            // Unproven: the emulator showed the sheet each time it was tried.
            if (!isHome && askedSystem && quick) {
                context.openQuietly(Settings.ACTION_HOME_SETTINGS)
            }
        }
    return HomeNudgeState(
        isHome = isHome,
        offered = HomeNudge.shows(isHome, seen, today),
        accept = {
            // No screen answers the request on some phones: the Home app setting is the way round.
            try {
                val request = HomeRole.request(context)
                askedSystem = request.action != Settings.ACTION_HOME_SETTINGS
                askedAt = android.os.SystemClock.elapsedRealtime()
                ask.launch(request)
            } catch (_: android.content.ActivityNotFoundException) {
                context.openQuietly(Settings.ACTION_SETTINGS)
            }
        },
        decline = { seen = HomeNudgeStore.decline(prefs, today) },
    )
}

/** Opens one of the phone's settings screens; a phone with no such screen is left as it is. */
private fun Context.openQuietly(action: String) {
    try {
        startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: android.content.ActivityNotFoundException) {
        // Nothing to open, and nothing to tell the person that the row itself does not already say.
    }
}

/** A no that comes back sooner than this was the system's, not the person's (no sheet was shown). */
private const val NO_SHEET_MS = 350L

/** The offer as a small card. Draws nothing unless [show] and the offer is due. */
@Composable
internal fun HomeNudgeCard(
    nudge: HomeNudgeState,
    show: Boolean,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = show && nudge.offered,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(start = MaSpacing.lg, end = MaSpacing.sm, top = MaSpacing.md, bottom = 4.dp)
                    .testTag("home_nudge"),
        ) {
            Text(HomeNudge.TITLE, style = MaterialTheme.typography.titleSmall, color = MaColors.textPrimary())
            Text(
                HomeNudge.DETAIL,
                style = MaterialTheme.typography.bodySmall,
                color = MaColors.textSecondary(),
                modifier = Modifier.padding(top = 2.dp, end = MaSpacing.sm),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = feel(Touch.TAP, nudge.decline)) { Text(HomeNudge.NO, color = MaColors.textSecondary()) }
                TextButton(onClick = feel(Touch.PICK, nudge.accept)) { Text(HomeNudge.YES) }
            }
        }
    }
}
