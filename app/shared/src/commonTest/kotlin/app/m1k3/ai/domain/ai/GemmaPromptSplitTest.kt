package app.m1k3.ai.domain.ai

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GemmaPromptSplitTest {
    private val rendered =
        "<bos><start_of_turn>system\nYou are M1K3.<end_of_turn>\n" +
            "<start_of_turn>user\nHello<end_of_turn>\n" +
            "<start_of_turn>model\nHi there!<end_of_turn>\n" +
            "<start_of_turn>user\nWhat is two plus two?<end_of_turn>\n" +
            "<start_of_turn>model\n"

    @Test
    fun `the system turn goes to the instruction slot and nowhere else`() {
        val split = GemmaPromptSplit.split(rendered)
        assertEquals("You are M1K3.", split.systemInstruction)
        assertTrue(split.history.none { it.content.contains("You are M1K3.") })
        assertTrue(!split.message.contains("You are M1K3."))
    }

    @Test
    fun `the last user turn is the message and earlier turns are history in order`() {
        val split = GemmaPromptSplit.split(rendered)
        assertEquals("What is two plus two?", split.message)
        assertEquals(
            listOf(
                GemmaPromptSplit.Turn(fromUser = true, content = "Hello"),
                GemmaPromptSplit.Turn(fromUser = false, content = "Hi there!"),
            ),
            split.history,
        )
    }

    @Test
    fun `no control token survives the split`() {
        val split = GemmaPromptSplit.split(rendered)
        val all = split.systemInstruction + split.message + split.history.joinToString { it.content }
        for (token in listOf("<bos>", "<start_of_turn>", "<end_of_turn>")) {
            assertTrue(!all.contains(token), "leaked $token")
        }
    }

    @Test
    fun `a single turn has no history`() {
        val split = GemmaPromptSplit.split("<bos><start_of_turn>user\nHello<end_of_turn>\n<start_of_turn>model\n")
        assertEquals("", split.systemInstruction)
        assertEquals("Hello", split.message)
        assertTrue(split.history.isEmpty())
    }

    @Test
    fun `several system turns are joined`() {
        val split =
            GemmaPromptSplit.split(
                "<start_of_turn>system\nOne.<end_of_turn>\n<start_of_turn>system\nTwo.<end_of_turn>\n" +
                    "<start_of_turn>user\nGo<end_of_turn>\n",
            )
        assertEquals("One.\n\nTwo.", split.systemInstruction)
    }

    @Test
    fun `a tool result stays in the user's turn`() {
        val split =
            GemmaPromptSplit.split(
                "<start_of_turn>user\nWeather?<end_of_turn>\n" +
                    "<start_of_turn>model\nChecking.<end_of_turn>\n" +
                    "<start_of_turn>user\n<tool_response>Sunny</tool_response><end_of_turn>\n" +
                    "<start_of_turn>model\n",
            )
        assertEquals("<tool_response>Sunny</tool_response>", split.message)
        assertEquals(2, split.history.size)
    }

    @Test
    fun `text with no markers is one user message and nothing is lost`() {
        val split = GemmaPromptSplit.split("  Just a plain question?  ")
        assertEquals("", split.systemInstruction)
        assertEquals("Just a plain question?", split.message)
        assertTrue(split.history.isEmpty())
    }

    @Test
    fun `an unfinished turn is taken to its end`() {
        val split = GemmaPromptSplit.split("<start_of_turn>user\nNo closing tag")
        assertEquals("No closing tag", split.message)
    }

    @Test
    fun `a prompt that ends on a model turn sends its last user turn and keeps the rest as history`() {
        // The app never renders this, but nothing may be dropped if it does.
        val split =
            GemmaPromptSplit.split(
                "<start_of_turn>user\nFirst<end_of_turn>\n<start_of_turn>model\nAnswer<end_of_turn>\n",
            )
        assertEquals("First", split.message)
        assertEquals(listOf(GemmaPromptSplit.Turn(fromUser = false, content = "Answer")), split.history)
    }

    @Test
    fun `Gemma 4's own markers split the same way`() {
        val rendered =
            "<bos><|turn>system\nYou are M1K3.<turn|>\n" +
                "<|turn>user\nHello<turn|>\n<|turn>model\nHi.<turn|>\n" +
                "<|turn>user\nWhat is rain?<turn|>\n<|turn>model\n"
        val split = GemmaPromptSplit.split(rendered)
        assertEquals("You are M1K3.", split.systemInstruction)
        assertEquals("What is rain?", split.message)
        assertEquals(
            listOf(GemmaPromptSplit.Turn(fromUser = true, content = "Hello"), GemmaPromptSplit.Turn(fromUser = false, content = "Hi.")),
            split.history,
        )
    }
}
