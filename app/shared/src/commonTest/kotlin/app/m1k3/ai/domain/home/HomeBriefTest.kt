package app.m1k3.ai.domain.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "would love notification, email, and location based intelligence
 * summarise appearing on the laucher". The brief is a few plain lines from what the senses already
 * read: who is waiting, the mail, the rest, and where the day has been. ADR 0009's rules hold:
 * never a word of a notification, a place only by the name it was given.
 * Confidence: 0.7 (the wording is a first pass for the Pixel to judge).
 */
class HomeBriefTest {
    private fun triage(vararg notes: NoteSignal) = NotificationTriage.sort(notes.toList())

    private fun note(
        app: String,
        category: String? = null,
        conversation: Boolean = false,
        importance: Int = 3,
    ) = NoteSignal(app, category, conversation, importance)

    @Test
    fun `people come first and are the lit line, with the apps they wrote in`() {
        val lines = HomeBrief.lines(triage(note("Messages", "msg"), note("Messages", "msg"), note("Signal", conversation = true)), placeLine = null)

        assertEquals(BriefKind.PEOPLE, lines.first().kind)
        assertEquals("3 from people · Messages, Signal", lines.first().text)
        assertTrue(lines.first().lit)
    }

    @Test
    fun `mail has its own line and names where it is`() {
        assertEquals("1 email in Gmail", HomeBrief.lines(triage(note("Gmail", "email")), null).single().text)
        val two = HomeBrief.lines(triage(note("Gmail", "email"), note("Gmail", "email"), note("Outlook", "email")), null).single()
        assertEquals(BriefKind.MAIL, two.kind)
        assertEquals("3 emails in Gmail and Outlook", two.text)
        assertEquals(false, two.lit)
    }

    @Test
    fun `everything else shares one quiet line`() {
        val lines = HomeBrief.lines(triage(note("Calendar", "reminder"), note("Bank"), note("Bank"), note("Shop", "promo")), null)

        assertEquals(listOf(BriefLine(BriefKind.REST, "1 event, 2 updates, 1 quiet")), lines)
    }

    @Test
    fun `the place line closes the brief`() {
        val lines = HomeBrief.lines(triage(note("Gmail", "email")), placeLine = "Today: Work, then Home.")

        assertEquals(listOf(BriefKind.MAIL, BriefKind.PLACE), lines.map { it.kind })
        assertEquals("Today: Work, then Home.", lines.last().text)
    }

    @Test
    fun `with no room the quiet line goes first, never people, mail or the place`() {
        val busy = triage(note("Messages", "msg"), note("Gmail", "email"), note("Bank"))

        assertEquals(
            listOf(BriefKind.PEOPLE, BriefKind.MAIL, BriefKind.PLACE),
            HomeBrief.lines(busy, placeLine = "Today: Work, then Home.", max = 3).map { it.kind },
        )
        assertEquals(listOf(BriefKind.PEOPLE, BriefKind.MAIL), HomeBrief.lines(busy, placeLine = "Today: Work, then Home.", max = 2).map { it.kind })
    }

    @Test
    fun `nothing waiting and nowhere to speak of is no brief`() {
        assertEquals(emptyList(), HomeBrief.lines(null, null))
        assertEquals(emptyList(), HomeBrief.lines(triage(), null))
        assertEquals(emptyList(), HomeBrief.lines(null, placeLine = "   "))
    }

    @Test
    fun `one line of room goes to people, and none shows nothing`() {
        val busy = triage(note("Messages", "msg"), note("Gmail", "email"), note("Bank"))

        assertEquals(listOf(BriefKind.PEOPLE), HomeBrief.lines(busy, "Today: Work, then Home.", max = 1).map { it.kind })
        assertEquals(emptyList(), HomeBrief.lines(busy, "Today: Work, then Home.", max = 0))
    }

    @Test
    fun `brief me asks in the words of the facts block's own header`() {
        // The small brain reads the facts when the ask names them as the header does (HomeBrief.ASK).
        assertTrue(TurnFacts.HEADER.startsWith("What the phone shows right now"), TurnFacts.HEADER)
        assertTrue(HomeBrief.ASK.contains("what the phone shows right now"), HomeBrief.ASK)
    }

    // ---- The day's places ----

    @Test
    fun `the trail keeps the day's named places in order, without repeats in a row`() {
        var trail = PlaceTrail.EMPTY
        for (id in listOf("work", "work", "gym", "home", "home")) trail = PlaceTrail.visit(trail, id, epochDay = 100)

        assertEquals(listOf("work", "gym", "home"), trail.ids)
        assertEquals(100, trail.epochDay)
    }

    @Test
    fun `a new day starts a new trail`() {
        val yesterday = PlaceTrail.visit(PlaceTrail.visit(PlaceTrail.EMPTY, "work", 100), "home", 100)

        assertEquals(listOf("home"), PlaceTrail.visit(yesterday, "home", epochDay = 101).ids)
        // Read on a later day without a visit, yesterday's trail says nothing about today.
        assertNull(PlaceTrail.says(yesterday, today = 101) { it })
    }

    @Test
    fun `nothing of the trail is kept once the day turns or the place sense stops reading`() {
        val today = PlaceTrail.visit(PlaceTrail.visit(PlaceTrail.EMPTY, "work", 100), "home", 100)

        assertEquals(today, PlaceTrail.current(today, today = 100, placeReads = true))
        assertEquals(PlaceTrail.EMPTY, PlaceTrail.current(today, today = 101, placeReads = true))
        assertEquals(PlaceTrail.EMPTY, PlaceTrail.current(today, today = 100, placeReads = false))
        // A clock set back is another day too.
        assertEquals(PlaceTrail.EMPTY, PlaceTrail.current(today, today = 99, placeReads = true))
    }

    @Test
    fun `the trail is short, and survives being written down`() {
        var trail = PlaceTrail.EMPTY
        repeat(20) { trail = PlaceTrail.visit(trail, "p$it", 100) }

        assertEquals(PlaceTrail.MAX, trail.ids.size)
        assertEquals("p19", trail.ids.last())
        assertEquals(trail, PlaceTrail.decode(PlaceTrail.encode(trail)))
        assertEquals(PlaceTrail.EMPTY, PlaceTrail.decode(null))
        assertEquals(PlaceTrail.EMPTY, PlaceTrail.decode("not a trail"))
        assertEquals(PlaceTrail.EMPTY, PlaceTrail.decode("100|a|b"))
        assertEquals(listOf("a", "b"), PlaceTrail.decode("100|a,,b,").ids)
    }

    @Test
    fun `the trail speaks once the day has been to two places, by their names`() {
        val names = mapOf("w" to "Work", "g" to "Gym", "h" to "Home")
        fun trail(vararg ids: String) = ids.fold(PlaceTrail.EMPTY) { t, id -> PlaceTrail.visit(t, id, 100) }

        assertNull(PlaceTrail.says(trail("h"), today = 100, names::get))
        assertEquals("Today: Work, then Home.", PlaceTrail.says(trail("w", "h"), 100, names::get))
        assertEquals("Today: Work, Gym, then Home.", PlaceTrail.says(trail("w", "g", "h"), 100, names::get))
        // A place since forgotten has no name, and is not spoken of.
        assertNull(PlaceTrail.says(trail("gone", "h"), 100, names::get))
        assertEquals("Today: Work, then Home.", PlaceTrail.says(trail("w", "gone", "h"), 100, names::get))
        // Back where the day began reads as a return, not a repeat.
        assertEquals("Today: Home, Work, then Home.", PlaceTrail.says(trail("h", "w", "h"), 100, names::get))
    }
}
