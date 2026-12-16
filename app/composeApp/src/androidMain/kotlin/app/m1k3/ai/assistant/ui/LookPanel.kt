package app.m1k3.ai.assistant.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import app.m1k3.ai.assistant.ai.download.ProjectorDownloads
import app.m1k3.ai.assistant.chat.ChatScreenViewModel
import app.m1k3.ai.assistant.design.components.DownloadArrival
import app.m1k3.ai.domain.ai.BigEngineChoice
import app.m1k3.ai.domain.ai.LlmModel
import app.m1k3.ai.domain.ai.LookGate
import app.m1k3.ai.domain.ai.LookGates
import app.m1k3.ai.domain.ai.Loudness
import app.m1k3.ai.domain.ai.MediaKind
import app.m1k3.ai.domain.ai.Projectors
import app.m1k3.ai.domain.ai.Wav
import app.m1k3.ai.domain.download.DownloadKind
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

/*
 * The Look panel: show M1K3 a photo or a picture, or let it listen for a few seconds. It says
 * what is missing first (Big, then Big's projector, a download the person starts), and asks the
 * system for the camera or the microphone only when that button is pressed.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "using Gemma's audio, and visual capabilities for visual
 * understanding", then "I think we do need Vision on device". The words on the panel and the
 * eight seconds are mine.
 * Confidence: 0.5 (run on an emulator; no photo has been through Gemma on a phone yet).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — the Download button starts WorkManager work (ProjectorDownloadWorker)
 * and the panel follows a download an earlier run of the app started (Kev: "download needs to survive being background").
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — Kev: "we need to add an output mode too ... and for
 * audio listening, we need an audio visualizer line bar for volume changes". While listening, a
 * row of bars shows the last few seconds of how loud the room is (Loudness.level, sixteen readings
 * a second). "Answer in: Words / Words and voice" is my reading of "output mode": it sets the same
 * preference as Settings' "Speak replies aloud", so it holds for the chat too.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — `LevelBars` is internal now: voice mode draws the
 * same row when the face is None (VoiceScreen).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — with Big answering through LiteRT (a developer
 * build's pick) the panel says it reads text only there, where it used to offer a look that failed.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 (evening) — LiteRT looks through its own file now, so
 * the gate asks the loaded brain whether it sees (`brainSees`) and is ready with nothing to fetch.
 * The text-only line is still what an engine loaded without its encoders gets.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LookPanel(
    viewModel: ChatScreenViewModel,
    currentModel: LlmModel,
    onClose: () -> Unit,
    onOpenSettings: () -> Unit,
    bigEngine: BigEngineChoice = BigEngineChoice.LLAMA_CPP,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val percent by ProjectorDownloads.percent.collectAsState()
    val failure by ProjectorDownloads.failure.collectAsState()
    val landed by ProjectorDownloads.landed.collectAsState()
    val projector = Projectors.of(currentModel)
    val onPhone = remember(projector, landed, percent) { projector != null && ProjectorDownloads.onPhone(context, projector) }
    // LiteRT looks through its own file when it was loaded to (PlatformModule): nothing to fetch.
    // Asked again when the brain or its state changes: a switch builds a new engine.
    val engineState = viewModel.uiState.collectAsState().value.engineState
    val gate =
        LookGates.of(
            currentModel,
            projectorOnPhone = onPhone,
            downloadPercent = percent,
            bigEngine = bigEngine,
            liteRtSees = remember(currentModel, bigEngine, engineState) { viewModel.brainSees() },
        )
    // A download a previous run of the app started is still this panel's to show.
    LaunchedEffect(projector) { projector?.let { ProjectorDownloads.watch(context, it) } }

    var question by rememberSaveable { mutableStateOf("") }
    var secondsLeft by remember { mutableStateOf<Int?>(null) }
    // The last few seconds of how loud the room was, newest last, for the bar shown while listening.
    var levels by remember { mutableStateOf(List(LEVEL_BARS) { 0f }) }
    val ui by viewModel.uiState.collectAsState()
    var listening by remember { mutableStateOf<Job?>(null) }
    var note by remember { mutableStateOf<String?>(null) }

    fun show(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            val jpeg = LookMedia.jpegFor(context, uri)
            if (jpeg == null) {
                note = "M1K3 couldn't open that picture."
            } else {
                viewModel.sendMedia(jpeg, question, MediaKind.IMAGE)
                onClose()
            }
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { show(it) }

    // The camera writes into one lent file, read once and deleted.
    val photo = remember { File(File(context.cacheDir, "look").also { it.mkdirs() }, "photo.jpg") }
    val photoUri = remember { FileProvider.getUriForFile(context, "${context.packageName}.look", photo) }
    val take =
        rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
            if (!taken) {
                photo.delete()
                return@rememberLauncherForActivityResult
            }
            scope.launch {
                // Deleted whatever happens, a panel closed mid-read included.
                val jpeg = try { LookMedia.jpegFor(context, photoUri) } finally { photo.delete() }
                if (jpeg == null) {
                    note = "M1K3 couldn't read the photo."
                } else {
                    viewModel.sendMedia(jpeg, question, MediaKind.IMAGE)
                    onClose()
                }
            }
        }
    val askCamera =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) take.launch(photoUri) else note = "M1K3 needs the camera to take a photo. You can still pick a picture."
        }

    fun listen() {
        listening =
            scope.launch {
                secondsLeft = LookMedia.LISTEN_SECONDS
                levels = List(LEVEL_BARS) { 0f }
                val heard = LookMedia.listen(onSecond = { left -> secondsLeft = left }, onLevel = { level -> levels = levels.drop(1) + level })
                secondsLeft = null
                listening = null
                when {
                    heard == null -> note = "M1K3 couldn't use the microphone just now."
                    // Gemma answers silence with "please play the recording": don't ask it.
                    Loudness.tooQuiet(heard) -> note = "That was too quiet to hear anything. Try again, closer."
                    else -> {
                        viewModel.sendMedia(Wav.pcm16(heard, LookMedia.SAMPLE_RATE), question, MediaKind.AUDIO)
                        onClose()
                    }
                }
            }
    }
    val askMicrophone =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) listen() else note = "M1K3 needs the microphone to listen."
        }

    fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    ModalBottomSheet(
        onDismissRequest = {
            listening?.cancel()
            onClose()
        },
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(),
        ) {
            Text("Look and listen", style = MaterialTheme.typography.titleLarge)
            when (gate) {
                LookGate.NeedsBig -> {
                    Text("M1K3 sees and hears with its Big brain. This phone is using ${currentModel.displayName}, which reads text only.")
                    Button(onClick = {
                        onClose()
                        onOpenSettings()
                    }) { Text("Choose a brain in Settings") }
                }

                is LookGate.TextOnlyEngine -> {
                    Text(
                        "Big is answering through ${gate.engine}, which reads text only for now. " +
                            "Put Big back on llama.cpp in the brain menu to show it a picture or a sound.",
                    )
                    TextButton(onClick = onClose) { Text("Close") }
                }

                is LookGate.NeedsDownload -> {
                    Text(
                        "Big sees and hears through one more file, about ${gate.megabytes} MB. It is fetched once from Hugging Face " +
                            "and kept on this phone. What you show M1K3 stays on the phone, and the picture itself is never saved.",
                    )
                    Button(onClick = { projector?.let { ProjectorDownloads.start(context, currentModel, it) } }) { Text("Download ${gate.megabytes} MB") }
                }

                is LookGate.Downloading -> {
                    Text("Fetching the part of Big that sees and hears. You can close this, or leave M1K3; it carries on.")
                    // Its own picture, filling (Kev, 2026-12-11: an animation for each download).
                    DownloadArrival(
                        kind = DownloadKind.EYES,
                        title = "EYES AND EARS",
                        line = "From Hugging Face, once",
                        count = "${gate.percent}%",
                        percent = gate.percent,
                        animate = rememberMotionAllowed(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                LookGate.Ready -> {
                    val left = secondsLeft
                    if (left != null) {
                        Text("Listening… $left s")
                        LevelBars(levels, Modifier.fillMaxWidth().height(56.dp))
                        TextButton(onClick = { listening?.cancel().also { secondsLeft = null } }) { Text("Stop, and send nothing") }
                    } else {
                        OutlinedTextField(
                            value = question,
                            onValueChange = { question = it },
                            label = { Text("Ask about it (or leave empty)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { if (granted(Manifest.permission.CAMERA)) take.launch(photoUri) else askCamera.launch(Manifest.permission.CAMERA) },
                                modifier = Modifier.weight(1f),
                            ) { Text("Take a photo") }
                            OutlinedButton(
                                onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                modifier = Modifier.weight(1f),
                            ) { Text("Pick a picture") }
                        }
                        OutlinedButton(
                            onClick = {
                                if (granted(Manifest.permission.RECORD_AUDIO)) listen() else askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Listen for ${LookMedia.LISTEN_SECONDS} seconds") }
                        // How the answer comes back: the same switch as Settings' "Speak replies aloud".
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Answer in", style = MaterialTheme.typography.bodyMedium)
                            FilterChip(
                                selected = !ui.autoVoiceReply,
                                onClick = { if (ui.autoVoiceReply) viewModel.toggleAutoVoiceReply() },
                                label = { Text("Words") },
                            )
                            FilterChip(
                                selected = ui.autoVoiceReply,
                                onClick = { if (!ui.autoVoiceReply) viewModel.toggleAutoVoiceReply() },
                                label = { Text("Words and voice") },
                            )
                        }
                        Text(
                            "The picture or sound goes to the brain on this phone and is dropped. The chat keeps M1K3's words about it.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            (note ?: failure?.let { "The download stopped. $it" })?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

/** How many readings the level bar shows: about three seconds at sixteen a second. */
private const val LEVEL_BARS = 48

/**
 * The room's loudness over the last few seconds as a row of bars, newest on the right. Each bar
 * grows from the middle line; silence leaves a dot, so the line is always there to read.
 */
@Composable
internal fun LevelBars(
    levels: List<Float>,
    modifier: Modifier = Modifier,
) {
    val color = MaterialTheme.colorScheme.primary
    val quiet = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.clearAndSetSemantics { }) {
        if (levels.isEmpty()) return@Canvas
        val slot = size.width / levels.size
        val bar = slot * 0.6f
        levels.forEachIndexed { index, level ->
            val tall = maxOf(bar, level.coerceIn(0f, 1f) * size.height)
            drawRoundRect(
                color = if (level > 0f) color else quiet,
                topLeft = Offset(index * slot + (slot - bar) / 2f, (size.height - tall) / 2f),
                size = Size(bar, tall),
                cornerRadius = CornerRadius(bar / 2f, bar / 2f),
            )
        }
    }
}
