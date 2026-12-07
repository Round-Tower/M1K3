package app.m1k3.ai.domain.home

import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: M1K3 Home's pulse: at most two lines from templates, no model, so it costs nothing and
 * shows at once. What needs you comes first (a flat or hot phone, an event within the hour, what is
 * waiting); screen time is stated, never judged (encourage, never punish).
 * Confidence: 0.75 (the order is a first guess; living with it will reorder it).
 */
class DayPulseTest {
    private val calm = DeviceVitals(batteryPct = 72, charging = false)

    @Test
    fun `a quiet day says the battery and nothing more`() {
        assertEquals(listOf("72% battery."), DayPulse.lines(PulseInput(vitals = calm)))
        assertEquals(listOf("72%, charging."), DayPulse.lines(PulseInput(vitals = calm.copy(charging = true))))
    }

    @Test
    fun `a low battery comes first`() {
        val lines =
            DayPulse.lines(
                PulseInput(
                    vitals = calm.copy(batteryPct = 12),
                    screenTime = ScreenTime(totalMinutes = 130, topApps = listOf("Maps")),
                    chatsToday = 3,
                ),
            )
        assertEquals(listOf("12% battery, worth a charge.", "2h 10m on the phone today, mostly Maps."), lines)
    }

    @Test
    fun `a low battery on the charger is no news`() {
        assertEquals(listOf("12%, charging."), DayPulse.lines(PulseInput(vitals = calm.copy(batteryPct = 12, charging = true))))
    }

    @Test
    fun `a hot phone is said plainly`() {
        assertEquals("The phone is running hot.", DayPulse.lines(PulseInput(vitals = calm.copy(hot = true))).first())
    }

    @Test
    fun `an event within the hour beats what is waiting`() {
        val lines =
            DayPulse.lines(
                PulseInput(
                    vitals = calm,
                    nextEvent = NextEvent(title = "Dinner with Aoife", startsInMinutes = 25, startLabel = "19:30"),
                    waiting = Waiting(count = 4, apps = listOf("Messages", "Gmail")),
                ),
            )
        assertEquals(listOf("Dinner with Aoife in 25 min.", "4 waiting: Messages, Gmail."), lines)
    }

    @Test
    fun `a later event names its time, after what is waiting`() {
        val lines =
            DayPulse.lines(
                PulseInput(
                    vitals = calm,
                    nextEvent = NextEvent(title = "Dinner with Aoife", startsInMinutes = 300, startLabel = "19:30"),
                    waiting = Waiting(count = 1, apps = listOf("Messages")),
                ),
            )
        assertEquals(listOf("1 waiting: Messages.", "Next: Dinner with Aoife at 19:30."), lines)
    }

    @Test
    fun `an event starting now says now`() {
        val event = NextEvent(title = "Standup", startsInMinutes = 0, startLabel = "10:00")
        assertEquals("Standup now.", DayPulse.lines(PulseInput(vitals = calm, nextEvent = event)).first())
    }

    @Test
    fun `screen time under an hour reads in minutes`() {
        val lines = DayPulse.lines(PulseInput(vitals = calm, screenTime = ScreenTime(totalMinutes = 45, topApps = emptyList())))
        assertEquals("45m on the phone today.", lines.first())
    }

    @Test
    fun `a full disk and M1K3's own day fill the quiet`() {
        val lines = DayPulse.lines(PulseInput(vitals = calm.copy(storageUsedPct = 93), chatsToday = 1))
        assertEquals(listOf("Storage 93% full.", "1 chat with M1K3 today."), lines)
        assertEquals("3 chats with M1K3 today.", DayPulse.lines(PulseInput(vitals = calm, chatsToday = 3)).first())
    }

    @Test
    fun `nothing known says nothing`() {
        assertEquals(emptyList(), DayPulse.lines(PulseInput(vitals = DeviceVitals())))
    }

    // The second pass (Kev + claude-fable-5.2, 2026-12-06): with the notifications sorted, the
    // line leads with people; a wellbeing note fills the quiet after screen time.
    @Test
    fun `sorted notifications lead with people`() {
        val triage = NotificationTriage.sort(listOf(NoteSignal("Messages", "msg", false, 3), NoteSignal("Shop", "promo", false, 3)))
        val lines = DayPulse.lines(PulseInput(vitals = calm, waiting = Waiting(2, listOf("Messages", "Shop")), triage = triage))
        assertEquals(listOf("1 from people (Messages), 1 more."), lines)
    }

    @Test
    fun `a wellbeing note follows the screen time`() {
        val lines = DayPulse.lines(PulseInput(vitals = calm, screenTime = ScreenTime(30, emptyList()), wellbeing = "12 pickups today."))
        assertEquals(listOf("30m on the phone today.", "12 pickups today."), lines)
    }

    // Added 2026-12-07 (Kev: "Go for the Context Intelligence"): the two facts that matter together
    // are said together. A flat phone before something you have to be at is one piece of news, and
    // said as one it leaves the second line for what is waiting.

    @Test
    fun `a low battery before an event within the hour is one line, and what is waiting keeps the other`() {
        val lines =
            DayPulse.lines(
                PulseInput(
                    vitals = calm.copy(batteryPct = 12),
                    nextEvent = NextEvent("Standup", startsInMinutes = 25, startLabel = "10:00"),
                    waiting = Waiting(count = 3, apps = listOf("Messages")),
                ),
            )
        assertEquals(listOf("Standup in 25 min, battery 12%.", "3 waiting: Messages."), lines)
    }

    @Test
    fun `an event starting now on a low battery says both`() {
        val lines = DayPulse.lines(PulseInput(vitals = calm.copy(batteryPct = 9), nextEvent = NextEvent("Standup", 0, "10:00")))
        assertEquals(listOf("Standup now, battery 9%."), lines)
    }

    @Test
    fun `on the charger, or with the event hours off, the two stay apart`() {
        val event = NextEvent("Standup", startsInMinutes = 25, startLabel = "10:00")
        assertEquals(listOf("Standup in 25 min."), DayPulse.lines(PulseInput(vitals = calm.copy(batteryPct = 12, charging = true), nextEvent = event)))
        assertEquals(
            listOf("12% battery, worth a charge.", "Next: Standup at 14:00."),
            DayPulse.lines(PulseInput(vitals = calm.copy(batteryPct = 12), nextEvent = NextEvent("Standup", 240, "14:00"))),
        )
    }

    @Test
    fun `a hot phone still gets its own line beside the joined one`() {
        val lines = DayPulse.lines(PulseInput(vitals = calm.copy(batteryPct = 12, hot = true), nextEvent = NextEvent("Standup", 25, "10:00")))
        assertEquals(listOf("Standup in 25 min, battery 12%.", "The phone is running hot."), lines)
    }
}
