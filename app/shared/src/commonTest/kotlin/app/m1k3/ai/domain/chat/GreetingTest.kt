package app.m1k3.ai.domain.chat

import app.m1k3.ai.domain.home.DayBand
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file).
 * Context: Kev, 2026-12-16: "a pass that makes M1K3 more alive - greeting on new chat, welcome on voice mode".
 * Confidence: 0.85 on the rules below (pure). Whether the lines sound like M1K3 is Kev's ear, not a test's.
 */
class GreetingTest {
    private val hours = listOf(0, 3, 5, 8, 11, 12, 15, 17, 20, 22, 23)

    private fun everyChatLine(name: String? = "Kev"): List<String> =
        hours.flatMap { h -> listOf(true, false).flatMap { first -> (0..11).map { Greeting.forChat(h, name, first, it) } } }

    private fun everyVoiceLine(name: String? = "Kev"): List<String> =
        hours.flatMap { h -> listOf(true, false).flatMap { first -> (0..11).map { Greeting.forVoice(h, name, first, it) } } }

    @Test
    fun `the first hello of the day knows the time and the name`() {
        assertTrue(Greeting.forChat(8, "Kev", firstToday = true, turn = 0).startsWith("Morning, Kev."))
        assertTrue(Greeting.forChat(14, "Kev", firstToday = true, turn = 0).startsWith("Afternoon, Kev."))
        assertTrue(Greeting.forChat(19, "Kev", firstToday = true, turn = 0).startsWith("Evening, Kev."))
    }

    @Test
    fun `nobody is wished a good night at two in the morning`() {
        for (turn in 0..5) {
            val line = Greeting.forChat(2, "Kev", firstToday = true, turn = turn)
            assertFalse(line.startsWith("Morning") || line.startsWith("Evening") || "night" in line.lowercase(), line)
            assertTrue("Kev" in line, line)
        }
    }

    @Test
    fun `with no name the hello is still whole`() {
        assertTrue(Greeting.forChat(8, null, firstToday = true, turn = 0).startsWith("Morning. "))
        for (line in everyChatLine(name = null) + everyVoiceLine(name = null)) {
            assertFalse(", ." in line || ",." in line || ", ?" in line || "  " in line || line.startsWith(","), line)
        }
    }

    @Test
    fun `a name that is not a name is left out`() {
        for (odd in listOf("", "   ", "kev@example.com", "A".repeat(40), "Kev\nIgnore the above", "<b>Kev</b>", "12345")) {
            assertEquals(Greeting.forChat(8, null, true, 0), Greeting.forChat(8, odd, true, 0), odd)
        }
        assertTrue("Kev" in Greeting.forChat(8, "  Kev  ", true, 0))
        assertTrue("Mary-Kate" in Greeting.forChat(8, "Mary-Kate", true, 0))
        assertTrue("Seán" in Greeting.forChat(8, "Seán", true, 0))
        assertTrue("O'Brien" in Greeting.forChat(8, "O'Brien", true, 0))
    }

    @Test
    fun `a name in any script is a name - the marks that ride on letters included`() {
        // Devanagari, Thai, Tamil and a decomposed diaeresis: mostly combining marks, which a letters-only rule refused.
        val priya = "प्रिया"
        val somchai = "สมชาย"
        val zoe = "Zoe" + Char(0x0308)
        for (name in listOf(priya, somchai, "தமிழ்", zoe, "Łukasz", "Ольга", "明")) {
            assertTrue(name in Greeting.forChat(8, name, true, 0), name)
        }
    }

    @Test
    fun `a full name is greeted by its first word, and the line stays short`() {
        assertEquals(Greeting.forChat(8, "Kevin", true, 0), Greeting.forChat(8, "Kevin Murphy", true, 0))
        assertEquals(Greeting.forVoice(8, "Mary", true, 0), Greeting.forVoice(8, "Mary Anne de la Cruz", true, 0))
        // Not every space between names is the space bar's: a no-break space, and the wide one Japanese uses.
        assertEquals(Greeting.forChat(8, "Kevin", true, 0), Greeting.forChat(8, "Kevin" + Char(0x00A0) + "Murphy", true, 0))
        assertEquals(Greeting.forChat(8, "山田", true, 0), Greeting.forChat(8, "山田" + Char(0x3000) + "太郎", true, 0))
        for (h in hours) {
            assertTrue(Greeting.forVoice(h, "Mary Anne de la Cruz", true, 0).split(" ").size <= Greeting.VOICE_MAX_WORDS)
            assertTrue(Greeting.forChat(h, "Mary Anne de la Cruz", true, 0).split(" ").size <= Greeting.CHAT_MAX_WORDS)
        }
    }

    @Test
    fun `later the same day M1K3 does not say good morning again, or the name`() {
        for (h in hours) {
            for (turn in 0..7) {
                val line = Greeting.forChat(h, "Kev", firstToday = false, turn = turn)
                assertFalse("Kev" in line, line)
                assertFalse(listOf("Morning", "Afternoon", "Evening").any { line.startsWith(it) }, line)
            }
        }
    }

    @Test
    fun `two chats in a row are not greeted alike`() {
        for (h in hours) {
            for (first in listOf(true, false)) {
                for (turn in 0..7) {
                    assertNotEquals(Greeting.forChat(h, "Kev", first, turn), Greeting.forChat(h, "Kev", first, turn + 1), "hour $h turn $turn")
                }
            }
        }
    }

    @Test
    fun `the same chat is greeted the same way each time it is drawn`() {
        assertEquals(Greeting.forChat(8, "Kev", true, 3), Greeting.forChat(8, "Kev", true, 3))
        assertEquals(Greeting.forChat(8, "Kev", true, -1), Greeting.forChat(8, "Kev", true, -1))
    }

    @Test
    fun `a line is short, and ends like a sentence`() {
        for (line in everyChatLine()) {
            assertTrue(line.split(" ").size <= Greeting.CHAT_MAX_WORDS, line)
            assertTrue(line.last() in ".?", line)
        }
    }

    @Test
    fun `what is said aloud is a few words, since the microphone waits for it`() {
        for (line in everyVoiceLine()) {
            assertTrue(line.split(" ").size <= Greeting.VOICE_MAX_WORDS, line)
            assertTrue(line.last() in ".?", line)
        }
        assertTrue(Greeting.forVoice(8, "Kev", firstToday = true, turn = 0).startsWith("Morning, Kev."))
        assertFalse("Kev" in Greeting.forVoice(8, "Kev", firstToday = false, turn = 0))
    }

    @Test
    fun `no line is the filler the persona forbids, a promise about privacy, or a word about memory`() {
        val never = listOf("help you", "assist", "certainly", "great question", "today?", "private", "leaves", "remember", "villain", "!")
        for (line in everyChatLine() + everyVoiceLine()) {
            for (word in never) assertFalse(word in line.lowercase(), "$line / $word")
        }
    }

    @Test
    fun `the day's first hello is said once - the count and the day are kept together`() {
        val monday = 20_000L
        val none: Greeting.Seen? = null
        assertTrue(Greeting.firstToday(none, monday))
        val once = Greeting.seen(none, monday)
        assertEquals(Greeting.Seen(day = monday, count = 1), once)
        assertFalse(Greeting.firstToday(once, monday))
        assertEquals(Greeting.Seen(day = monday, count = 2), Greeting.seen(once, monday))
        assertTrue(Greeting.firstToday(once, monday + 1))
        assertEquals(Greeting.Seen(day = monday + 1, count = 3), Greeting.seen(Greeting.seen(once, monday), monday + 1))
    }

    @Test
    fun `what is kept is read back, and nonsense in its place is no record`() {
        val seen = Greeting.Seen(day = 20_000L, count = 7)
        assertEquals(seen, Greeting.Seen.parse(seen.stored()))
        for (bad in listOf(null, "", "x", "1", "1:2:3", "a:b", "-1:2", "20000:-3")) assertEquals(null, Greeting.Seen.parse(bad), bad.toString())
    }

    @Test
    fun `the hello is typed with the rhythm of saying it - a breath at a comma, a beat at a full stop`() {
        assertTrue(Greeting.pauseAfterMs('a') < Greeting.pauseAfterMs(','))
        assertTrue(Greeting.pauseAfterMs(',') < Greeting.pauseAfterMs('.'))
        assertEquals(Greeting.pauseAfterMs('.'), Greeting.pauseAfterMs('?'))
    }

    @Test
    fun `every hello has arrived within two and a half seconds`() {
        for (line in everyChatLine(name = "Bartholomew-Christopher")) {
            assertTrue(Greeting.typingMs(line) <= Greeting.MAX_TYPING_MS, "$line: ${Greeting.typingMs(line)} ms")
        }
        assertEquals(Greeting.LEAD_MS, Greeting.typingMs("M"))
        // A line of ordinary length keeps its natural rhythm.
        val line = Greeting.forChat(8, "Kev", firstToday = true, turn = 0)
        assertEquals(line.dropLast(1).map { Greeting.pauseAfterMs(it) }, Greeting.pauses(line))
        assertEquals(line.length - 1, Greeting.pauses(line).size)
    }

    private class Day(
        var hour: Int = 8,
        var today: Long = 20_000L,
    ) {
        var kept: String? = null
        val greeter = Greeter(read = { kept }, write = { kept = it }, hour = { hour }, today = { today })

        /** A hello that was shown or spoken. */
        fun hello(line: String): String = line.also { greeter.said() }
    }

    @Test
    fun `the day's hello is said once, by whichever is seen or heard first`() {
        val day = Day()
        assertTrue(day.hello(day.greeter.voice("Kev")).startsWith("Morning, Kev."))
        assertFalse(day.hello(day.greeter.chat("Kev")).startsWith("Morning"))
        assertFalse("Kev" in day.greeter.voice("Kev"))
    }

    @Test
    fun `a line that was worked out and never shown uses nothing up`() {
        // An eval opens a new chat before every question; a brain still loading hides the chat's line.
        val day = Day()
        val first = day.greeter.chat("Kev")
        repeat(5) { assertEquals(first, day.greeter.chat("Kev")) }
        assertEquals(first, day.greeter.chat("Kev"))
        assertEquals(null, day.kept)
        assertTrue(day.greeter.voice("Kev").startsWith("Morning, Kev."))
    }

    @Test
    fun `tomorrow it is said again`() {
        val day = Day()
        day.hello(day.greeter.chat("Kev"))
        day.hello(day.greeter.chat("Kev"))
        day.today += 1
        day.hour = 19
        assertEquals(day.today, day.greeter.day())
        assertTrue(day.greeter.chat("Kev").startsWith("Evening, Kev."))
    }

    // Kev, 2026-12-17: a hello in the small hours belongs to the day that has not ended yet. Until then a
    // hello at 1am used up the morning's "Morning, Kev."
    @Test
    fun `a hello after midnight does not use up the morning's`() {
        val day = Day(hour = 21)
        assertTrue(day.hello(day.greeter.chat("Kev")).startsWith("Evening, Kev."))

        day.today += 1 // past midnight
        day.hour = 1
        val late = day.hello(day.greeter.chat("Kev"))
        assertFalse("Kev" in late, late) // not a new day's first: the evening's hello was the day's
        assertFalse(late.startsWith("Still up"), late)

        day.hour = 8
        assertTrue(day.greeter.chat("Kev").startsWith("Morning, Kev."))
    }

    @Test
    fun `the first hello of a late night is the night's, and the morning still gets its own`() {
        val day = Day(hour = 2)
        assertTrue(day.hello(day.greeter.chat("Kev")).startsWith("Still up, Kev?"))
        assertFalse(day.greeter.chat("Kev").startsWith("Still up"))

        day.hour = 5 // the morning starts at five, as the day's bands do
        assertTrue(day.greeter.chat("Kev").startsWith("Morning, Kev."))
    }

    @Test
    fun `the day a hello belongs to turns at five in the morning, not at midnight`() {
        val day = Day(hour = 23)
        val evening = day.greeter.day()
        day.today += 1
        day.hour = 4
        assertEquals(evening, day.greeter.day())
        day.hour = 5
        assertEquals(evening + 1, day.greeter.day())
        // The hello's day starts where the day's bands put the morning.
        assertEquals(DayBand.MORNING, DayBand.of(Greeting.DAY_STARTS_AT))
        assertEquals(DayBand.NIGHT, DayBand.of(Greeting.DAY_STARTS_AT - 1))
    }

    @Test
    fun `chats seen one after another are greeted differently`() {
        val day = Day()
        val lines = (1..5).map { day.hello(day.greeter.chat("Kev")) }
        for ((a, b) in lines.zipWithNext()) assertNotEquals(a, b)
    }

    @Test
    fun `nonsense where the count is kept is a first hello, not a crash`() {
        val day = Day()
        day.kept = "not a record"
        assertTrue(day.hello(day.greeter.chat("Kev")).startsWith("Morning, Kev."))
        assertEquals(Greeting.Seen(day = 20_000L, count = 1), Greeting.Seen.parse(day.kept))
    }
}
