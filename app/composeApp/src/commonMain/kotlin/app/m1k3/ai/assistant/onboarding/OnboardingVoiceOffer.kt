package app.m1k3.ai.assistant.onboarding

import app.m1k3.ai.domain.ear.EarCopy
import app.m1k3.ai.domain.ear.EarPack
import app.m1k3.ai.domain.tts.VoicePackState

/**
 * The first-run screen's offer of M1K3's own voice, as words: what the card
 * says and what its button (if any) is called, for each state of the download.
 *
 * Nothing is fetched until [action] is pressed (ADR 0006: the network is used
 * only when a person asks), so the card says the size first.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file). The Settings row ("M1K3's voice") says the same things in a list row.
 * Context: Kev: "we need a proper onboarding polish pass too - especially to allow downloads so
 * M1K3 is setup nicely".
 * Confidence: 0.75. Kev has not read the wording.
 *
 * Review: Kev + claude-opus-5-6, 2026-12-31 — [ears] makes the same card for M1K3's ears (Kev, trying them: "it's not on the
 * on-boarding screen"). It names the host as well as the size. Confidence 0.75: Kev has not read this wording either.
 */
data class OnboardingVoiceOffer(
    val detail: String,
    /** The button's label, or null when there is nothing to press. */
    val action: String?,
    /** 0 to 1 while downloading, else null. */
    val progress: Float?,
    val failed: Boolean = false,
) {
    companion object {
        const val TITLE = "M1K3's voice"

        /** The card for M1K3's ears (EarCopy.TITLE), on a phone whose language they know. */
        fun ears(state: VoicePackState): OnboardingVoiceOffer =
            when (state) {
                VoicePackState.NotInstalled -> OnboardingVoiceOffer(EarCopy.SETUP, action = "Get the ears", progress = null)
                VoicePackState.Installed -> OnboardingVoiceOffer("On this phone. They hear you without the network.", action = null, progress = null)
                is VoicePackState.Downloading, is VoicePackState.Failed -> of(state, EarPack.sizeLabel)
            }

        fun of(
            state: VoicePackState,
            sizeLabel: String,
        ): OnboardingVoiceOffer =
            when (state) {
                VoicePackState.NotInstalled ->
                    OnboardingVoiceOffer(
                        detail = "$sizeLabel one-time download. Until then M1K3 speaks with this phone's voice.",
                        action = "Get the voice",
                        progress = null,
                    )

                is VoicePackState.Downloading ->
                    OnboardingVoiceOffer(
                        detail = "Downloading: ${(state.fraction * 100).toInt()}%",
                        action = null,
                        progress = state.fraction,
                    )

                VoicePackState.Installed ->
                    OnboardingVoiceOffer(
                        detail = "On this phone. It speaks without the network.",
                        action = null,
                        progress = null,
                    )

                is VoicePackState.Failed ->
                    OnboardingVoiceOffer(detail = state.message, action = "Try again", progress = null, failed = true)
            }
    }
}
