package app.m1k3.ai.assistant.ui.recorder

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.m1k3.ai.assistant.avatar.LifeBackdrop
import app.m1k3.ai.assistant.avatar.animationsOff
import app.m1k3.ai.assistant.avatar.powerSaving
import app.m1k3.ai.assistant.design.components.pixelStyle
import app.m1k3.ai.assistant.design.feedback.clickableFelt
import app.m1k3.ai.assistant.design.feedback.feel
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaSpacing
import app.m1k3.ai.assistant.recorder.FileRecordingShelf
import app.m1k3.ai.assistant.recorder.Recorder
import app.m1k3.ai.assistant.recorder.RecorderService
import app.m1k3.ai.assistant.recorder.RecordingRow
import app.m1k3.ai.assistant.ui.CONTROL_GAP
import app.m1k3.ai.assistant.ui.VoiceControlButton
import app.m1k3.ai.assistant.ui.components.RoomEmpty
import app.m1k3.ai.assistant.ui.components.RoomRow
import app.m1k3.ai.domain.avatar.LifeMood
import app.m1k3.ai.domain.recorder.Leaving
import app.m1k3.ai.domain.recorder.RecorderCopy
import app.m1k3.ai.domain.recorder.RecordingFiles
import app.m1k3.ai.domain.recorder.Waveform
import app.m1k3.ai.domain.sound.Touch
import app.m1k3.ai.domain.voice.VoiceControls
import kotlinx.coroutines.delay
import app.m1k3.ai.assistant.ui.EarsOffer
import org.koin.compose.koinInject

/**
 * The recorder, drawn as voice mode is: a dark stage with the picture in the middle of it, the
 * time and one caption under that, and a row of round buttons at the foot. Press Record, say it,
 * press Stop: the sound is kept, Big writes down what was said while the picture turns from grey
 * to colour, and the words appear as the caption.
 *
 * What has been recorded is behind the Recordings button, in a sheet: a tap on one shows what
 * was written and plays it (the stage then shows that recording, and a bright column crosses the
 * picture), writes it down if that is still owed, or deletes it.
 *
 * A brain writes down only while this screen is in front; M1K3's ears carry on without it (ADR 0016). A recording carries on when M1K3 goes out
 * of sight (Home, another app, the screen off), under a card on the phone that has Stop
 * ([RecorderService]); closing the recorder inside M1K3 (Leave, Back) stops it and keeps it.
 * Either way a brain's writing pauses where it had got to. A turn of the phone is not leaving.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file).
 * Context: Kev, 2026-12-09: "would love a recorder with a beautiful visualizer, transcription, and
 * everything pushed into memory".
 * Confidence: 0.4. Everything under it is tested; this screen has been seen by nobody, and the
 * microphone and the player have run on no phone.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-09 (late) — the first screen was a Settings-style page:
 * a card, a paragraph of explanation, and the list underneath. Kev, with it on his Pixel: "I was
 * hoping for the recording UI to look more like our voice mode - visualizer center stage - less
 * verbose text explanations. The visualizer does look amazing tho". So: voice mode's stage and
 * its round buttons, the picture taller and in the middle, one caption, and the list and the
 * explanation moved into a sheet. Confidence 0.5: walked on the emulator; Kev has not seen this
 * one yet.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-09 (night) — Kev, having seen the stage: "Looks good.
 * It does cancel when recording and M1K3 moved to the background.. we need the Conways Game of
 * life background also". The stage has voice mode's Life backdrop, kept clear of the picture.
 * A recording carries on out of sight under its card (Kev, asked: "Yes pal, background recording
 * is what I meant"). From the pre-push read: which kind of leaving it is comes from [Leaving],
 * Record asks for notifications along with the microphone, and the stage says so when the card
 * cannot be shown. Confidence 0.5: walked on the emulator.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (pre-push review) — it says "you can leave" only while the card is up.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (asking recordings) — it can be opened at a sentence ([RecorderOpening]).
 * Review: Kev + claude-opus-5-6, 2026-12-31 (its pre-push review) — a "Hear it" left before it played is over, and one that
 * finds M1K3 busy says so.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (the bot's pass on #1071) — that notice goes once M1K3 is free; it came back on every
 * later recording. Read and compiled, not walked on a screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecorderScreen(
    onBack: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val recorder: Recorder = koinInject()
    val shelf: FileRecordingShelf = koinInject()
    val state by recorder.state.collectAsState()
    val context = LocalContext.current
    val activity = remember(context) { context.activity() }

    /** The recording the stage shows when nothing is being recorded or written: the one picked in the list, else the newest. */
    var picked by rememberSaveable { mutableStateOf<Long?>(null) }
    var listOpen by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf<Long?>(null) }
    var refused by rememberSaveable { mutableStateOf(false) }

    /** "Hear it" came while M1K3 was recording or writing another one down. */
    var heldBack by remember { mutableStateOf(false) }
    val player = remember { ClipPlayer() }
    var playing by remember { mutableStateOf<Long?>(null) }
    var playedMs by remember { mutableLongStateOf(0L) }

    fun stopPlaying() {
        player.stop()
        playing = null
        playedMs = 0
    }

    // Two ways of leaving, told apart by whether M1K3 itself is still in sight:
    // - M1K3 goes out of sight (Home, another app, the screen off): a recording carries on under
    //   its card, and the writing pauses.
    // - The person closes the recorder (Leave, Back) with M1K3 still in front: a recording stops
    //   and is kept.
    // A turn of the phone is neither: the recorder outlives it. So the watch is on the app's
    // window, not on this screen's place in the navigation (which stops in both cases).
    val lifecycleOwner = LocalLifecycleOwner.current
    val inSight = (activity as? LifecycleOwner) ?: lifecycleOwner
    DisposableEffect(inSight) {
        // Adding the observer to a started window delivers ON_START at once: that is the arrival.
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> recorder.arrived()
                    Lifecycle.Event.ON_STOP ->
                        if (Leaving.whenTheAppStops(turning = activity?.isChangingConfigurations == true) == Leaving.OUT_OF_SIGHT) {
                            stopPlaying()
                            recorder.left()
                        }
                    else -> Unit
                }
            }
        inSight.lifecycle.addObserver(observer)
        onDispose {
            inSight.lifecycle.removeObserver(observer)
            val leaving =
                Leaving.whenTheScreenGoes(
                    turning = activity?.isChangingConfigurations == true,
                    appInSight = inSight.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED),
                )
            if (leaving != Leaving.STAYING) stopPlaying()
            when (leaving) {
                Leaving.CLOSED -> recorder.closed()
                Leaving.OUT_OF_SIGHT -> recorder.left()
                Leaving.STAYING -> Unit
            }
            player.release()
        }
    }

    // The card goes up as a recording begins, while this screen is in front (Android refuses it
    // from anywhere else). It is what lets the recording carry on when M1K3 goes out of sight.
    LaunchedEffect(state.recording) {
        if (state.recording) RecorderService.start(context.applicationContext)
    }
    // The same card for ears writing down an older recording, or one that was waiting: it is what makes "you can leave" true.
    val writesUnseen = state.transcribing != null && !state.keepOpen
    LaunchedEffect(writesUnseen) {
        if (writesUnseen && !RecorderService.hold.holds) RecorderService.start(context.applicationContext)
    }

    // The screen stays awake while there is work on it: a sleeping screen would be "leaving".
    val busy = state.recording || state.transcribing != null
    val view = LocalView.current
    DisposableEffect(busy) {
        view.keepScreenOn = busy
        onDispose { view.keepScreenOn = false }
    }

    // The playhead: read off the player while it plays, a few times a second.
    LaunchedEffect(playing) {
        while (playing != null) {
            playedMs = player.positionMs()
            if (player.finished()) {
                playing = null
                playedMs = 0
            }
            delay(PLAYHEAD_MS)
        }
    }

    fun has(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            // The microphone decides whether it records. Notifications only decide whether it can
            // carry on out of sight: without them it records, and says it will stop on leaving.
            val granted = has(Manifest.permission.RECORD_AUDIO)
            refused = !granted
            // Only if the person is still here: an answer that arrives after they have left records nothing.
            if (granted && inSight.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) recorder.record()
        }

    fun pressRecord() {
        stopPlaying()
        picked = null
        // Asked for together, at the moment they are needed. Android 13 and later show the
        // recording's card only with the notifications permission, and stop asking after two refusals.
        val wanted =
            buildList {
                if (!has(Manifest.permission.RECORD_AUDIO)) add(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !has(Manifest.permission.POST_NOTIFICATIONS)) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        if (wanted.isEmpty()) {
            refused = false
            recorder.record()
        } else {
            permission.launch(wanted.toTypedArray())
        }
    }

    // A tap whose screen was left before its list was read is over: the next opening is not it.
    DisposableEffect(Unit) {
        onDispose { if (activity?.isChangingConfigurations != true) RecorderOpening.at = null }
    }

    // Opened from an answer ("Hear it"): that recording, from that sentence. Never over a recording or a writing-down.
    LaunchedEffect(state.loaded) {
        if (!state.loaded) return@LaunchedEffect
        val moment = RecorderOpening.take()?.takeIf { wanted -> state.rows.any { it.startedAt == wanted.startedAt } } ?: return@LaunchedEffect
        picked = moment.startedAt
        // It is not played later by itself: the person is told, and Play is theirs.
        if (state.recording || state.transcribing != null) {
            heldBack = true
            return@LaunchedEffect
        }
        stopPlaying()
        if (player.play(shelf.file(moment.startedAt), fromMs = moment.atMs ?: 0)) playing = moment.startedAt
    }

    // What was held back is ready once M1K3 is free: the next recording has nothing to say about it.
    LaunchedEffect(busy) { if (!busy) heldBack = false }

    // Read as a recording begins: whether its card can be shown, and so whether it survives leaving.
    val cardAllowed = remember(state.recording) { RecorderService.allowed(context) }

    val shown = state.rows.firstOrNull { it.startedAt == (state.transcribing ?: picked) } ?: state.rows.firstOrNull()
    val notice =
        when {
            refused -> RecorderCopy.NO_MICROPHONE
            heldBack && busy -> RecorderCopy.HEAR_AFTER
            else -> state.notice
        }

    val motion = remember(context, state.recording, playing) { !animationsOff(context) && !powerSaving(context) }

    Stage(
        modifier = modifier,
        // The field behind the picture: quick while M1K3 hears or writes, quicker while it plays, slow at rest.
        mood =
            when {
                playing != null -> LifeMood.SPEAKING
                busy -> LifeMood.THINKING
                else -> LifeMood.REST
            },
        motion = motion,
        columns =
            when {
                state.recording -> Waveform.live(state.levels)
                shown != null && shown.columns.isNotEmpty() -> shown.columns
                else -> Waveform.live(emptyList())
            },
        live = state.recording,
        washed =
            when {
                state.recording -> 0
                state.transcribing != null -> Waveform.washed(Waveform.COLUMNS, state.done, state.of)
                shown?.transcript != null -> Waveform.COLUMNS
                else -> 0
            },
        playhead = shown?.takeIf { playing == it.startedAt }?.let { Waveform.reached(Waveform.COLUMNS, playedMs, it.durationMs) },
        time =
            when {
                state.recording -> state.elapsedMs
                playing != null -> playedMs
                else -> shown?.durationMs ?: 0
            },
        bright = state.recording || playing != null,
        // One caption: what needs saying, else what is happening, else what was said.
        caption =
            when {
                notice != null -> notice
                state.recording -> null
                state.transcribing != null -> RecorderCopy.transcribing(state.done, state.of)
                else -> shown?.transcript
            },
        captionIsWords = notice == null && !busy && shown?.transcript != null,
        hint =
            when {
                state.recording -> RecorderCopy.NO_CARD.takeIf { !cardAllowed }
                state.transcribing != null -> if (state.keepOpen || !RecorderService.hold.holds) RecorderCopy.KEEP_OPEN else RecorderCopy.FREE_TO_GO
                else -> shown?.title
            },
        main =
            when {
                state.recording -> MainButton.STOP
                playing != null -> MainButton.STOP_PLAYING
                state.transcribing != null -> MainButton.WRITING
                else -> MainButton.RECORD
            },
        onMain = {
            when {
                state.recording -> recorder.stop()
                playing != null -> stopPlaying()
                else -> pressRecord()
            }
        },
        recordings = state.rows.size,
        onList = {
            // A notice is about the last thing that happened: it goes when the person moves on.
            recorder.dismissNotice()
            refused = false
            listOpen = true
        },
        onLeave = onBack,
    )

    if (listOpen) {
        ModalBottomSheet(onDismissRequest = { listOpen = false }) {
            Recordings(
                rows = state.rows,
                loaded = state.loaded,
                picked = shown?.startedAt,
                playing = playing,
                writing = state.transcribing,
                busy = busy,
                onPick = {
                    stopPlaying()
                    recorder.dismissNotice()
                    picked = it
                },
                onPlay = { row ->
                    stopPlaying()
                    picked = row.startedAt
                    // The stage is where it plays: the list gets out of its way.
                    if (player.play(shelf.file(row.startedAt))) {
                        playing = row.startedAt
                        listOpen = false
                    }
                },
                onWrite = { row ->
                    picked = row.startedAt
                    recorder.transcribe(row.startedAt)
                    listOpen = false
                },
                onDelete = { deleting = it.startedAt },
            )
        }
    }

    deleting?.let { startedAt ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(RecorderCopy.DELETE_TITLE) },
            text = { Text(RecorderCopy.DELETE_BODY) },
            confirmButton = {
                TextButton(
                    onClick =
                        feel(Touch.DONE) {
                            if (playing == startedAt) stopPlaying()
                            if (picked == startedAt) picked = null
                            recorder.delete(startedAt)
                            deleting = null
                        },
                ) { Text(RecorderCopy.DELETE, color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = feel { deleting = null }) { Text(RecorderCopy.KEEP) } },
        )
    }
}

/** What the stage's first round button does at this moment. */
private enum class MainButton { RECORD, STOP, STOP_PLAYING, WRITING }

/** The stage: the picture in the middle, the time and one caption under it, the round buttons at the foot. */
@Composable
private fun Stage(
    mood: LifeMood,
    motion: Boolean,
    columns: List<Float>,
    live: Boolean,
    washed: Int,
    playhead: Int?,
    time: Long,
    bright: Boolean,
    caption: String?,
    captionIsWords: Boolean,
    hint: String?,
    main: MainButton,
    onMain: () -> Unit,
    recordings: Int,
    onList: () -> Unit,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(MaColors.BgPrimary, MaColors.Black))),
    ) {
        // Voice mode's backdrop: the field of Life, kept clear of the picture as it is of the face.
        var pictureBounds by remember { mutableStateOf<Rect?>(null) }
        LifeBackdrop(mood = mood, animate = motion, keepClearOf = pictureBounds)
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 24.dp)
                    .padding(top = 16.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                RecorderWave(
                    columns = columns,
                    live = live,
                    washed = washed,
                    playhead = playhead,
                    rows = Waveform.STAGE_ROWS,
                    modifier =
                        Modifier
                            .widthIn(max = STAGE_MAX_WIDTH)
                            .fillMaxWidth()
                            .aspectRatio(Waveform.COLUMNS.toFloat() / (Waveform.STAGE_ROWS * 2 + 1))
                            .onGloballyPositioned { pictureBounds = it.boundsInRoot().clearedForTheField() },
                )
            }

            Text(
                text = RecordingFiles.clock(time),
                style = pixelStyle(44.sp, if (bright) MaColors.Ink else MaColors.TextSecondary),
                modifier = Modifier.testTag("recorder_time"),
            )

            // A block of fixed height, as voice mode's caption has: the buttons never jump.
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(CAPTION_BLOCK_HEIGHT * LocalDensity.current.fontScale.coerceIn(1f, 2f))
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.Top),
            ) {
                if (caption != null) {
                    val scroll = rememberScrollState()
                    Text(
                        text = caption,
                        style = if (captionIsWords) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleMedium,
                        color = if (captionIsWords) MaColors.TextSecondary else MaColors.TextPrimary,
                        textAlign = TextAlign.Center,
                        modifier =
                            Modifier
                                .weight(1f, fill = false)
                                .verticalScroll(scroll)
                                .semantics { liveRegion = LiveRegionMode.Polite }
                                .testTag("recorder_caption"),
                    )
                }
                if (hint != null) {
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaColors.TextMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("recorder_hint"),
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(CONTROL_GAP, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.Top,
                modifier = Modifier.fillMaxWidth(),
            ) {
                VoiceControlButton(
                    icon = if (main == MainButton.RECORD || main == MainButton.WRITING) Icons.Default.Mic else Icons.Default.Stop,
                    label =
                        when (main) {
                            MainButton.RECORD -> RecorderCopy.RECORD
                            MainButton.STOP, MainButton.STOP_PLAYING -> RecorderCopy.STOP
                            MainButton.WRITING -> RecorderCopy.WRITING
                        },
                    accessibilityLabel =
                        when (main) {
                            MainButton.RECORD -> RecorderCopy.RECORD_SAYS
                            MainButton.STOP -> RecorderCopy.STOP_SAYS
                            MainButton.STOP_PLAYING -> RecorderCopy.STOP_PLAYING_SAYS
                            MainButton.WRITING -> RecorderCopy.WRITING_SAYS
                        },
                    enabled = main != MainButton.WRITING,
                    // Red while the microphone is live, as voice mode's is.
                    tint = if (main == MainButton.STOP) MaColors.Error else null,
                    onClick = feel(if (main == MainButton.RECORD) Touch.SEND else Touch.STOP, onMain),
                    tag = "recorder_button",
                )
                VoiceControlButton(
                    icon = Icons.AutoMirrored.Filled.List,
                    label = RecorderCopy.LIST,
                    accessibilityLabel = RecorderCopy.listSays(recordings),
                    enabled = main == MainButton.RECORD || main == MainButton.STOP_PLAYING,
                    tint = null,
                    onClick = feel(Touch.QUIET, onList),
                    tag = "recorder_list",
                )
                VoiceControlButton(
                    icon = Icons.Default.Close,
                    label = VoiceControls.LEAVE_LABEL,
                    accessibilityLabel = RecorderCopy.LEAVE_SAYS,
                    enabled = true,
                    tint = null,
                    onClick = feel(Touch.QUIET, onLeave),
                    tag = "recorder_leave",
                )
            }
        }
    }
}

/** The sheet of what has been recorded, with the short word on what the recorder keeps at its foot. */
@Composable
private fun Recordings(
    rows: List<RecordingRow>,
    loaded: Boolean,
    picked: Long?,
    playing: Long?,
    writing: Long?,
    busy: Boolean,
    onPick: (Long) -> Unit,
    onPlay: (RecordingRow) -> Unit,
    onWrite: (RecordingRow) -> Unit,
    onDelete: (RecordingRow) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(picked) }
    LazyColumn(
        modifier = Modifier.fillMaxWidth().padding(horizontal = MaSpacing.base).navigationBarsPadding(),
    ) {
        item(key = "title") {
            Text(RecorderCopy.LIST, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = MaSpacing.xs, bottom = MaSpacing.md))
        }
        when {
            // An unread shelf is not an empty one.
            !loaded -> {}

            rows.isEmpty() -> item(key = "empty") { RoomEmpty(RecorderCopy.EMPTY, RecorderCopy.EMPTY_DETAIL) }

            else ->
                itemsIndexed(rows, key = { _, row -> row.startedAt }) { index, row ->
                    RoomRow(first = index == 0, last = index == rows.lastIndex) {
                        Recorded(
                            row = row,
                            open = open == row.startedAt,
                            playing = playing == row.startedAt,
                            writing = writing == row.startedAt,
                            busy = busy,
                            onOpen = {
                                open = if (open == row.startedAt) null else row.startedAt
                                onPick(row.startedAt)
                            },
                            onPlay = { onPlay(row) },
                            onWrite = { onWrite(row) },
                            onDelete = { onDelete(row) },
                        )
                    }
                }
        }
        item(key = "ears") { EarsOffer(Modifier.padding(top = MaSpacing.base)) }
        item(key = "about") {
            Text(
                text = RecorderCopy.ABOUT,
                style = MaterialTheme.typography.bodySmall,
                color = MaColors.TextMuted,
                modifier = Modifier.padding(start = MaSpacing.xs, end = MaSpacing.xs, top = MaSpacing.base, bottom = MaSpacing.lg),
            )
        }
    }
}

/** One recording in the list: a tap opens what was said and what can be done with it. */
@Composable
private fun Recorded(
    row: RecordingRow,
    open: Boolean,
    playing: Boolean,
    writing: Boolean,
    busy: Boolean,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    onWrite: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickableFelt(onClickLabel = if (open) "Close" else "Open", onClick = onOpen)
                .padding(horizontal = MaSpacing.base, vertical = MaSpacing.md),
    ) {
        Text(row.title, style = MaterialTheme.typography.bodyLarge, color = MaColors.TextPrimary)
        Text(
            text = RecorderCopy.detail(row.durationMs, transcribed = row.transcript != null),
            style = MaterialTheme.typography.bodySmall,
            color = MaColors.TextMuted,
        )
        if (open) {
            row.transcript?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaColors.TextSecondary,
                    modifier = Modifier.padding(top = MaSpacing.sm),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(MaSpacing.xs), modifier = Modifier.padding(top = MaSpacing.xs)) {
                TextButton(onClick = feel(onClick = onPlay), enabled = !busy) {
                    Text(if (playing) RecorderCopy.STOP_PLAYING else RecorderCopy.PLAY)
                }
                if (row.transcript == null) {
                    TextButton(onClick = feel(onClick = onWrite), enabled = !busy) { Text(RecorderCopy.TRANSCRIBE) }
                }
                TextButton(onClick = feel(onClick = onDelete), enabled = !writing) {
                    Text(RecorderCopy.DELETE, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

/** Plays one recording's file. The phone's own player: a WAV needs nothing more. */
private class ClipPlayer {
    private var player: MediaPlayer? = null

    fun play(
        file: java.io.File,
        fromMs: Long = 0,
    ): Boolean {
        stop()
        val fresh = MediaPlayer()
        return try {
            fresh.setDataSource(file.absolutePath)
            fresh.prepare()
            if (fromMs > 0) fresh.seekTo(fromMs, MediaPlayer.SEEK_CLOSEST)
            fresh.start()
            player = fresh
            true
        } catch (_: Exception) {
            // A file that has gone, or one the player will not take: nothing plays and nothing is held.
            fresh.release()
            false
        }
    }

    fun positionMs(): Long = player?.let { runCatching { it.currentPosition.toLong() }.getOrNull() } ?: 0

    /** Whether the clip has played to its end (or there is none). */
    fun finished(): Boolean = player?.let { runCatching { it.isPlaying }.getOrNull() } != true

    fun stop() {
        try {
            player?.stop()
        } catch (_: IllegalStateException) {
            // Not playing: nothing to stop.
        }
        release()
    }

    fun release() {
        player?.release()
        player = null
    }
}

private tailrec fun Context.activity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.activity()
        else -> null
    }

/**
 * The box the field of Life keeps clear of, for a picture in this box. The field clears an
 * ellipse inside the box it is given and fades back in over the ellipse's outer part, which
 * suits a face; a wide picture has corners the ellipse misses. So the box is grown until the
 * ellipse's clear middle covers the picture's width and most of its height. Judged by eye on
 * the emulator, not measured.
 */
private fun Rect.clearedForTheField(): Rect =
    Rect(
        left = center.x - width * CLEAR_WIDER / 2,
        top = center.y - height * CLEAR_TALLER / 2,
        right = center.x + width * CLEAR_WIDER / 2,
        bottom = center.y + height * CLEAR_TALLER / 2,
    )

private const val CLEAR_WIDER = 1.7f
private const val CLEAR_TALLER = 1.5f

/** How often the playhead is read while a recording plays. */
private const val PLAYHEAD_MS = 80L

/** The picture's widest: voice mode's face is held to the same. */
private val STAGE_MAX_WIDTH = 420.dp

/** The caption's block: room for four lines of what was said and the line under them. */
private val CAPTION_BLOCK_HEIGHT = 132.dp
