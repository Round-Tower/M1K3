package app.m1k3.ai.domain.home

/** What a line of the brief is about. */
enum class BriefKind { PEOPLE, MAIL, REST, PLACE }

/** One line of the home's brief. [lit] marks the line that wants the eye: someone waiting. */
data class BriefLine(
    val kind: BriefKind,
    val text: String,
    val lit: Boolean = false,
)

/**
 * M1K3 Home's brief: a few plain lines on what is waiting and where the day has been, written
 * from templates out of what the senses already read (no model: it is on screen at once).
 * People first, then mail, then everything else on one line, then the day's places.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file). It takes the place of the row of count chips.
 * Context: Kev, 2026-12-06: "would love notification, email, and location based intelligence
 * summarise appearing on the laucher". ADR 0009 holds: no title or word of a notification is
 * read, and a place goes only by the name it was given.
 * Confidence: 0.65 (what a line should say is a first pass; richer lines would need the sender or
 * the subject, which the rule above forbids until Kev says otherwise).
 */
object HomeBrief {
    const val MAX_LINES = 3

    /**
     * What "Brief me" asks M1K3. It borrows the words of the facts block's own header
     * (TurnFacts.HEADER: "What the phone shows right now"), so a small brain reads the facts it
     * was handed. On the emulator's Mini, 2026-12-06, three asks each: this wording gave a brief
     * every time; "Brief me: what is waiting for me, and how is my day going?" called the clock
     * tool once and said nothing else. Three asks is a look, not an eval, and Mini still gets
     * details wrong (it said "no charging" of a charging phone).
     */
    const val ASK = "Summarise what the phone shows right now, in two short sentences."

    fun lines(
        triage: Triage?,
        placeLine: String?,
        max: Int = MAX_LINES,
    ): List<BriefLine> {
        val all =
            buildList {
                if (triage != null) {
                    people(triage.of(NoteKind.PEOPLE))?.let(::add)
                    mail(triage.of(NoteKind.MAIL))?.let(::add)
                    rest(triage)?.let(::add)
                }
                placeLine?.takeIf { it.isNotBlank() }?.let { add(BriefLine(BriefKind.PLACE, it)) }
            }
        // With no room the quiet line gives way first. After that the order decides: at two lines
        // people and mail stay and the place goes.
        val fitted = if (all.size > max) all.filterNot { it.kind == BriefKind.REST } else all
        return fitted.take(max)
    }

    // A count of notifications, not of people: three from one person is still three.
    private fun people(waiting: Waiting): BriefLine? {
        if (waiting.count == 0) return null
        val from = waiting.apps.take(2).joinToString(", ")
        return BriefLine(BriefKind.PEOPLE, "${waiting.count} from people" + if (from.isEmpty()) "" else " · $from", lit = true)
    }

    private fun mail(waiting: Waiting): BriefLine? {
        if (waiting.count == 0) return null
        val count = if (waiting.count == 1) "1 email" else "${waiting.count} emails"
        val where = waiting.apps.take(2).joinToString(" and ")
        return BriefLine(BriefKind.MAIL, if (where.isEmpty()) count else "$count in $where")
    }

    private fun rest(triage: Triage): BriefLine? {
        val parts =
            buildList {
                triage.of(NoteKind.EVENTS).count.takeIf { it > 0 }?.let { add(if (it == 1) "1 event" else "$it events") }
                triage.of(NoteKind.UPDATES).count.takeIf { it > 0 }?.let { add(if (it == 1) "1 update" else "$it updates") }
                triage.of(NoteKind.QUIET).count.takeIf { it > 0 }?.let { add("$it quiet") }
            }
        return if (parts.isEmpty()) null else BriefLine(BriefKind.REST, parts.joinToString(", "))
    }
}

/**
 * The named places the phone has been seen at today, in order. Ids only (a place's name is read
 * when the line is written, so a renamed place reads right and a forgotten one is not spoken of),
 * at most [MAX], and only for one day: [current] empties it once the day has turned or the place
 * sense stops reading. An id is the place's own coarse cell (about 2 km, Places), which the
 * home's file already keeps for each named place; the trail adds the order, not a finer position.
 *
 * It is a record of where the home was OPENED, not of where the phone went: a place the phone
 * passed through with the home shut is not in it. So the line names places and never times.
 */
data class PlaceTrail(
    val epochDay: Long,
    val ids: List<String>,
) {
    companion object {
        const val MAX = 6
        val EMPTY = PlaceTrail(0L, emptyList())

        fun visit(
            trail: PlaceTrail,
            id: String,
            epochDay: Long,
        ): PlaceTrail {
            val today = if (trail.epochDay == epochDay) trail.ids else emptyList()
            return PlaceTrail(epochDay, if (today.lastOrNull() == id) today else (today + id).takeLast(MAX))
        }

        /**
         * What may still be kept of [trail] on [today]: nothing once the day has turned or the place
         * sense no longer reads (switched off in M1K3, or its permission taken away in the phone's
         * settings). The home stores what this returns, so yesterday's trail does not sit on disk.
         */
        fun current(
            trail: PlaceTrail,
            today: Long,
            placeReads: Boolean,
        ): PlaceTrail = if (placeReads && trail.epochDay == today) trail else EMPTY

        fun encode(trail: PlaceTrail): String = "${trail.epochDay}|${trail.ids.joinToString(",")}"

        fun decode(text: String?): PlaceTrail {
            val parts = text?.split('|') ?: return EMPTY
            val day = parts.firstOrNull()?.toLongOrNull()
            // Anything that is not "<day>|<ids>" is no trail at all.
            if (parts.size != 2 || day == null) return EMPTY
            return PlaceTrail(day, parts[1].split(',').filter { it.isNotBlank() }.takeLast(MAX))
        }

        /** "Today: Work, then Home." once the day has two named places to speak of; else null. */
        fun says(
            trail: PlaceTrail,
            today: Long,
            nameOf: (String) -> String?,
        ): String? {
            if (trail.epochDay != today) return null
            val names = mutableListOf<String>()
            for (name in trail.ids.mapNotNull(nameOf)) if (names.lastOrNull() != name) names += name
            if (names.size < 2) return null
            return "Today: ${names.dropLast(1).joinToString(", ")}, then ${names.last()}."
        }
    }
}
