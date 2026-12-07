package app.m1k3.ai.domain.history

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Conversations list's pure parts: which day a chat sits under, the words on a row, and the
 * name of the file a chat is shared as.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.85 (pure functions).
 * Prior: none (new file).
 */
class HistoryListTest {
    private val day = HistoryList.DAY_MS
    private val today = 100 * day // midnight at the start of "today"

    @Test
    fun `a chat is filed under the day of its last message`() {
        assertEquals(HistoryList.Day.TODAY, HistoryList.dayOf(today, today))
        assertEquals(HistoryList.Day.TODAY, HistoryList.dayOf(today + day - 1, today))
        assertEquals(HistoryList.Day.YESTERDAY, HistoryList.dayOf(today - 1, today))
        assertEquals(HistoryList.Day.YESTERDAY, HistoryList.dayOf(today - day, today))
        assertEquals(HistoryList.Day.THIS_WEEK, HistoryList.dayOf(today - day - 1, today))
        assertEquals(HistoryList.Day.THIS_WEEK, HistoryList.dayOf(today - 6 * day, today))
        assertEquals(HistoryList.Day.EARLIER, HistoryList.dayOf(today - 6 * day - 1, today))
    }

    @Test
    fun `a clock set back does not hide a chat - one from the future is today's`() {
        assertEquals(HistoryList.Day.TODAY, HistoryList.dayOf(today + 3 * day, today))
    }

    @Test
    fun `sections come in day order - newest chat first - and an empty day is left out`() {
        val chats = listOf(today - 3 * day, today + 10, today - 40 * day, today + 500, today - 2 * day)
        val sections = HistoryList.sections(chats, today) { it }
        assertEquals(listOf(HistoryList.Day.TODAY, HistoryList.Day.THIS_WEEK, HistoryList.Day.EARLIER), sections.map { it.day })
        assertEquals(listOf(today + 500, today + 10), sections[0].rows)
        assertEquals(listOf(today - 2 * day, today - 3 * day), sections[1].rows)
    }

    @Test
    fun `no chats is no sections`() {
        assertTrue(HistoryList.sections(emptyList<Long>(), today) { it }.isEmpty())
    }

    @Test
    fun `a row says how long the chat is and when it was last spoken in`() {
        assertEquals("1 message · 14:05", HistoryList.detail(1, "14:05"))
        assertEquals("12 messages · Tue", HistoryList.detail(12, "Tue"))
    }

    @Test
    fun `a search result names who said it in plain words`() {
        assertEquals("You", HistoryList.speaker("user"))
        assertEquals("M1K3", HistoryList.speaker("assistant"))
        assertEquals("M1K3", HistoryList.speaker("system"))
    }

    @Test
    fun `the delete question names the chat and counts what goes`() {
        assertEquals(
            "\"Name one planet.\" and its 2 messages will be deleted. This can't be undone.",
            HistoryList.deleteBody("Name one planet.", 2),
        )
        assertEquals("\"New chat\" and its 1 message will be deleted. This can't be undone.", HistoryList.deleteBody(null, 1))
    }

    // ===== The shared file's name: the title is the person's own first words, so nothing in it is trusted =====

    @Test
    fun `the file is named after the chat`() {
        assertEquals("m1k3-chat-name-one-planet.md", HistoryList.fileName("Name one planet.", HistoryList.Shape.TEXT))
        assertEquals("m1k3-chat-name-one-planet.json", HistoryList.fileName("Name one planet.", HistoryList.Shape.JSON))
    }

    @Test
    fun `a title cannot name a folder or leave the one it is written to`() {
        for (title in listOf("../../databases/m1k3.db", "..\\..\\x", "/etc/passwd", "a/b", ".hidden", "con\u0000trol", "~/x")) {
            val name = HistoryList.fileName(title, HistoryList.Shape.TEXT)
            assertTrue(Regex("^m1k3-chat(-[a-z0-9]+)*\\.md$").matches(name), "$title -> $name")
        }
    }

    @Test
    fun `a title with nothing to keep - or none - still gives a file name`() {
        assertEquals("m1k3-chat.md", HistoryList.fileName("???", HistoryList.Shape.TEXT))
        assertEquals("m1k3-chat.md", HistoryList.fileName(null, HistoryList.Shape.TEXT))
        assertEquals("m1k3-chat.md", HistoryList.fileName("Chat Session", HistoryList.Shape.TEXT))
    }

    @Test
    fun `a long title is cut at a word - never mid-word past the limit`() {
        val name = HistoryList.fileName("tell me everything you know about the history of the roman empire please", HistoryList.Shape.TEXT)
        assertTrue(name.length <= "m1k3-chat-".length + HistoryList.NAME_LIMIT + ".md".length, name)
        assertEquals("m1k3-chat-tell-me-everything-you-know-about-the.md", name)
    }
}
