package app.m1k3.ai.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.m1k3.ai.assistant.avatar.animationsOff
import app.m1k3.ai.assistant.chat.FetchAsk
import app.m1k3.ai.assistant.design.components.DownloadArrival
import app.m1k3.ai.assistant.design.components.DownloadGlyphView
import app.m1k3.ai.assistant.design.feedback.feel
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaRadius
import app.m1k3.ai.assistant.design.tokens.MaSpacing
import app.m1k3.ai.assistant.passages.NotesSearchStore
import app.m1k3.ai.assistant.platform.PreferencesStoreInterface
import app.m1k3.ai.domain.ai.BrainConfig
import app.m1k3.ai.domain.download.BrainFetchOffer
import app.m1k3.ai.domain.download.DownloadKind
import app.m1k3.ai.domain.download.DownloadOffer
import app.m1k3.ai.domain.download.NotesSearchOffer
import app.m1k3.ai.domain.download.NotesSearchState
import org.koin.compose.koinInject

/*
 * Where a download is asked for, and shown arriving.
 *
 * Kev, 2026-12-11: "downloads should be handled via the user accepting them, with a nice animation
 * for each required". Nothing here fetches: each control hands the person's answer to the one
 * owner of that file (ChatScreenViewModel for a brain, NotesSearchStore for the notes model), and
 * the download manager refuses a file with no yes on record. Offers are the house card (OfferCard),
 * with a pixel title and no face in them (Kev, 2026-12-07).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.6: the words and
 * the rules are tested in the domain; these screens were walked on the m1k3_dev emulator only.
 */

/** Whether pulses and sweeps may run: the phone's own "remove animations" switch is honoured. */
@Composable
internal fun rememberMotionAllowed(): Boolean {
    val context = LocalContext.current
    return remember { !animationsOff(context) }
}

/**
 * The ask before a brain's file is fetched: the brain's picture, unlit (it is not here yet), over
 * the house card that names the size and the host. Dismissing it is "Not now".
 */
@Composable
internal fun BrainFetchAsk(
    ask: FetchAsk?,
    onYes: () -> Unit,
    onNo: () -> Unit,
) {
    ask ?: return
    val brain = BrainConfig.tierFor(ask.brain)?.displayName?.removeSuffix(" M1K3") ?: ask.brain.displayName
    val stops = ask.stops?.let { BrainConfig.tierFor(it)?.displayName?.removeSuffix(" M1K3") ?: it.displayName }
    val words = BrainFetchOffer.card(brain = brain, megabytes = ask.file.downloadMb, again = ask.again, stops = stops)
    Dialog(onDismissRequest = onNo) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(MaSpacing.lg)) {
            // The brain's picture on a tile of the card's own surface, so it reads over whatever
            // screen is behind the ask. Whole and dim: it is not here yet. The card speaks for it,
            // so a screen reader hears the ask once.
            val tile = RoundedCornerShape(MaRadius.lg)
            Box(
                modifier = Modifier.size(112.dp).clip(tile).background(OfferSurface).border(1.dp, MaColors.BorderMedium, tile),
                contentAlignment = Alignment.Center,
            ) {
                DownloadGlyphView(kind = DownloadKind.BRAIN, percent = null, animate = false, description = null, modifier = Modifier.size(72.dp))
            }
            OfferCard(
                visible = true,
                title = words.title,
                detail = words.detail,
                no = words.no,
                yes = words.yes,
                onNo = onNo,
                onYes = onYes,
                tag = "brain_fetch_ask",
            )
        }
    }
}

/** Set when the person says "Not now" to the notes model's plain ask: Documents does not ask again; Settings' row stays. */
internal const val NOTES_SEARCH_SET_ASIDE = "notes_search_offer_set_aside"

/**
 * The notes model on the Documents screen: the ask while it is not here (only when there is a
 * document to find), its picture filling while it arrives, and a still, whole picture once a fetch
 * this screen watched has landed.
 */
@Composable
internal fun NotesSearchCard(
    documents: Int,
    modifier: Modifier = Modifier,
) {
    val store: NotesSearchStore = koinInject()
    val prefs: PreferencesStoreInterface = koinInject()
    val state by store.state.collectAsState()
    val motion = rememberMotionAllowed()
    var setAside by remember { mutableStateOf(prefs.getBoolean(NOTES_SEARCH_SET_ASIDE, false)) }
    // Whether this screen saw the file arriving: only then is the whole picture shown once it lands.
    var watched by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state) { if (state is NotesSearchState.Fetching) watched = true }

    when (val now = state) {
        is NotesSearchState.Fetching -> {
            Column(modifier = modifier.fillMaxWidth().testTag("notes_search_arriving")) {
                DownloadArrival(
                    kind = DownloadKind.NOTES,
                    title = NotesSearchOffer.ARRIVING,
                    line = NotesSearchOffer.arriving(now),
                    count = NotesSearchOffer.count(now),
                    percent = now.percent,
                    animate = motion,
                )
                TextButton(onClick = feel(onClick = store::cancel), modifier = Modifier.align(Alignment.End)) {
                    Text("Cancel", color = MaColors.textMuted())
                }
            }
        }

        NotesSearchState.Here -> {
            if (watched) {
                DownloadArrival(
                    kind = DownloadKind.NOTES,
                    title = NotesSearchOffer.ARRIVING,
                    line = NotesSearchOffer.row(now),
                    percent = 100,
                    landed = true,
                    animate = motion,
                    modifier = modifier.fillMaxWidth().padding(bottom = MaSpacing.sm).testTag("notes_search_landed"),
                )
            }
        }

        else -> {
            val words = NotesSearchOffer.card(now, documents, setAside)
            // The card fades out with its last words still on it.
            var last by remember { mutableStateOf<DownloadOffer?>(null) }
            SideEffect { if (words != null) last = words }
            val shown = words ?: last ?: return
            val half = (now as? NotesSearchState.Absent)?.let { it.percentHere > 0 } == true
            OfferCard(
                visible = words != null,
                title = shown.title,
                detail = shown.detail,
                no = shown.no,
                yes = shown.yes,
                onNo = {
                    if (half) {
                        // "Remove it": the half file goes. The plain ask takes its place, unless
                        // "Not now" was said to that before.
                        store.cancel()
                    } else {
                        // After a fetch that stopped, the yes is taken back too, or the next
                        // launch would pick the fetch up again (what was fetched stays, and the
                        // card that follows offers to finish it or remove it).
                        if (now is NotesSearchState.Failed) store.decline()
                        setAside = true
                        prefs.setBoolean(NOTES_SEARCH_SET_ASIDE, true)
                    }
                },
                onYes = store::accept,
                tag = "notes_search_offer",
                modifier = modifier,
            )
        }
    }
}
