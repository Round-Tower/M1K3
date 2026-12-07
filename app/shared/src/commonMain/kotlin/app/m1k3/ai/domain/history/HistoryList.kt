package app.m1k3.ai.domain.history

/**
 * The Conversations list's pure parts: which day a chat sits under, the words on a row, and the
 * name of the file a chat is shared as. The screen draws; everything it says is decided here.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.8.
 * Context: Kev, 2026-12-07: "the chat history needs some work... the screens have likely drifted
 * from the past". The list was boxed cards with a caret, "1 hours ago", a "% match" on search
 * results and an Export button that printed the chat to the system log and shared nothing. Day
 * sections and the file's name are my design; the look follows Settings (#955).
 * Prior: none (new file).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 (pre-push review) — the days are parted by the
 * phone's real midnights ([DayStarts]), a search result from yesterday says so, and a row's menu
 * button names its chat. Confidence 0.85.
 */
object HistoryList {
    const val TITLE = "Conversations"
    const val SEARCH_HINT = "Search your chats"
    const val EMPTY = "No chats yet"
    const val EMPTY_DETAIL = "Every chat you have with M1K3 is kept here."
    const val NO_RESULTS = "Nothing found"
    const val NO_RESULTS_DETAIL = "Try another word."
    const val RESULTS = "Found in your chats"
    const val SHARE_TEXT = "Share as text"
    const val SHARE_JSON = "Share as JSON"
    const val DELETE = "Delete"
    const val DELETE_TITLE = "Delete this chat?"
    const val CANCEL = "Cancel"
    const val MORE = "More"

    const val DAY_MS = 86_400_000L

    /** The cut for the title's part of a file name: long enough to tell chats apart in a folder. */
    const val NAME_LIMIT = 40

    enum class Day(
        val title: String,
    ) {
        TODAY("Today"),
        YESTERDAY("Yesterday"),
        THIS_WEEK("This week"),
        EARLIER("Earlier"),
    }

    /**
     * The midnights that part the days, as the phone's own calendar gives them: the one that
     * began today, the one that began yesterday, and the one six days before today. Not counted
     * in hours: on the days the clocks change, a day is 23 or 25 hours long.
     */
    data class DayStarts(
        val today: Long,
        val yesterday: Long,
        val week: Long,
    ) {
        companion object {
            /** Days of exactly 24 hours: for tests, and for a zone whose clocks never change. */
            fun plain(today: Long) = DayStarts(today, today - DAY_MS, today - 6 * DAY_MS)
        }
    }

    /**
     * The day [at] sits under. A time after today's midnight is today, a future one included: a
     * clock that was set back must not hide a chat.
     */
    fun dayOf(
        at: Long,
        starts: DayStarts,
    ): Day =
        when {
            at >= starts.today -> Day.TODAY
            at >= starts.yesterday -> Day.YESTERDAY
            at >= starts.week -> Day.THIS_WEEK
            else -> Day.EARLIER
        }

    data class Section<T>(
        val day: Day,
        val rows: List<T>,
    )

    /** [rows] under their days, newest first, in day order; a day with nothing in it is left out. */
    fun <T> sections(
        rows: List<T>,
        starts: DayStarts,
        at: (T) -> Long,
    ): List<Section<T>> {
        val byDay = rows.sortedByDescending(at).groupBy { dayOf(at(it), starts) }
        return Day.entries.mapNotNull { day -> byDay[day]?.let { Section(day, it) } }
    }

    /** A row's second line: "12 messages · 14:05". [whenText] is the phone's own wording of the time. */
    fun detail(
        messages: Int,
        whenText: String,
    ): String = "${pluralizeMessages(messages)} · $whenText"

    /**
     * When a line a search found was said. Under a day's heading the time is enough; a result
     * has no heading, so yesterday's says so. [phoneText] is the phone's wording for that [day].
     */
    fun foundWhen(
        day: Day,
        phoneText: String,
    ): String = if (day == Day.YESTERDAY) "${Day.YESTERDAY.title}, $phoneText" else phoneText

    /** What a row's menu button is called for someone who cannot see which row it is on. */
    fun more(title: String?): String = "$MORE for ${title.toDisplayTitle()}"

    /** Who said a line a search found, in the words the chat uses. */
    fun speaker(role: String): String = if (role == "user") "You" else "M1K3"

    fun deleteBody(
        title: String?,
        messages: Int,
    ): String = "\"${title.toDisplayTitle()}\" and its ${pluralizeMessages(messages)} will be deleted. This can't be undone."

    private val notNameCharacters = Regex("[^a-z0-9]+")

    enum class Shape(
        val extension: String,
        val mimeType: String,
    ) {
        TEXT("md", "text/plain"),
        JSON("json", "application/json"),
    }

    /**
     * The file a chat is shared as. The title is the person's own first words, so only its letters
     * and digits are kept: nothing in it can name a folder or step out of the one it is written to.
     */
    fun fileName(
        title: String?,
        shape: Shape,
    ): String {
        val words =
            title
                ?.takeUnless { it == UNTITLED_CONVERSATION_TITLE }
                .orEmpty()
                .lowercase()
                .split(notNameCharacters)
                .filter { it.isNotEmpty() }
        val kept = mutableListOf<String>()
        var length = 0
        for (word in words) {
            val next = length + word.length + if (kept.isEmpty()) 0 else 1
            if (next > NAME_LIMIT) break
            kept += word
            length = next
        }
        val name = (listOf("m1k3", "chat") + kept).joinToString("-")
        return "$name.${shape.extension}"
    }
}
