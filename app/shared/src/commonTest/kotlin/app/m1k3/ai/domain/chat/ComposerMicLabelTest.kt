package app.m1k3.ai.domain.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file).
 * Context: the chat composer's dictation button had no label at all, so a screen reader announced
 * an unnamed button. Found on a screenshot pass after Kev asked for "better user experience in
 * places, better icons".
 * Confidence: 0.85. The two phrases are mine.
 */
class ComposerMicLabelTest {
    @Test
    fun `an idle mic says what a press starts`() {
        assertEquals("Dictate", ComposerMicLabel.of(isListening = false))
    }

    @Test
    fun `a listening mic says what a press stops`() {
        assertEquals("Stop dictating", ComposerMicLabel.of(isListening = true))
        assertNotEquals(ComposerMicLabel.of(isListening = false), ComposerMicLabel.of(isListening = true))
    }
}
