package app.m1k3.ai.assistant.ui

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.m1k3.ai.assistant.design.components.MaButtonPrimary
import app.m1k3.ai.assistant.design.components.pixelStyle
import app.m1k3.ai.assistant.design.feedback.feel
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaRadius
import app.m1k3.ai.assistant.design.tokens.MaSpacing
import app.m1k3.ai.assistant.design.tokens.MaTypography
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

    /** Opens the first of [SETTINGS_PAGES] the phone will open. */
    fun openSettings(context: Context) {
        for (page in SETTINGS_PAGES) {
            try {
                context.startActivity(Intent(page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: RuntimeException) {
                // No such page, or a maker's page that refuses to be opened: the next is the way round.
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
    ): HomeNudge.Seen = save(prefs, AssistantOffer.declined(read(prefs), today))

    /** The steps were closed: a no unless M1K3 is the assistant now (AssistantOffer.closedSteps). */
    fun closedSteps(
        prefs: PreferencesStoreInterface,
        isAssistant: Boolean?,
        today: Long,
    ): HomeNudge.Seen = save(prefs, AssistantOffer.closedSteps(isAssistant, read(prefs), today))

    private fun save(
        prefs: PreferencesStoreInterface,
        next: HomeNudge.Seen,
    ): HomeNudge.Seen {
        prefs.setInt(ASKS, next.asks)
        next.lastAskDay?.let { prefs.setString(LAST_DAY, it.toString()) }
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

/**
 * [homeOffered]: the home's offer is on screen, so this one waits its turn. [answersTheCard]: the
 * steps were opened from the card, so closing them without choosing M1K3 is a "Not now" (Settings'
 * row is a door, not an ask, and counts nothing).
 */
@Composable
internal fun rememberAssistantOffer(
    homeOffered: Boolean,
    answersTheCard: Boolean = true,
): AssistantOfferState {
    val context = LocalContext.current
    val prefs: PreferencesStoreInterface = koinInject()
    var isAssistant by remember { mutableStateOf(AssistantRole.isAssistant(context)) }
    var seen by remember { mutableStateOf(AssistantOfferStore.read(prefs)) }
    // Saved across a rotation: the sheet is mid-task, with the phone's settings one tap away.
    var stepsOpen by rememberSaveable { mutableStateOf(false) }
    val today = LocalDate.now().toEpochDay()
    // Back from the phone's settings: read the answer off the system, and close the sheet if it is yes.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        isAssistant = AssistantRole.isAssistant(context)
        if (isAssistant == true) stepsOpen = false
    }
    return AssistantOfferState(
        isAssistant = isAssistant,
        offered =
            HomeNudgeStore.read(prefs).let { home ->
                AssistantOffer.shows(isAssistant, homeOffered, home.opens, seen, today, homeAskedDay = home.lastAskDay)
            },
        stepsOpen = stepsOpen,
        showSteps = { stepsOpen = true },
        closeSteps = {
            stepsOpen = false
            if (answersTheCard) seen = AssistantOfferStore.closedSteps(prefs, AssistantRole.isAssistant(context), today)
        },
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
    OfferCard(
        visible = show && offer.offered,
        title = AssistantOffer.TITLE,
        detail = AssistantOffer.DETAIL,
        no = AssistantOffer.NO,
        yes = AssistantOffer.YES,
        onNo = offer.decline,
        onYes = offer.showSteps,
        tag = "assistant_offer",
        modifier = modifier,
    )
}

/**
 * The steps, in the phone's own words, and the door to the page the picker is on. Draws nothing
 * until asked for. In M1K3's dress (Kev, 2026-12-07: "the styling needs to be more onbrand"): the
 * title and the numerals in the pixel font, the thing to look for at each step picked out, and
 * the house button for the door. No avatar: Kev asked for it out.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AssistantStepsSheet(offer: AssistantOfferState) {
    if (!offer.stepsOpen) return
    ModalBottomSheet(
        onDismissRequest = offer.closeSteps,
        // Whole at once: half open, the button that the first step names was under the fold.
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = OfferSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 10.dp, bottom = 6.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .background(MaColors.Ink.copy(alpha = 0.25f), CircleShape),
            )
        },
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = MaSpacing.lg)
                    .padding(top = MaSpacing.sm, bottom = MaSpacing.lg)
                    .testTag("assistant_steps"),
        ) {
            // No face here (Kev, 2026-12-07: "no avatar please"): the title carries it.
            Text(
                AssistantOffer.TITLE,
                style = pixelStyle(19.sp, color = MaColors.Ink).copy(lineHeight = 26.sp),
                modifier = Modifier.semantics { heading() },
            )
            Column(
                verticalArrangement = Arrangement.spacedBy(MaSpacing.md),
                modifier = Modifier.padding(top = MaSpacing.lg),
            ) {
                AssistantOffer.STEPS.forEachIndexed { index, step -> StepRow(index + 1, step) }
            }
            SheetHeading(AssistantOffer.THEN)
            Text(AssistantOffer.AFTER, style = MaTypography.bodyMedium, color = MaColors.textSecondary())
            SheetHeading(AssistantOffer.IF_NOT)
            Text(AssistantOffer.GESTURES, style = MaTypography.bodyMedium, color = MaColors.textSecondary())
            SheetHeading(AssistantOffer.TAKES)
            Text(AssistantOffer.PRIVACY, style = MaTypography.bodyMedium, color = MaColors.textSecondary())
            MaButtonPrimary(
                onClick = feel(Touch.PICK, offer.openSettings),
                text = AssistantOffer.OPEN,
                modifier = Modifier.fillMaxWidth().padding(top = MaSpacing.lg).testTag("assistant_open_settings"),
            )
        }
    }
}

/** One step: its number on a small pixel tile, and the thing to look for picked out. */
@Composable
private fun StepRow(
    number: Int,
    step: AssistantOffer.Step,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        // Read as one line: "1, Tap Open assistant settings, below."
        modifier = Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "$number, ${step.text}" },
    ) {
        val tile = RoundedCornerShape(MaRadius.xs)
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier
                    // At least this size: it grows with a large type setting, and never clips its numeral.
                    .sizeIn(minWidth = 30.dp, minHeight = 30.dp)
                    .clip(tile)
                    .background(MaColors.BgElevated)
                    .border(1.dp, MaColors.BorderMedium, tile),
        ) {
            Text("$number", style = pixelStyle(14.sp, color = MaColors.Ink))
        }
        Text(
            buildAnnotatedString {
                append(step.lead)
                withStyle(SpanStyle(color = MaColors.Ink, fontWeight = FontWeight.SemiBold)) { append(step.name) }
                append(step.tail)
            },
            style = MaTypography.bodyLarge,
            color = MaColors.textSecondary(),
            modifier = Modifier.padding(start = MaSpacing.base),
        )
    }
}

/** A small heading inside the sheet, as the home's sheets write theirs. */
@Composable
private fun SheetHeading(text: String) {
    Text(
        text,
        style = pixelStyle(13.sp, color = MaColors.textMuted()),
        modifier = Modifier.padding(top = MaSpacing.lg, bottom = 6.dp).semantics { heading() },
    )
}
