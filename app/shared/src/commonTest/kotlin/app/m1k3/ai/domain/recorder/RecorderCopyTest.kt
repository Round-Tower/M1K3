package app.m1k3.ai.domain.recorder

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file).
 * Context: the recorder's words. They say what is kept and where, and never more than is true.
 * Confidence: 0.8.
 */
class RecorderCopyTest {
    @Test
    fun `progress counts the pieces, and one piece needs no count`() {
        assertEquals("Writing it down", RecorderCopy.transcribing(done = 0, of = 1))
        assertEquals("Writing it down, 2 of 5", RecorderCopy.transcribing(done = 1, of = 5))
        assertEquals("Writing it down, 5 of 5", RecorderCopy.transcribing(done = 5, of = 5))
    }

    @Test
    fun `a row says how long it runs and whether it has been written down`() {
        assertEquals("1:05 · written down", RecorderCopy.detail(65_000, transcribed = true))
        assertEquals("0:07 · not written down yet", RecorderCopy.detail(7_000, transcribed = false))
    }

    @Test
    fun `the transcript is filed with the day it was recorded at its head, as one paragraph`() {
        // One paragraph: the library cuts by paragraph, and a title alone was too short a passage to keep.
        val filed = RecorderCopy.filed("Voice note, 9 Dec, 21:05", "Move the raised bed.")
        assertEquals("Voice note, 9 Dec, 21:05. Move the raised bed.", filed)
        assertFalse(filed.contains("\n"))
    }

    @Test
    fun `the words say to record other people only with their say-so`() {
        assertTrue(RecorderCopy.ABOUT.contains("only when they know and agree"))
    }

    @Test
    fun `the recorder shows what was said without the title line the library carries`() {
        val title = "Voice note, 9 Dec, 21:05"
        assertEquals("Move the raised bed.", RecorderCopy.spoken(RecorderCopy.filed(title, "Move the raised bed."), title))
        // Something filed some other way is shown as it is.
        assertEquals("Just words.", RecorderCopy.spoken("Just words.", title))
    }

    @Test
    fun `the words never claim the transcript is exact, nor that anything is backed up`() {
        assertTrue(RecorderCopy.ABOUT.contains("may get words wrong"))
        assertFalse(RecorderCopy.ABOUT.contains("backed up to"))
        assertTrue(RecorderCopy.ABOUT.contains("stay on this phone"))
    }

    @Test
    fun `deleting says what goes`() {
        assertTrue(RecorderCopy.DELETE_BODY.contains("recording"))
        assertTrue(RecorderCopy.DELETE_BODY.contains("documents"))
    }
}
