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
     * The day [at] sits under, given the midnight that began today. A time after that midnight is
     * today, a future one included: a clock that was set back must not hide a chat.
     */
    fun dayOf(
        at: Long,
        startOfToday: Long,
    ): Day =
        when {
            at >= startOfToday -> Day.TODAY
            at >= startOfToday - DAY_MS -> Day.YESTERDAY
            at >= startOfToday - 6 * DAY_MS -> Day.THIS_WEEK
            else -> Day.EARLIER
        }

    data class Section<T>(
        val day: Day,
        val rows: List<T>,
    )

    /** [rows] under their days, newest first, in day order; a day with nothing in it is left out. */
    fun <T> sections(
        rows: List<T>,
        startOfToday: Long,
        at: (T) -> Long,
    ): List<Section<T>> {
        val byDay = rows.sortedByDescending(at).groupBy { dayOf(at(it), startOfToday) }
        return Day.entries.mapNotNull { day -> byDay[day]?.let { Section(day, it) } }
    }

    /** A row's second line: "12 messages · 14:05". [whenText] is the phone's own wording of the time. */
    fun detail(
        messages: Int,
        whenText: String,
    ): String = "${pluralizeMessages(messages)} · $whenText"

    /** Who said a line a search found, in the words the chat uses. */
    fun speaker(role: String): String = if (role == "user") "You" else "M1K3"

    fun deleteBody(
        title: String?,
        messages: Int,
    ): String = "\"${title.toDisplayTitle()}\" and its ${pluralizeMessages(messages)} will be deleted. This can't be undone."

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
                .split(Regex("[^a-z0-9]+"))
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
