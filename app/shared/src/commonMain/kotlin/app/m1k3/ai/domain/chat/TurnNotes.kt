package app.m1k3.ai.domain.chat

/**
 * What the chat says around an answer: what M1K3 did to get it ("Searched the web"), a tool
 * turn's own answer, and which of the person's documents it read. Plain words: a tool's id and a
 * document's id are M1K3's wiring, and neither is ever shown (design doctrine, principle 7).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07
 * Prior: none (new file).
 * Context: Kev, 2026-12-07, with a screenshot from his Pixel: "sources and tool turns need UI
 * updates in line with our recent changes". The chat showed a boxed "Web Search" with an emoji
 * tick, the sources as bare lines, a tool turn's answer as "get_battery_level: Battery is at
 * 100%", and a "1 fact" chip that opened to two raw document ids.
 * Confidence: 0.75. The words are mine; Kev has not read them on the phone.
 */
object TurnNotes {
    /** A tool that ran this turn, and whether it worked. */
    data class Ran(
        val toolId: String,
        val ok: Boolean,
    )

    // What each of the phone's tools did, as (done, doing, the verb for "couldn't ...").
    private val words: Map<String, Triple<String, String, String>> =
        mapOf(
            "web_search" to Triple("Searched the web", "Searching the web…", "search the web"),
            "get_battery_level" to Triple("Checked the battery", "Checking the battery…", "check the battery"),
            "get_current_time" to Triple("Checked the time", "Checking the time…", "check the time"),
            "get_volume" to Triple("Checked the volume", "Checking the volume…", "check the volume"),
            "set_volume" to Triple("Changed the volume", "Changing the volume…", "change the volume"),
            "toggle_flashlight" to Triple("Switched the torch", "Switching the torch…", "switch the torch"),
            "open_camera" to Triple("Opened the camera", "Opening the camera…", "open the camera"),
            "open_browser" to Triple("Opened the browser", "Opening the browser…", "open the browser"),
            "open_settings" to Triple("Opened Settings", "Opening Settings…", "open Settings"),
            "open_maps" to Triple("Opened Maps", "Opening Maps…", "open Maps"),
            "set_alarm" to Triple("Set an alarm", "Setting an alarm…", "set an alarm"),
            "set_timer" to Triple("Set a timer", "Setting a timer…", "set a timer"),
        )

    private fun plain(toolId: String): String = toolId.replace('_', ' ').trim()

    /** A tool with no words of its own yet: still words, never an id. */
    fun fallback(toolId: String): String = "Used ${plain(toolId)}"

    fun did(toolId: String): String = words[toolId]?.first ?: fallback(toolId)

    fun doing(toolId: String?): String = toolId?.let { words[it]?.second } ?: "Working…"

    fun failed(toolId: String): String = "Couldn't ${words[toolId]?.third ?: "use ${plain(toolId)}"}"

    /** The one line over an answer for everything that ran; null when nothing did. */
    fun line(ran: List<Ran>): String? =
        when {
            ran.isEmpty() -> null
            ran.size == 1 -> if (ran[0].ok) did(ran[0].toolId) else failed(ran[0].toolId)
            ran.size == 2 && ran.all { it.ok } -> did(ran[0].toolId) + ", " + did(ran[1].toolId).replaceFirstChar { it.lowercase() }
            else -> {
                val bad = ran.count { !it.ok }
                "Did ${ran.size} things" + if (bad > 0) ", $bad didn't work" else ""
            }
        }

    /** A tool turn's answer: what each tool said, a line each, without the id that ran. One that said nothing adds no line. */
    fun answer(results: List<Pair<String, String>>): String = results.map { it.second.trim() }.filter { it.isNotEmpty() }.joinToString("\n")

    /**
     * What a failed tool adds to the answer: a plain sentence. The error's own text ("Execution
     * failed: java.lang.SecurityException...", "Tool 'x' not found") is M1K3's wiring, and the
     * answer is saved and read aloud.
     */
    fun failedAnswer(toolId: String): String = failed(toolId) + "."

    private const val NAMED = 3
    private const val TITLE_MAX = 32
    private val notPrintable = Regex("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]+")

    private fun title(raw: String): String {
        val flat = raw.replace(notPrintable, " ").replace(Regex("\\s+"), " ").trim()
        return if (flat.length <= TITLE_MAX) flat else flat.take(TITLE_MAX - 1).trimEnd() + "…"
    }

    /**
     * The line under an answer that read the person's documents: their titles, three at most,
     * then a count. [untitled] counts documents that have no title to show. Null when it read none.
     */
    fun documents(
        titles: List<String>,
        untitled: Int = 0,
    ): String? {
        val shown = titles.map(::title)
        val named = shown.filter { it.isNotEmpty() }.distinct()
        // A title with nothing to show (blank, or only invisible characters) is a document all the same.
        val unnamed = untitled.coerceAtLeast(0) + shown.count { it.isEmpty() }
        return when {
            named.isEmpty() && unnamed == 0 -> null
            named.isEmpty() -> "From $unnamed of your documents"
            else -> {
                val more = (named.size - NAMED).coerceAtLeast(0) + unnamed
                "From your documents: " + named.take(NAMED).joinToString(", ") + if (more > 0) " and $more more" else ""
            }
        }
    }

    private val id = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")

    /** Whether a saved sources line is the ids older chats kept, not words. */
    fun looksLikeIds(saved: String): Boolean = saved.split(';', '\n').map { it.trim() }.filter { it.isNotEmpty() }.let { parts -> parts.isNotEmpty() && parts.all(id::matches) }

    /** What to show for a saved sources line: the line, or a count when it is old ids. Null for nothing. */
    fun shown(saved: String?): String? {
        val text = saved?.trim().orEmpty()
        if (text.isEmpty()) return null
        if (!looksLikeIds(text)) return text
        val count = text.split(';', '\n').count { it.isNotBlank() }
        return if (count == 1) "From 1 of your documents" else "From $count of your documents"
    }
}
