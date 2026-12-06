package app.m1k3.ai.domain.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06, on the launcher's second pass: "heartbeat of activity" and "wellbeing".
 * The heartbeat is the day's screen time by the hour, the pickups, and the longest unbroken stretch,
 * all from the usage sense's events. The wellbeing note encourages and never scolds (Kev's edtech
 * rule, borrowed): a heavier day than yesterday says nothing.
 * Confidence: 0.75 (the wording is a guess until Kev has lived with it).
 */
class DayHeartbeatTest {
    private val min = 60_000L
    private val hour = 60 * min

    private fun span(
        app: String,
        from: Long,
        to: Long,
    ) = UsageSpan(app, from, to)

    @Test
    fun `screen time lands in the hours it was spent in`() {
        val beat = DayHeartbeat.of(listOf(span("maps", 9 * hour + 50 * min, 10 * hour + 20 * min)), emptyList(), startMs = 0, nowMs = 12 * hour)
        assertEquals(10, beat.minutesByHour[9])
        assertEquals(20, beat.minutesByHour[10])
        assertEquals(30, beat.totalMinutes)
        assertEquals(24, beat.minutesByHour.size)
    }

    @Test
    fun `two apps open at once are one stretch of screen time`() {
        val spans = listOf(span("maps", 0, 10 * min), span("mail", 5 * min, 15 * min))
        assertEquals(15, DayHeartbeat.of(spans, emptyList(), 0, hour).totalMinutes)
    }

    @Test
    fun `a hop through the home screen does not break a stretch, a real break does`() {
        val spans =
            listOf(
                span("maps", 0, 20 * min),
                span("mail", 20 * min + 30_000, 45 * min),
                span("music", 2 * hour, 2 * hour + 10 * min),
            )
        assertEquals(45, DayHeartbeat.of(spans, emptyList(), 0, 3 * hour).longestStretchMinutes)
    }

    @Test
    fun `pickups are the unlocks since the day began`() {
        val beat = DayHeartbeat.of(emptyList(), listOf(-5 * min, 1 * min, 2 * hour, 30 * hour), startMs = 0, nowMs = 3 * hour)
        assertEquals(2, beat.pickups)
    }

    @Test
    fun `an hour draws as zero to four blocks`() {
        assertEquals(listOf(0, 1, 1, 2, 3, 4, 4), listOf(0, 1, 15, 16, 31, 46, 60).map(DayHeartbeat::level))
    }

    @Test
    fun `late at night with the phone in hand, the note says it will keep`() {
        val beat = DayHeartbeat.of(listOf(span("video", 23 * hour, 23 * hour + 25 * min)), emptyList(), 0, 23 * hour + 30 * min)
        assertEquals("It's late. This will all keep till morning.", Wellbeing.note(beat, yesterdayByNowMinutes = null, hourOfDay = 23))
    }

    @Test
    fun `a lighter day than yesterday is said, a heavier one is not`() {
        val light = DayHeartbeat.of(listOf(span("maps", 0, 30 * min)), emptyList(), 0, 12 * hour)
        assertEquals("1h 30m lighter than this time yesterday.", Wellbeing.note(light, yesterdayByNowMinutes = 120, hourOfDay = 12))
        assertNull(Wellbeing.note(light, yesterdayByNowMinutes = 10, hourOfDay = 12))
    }

    @Test
    fun `a long stretch earns a nudge, then the pickups`() {
        val long = DayHeartbeat.of(listOf(span("video", 0, 75 * min)), listOf(1L), 0, 12 * hour)
        assertEquals("1h 15m without a break today. Stretch the legs?", Wellbeing.note(long, null, 12))
        val short = DayHeartbeat.of(listOf(span("video", 0, 5 * min)), listOf(1L, 2L, 3L), 0, 12 * hour)
        assertEquals("3 pickups today.", Wellbeing.note(short, null, 12))
        assertEquals("1 pickup today.", Wellbeing.note(DayHeartbeat.of(emptyList(), listOf(1L), 0, hour), null, 12))
    }

    @Test
    fun `durations read short`() {
        assertEquals(listOf("0m", "45m", "1h", "2h 10m"), listOf(0, 45, 60, 130).map(Durations::short))
    }

    // Pre-push review, 2026-12-06: the total was the hours' whole minutes added up, so it lost up
    // to a minute an hour and disagreed with the total an ask carries.
    @Test
    fun `the day's total is counted once, not hour by hour`() {
        val beat = DayHeartbeat.of(listOf(span("maps", 0, 90_000L), span("maps", hour, hour + 90_000L)), emptyList(), 0, 12 * hour)
        assertEquals(listOf(1, 1), beat.minutesByHour.take(2))
        assertEquals(3, beat.totalMinutes)
    }
}
