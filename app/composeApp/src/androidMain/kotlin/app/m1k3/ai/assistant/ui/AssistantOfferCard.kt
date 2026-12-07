package app.m1k3.ai.assistant.ui

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import app.m1k3.ai.assistant.design.feedback.feel
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaSpacing
import app.m1k3.ai.domain.home.AssistantOffer
import app.m1k3.ai.domain.home.HomeNudge
import app.m1k3.ai.domain.platform.PreferencesStoreInterface
import app.m1k3.ai.domain.sound.Touch
import org.koin.compose.koinInject
import java.time.LocalDate

/*
 * "Make M1K3 your assistant": the offer under the face on an empty chat, the sheet with the
 * steps, and the same door in Settings. When to offer, and every word, are AssistantOffer's
 * (shared, tested); this file is the Android half: whether M1K3 holds the assistant role, the
 * settings page its picker is on, and what the app remembers about the offer.
 *
 * Android gives an app no way to ask for this role (the home's request sheet has no twin here),
 * so the sheet says what to tap and its button opens the page the picker is on:
 * "Default digital assistant app" is the first row there.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07
 * Prior: none (new file; the card's shape is HomeNudgeCard's).
 * Context: Kev, 2026-12-07: "we need the open to make M1K3 the default assistant on device - a
 * prompt, a nice modal with steps, and an open settings directly onto the default assistant
 * selector".
 * Confidence: 0.7. The page each intent opens, the picker listing M1K3, and the assist key
 * opening voice mode were seen on the emulator (Android 16). Not seen on a phone, and another
 * maker's settings may put the picker elsewhere, which is why two more pages are tried.
 */
internal object AssistantRole {
    /** Whether M1K3 is the phone's assistant now; null where the phone cannot say (before Android 10). */
    fun isAssistant(context: Context): Boolean? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val roles = context.getSystemService(RoleManager::class.java) ?: return null
        if (!roles.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) return null
        return roles.isRoleHeld(RoleManager.ROLE_ASSISTANT)
    }

    /** The pages to try, nearest the picker first: the assistant page, the default apps list, Settings. */
    val SETTINGS_PAGES: List<String> =
        listOf(Settings.ACTION_VOICE_INPUT_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS, Settings.ACTION_SETTINGS)

    /** Opens the first of [SETTINGS_PAGES] the phone has. */
    fun openSettings(context: Context) {
        for (page in SETTINGS_PAGES) {
            try {
                context.startActivity(Intent(page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: android.content.ActivityNotFoundException) {
                // The next page is the way round.
            }
        }
    }
}

/** What the app keeps about this offer. Visits are the home offer's count: one start of the app is one visit. */
internal object AssistantOfferStore {
    private const val ASKS = "assistant_offer_asks"
    private const val LAST_DAY = "assistant_offer_last_day"

    fun read(prefs: PreferencesStoreInterface): HomeNudge.Seen =
        HomeNudge.Seen(asks = prefs.getInt(ASKS, 0), lastAskDay = prefs.getString(LAST_DAY, null)?.toLongOrNull())

    fun decline(
        prefs: PreferencesStoreInterface,
        today: Long,
    ): HomeNudge.Seen {
        val next = AssistantOffer.declined(read(prefs), today)
        prefs.setInt(ASKS, next.asks)
        prefs.setString(LAST_DAY, today.toString())
        return next
    }
}

/** The offer and its state: [isAssistant] is re-read each time the screen comes back to the front. */
internal class AssistantOfferState(
    val isAssistant: Boolean?,
    val offered: Boolean,
    val stepsOpen: Boolean,
    val showSteps: () -> Unit,
    val closeSteps: () -> Unit,
    val openSettings: () -> Unit,
    val decline: () -> Unit,
)

/** [homeOffered]: the home's offer is on screen, so this one waits its turn. */
@Composable
internal fun rememberAssistantOffer(homeOffered: Boolean): AssistantOfferState {
    val context = LocalContext.current
    val prefs: PreferencesStoreInterface = koinInject()
    var isAssistant by remember { mutableStateOf(AssistantRole.isAssistant(context)) }
    var seen by remember { mutableStateOf(AssistantOfferStore.read(prefs)) }
    var stepsOpen by remember { mutableStateOf(false) }
    val today = LocalDate.now().toEpochDay()
    // Back from the phone's settings: read the answer off the system, and close the sheet if it is yes.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        isAssistant = AssistantRole.isAssistant(context)
        if (isAssistant == true) stepsOpen = false
    }
    return AssistantOfferState(
        isAssistant = isAssistant,
        offered = AssistantOffer.shows(isAssistant, homeOffered, HomeNudgeStore.read(prefs).opens, seen, today),
        stepsOpen = stepsOpen,
        showSteps = { stepsOpen = true },
        closeSteps = { stepsOpen = false },
        openSettings = { AssistantRole.openSettings(context) },
        decline = { seen = AssistantOfferStore.decline(prefs, today) },
    )
}

/** The offer as a small card. Draws nothing unless [show] and the offer is due. */
@Composable
internal fun AssistantOfferCard(
    offer: AssistantOfferState,
    show: Boolean,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = show && offer.offered,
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
                    .testTag("assistant_offer"),
        ) {
            Text(AssistantOffer.TITLE, style = MaterialTheme.typography.titleSmall, color = MaColors.textPrimary())
            Text(
                AssistantOffer.DETAIL,
                style = MaterialTheme.typography.bodySmall,
                color = MaColors.textSecondary(),
                modifier = Modifier.padding(top = 2.dp, end = MaSpacing.sm),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = feel(Touch.TAP, offer.decline)) { Text(AssistantOffer.NO, color = MaColors.textSecondary()) }
                TextButton(onClick = feel(Touch.PICK, offer.showSteps)) { Text(AssistantOffer.YES) }
            }
        }
    }
}

/** The steps, in the phone's own words, and the door to the page the picker is on. Draws nothing until asked for. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AssistantStepsSheet(offer: AssistantOfferState) {
    if (!offer.stepsOpen) return
    ModalBottomSheet(onDismissRequest = offer.closeSteps) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = MaSpacing.lg)
                    .padding(bottom = MaSpacing.lg)
                    .testTag("assistant_steps"),
            verticalArrangement = Arrangement.spacedBy(MaSpacing.md),
        ) {
            Text(AssistantOffer.TITLE, style = MaterialTheme.typography.titleLarge, color = MaColors.textPrimary())
            AssistantOffer.STEPS.forEachIndexed { index, step ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "${index + 1}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.width(28.dp),
                    )
                    Text(step, style = MaterialTheme.typography.bodyLarge, color = MaColors.textPrimary())
                }
            }
            Text(AssistantOffer.AFTER, style = MaterialTheme.typography.bodyMedium, color = MaColors.textSecondary())
            Text(AssistantOffer.PRIVACY, style = MaterialTheme.typography.bodySmall, color = MaColors.textSecondary())
            Button(
                onClick = feel(Touch.PICK, offer.openSettings),
                modifier = Modifier.fillMaxWidth().testTag("assistant_open_settings"),
            ) { Text(AssistantOffer.OPEN) }
        }
    }
}
