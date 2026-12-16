package app.m1k3.ai.assistant.eval

import app.m1k3.ai.domain.ai.LlmModel

/** The android model tier keys `tools/eval/android/run.py` sends via
 * `--es m1k3.eval.model`, and how they map onto [app.m1k3.ai.domain.ai.LlmModel].
 * Kept as plain strings (not the LlmModel sealed class) so this file has no
 * Android/androidMain dependency and stays commonTest-able. */
object EvalModelKey {
    const val MINI = "qwen35_0b8"
    const val LIL = "qwen35_2b"
    const val BIG = "gemma4_e2b"

    /** Big's weights on LiteRT-LM, an audition (ADR 0008). The key carries the backend. */
    const val BIG_LITERT_CPU = "gemma4_e2b_litert_cpu"
    const val BIG_LITERT_GPU = "gemma4_e2b_litert_gpu"
}

/**
 * The audition model an eval run asked for, or null. Read where the app picks
 * its model, so an audition never touches the saved tier: the phone's own
 * brain is the same after the run as before it. Only the eval harness sets it,
 * and since 2026-12-07 for EVERY model key, not only the auditions: a run that
 * named Mini used to save Mini as the phone's brain.
 */
object EvalAudition {
    @Volatile
    var model: LlmModel? = null

    /**
     * True for the length of an eval run. The debug engine switcher
     * (`BigEngineChoice`) is ignored while it is set: a run that names Big must
     * measure llama.cpp, whatever engine the phone's owner last picked by hand,
     * or LiteRT numbers would land under a llama.cpp label.
     */
    @Volatile
    var running: Boolean = false

    /**
     * Something of the person's own that the chat would read: their saved name, a retriever over
     * their saved passages. During an eval run there is none. The answers of a run leave the
     * phone (they are pulled to a Mac and may be committed beside an eval), and on a personal
     * phone the brain's answers carried what the phone knew about its owner (seen 2026-12-07,
     * five answers in 72: the saved passages reached the prompt). A run with nothing personal in
     * it is also the same run on every phone. [read] is not called at all during a run.
     */
    fun <T> personal(read: () -> T?): T? = if (running) null else read()
}

/**
 * Who may start an eval run (the launch is an intent to an exported activity, so any app on the
 * phone can send one).
 *
 * - A debuggable build: any paths, as it always was. adb can already read that build's files.
 * - A developer's build that is not debuggable (the R8 `optimized` one): only on Android 11 or
 *   later, only when every path is inside the app's own outside folder for evals, and only when
 *   the fixtures file is already there. adb's shell can write there; another app cannot, so it
 *   can neither supply questions nor read the answers.
 * - A store release: never.
 *
 * The caller hands over CANONICAL paths, so `..` and links are already resolved.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.75. Context: Kev wants LiteRT
 * "testable" on the build he carries, and that build has no run-as. Prior: none.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — the pre-push security read. Two more conditions:
 * the fixtures file must exist (a launch naming a file that was never pushed used to get as far
 * as loading a brain) and the phone must be on Android 11 or later (minSdk is 27, and before 11
 * the folder is writable by any app with the storage permission). One gap is left on Android 11
 * and 12: a file manager the person has themselves granted the `Android/data` tree to can write
 * there. It takes their explicit consent, and Android 13 closed it. What any app CAN do, since the
 * activity is exported: start a run while a fixtures file is in the folder. It can neither supply
 * the questions nor read the answers, and the harness deletes the file as soon as it is read.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 (evening) — the look probe is a second kind of launch
 * ([launchFiles]): one input, a fixtures file or a picture, never both. Found reading my own
 * change before the push: with both named the door checked the fixtures path and the probe read
 * the picture's, so a picture anywhere the app can read would have passed. Confidence 0.8.
 */
object EvalAccess {
    /** The folder's name under the app's outside files folder. */
    const val FOLDER = "eval"

    /** Android 11: the first release where one app cannot write into another's outside folder. */
    const val ISOLATED_STORAGE_SDK = 30

    /** The one file a launch reads and the one it writes. */
    data class LaunchFiles(
        val input: String,
        val out: String,
    ) {
        val paths: List<String> get() = listOf(input, out)
    }

    /**
     * What a launch reads and writes, when it is a launch the door can judge: exactly one input
     * (a fixtures file, or the look probe's picture) and somewhere to write. A launch that names
     * BOTH inputs is refused outright: the door would check one and the harness would read the
     * other. Null is a refusal.
     */
    fun launchFiles(
        fixtures: String?,
        look: String?,
        out: String?,
    ): LaunchFiles? {
        val inputs = listOfNotNull(fixtures?.takeIf { it.isNotBlank() }, look?.takeIf { it.isNotBlank() })
        if (inputs.size != 1 || out.isNullOrBlank()) return null
        return LaunchFiles(inputs.single(), out)
    }

    /**
     * [paths] are the CANONICAL paths the launch names. [fixturesOnPhone] is whether the fixtures
     * file it names is really there: a launch that names files which do not exist is not adb's
     * driver, which pushes them first. [sdk] is the phone's Android version.
     */
    fun allows(
        debuggable: Boolean,
        devBuild: Boolean,
        paths: List<String>,
        evalDir: String?,
        fixturesOnPhone: Boolean = false,
        sdk: Int = 0,
    ): Boolean {
        if (debuggable) return true
        if (!devBuild || evalDir == null || paths.isEmpty()) return false
        // Before Android 11 any app with the storage permission can write into the folder.
        if (sdk < ISOLATED_STORAGE_SDK || !fixturesOnPhone) return false
        val root = evalDir.trimEnd('/') + "/"
        return paths.all { it.startsWith(root) && it.length > root.length }
    }
}

/**
 * EvalRunRequest — a parsed, validated `adb shell am start` intent for the
 * eval harness. Pure so the extras-parsing logic (the part most likely to
 * silently drift from `run.py`'s extra names) is unit-testable without an
 * Android `Intent`.
 *
 * @param fixturesPath device-local path to the fixtures JSON (pushed by the
 *   Python driver before launch — see `tools/eval/android/run.py`).
 * @param outPath device-local path the harness writes its results JSON to.
 * @param model one of [EvalModelKey], or null = leave the currently-selected
 *   tier alone.
 * @param thinking overrides `ThinkingPolicy` for the whole run, or null =
 *   leave the per-model default.
 * @param cpuVariant a bare `libggml-cpu-android_<variant>.so` filename to
 *   try loading first (`CpuVariantOverride`), or null = native default order.
 */
data class EvalRunRequest(
    val fixturesPath: String,
    val outPath: String,
    val model: String?,
    val thinking: Boolean?,
    val cpuVariant: String?,
    /** Fixture ids to NOT run — already completed or hung on a prior launch of
     *  this cell. `run.py` accumulates results across launches and re-sends the
     *  growing skip set so a native hang (uncancellable in-process) can be
     *  stepped over instead of killing the whole cell. */
    val skip: Set<String> = emptySet(),
) {
    companion object {
        const val EXTRA_FIXTURES = "m1k3.eval.fixtures"
        const val EXTRA_OUT = "m1k3.eval.out"
        const val EXTRA_MODEL = "m1k3.eval.model"
        const val EXTRA_THINKING = "m1k3.eval.thinking"
        const val EXTRA_CPU_VARIANT = "m1k3.eval.cpu_variant"
        const val EXTRA_SKIP = "m1k3.eval.skip"

        /**
         * Builds a request from a `{extraName: value}` map (the androidMain
         * caller reads these off the real `Intent`'s string extras).
         *
         * @return null when the launch carries no eval extra VALUES — the
         *   harness must be a strict no-op on an ordinary launch. The
         *   androidMain caller populates every eval-extra KEY (from
         *   getStringExtra) with a null value on a normal launch, so this
         *   guards on a non-null value, never mere key presence. Otherwise
         *   requires both [EXTRA_FIXTURES] and [EXTRA_OUT]; missing either
         *   on an eval-intending launch (any eval extra has a value) throws
         *   rather than silently starting the app normally, so a typo'd
         *   `adb` command fails loudly instead of quietly not running.
         */
        fun fromExtras(extras: Map<String, String?>): EvalRunRequest? {
            val fixturesPath = extras[EXTRA_FIXTURES]
            val outPath = extras[EXTRA_OUT]
            val anyEvalExtra = extras.any { (k, v) -> k.startsWith("m1k3.eval.") && v != null }
            if (fixturesPath == null && outPath == null && !anyEvalExtra) return null
            requireNotNull(fixturesPath) { "$EXTRA_FIXTURES is required for an eval launch" }
            requireNotNull(outPath) { "$EXTRA_OUT is required for an eval launch" }

            val thinkingRaw = extras[EXTRA_THINKING]
            val thinking =
                when (thinkingRaw?.lowercase()) {
                    null -> null
                    "true" -> true
                    "false" -> false
                    else -> error("$EXTRA_THINKING must be true/false, got '$thinkingRaw'")
                }

            return EvalRunRequest(
                fixturesPath = fixturesPath,
                outPath = outPath,
                model = extras[EXTRA_MODEL],
                thinking = thinking,
                cpuVariant = extras[EXTRA_CPU_VARIANT],
                skip =
                    extras[EXTRA_SKIP]
                        ?.split(',')
                        ?.map { it.trim() }
                        ?.filter { it.isNotEmpty() }
                        ?.toSet()
                        ?: emptySet(),
            )
        }
    }
}
