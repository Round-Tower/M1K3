package app.m1k3.ai.assistant.ear

import app.m1k3.ai.assistant.utils.Logger
import app.m1k3.ai.domain.ear.EarTranscript
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream

private val logger = Logger.withTag("Ear")

/** One live listen: sound in, events out (EarTranscript.hear). */
interface LiveListen {
    suspend fun push(samples: ShortArray): String

    suspend fun finish(): String
}

/** M1K3's ears, as the recorder and the microphone use them. */
interface Hearing {
    /** What is said in a whole piece of 16 kHz sound; empty when nothing is. */
    suspend fun whole(
        samples: ShortArray,
        language: String,
    ): EarTranscript.Heard

    suspend fun <T> live(
        language: String,
        listen: suspend (LiveListen) -> T,
    ): T
}

/**
 * tinyasr, held open while it is used and let go [idleMs] after (about 80 MB, and about a second, with the unpacking, to open on a
 * Pixel 9a). Everything native runs on one thread of its own, because opening pins that thread to the fastest cores.
 *
 * The files are kept gzipped, as they were served and hashed. They are unpacked into [scratch] to be read and deleted
 * at once, so the phone holds one copy.
 *
 * Signed: Kev + claude-opus-5-6, 2026-12-31
 * Prior: none (new file).
 * Confidence: 0.75. The life of the models is tested against a fake; EarOnDeviceTest ran
 * it on Kev's Pixel 9a with the real files.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (pre-push review) — a recording's pieces wait while somebody is speaking, which
 * had pushed a live listen behind; unpacked files a crash left are cleared. Kev spoke to it on his Pixel: "worked very well
 * over music and chat". Confidence 0.85.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (asking recordings) — what is heard comes with each word's time.
 */
class Ear(
    /** The recogniser's file and the speech-or-quiet file, gzipped; null when they are not on the phone. */
    private val files: () -> Pair<File, File>?,
    private val scratch: File,
    private val native: () -> EarNative = { EarBridge },
    private val idleMs: Long = 60_000,
    private val thread: CoroutineDispatcher = Executors.newSingleThreadExecutor { Thread(it, "m1k3-ear") }.asCoroutineDispatcher(),
) : Hearing {
    private val scope = CoroutineScope(SupervisorJob() + thread)
    private val lives = MutableStateFlow(0)
    private val _trouble = MutableStateFlow(false)

    /** Whether a live listen has failed or fallen behind since the app started: the phone's own recogniser listens then. */
    val trouble: StateFlow<Boolean> = _trouble.asStateFlow()

    // Touched on the ear's thread only.
    private var models = 0L
    private var users = 0
    private var resting: Job? = null
    private var leaving = false

    /** A live listen failed, or this phone is too slow for one. */
    fun gaveTrouble() {
        logger.w { "ears: trouble with a live listen; the phone's recogniser is used until the app is opened again" }
        _trouble.value = true
    }

    override suspend fun whole(
        samples: ShortArray,
        language: String,
    ): EarTranscript.Heard {
        // Somebody speaking comes first: a piece of a recording holds the thread most of a second, and a live listen that
        // waits for several falls behind. It goes in the gaps instead.
        lives.first { it == 0 }
        return using { native().whole(it, language, samples).decodeToString().let(EarTranscript::whole) }
    }

    override suspend fun <T> live(
        language: String,
        listen: suspend (LiveListen) -> T,
    ): T {
        // Kept in a variable, not returned: a listen cancelled while it opens would otherwise lose the handle, for good.
        var session = 0L
        var held = false
        lives.update { it + 1 }
        try {
            withContext(thread) {
                val models = hold()
                held = true
                session = native().begin(models, language)
            }
            check(session != 0L) { "the ears would not listen" }
            return listen(
                object : LiveListen {
                    override suspend fun push(samples: ShortArray) = withContext(thread) { native().push(session, samples, samples.size)?.decodeToString().orEmpty() }

                    override suspend fun finish() = withContext(thread) { native().finish(session)?.decodeToString().orEmpty() }
                },
            )
        } finally {
            withContext(NonCancellable + thread) {
                lives.update { it - 1 }
                if (session != 0L) native().end(session)
                if (held) letGo()
            }
        }
    }

    /** The files are going: close them now, or when the last listen ends. */
    fun release() {
        scope.launch {
            _trouble.value = false
            leaving = true
            if (users == 0) close()
        }
    }

    private suspend fun <T> using(work: (Long) -> T): T =
        withContext(thread) {
            val held = hold()
            try {
                work(held)
            } finally {
                letGo()
            }
        }

    private fun hold(): Long {
        resting?.cancel()
        if (models == 0L) {
            try {
                models = open()
            } catch (e: Throwable) {
                // Throwable: a library that will not load is an Error, and must not end the app.
                logger.w { "ears: would not open: ${e::class.simpleName}: ${e.message}" }
                // Files taken away while they were being read are not a fault in the ears.
                if (files() != null) _trouble.value = true
                throw IllegalStateException("the ears would not open", e)
            }
        }
        users++
        return models
    }

    private fun letGo() {
        users--
        if (users > 0) return
        resting?.cancel()
        if (leaving) return close()
        resting =
            scope.launch {
                delay(idleMs)
                if (users == 0) close()
            }
    }

    private fun close() {
        leaving = false
        if (models == 0L) return
        native().close(models)
        models = 0L
        logger.d { "ears: closed" }
    }

    private fun open(): Long {
        val (recogniser, speechOrQuiet) = checkNotNull(files()) { "the files are not on this phone" }
        // What an opening the app died in the middle of left behind: nothing else clears this folder.
        scratch.deleteRecursively()
        scratch.mkdirs()
        val asr = File(scratch, "recogniser.tzf")
        val vad = File(scratch, "speech-or-quiet.onnx")
        try {
            unpack(recogniser, asr)
            unpack(speechOrQuiet, vad)
            return native().open(asr.absolutePath, vad.absolutePath).also {
                check(it != 0L) { "the files would not load" }
                logger.i { "ears: open" }
            }
        } finally {
            asr.delete()
            vad.delete()
        }
    }

    private fun unpack(
        from: File,
        to: File,
    ) = GZIPInputStream(from.inputStream().buffered()).use { packed -> to.outputStream().use { packed.copyTo(it, 1 shl 16) } }
}
