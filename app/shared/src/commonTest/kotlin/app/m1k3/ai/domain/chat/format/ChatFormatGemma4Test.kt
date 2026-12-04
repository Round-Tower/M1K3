package app.m1k3.ai.domain.chat.format

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Gemma 4's turn markers are NOT Gemma 3's. Its tokenizer has `<|turn>` and
 * `<turn|>` and no `<start_of_turn>` at all (read from the chat template and
 * vocabulary inside gemma-4-E2B-it-Q4_K_M.gguf on the Pixel 9a, 2026-12-04).
 * Until that day this format wrote Gemma 3's markers, which Gemma 4 read as
 * plain text: the persona was ignored, answers ran on, and markers leaked.
 */
class ChatFormatGemma4Test {
    private val format = ChatFormat.Gemma4

    @Test
    fun `Gemma4 has correct name`() {
        assertEquals("Gemma4", format.name)
    }

    @Test
    fun `Gemma4 supports tools and a system role`() {
        assertTrue(format.supportsTools)
        assertTrue(format.supportsSystemRole)
    }

    @Test
    fun `a user turn is written the way the model's own template writes it`() {
        assertEquals("<|turn>user\nHello<turn|>\n", format.formatMessage(MessageRole.USER, "Hello"))
    }

    @Test
    fun `the assistant is the model role`() {
        assertEquals("<|turn>model\nHi there<turn|>\n", format.formatMessage(MessageRole.ASSISTANT, "Hi there"))
    }

    @Test
    fun `the persona goes in a system turn`() {
        assertEquals("<|turn>system\nYou are M1K3.<turn|>\n", format.formatMessage(MessageRole.SYSTEM, "You are M1K3."))
    }

    @Test
    fun `user and system text is trimmed as the template trims it`() {
        assertEquals("<|turn>user\nHello<turn|>\n", format.formatMessage(MessageRole.USER, "  Hello\n"))
        assertEquals("<|turn>system\nBe brief.<turn|>\n", format.formatMessage(MessageRole.SYSTEM, "\nBe brief.  "))
    }

    @Test
    fun `nothing it writes uses a Gemma 3 marker`() {
        val everything =
            MessageRole.entries.joinToString("") { format.formatMessage(it, "x") } +
                format.formatToolSchema(emptyList()) + format.getStopTokens().joinToString("")
        assertFalse(everything.contains("start_of_turn"))
        assertFalse(everything.contains("end_of_turn"))
    }

    @Test
    fun `the stop tokens are the end of a turn and eos`() {
        assertEquals(listOf("<turn|>", "<eos>"), format.getStopTokens())
    }

    @Test
    fun `Gemma4 prompt prefix is bos`() {
        assertEquals("<bos>", format.getPromptPrefix())
    }
}
