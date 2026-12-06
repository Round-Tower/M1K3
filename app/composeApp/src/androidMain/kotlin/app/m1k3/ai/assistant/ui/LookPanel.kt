package app.m1k3.ai.assistant.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import app.m1k3.ai.assistant.ai.download.ProjectorDownloads
import app.m1k3.ai.assistant.chat.ChatScreenViewModel
import app.m1k3.ai.domain.ai.LlmModel
import app.m1k3.ai.domain.ai.LookGate
import app.m1k3.ai.domain.ai.LookGates
import app.m1k3.ai.domain.ai.Loudness
import app.m1k3.ai.domain.ai.MediaKind
import app.m1k3.ai.domain.ai.Projectors
import app.m1k3.ai.domain.ai.Wav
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
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LookPanel(
    viewModel: ChatScreenViewModel,
    currentModel: LlmModel,
    onClose: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val percent by ProjectorDownloads.percent.collectAsState()
    val failure by ProjectorDownloads.failure.collectAsState()
    val landed by ProjectorDownloads.landed.collectAsState()
    val projector = Projectors.of(currentModel)
    val onPhone = remember(projector, landed, percent) { projector != null && ProjectorDownloads.onPhone(context, projector) }
    val gate = LookGates.of(currentModel, projectorOnPhone = onPhone, downloadPercent = percent)
    // A download a previous run of the app started is still this panel's to show.
    LaunchedEffect(projector) { projector?.let { ProjectorDownloads.watch(context, it) } }

    var question by rememberSaveable { mutableStateOf("") }
    var secondsLeft by remember { mutableStateOf<Int?>(null) }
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
                val jpeg = LookMedia.jpegFor(context, photoUri)
                photo.delete()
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
                val heard = LookMedia.listen { left -> secondsLeft = left }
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

                is LookGate.NeedsDownload -> {
                    Text(
                        "Big sees and hears through one more file, about ${gate.megabytes} MB. It is fetched once from Hugging Face " +
                            "and kept on this phone. What you show M1K3 stays on the phone, and the picture itself is never saved.",
                    )
                    Button(onClick = { projector?.let { ProjectorDownloads.start(context, currentModel, it) } }) { Text("Download ${gate.megabytes} MB") }
                }

                is LookGate.Downloading -> {
                    Text("Fetching the part of Big that sees and hears: ${gate.percent}%. You can close this, or leave M1K3; it carries on.")
                    LinearProgressIndicator(
                        progress = { gate.percent / 100f },
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Download ${gate.percent} percent" },
                    )
                }

                LookGate.Ready -> {
                    val left = secondsLeft
                    if (left != null) {
                        Text("Listening… $left s")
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
