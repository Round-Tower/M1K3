package app.m1k3.ai.domain.ai

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "using Gemma's audio, and visual capabilities for visual
 * understanding". A brain sees and hears through a second file, its projector; only Big
 * (Gemma 4 E2B) has one. The native call answers in JSON; this pins how that is read.
 * Confidence: 0.7 (the reading is tested; what Gemma says about a picture is a device check).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — one more rule pinned: with Big answering through
 * LiteRT, Look says it reads text only there, before any download is offered.
 */
class MediaUnderstandingTest {
    @Test
    fun `an answer about a picture is read with its kind`() {
        val answer = MediaAnswers.parse("""{"content":" A fox on a hill. ","kind":"image"}""")
        assertEquals(MediaAnswer.Said("A fox on a hill.", MediaKind.IMAGE), answer)
    }

    @Test
    fun `an answer about a sound is read with its kind`() {
        val answer = MediaAnswers.parse("""{"content":"Someone says hello.","kind":"audio"}""")
        assertEquals(MediaAnswer.Said("Someone says hello.", MediaKind.AUDIO), answer)
    }

    @Test
    fun `a native error is a failure with its reason`() {
        assertEquals(MediaAnswer.Failed("projector load failed"), MediaAnswers.parse("""{"error":"projector load failed"}"""))
    }

    @Test
    fun `nothing said, or nothing readable, is a failure`() {
        assertTrue(MediaAnswers.parse("""{"content":"  ","kind":"image"}""") is MediaAnswer.Failed)
        assertTrue(MediaAnswers.parse("not json") is MediaAnswer.Failed)
        assertTrue(MediaAnswers.parse("""{"content":"x","kind":"smell"}""") is MediaAnswer.Failed)
        assertTrue(MediaAnswers.parse("") is MediaAnswer.Failed)
    }

    @Test
    fun `only Big has a projector, and it both sees and hears`() {
        val big = assertNotNull(Projectors.of(LlmModel.Gemma4_E2B))
        assertEquals("mmproj-F16.gguf", big.remoteName)
        // Stored under the brain's own name: every repo calls its projector "mmproj-F16.gguf".
        assertEquals("gemma-4-E2B-it-mmproj-F16.gguf", big.filename)
        assertTrue(big.sees && big.hears)
        assertTrue(big.minFileSizeMb in 900..1000)
        assertNull(Projectors.of(LlmModel.Qwen35_0B8))
        assertNull(Projectors.of(LlmModel.Qwen35_2B))
        assertNull(Projectors.of(LlmModel.Gemma4_E2B_LiteRt))
    }

    @Test
    fun `the model is asked the person's question, or the plain one for that kind`() {
        assertEquals("What breed?", MediaPrompts.ask(MediaKind.IMAGE, "  What breed? "))
        assertEquals(MediaPrompts.LOOK, MediaPrompts.ask(MediaKind.IMAGE, " "))
        assertEquals(MediaPrompts.LISTEN, MediaPrompts.ask(MediaKind.AUDIO, ""))
    }

    @Test
    fun `the chat keeps words about the picture, never the picture`() {
        assertEquals("[picture] What breed?", MediaPrompts.shown(MediaKind.IMAGE, "What breed?"))
        assertEquals("[picture] What is this?", MediaPrompts.shown(MediaKind.IMAGE, ""))
        assertEquals("[sound] What do you hear?", MediaPrompts.shown(MediaKind.AUDIO, "  "))
    }

    // Found on the emulator, 2026-12-06: the bar was 940 (MiB) and the real file is 7 KB under
    // that, so a whole projector read as missing and the panel offered to download it again.
    @Test
    fun `the real projector file passes its own size bar, and half of it does not`() {
        val big = assertNotNull(Projectors.of(LlmModel.Gemma4_E2B))
        val realBytes = 985_654_080L // mmproj-F16.gguf as served on 2026-12-06
        val bar = big.minFileSizeMb * 1024L * 1024L
        assertTrue(realBytes >= bar, "the whole file must count as whole")
        assertTrue(realBytes / 2 < bar, "half a download must not")
    }

    @Test
    fun `the projector comes from the brain's own repository`() {
        val big = assertNotNull(Projectors.of(LlmModel.Gemma4_E2B))
        // One fixed commit of that repository, never its moving branch (DownloadRetryTest pins which).
        assertTrue(big.url.startsWith("https://huggingface.co/unsloth/gemma-4-E2B-it-GGUF/resolve/"))
        assertTrue(big.url.endsWith("/mmproj-F16.gguf"))
        assertEquals(false, big.url.contains("/resolve/main/"))
        assertEquals("gemma-4-e2b-projector", big.id)
    }

    @Test
    fun `Look says what is missing, in order - the brain, then the download`() {
        assertEquals(LookGate.NeedsBig, LookGates.of(LlmModel.Qwen35_2B, projectorOnPhone = false, downloadPercent = null))
        assertEquals(LookGate.NeedsBig, LookGates.of(LlmModel.Qwen35_0B8, projectorOnPhone = true, downloadPercent = 40))
        assertEquals(LookGate.NeedsDownload(megabytes = 986), LookGates.of(LlmModel.Gemma4_E2B, projectorOnPhone = false, downloadPercent = null))
        assertEquals(LookGate.Downloading(percent = 40), LookGates.of(LlmModel.Gemma4_E2B, projectorOnPhone = false, downloadPercent = 40))
        assertEquals(LookGate.Ready, LookGates.of(LlmModel.Gemma4_E2B, projectorOnPhone = true, downloadPercent = null))
        // A finished file wins over a stale progress reading.
        assertEquals(LookGate.Ready, LookGates.of(LlmModel.Gemma4_E2B, projectorOnPhone = true, downloadPercent = 100))
    }

    @Test
    fun `with Big on LiteRT, Look says it reads text only there, before it offers any download`() {
        val onLiteRt = { onPhone: Boolean -> LookGates.of(LlmModel.Gemma4_E2B, onPhone, downloadPercent = null, bigEngine = BigEngineChoice.LITERT_GPU) }
        assertEquals(LookGate.TextOnlyEngine(BigEngineChoice.LITERT_GPU.label), onLiteRt(true))
        assertEquals(LookGate.TextOnlyEngine(BigEngineChoice.LITERT_GPU.label), onLiteRt(false))
        // The engine pick is Big's alone: a smaller brain still hears that it needs Big.
        assertEquals(LookGate.NeedsBig, LookGates.of(LlmModel.Qwen35_2B, projectorOnPhone = true, downloadPercent = null, bigEngine = BigEngineChoice.LITERT_CPU))
    }

    @Test
    fun `SPIKE - when LiteRT is loaded with its own eyes and ears, Look is ready with nothing to fetch`() {
        val gate = LookGates.of(LlmModel.Gemma4_E2B, projectorOnPhone = false, downloadPercent = null, bigEngine = BigEngineChoice.LITERT_GPU, liteRtSees = true)
        assertEquals(LookGate.Ready, gate)
        // The switch is LiteRT's alone: llama.cpp still needs its projector.
        assertEquals(
            LookGate.NeedsDownload(986),
            LookGates.of(LlmModel.Gemma4_E2B, projectorOnPhone = false, downloadPercent = null, bigEngine = BigEngineChoice.LLAMA_CPP, liteRtSees = true),
        )
    }

    @Test
    fun `a big photo is shrunk to fit, a small one is left alone`() {
        // A 12 MP camera frame: decoded at a quarter size first, then scaled to the long side.
        assertEquals(2, PictureFit.sampleSize(width = 4080, height = 3072, longSide = 1280))
        assertEquals(1280 to 964, PictureFit.target(width = 4080, height = 3072, longSide = 1280))
        assertEquals(964 to 1280, PictureFit.target(width = 3072, height = 4080, longSide = 1280))
        assertEquals(1, PictureFit.sampleSize(width = 800, height = 600, longSide = 1280))
        assertEquals(800 to 600, PictureFit.target(width = 800, height = 600, longSide = 1280))
        assertEquals(1 to 1, PictureFit.target(width = 0, height = 0, longSide = 1280))
    }

    // On the emulator's silent microphone Gemma answered "Okay, I'm ready. Please play the
    // recording." (2026-12-06), and no wording of the question changed that: a recording with
    // nothing in it is caught here and never sent.
    @Test
    fun `a recording with nothing in it is caught before the brain is asked`() {
        val hiss = ShortArray(16_000) { if (it % 2 == 0) 12 else -12 }
        val speech = ShortArray(16_000) { if (it % 2 == 0) 900 else -900 }
        assertTrue(Loudness.tooQuiet(hiss))
        assertTrue(Loudness.tooQuiet(ShortArray(0)))
        assertEquals(false, Loudness.tooQuiet(speech))
        // One clap in a quiet room is something to hear.
        assertEquals(false, Loudness.tooQuiet(ShortArray(16_000) { if (it in 4_000..4_800) 6_000 else 5 }))
    }

    // Kev, 2026-12-06: "for audio listening, we need an audio visualizer line bar for volume changes".
    @Test
    fun `the level for the listening bar runs from nothing in silence to full when loud`() {
        fun tone(peak: Int) = ShortArray(1_000) { if (it % 2 == 0) peak.toShort() else (-peak).toShort() }
        assertEquals(0f, Loudness.level(ShortArray(1_000)))
        assertEquals(0f, Loudness.level(ShortArray(0)))
        assertEquals(0f, Loudness.level(tone(12)))
        val quiet = Loudness.level(tone(300))
        val speech = Loudness.level(tone(2_500))
        val loud = Loudness.level(tone(30_000))
        assertTrue(quiet in 0.15f..0.45f, "quiet=$quiet")
        assertTrue(speech in 0.5f..0.8f, "speech=$speech")
        assertTrue(loud > 0.95f && loud <= 1f, "loud=$loud")
        assertTrue(quiet < speech && speech < loud)
        // Only the part of the buffer just read counts.
        val buffer = ShortArray(2_000).also { tone(2_500).copyInto(it, destinationOffset = 1_000) }
        assertEquals(0f, Loudness.level(buffer, from = 0, count = 1_000))
        assertEquals(speech, Loudness.level(buffer, from = 1_000, count = 1_000))
    }

    @Test
    fun `recorded sound is wrapped as a WAV file the brain can read`() {
        val wav = Wav.pcm16(shortArrayOf(0, 1, -1, 32767), sampleRate = 16_000)
        assertEquals(44 + 8, wav.size)
        assertEquals("RIFF", wav.decodeToString(0, 4))
        assertEquals("WAVEfmt ", wav.decodeToString(8, 16))
        assertEquals("data", wav.decodeToString(36, 40))
        fun le32(at: Int) = (wav[at].toInt() and 0xFF) or ((wav[at + 1].toInt() and 0xFF) shl 8) or ((wav[at + 2].toInt() and 0xFF) shl 16) or ((wav[at + 3].toInt() and 0xFF) shl 24)
        assertEquals(36 + 8, le32(4))
        assertEquals(16_000, le32(24))
        assertEquals(32_000, le32(28), "bytes a second: mono, two bytes a sample")
        assertEquals(8, le32(40))
        // Little-endian samples: -1 is FF FF, 32767 is FF 7F.
        assertEquals(listOf(0xFF, 0xFF, 0xFF, 0x7F), wav.takeLast(4).map { it.toInt() and 0xFF })
    }

    @Test
    fun `the line a look leaves in the chat is told from a typed one`() {
        assertTrue(MediaPrompts.isShown(MediaPrompts.shown(MediaKind.IMAGE, "")))
        assertTrue(MediaPrompts.isShown(MediaPrompts.shown(MediaKind.AUDIO, "who is singing?")))
        assertEquals(false, MediaPrompts.isShown("What is this picture of?"))
        assertEquals(false, MediaPrompts.isShown("[draft] a note"))
    }
}
