package app.m1k3.ai.domain.home

/** What a waiting notification is, as far as the system's own labels say. */
enum class NoteKind { PEOPLE, MAIL, EVENTS, UPDATES, QUIET }

/** The labels the sort reads. No title, no text. [app] is the app's name as shown. */
data class NoteSignal(
    val app: String,
    /** The notification's category ("msg", "email", "promo", …), if the app set one. */
    val category: String?,
    /** The system ranks it as a conversation. */
    val conversation: Boolean,
    /** The channel's importance, 0 (none) to 5 (max); 3 is the default. */
    val importance: Int,
)

data class Triage(
    private val byKind: Map<NoteKind, Waiting>,
) {
    fun of(kind: NoteKind): Waiting = byKind[kind] ?: Waiting(0, emptyList())

    val total: Int get() = byKind.values.sumOf { it.count }
}

/**
 * Sorts waiting notifications into people, events, updates and quiet ones, from the labels
 * the system already carries. People come first: a conversation or a message is someone
 * waiting; a promotion or a low-importance channel is not.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "notification summaries / classifications". ADR 0009's rule holds:
 * never a word of the notification. Confidence: 0.7 (apps label themselves unevenly).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — mail is its own kind, from the system's "email"
 * category (Kev: "notification, email, and location based" summaries on the launcher). It was
 * counted with updates. Confidence unchanged.
 */
object NotificationTriage {
    const val LOW_IMPORTANCE = 2

    /** Android's own category for a message that came by email (Notification.CATEGORY_EMAIL). */
    const val MAIL_CATEGORY = "email"

    private val people = setOf("msg", "call", "missed_call", "voicemail")
    private val events = setOf("event", "reminder", "alarm")
    private val noise = setOf("promo", "recommendation", "social")

    fun kind(note: NoteSignal): NoteKind =
        when {
            note.conversation || note.category in people -> NoteKind.PEOPLE
            // Mail the person has silenced stays with the quiet: their own setting outranks the label.
            note.category == MAIL_CATEGORY && note.importance > LOW_IMPORTANCE -> NoteKind.MAIL
            note.category in events -> NoteKind.EVENTS
            note.category in noise || note.importance <= LOW_IMPORTANCE -> NoteKind.QUIET
            else -> NoteKind.UPDATES
        }

    fun sort(notes: List<NoteSignal>): Triage =
        Triage(
            notes.groupBy(::kind).mapValues { (_, list) ->
                val apps = list.groupingBy { it.app }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
                Waiting(list.size, apps)
            },
        )

    /** The pulse's line: who is waiting first, then how much else. Null when nothing waits. */
    fun line(triage: Triage): String? {
        val people = triage.of(NoteKind.PEOPLE)
        val quiet = triage.of(NoteKind.QUIET).count
        val others = triage.total - people.count
        val names = people.apps.take(2).joinToString(", ")
        return when {
            triage.total == 0 -> null
            people.count > 0 && others > 0 -> "${people.count} from people ($names), $others more."
            people.count > 0 -> "${people.count} from people: $names."
            quiet == triage.total -> if (quiet == 1) "1 quiet one waiting." else "$quiet quiet ones waiting."
            else -> "$others waiting, none from people."
        }
    }
}
