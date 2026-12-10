package app.m1k3.ai.domain.ai

/**
 * Which runtime answers for Big: our llama.cpp bridge, or Google's LiteRT-LM on the CPU or the
 * GPU. Every build has the choice, the store's included (see the 2026-12-10 review below).
 * llama.cpp is still what answers until a LiteRT row is picked.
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
 *
 * Review: Kev + claude-fable-5.2, 2026-12-10 — the `devBuild` flag is gone from [resolve] and
 * [menu]. Kev, asked whether Play's internal track gets the store build or one with the
 * developer rows: "I think we need LiteRT as standard". Read here as: the store's build offers
 * the same three rows. It is NOT read as "LiteRT is what a new Big fetches and runs first":
 * [fromKey] still falls to llama.cpp, and that second step is asked of Kev, not assumed (ADR
 * 0008's decision 3). Confidence 0.7 on the rule; the store build's own LiteRT run is in the PR.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-10 (later) — asked, Kev: "yes - i think bigs default
 * should be lite RT". [NEW_BIG] and [setUp] are that default. It is GIVEN to a Big that is set up
 * from nothing and saved then; it is not what a missing key means ([fromKey] is unchanged), because
 * a missing key already belongs to phones that chose llama.cpp or predate the choice (the
 * challenger's objection to my first plan, which changed [fromKey]). CPU, not GPU, is my call, not
 * Kev's (he did not say): GPU can fail to load where CPU does not, its first load is a compile,
 * and a LiteRT-first phone has no llama.cpp file under it (GPU does step down to CPU there, since
 * the same change). Confidence 0.7 on the rule (tested), 0.5 on CPU.
 */
enum class BigEngineChoice(
    val key: String,
    /** The name the engine menu shows. */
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

    /** What Big runs on once it is set up on this phone, and the one file to fetch first (null: it is here). */
    data class SetUp(
        val engine: BigEngineChoice,
        val fetch: LlmModel?,
    )

    companion object {
        /** Still says "debug": it is the key phones already hold from when the menu was a Debug build's. */
        const val PREF_KEY = "debug_big_engine"

        /** Under a LiteRT row whose file is not on the phone yet: what a touch will do, and what it costs. */
        const val FETCH_HINT = "Touch to fetch its model file · about 2.6 GB"

        fun fromKey(key: String?): BigEngineChoice = entries.firstOrNull { it.key == key } ?: LLAMA_CPP

        /**
         * The engine a Big set up from nothing is given (Kev, 2026-12-10: "bigs default should be
         * lite RT"). Saved when the file has arrived; never inferred from a missing key.
         */
        val NEW_BIG: BigEngineChoice = LITERT_CPU

        /**
         * What setting Big up means on a phone in this state. [savedKey] is the raw saved key:
         * null (or a key this build does not know) is "nothing was ever chosen".
         *
         * - llama.cpp chosen on purpose: llama.cpp, and its file if it is not here.
         * - A LiteRT row chosen: that row, and LiteRT's file if it is not here. With the file
         *   gone and Big's llama.cpp file here, llama.cpp answers, as [effective] reads it.
         * - Nothing chosen: a phone that already holds Big's llama.cpp file stays on it, and
         *   fetches nothing. Any other phone is a new Big: [NEW_BIG], and LiteRT's file.
         */
        fun setUp(
            savedKey: String?,
            ggufOnPhone: Boolean,
            liteRtOnPhone: Boolean,
        ): SetUp {
            val saved = entries.firstOrNull { it.key == savedKey }
            return when {
                saved == LLAMA_CPP -> SetUp(LLAMA_CPP, LlmModel.Gemma4_E2B.takeUnless { ggufOnPhone })
                saved != null && liteRtOnPhone -> SetUp(saved, null)
                ggufOnPhone -> SetUp(LLAMA_CPP, null)
                else -> SetUp(saved ?: NEW_BIG, LlmModel.Gemma4_E2B_LiteRt.takeUnless { liteRtOnPhone })
            }
        }

        /**
         * The model and backend that actually answer when [model] is selected.
         * Anything but Big, a LiteRT choice AND the LiteRT file on the device
         * comes back unchanged.
         */
        fun resolve(
            model: LlmModel,
            choice: BigEngineChoice,
            liteRtFileOnDevice: Boolean,
        ): Resolved {
            val liteRt = model == LlmModel.Gemma4_E2B && choice != LLAMA_CPP && liteRtFileOnDevice
            return if (liteRt) {
                Resolved(LlmModel.Gemma4_E2B_LiteRt, liteRtOnGpu = choice == LITERT_GPU)
            } else {
                Resolved(model, liteRtOnGpu = null)
            }
        }

        /**
         * The engine a saved key means on THIS device: the saved pick when its
         * row is in [menu] and can run, llama.cpp otherwise (a platform that
         * hands over no rows, or a LiteRT pick whose file has since been deleted).
         */
        fun effective(
            savedKey: String?,
            menu: List<Option>,
        ): BigEngineChoice {
            val saved = fromKey(savedKey)
            return if (menu.any { it.choice == saved && it.available }) saved else LLAMA_CPP
        }

        /** The engine menu's rows, the same in every build. A LiteRT row is not [Option.available] until its file is on the device. */
        fun menu(liteRtFileOnDevice: Boolean): List<Option> = entries.map { Option(it, available = it == LLAMA_CPP || liteRtFileOnDevice) }
    }
}
