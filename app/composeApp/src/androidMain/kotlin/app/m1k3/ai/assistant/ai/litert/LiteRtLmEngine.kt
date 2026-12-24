package app.m1k3.ai.assistant.ai.litert

import app.m1k3.ai.assistant.ai.BaseLlmEngine
import app.m1k3.ai.assistant.ai.GenerationResult
import app.m1k3.ai.assistant.ai.LookStopped
import app.m1k3.ai.assistant.ai.MediaCapable
import app.m1k3.ai.assistant.ai.NoModelAvailableException
import app.m1k3.ai.assistant.ai.NothingSaid
import app.m1k3.ai.domain.ai.GemmaPromptSplit
import app.m1k3.ai.domain.ai.GenerationConfig
import app.m1k3.ai.domain.ai.InferenceTuning
import app.m1k3.ai.domain.ai.LlmModel
import app.m1k3.ai.domain.ai.MediaAnswer
import app.m1k3.ai.domain.ai.MediaKind
import app.m1k3.ai.domain.ai.PromptMeter
import app.m1k3.ai.domain.ai.ThinkingPolicy
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

private val logger = Logger.withTag("LiteRtLmEngine")

/**
 * A second way to run a brain: Google's LiteRT-LM reading a `.litertlm` file,
 * beside [app.m1k3.ai.assistant.ai.LlamaCppEngine] reading GGUF
 * (docs/adr/0008-litert-lm-second-engine.md). It runs only for
 * [LlmModel.Gemma4_E2B_LiteRt], which Big's engine menu picks in every build
 * since 2026-12-10 and no brain picker offers.
 *
 * It is not [app.m1k3.ai.assistant.ai.NativeChatCapable]: tool turns take the
 * prompt-engineered path, as they do for Gemini Nano. The one rendered prompt
 * is taken apart by [GemmaPromptSplit] so the persona reaches the model once,
 * through LiteRT-LM's own template.
 *
 * The backend is fixed when the engine is built and there is NO fallback: a
 * GPU load that fails is a failure. A quiet switch to the CPU would put CPU
 * numbers under a GPU label.
 *
 * Everything that touches the library is behind [LiteRtRuntime], so this
 * class is tested with a fake.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.6. The logic is
 * tested; the library calls behind the seam are checked only by running them
 * on a phone. Prior: none (new file).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-04 (later) — first run on the
 * Pixel 9a: the model loaded on CPU in 6.8 s, then every turn threw, because
 * the chat's "engine decides" token cap is 0 and LiteRT-LM refuses 0. The cap
 * and the context size now come from [InferenceTuning], the same numbers
 * llama.cpp runs under. Confidence 0.6.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — from the gap audit (Kev: LiteRT must be "well
 * supported"). It sleeps now ([sleep]: the idle window and a short-of-memory phone get its 2.6 GB
 * back, and the next turn loads it again), answers run one at a time ([generationMutex]), and a
 * [release] during an answer stops the answer but closes the model only when the answer has
 * ended: the runtime closes a conversation at the end of an answer, and an engine closed under
 * it is a native use-after-close. Confidence 0.65: the rules are tested against a fake; a sleep
 * and a wake have not been watched on a phone.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 (later) — the pre-push review found the handoff had
 * holes: a release landing just as an answer ended, or while a sleep held the answer lock, left
 * the model unclosed (2.6 GB until the process died); a sleep and a release could both close one
 * model; a load could be overtaken between its check and its assignment. Who owns the loaded
 * model now changes only under [state], so exactly one of sleep, release and an ending answer
 * closes it. Confidence 0.7: each rule has a test; the interleavings themselves are argued, not
 * reproduced.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 (after the first push) — two gaps the PR carried by
 * name, closed: a file that is not the pinned size is refused before the runtime is asked to
 * load it ([wholeFile]), and a stop pressed while a slept brain wakes is kept ([stopAsked]) so
 * it wakes and says nothing. Confidence 0.75: both tested, seen red first; neither on a phone.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 (evening; Kev: "let's do lookthrough on LiteRT") — it
 * looks and listens ([describeMedia], MediaCapable) when it is built with `media`: the file is
 * its own projector. A look takes the answer lock and the same claim on the loaded model as an
 * answer, so sleep, release and a look cannot close one model twice. Confidence 0.6: tested
 * against a fake (four cases); one picture described on an emulator's CPU.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-09 — the encoders wait for the first look. Measured on
 * Kev's Pixel 9a that day (look.py, GPU, two runs): with them loaded the first text answer after
 * a load began at 2.1–2.3 s against 0.7 s, and the app held 500–635 MB more; the app loaded them
 * for every chat. Now the model loads for text alone; a look frees it and loads it again with
 * the encoders ([awake]), which then stay until the brain sleeps or is released. Never two
 * models in memory at once. The cost moves to the first look, which pays one more load (about
 * 3 s on that GPU). Confidence 0.65: the rules are tested against a fake; the first look's real
 * cost on the phone is not measured yet, nor whether text answers stay slower once the encoders
 * are in.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-09 (pre-push review) — the swap happens inside [load],
 * under the load lock, so nothing else can load while the text-only model is being freed (the
 * first draft freed it outside the lock: an `initialize` from elsewhere could load a text-only
 * model in the gap and the look would then run on it). A release that has already landed is
 * seen before the runtime is asked to load, not after: no 2.6 GB load only to throw it away. A
 * look is handed a model only if it has its encoders. Confidence 0.7.
 * Review: Kev + claude-opus-5.5, 2026-12-15 — it is a [app.m1k3.ai.domain.ai.PromptMeter]: the runtime's
 * own count of the last prompt and the window it was loaded with, for the turn's log line. Two
 * numbers it already had. Confidence unchanged.
 */
class LiteRtLmEngine(
    private val model: LlmModel,
    private val modelsDir: File,
    private val cacheDir: File,
    /** The same device-and-model tuning llama.cpp gets: its context size and reply cap, so the two compare. */
    private val tuning: InferenceTuning,
    private val runtime: LiteRtRuntime = GoogleLiteRtRuntime,
    private val backend: LiteRtBackend = LiteRtBackendOverride.preferred ?: LiteRtBackend.CPU,
    private val overrideModelPath: String? = null,
    /** Where loads and answers run. A test passes its own, to step through an interleaving. */
    private val io: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
    /**
     * Whether a file of this many bytes can be the model's whole file. The model's own rule: the
     * pinned size exactly, so a file cut short is refused here and never handed to the runtime.
     */
    private val wholeFile: (Long) -> Boolean = model::isWholeFile,
    /**
     * Whether it may look and listen ([describeMedia]). The LiteRT file carries the picture and
     * sound encoders itself, so there is no projector to fetch.
     */
    private val media: Boolean = false,
    /**
     * Load the encoders with the model, not at the first look. They cost memory and, on a GPU, a
     * slower first answer, so the app leaves this off; the look probe sets it to weigh them.
     * Means nothing without [media].
     */
    private val encodersAtLoad: Boolean = false,
) : BaseLlmEngine,
    MediaCapable,
    PromptMeter {
    private val loadMutex = Mutex()

    /** One answer at a time. [sleep] takes it first, then [loadMutex]: the order a waking turn takes them. */
    private val generationMutex = Mutex()

    /**
     * Guards who owns the loaded model: [loaded], [encodersIn], [asleep], [inUse],
     * [closeWhenAnswered] and [releases] change only inside it. None of those steps suspends, so a
     * plain lock does.
     */
    private val state = Any()

    @Volatile
    private var loaded: LiteRtLoadedModel? = null

    /** Whether [loaded] has its encoders. Written with [loaded], inside [state]. */
    private var encodersIn = false

    /** Set by [sleep], cleared by [release] and by a wake: only a brain that slept loads itself again. */
    @Volatile
    private var asleep = false

    /**
     * The model an answer is using right now. A [release] of THAT model leaves the closing to the
     * answer; a release of any other (one loaded after an earlier release, the answer still
     * running) closes it at once, so a handoff can never be written over.
     */
    private var inUse: LiteRtLoadedModel? = null

    /** The model a [release] handed to the answer in flight, to close as it ends: only ever [inUse]. */
    private var closeWhenAnswered: LiteRtLoadedModel? = null

    /** Counts [release] calls, so a load that was overtaken by one can tell. */
    private var releases = 0

    /** How long the last load took, for the turn log and the eval's report. */
    @Volatile
    var lastLoadMs: Long? = null
        private set

    /** How many loads have ended with a model kept: the look probe tells a first look's second load by it. */
    @Volatile
    var loads = 0
        private set

    /** Set by a stop, cleared as each answer begins: how a stop pressed during a wake is kept. */
    @Volatile
    private var stopAsked = false

    /** What the runtime measured on the last answer, if it measures. */
    @Volatile
    var lastBenchmark: LiteRtBenchmark? = null
        private set

    override val lastPromptTokens: Int? get() = lastBenchmark?.prefillTokens

    override val windowTokens: Int get() = tuning.nCtx

    /** Each answer is a conversation of its own ([LiteRtLoadedModel.answer]), so there is no prompt here to lose. */
    override val keepsPromptPrefix: Boolean get() = false

    override suspend fun initialize(): Result<Unit> = load(encoders = media && encodersAtLoad)

    /**
     * Loads the model, with its encoders or for text alone. A model already loaded stands, unless
     * [encoders] are wanted and it has none: then it is freed here, under the load lock, and
     * loaded again with them, so the two are never in memory together and nothing else can load
     * in between. [since] is the [releases] count the caller read when it decided to load: a
     * release after that wins, whenever it landed.
     */
    private suspend fun load(
        encoders: Boolean,
        since: Int? = null,
    ): Result<Unit> =
        withContext(io) {
            loadMutex.withLock {
                val standing = synchronized(state) { loaded?.let { it to encodersIn } }
                if (standing != null && (!encoders || standing.second)) return@withLock Result.success(Unit)
                val file = overrideModelPath?.let(::File)?.takeIf { it.exists() } ?: File(modelsDir, model.filename)
                if (!file.exists() || !wholeFile(file.length())) {
                    return@withLock Result.failure(NoModelAvailableException(model = model, cause = null))
                }
                try {
                    val started = System.currentTimeMillis()
                    val releasesBefore = since ?: synchronized(state) { releases }
                    // A text-only model in the way of a look: taken as a sleep takes it (a release
                    // cannot take the same one; a failed load below leaves the next turn to wake it
                    // for text). Never one an answer is using: only a look asks for this, and a look
                    // holds the answer lock.
                    val textOnly =
                        synchronized(state) {
                            loaded?.takeIf { encoders && !encodersIn && it !== inUse }?.also {
                                loaded = null
                                asleep = true
                            }
                        }
                    if (textOnly != null) {
                        logger.i { "loading again with the encoders, for a look" }
                        close(textOnly)
                    } else if (synchronized(state) { loaded } != null) {
                        return@withLock Result.success(Unit)
                    }
                    // Released since the caller decided to load: nobody holds this engine, so do
                    // not ask the runtime for 2.6 GB only to hand it straight back.
                    if (synchronized(state) { releases } != releasesBefore) {
                        return@withLock Result.failure(IllegalStateException("released while loading"))
                    }
                    val fresh = runtime.load(file.absolutePath, backend, cacheDir.absolutePath, tuning.nCtx, encoders)
                    val kept =
                        synchronized(state) {
                            (releases == releasesBefore).also {
                                if (it) {
                                    loaded = fresh
                                    encodersIn = encoders
                                    asleep = false
                                }
                            }
                        }
                    if (!kept) {
                        // Released while it was loading (a brain switch, most likely): nobody holds
                        // this engine any more, so a model left in it would never be freed.
                        close(fresh)
                        return@withLock Result.failure(IllegalStateException("released while loading"))
                    }
                    lastLoadMs = System.currentTimeMillis() - started
                    loads += 1
                    logger.i { "loaded ${model.id} on $backend in $lastLoadMs ms" + if (encoders) ", with the encoders" else "" }
                    Result.success(Unit)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    logger.e(e) { "load failed on $backend" }
                    Result.failure(e)
                }
            }
        }

    override suspend fun generate(
        prompt: String,
        config: GenerationConfig,
    ): Result<GenerationResult> {
        val text = StringBuilder()
        val started = System.currentTimeMillis()
        return generateStreaming(prompt, config) { text.append(it) }.map {
            val elapsed = System.currentTimeMillis() - started
            val tokens = lastBenchmark?.decodeTokens?.takeIf { it > 0 } ?: (text.length / CHARS_PER_TOKEN)
            GenerationResult(
                text = text.toString(),
                tokensGenerated = tokens,
                inferenceTimeMs = elapsed,
                tokensPerSecond = if (elapsed > 0) tokens * 1000f / elapsed else 0f,
            )
        }
    }

    override suspend fun generateStreaming(
        prompt: String,
        config: GenerationConfig,
        onToken: (String) -> Unit,
    ): Result<Unit> {
        val request = LiteRtRequest.from(prompt, config, defaultMaxTokens = getOptimalMaxTokens(), thinking = ThinkingPolicy.enabled(this.model))
        if (request.split.message.isBlank()) {
            return Result.failure(IllegalArgumentException("the prompt has no user turn to answer"))
        }
        return withContext(io) {
            generationMutex.withLock {
                stopAsked = false
                // Nothing measured yet this turn: a turn that says nothing must not report the last one's pace.
                lastBenchmark = null
                val model = awake()?.takeIf(::claim) ?: return@withLock Result.failure(notAwake())
                try {
                    // A stop that arrived during the wake had no model to cancel: honour it here.
                    if (stopAsked) return@withLock Result.success(Unit)
                    lastBenchmark = model.answer(request, onToken)
                    lastBenchmark?.let { logger.i { "$backend $it" } }
                    Result.success(Unit)
                } catch (e: CancellationException) {
                    model.cancel()
                    throw e
                } catch (e: Throwable) {
                    logger.e(e) { "answer failed" }
                    Result.failure(e)
                } finally {
                    // A release that arrived mid-answer left the closing to us.
                    synchronized(state) {
                        inUse = null
                        closeWhenAnswered.also { closeWhenAnswered = null }
                    }?.let(::close)
                }
            }
        }
    }

    /** Looks and listens when it was built to ([media]): the file is its own projector. */
    override fun projectorReady(): Boolean = media

    override suspend fun describeMedia(
        media: ByteArray,
        prompt: String,
        maxTokens: Int,
        onToken: (String) -> Unit,
    ): Result<MediaAnswer.Said> {
        if (!projectorReady()) return Result.failure(UnsupportedOperationException("${model.displayName} reads text only here."))
        val kind = LiteRtMediaKinds.of(media) ?: return Result.failure(IllegalArgumentException("Not a picture or a sound M1K3 can take in."))
        return withContext(io) {
            generationMutex.withLock {
                stopAsked = false
                lastBenchmark = null
                val model = awake(looking = true)?.takeIf(::claim) ?: return@withLock Result.failure(notAwake())
                try {
                    // A stop that arrived during the wake had no model to cancel: honour it here.
                    if (stopAsked) return@withLock Result.failure(LookStopped())
                    val said = StringBuilder()
                    lastBenchmark =
                        model.describe(media, kind, prompt, maxTokens) {
                            said.append(it)
                            onToken(it)
                        }
                    lastBenchmark?.let { logger.i { "$backend look $it" } }
                    val text = said.toString().trim()
                    when {
                        text.isNotEmpty() -> Result.success(MediaAnswer.Said(text, kind))
                        // Stopped before a word: the person's own doing, not something that went wrong.
                        stopAsked -> Result.failure(LookStopped())
                        // Review 2026-12-09: a type of its own, so the recorder can read it as "no speech here".
                        else -> Result.failure(NothingSaid())
                    }
                } catch (e: CancellationException) {
                    model.cancel()
                    throw e
                } catch (e: Throwable) {
                    logger.e(e) { "describeMedia failed" }
                    Result.failure(e)
                } finally {
                    synchronized(state) {
                        inUse = null
                        closeWhenAnswered.also { closeWhenAnswered = null }
                    }?.let(::close)
                }
            }
        }
    }

    /** Marks [model] as in use by an answer, unless a [release] took it since [awake] read it. */
    private fun claim(model: LiteRtLoadedModel): Boolean =
        synchronized(state) {
            (loaded === model).also { if (it) inUse = model }
        }

    /**
     * Inside [generationMutex]: the loaded model, or one woken from [sleep] now; null when there
     * is none. A look ([looking]) needs the encoders: a model loaded for text alone is freed
     * first and loaded again with them, as a sleep and a wake would, so the two are never in
     * memory together. Once in, the encoders stay until the brain sleeps or is released.
     */
    private suspend fun awake(looking: Boolean = false): LiteRtLoadedModel? {
        var since = 0
        synchronized(state) {
            val model = loaded
            if (model != null && (!looking || encodersIn)) return model
            if (model == null) {
                if (!asleep) return null
                logger.i { "waking from sleep" }
            }
            since = releases
        }
        // A wake that fails leaves [asleep] set: the turn fails in plain words and the next one tries again.
        load(encoders = looking || (media && encodersAtLoad), since = since)
        // A look is handed a model only if it has its encoders: the runtime cannot look without them.
        return synchronized(state) { loaded?.takeIf { !looking || encodersIn } }
    }

    /** Why a turn could not run. A brain that slept and could not come back says so in plain words. */
    private fun notAwake(): Throwable =
        if (asleep) {
            RuntimeException("M1K3's brain couldn't load again. The phone may be short of memory: try again in a moment.")
        } else {
            IllegalStateException("LiteRT-LM engine is not loaded")
        }

    /**
     * Frees the model once no answer is in flight; the next answer loads it again. The same
     * contract as llama.cpp's, so M1K3 Home's idle window treats both engines alike.
     */
    override suspend fun sleep(): Boolean =
        withContext(io) {
            generationMutex.withLock {
                loadMutex.withLock {
                    // Taking it and marking the sleep are one step: a release cannot take the same model.
                    val model =
                        synchronized(state) {
                            loaded?.also {
                                loaded = null
                                asleep = true
                            }
                        } ?: return@withLock false
                    close(model)
                    logger.i { "asleep: model freed until the next turn" }
                    true
                }
            }
        }

    override fun stopGeneration() {
        stopAsked = true
        loaded?.cancel()
    }

    override fun getOptimalMaxTokens(): Int = tuning.maxTokens

    override val isLoaded: Boolean get() = loaded != null

    override fun release() {
        var stop: LiteRtLoadedModel? = null
        val closeNow =
            synchronized(state) {
                asleep = false
                releases += 1
                val model = loaded ?: return@synchronized null
                loaded = null
                if (model === inUse) {
                    // Stop what is being said; the answer closes the model as it ends.
                    closeWhenAnswered = model
                    stop = model
                    null
                } else {
                    model
                }
            }
        stop?.cancel()
        closeNow?.let(::close)
    }

    private fun close(model: LiteRtLoadedModel) {
        runCatching { model.close() }.onFailure { logger.w(it) { "close threw" } }
    }

    private companion object {
        const val CHARS_PER_TOKEN = 4
    }
}

/** Where LiteRT-LM runs the model. */
enum class LiteRtBackend { CPU, GPU }

/**
 * The backend the next [LiteRtLmEngine] is built on. Set by the eval harness
 * before the engine exists (the same pattern as `CpuVariantOverride`); null
 * means CPU.
 */
object LiteRtBackendOverride {
    @Volatile
    var preferred: LiteRtBackend? = null

    fun parse(value: String?): LiteRtBackend? = LiteRtBackend.entries.firstOrNull { it.name.equals(value?.trim(), ignoreCase = true) }
}

/** One answer's worth of work for the runtime. */
data class LiteRtRequest(
    val split: GemmaPromptSplit.Split,
    val temperature: Float,
    val topP: Float,
    val topK: Int,
    val repetitionPenalty: Float?,
    val maxOutputTokens: Int,
    val thinking: Boolean,
) {
    companion object {
        fun from(
            prompt: String,
            config: GenerationConfig,
            defaultMaxTokens: Int,
            thinking: Boolean,
        ) = LiteRtRequest(
            split = GemmaPromptSplit.split(prompt),
            temperature = config.temperature ?: 1.0f,
            topP = config.topP ?: 0.95f,
            topK = config.topK ?: 64,
            repetitionPenalty = config.repetitionPenalty,
            // 0 is the chat's "engine decides" (GenerationConfigBuilder); LiteRT-LM throws on it.
            maxOutputTokens = config.maxTokens?.takeIf { it > 0 } ?: defaultMaxTokens,
            // The turn's own word first (a spoken turn says false), else the brain's policy (2026-12-17).
            thinking = config.thinking ?: thinking,
        )
    }
}

/** What LiteRT-LM measured on an answer, in its own token counts. */
data class LiteRtBenchmark(
    val timeToFirstTokenSeconds: Double,
    val prefillTokens: Int,
    val decodeTokens: Int,
    val prefillTokensPerSecond: Double,
    val decodeTokensPerSecond: Double,
)

/** The library, as much of it as the engine needs. */
interface LiteRtRuntime {
    /** Loads a model. Throws when the file or the backend will not load. */
    fun load(
        modelPath: String,
        backend: LiteRtBackend,
        cacheDir: String,
        maxContextTokens: Int,
        /** Also load the picture and sound encoders, for [LiteRtLoadedModel.describe]. */
        media: Boolean = false,
    ): LiteRtLoadedModel
}

interface LiteRtLoadedModel : AutoCloseable {
    /** Streams the answer through [onText] and returns when it is whole. */
    suspend fun answer(
        request: LiteRtRequest,
        onText: (String) -> Unit,
    ): LiteRtBenchmark?

    /** Answers [prompt] about one picture or sound, as a turn that stands alone. A model loaded without its encoders cannot, and says so. */
    suspend fun describe(
        media: ByteArray,
        kind: MediaKind,
        prompt: String,
        maxTokens: Int,
        onText: (String) -> Unit,
    ): LiteRtBenchmark? = throw UnsupportedOperationException("this runtime reads text only")

    /** Stops an answer in flight; what has streamed so far stands. */
    fun cancel()
}

/** A picture or a sound, told by the file's first bytes; null for anything else. */
object LiteRtMediaKinds {
    fun of(media: ByteArray): MediaKind? {
        fun starts(vararg bytes: Int) = media.size >= bytes.size && bytes.indices.all { media[it] == bytes[it].toByte() }
        return when {
            starts(0xFF, 0xD8, 0xFF) -> MediaKind.IMAGE // JPEG
            starts(0x89, 0x50, 0x4E, 0x47) -> MediaKind.IMAGE // PNG
            // RIFF is a wrapper: WebP and AVI start with it too. Only its WAVE form is a sound.
            starts(0x52, 0x49, 0x46, 0x46) ->
                if (media.size >= 12 && String(media, 8, 4, Charsets.US_ASCII) == "WAVE") MediaKind.AUDIO else null
            starts(0x49, 0x44, 0x33) -> MediaKind.AUDIO // ID3 (MP3)
            starts(0x66, 0x4C, 0x61, 0x43) -> MediaKind.AUDIO // fLaC
            else -> null
        }
    }
}
