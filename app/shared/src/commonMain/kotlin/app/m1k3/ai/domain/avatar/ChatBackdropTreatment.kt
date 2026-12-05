package app.m1k3.ai.domain.avatar

/**
 * How the face behind the chat is drawn right now: full and moving at rest,
 * dimmed and softened while there is something to read or write.
 *
 * A port of the iPhone app's `ChatBackdropTreatment`
 * (macos/Sources/M1K3Avatar/ChatBackdropTreatment.swift), values unchanged, so
 * the chat reads the same on both phones. The Swift version takes the avatar's
 * activity; that enum lives in the app module here, so the caller passes
 * [isReading] (the brain is thinking or generating) instead.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.8 (pure and tested;
 * how it feels on a phone is a hand check). Prior: none (new file).
 */
data class ChatBackdropTreatment(
    val opacity: Float,
    /** Blur radius in dp. Drawn only where the platform can blur (Android 12+). */
    val blur: Float,
    val scale: Float,
    val animatesMotion: Boolean,
) {
    companion object {
        val bloom = ChatBackdropTreatment(opacity = 1.0f, blur = 0f, scale = 1.0f, animatesMotion = true)
        val receded = ChatBackdropTreatment(opacity = 0.35f, blur = 8f, scale = 0.97f, animatesMotion = false)
        val still = ChatBackdropTreatment(opacity = 0.45f, blur = 4f, scale = 1.0f, animatesMotion = false)

        fun resolve(
            isReading: Boolean,
            isTyping: Boolean,
            reduceMotion: Boolean,
            lowPower: Boolean,
        ): ChatBackdropTreatment {
            if (lowPower) return still
            val treatment = if (isReading || isTyping) receded else bloom
            return if (reduceMotion) treatment.copy(animatesMotion = false) else treatment
        }
    }
}
