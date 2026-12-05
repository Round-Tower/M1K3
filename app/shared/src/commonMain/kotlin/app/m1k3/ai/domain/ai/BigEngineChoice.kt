package app.m1k3.ai.domain.ai

/**
 * Which runtime answers for Big in a DEBUG build: our llama.cpp bridge, or
 * Google's LiteRT-LM on the CPU or the GPU. A release build has no choice: Big
 * is llama.cpp there until ADR 0008's conditions are met.
 *
 * The choice is saved under [PREF_KEY], apart from the saved tier, so the
 * phone's brain is still "Big" whichever engine reads it. It only ever applies
 * to Big: Mini and Lil are Qwen, and there is no Qwen in LiteRT's format.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.7. Kev asked for "a
 * debug selector menu so I can easily switch" after the four-arm measurement
 * on his Pixel 9a. The rule is unit-tested; the engines behind it are tried on
 * the phone. Prior: none (new file).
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

    /** One row of the debug menu. [available] is false when the engine's model file is not on the device. */
    data class Option(
        val choice: BigEngineChoice,
        val available: Boolean,
    )

    companion object {
        const val PREF_KEY = "debug_big_engine"

        fun fromKey(key: String?): BigEngineChoice = entries.firstOrNull { it.key == key } ?: LLAMA_CPP

        /**
         * The model and backend that actually answer when [model] is selected.
         * Anything but a debug build, Big, a LiteRT choice AND the LiteRT file
         * on the device comes back unchanged.
         */
        fun resolve(
            model: LlmModel,
            choice: BigEngineChoice,
            debugBuild: Boolean,
            liteRtFileOnDevice: Boolean,
        ): Resolved {
            val liteRt = debugBuild && model == LlmModel.Gemma4_E2B && choice != LLAMA_CPP && liteRtFileOnDevice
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
            debugBuild: Boolean,
            liteRtFileOnDevice: Boolean,
        ): List<Option> =
            if (!debugBuild) {
                emptyList()
            } else {
                entries.map { Option(it, available = it == LLAMA_CPP || liteRtFileOnDevice) }
            }
    }
}
