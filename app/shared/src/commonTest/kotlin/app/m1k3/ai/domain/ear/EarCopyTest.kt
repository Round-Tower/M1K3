package app.m1k3.ai.domain.ear

import app.m1k3.ai.domain.tts.VoicePackState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.85. */
class EarCopyTest {
    @Test
    fun `the touch that fetches them has the size the host and the languages beside it`() {
        val line = EarCopy.line(VoicePackState.NotInstalled)
        for (said in listOf("34 MB", "Hugging Face", "English", "Spanish", "Italian", "Portuguese")) assertTrue(said in line, said)
    }

    @Test
    fun `a phone they cannot hear is told so and promised nothing`() {
        for (state in listOf(VoicePackState.NotInstalled, VoicePackState.Installed)) assertEquals(EarCopy.NOT_THIS_PHONE, EarCopy.line(state, knows = false))
    }

    @Test
    fun `no line breaks the house words or promises more than the ears`() {
        val lines = listOf(VoicePackState.NotInstalled, VoicePackState.Downloading(0.4f), VoicePackState.Installed).map(EarCopy::line)
        for (line in lines) {
            for (word in listOf("model", "engine", "runtime", "never leaves", "no data")) assertFalse(word in line.lowercase(), line)
        }
        assertEquals("Downloading: 40%", lines[1])
        assertEquals("It broke.", EarCopy.line(VoicePackState.Failed("It broke.")))
    }
}
