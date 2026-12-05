package app.m1k3.ai.domain.chat

/**
 * What the chat composer's dictation button says to a screen reader. It says
 * what a press does, so it changes while the mic is open.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file). The button had no label before this.
 * Confidence: 0.85. The two phrases are mine.
 */
object ComposerMicLabel {
    fun of(isListening: Boolean): String = if (isListening) "Stop dictating" else "Dictate"
}
