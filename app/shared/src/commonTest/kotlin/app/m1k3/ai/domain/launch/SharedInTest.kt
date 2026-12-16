package app.m1k3.ai.domain.launch

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file).
 * Confidence: 0.9 (pure).
 */
class SharedInTest {
    @Test
    fun `text shared from another app is taken`() {
        assertEquals("a paragraph", SharedIn.text(SharedIn.SEND, "text/plain", sent = "a paragraph", selected = null))
    }

    @Test
    fun `text selected in another app and sent with Ask M1K3 is taken`() {
        assertEquals("a paragraph", SharedIn.text(SharedIn.PROCESS_TEXT, "text/plain", sent = null, selected = "a paragraph"))
    }

    @Test
    fun `each way in reads its own extra and no other`() {
        // A share that also carries a selection (or the reverse) is read by what it says it is.
        assertEquals("shared", SharedIn.text(SharedIn.SEND, "text/plain", sent = "shared", selected = "selected"))
        assertEquals("selected", SharedIn.text(SharedIn.PROCESS_TEXT, "text/plain", sent = "shared", selected = "selected"))
        assertNull(SharedIn.text(SharedIn.SEND, "text/plain", sent = null, selected = "selected"))
        assertNull(SharedIn.text(SharedIn.PROCESS_TEXT, "text/plain", sent = "shared", selected = null))
    }

    @Test
    fun `nothing but plain text is taken`() {
        for (type in listOf(null, "", "image/png", "text/html", "*/*", "text/*")) {
            assertNull(SharedIn.text(SharedIn.SEND, type, sent = "x", selected = null), type.toString())
            assertNull(SharedIn.text(SharedIn.PROCESS_TEXT, type, sent = null, selected = "x"), type.toString())
        }
    }

    @Test
    fun `blank text is nothing`() {
        for (blank in listOf("", "   ", "\n\t")) {
            assertNull(SharedIn.text(SharedIn.SEND, "text/plain", sent = blank, selected = null))
            assertNull(SharedIn.text(SharedIn.PROCESS_TEXT, "text/plain", sent = null, selected = blank))
        }
    }

    @Test
    fun `any other launch carries no shared text`() {
        for (action in listOf(null, "", "android.intent.action.MAIN", "android.intent.action.VIEW", "app.m1k3.action.TALK", "android.intent.action.ASSIST")) {
            assertNull(SharedIn.text(action, "text/plain", sent = "x", selected = "y"), action.toString())
        }
    }

    @Test
    fun `a very long text is cut, and says that it was`() {
        // Another app can hand over about a megabyte: more than a brain on a phone can read, and it would
        // all be kept in the chat.
        val book = "word ".repeat(100_000)
        for (text in listOf(SharedIn.text(SharedIn.SEND, "text/plain", sent = book, selected = null), SharedIn.text(SharedIn.PROCESS_TEXT, "text/plain", sent = null, selected = book))) {
            val cut = text.orEmpty()
            assertEquals(SharedIn.MAX_CHARS + SharedIn.CUT_MARK.length, cut.length)
            assertTrue(cut.endsWith(SharedIn.CUT_MARK))
            assertTrue(book.startsWith(cut.removeSuffix(SharedIn.CUT_MARK)))
        }
    }

    @Test
    fun `the cut never falls through the middle of an emoji`() {
        // An emoji is two units long. One letter first puts the limit exactly between an emoji's two halves.
        val face = String(charArrayOf(Char(0xD83D), Char(0xDE00)))
        val cut = SharedIn.text(SharedIn.PROCESS_TEXT, "text/plain", sent = null, selected = "a" + face.repeat(SharedIn.MAX_CHARS)).orEmpty()
        val kept = cut.removeSuffix(SharedIn.CUT_MARK)
        assertTrue(cut.endsWith(SharedIn.CUT_MARK))
        assertEquals(SharedIn.MAX_CHARS - 1, kept.length)
        assertTrue(kept.endsWith(face))
        assertTrue(kept.none { it.isHighSurrogate() } || kept.last().isLowSurrogate())
    }

    @Test
    fun `a text within the limit is left exactly as it came`() {
        val page = "a".repeat(SharedIn.MAX_CHARS)
        assertEquals(page, SharedIn.text(SharedIn.SEND, "text/plain", sent = page, selected = null))
        assertEquals("  two  spaces\nand a line ", SharedIn.text(SharedIn.PROCESS_TEXT, "text/plain", sent = null, selected = "  two  spaces\nand a line "))
    }

    @Test
    fun `a selection that is styled text comes in as its words`() {
        val styled: CharSequence = StringBuilder("bold words")
        assertEquals("bold words", SharedIn.text(SharedIn.PROCESS_TEXT, "text/plain", sent = null, selected = styled))
    }
}
