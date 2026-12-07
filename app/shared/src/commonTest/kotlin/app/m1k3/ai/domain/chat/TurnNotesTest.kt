package app.m1k3.ai.domain.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What the chat says around an answer: what M1K3 did to get it, and which of the person's
 * documents it read. Plain words; never a tool's id or a document's.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.85 (pure functions).
 * Prior: none (new file).
 */
class TurnNotesTest {
    // ===== What a tool did =====

    @Test
    fun `a tool that ran is said in plain past-tense words - never by its id`() {
        assertEquals("Searched the web", TurnNotes.did("web_search"))
        assertEquals("Checked the battery", TurnNotes.did("get_battery_level"))
        assertEquals("Checked the time", TurnNotes.did("get_current_time"))
        assertEquals("Checked the volume", TurnNotes.did("get_volume"))
        assertEquals("Changed the volume", TurnNotes.did("set_volume"))
        assertEquals("Switched the torch", TurnNotes.did("toggle_flashlight"))
        assertEquals("Opened the camera", TurnNotes.did("open_camera"))
        assertEquals("Opened the browser", TurnNotes.did("open_browser"))
        assertEquals("Opened Settings", TurnNotes.did("open_settings"))
        assertEquals("Opened Maps", TurnNotes.did("open_maps"))
        assertEquals("Set an alarm", TurnNotes.did("set_alarm"))
        assertEquals("Set a timer", TurnNotes.did("set_timer"))
    }

    @Test
    fun `every tool the phone has is given words of its own`() {
        // The twelve ids AndroidToolRegistry registers. A new tool with no words here reads as
        // its id in title case, which is the thing this replaces.
        val registered =
            listOf(
                "get_battery_level", "get_current_time", "get_volume", "toggle_flashlight", "set_volume", "open_camera",
                "open_browser", "open_settings", "open_maps", "set_alarm", "set_timer", "web_search",
            )
        for (id in registered) {
            assertTrue("_" !in TurnNotes.did(id) && TurnNotes.did(id) != TurnNotes.fallback(id), id)
        }
    }

    @Test
    fun `a tool nobody has named yet still reads as words`() {
        assertEquals("Used read notes", TurnNotes.did("read_notes"))
    }

    @Test
    fun `while a tool runs the line says so - and a failure is said plainly`() {
        assertEquals("Searching the web…", TurnNotes.doing("web_search"))
        assertEquals("Working…", TurnNotes.doing(null))
        assertEquals("Couldn't search the web", TurnNotes.failed("web_search"))
        assertEquals("Couldn't check the battery", TurnNotes.failed("get_battery_level"))
        assertEquals("Couldn't use read notes", TurnNotes.failed("read_notes"))
    }

    @Test
    fun `one line for the whole turn - one tool by name - several by count`() {
        assertEquals("Searched the web", TurnNotes.line(listOf(TurnNotes.Ran("web_search", ok = true))))
        assertEquals("Couldn't search the web", TurnNotes.line(listOf(TurnNotes.Ran("web_search", ok = false))))
        assertEquals(
            "Checked the battery, checked the time",
            TurnNotes.line(listOf(TurnNotes.Ran("get_battery_level", ok = true), TurnNotes.Ran("get_current_time", ok = true))),
        )
        assertEquals(
            "Did 3 things, 1 didn't work",
            TurnNotes.line(listOf(TurnNotes.Ran("a_b", true), TurnNotes.Ran("c_d", true), TurnNotes.Ran("e_f", false))),
        )
        assertNull(TurnNotes.line(emptyList()))
    }

    // ===== A tool turn's answer =====
    // Until 2026-12-07 a tool turn's answer was the tool's id and its output: "get_battery_level:
    // Battery is at 100% (charging)".

    @Test
    fun `a tool's answer is its own words - the id that ran is not part of it`() {
        assertEquals("Battery is at 100% (charging)", TurnNotes.answer(listOf("get_battery_level" to "Battery is at 100% (charging)")))
        assertEquals(
            "Battery is at 100% (charging)\nIt is 21:33",
            TurnNotes.answer(listOf("get_battery_level" to "Battery is at 100% (charging)", "get_current_time" to "It is 21:33")),
        )
        assertEquals("", TurnNotes.answer(emptyList()))
    }

    // From the pre-push review: a tool that said nothing left a blank line in the answer.
    @Test
    fun `a tool that said nothing adds no line`() {
        assertEquals("It is 21:33", TurnNotes.answer(listOf("get_battery_level" to "  ", "get_current_time" to "It is 21:33")))
        assertEquals("", TurnNotes.answer(listOf("get_battery_level" to "")))
    }

    // From the pre-push review: a failed tool's answer was its error's own text ("Execution
    // failed: java.lang.SecurityException...", "Tool 'x' not found"), saved and read aloud.
    @Test
    fun `a failed tool's answer is a plain sentence - not the error's wiring`() {
        assertEquals("Couldn't check the battery.", TurnNotes.failedAnswer("get_battery_level"))
        assertEquals("Couldn't search the web.", TurnNotes.failedAnswer("web_search"))
    }

    // ===== The person's documents =====
    // Kev's Pixel, 2026-12-07: under a web answer, a chip read "1 fact" and opened to two raw ids
    // ("074dd680-f782-...; 53bc16c1-...").

    @Test
    fun `the documents an answer read are named by their titles`() {
        assertEquals("From your documents: Gym notes, Tax 2026", TurnNotes.documents(listOf("Gym notes", "Tax 2026")))
        assertEquals("From your documents: Gym notes", TurnNotes.documents(listOf("Gym notes", "Gym notes")))
    }

    @Test
    fun `a document with no title is counted - never shown as an id`() {
        assertEquals("From 2 of your documents", TurnNotes.documents(emptyList(), untitled = 2))
        assertEquals("From your documents: Gym notes and 1 more", TurnNotes.documents(listOf("Gym notes"), untitled = 1))
        assertNull(TurnNotes.documents(emptyList()))
    }

    // From the pre-push review: a title of nothing but invisible characters passed as a title,
    // flattened to nothing, and was dropped without being counted.
    @Test
    fun `a title with nothing to show is counted as a document with no title`() {
        assertEquals("From 1 of your documents", TurnNotes.documents(listOf("\u200B\u200B")))
        assertEquals("From your documents: Gym notes and 1 more", TurnNotes.documents(listOf("Gym notes", "\u0000")))
    }

    @Test
    fun `many documents are named up to three - then counted`() {
        assertEquals("From your documents: A, B, C and 2 more", TurnNotes.documents(listOf("A", "B", "C", "D", "E")))
    }

    @Test
    fun `a title cannot run on or break the line`() {
        val line = TurnNotes.documents(listOf("x".repeat(200), "two\nlines"))!!
        assertTrue("\n" !in line)
        assertTrue(line.length < 140, line)
    }

    @Test
    fun `what was saved before titles were kept is not shown as ids`() {
        // Older chats saved the ids themselves ("074dd680-f782-4cf7-bfca-d99383ef39c4; 53bc...").
        assertTrue(TurnNotes.looksLikeIds("074dd680-f782-4cf7-bfca-d99383ef39c4; 53bc16c1-2d66-4162-b04b-54d0eecfb11a"))
        assertTrue(!TurnNotes.looksLikeIds("From your documents: Gym notes"))
        assertEquals("From 2 of your documents", TurnNotes.shown("074dd680-f782-4cf7-bfca-d99383ef39c4; 53bc16c1-2d66-4162-b04b-54d0eecfb11a"))
        assertEquals("From your documents: Gym notes", TurnNotes.shown("From your documents: Gym notes"))
        assertNull(TurnNotes.shown(null))
        assertNull(TurnNotes.shown("  "))
    }
}
