package app.m1k3.ai.domain.ear

import app.m1k3.ai.domain.tts.VoicePackState

/**
 * What M1K3 says about its ears. One name for them, beside "M1K3's voice".
 *
 * Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.7: unread by Kev. "The sound stays on
 * this phone" is said of the ears alone, which have no network caller; the phone's own recogniser may use the network.
 */
object EarCopy {
    const val TITLE = "M1K3's ears"
    const val LANGUAGES = "English, Spanish, Italian and Portuguese"
    val FROM = "${EarPack.sizeLabel}, from Hugging Face"

    /** On first run's card, beside the voice's. */
    val SETUP = "$FROM. Hears you in voice mode and writes down recordings. The sound stays on this phone."

    /** On a phone whose first language they do not know: true whether or not they are here. */
    const val NOT_THIS_PHONE = "They hear $LANGUAGES, on a phone with one of those as its first language."

    /** [knows] is whether they know the phone's first language (EarPack.languageFor). */
    fun line(
        state: VoicePackState,
        knows: Boolean = true,
    ): String =
        when (state) {
            VoicePackState.NotInstalled -> if (!knows) NOT_THIS_PHONE else "Writes down recordings and hears you in voice mode, with any brain. The sound stays on this phone. $LANGUAGES ($FROM)."
            is VoicePackState.Downloading -> "Downloading: ${(state.fraction * 100).toInt()}%"
            VoicePackState.Installed -> if (!knows) NOT_THIS_PHONE else "On this phone (${EarPack.sizeLabel}). They hear $LANGUAGES, without the network."
            is VoicePackState.Failed -> state.message
        }
}
