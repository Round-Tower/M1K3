package app.m1k3.ai.domain.platform

import app.m1k3.ai.domain.ai.BrainConfig

/**
 * The names the app's settings are kept under. The one list: the app kept a second copy until 2026-12-16, and
 * the two had drifted. Five names nothing read went with it; the face's pick is [app.m1k3.ai.domain.avatar.FaceChoice.PREF_KEY].
 */
object PreferenceKeys {
    /** RAG (Retrieval-Augmented Generation) enabled */
    const val RAG_ENABLED = "rag_enabled"

    /** Web search in chat enabled — the only capability that sends chat-derived
     *  queries off this device. Default ON. */
    const val WEB_SEARCH_ENABLED = "web_search_enabled"

    /** Haptic feedback enabled */
    const val HAPTICS_ENABLED = "haptics_enabled"

    /** Auto voice reply - automatically speak AI responses */
    const val VOICE_AUTO_REPLY = "voice_auto_reply"

    /** Selected Kokoro voice ID — matches Voice.id (e.g. "bm_daniel", "af_bella") */
    const val SELECTED_VOICE = "selected_voice"

    /** User-set display name (overrides GET_ACCOUNTS detection) */
    const val USER_NAME = "user_name"

    /** Whether the user has completed first-launch onboarding */
    const val ONBOARDING_COMPLETE = "onboarding_complete"

    /**
     * The brain's tier ("mini" / "lil" / "big"): onboarding's pick, and since 2026-12-07 whichever
     * brain last came up in the chat. Read and written through [app.m1k3.ai.domain.ai.BrainConfigStore].
     */
    const val SELECTED_M1K3_TIER = BrainConfig.TIER_KEY
}
