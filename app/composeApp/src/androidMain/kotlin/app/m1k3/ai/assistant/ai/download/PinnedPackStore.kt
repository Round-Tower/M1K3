package app.m1k3.ai.assistant.ai.download

import app.m1k3.ai.domain.download.DownloadConsent
import app.m1k3.ai.domain.tts.KokoroVoicePack
import app.m1k3.ai.domain.tts.VoicePackState
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.security.MessageDigest

private val logger = Logger.withTag("PinnedPackStore")

/**
 * A thing M1K3 downloads as a few pinned files (its voice, its ears): whether they are here, fetching them when the
 * person asks, and removing them. A file counts only after its SHA-256 has matched the pinned one; a match is recorded
 * beside the file so a large one is not hashed again on every launch.
 *
 * The fetch goes through the app's one model downloader ([download]), so this adds no network caller of its own.
 *
 * Signed: Kev + claude-opus-5-6, 2026-12-31
 * Prior: KokoroVoiceStore (Kev + claude-fable-5.2, 2026-12-04), whose code this is, moved here unchanged except for
 * [idPrefix], so that the ears (EarStore) could have it too. Confidence 0.8: KokoroVoiceStoreTest still holds its rules.
 */
open class PinnedPackStore(
    private val modelsDir: File,
    private val download: (KokoroVoicePack.PinnedFile) -> Flow<DownloadProgress>,
    private val files: List<KokoroVoicePack.PinnedFile>,
    /** What this pack's files are fetched and accepted under. */
    private val idPrefix: String,
    /** The record of what the person said yes to fetching; the download manager refuses a file not in it. */
    private val consent: DownloadConsent? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val current = MutableStateFlow(if (allChecked()) VoicePackState.Installed else VoicePackState.NotInstalled)
    val state: StateFlow<VoicePackState> = current.asStateFlow()

    val isInstalled: Boolean get() = allChecked()

    /** Called before the files are deleted, so an engine holding the model open can let go of it. */
    var onRemove: (() -> Unit)? = null

    private var job: Job? = null

    fun file(pinned: KokoroVoicePack.PinnedFile): File = File(modelsDir, pinned.localName)

    /**
     * Starts the download if it is not already here or on its way. It outlives the screen that asked for it.
     * Called only by controls that name the size and the host, so this is where the person's yes is written down.
     */
    @Synchronized
    fun install() {
        if (job?.isActive == true || allChecked()) return
        files.forEach { consent?.accept(downloadId(idPrefix, it)) }
        // A download just cancelled may still be letting go: wait for it, so its
        // last word ("not installed") cannot land on top of this one's progress.
        val previous = job
        job =
            scope.launch {
                previous?.join()
                installNow()
            }
    }

    /** The job is kept, cancelled, so the next [install] can wait for it to finish stopping. */
    @Synchronized
    fun cancel() {
        job?.cancel()
        files.forEach { consent?.withdraw(downloadId(idPrefix, it)) }
    }

    fun remove() {
        cancel()
        onRemove?.invoke()
        for (pinned in files) {
            file(pinned).delete()
            marker(pinned).delete()
            File(modelsDir, "${pinned.localName}.tmp").delete()
        }
        current.value = VoicePackState.NotInstalled
    }

    suspend fun installNow() {
        current.value = VoicePackState.Downloading(0f)
        try {
            for ((index, pinned) in files.withIndex()) {
                if (checked(pinned)) continue
                // A whole file with no record (put there by hand, or left by a crash before the record): check it before fetching.
                if (!adopt(pinned)) {
                    if (!fetch(index, pinned)) return
                }
            }
            current.value = VoicePackState.Installed
        } catch (cancelled: CancellationException) {
            current.value = VoicePackState.NotInstalled
            throw cancelled
        } catch (e: Exception) {
            logger.w(e) { "$idPrefix install failed" }
            current.value = VoicePackState.Failed(DID_NOT_FINISH)
        }
    }

    private suspend fun fetch(
        index: Int,
        pinned: KokoroVoicePack.PinnedFile,
    ): Boolean {
        // The record first: an old one beside a new, unchecked file of the right size would read as checked.
        marker(pinned).delete()
        file(pinned).delete()
        var failure: String? = null
        download(pinned).collect { progress ->
            when (progress) {
                is DownloadProgress.InProgress -> current.value = VoicePackState.Downloading(KokoroVoicePack.progress(index, progress.bytesDownloaded, files))
                is DownloadProgress.Failed -> failure = progress.error
                else -> Unit
            }
        }
        if (failure != null) {
            logger.w { "${pinned.localName}: $failure" }
            current.value = VoicePackState.Failed(DID_NOT_FINISH)
            return false
        }
        if (!adopt(pinned)) {
            logger.w { "${pinned.localName}: size or hash did not match the pin" }
            file(pinned).delete()
            current.value = VoicePackState.Failed(DID_NOT_MATCH)
            return false
        }
        return true
    }

    private fun allChecked(): Boolean = files.all(::checked)

    private fun marker(pinned: KokoroVoicePack.PinnedFile): File = File(modelsDir, "${pinned.localName}.sha256")

    /** Whole, and its hash matched once before. */
    private fun checked(pinned: KokoroVoicePack.PinnedFile): Boolean {
        val file = file(pinned)
        val marker = marker(pinned)
        return pinned.isWhole(file.length()) && marker.isFile && marker.readText() == pinned.sha256
    }

    /** Hashes a whole file and records the match. False when it is missing, short or different. */
    private fun adopt(pinned: KokoroVoicePack.PinnedFile): Boolean {
        val file = file(pinned)
        if (!pinned.isWhole(file.length()) || sha256(file) != pinned.sha256) return false
        marker(pinned).writeText(pinned.sha256)
        // A part-download left beside a file that turned out to be whole is of no more use.
        File(modelsDir, "${pinned.localName}.tmp").delete()
        return true
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val DID_NOT_FINISH = "The download did not finish. Check the connection and try again."
        private const val DID_NOT_MATCH = "The download was not the file M1K3 expected, so it was thrown away. Try again."

        /** The id a file is fetched and accepted under. */
        fun downloadId(
            prefix: String,
            pinned: KokoroVoicePack.PinnedFile,
        ): String = "$prefix:${pinned.localName}"
    }
}
