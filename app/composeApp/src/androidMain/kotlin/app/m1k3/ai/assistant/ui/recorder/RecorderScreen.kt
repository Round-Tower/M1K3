package app.m1k3.ai.assistant.ui.recorder

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.media.MediaPlayer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.m1k3.ai.assistant.design.components.MaButtonPrimary
import app.m1k3.ai.assistant.design.components.pixelStyle
import app.m1k3.ai.assistant.design.feedback.clickableFelt
import app.m1k3.ai.assistant.design.feedback.feel
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaRadius
import app.m1k3.ai.assistant.design.tokens.MaSpacing
import app.m1k3.ai.assistant.recorder.FileRecordingShelf
import app.m1k3.ai.assistant.recorder.Recorder
import app.m1k3.ai.assistant.recorder.RecordingRow
import app.m1k3.ai.assistant.ui.OfferSurface
import app.m1k3.ai.assistant.ui.components.RoomEmpty
import app.m1k3.ai.assistant.ui.components.RoomRow
import app.m1k3.ai.assistant.ui.components.RoomSectionTitle
import app.m1k3.ai.domain.recorder.RecorderCopy
import app.m1k3.ai.domain.recorder.RecordingFiles
import app.m1k3.ai.domain.recorder.Waveform
import app.m1k3.ai.domain.sound.Touch
import kotlinx.coroutines.delay
import org.koin.compose.koinInject

/**
 * The recorder: one deck (the time, the picture, one button) over the list of what has been
 * recorded. Press Record, say it, press Stop: the sound is kept, Big writes down what was said a
 * window at a time while the picture fills with colour, and the words are filed in the documents.
 *
 * It records and writes down only while this screen is in front. Leaving it (Back, Home, another
 * app; not a turn of the phone) stops a recording and keeps it, and pauses the writing where it
 * had got to.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file).
 * Context: Kev, 2026-12-09: "would love a recorder with a beautiful visualizer, transcription, and
 * everything pushed into memory".
 * Confidence: 0.4. Everything under it is tested; this screen has been seen by nobody, and the
 * microphone and the player have run on no phone.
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

    var open by rememberSaveable { mutableStateOf<Long?>(null) }
    var deleting by rememberSaveable { mutableStateOf<Long?>(null) }
    var refused by rememberSaveable { mutableStateOf(false) }
    val player = remember { ClipPlayer() }
    var playing by remember { mutableStateOf<Long?>(null) }
    var playedMs by remember { mutableLongStateOf(0L) }

    fun stopPlaying() {
        player.stop()
        playing = null
        playedMs = 0
    }

    // Leaving the screen ends a recording (kept) and pauses the writing. A turn of the phone is
    // not leaving: the recorder outlives it.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        fun leave() {
            if (activity?.isChangingConfigurations == true) return
            stopPlaying()
            recorder.left()
        }
        // Adding the observer to a started screen delivers ON_START at once: that is the arrival.
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> recorder.arrived()
                    Lifecycle.Event.ON_STOP -> leave()
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            leave()
            player.release()
        }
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

    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            refused = !granted
            // Only if the person is still here: an answer that arrives after they have left records nothing.
            if (granted && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) recorder.record()
        }

    fun pressRecord() {
        stopPlaying()
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            refused = false
            recorder.record()
        } else {
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val shown = state.rows.firstOrNull { it.startedAt == (state.transcribing ?: open) }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(RecorderCopy.TITLE) },
            navigationIcon = {
                IconButton(onClick = feel(onClick = onBack)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = MaSpacing.base, end = MaSpacing.base, bottom = MaSpacing.xxl),
        ) {
            item(key = "deck") {
                Deck(
                    recording = state.recording,
                    time =
                        when {
                            state.recording -> state.elapsedMs
                            playing != null -> playedMs
                            else -> shown?.durationMs ?: 0
                        },
                    columns =
                        when {
                            state.recording -> Waveform.live(state.levels)
                            shown != null && shown.columns.isNotEmpty() -> shown.columns
                            else -> Waveform.live(emptyList())
                        },
                    washed =
                        when {
                            state.recording -> 0
                            state.transcribing != null -> Waveform.washed(Waveform.COLUMNS, state.done, state.of)
                            shown?.transcript != null -> Waveform.COLUMNS
                            else -> 0
                        },
                    playhead =
                        shown?.takeIf { playing == it.startedAt }?.let {
                            Waveform.reached(
                                Waveform.COLUMNS,
                                playedMs,
                                it.durationMs,
                            )
                        },
                    status =
                        when {
                            state.recording -> RecorderCopy.RECORDING
                            state.transcribing != null -> RecorderCopy.transcribing(state.done, state.of)
                            else -> null
                        },
                    keepOpen = state.transcribing != null,
                    onPress = { if (state.recording) recorder.stop() else pressRecord() },
                    enabled = state.recording || state.transcribing == null,
                )
            }
            val notice = if (refused) RecorderCopy.NO_MICROPHONE else state.notice
            if (notice != null) {
                item(key = "notice") {
                    Text(
                        text = notice,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaColors.TextPrimary,
                        modifier =
                            Modifier
                                .padding(start = MaSpacing.xs, end = MaSpacing.xs, top = MaSpacing.md)
                                .semantics { liveRegion = LiveRegionMode.Polite }
                                .testTag("recorder_notice"),
                    )
                }
            }
            item(key = "about") {
                Text(
                    text = RecorderCopy.ABOUT,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaColors.TextMuted,
                    modifier = Modifier.padding(start = MaSpacing.xs, end = MaSpacing.xs, top = MaSpacing.md, bottom = MaSpacing.sm),
                )
            }
            when {
                // An unread shelf is not an empty one.
                !state.loaded -> {}

                state.rows.isEmpty() -> {
                    item(key = "empty") { RoomEmpty(RecorderCopy.EMPTY, RecorderCopy.EMPTY_DETAIL) }
                }

                else -> {
                    item(key = "title") { RoomSectionTitle(RecorderCopy.LIST) }
                    itemsIndexed(state.rows, key = { _, row -> row.startedAt }) { index, row ->
                        RoomRow(first = index == 0, last = index == state.rows.lastIndex) {
                            Recorded(
                                row = row,
                                open = open == row.startedAt,
                                playing = playing == row.startedAt,
                                writing = state.transcribing == row.startedAt,
                                busy = busy,
                                onOpen = {
                                    stopPlaying()
                                    open = if (open == row.startedAt) null else row.startedAt
                                },
                                onPlay = {
                                    if (playing == row.startedAt) {
                                        stopPlaying()
                                    } else {
                                        stopPlaying()
                                        if (player.play(shelf.file(row.startedAt))) playing = row.startedAt
                                    }
                                },
                                onWrite = { recorder.transcribe(row.startedAt) },
                                onDelete = { deleting = row.startedAt },
                            )
                        }
                    }
                }
            }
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
                            if (open == startedAt) open = null
                            recorder.delete(startedAt)
                            deleting = null
                        },
                ) { Text(RecorderCopy.DELETE, color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = feel { deleting = null }) { Text(RecorderCopy.KEEP) } },
        )
    }
}

/** The time, the picture and the one button. */
@Composable
private fun Deck(
    recording: Boolean,
    time: Long,
    columns: List<Float>,
    washed: Int,
    playhead: Int?,
    status: String?,
    keepOpen: Boolean,
    onPress: () -> Unit,
    enabled: Boolean,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = MaSpacing.xs)
                .clip(RoundedCornerShape(MaRadius.lg))
                .background(OfferSurface)
                .padding(horizontal = MaSpacing.base, vertical = MaSpacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = RecordingFiles.clock(time),
            style = pixelStyle(40.sp, if (recording) MaColors.Ink else MaColors.TextSecondary),
            modifier = Modifier.testTag("recorder_time"),
        )
        RecorderWave(
            columns = columns,
            live = recording,
            washed = washed,
            playhead = playhead,
            modifier = Modifier.fillMaxWidth().height(152.dp).padding(vertical = MaSpacing.md),
        )
        // Always a line's height, so the button does not jump as the words come and go.
        Text(
            text = status ?: " ",
            style = MaterialTheme.typography.bodyMedium,
            color = MaColors.TextSecondary,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("recorder_status"),
        )
        if (keepOpen) {
            Text(
                text = RecorderCopy.KEEP_OPEN,
                style = MaterialTheme.typography.bodySmall,
                color = MaColors.TextMuted,
                modifier = Modifier.padding(top = MaSpacing.xs),
            )
        }
        MaButtonPrimary(
            onClick = feel(if (recording) Touch.STOP else Touch.SEND, onPress),
            text = if (recording) RecorderCopy.STOP else RecorderCopy.RECORD,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().padding(top = MaSpacing.md).testTag("recorder_button"),
        )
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
                TextButton(
                    onClick = feel(onClick = onPlay),
                    enabled = !busy,
                ) { Text(if (playing) RecorderCopy.STOP_PLAYING else RecorderCopy.PLAY) }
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

    fun play(file: java.io.File): Boolean {
        stop()
        val fresh = MediaPlayer()
        return try {
            fresh.setDataSource(file.absolutePath)
            fresh.prepare()
            fresh.start()
            player = fresh
            true
        } catch (_: Exception) {
            // A file that has gone, or one the player will not take: nothing plays and nothing is held.
            fresh.release()
            false
        }
    }

    fun positionMs(): Long = runCatching { player?.currentPosition?.toLong() }.getOrNull() ?: 0

    /** Whether the clip has played to its end (or there is none). */
    fun finished(): Boolean = runCatching { player?.isPlaying }.getOrNull() != true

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

/** How often the playhead is read while a recording plays. */
private const val PLAYHEAD_MS = 80L
