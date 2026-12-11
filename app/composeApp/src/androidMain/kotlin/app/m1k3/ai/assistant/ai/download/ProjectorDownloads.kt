package app.m1k3.ai.assistant.ai.download

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager
import app.m1k3.ai.domain.ai.LlmModel
import app.m1k3.ai.domain.ai.Projector
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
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
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — the download is now WorkManager work
 * ([ProjectorDownloadWorker]) and this object only starts it and mirrors its state. On Kev's
 * Pixel the coroutine version was cut twice in eleven seconds and waited for a tap each time
 * (Kev: "download needs to survive being background with work manager"). The header's "runs
 * in the app's process, outside any screen" described that version. Confidence: 0.5 until
 * Kev leaves the app mid-download on the Pixel.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — the pre-push review: a start that joined pending
 * work took the new request's id, ignored the real work's failure and left the panel on a
 * percentage. The mirror now follows whichever work shows itself alive. Not unit-tested (WorkManager).
 */
object ProjectorDownloads {
    private val logger = Logger.withTag("ProjectorDownloads")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _percent = MutableStateFlow<Int?>(null)

    /** Progress of the download queued or in flight, or null: none is. */
    val percent: StateFlow<Int?> = _percent.asStateFlow()

    private val _failure = MutableStateFlow<String?>(null)

    /** Why the last download stopped for good, until the next one starts. */
    val failure: StateFlow<String?> = _failure.asStateFlow()

    private val _landed = MutableStateFlow(0)

    /** Counts finished downloads, so a screen can look at the disk again. */
    val landed: StateFlow<Int> = _landed.asStateFlow()

    private var watching: Job? = null

    /** The work this process started; an older run's failure is not this one's. */
    // started, fresh and watching are plain fields: every reader and writer is on the main thread
    // (start and watch are called from it, and the mirror collects on Dispatchers.Main).
    private var started: java.util.UUID? = null

    /** True from a start until the work it queued (or the pending work it joined) is seen alive. */
    private var fresh = false

    fun onPhone(
        context: Context,
        projector: Projector,
    ): Boolean = HttpModelDownloadManager(context.applicationContext).isFileAvailable(projector.filename, projector.minFileSizeMb)

    /** Starts the download unless one is already queued or running. Call from the main thread. */
    fun start(
        context: Context,
        model: LlmModel,
        projector: Projector,
    ) {
        _failure.value = null
        if (_percent.value == null) _percent.value = 0
        // The one caller is the Look panel's "Download N MB" button, under a line that says what
        // the file is and where it comes from: that touch is the person's yes, written down here
        // because the download manager refuses a file with no yes on record (2026-12-11).
        PhoneDownloadConsent.of(context).accept(projector.id)
        // With KEEP, an enqueue while work is pending keeps the old work, and this id then names
        // work that never runs. So the id alone cannot say whose failure is whose: [fresh] holds
        // until the work that is really there has shown itself queued or running.
        started = ProjectorDownloadWorker.enqueue(context.applicationContext, model, projector)
        fresh = true
        watch(context, projector)
    }

    /**
     * Follows the download's work, including one a previous run of the app started. Safe to
     * call again; call from the main thread.
     */
    fun watch(
        context: Context,
        projector: Projector,
    ) {
        if (watching?.isActive == true) return
        watching =
            scope.launch {
                WorkManager
                    .getInstance(context.applicationContext)
                    .getWorkInfosForUniqueWorkFlow(ProjectorDownloadWorker.workName(projector))
                    .collect { infos -> mirror(infos.lastOrNull()) }
            }
    }

    private fun mirror(info: WorkInfo?) {
        when (info?.state) {
            WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> {
                fresh = false
                _percent.value = _percent.value ?: 0
            }

            WorkInfo.State.RUNNING -> {
                fresh = false
                _percent.value = info.progress.getInt(ProjectorDownloadWorker.KEY_PERCENT, _percent.value ?: 0)
            }

            WorkInfo.State.SUCCEEDED -> {
                _percent.value = null
                _landed.value += 1
            }

            WorkInfo.State.FAILED -> {
                // A failure seen before the newly started work has shown itself is the last run's.
                if (fresh && info.id != started) return
                _percent.value = null
                _failure.value = info.outputData.getString(ProjectorDownloadWorker.KEY_ERROR) ?: "The download stopped."
                logger.w { "projector download failed: ${_failure.value}" }
            }

            WorkInfo.State.CANCELLED, null -> if (!fresh) _percent.value = null
        }
    }
}
