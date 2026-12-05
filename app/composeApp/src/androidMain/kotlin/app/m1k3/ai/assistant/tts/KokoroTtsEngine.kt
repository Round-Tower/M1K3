package app.m1k3.ai.assistant.tts

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import app.m1k3.ai.domain.tts.AudioSample
import app.m1k3.ai.domain.tts.KokoroSpeechPlan
import app.m1k3.ai.domain.tts.KokoroVoicePack
import app.m1k3.ai.domain.tts.TtsEngine
import app.m1k3.ai.domain.tts.TtsErrorCode
import app.m1k3.ai.domain.tts.TtsResult
import app.m1k3.ai.domain.tts.Voice
import app.m1k3.ai.domain.tts.g2p.KokoroDictionary
import app.m1k3.ai.domain.tts.g2p.KokoroG2P
import app.m1k3.ai.domain.tts.g2p.KokoroVoiceStyle
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.util.zip.Inflater
import kotlin.coroutines.coroutineContext

private val logger = Logger.withTag("KokoroTtsEngine")

/**
 * M1K3's own voice: Kokoro-82M on ONNX Runtime, on the phone's CPU.
 *
 * The model and Daniel's voice are not in the APK. They are the two files
 * [KokoroVoiceStore] fetches when the user asks; until they are there
 * [loadModel] fails and the phone's own voice speaks. Text becomes tokens
 * through the Mac's pronunciation code ([KokoroG2P], with its dictionary as an
 * asset), and an answer is made piece by piece ([KokoroSpeechPlan]) so the
 * first sentence can play while the next is being made.
 *
 * CPU only: the old NNAPI attempt is gone (NNAPI is deprecated, and a model
 * with dynamic shapes mostly falls back to CPU through it anyway).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.5 until it has been
 * heard on a phone. This replaces an engine that looked for its model in the
 * APK's assets, where it never was, with a hand-written phonemizer.
 * Prior: Unknown.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-04 (later), after two independent reads (security, code review) —
 * [release] no longer closes the session under a running pass. Reasoned from
 * the code, not reproduced: "Remove" while speaking has not been tried on a device.
 *
 * @param context for the dictionary asset (null in unit tests: nothing loads)
 * @param store where the downloaded files are (null in unit tests)
 */
class KokoroTtsEngine(
    private val context: Context?,
    private val store: KokoroVoiceStore? = null,
) : TtsEngine {
    override val sampleRate: Int = AudioSample.KOKORO_SAMPLE_RATE

    @Volatile
    override var isLoaded: Boolean = false
        private set

    private class Loaded(
        val env: OrtEnvironment,
        val session: OrtSession,
        /** Daniel's voice: [KokoroVoiceStyle.ROWS] rows of [KokoroVoiceStyle.STYLE_WIDTH] floats. */
        val styles: FloatArray,
        val g2p: KokoroG2P,
    )

    @Volatile
    private var loaded: Loaded? = null

    /** One load at a time, and one forward pass at a time: the session is not shared between two answers. */
    private val loadLock = Mutex()
    private val runLock = Mutex()

    /** Closes a released session once the pass using it has finished. */
    private val closer = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override suspend fun loadModel(): Result<Unit> =
        withContext(Dispatchers.IO) {
            loadLock.withLock {
                if (isLoaded) return@withLock Result.success(Unit)
                val ctx = context ?: return@withLock Result.failure(IllegalStateException("Context required to load the voice"))
                val files = store?.takeIf { it.isInstalled } ?: return@withLock Result.failure(IllegalStateException("M1K3's voice is not downloaded"))
                runCatching {
                    val started = System.nanoTime()
                    val env = OrtEnvironment.getEnvironment()
                    val session =
                        OrtSession.SessionOptions().use { options ->
                            options.setIntraOpNumThreads(THREADS)
                            options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                            // By path: the runtime maps the file instead of the app holding 86 MB on its heap.
                            env.createSession(files.file(KokoroVoicePack.model).absolutePath, options)
                        }
                    try {
                        val styles = readFloats(files.file(KokoroVoicePack.voice).readBytes())
                        check(styles.size == KokoroVoiceStyle.ROWS * KokoroVoiceStyle.STYLE_WIDTH) { "voice file holds ${styles.size} floats" }
                        val g2p = KokoroG2P.fromInflated(inflate(ctx.assets.open(DICTIONARY_ASSET).use { it.readBytes() }))
                        loaded = Loaded(env, session, styles, g2p)
                        isLoaded = true
                    } catch (t: Throwable) {
                        runCatching { session.close() }
                        throw t
                    }
                    logger.i { "voice ready in ${(System.nanoTime() - started) / 1_000_000} ms" }
                }.onFailure { logger.w(it) { "voice did not load" } }
            }
        }

    override suspend fun synthesize(
        text: String,
        voice: Voice,
        speed: Float,
    ): TtsResult {
        if (!isLoaded) return TtsResult.Error(TtsErrorCode.MODEL_NOT_LOADED, "Call loadModel() first")
        if (text.isBlank()) return TtsResult.Error(TtsErrorCode.PHONEMIZATION_FAILED, "Cannot synthesize empty text")
        val pieces = ArrayList<FloatArray>()
        val made = synthesizeStreaming(text, voice, speed) { pieces += it.samples }
        made.exceptionOrNull()?.let { return TtsResult.Error(TtsErrorCode.SYNTHESIS_FAILED, it.message ?: "Unknown error") }
        if (pieces.isEmpty()) return TtsResult.Error(TtsErrorCode.PHONEMIZATION_FAILED, "Nothing sayable in the text")
        val all = FloatArray(pieces.sumOf { it.size })
        var at = 0
        for (piece in pieces) {
            piece.copyInto(all, at)
            at += piece.size
        }
        return TtsResult.Success(AudioSample(all, sampleRate))
    }

    /**
     * Makes [text] piece by piece and hands each to [onChunk] as soon as it
     * exists. [voice] is not read: the one voice downloaded is Daniel's.
     */
    override suspend fun synthesizeStreaming(
        text: String,
        voice: Voice,
        speed: Float,
        onChunk: (AudioSample) -> Unit,
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            val box = loaded ?: return@withContext Result.failure(IllegalStateException("Model not loaded"))
            try {
                val pace = speed.coerceIn(0.5f, 2.0f)
                for (piece in KokoroSpeechPlan.utterances(text, box.g2p)) {
                    coroutineContext.ensureActive()
                    val started = System.nanoTime()
                    val samples =
                        runLock.withLock {
                            // Released (the voice was removed) while this piece waited its turn: its session is closed.
                            check(loaded === box) { "the voice was removed" }
                            infer(box, piece, pace)
                        }
                    val tookMs = (System.nanoTime() - started) / 1_000_000
                    logger.i { "piece of ${piece.inputIds.size - 2} tokens: ${samples.size * 1000L / sampleRate} ms of audio in $tookMs ms" }
                    if (samples.isNotEmpty()) onChunk(AudioSample(samples, sampleRate))
                }
                Result.success(Unit)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                logger.w(e) { "synthesis failed" }
                Result.failure(e)
            }
        }

    /**
     * Lets go of the model. The session is closed only when no forward pass is
     * inside it: closing under a running pass is a use-after-free in native
     * code (found by a code review, 2026-12-04, for "Remove" tapped while M1K3
     * is speaking; not reproduced on a device). A pass in progress finishes
     * first, and the next piece finds the voice gone.
     */
    override fun release() {
        val box = loaded ?: return
        loaded = null
        isLoaded = false
        // The environment is shared with the embedder: only the session is ours to close.
        if (runLock.tryLock()) {
            try {
                runCatching { box.session.close() }
            } finally {
                runLock.unlock()
            }
        } else {
            closer.launch { runLock.withLock { runCatching { box.session.close() } } }
        }
    }

    private fun infer(
        box: Loaded,
        piece: KokoroSpeechPlan.Utterance,
        speed: Float,
    ): FloatArray {
        val ids = LongArray(piece.inputIds.size) { piece.inputIds[it].toLong() }
        val styleAt = piece.styleRow * KokoroVoiceStyle.STYLE_WIDTH
        OnnxTensor.createTensor(box.env, LongBuffer.wrap(ids), longArrayOf(1, ids.size.toLong())).use { idsTensor ->
            OnnxTensor
                .createTensor(
                    box.env,
                    // A copy of the row: a buffer wrapped at an offset is not read from that offset by every runtime version.
                    FloatBuffer.wrap(box.styles.copyOfRange(styleAt, styleAt + KokoroVoiceStyle.STYLE_WIDTH)),
                    longArrayOf(1, KokoroVoiceStyle.STYLE_WIDTH.toLong()),
                ).use { styleTensor ->
                    OnnxTensor.createTensor(box.env, FloatBuffer.wrap(floatArrayOf(speed)), longArrayOf(1)).use { speedTensor ->
                        box.session.run(mapOf("input_ids" to idsTensor, "style" to styleTensor, "speed" to speedTensor)).use { outputs ->
                            val audio = (outputs[0] as OnnxTensor).floatBuffer
                            return FloatArray(audio.remaining()).also { audio.get(it) }
                        }
                    }
                }
        }
    }

    private fun readFloats(bytes: ByteArray): FloatArray {
        val floats = FloatArray(bytes.size / 4)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(floats)
        return floats
    }

    /** `[UInt32 LE size][raw DEFLATE]`, the Mac's dictionary file, to its UTF-8 bytes. */
    private fun inflate(file: ByteArray): ByteArray {
        check(KokoroDictionary.hasPayload(file)) { "dictionary file is too short" }
        val out = ByteArray(KokoroDictionary.inflatedSize(file))
        val inflater = Inflater(true)
        try {
            inflater.setInput(file, KokoroDictionary.HEADER_BYTES, file.size - KokoroDictionary.HEADER_BYTES)
            var written = 0
            while (written < out.size && !inflater.finished()) {
                val n = inflater.inflate(out, written, out.size - written)
                check(n > 0 || !inflater.needsInput()) { "inflate stalled at $written of ${out.size}" }
                written += n
            }
            check(written == out.size) { "inflated $written bytes, header said ${out.size}" }
        } finally {
            inflater.end()
        }
        return out
    }

    private companion object {
        const val DICTIONARY_ASSET = "kokoro/g2p-en-gb.deflate"

        /** The phone's big cores. Not tuned: a first choice. */
        const val THREADS = 4
    }
}
