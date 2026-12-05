package app.m1k3.ai.domain.tts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KokoroVoicePackTest {
    @Test
    fun `every file is pinned to one commit of the repository with its size and hash`() {
        val commit = Regex("[0-9a-f]{40}")
        assertTrue(commit.matches(KokoroVoicePack.REVISION))
        for (file in KokoroVoicePack.files) {
            assertTrue(file.url.startsWith("https://huggingface.co/${KokoroVoicePack.REPO}/resolve/${KokoroVoicePack.REVISION}/"), file.url)
            assertTrue(Regex("[0-9a-f]{64}").matches(file.sha256), file.sha256)
            assertTrue(file.bytes > 0)
            assertTrue('/' !in file.localName, "files land flat in the models folder")
        }
    }

    @Test
    fun `the pack is the model and Daniel's voice`() {
        assertEquals(listOf(KokoroVoicePack.model, KokoroVoicePack.voice), KokoroVoicePack.files)
        assertTrue(KokoroVoicePack.voice.url.endsWith("/voices/bm_daniel.bin"))
        // A voice file is 510 rows of 256 floats.
        assertEquals(510L * 256 * 4, KokoroVoicePack.voice.bytes)
    }

    @Test
    fun `the size is said in whole megabytes`() {
        assertEquals("93 MB", KokoroVoicePack.sizeLabel)
    }

    @Test
    fun `progress runs across both files and never passes one`() {
        assertEquals(0f, KokoroVoicePack.progress(fileIndex = 0, bytesOfFile = 0))
        val half = KokoroVoicePack.progress(fileIndex = 0, bytesOfFile = KokoroVoicePack.model.bytes / 2)
        assertTrue(half > 0.49f && half < 0.5f, "$half")
        assertEquals(1f, KokoroVoicePack.progress(fileIndex = 1, bytesOfFile = KokoroVoicePack.voice.bytes))
        assertEquals(1f, KokoroVoicePack.progress(fileIndex = 1, bytesOfFile = Long.MAX_VALUE / 4))
    }

    @Test
    fun `a file is whole only at its exact size`() {
        val voice = KokoroVoicePack.voice
        assertTrue(voice.isWhole(voice.bytes))
        assertTrue(!voice.isWhole(voice.bytes - 1))
        assertTrue(!voice.isWhole(voice.bytes + 1))
    }
}
