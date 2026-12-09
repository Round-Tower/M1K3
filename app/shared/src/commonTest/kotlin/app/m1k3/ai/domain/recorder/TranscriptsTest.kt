package app.m1k3.ai.domain.recorder

import app.m1k3.ai.domain.ai.Wav
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file).
 * Context: Big's LiteRT file transcribes a clip when the prompt says "transcribe" (12 of 12 runs,
 * three wordings, four synthetic clips, an emulator's CPU, 2026-12-09); a prompt without the word
 * answered a spoken question instead of writing it down.
 * Confidence: 0.75. The tidying rules are from what the model wrote in those runs, a small sample.
 */
class TranscriptsTest {
    @Test
    fun `the prompt asks for a transcript by that word, and for nothing else`() {
        assertTrue(Transcripts.PROMPT.contains("Transcribe"))
        assertTrue(Transcripts.PROMPT.contains("Do not answer"))
    }

    @Test
    fun `a window's words are given room, as a window of speech is more than a description`() {
        assertTrue(Transcripts.MAX_TOKENS >= 600)
    }

    @Test
    fun `a piece is tidied of outer quotes, a label and stray space`() {
        assertEquals("What's the weather like?", Transcripts.clean("  \"What's the weather like?\"\n"))
        assertEquals("Move the bed. Plant in May.", Transcripts.clean("Transcript:  Move the bed.\n\nPlant   in May."))
        assertEquals("Hello there.", Transcripts.clean("Transcription: “Hello there.”"))
    }

    @Test
    fun `quotes inside what was said are left alone`() {
        assertEquals("She said \"no\" twice.", Transcripts.clean("She said \"no\" twice."))
    }

    @Test
    fun `pieces join into one transcript, and a silent window leaves no gap`() {
        assertEquals("One two. Three four.", Transcripts.join(listOf("One two.", "  ", "Three four.")))
        assertEquals("", Transcripts.join(emptyList()))
    }

    @Test
    fun `a WAV file gives back the samples that were written to it`() {
        val samples = shortArrayOf(0, 1, -1, 32_767, -32_768)
        assertContentEquals(samples, Wav.samples(Wav.pcm16(samples, 16_000)))
    }

    @Test
    fun `a file that is not a WAV of this kind gives nothing`() {
        assertNull(Wav.samples(ByteArray(10)))
        assertNull(Wav.samples("RIFFxxxxAVI fmt ".encodeToByteArray() + ByteArray(40)))
    }

    @Test
    fun `a WAV whose length was never written into its header is still read to its end`() {
        // A recording cut off before its header was patched: the sizes read zero.
        val wav = Wav.pcm16(shortArrayOf(5, 6, 7), 16_000)
        val unpatched = Wav.header(dataBytes = 0, sampleRate = 16_000) + wav.copyOfRange(Wav.HEADER_BYTES, wav.size)
        assertContentEquals(shortArrayOf(5, 6, 7), Wav.samples(unpatched))
    }

    @Test
    fun `the header alone is what a file being written starts with`() {
        val header = Wav.header(dataBytes = 8, sampleRate = 16_000)
        assertEquals(Wav.HEADER_BYTES, header.size)
        assertContentEquals(header, Wav.pcm16(shortArrayOf(1, 2, 3, 4), 16_000).copyOfRange(0, Wav.HEADER_BYTES))
    }
}
