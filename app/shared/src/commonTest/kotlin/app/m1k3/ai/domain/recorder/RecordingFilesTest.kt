package app.m1k3.ai.domain.recorder

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file).
 * Context: the recorder keeps each recording as one WAV file named by when it began; the name is
 * all the bookkeeping there is.
 * Confidence: 0.85.
 */
class RecordingFilesTest {
    @Test
    fun `a recording is named by the moment it began, and the name gives the moment back`() {
        assertEquals("1796846155092.wav", RecordingFiles.name(1_796_846_155_092))
        assertEquals(1_796_846_155_092, RecordingFiles.startedAt("1796846155092.wav"))
    }

    @Test
    fun `any other file in the folder is not a recording`() {
        for (name in listOf("notes.txt", ".wav", "abc.wav", "12.wav.tmp", "-5.wav", "1796846155092.WAV.bak", "../1.wav", "")) {
            assertNull(RecordingFiles.startedAt(name), name)
        }
    }

    @Test
    fun `a recording still being written is told apart by its name`() {
        assertEquals("1796846155092.wav.part", RecordingFiles.unfinished(1_796_846_155_092))
        assertNull(RecordingFiles.startedAt("1796846155092.wav.part"))
        assertEquals(1_796_846_155_092, RecordingFiles.unfinishedStartedAt("1796846155092.wav.part"))
        assertNull(RecordingFiles.unfinishedStartedAt("1796846155092.wav"))
    }

    @Test
    fun `its transcript is filed under an address made from the same moment`() {
        assertEquals("recording:1796846155092", RecordingFiles.uri(1_796_846_155_092))
        assertEquals(1_796_846_155_092, RecordingFiles.startedAtOf("recording:1796846155092"))
        assertNull(RecordingFiles.startedAtOf("note:1796846155092"))
        assertNull(RecordingFiles.startedAtOf("recording:soon"))
    }

    @Test
    fun `how long it runs is read off its size`() {
        // 16,000 samples a second, two bytes each, after a 44-byte header.
        assertEquals(1_000, RecordingFiles.durationMs(44 + 32_000L))
        assertEquals(10_500, RecordingFiles.durationMs(44 + 336_000L))
        assertEquals(0, RecordingFiles.durationMs(44))
        assertEquals(0, RecordingFiles.durationMs(10))
    }

    @Test
    fun `a length reads as minutes and seconds`() {
        assertEquals("0:00", RecordingFiles.clock(0))
        assertEquals("0:07", RecordingFiles.clock(7_400))
        assertEquals("1:05", RecordingFiles.clock(65_000))
        assertEquals("10:00", RecordingFiles.clock(600_000))
        assertEquals("0:00", RecordingFiles.clock(-5))
    }

    @Test
    fun `the title says what it is and when, as the documents list will show it`() {
        assertEquals("Voice note, 9 Dec, 21:05", RecordingFiles.title("9 Dec, 21:05"))
    }

    @Test
    fun `a recording too short to hold a word is not kept, and none runs past the cap`() {
        assertEquals(false, RecordingFiles.worthKeeping(400))
        assertEquals(true, RecordingFiles.worthKeeping(1_000))
        assertEquals(10 * 60, RecordingFiles.MAX_SECONDS)
    }
}
