package app.m1k3.ai.domain.ai

/**
 * Which runtime answers for Big in a DEVELOPER'S build (debug, or the R8 `optimized` one):
 * our llama.cpp bridge, or Google's LiteRT-LM on the CPU or the GPU. A store release has no
 * choice: Big is llama.cpp there until ADR 0008's conditions are met.
 *
 * The choice is saved under [PREF_KEY], apart from the saved tier, so the
 * phone's brain is still "Big" whichever engine reads it. It only ever applies
 * to Big: Mini and Lil are Qwen, and there is no Qwen in LiteRT's format.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.7. Kev asked for "a
 * debug selector menu so I can easily switch" after the four-arm measurement
 * on his Pixel 9a. The rule is unit-tested; the engines behind it are tried on
 * the phone. Prior: none (new file).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — the flag is `devBuild` (DevBuild.isDev): the menu
 * is on the optimized build too, which is the one Kev carries (Kev: "LiteRT is a game changer
 * for Android, and we need to ensure it's well supported, testable"). A row that is not
 * [Option.available] is no longer dead: the chat fetches the file. Confidence 0.7.
 */
enum class BigEngineChoice(
    val key: String,
    /** The name the debug menu shows. */
    val label: String,
) {
    LLAMA_CPP("llama_cpp", "llama.cpp"),
    LITERT_CPU("litert_cpu", "LiteRT · CPU"),
    LITERT_GPU("litert_gpu", "LiteRT · GPU"),
    ;

    /** The model an engine is built for, and where LiteRT runs it (null when it is not LiteRT). */
    data class Resolved(
        val model: LlmModel,
        val liteRtOnGpu: Boolean?,
    )

    /** One row of the menu. [available] is false when the engine's model file is not on the device yet. */
    data class Option(
        val choice: BigEngineChoice,
        val available: Boolean,
    )

    companion object {
        const val PREF_KEY = "debug_big_engine"

        /** Under a LiteRT row whose file is not on the phone yet: what a touch will do, and what it costs. */
        const val FETCH_HINT = "Touch to fetch its model file · about 2.6 GB"

        fun fromKey(key: String?): BigEngineChoice = entries.firstOrNull { it.key == key } ?: LLAMA_CPP

        /**
         * The model and backend that actually answer when [model] is selected.
         * Anything but a debug build, Big, a LiteRT choice AND the LiteRT file
         * on the device comes back unchanged.
         */
        fun resolve(
            model: LlmModel,
            choice: BigEngineChoice,
            devBuild: Boolean,
            liteRtFileOnDevice: Boolean,
        ): Resolved {
            val liteRt = devBuild && model == LlmModel.Gemma4_E2B && choice != LLAMA_CPP && liteRtFileOnDevice
            return if (liteRt) {
                Resolved(LlmModel.Gemma4_E2B_LiteRt, liteRtOnGpu = choice == LITERT_GPU)
            } else {
                Resolved(model, liteRtOnGpu = null)
            }
        }

        /**
         * The engine a saved key means on THIS device: the saved pick when its
         * row is in [menu] and can run, llama.cpp otherwise (a release build, or
         * a LiteRT pick whose file has since been deleted).
         */
        fun effective(
            savedKey: String?,
            menu: List<Option>,
        ): BigEngineChoice {
            val saved = fromKey(savedKey)
            return if (menu.any { it.choice == saved && it.available }) saved else LLAMA_CPP
        }

        /** The debug menu's rows; empty in a release build, which shows no menu. */
        fun menu(
            devBuild: Boolean,
            liteRtFileOnDevice: Boolean,
        ): List<Option> =
            if (!devBuild) {
                emptyList()
            } else {
                entries.map { Option(it, available = it == LLAMA_CPP || liteRtFileOnDevice) }
            }
    }
}
