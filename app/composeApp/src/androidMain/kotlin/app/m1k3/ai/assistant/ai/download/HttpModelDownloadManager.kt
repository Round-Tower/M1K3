package app.m1k3.ai.assistant.ai.download

import android.content.Context
import app.m1k3.ai.domain.download.DownloadConsent
import app.m1k3.ai.domain.download.DownloadGate
import app.m1k3.ai.domain.ai.DownloadIntegrity
import app.m1k3.ai.domain.ai.LlmModel
import app.m1k3.ai.domain.ai.ModelDownloadManager
import co.touchlab.kermit.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * HTTP-based ModelDownloadManager for downloading GGUF models.
 *
 * Downloads model files from HuggingFace to internal storage.
 * Supports progress tracking and resumable downloads.
 *
 * @param context Android context for internal storage access
 *
 * Signed (dropped connections, and the quiet end): Kev + claude-opus-5.5, 2026-12-17. Prior: Unknown (the rest is unsigned).
 * Context: on Kev's Pixel the notes model's fetch died twice on "Software caused connection abort" and
 * waited a day; [DownloadProgress.Failed.dropped] tells a connection that failed from a refusal, so a
 * fetch can be tried again. "Download complete" was followed by "cancelled", because the collector
 * stops at Complete; a fetch that landed no longer says it was cancelled. Confidence 0.8.
 */
class HttpModelDownloadManager(
    private val context: Context,
    /** What the person has said yes to. A file that is not in it is never fetched ([DownloadGate]). */
    private val consent: DownloadConsent = PhoneDownloadConsent.of(context),
) : ModelDownloadManager {
    private val logger = Logger.withTag("HttpModelDownloadManager")
    private val modelsDir: File get() = File(context.filesDir, "models").also { it.mkdirs() }

    override fun isModelAvailable(modelId: String): Boolean {
        val model = LlmModel.findById(modelId) ?: return false
        val file = File(modelsDir, model.filename)
        return file.exists() && model.isWholeFile(file.length())
    }

    override fun getModelPath(modelId: String): String? {
        val model = LlmModel.findById(modelId) ?: return null
        val file = File(modelsDir, model.filename)
        return if (file.exists() && file.length() > 0) file.absolutePath else null
    }

    override fun deleteModel(modelId: String): Boolean {
        val model = LlmModel.findById(modelId) ?: return false
        val file = File(modelsDir, model.filename)
        return if (file.exists()) {
            logger.i { "Deleting model $modelId (${file.length() / 1_000_000}MB)" }
            file.delete()
        } else {
            false
        }
    }

    /**
     * Download a model from HuggingFace with progress reporting.
     *
     * @param model The LlmModel to download
     * @return Flow emitting DownloadProgress updates
     */
    fun download(model: LlmModel): Flow<DownloadProgress> =
        download(model.id, model.displayName, getDownloadUrl(model), model.filename, sha256 = model.pin?.sha256)

    /**
     * Generic file download — same single-flight / resume / integrity path as the
     * model download, but for anything the [LlmModel] sealed type doesn't cover
     * (the EmbeddingGemma GGUF). Lands under the same `filesDir/models` dir.
     */
    fun download(
        id: String,
        displayName: String,
        url: String,
        filename: String,
        /** Given, the finished file must have this SHA-256 or it is thrown away, never kept. */
        sha256: String? = null,
    ): Flow<DownloadProgress> =
        flow {
            // Nobody fetches a file the person has not said yes to (Kev, 2026-12-11). Checked here,
            // before any connection, so no caller can fetch one by forgetting to ask.
            DownloadGate.refusal(id, consent)?.let { why ->
                logger.w { "Download of $displayName refused: nobody accepted it" }
                emit(DownloadProgress.Failed(id, why))
                return@flow
            }
            // Single-flight per id: a second collector while one is writing would
            // see the .tmp, send a Range header, get a 206 and APPEND to a file the
            // first writer is still filling (the 2x file of 2026-08-21).
            if (!inFlight.add(id)) {
                logger.w { "Download of $displayName already in flight — ignoring duplicate request" }
                emit(DownloadProgress.Failed(id, "Already downloading $displayName."))
                return@flow
            }
            try {
                downloadExclusive(id, displayName, url, filename, sha256)
            } finally {
                inFlight.remove(id)
            }
        }.onEach { progress ->
            // The file landed: the yes is used up. If it is ever gone again, it is asked for again.
            if (progress is DownloadProgress.Complete) consent.withdraw(id)
        }.flowOn(Dispatchers.IO)

    private val inFlight =
        java.util.concurrent.ConcurrentHashMap
            .newKeySet<String>()

    /**
     * True if [filename] is on disk at ≥ [minFileSizeMb] (a complete download).
     * Absolute path via [localPath].
     */
    fun isFileAvailable(
        filename: String,
        minFileSizeMb: Int,
    ): Boolean = localPath(filename, minFileSizeMb) != null

    /** Bytes of [filename] fetched so far by a download that has not finished (its `.tmp`), or 0. */
    fun partialBytes(filename: String): Long = File(modelsDir, "$filename.tmp").takeIf { it.exists() }?.length() ?: 0L

    /** Throws away what an unfinished download of [filename] left (its `.tmp`). The person cancelled, or said no to an old half. */
    fun removePartial(filename: String) {
        File(modelsDir, "$filename.tmp").delete()
    }

    /** Throws away a finished [filename] that would not load, so it can be fetched again after a yes. */
    fun removeFile(filename: String) {
        File(modelsDir, filename).delete()
    }

    /** Absolute path of a complete [filename] (≥ [minFileSizeMb]), or null. */
    fun localPath(
        filename: String,
        minFileSizeMb: Int,
    ): String? {
        val file = File(modelsDir, filename)
        val minBytes = minFileSizeMb.toLong() * 1024 * 1024
        return if (file.exists() && file.length() >= minBytes) file.absolutePath else null
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<DownloadProgress>.downloadExclusive(
        id: String,
        displayName: String,
        url: String,
        filename: String,
        sha256: String?,
    ) {
        val targetFile = File(modelsDir, filename)
        val tempFile = File(modelsDir, "$filename.tmp")

        // Capture existing bytes BEFORE opening any connection
        val existingBytes = if (tempFile.exists()) tempFile.length() else 0L

        logger.i { "Downloading ${displayName} (already on disk: ${existingBytes / 1_000_000}MB)" }
        emit(DownloadProgress.Starting(id))

        try {
            val conn = followRedirects(url, tempFile)
            val isResume = conn.responseCode == 206 && existingBytes > 0

            // For a 206 response the server sends only the remaining bytes,
            // so totalBytes = server content-length + already on disk.
            // For a 200 (server ignored Range) start fresh.
            val totalBytes = conn.contentLengthLong + if (isResume) existingBytes else 0L
            var downloadedBytes = if (isResume) existingBytes else 0L

            logger.i { "Response ${conn.responseCode}, server bytes: ${conn.contentLengthLong / 1_000_000}MB, resume: $isResume" }

            conn.inputStream.use { input ->
                // CRITICAL: append when resuming so prior bytes are not overwritten
                java.io.FileOutputStream(tempFile, isResume).use { output ->
                    val buf = ByteArray(65536)
                    var n: Int
                    while (input.read(buf).also { n = it } != -1) {
                        output.write(buf, 0, n)
                        downloadedBytes += n
                        val pct = if (totalBytes > 0) (downloadedBytes * 100L / totalBytes).toInt() else 0
                        emit(DownloadProgress.InProgress(id, downloadedBytes, totalBytes, pct))
                    }
                }
            }

            // Validate completeness before declaring success.
            // HTTP streams can end early without an IOException — the loop exits
            // normally but the file is truncated. Check we got ≥99% of expected bytes.
            val actualBytes = tempFile.length()
            when (DownloadIntegrity.check(actualBytes, totalBytes, exact = sha256 != null)) {
                DownloadIntegrity.Verdict.TRUNCATED -> {
                    logger.e { "Truncated download: got ${actualBytes / 1_000_000}MB of ${totalBytes / 1_000_000}MB" }
                    // Keep as .tmp so next attempt resumes from this point
                    emit(
                        DownloadProgress.Failed(
                            id,
                            "Download incomplete (${actualBytes / 1_000_000}MB of ${totalBytes / 1_000_000}MB). Tap retry to resume.",
                            dropped = true,
                        ),
                    )
                    return
                }

                DownloadIntegrity.Verdict.OVERSIZE -> {
                    // Never a good file — two writers landed on one .tmp. Start clean.
                    logger.e { "Oversize download: ${actualBytes / 1_000_000}MB of ${totalBytes / 1_000_000}MB — discarding" }
                    tempFile.delete()
                    emit(DownloadProgress.Failed(id, "Download was corrupted. Tap retry to download again."))
                    return
                }

                DownloadIntegrity.Verdict.COMPLETE -> {
                    Unit
                }
            }

            // A pinned file is held to its hash before it gets the name the engine loads.
            if (sha256 != null && !DownloadIntegrity.digestMatches(sha256, FileDigest.sha256(tempFile))) {
                logger.e { "Checksum mismatch for $displayName — discarding" }
                tempFile.delete()
                emit(DownloadProgress.Failed(id, DownloadIntegrity.WRONG_FILE))
                return
            }

            tempFile.renameTo(targetFile)
            logger.i { "Download complete: ${targetFile.length() / 1_000_000}MB" }
            emit(DownloadProgress.Complete(id, targetFile.absolutePath))
        } catch (e: kotlinx.coroutines.CancellationException) {
            // A cancelled download (another brain picked) is not a failure —
            // the .tmp stays for resume. Rethrow so the flow completes cleanly.
            // A collector that stops at Complete cancels too, after the file landed: nothing to say then.
            if (!targetFile.exists()) {
                logger.i { "Download of $displayName cancelled (${tempFile.length() / 1_000_000}MB kept for resume)" }
            }
            throw e
        } catch (e: Exception) {
            val dropped = droppedConnection(e)
            if (dropped) {
                logger.w { "Download dropped: ${e::class.simpleName}: ${e.message}" }
            } else {
                logger.e(e) { "Download failed: ${e.message}" }
            }
            emit(DownloadProgress.Failed(id, e.message ?: "Download failed", dropped = dropped))
        }
    }

    /**
     * Follow HTTP redirects manually, including cross-host redirects.
     *
     * Java's HttpURLConnection.instanceFollowRedirects does NOT follow
     * redirects across different hosts (e.g., huggingface.co → xethub.hf.co).
     * HuggingFace uses cross-host 302s to CDN, so we handle it manually.
     */
    private fun followRedirects(
        initialUrl: String,
        tempFile: File,
        maxRedirects: Int = 5,
    ): HttpURLConnection {
        var url = initialUrl
        var redirectCount = 0

        while (redirectCount < maxRedirects) {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 30_000
            connection.readTimeout = 60_000
            connection.instanceFollowRedirects = false // We handle redirects ourselves

            // Support resume
            if (tempFile.exists() && tempFile.length() > 0) {
                connection.setRequestProperty("Range", "bytes=${tempFile.length()}-")
            }

            connection.connect()
            val responseCode = connection.responseCode

            if (responseCode in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()

                if (location == null) {
                    throw java.io.IOException("Redirect without Location header")
                }

                // A relative Location is read against the page it came from; only https is followed.
                val next = URL(URL(url), location).toString()
                if (!DownloadIntegrity.redirectAllowed(next)) {
                    throw java.io.IOException("Refused a redirect that was not https")
                }
                logger.d { "Following redirect ($responseCode) → ${java.net.URI(next).host}" }
                url = next
                redirectCount++
            } else if (responseCode in 200..299) {
                logger.i { "Connected: $responseCode, content-length: ${connection.contentLengthLong}" }
                return connection
            } else {
                connection.disconnect()
                throw java.io.IOException("HTTP $responseCode: ${connection.responseMessage}")
            }
        }

        throw java.io.IOException("Too many redirects ($maxRedirects)")
    }

    /**
     * Get the HuggingFace download URL for a model.
     */
    private fun getDownloadUrl(model: LlmModel): String =
        when (model) {
            // Active tiers — public, no HuggingFace auth required.
            // ⚠️ Qwen3.5 comes from unsloth, NOT bartowski: bartowski's Qwen3.5 GGUFs
            // were re-converted WITH the MTP head (block_count 25, nextn_predict_layers
            // 1) and mainline llama.cpp — whose own converter ignores MTP for Qwen3.5 —
            // refuses them with "missing tensor 'blk.24.ssm_conv1d.weight'". Verified
            // by reading both repos' GGUF headers over HTTP, 2026-08-21 on the Pixel.
            is LlmModel.Qwen35_0B8 -> {
                "https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/main/${model.filename}"
            }

            is LlmModel.Qwen3_0B6 -> {
                "https://huggingface.co/bartowski/Qwen_Qwen3-0.6B-GGUF/resolve/main/${model.filename}"
            }

            is LlmModel.Qwen35_2B -> {
                "https://huggingface.co/unsloth/Qwen3.5-2B-GGUF/resolve/main/${model.filename}"
            }

            is LlmModel.Qwen3_1B7 -> {
                "https://huggingface.co/bartowski/Qwen_Qwen3-1.7B-GGUF/resolve/main/${model.filename}"
            }

            is LlmModel.Gemma4_E2B_LiteRt -> {
                "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/${model.downloadRevision}/${model.filename}"
            }

            is LlmModel.Gemma4_E2B -> {
                "https://huggingface.co/unsloth/gemma-4-E2B-it-GGUF/resolve/main/${model.filename}"
            }

            // Superseded — kept for reference, still downloadable
            is LlmModel.Qwen25_1B5 -> {
                "https://huggingface.co/bartowski/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/${model.filename}"
            }

            is LlmModel.SmolLM2_360M -> {
                "https://huggingface.co/bartowski/SmolLM2-360M-Instruct-GGUF/resolve/main/${model.filename}"
            }

            // Legacy — Gemma 3 requires HF auth (401 without token)
            is LlmModel.Gemma3_270M -> {
                "https://huggingface.co/bartowski/gemma-3-270m-it-GGUF/resolve/main/${model.filename}"
            }

            is LlmModel.Gemma3_1B -> {
                "https://huggingface.co/bartowski/gemma-3-1b-it-GGUF/resolve/main/${model.filename}"
            }

            else -> {
                "https://huggingface.co/models/${model.filename}"
            }
        }
}

/**
 * A connection that failed or was cut (worth another try), not a server's refusal or a wrong file. A body the
 * server cut short reaches Android's HTTP stack as a ProtocolException ("unexpected end of stream"). A certificate
 * that is refused (a handshake or an unverified peer: a bad certificate, a captive portal) is not a drop: trying
 * again would only show "Downloading" for two minutes before saying the same (code review, 2026-12-17).
 */
internal fun droppedConnection(e: Throwable): Boolean =
    when (e) {
        is javax.net.ssl.SSLHandshakeException, is javax.net.ssl.SSLPeerUnverifiedException -> false
        is java.net.SocketException, is java.net.SocketTimeoutException, is java.net.UnknownHostException -> true
        is javax.net.ssl.SSLException, is java.io.EOFException, is java.net.ProtocolException -> true
        else -> false
    }

/**
 * Download progress state.
 */
sealed class DownloadProgress {
    abstract val modelId: String

    data class Starting(
        override val modelId: String,
    ) : DownloadProgress()

    data class InProgress(
        override val modelId: String,
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val progressPercent: Int,
    ) : DownloadProgress()

    data class Complete(
        override val modelId: String,
        val filePath: String,
    ) : DownloadProgress()

    data class Failed(
        override val modelId: String,
        val error: String,
        /** The connection failed or was cut ([droppedConnection]): a later try resumes from where it got to. */
        val dropped: Boolean = false,
    ) : DownloadProgress()
}
