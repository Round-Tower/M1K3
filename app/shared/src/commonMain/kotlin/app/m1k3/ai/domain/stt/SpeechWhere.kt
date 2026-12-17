package app.m1k3.ai.domain.stt

/**
 * Where what the person says is recognised, and the line M1K3 shows when it may leave the phone.
 *
 * Speech stays on the phone with the phone's own recogniser, or with its default one asked to stay offline. It
 * may use the network only when the default one could not listen offline and was asked again without
 * (SttErrorPolicy.dropsOfflineOnly). Then voice mode and the chat's microphone say so, while it listens.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-17
 * Prior: none (new file).
 * Context: Kev, asked whether M1K3 should warn or refuse when speech can only be recognised over the network:
 * "M1K3 should warn on network voice". A warning, not a refusal: voice still works on such a phone.
 * Confidence: 0.8. Which service the phone's default is (Google's, mostly) is not known here, so the line
 * names none.
 */
object SpeechWhere {
    /** Shown while listening when [mayUseNetwork]. Two short sentences: it is read in a glance. */
    const val NOTICE = "Your phone's speech service is listening. It may use the internet."

    /** [onDevice] is null before the first listen chose a recogniser. */
    fun mayUseNetwork(
        onDevice: Boolean?,
        offlineOnly: Boolean,
    ): Boolean = onDevice != true && !offlineOnly
}
