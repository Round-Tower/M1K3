package app.m1k3.ai.domain.stt

import kotlinx.coroutines.flow.StateFlow

/**
 * Speech-to-Text Engine Interface.
 *
 * Platform-agnostic contract for voice input.
 * Android: SpeechRecognizer, iOS: SFSpeechRecognizer (future)
 *
 * State machine: IDLE -> LISTENING -> PROCESSING -> RESULT/ERROR -> IDLE
 */
interface SttEngine {
    /** Current STT state as observable flow */
    val state: StateFlow<SttState>

    /**
     * How loud the room is while listening, 0 to 1, for voice mode's bars (VoiceBars). An engine
     * that cannot say stays at 0. (Kev + claude-fable-5.2, 2026-12-06.)
     */
    val level: StateFlow<Float> get() = NO_LEVEL

    /**
     * Whether what is said may leave the phone to be recognised ([SpeechWhere]): shown as a warning while listening.
     * An engine that cannot say is on the phone. (Kev + claude-opus-5.5, 2026-12-17: "M1K3 should warn on network voice".)
     */
    val mayUseNetwork: StateFlow<Boolean> get() = ON_THE_PHONE

    /** Start listening for speech */
    fun startListening()

    /** Stop listening and process final result */
    fun stopListening()

    /** Cancel without processing */
    fun cancel()

    /** Release resources */
    fun release()

    /** Whether STT is available on this device */
    fun isAvailable(): Boolean
}

private val NO_LEVEL: StateFlow<Float> = kotlinx.coroutines.flow.MutableStateFlow(0f)
private val ON_THE_PHONE: StateFlow<Boolean> = kotlinx.coroutines.flow.MutableStateFlow(false)

/**
 * STT state machine.
 */
sealed class SttState {
    /** Ready to listen */
    data object Idle : SttState()

    /** Actively listening for speech */
    data class Listening(
        /** Partial transcript while listening */
        val partialText: String = "",
    ) : SttState()

    /** Processing speech after user stops talking */
    data object Processing : SttState()

    /** Final recognized text */
    data class Result(
        val text: String,
    ) : SttState()

    /**
     * Recognition failed. [benign] marks a listen that simply heard nothing (no match, speech
     * timeout): a boundary for the voice loop, not a failure to show (2026-12-05, Kev + claude-opus-5.5).
     */
    data class Error(
        val message: String,
        val benign: Boolean = false,
    ) : SttState()
}

/**
 * Check if STT is actively listening.
 */
val SttState.isListening: Boolean
    get() = this is SttState.Listening

/**
 * Check if STT is in any active state (listening or processing).
 */
val SttState.isActive: Boolean
    get() = this is SttState.Listening || this is SttState.Processing
