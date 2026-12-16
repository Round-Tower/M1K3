package app.m1k3.ai.domain.memory

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * [MemoryPick.forTurn] on a set written without sight of the code
 * (docs/evals/2026-12-16-memory-asks/blind-set.json): 60 asks for a suggestion for the person's
 * own life that never say "I" or "my", and 80 messages about the world, 20 of which open with
 * the same asking words ("suggest a name for a function"). The even-numbered half was read and
 * tuned on; the odd-numbered half is the score and is counted, never read.
 *
 * One memory is kept that shares no word with any of them, so only the rule is scored.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file). Confidence 0.6: invented
 * messages, and two of them were named in the set-writer's report before the halves were split.
 * Review: Kev + claude-fable-5.2, 2026-12-16 (pre-push review) — the rule was made narrower ("what
 * should" took in "What should the timeout be for a TCP socket?"), at the cost of one ask on each
 * half ("what should be done with a free afternoon tomorrow" on the read half): 29 of 30 and 27 of 30.
 */
class MemoryAsksBlindSetTest {
    private val set = Json.parseToJsonElement(File("../docs/evals/2026-12-16-memory-asks/blind-set.json").readText()).jsonObject
    private val memories = listOf(KeptMemory("k1", "I'm vegetarian", 1L))

    private fun half(
        name: String,
        half: Int,
    ): List<String> = set[name]!!.jsonArray.filterIndexed { i, _ -> i % 2 == half }.map { it.jsonPrimitive.content }

    private fun carries(said: String) = MemoryPick.forTurn(memories, said).isNotEmpty()

    @Test
    fun `the half that was read - asks for oneself carry, the world does not`() {
        val missed = half("for_me", DEV).filterNot { carries(it) }
        val carried = half("world", DEV).filter { carries(it) }
        println("memory asks, read half: missed ${missed.size}/${half("for_me", DEV).size} $missed; carried ${carried.size}/${half("world", DEV).size} $carried")
        assertTrue(missed.size <= DEV_MISSED_MAX, "missed: $missed")
        assertTrue(carried.size <= DEV_CARRIED_MAX, "carried: $carried")
    }

    @Test
    fun `the half kept unread - counted, never listed`() {
        val missed = half("for_me", HELD).count { !carries(it) }
        val carried = half("world", HELD).count { carries(it) }
        println("memory asks, unread half: missed $missed/${half("for_me", HELD).size}; carried $carried/${half("world", HELD).size}")
        assertTrue(missed <= HELD_MISSED_MAX, "missed $missed")
        assertTrue(carried <= HELD_CARRIED_MAX, "carried $carried")
    }

    private companion object {
        const val DEV = 0
        const val HELD = 1
        const val DEV_MISSED_MAX = 1
        const val DEV_CARRIED_MAX = 0
        const val HELD_MISSED_MAX = 3
        const val HELD_CARRIED_MAX = 1
    }
}
