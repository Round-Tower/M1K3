package app.m1k3.ai.assistant.ai.download

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.m1k3.ai.assistant.R
import app.m1k3.ai.domain.ai.DownloadIntegrity
import app.m1k3.ai.domain.ai.DownloadRetry
import app.m1k3.ai.domain.ai.LlmModel
import app.m1k3.ai.domain.ai.Projector
import app.m1k3.ai.domain.ai.Projectors
import co.touchlab.kermit.Logger
import kotlinx.coroutines.delay
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Fetches a brain's projector as WorkManager work under a foreground service, so the download
 * carries on when M1K3 is left, the screen locks or the app's process is frozen. A cut
 * connection is tried again from where it stopped ([DownloadRetry]); when the network is gone
 * the system runs the work again once it is back.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file); the brains' ModelDownloadWorker is the pattern.
 * Context: Kev, 2026-12-06, from his Pixel: "download needs to survive being background with
 * work manager - it failed for me trying to use vision". His log: two "Software caused
 * connection abort" cuts in eleven seconds, then the process frozen, on a download that ran in
 * a plain coroutine. ADR-0006 holds: the Look panel's Download button is the only starter.
 * Confidence: 0.5 (built and run on an emulator; leaving the app mid-download on the Pixel is
 * the check that matters, and it is Kev's).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — the pre-push security read: the file is held to the
 * projector's SHA-256, and a wrong hash ends the work instead of being retried.
 */
class ProjectorDownloadWorker(
    private val ctx: Context,
    params: WorkerParameters,
) : CoroutineWorker(ctx, params) {
    private val logger = Logger.withTag("ProjectorDownloadWorker")

    override suspend fun doWork(): ListenableWorker.Result {
        val projector =
            inputData.getString(KEY_MODEL_ID)?.let(LlmModel::findById)?.let(Projectors::of)
                ?: return ListenableWorker.Result.failure(workDataOf(KEY_ERROR to "This brain has nothing to download."))
        val manager = HttpModelDownloadManager(ctx)
        if (manager.isFileAvailable(projector.filename, projector.minFileSizeMb)) return ListenableWorker.Result.success()

        ModelDownloadWorker.createNotificationChannel(ctx)
        inFront(0, waiting = false)

        var stalls = 0
        var lastPercent = 0
        while (true) {
            val before = manager.partialBytes(projector.filename)
            var failed: String? = null
            manager.download(projector.id, DISPLAY_NAME, projector.url, projector.filename, projector.sha256).collect { step ->
                when (step) {
                    is DownloadProgress.InProgress -> {
                        val percent = step.progressPercent.coerceIn(0, 100)
                        if (percent != lastPercent) {
                            lastPercent = percent
                            setProgress(workDataOf(KEY_PERCENT to percent))
                            inFront(percent, waiting = false)
                        }
                    }

                    is DownloadProgress.Failed -> failed = step.error

                    else -> Unit
                }
            }
            if (failed == null && manager.isFileAvailable(projector.filename, projector.minFileSizeMb)) {
                return ListenableWorker.Result.success()
            }
            val why = failed ?: "The download stopped early."
            // A whole file with the wrong hash is not a cut connection: fetching it again and again
            // would spend gigabytes on the same answer. Stop, and say so.
            if (why == DownloadIntegrity.WRONG_FILE) {
                // Over for good: the yes goes with it. The Look panel's button writes a new one.
                PhoneDownloadConsent.of(ctx).withdraw(projector.id)
                return ListenableWorker.Result.failure(workDataOf(KEY_ERROR to why))
            }
            stalls = DownloadRetry.stalls(stalls, manager.partialBytes(projector.filename) - before)
            when (val next = DownloadRetry.after(stalls)) {
                is DownloadRetry.Next.Again -> {
                    logger.w { "cut at $lastPercent% ($why); again in ${next.waitMs} ms (stalls=$stalls)" }
                    inFront(lastPercent, waiting = true)
                    delay(next.waitMs)
                }

                DownloadRetry.Next.GiveUp -> {
                    val again = DownloadRetry.runAgain(runAttemptCount)
                    logger.w { "gave up this run at $lastPercent% ($why); the system runs it again: $again" }
                    // A run the system will start again keeps its yes; one that is over for good gives it back.
                    if (!again) PhoneDownloadConsent.of(ctx).withdraw(projector.id)
                    return if (again) ListenableWorker.Result.retry() else ListenableWorker.Result.failure(workDataOf(KEY_ERROR to why))
                }
            }
        }
    }

    /**
     * Holds the work in a foreground service with its progress showing. A run the system starts
     * again while M1K3 is in the background may not be allowed one: it then carries on as plain
     * work, which the system may stop sooner.
     */
    private suspend fun inFront(
        percent: Int,
        waiting: Boolean,
    ) {
        val notification =
            NotificationCompat
                .Builder(ctx, ModelDownloadWorker.CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_m1k3)
                .setContentTitle("Fetching what Big sees and hears through")
                .setContentText(if (waiting) "$percent%. Waiting for the network…" else "$percent%")
                .setProgress(100, percent, percent == 0)
                .setOngoing(true)
                .setSilent(true)
                .build()
        val info =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                ForegroundInfo(NOTIFICATION_ID, notification)
            }
        runCatching { setForeground(info) }.onFailure { logger.w { "no foreground service for this run: ${it.message}" } }
    }

    companion object {
        const val KEY_MODEL_ID = "model_id"
        const val KEY_PERCENT = "percent"
        const val KEY_ERROR = "error"
        private const val DISPLAY_NAME = "the part of Big that sees and hears"
        private const val NOTIFICATION_ID = 4201

        fun workName(projector: Projector): String = "projector_${projector.id}"

        /** Starts the download for [model]'s projector unless one is already queued or running. */
        fun enqueue(
            context: Context,
            model: LlmModel,
            projector: Projector,
        ): UUID {
            val request =
                OneTimeWorkRequestBuilder<ProjectorDownloadWorker>()
                    .setInputData(workDataOf(KEY_MODEL_ID to model.id))
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build()
            WorkManager.getInstance(context).enqueueUniqueWork(workName(projector), ExistingWorkPolicy.KEEP, request)
            return request.id
        }
    }
}
