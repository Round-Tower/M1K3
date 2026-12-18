package app.m1k3.ai.assistant.eval

import app.m1k3.ai.assistant.ai.litert.LiteRtBackend
import app.m1k3.ai.assistant.ai.litert.LiteRtBackendOverride
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.util.Log
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import app.m1k3.ai.assistant.MainActivity
import app.m1k3.ai.assistant.ai.litert.LiteRtLmEngine
import app.m1k3.ai.assistant.chat.ChatScreenViewModel
import app.m1k3.ai.assistant.embedding.EmbeddingEngine
import app.m1k3.ai.assistant.memory.SqlMemoryBook
import app.m1k3.ai.assistant.passages.NotesSearchStore
import app.m1k3.ai.assistant.utils.DevBuild
import app.m1k3.ai.domain.ai.CpuVariantOverride
import app.m1k3.ai.domain.ai.GenerationConfig
import app.m1k3.ai.domain.ai.InferenceTuning
import app.m1k3.ai.domain.ai.LlmModel
import app.m1k3.ai.domain.ai.NativeDiagnostics
import app.m1k3.ai.domain.ai.ThinkingPolicy
import app.m1k3.ai.domain.chat.AnswerStyle
import app.m1k3.ai.domain.download.NotesSearchState
import app.m1k3.ai.domain.embedding.EmbeddingTaskType
import app.m1k3.ai.domain.platform.DeviceTier
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.android.ext.android.getKoin
import org.koin.androidx.viewmodel.ext.android.getViewModel
import org.koin.core.parameter.parametersOf
import kotlin.time.Clock

/**
 * EvalHarness — the `tools/eval/android` launch contract's Activity-side glue.
 *
 * ```
 * adb shell am start -n app.m1k3/.ai.assistant.MainActivity \
 *   --es m1k3.eval.fixtures <device-path> --es m1k3.eval.out <device-path> \
 *   [--es m1k3.eval.model qwen35_0b8|qwen35_2b|gemma4_e2b|gemma4_e2b_litert_cpu|gemma4_e2b_litert_gpu] \
 *   [--ez m1k3.eval.thinking true|false] \
 *   [--es m1k3.eval.cpu_variant libggml-cpu-android_<variant>.so]
 * ```
 *
 * An ordinary launch (no `m1k3.eval.*` extras) is a strict no-op —
 * [installFromIntent] returns false and [MainActivity] composes the normal
 * app exactly as before.
 *
 * ⚠️ Gated on [ApplicationInfo.FLAG_DEBUGGABLE], NOT this repo's
 * `app.m1k3.ai.assistant.utils.BuildConfig.DEBUG` — that's a same-named
 * placeholder object hardcoded `= true` (no `generate*BuildConfig` Gradle
 * task exists in this module, so there is no real per-build-type
 * BuildConfig). Gating on it here would have made the eval harness live in
 * every build, debug or release. FLAG_DEBUGGABLE reflects the actual AGP
 * `debuggable` build-type flag and can't silently ship active.
 *
 * Deliberately skips the normal `setContent { MaApp() }` when an eval run is
 * detected: driving a SECOND [ChatScreenViewModel] (this harness's own, under
 * a dedicated `EVAL_PROJECT_ID`) while the normal "default" one also boots
 * would load two models into memory at once. See
 * [EvalRunner] for why this is a real [ChatScreenViewModel] built through
 * Koin's own `viewModel { }` registration (`PlatformModule.android.kt`) —
 * same engine, tools, and prompt builder singletons production uses — rather
 * than a bare `engine.generate()` call.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 (Kev: LiteRT must be "well supported, testable") —
 * three changes. (1) A developer's build that is not debuggable (the R8 `optimized` one, which is
 * what a carried phone runs) may run an eval, but only from the app's own outside eval folder
 * ([EvalAccess]); a launch from anywhere else is an ordinary launch. A store release still never
 * runs one. (2) Every model key is named through [EvalAudition], so a run no longer saves its
 * tier as the phone's brain (a Mini run used to leave the phone on Mini). (3) The skip list was
 * never read off the intent, so a resumed cell re-ran the fixture that hung it; it is read now.
 * Confidence 0.7: the rule is unit-tested; the folder's permissions were read off a Pixel 9a on
 * Android 17 and not on any other phone.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — the pre-push security read, folded. On a build that
 * is not debuggable: the fixtures file must already be in the folder and the phone on Android 11
 * or later ([EvalAccess]); the embed probe does not run; a launch naming half a run, or a model
 * key the app does not know, is refused, not a crash. On every build: all of a run's overrides
 * are put back when it ends, however it ends (thinking and the CPU variant used to outlive it); a
 * result is opened to other users only
 * inside the eval folder; and a run reads nothing of the person's own ([EvalAudition.personal]:
 * no saved name, no saved passages). Not done, and Kev's to weigh: the tools still run unasked
 * during a run, as they do in the chat. Confidence 0.7.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 (from the bot review of #958) — the fixtures file is
 * deleted once it has been read. `MainActivity` is exported, so while a fixtures file sat in the
 * folder any app on the phone could start a run (a nuisance and a battery cost: it could neither
 * supply questions nor read answers). The door is now open only between the driver's push and
 * the app's read. Confidence 0.7: seen on the emulator's optimized build, not on a phone.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 (afternoon) — two notes above are out of date. The
 * deletion has now been seen on the Pixel 9a (the file was gone while the first arm was still
 * answering). And "the tools still run unasked during a run" was worse than it read: the
 * flashlight question switched the torch on for real. A run now rehearses a tool that changes
 * the phone (EvalRehearsal, wrapped in ToolRegistryImpl). No code in this file changed.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 (evening; Kev: "Keep the eval, let's do lookthrough
 * on LiteRT") — the look probe ([LookProbeRequest]) passes the same door as a fixtures run: on a
 * build that is not debuggable its picture and its result must both be in the eval folder, the
 * picture must already be there, and it is deleted as soon as it is read. The door is one file
 * wider than it was: a picture left there by adb starts a probe for any app that asks, which can
 * neither supply the picture nor read what was said. The log line carries the numbers and never
 * the words. Confidence 0.7 until the Pixel has run it.
 * Review: Kev + claude-opus-5.5, 2026-12-15 — a run's own answer length (AnswerStyle.override) is
 * put back with the other overrides. Confidence unchanged.
 * Review: Kev + claude-opus-5.5, 2026-12-17 — the documents a run held ([EvalDocuments]) are dropped with the
 * other overrides. Confidence unchanged.
 */
object EvalHarness {
    private const val TAG = "M1K3Eval"

    /** Never "default" — an eval run must not be able to touch a real user's chat history. */
    const val EVAL_PROJECT_ID = "eval"

    private fun isDebuggable(activity: MainActivity): Boolean = (activity.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    /**
     * Whether this launch may run an eval at all ([EvalAccess]). The outside folder is only asked
     * for (which creates it) when the launch names eval files, so an ordinary launch touches nothing.
     */
    private fun allowed(
        activity: MainActivity,
        intent: Intent,
    ): Boolean {
        if (isDebuggable(activity)) return true
        if (!DevBuild.isDev(activity)) return false
        // What the launch reads: a fixtures file, or the look probe's picture, never both. The
        // embed probe reads no file, so on this build it has no gate to pass.
        val files =
            EvalAccess.launchFiles(
                fixtures = intent.getStringExtra(EvalRunRequest.EXTRA_FIXTURES),
                look = intent.getStringExtra(LookProbeRequest.EXTRA_LOOK),
                out = intent.getStringExtra(EvalRunRequest.EXTRA_OUT),
            ) ?: return false
        val ok =
            runCatching {
                EvalAccess.allows(
                    debuggable = false,
                    devBuild = true,
                    paths = files.paths.map { java.io.File(it).canonicalPath },
                    evalDir = activity.getExternalFilesDir(EvalAccess.FOLDER)?.canonicalPath,
                    fixturesOnPhone = java.io.File(files.input).isFile,
                    sdk = android.os.Build.VERSION.SDK_INT,
                )
            }.getOrDefault(false)
        if (!ok) Log.w(TAG, "eval launch refused: its files are not in this app's eval folder")
        return ok
    }

    /** [path] with its links and dots resolved; as given when it cannot be resolved (it then fails where it is used). */
    private fun canonical(path: String): String = runCatching { java.io.File(path).canonicalPath }.getOrDefault(path)

    /** Whether [file] is inside the app's own eval folder: the only place a result is opened to adb's shell. */
    private fun inEvalFolder(
        activity: MainActivity,
        file: java.io.File,
    ): Boolean =
        runCatching {
            val root = activity.getExternalFilesDir(EvalAccess.FOLDER)?.canonicalPath ?: return false
            file.canonicalPath.startsWith(root.trimEnd('/') + "/")
        }.getOrDefault(false)

    /** Every override a run set, put back: the process lives on after a run, and the next chat is the person's. */
    private fun clearOverrides() {
        EvalAudition.model = null
        EvalAudition.running = false
        EvalDocuments.clear()
        LiteRtBackendOverride.preferred = null
        ThinkingPolicy.override = null
        AnswerStyle.override = null
        CpuVariantOverride.preferred = null
    }

    /**
     * @return true when this launch is an eval run. The caller MUST skip its
     * normal content in that case — see the class KDoc.
     */
    fun installFromIntent(
        activity: MainActivity,
        intent: Intent,
    ): Boolean {
        if (!allowed(activity, intent)) return false

        // Embed self-probe — a parallel path to the fixture eval, deliberately
        // NOT routed through EvalRunRequest (no fixtures/model contract to
        // satisfy): loads the embedder and checks a query embeds closer to a
        // matching document than an unrelated one. Verifies the whole native
        // embedding chain (JNI → pooling → decode → cosine) on device.
        if (maybeRunEmbedProbe(activity, intent)) return true
        if (maybeRunEmbedSet(activity, intent)) return true
        if (maybeRunLookProbe(activity, intent)) return true

        // EXTRA_THINKING is sent as a boolean (`--ez`, not `--es` — run.py's
        // choice, matching Android's own am-start convention for flags), so
        // it can't be read via getStringExtra like the others: a String and
        // a Boolean are different typed slots in the Intent's Bundle, and
        // getStringExtra silently returns null for a boolean-typed extra
        // rather than throwing. Read it separately via hasExtra +
        // getBooleanExtra and restring it so EvalRunRequest.fromExtras keeps
        // one uniform String? contract.
        val extras =
            listOf(
                EvalRunRequest.EXTRA_FIXTURES,
                EvalRunRequest.EXTRA_OUT,
                EvalRunRequest.EXTRA_MODEL,
                EvalRunRequest.EXTRA_CPU_VARIANT,
                EvalRunRequest.EXTRA_SKIP,
            ).associateWith { intent.getStringExtra(it) } +
                mapOf(
                    EvalRunRequest.EXTRA_THINKING to
                        if (intent.hasExtra(EvalRunRequest.EXTRA_THINKING)) {
                            intent.getBooleanExtra(EvalRunRequest.EXTRA_THINKING, false).toString()
                        } else {
                            null
                        },
                )

        // A launch that names half a run (a model and no files, say) is refused, not a crash.
        val request =
            try {
                EvalRunRequest.fromExtras(extras) ?: return false
            } catch (e: RuntimeException) {
                // A developer at a debuggable build wants the loud failure; a carried phone must
                // not be crashable by an intent.
                if (isDebuggable(activity)) throw e
                Log.w(TAG, "eval launch refused: ${e.message}")
                return false
            }

        Log.i(TAG, "eval launch: $request")
        try {
            applyOverrides(activity, request)
            activity.setContent { EvalRunningPlaceholder() }
            val viewModel: ChatScreenViewModel = activity.getViewModel { parametersOf(EVAL_PROJECT_ID) }
            activity.lifecycleScope.launch {
                try {
                    runAndWriteResults(activity, viewModel, request)
                } finally {
                    // An audition is for this run only. finish() leaves the process alive, and
                    // the next launch from the home screen must get the brain that was saved.
                    clearOverrides()
                }
            }
        } catch (e: Exception) {
            // An unknown model key, most likely: nothing a run set may outlive it.
            clearOverrides()
            if (isDebuggable(activity)) throw e
            Log.w(TAG, "eval launch refused: ${e.message}")
            return false
        }

        return true
    }

    /**
     * The look probe this launch asks for ([LookProbeRequest]), or null. Its two paths are made
     * canonical here, so the files it reads, deletes and writes are the very ones [allowed]
     * judged, whatever links the given paths ran through (from the bot review of #960).
     */
    private fun lookProbeRequest(intent: Intent): LookProbeRequest? =
        LookProbeRequest.fromExtras(
            look = intent.getStringExtra(LookProbeRequest.EXTRA_LOOK)?.let(::canonical),
            out = intent.getStringExtra(EvalRunRequest.EXTRA_OUT)?.let(::canonical),
            backend = intent.getStringExtra(LookProbeRequest.EXTRA_BACKEND),
            ask = intent.getStringExtra(LookProbeRequest.EXTRA_ASK),
            media = if (intent.hasExtra(LookProbeRequest.EXTRA_MEDIA)) intent.getBooleanExtra(LookProbeRequest.EXTRA_MEDIA, true) else null,
            show = if (intent.hasExtra(LookProbeRequest.EXTRA_SHOW)) intent.getBooleanExtra(LookProbeRequest.EXTRA_SHOW, true) else null,
        )

    /**
     * One picture or sound through Big's LiteRT file, timed and weighed ([LookProbeRequest]). It
     * builds its own engine and touches neither the chat nor anything saved. On the build a
     * person carries it has passed [allowed] like a fixtures run, and like one it deletes the
     * picture as soon as it is read: a file left in the folder would let any app start a probe.
     *
     * Signed: Kev + claude-fable-5.2, 2026-12-07. Prior: none (the spike's inline probe, which
     * ran on debuggable builds only and wrote its JSON by hand). Confidence 0.7: the request and
     * the result are tested; the run has been seen on an emulator's optimized build, on no phone.
     *
     * Review: Kev + claude-fable-5.2, 2026-12-09 — run on Kev's Pixel 9a that day (CPU once, GPU
     * twice). The engine is now built as the app builds it (the encoders wait for the first look;
     * only the weighing cell loads them with the model), and the question is asked twice: the
     * second answer tells a warm-up from a standing cost. Confidence 0.65: not yet run since.
     */
    private fun maybeRunLookProbe(
        activity: MainActivity,
        intent: Intent,
    ): Boolean {
        val request = lookProbeRequest(intent) ?: return false
        val backend = if (request.gpu) LiteRtBackend.GPU else LiteRtBackend.CPU
        val backendName = if (request.gpu) "gpu" else "cpu"

        activity.setContent { EvalRunningPlaceholder() }
        activity.lifecycleScope.launch {
            val model = LlmModel.Gemma4_E2B_LiteRt
            val engine =
                LiteRtLmEngine(
                    model = model,
                    modelsDir = java.io.File(activity.filesDir, "models"),
                    cacheDir = java.io.File(activity.cacheDir, "litertlm").apply { mkdirs() },
                    tuning =
                        InferenceTuning.resolve(
                            DeviceTier.fromRamGB(app.m1k3.ai.assistant.di.deviceRamGb(activity)),
                            model,
                        ),
                    backend = backend,
                    media = request.media,
                    encodersAtLoad = request.encodersAtLoad,
                )
            val result =
                try {
                    val look = java.io.File(request.lookPath)
                    val fits = LookProbeRequest.fitsInMemory(look.length())
                    val bytes = if (fits) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { look.readBytes() } else ByteArray(0)
                    // Read or refused, it goes: a file left in the folder is a probe any app can start.
                    if (inEvalFolder(activity, look)) look.delete()
                    check(fits) { "not a picture or a clip: ${look.length()} bytes" }
                    engine.initialize().getOrThrow()
                    val loadMs = engine.lastLoadMs
                    val pssLoaded = android.os.Debug.getPss()

                    // One ask: when its first word came, how long the whole answer took, what was said.
                    suspend fun ask(): Triple<Long?, Long, String> {
                        val started = System.currentTimeMillis()
                        var firstMs: Long? = null
                        val said = StringBuilder()
                        val onPiece = { piece: String ->
                            if (firstMs == null) firstMs = System.currentTimeMillis() - started
                            said.append(piece)
                            Unit
                        }
                        val answered =
                            if (request.show) {
                                engine.describeMedia(bytes, request.ask, onToken = onPiece)
                            } else {
                                val prompt = "<start_of_turn>user\n${request.ask}<end_of_turn>\n<start_of_turn>model\n"
                                engine.generateStreaming(prompt, GenerationConfig(), onPiece)
                            }
                        // Wrapped: a failure that is itself a cancellation would end this coroutine
                        // without a word, and the driver would wait out its whole timeout.
                        answered.exceptionOrNull()?.let { throw IllegalStateException(it.message ?: it::class.simpleName, it) }
                        return Triple(firstMs, System.currentTimeMillis() - started, said.toString().trim())
                    }
                    val (firstMs, totalMs, said) = ask()
                    // A first look loads the model again, with its encoders: that load is inside its first word.
                    val reloadMs = engine.lastLoadMs.takeIf { engine.loads > 1 }
                    val bench = engine.lastBenchmark?.toString()
                    // Asked again of the model as the first answer left it: a warm-up shows as a
                    // faster second answer, a standing cost does not. If this one fails, the first
                    // answer's numbers still stand and the second's are left out.
                    val again =
                        try {
                            ask()
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            Log.w(TAG, "look probe: the second ask failed", e)
                            null
                        }
                    LookProbeResult(
                        media = request.media,
                        show = request.show,
                        backend = backendName,
                        loadMs = loadMs,
                        reloadMs = reloadMs,
                        firstMs = firstMs,
                        totalMs = totalMs,
                        againFirstMs = again?.first,
                        againTotalMs = again?.second,
                        pssLoadedKb = pssLoaded,
                        pssAfterKb = android.os.Debug.getPss(),
                        bench = bench,
                        said = said,
                    )
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Log.e(TAG, "look probe failed", e)
                    LookProbeResult.failed(request.media, backendName, e, show = request.show)
                } finally {
                    engine.release()
                }
            Log.i(TAG, result.logLine())
            runCatching {
                java.io.File(request.outPath).apply {
                    writeText(result.toJson())
                    if (inEvalFolder(activity, this)) setReadable(true, false)
                }
            }.onFailure { Log.e(TAG, "look probe: failed to write its result", it) }
            activity.finish()
        }
        return true
    }

    /** Extra: `--ez m1k3.eval.embed_probe true` runs the embedding sanity probe. */
    private const val EXTRA_EMBED_PROBE = "m1k3.eval.embed_probe"

    /**
     * Loads the embedder and proves retrieval geometry on device: a query must
     * embed closer to a matching document than to an unrelated one (asymmetric
     * QUERY vs RETRIEVAL prompts, as EmbeddingGemma expects). Writes a one-line
     * JSON to `m1k3.eval.out` (if given) and logs it. Returns true iff it ran.
     */
    private fun maybeRunEmbedProbe(
        activity: MainActivity,
        intent: Intent,
    ): Boolean {
        if (!intent.getBooleanExtra(EXTRA_EMBED_PROBE, false)) return false
        // A debuggable build's only: the probe takes no fixtures, so the eval folder's rule does not cover it.
        if (!isDebuggable(activity)) return false
        val outPath = intent.getStringExtra(EvalRunRequest.EXTRA_OUT)

        activity.setContent { EvalRunningPlaceholder() }
        activity.lifecycleScope.launch {
            val result =
                try {
                    val engine = embedderForEval(activity)
                    Log.i(TAG, "embed-probe: loaded ${engine.modelName}")

                    val query = engine.embed("where does the user live", EmbeddingTaskType.QUERY).getOrThrow()
                    val match =
                        engine
                            .embed(
                                "Kev lives in Ardmore, County Waterford, on the south coast of Ireland.",
                                EmbeddingTaskType.RETRIEVAL,
                            ).getOrThrow()
                    val unrelated =
                        engine
                            .embed(
                                "The mitochondria is the powerhouse of the cell.",
                                EmbeddingTaskType.RETRIEVAL,
                            ).getOrThrow()

                    val cosMatch = engine.cosineSimilarity(query, match)
                    val cosUnrelated = engine.cosineSimilarity(query, unrelated)
                    val pass = cosMatch > cosUnrelated
                    """{"probe":"embed","model":"${engine.modelName}","dim":${query.size},""" +
                        """"cos_match":$cosMatch,"cos_unrelated":$cosUnrelated,"pass":$pass}"""
                } catch (e: Exception) {
                    Log.e(TAG, "embed-probe failed", e)
                    """{"probe":"embed","error":"${e.message?.replace("\"", "'")?.take(300)}"}"""
                }

            Log.i(TAG, "embed-probe result: $result")
            outPath?.let {
                try {
                    java.io.File(it).apply {
                        writeText(result)
                        if (inEvalFolder(activity, this)) setReadable(true, false)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "embed-probe: failed to write $it", e)
                }
            }
            activity.finish()
        }
        return true
    }

    /** Extra: `--es m1k3.eval.embed_set <file>` scores a set of notes and questions ([EmbedSet]). */
    private const val EXTRA_EMBED_SET = "m1k3.eval.embed_set"

    /**
     * The embedder, loaded, for an eval run. Loading never fetches its file (the app fetches it
     * only after the person's yes: NotesSearchStore), so a run on a phone without the file says
     * yes for itself and waits for it. That is in keeping: an eval run is a developer's own
     * request, started over adb, on a debuggable build only.
     *
     * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: Unknown (the file is older and unsigned;
     * this covers this function). Confidence 0.6: seen with the file present; the fetch path not run.
     */
    private suspend fun embedderForEval(activity: MainActivity): EmbeddingEngine {
        val store = activity.getKoin().get<NotesSearchStore>()
        if (store.state.value !is NotesSearchState.Here) {
            Log.i(TAG, "eval: the embedder's file is not here; fetching it for this run")
            store.accept()
            val ended =
                store.state.first {
                    it is NotesSearchState.Here || it is NotesSearchState.Failed
                }
            check(ended is NotesSearchState.Here) { "the embedder's file could not be fetched: $ended" }
        }
        val engine = activity.getKoin().get<EmbeddingEngine>()
        engine.loadModel().getOrThrow()
        return engine
    }

    /**
     * Every question of an [EmbedSet] against every one of its notes, through the phone's embedder.
     * A debuggable build's only, like the embed probe. Returns true iff it ran.
     *
     * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: Unknown (the rest of the file is older).
     * Confidence 0.6: the scoring is [EmbedSet.score]'s, tested; this wiring is seen only where the
     * measurement was run (app/docs/evals/2026-12-11-passage-floor).
     */
    private fun maybeRunEmbedSet(
        activity: MainActivity,
        intent: Intent,
    ): Boolean {
        val setPath = intent.getStringExtra(EXTRA_EMBED_SET) ?: return false
        if (!isDebuggable(activity)) return false
        val outPath = intent.getStringExtra(EvalRunRequest.EXTRA_OUT) ?: return false

        activity.setContent { EvalRunningPlaceholder() }
        activity.lifecycleScope.launch {
            val result =
                try {
                    val engine = embedderForEval(activity)
                    EmbedSet
                        .parse(java.io.File(setPath).readText())
                        .score(engine.modelName, { text, task -> engine.embed(text, task).getOrThrow() }, engine::cosineSimilarity)
                        .toJson()
                } catch (e: Exception) {
                    Log.e(TAG, "embed-set failed", e)
                    """{"probe":"embed_set","error":"${e.message?.replace("\"", "'")?.take(300)}"}"""
                }
            Log.i(TAG, "embed-set: ${result.length} characters of result")
            runCatching { java.io.File(outPath).writeText(result) }.onFailure { Log.e(TAG, "embed-set: failed to write $outPath", it) }
            activity.finish()
        }
        return true
    }

    private fun applyOverrides(
        activity: MainActivity,
        request: EvalRunRequest,
    ) {
        // The run's own model key decides the engine, never the debug switcher's saved pick.
        EvalAudition.running = true
        // An audition is not a tier: it is named to the model picker directly
        // and the saved tier is left as the phone's owner had it.
        val litertBackend =
            when (request.model) {
                EvalModelKey.BIG_LITERT_CPU -> LiteRtBackend.CPU
                EvalModelKey.BIG_LITERT_GPU -> LiteRtBackend.GPU
                else -> null
            }
        if (litertBackend != null) {
            EvalAudition.model = LlmModel.Gemma4_E2B_LiteRt
            LiteRtBackendOverride.preferred = litertBackend
        }
        request.model?.takeIf { litertBackend == null }?.let { modelKey ->
            // Named to the model picker, like an audition: the saved tier is the phone owner's
            // and a run must leave it as it was.
            EvalAudition.model =
                when (modelKey) {
                    EvalModelKey.MINI -> {
                        LlmModel.Qwen35_0B8
                    }

                    EvalModelKey.LIL -> {
                        LlmModel.Qwen35_2B
                    }

                    EvalModelKey.BIG -> {
                        LlmModel.Gemma4_E2B
                    }

                    else -> {
                        error(
                            "unknown ${EvalRunRequest.EXTRA_MODEL} '$modelKey' — " +
                                "expected one of ${EvalModelKey.MINI}/${EvalModelKey.LIL}/${EvalModelKey.BIG}",
                        )
                    }
                }
            // Read at ChatScreenViewModel construction time (PlatformModule.android.kt's
            // resolveSelectedModel), so it is set BEFORE getViewModel, which is why this runs first.
        }
        request.thinking?.let { ThinkingPolicy.override = it }
        request.cpuVariant?.let { CpuVariantOverride.preferred = it }
    }

    private suspend fun runAndWriteResults(
        activity: MainActivity,
        viewModel: ChatScreenViewModel,
        request: EvalRunRequest,
    ) {
        // Write after EVERY fixture (atomic rename) so a process the driver kills
        // for a native hang still leaves its completed results + the in-flight
        // fixture id behind. tools/eval/android/run.py resumes past it.
        val out = java.io.File(request.outPath)
        val tmp = java.io.File(request.outPath + ".tmp")

        fun write(report: EvalRunReport) {
            try {
                tmp.writeText(report.toJson())
                // In the outside eval folder the driver reads this as another user (adb's shell);
                // only it can reach that folder, so "readable by others" opens it to no one else.
                if (inEvalFolder(activity, tmp)) tmp.setReadable(true, false)
                tmp.renameTo(out)
            } catch (e: Exception) {
                Log.e(TAG, "failed to write results to ${request.outPath}", e)
            }
        }

        // The fixtures file is what opens the door on a non-debuggable build ([EvalAccess]): once
        // read it is deleted, so a file left behind (a cable pulled mid-run, 2026-12-07) cannot
        // let another app start a run later. The driver puts it back before every launch.
        val fixtures = java.io.File(request.fixturesPath)
        val report =
            try {
                EvalRunner(viewModel, seedMemories = { memories -> seedRunMemories(activity, memories) }).run(
                    request,
                    onReport = ::write,
                    onFixturesRead = { if (inEvalFolder(activity, fixtures)) fixtures.delete() },
                )
            } catch (e: Exception) {
                Log.e(TAG, "eval run crashed", e)
                crashReport(request, e)
            }

        write(report)
        Log.i(TAG, "wrote ${report.results.size} result(s) to ${request.outPath}")
        activity.finish()
    }

    /**
     * The run's own book, emptied and given [memories]: the eval project's, the one its chat view
     * model reads. The person's book ("default") is never opened here. Device drills touch only
     * what they create. Kev + claude-fable-5.2, 2026-12-07.
     */
    private fun seedRunMemories(
        activity: MainActivity,
        memories: List<String>,
    ) {
        val book = SqlMemoryBook(activity.getKoin().get(), EVAL_PROJECT_ID)
        book.forgetAll()
        memories.forEach { book.keep(it) }
    }

    private fun crashReport(
        request: EvalRunRequest,
        error: Exception,
    ) = EvalRunReport(
        run =
            EvalRunMeta(
                model = request.model ?: LlmModel.default.id,
                thinkingRequested = request.thinking,
                thinkingEffective = ThinkingPolicy.enabled(LlmModel.default),
                cpuVariantRequested = request.cpuVariant,
                cpuVariantLoaded = NativeDiagnostics.lastLoadedCpuVariant,
                timestampMs = Clock.System.now().toEpochMilliseconds(),
            ),
        results =
            listOf(
                EvalResult(
                    fixtureId = "(run crashed before any fixture completed)",
                    kind = "crash",
                    passed = false,
                    answer = "",
                    chars = 0,
                    tokens = 0,
                    generateMs = 0,
                    error = error.stackTraceToString().take(4000),
                ),
            ),
    )
}

@Composable
private fun EvalRunningPlaceholder() {
    MaterialTheme {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("M1K3 eval running…")
        }
    }
}
