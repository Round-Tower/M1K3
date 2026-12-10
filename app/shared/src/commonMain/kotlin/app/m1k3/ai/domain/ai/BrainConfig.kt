package app.m1k3.ai.domain.ai

import app.m1k3.ai.domain.platform.PreferencesStoreInterface

/**
 * What this phone's brain is set to: the tier, and the engine that reads Big. It is the one
 * thing saved about the brain and the one thing read at launch, so the chat, Settings and the
 * engine factory cannot each hold their own idea of it.
 *
 * [bigEngine] is what was SAVED. What answers is [effectiveBigEngine]: a LiteRT pick whose file
 * has gone reads as llama.cpp, and so does any pick on a platform with no second engine. (Until
 * 2026-12-10 a store release was such a platform; it has the engine rows now.)
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07
 * Prior: none (new file). The tier's key and its three values were onboarding's
 * (`PreferenceKeys.SELECTED_M1K3_TIER`); the engine's key was [BigEngineChoice.PREF_KEY]. Both
 * are kept, so a phone that already holds them reads as it did.
 * Context: Kev, 2026-12-07: "let's persist the model choice across opens and the inference engine
 * (we likely need a Domain config here)". Only onboarding saved the tier, so a brain picked from
 * the chat was gone at the next open.
 * Confidence: 0.85 (pure and tested).
 */
data class BrainConfig(
    val tier: M1K3Tier,
    val bigEngine: BigEngineChoice = BigEngineChoice.LLAMA_CPP,
) {
    /** The engine that answers for Big on a phone whose engine rows are [menu]. */
    fun effectiveBigEngine(menu: List<BigEngineChoice.Option>): BigEngineChoice = BigEngineChoice.effective(bigEngine.key, menu)

    companion object {
        const val TIER_KEY = "selected_m1k3_tier"
        const val BIG_ENGINE_KEY = BigEngineChoice.PREF_KEY

        /** A phone that has saved nothing, or a key this build does not know. */
        val FALLBACK_TIER: M1K3Tier = M1K3Tier.Lil

        fun fromSaved(
            tierKey: String?,
            bigEngineKey: String?,
        ): BrainConfig = BrainConfig(tierOf(tierKey), BigEngineChoice.fromKey(bigEngineKey))

        fun keyOf(tier: M1K3Tier): String =
            when (tier) {
                M1K3Tier.Mini -> "mini"
                M1K3Tier.Lil -> "lil"
                M1K3Tier.Big -> "big"
            }

        fun tierOf(key: String?): M1K3Tier = M1K3Tier.all().firstOrNull { keyOf(it) == key } ?: FALLBACK_TIER

        /**
         * The tier [model] answers for; null for a model that is no tier's (an audition), which
         * is therefore never saved. Big's LiteRT file is Big.
         */
        fun tierFor(model: LlmModel): M1K3Tier? =
            if (model == LlmModel.Gemma4_E2B_LiteRt) M1K3Tier.Big else M1K3Tier.all().firstOrNull { it.model == model }
    }
}

/** Where a [BrainConfig] is kept between opens. */
interface BrainConfigStore {
    fun read(): BrainConfig

    /** The engine key as it was saved, or null when none ever was: [BigEngineChoice.setUp] tells the two apart, [read] does not. */
    fun savedBigEngineKey(): String?

    fun saveTier(tier: M1K3Tier)

    fun saveBigEngine(choice: BigEngineChoice)
}

/**
 * The brain's saved setting, kept in the app's preferences under the two keys phones already
 * hold. It holds nothing itself: every read is the saved value, so two of these over the same
 * preferences always agree.
 */
class PrefsBrainConfigStore(
    private val prefs: PreferencesStoreInterface,
) : BrainConfigStore {
    override fun read(): BrainConfig =
        BrainConfig.fromSaved(
            tierKey = prefs.getString(BrainConfig.TIER_KEY, null),
            bigEngineKey = prefs.getString(BrainConfig.BIG_ENGINE_KEY, null),
        )

    override fun savedBigEngineKey(): String? = prefs.getString(BrainConfig.BIG_ENGINE_KEY, null)

    override fun saveTier(tier: M1K3Tier) = prefs.setString(BrainConfig.TIER_KEY, BrainConfig.keyOf(tier))

    override fun saveBigEngine(choice: BigEngineChoice) = prefs.setString(BrainConfig.BIG_ENGINE_KEY, choice.key)
}
