package app.m1k3.ai.assistant.ai.download

import android.content.Context
import app.m1k3.ai.domain.ai.Projector
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Fetches a brain's projector (the file it sees and hears through) when the person asks, and
 * never otherwise. Runs in the app's process, outside any screen, so leaving the chat does not
 * stop a download of about 1 GB; one that is cut short resumes from where it stopped
 * ([HttpModelDownloadManager]: single-flight, resume, the same folder as the brains).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "I think we do need Vision on device". ADR-0006: network only when
 * the person starts it; the Look panel's Download button is the only caller.
 * Confidence: 0.6 (the manager under it is proven on the brains; this wrapper is run on an emulator only).
 */
object ProjectorDownloads {
    private val logger = Logger.withTag("ProjectorDownloads")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _percent = MutableStateFlow<Int?>(null)

    /** Progress of the download in flight, or null: none is running. */
    val percent: StateFlow<Int?> = _percent.asStateFlow()

    private val _failure = MutableStateFlow<String?>(null)

    /** Why the last download stopped, until the next one starts. */
    val failure: StateFlow<String?> = _failure.asStateFlow()

    private val _landed = MutableStateFlow(0)

    /** Counts finished downloads, so a screen can look at the disk again. */
    val landed: StateFlow<Int> = _landed.asStateFlow()

    fun onPhone(
        context: Context,
        projector: Projector,
    ): Boolean = HttpModelDownloadManager(context.applicationContext).isFileAvailable(projector.filename, projector.minFileSizeMb)

    fun start(
        context: Context,
        projector: Projector,
    ) {
        if (_percent.value != null) return
        _percent.value = 0
        _failure.value = null
        val manager = HttpModelDownloadManager(context.applicationContext)
        scope.launch {
            try {
                manager.download(projector.id, "the part of Big that sees and hears", projector.url, projector.filename).collect { step ->
                    when (step) {
                        is DownloadProgress.Starting -> _percent.value = 0
                        is DownloadProgress.InProgress -> _percent.value = step.progressPercent.coerceIn(0, 100)
                        is DownloadProgress.Complete -> _landed.value += 1
                        is DownloadProgress.Failed -> _failure.value = step.error
                    }
                }
            } catch (e: Exception) {
                logger.w(e) { "projector download stopped" }
                _failure.value = e.message ?: "The download stopped."
            } finally {
                _percent.value = null
            }
        }
    }
}
