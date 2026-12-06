package app.m1k3.ai.domain.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "would love notification summaries / classifications". The sort uses
 * only what the system already labels (the category, whether it is a conversation, the channel's
 * importance): never a title or a word of the notification.
 * Confidence: 0.7 (apps label themselves unevenly; the Pixel will show where it is wrong).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 (polish pass) — mail is its own kind unless its
 * channel is silenced or it is a conversation; the older cases follow it there.
 */
class NotificationTriageTest {
    private fun note(
        app: String,
        category: String? = null,
        conversation: Boolean = false,
        importance: Int = 3,
    ) = NoteSignal(app, category, conversation, importance)

    @Test
    fun `messages, calls and conversations are people`() {
        assertEquals(NoteKind.PEOPLE, NotificationTriage.kind(note("Messages", "msg")))
        assertEquals(NoteKind.PEOPLE, NotificationTriage.kind(note("Phone", "missed_call")))
        assertEquals(NoteKind.PEOPLE, NotificationTriage.kind(note("Signal", conversation = true, importance = 2)))
    }

    @Test
    fun `events, promotions and the rest each have a place`() {
        assertEquals(NoteKind.EVENTS, NotificationTriage.kind(note("Calendar", "reminder")))
        assertEquals(NoteKind.QUIET, NotificationTriage.kind(note("Shop", "promo")))
        assertEquals(NoteKind.QUIET, NotificationTriage.kind(note("Photos", importance = 2)))
        // Mail is its own kind (Kev, 2026-12-06: "notification, email, and location based" summaries).
        assertEquals(NoteKind.MAIL, NotificationTriage.kind(note("Gmail", "email")))
        // Mail from a channel the person has silenced stays quiet (pre-push review, 2026-12-06).
        assertEquals(NoteKind.QUIET, NotificationTriage.kind(note("Gmail", "email", importance = 2)))
        // A mail app that marks a thread as a conversation is still someone waiting.
        assertEquals(NoteKind.PEOPLE, NotificationTriage.kind(note("Gmail", "email", conversation = true)))
        assertEquals(NoteKind.UPDATES, NotificationTriage.kind(note("Bank")))
    }

    @Test
    fun `a sort counts each kind and names its apps, busiest first`() {
        val triage =
            NotificationTriage.sort(
                listOf(note("WhatsApp", "msg"), note("Messages", "msg"), note("WhatsApp", "msg"), note("Gmail", "email"), note("Shop", "promo")),
            )
        assertEquals(Waiting(3, listOf("WhatsApp", "Messages")), triage.of(NoteKind.PEOPLE))
        assertEquals(Waiting(1, listOf("Gmail")), triage.of(NoteKind.MAIL))
        assertEquals(Waiting(0, emptyList()), triage.of(NoteKind.UPDATES))
        assertEquals(Waiting(0, emptyList()), triage.of(NoteKind.EVENTS))
        assertEquals(5, triage.total)
    }

    @Test
    fun `the line leads with people`() {
        val both = NotificationTriage.sort(listOf(note("WhatsApp", "msg"), note("Messages", "msg"), note("Gmail", "email"), note("Shop", "promo")))
        assertEquals("2 from people (WhatsApp, Messages), 2 more.", NotificationTriage.line(both))
        assertEquals("1 from people: Messages.", NotificationTriage.line(NotificationTriage.sort(listOf(note("Messages", "msg")))))
    }

    @Test
    fun `with nobody waiting the line says so, and noise is called quiet`() {
        assertEquals("2 waiting, none from people.", NotificationTriage.line(NotificationTriage.sort(listOf(note("Gmail", "email"), note("Shop", "promo")))))
        assertEquals("1 quiet one waiting.", NotificationTriage.line(NotificationTriage.sort(listOf(note("Shop", "promo")))))
        assertEquals("3 quiet ones waiting.", NotificationTriage.line(NotificationTriage.sort(List(3) { note("Shop", "promo") })))
        assertNull(NotificationTriage.line(NotificationTriage.sort(emptyList())))
    }
}
