package app.m1k3.ai.assistant.utils

import app.m1k3.ai.assistant.chat.ChatScreenViewModel
import kotlin.test.Test
import kotlin.test.assertEquals

class TemplateTokenCleaningTest {
    @Test
    fun `Gemma 4's turn markers are removed whole from a streamed piece`() {
        // The fragment rule alone left "turn>" behind.
        assertEquals("Hello", cleanStreamingToken("Hello<turn|>", isStartOfGeneration = false))
        assertEquals("Hello", cleanStreamingToken("<|turn>model\nHello", isStartOfGeneration = true))
    }

    @Test
    fun `Gemma 3 and ChatML markers still go`() {
        assertEquals("Hello", cleanStreamingToken("Hello<end_of_turn>", isStartOfGeneration = false))
        assertEquals("Hello", cleanStreamingToken("Hello<|im_end|>", isStartOfGeneration = false))
    }

    @Test
    fun `the finished answer loses Gemma 4's markers too`() {
        assertEquals("Dublin.", ChatScreenViewModel.cleanFormatTokens("Dublin.<turn|>"))
        assertEquals("Dublin.", ChatScreenViewModel.cleanFormatTokens("<|turn>model\nDublin.<turn|>\n"))
    }

    @Test
    fun `an ordinary sentence about turns is left alone`() {
        assertEquals("It is your turn now.", ChatScreenViewModel.cleanFormatTokens("It is your turn now."))
    }
}
