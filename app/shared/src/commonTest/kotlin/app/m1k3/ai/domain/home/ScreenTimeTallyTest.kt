package app.m1k3.ai.domain.home

import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: M1K3 Home's usage sense counts foreground time from the day's resume/pause events
 * (daily buckets can carry yesterday). Time on the home itself is left out, or it would top the list.
 * Confidence: 0.8.
 */
class ScreenTimeTallyTest {
    private val start = 0L
    private val min = 60_000L

    private fun on(
        app: String,
        at: Long,
        cls: String = "$app.Main",
    ) = UsageEvent(app, cls, resumed = true, atMs = at)

    private fun off(
        app: String,
        at: Long,
        cls: String = "$app.Main",
    ) = UsageEvent(app, cls, resumed = false, atMs = at)

    @Test
    fun `foreground spans add up per app, most first`() {
        val events = listOf(on("maps", 0), off("maps", 10 * min), on("mail", 10 * min), off("mail", 15 * min), on("maps", 20 * min), off("maps", 25 * min))
        assertEquals(listOf("maps" to 15 * min, "mail" to 5 * min), ScreenTimeTally.byApp(events, start, nowMs = 30 * min))
    }

    @Test
    fun `an app still open counts up to now`() {
        assertEquals(listOf("maps" to 7 * min), ScreenTimeTally.byApp(listOf(on("maps", 3 * min)), start, nowMs = 10 * min))
    }

    @Test
    fun `an app open since before the day began counts from the start`() {
        assertEquals(listOf("maps" to 4 * min), ScreenTimeTally.byApp(listOf(off("maps", 4 * min)), start, nowMs = 10 * min))
    }

    @Test
    fun `ignored activities do not count`() {
        val events = listOf(on("m1k3", 0, cls = "home.HomeActivity"), off("m1k3", 9 * min, cls = "home.HomeActivity"), on("m1k3", 9 * min), off("m1k3", 10 * min))
        val tally = ScreenTimeTally.byApp(events, start, nowMs = 10 * min) { it.className == "home.HomeActivity" }
        assertEquals(listOf("m1k3" to 1 * min), tally)
    }

    @Test
    fun `a second resume of an open activity does not double count`() {
        val events = listOf(on("maps", 0), on("maps", 2 * min), off("maps", 5 * min))
        assertEquals(listOf("maps" to 5 * min), ScreenTimeTally.byApp(events, start, nowMs = 10 * min))
    }

    // Android sends PAUSED then STOPPED for one visit: the second must not add the span again.
    @Test
    fun `paused then stopped counts once`() {
        val events = listOf(on("maps", 0), off("maps", 5 * min), off("maps", 6 * min))
        assertEquals(listOf("maps" to 5 * min), ScreenTimeTally.byApp(events, start, nowMs = 10 * min))
    }

    // The second pass (Kev + claude-fable-5.2, 2026-12-06), from an emulator that read "32h 39m"
    // in an 18-hour day: a killed app records no pause, and two of one app's screens overlap.
    @Test
    fun `a newly opened app ends the one before it, pause or no pause`() {
        val events = listOf(on("maps", 0), on("mail", 10 * min), off("mail", 15 * min))
        assertEquals(listOf("maps" to 10 * min, "mail" to 5 * min), ScreenTimeTally.byApp(events, start, nowMs = 60 * min))
    }

    @Test
    fun `going to an ignored screen still ends what was open`() {
        val events = listOf(on("maps", 0), on("home", 10 * min))
        assertEquals(listOf("maps" to 10 * min), ScreenTimeTally.byApp(events, start, nowMs = 60 * min) { it.app == "home" })
    }

    @Test
    fun `the screen going off ends what was open`() {
        val events = listOf(on("maps", 0), UsageEvent("", null, resumed = false, atMs = 20 * min, screenOff = true))
        assertEquals(listOf("maps" to 20 * min), ScreenTimeTally.byApp(events, start, nowMs = 60 * min))
    }

    @Test
    fun `two of an app's screens open at once count once`() {
        val events = listOf(on("maps", 0, cls = "A"), on("maps", 5 * min, cls = "B"), off("maps", 10 * min, cls = "A"), off("maps", 12 * min, cls = "B"))
        assertEquals(listOf("maps" to 12 * min), ScreenTimeTally.byApp(events, start, nowMs = 60 * min))
    }
}
