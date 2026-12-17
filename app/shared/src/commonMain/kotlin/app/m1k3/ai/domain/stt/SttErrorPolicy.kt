package app.m1k3.ai.domain.stt

/** What a recogniser error means for the listen it ended. */
enum class SttErrorKind {
    /** Nothing was heard: a quiet listen ending, not a failure. */
    SILENCE,

    /** The recogniser service dropped or was busy: rebuild it and try again. */
    RECONNECT,

    /** The network-backed recogniser could not reach its service. */
    NETWORK,

    /** Retrying cannot help (no permission, no language pack, no microphone). */
    FATAL,
}

/**
 * Android's `SpeechRecognizer.ERROR_*` codes, read as kinds and plain words. The codes are public,
 * stable API constants, so the domain keeps them as numbers and stays free of Android.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file)
 * Context: code 11 (ERROR_SERVER_DISCONNECTED) ended every listen on Kev's Pixel. The system log
 * showed "Connection to speech recognition service lost" each time: the engine destroyed and
 * rebuilt the recogniser on every restart, and the old one's callbacks reached the new session.
 * Confidence: 0.85: the code meanings are Android's; which kinds deserve a retry is my call.
 * Review: Kev + claude-opus-5.5, 2026-12-05 (#945's follow-ups) — [isCancelEcho]: a cancel's ERROR_CLIENT
 * reaching the next listen is dropped once, before ready. Confidence 0.7: the echo's timing is from the
 * platform's docs and the pre-push review, not seen in the Pixel's log.
 * Review: Kev + claude-fable-5.2, 2026-12-09 — [onDeviceLacksLanguage]: the two codes that send a
 * listen from the phone's own recogniser to its default one. Confidence 0.7: the codes are
 * Android's; that a Pixel answers a missing pack with one of them, and does not just hear nothing,
 * has not been seen. From the pre-push review, [leavesOnDevice]: a recogniser that never once
 * worked on this phone also gives way, so a phone whose own one is broken keeps the voice input
 * its default gave it. Which failures count is my call, untried on a phone.
 * Review: Kev + claude-opus-5.5, 2026-12-17 — [dropsOfflineOnly]: every listen asks to stay on the phone, and a
 * default recogniser that cannot is asked again without. Confidence 0.7: which code a Pixel gives for "no offline
 * pack" has not been seen, so both the language codes and the network ones count.
 */
object SttErrorPolicy {
    /**
     * Whether error [code] from the recogniser that works on the phone alone means it cannot take
     * the phone's language: not supported (12) or its pack not installed (13). The phone's default
     * recogniser may still manage, so the listen goes to that one.
     */
    fun onDeviceLacksLanguage(code: Int): Boolean = code == 12 || code == 13

    /**
     * Whether error [code] from the recogniser that works on the phone alone sends listens to the
     * phone's default one from here on. A missing language always does. Otherwise only a
     * recogniser that has never once been ready on this phone ([everReady]), failing outright:
     * not hearing nothing, not a missing permission (the default would say the same, and the phone
     * would be left on it for good), not with words already [heard] (they are kept instead), and
     * not while its one retry is still to come ([retriesLeft]). One that has worked keeps its
     * place: a later drop is a drop, shown as it always was.
     */
    fun leavesOnDevice(
        code: Int,
        everReady: Boolean,
        heard: Boolean,
        retriesLeft: Boolean,
    ): Boolean {
        if (onDeviceLacksLanguage(code)) return true
        if (everReady || heard || code == PERMISSIONS) return false
        return when (kind(code)) {
            SttErrorKind.SILENCE -> false
            SttErrorKind.RECONNECT -> !retriesLeft
            SttErrorKind.NETWORK, SttErrorKind.FATAL -> true
        }
    }

    private const val PERMISSIONS = 9

    /**
     * Whether error [code], from the phone's default recogniser asked to stay offline, means it cannot listen that
     * way here: no offline pack for the language (12, 13), or it needs the network (1, 2, 10). While it has never
     * once heard words offline on this phone ([everHeard]; being ready is not hearing, final review of #995), two
     * more say so: hearing nothing (6, 7: the code a phone gives for "no offline pack" is unseen, and hearing
     * nothing for good would leave voice mode deaf), and a busy or dropped service (4, 5, 8, 11) once its retry is
     * spent ([retriesLeft]; the bot's review of #995: retried with the offline ask on first, never a quiet move to
     * the network on a passing drop). Then the listen is asked again without the offline ask, once. Not with words
     * already [heard] in this listen.
     */
    fun dropsOfflineOnly(
        code: Int,
        heard: Boolean,
        everHeard: Boolean,
        retriesLeft: Boolean,
    ): Boolean {
        if (heard) return false
        if (onDeviceLacksLanguage(code) || kind(code) == SttErrorKind.NETWORK) return true
        if (everHeard) return false
        return kind(code) == SttErrorKind.SILENCE || (kind(code) == SttErrorKind.RECONNECT && !retriesLeft)
    }

    /**
     * Whether error [code] is a cancelled listen's echo reaching the next one: ERROR_CLIENT (5),
     * before the new listen is ready, within [ECHO_WINDOW_MS] of the cancel ([msSinceCancel], null
     * when none), and only the first. The platform calls whichever listener is set, so session
     * numbers cannot drop it. Anything else is real: a dropped real error leaves the listen waiting
     * with nothing to wake it, so the window is short (the voice loop cancels at the start of a turn
     * and listens again seconds later, after the answer is spoken; pre-push review).
     */
    fun isCancelEcho(
        code: Int,
        readyYet: Boolean,
        msSinceCancel: Long?,
        echoesDropped: Int,
    ): Boolean = code == 5 && !readyYet && echoesDropped == 0 && msSinceCancel != null && msSinceCancel in 0..ECHO_WINDOW_MS

    /** How long after a cancel its ERROR_CLIENT may still arrive. */
    const val ECHO_WINDOW_MS = 1_500L

    fun kind(code: Int): SttErrorKind =
        when (code) {
            6, 7 -> SttErrorKind.SILENCE
            4, 5, 8, 11 -> SttErrorKind.RECONNECT
            1, 2, 10 -> SttErrorKind.NETWORK
            else -> SttErrorKind.FATAL
        }

    fun message(code: Int): String =
        when (code) {
            1 -> "Network timeout"
            2 -> "Network error"
            3 -> "Audio recording error"
            4 -> "Speech service error"
            5 -> "Speech client error"
            6 -> "Speech timeout"
            7 -> "No speech detected"
            8 -> "Speech service busy"
            9 -> "Microphone permission required"
            10 -> "Too many speech requests"
            11 -> "The speech service dropped out"
            12 -> "This language isn't supported for speech"
            13 -> "This language's speech pack isn't installed"
            else -> "Recognition error ($code)"
        }

    /** A short name for the log line. */
    fun name(code: Int): String =
        when (code) {
            1 -> "network_timeout"
            2 -> "network"
            3 -> "audio"
            4 -> "server"
            5 -> "client"
            6 -> "speech_timeout"
            7 -> "no_match"
            8 -> "busy"
            9 -> "permissions"
            10 -> "too_many_requests"
            11 -> "server_disconnected"
            12 -> "language_not_supported"
            13 -> "language_unavailable"
            14 -> "cannot_check_support"
            15 -> "cannot_listen_to_download_events"
            else -> "code_$code"
        }
}
