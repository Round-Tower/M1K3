package app.m1k3.ai.domain.tools.services

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * [ToolAsk] and [ClockAsk] on a set written without sight of the code
 * (docs/evals/2026-12-15-tool-asks): 90 asks of a tool with what was said, and 90 messages that
 * only mention the same things. The even-numbered half was read and tuned on; the odd-numbered
 * half was kept unread and is the score. A wrong read ACTS, so the bar for the messages that
 * are not asks is none read at all, in both halves.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-15. Prior: none (new file). Confidence 0.7: invented
 * messages, typed not spoken.
 */
class ToolAskBlindSetTest {
    private fun file(name: String) = Json.parseToJsonElement(File("../docs/evals/2026-12-15-tool-asks/$name").readText()).jsonObject

    private val blind = file("blind-set.json")

    /** A second, larger set by another hand, with harder near-misses: all of it read and tuned on. */
    private val tuning = file("tuning-set.json")

    private data class Ask(
        val say: String,
        val tool: String,
        val args: Map<String, String>,
    )

    private fun asks(
        half: Int?,
        set: JsonObject = blind,
    ): List<Ask> =
        set["asks"]!!.jsonArray.filterIndexed { i, _ -> half == null || i % 2 == half }.map {
            val o = it.jsonObject
            Ask(o["say"]!!.jsonPrimitive.content, o["tool"]!!.jsonPrimitive.content, (o["args"] as? JsonObject).orEmpty().mapValues { (_, v) -> v.jsonPrimitive.content.lowercase() })
        }

    private fun notAsks(
        half: Int?,
        set: JsonObject = blind,
    ): List<String> = set["not_asks"]!!.jsonArray.filterIndexed { i, _ -> half == null || i % 2 == half }.map { it.jsonPrimitive.content }

    /** The read of a message: [ToolAsk]'s, or the clock's own rule. */
    private fun read(say: String): ToolAsk.Read? = ToolAsk.read(say) ?: if (ClockAsk.asks(say)) ToolAsk.Read("get_current_time", reads = true) else null

    private fun seconds(args: Map<String, String>): Double = (args["hours"]?.toDouble() ?: 0.0) * 3600 + (args["minutes"]?.toDouble() ?: 0.0) * 60 + (args["seconds"]?.toDouble() ?: 0.0)

    private fun site(url: String?): String? = url?.lowercase()?.removePrefix("https://")?.removePrefix("http://")?.removePrefix("www.")?.trimEnd('/')

    /** Whether [read] is the tool and the arguments a careful person heard in [ask]. */
    private fun right(
        ask: Ask,
        read: ToolAsk.Read?,
    ): Boolean {
        if (read == null || read.toolId != ask.tool) return false
        val said = read.arguments
        return when (ask.tool) {
            "set_timer" -> seconds(said) == seconds(ask.args) && said["message"] == ask.args["message"]
            "set_alarm" -> said["hour"] == ask.args["hour"] && (said["minute"] ?: "0") == (ask.args["minute"] ?: "0") && said["message"] == ask.args["message"]
            "open_browser" -> site(said["url"]) == site(ask.args["url"])
            else -> said == ask.args
        }
    }

    private fun score(
        half: Int?,
        set: JsonObject = blind,
    ): Triple<List<String>, List<String>, List<String>> {
        val asks = asks(half, set)
        val missed = asks.filter { read(it.say) == null }.map { it.say }
        val wrong = asks.filter { a -> read(a.say).let { it != null && !right(a, it) } }.map { "${it.say} -> ${read(it.say)}" }
        val acted = notAsks(half, set).filter { read(it) != null }.map { "$it -> ${read(it)}" }
        return Triple(missed, wrong, acted)
    }

    @Test
    fun `the half that was read - every ask it reads is read right, and nothing else is read`() {
        val (missed, wrong, acted) = score(half = 0)
        println("TOOL-ASK dev missed ${missed.size}/45: $missed")
        println("TOOL-ASK dev wrong ${wrong.size}: $wrong")
        println("TOOL-ASK dev acted ${acted.size}/45: $acted")
        assertEquals(emptyList(), wrong)
        assertEquals(emptyList(), acted)
        assertTrue(missed.size <= DEV_MISSED_MAX, "missed ${missed.size}")
    }

    @Test
    fun `the tuning set - nothing read wrong and nothing acted on`() {
        val (missed, wrong, acted) = score(half = null, set = tuning)
        println("TOOL-ASK tuning missed ${missed.size}/200:\n  " + missed.joinToString("\n  "))
        println("TOOL-ASK tuning wrong ${wrong.size}:\n  " + wrong.joinToString("\n  "))
        println("TOOL-ASK tuning acted ${acted.size}/150:\n  " + acted.joinToString("\n  "))
        assertEquals(emptyList(), wrong)
        assertEquals(emptyList(), acted)
        assertTrue(missed.size <= TUNING_MISSED_MAX, "missed ${missed.size}")
    }

    // An order that could not be read gets a stock line ("nothing was changed"), never an action:
    // how many of the asks [ToolAsk.read] misses are caught that way, and how many messages that
    // are not asks get the stock line by mistake.
    @Test
    fun `an order that is not read is at least known for one, and chat is not taken for an order`() {
        val missed = asks(null, tuning).filter { read(it.say) == null }
        val caught = missed.filter { ToolAsk.unreadOrder(it.say) }
        val mistaken = (notAsks(null, tuning) + notAsks(0)).filter { ToolAsk.unreadOrder(it) }
        val heldMistaken = notAsks(1).count { ToolAsk.unreadOrder(it) }
        println("TOOL-ASK unread caught ${caught.size}/${missed.size}: ${caught.map { it.say }}")
        println("TOOL-ASK unread mistaken ${mistaken.size}/195 (read), $heldMistaken/45 (unread half): $mistaken")
        assertTrue(mistaken.size <= UNREAD_MISTAKEN_MAX, "mistaken ${mistaken.size}")
        assertTrue(heldMistaken <= UNREAD_MISTAKEN_MAX, "mistaken on the unread half $heldMistaken")
    }

    @Test
    fun `the half kept unread - the score`() {
        val (missed, wrong, acted) = score(half = 1)
        // Counts only: the messages stay unread so the half can score a later change too.
        println("TOOL-ASK held missed ${missed.size}/45, wrong ${wrong.size}, acted ${acted.size}/45")
        assertTrue(wrong.size <= HELD_WRONG_MAX, "wrong ${wrong.size}")
        assertTrue(acted.size <= HELD_ACTED_MAX, "acted ${acted.size}")
        assertTrue(missed.size <= HELD_MISSED_MAX, "missed ${missed.size}")
    }

    private companion object {
        const val UNREAD_MISTAKEN_MAX = 0
        const val DEV_MISSED_MAX = 0
        const val TUNING_MISSED_MAX = 13
        const val HELD_MISSED_MAX = 7
        const val HELD_WRONG_MAX = 0
        const val HELD_ACTED_MAX = 0
    }
}
