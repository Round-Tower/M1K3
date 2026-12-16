package app.m1k3.ai.domain.tools.services

import app.m1k3.ai.domain.tools.Tool
import app.m1k3.ai.domain.tools.ToolCategory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ToolAskTest {
    private fun read(say: String) = ToolAsk.read(say)

    @Test
    fun `a plain command is read with what was said`() {
        assertEquals(ToolAsk.Read("set_timer", mapOf("minutes" to "5")), read("Set a timer for 5 minutes"))
        assertEquals(ToolAsk.Read("set_timer", mapOf("hours" to "1", "minutes" to "30")), read("timer for an hour and a half please"))
        assertEquals(ToolAsk.Read("set_timer", mapOf("minutes" to "10", "message" to "pasta")), read("start a ten minute timer called pasta"))
        assertEquals(ToolAsk.Read("set_alarm", mapOf("hour" to "7", "minute" to "0")), read("set an alarm for 7am"))
        assertEquals(ToolAsk.Read("set_alarm", mapOf("hour" to "20", "minute" to "50")), read("set an alarm for ten to nine tonight"))
        assertEquals(ToolAsk.Read("set_alarm", mapOf("hour" to "19", "minute" to "30")), read("alarm at 19:30"))
        assertEquals(ToolAsk.Read("toggle_flashlight", mapOf("enable" to "true")), read("I can't see a thing, put the torch on"))
        assertEquals(ToolAsk.Read("toggle_flashlight", mapOf("enable" to "false")), read("can you switch off the flashlight?"))
        assertEquals(ToolAsk.Read("set_volume", mapOf("level" to "0", "stream" to "ring")), read("mute the ringer"))
        assertEquals(ToolAsk.Read("set_volume", mapOf("level" to "100", "stream" to "alarm")), read("set my alarm volume to max so I actually wake up"))
        assertEquals(ToolAsk.Read("open_settings", mapOf("section" to "wifi")), read("open the wi-fi settings"))
        assertEquals(ToolAsk.Read("open_maps", mapOf("destination" to "dublin airport")), read("directions to Dublin Airport"))
        assertEquals(ToolAsk.Read("open_browser", mapOf("url" to "rte.ie")), read("open rte.ie"))
        assertEquals(ToolAsk.Read("open_camera"), read("open the camera"))
    }

    // From the review of the first cut, 2026-12-15: each of these acted, and acted wrong.
    @Test
    fun `what is said beside a command can take it back, so it is heard`() {
        for (say in listOf(
            "set a timer for 5 minutes, no wait 10",
            "set a timer for 5 minutes. Actually make that 10.",
            "turn on the torch, actually turn it off",
            "when it's dark, turn on the torch",
            "in case it gets dark, turn on the torch",
            "Dad, turn on the torch",
        )) {
            assertNull(read(say), say)
        }
        // A reason is not a taking back.
        assertEquals(ToolAsk.Read("toggle_flashlight", mapOf("enable" to "true")), read("I can't see a thing, put the torch on"))
        assertEquals(ToolAsk.Read("set_timer", mapOf("minutes" to "10")), read("timer 10 min, thanks"))
    }

    @Test
    fun `an alarm that is ringing is not a volume, and night is not afternoon`() {
        assertNull(read("mute the alarm"))
        assertNull(read("silence the alarm"))
        assertEquals(ToolAsk.Read("set_volume", mapOf("level" to "0", "stream" to "alarm")), read("mute the alarm volume"))
        assertEquals(ToolAsk.Read("set_alarm", mapOf("hour" to "0", "minute" to "0")), read("set an alarm for 12 tonight"))
        assertEquals(ToolAsk.Read("set_alarm", mapOf("hour" to "0", "minute" to "30")), read("alarm for half 12 tonight"))
        assertEquals(ToolAsk.Read("set_alarm", mapOf("hour" to "23", "minute" to "45")), read("alarm for quarter to 12 tonight"))
        assertEquals(ToolAsk.Read("set_alarm", mapOf("hour" to "3", "minute" to "0")), read("set an alarm for 3 at night"))
        assertEquals(ToolAsk.Read("set_alarm", mapOf("hour" to "23", "minute" to "0")), read("set an alarm for 11 tonight"))
        assertEquals(ToolAsk.Read("set_alarm", mapOf("hour" to "0", "minute" to "0")), read("set an alarm for 12am"))
        assertEquals(ToolAsk.Read("set_alarm", mapOf("hour" to "12", "minute" to "0")), read("set an alarm for 12pm"))
    }

    @Test
    fun `a change by so much is not a change to so much, and a file is not a site`() {
        assertNull(read("turn the volume down 10"))
        assertNull(read("volume up 20"))
        assertEquals(ToolAsk.Read("set_volume", mapOf("level" to "10")), read("turn the volume down to 10"))
        assertNull(read("open readme.md"))
        assertNull(read("open build.gradle"))
        assertEquals(ToolAsk.Read("open_browser", mapOf("url" to "example.com/Report")), read("open example.com/Report"))
        assertNull(read("take me to the next song"))
        assertNull(read("get me to the point"))
        assertEquals(ToolAsk.Read("open_maps", mapOf("destination" to "airport")), read("directions to the airport avoiding tolls"))
    }

    @Test
    fun `a reading is read as one`() {
        assertEquals(ToolAsk.Read("get_battery_level", reads = true), read("what's my battery at?"))
        assertEquals(ToolAsk.Read("get_volume", mapOf("stream" to "media"), reads = true), read("what's my media volume at"))
    }

    @Test
    fun `a mention, a question, a refusal or a story is not an ask`() {
        for (say in listOf(
            "how many lumens is a phone flashlight",
            "how long should I set a timer for rice",
            "don't turn the torch on",
            "my alarm at 7 didn't go off",
            "I set a timer for 20 minutes earlier",
            "she said \"turn on the torch\" and I laughed",
            "should I set an alarm for 6am or 7am",
            "do pharmacies open on sundays in ireland",
            "what's the formula for the volume of a sphere",
            "why do phone batteries get worse over time",
            "set an alarm for half seven",
            "turn the volume up",
            "set a timer",
            "is the torch on?",
            "write a poem about a flashlight",
            "turn on the torch and set a timer for 5 minutes",
        )) {
            assertNull(read(say), say)
        }
    }

    @Test
    fun `an answer stands only when it says the reading`() {
        val reading = "Battery is at 73% (charging)"
        assertTrue(Readings.agrees("You're on 73% and charging.", reading))
        assertFalse(Readings.agrees("The battery is full, just like I always say.", reading))
        assertFalse(Readings.agrees("You're at 100%.", reading))
        assertEquals(reading, Readings.settle("You're at 100%.", reading))
        assertEquals("It's 10:25 PM.", Readings.settle("It's 10:25 PM.", "Current time: Tuesday, December 15, 2026 at 10:25 PM"))
        assertTrue(Readings.ask(reading, "what's my battery at").startsWith(Readings.HEAD))
    }

    @Test
    fun `an order that cannot be read is still known for an order`() {
        assertTrue(ToolAsk.unreadOrder("set a timer for 6 minutes the eggs are on"))
        assertTrue(ToolAsk.unreadOrder("put the flashlight on the power's gone out"))
        // Read: not unread.
        assertFalse(ToolAsk.unreadOrder("set a timer for 6 minutes"))
        // Not orders.
        assertFalse(ToolAsk.unreadOrder("create a countdown timer component for my compose app"))
        assertFalse(ToolAsk.unreadOrder("add a bluetooth scan to my app"))
        for (say in listOf("don't turn the volume up", "I had the volume set to 30 the whole flight", "give me a fun fact about alarm clocks", "can you set a timer on a gas hob or is that only electric ones", "what's a good alarm sound", "the camera on this thing is class")) {
            assertFalse(ToolAsk.unreadOrder(say), say)
        }
        assertTrue(ToolAsk.unread("set it").endsWith(ToolAsk.UNREAD))
    }

    // Kev, 2026-12-16: the torch "isn't a real use case for an app like this". It is left to
    // the phone; an ask for it is still read, so it can be answered plainly.
    @Test
    fun `what is left to the phone has a line of its own, and what M1K3 does has none`() {
        assertTrue("torch" in ToolAsk.leftToThePhone("toggle_flashlight")!!)
        for (kept in listOf("set_timer", "set_alarm", "set_volume", "get_volume", "open_camera", "open_maps", "open_settings", "open_browser", "get_battery_level", "get_current_time", "web_search")) {
            assertNull(ToolAsk.leftToThePhone(kept), kept)
        }
    }

    @Test
    fun `a message says which of those things it names`() {
        assertEquals(listOf("toggle_flashlight"), ToolAsk.leftThings("crank the torch right up"))
        assertEquals(listOf("toggle_flashlight"), ToolAsk.leftThings("Flashlight on max!"))
        assertEquals(emptyList(), ToolAsk.leftThings("set a timer for the eggs"))
        assertEquals(emptyList(), ToolAsk.leftThings("a torchlight procession tonight"))
    }

    // Pre-push review, 2026-12-16: two commands in one message were answered with the torch's line alone.
    @Test
    fun `a message that also names something M1K3 does is not the torch's alone`() {
        assertEquals(emptyList(), ToolAsk.leftThings("set a timer for 10 minutes and turn the torch on", alone = true))
        assertEquals(emptyList(), ToolAsk.leftThings("open the camera so I can use the torch", alone = true))
        assertEquals(listOf("toggle_flashlight"), ToolAsk.leftThings("crank the torch right up", alone = true))
        assertEquals(listOf("toggle_flashlight"), ToolAsk.leftThings("set a timer for 10 minutes and turn the torch on"))
    }

    @Test
    fun `the brain is told what it cannot do when a message names it - and nothing for a tool M1K3 has`() {
        val noted = ToolAsk.leftNote("ok I'm back inside you can turn the flashlight off", "toggle_flashlight")
        assertTrue(noted.startsWith("ok I'm back inside you can turn the flashlight off\n\n(Note for you: you can't switch this phone's torch"))
        assertEquals("set a timer", ToolAsk.leftNote("set a timer", "set_timer"))
    }

    @Test
    fun `a reading that is only taken when plainly asked for is named`() {
        assertTrue(ToolAsk.onlyWhenAsked("get_volume"))
        assertFalse(ToolAsk.onlyWhenAsked("get_battery_level"))
        assertFalse(ToolAsk.onlyWhenAsked("get_current_time"))
    }

    // ADR 0014: no brain is handed a tool that changes the phone. The rule lived in the turn pipeline.
    @Test
    fun `a brain is offered a tool only if it changes nothing, or asks first, and is not a reading kept for a plain ask`() {
        fun tool(
            id: String,
            category: ToolCategory,
            confirms: Boolean = false,
        ) = Tool(id = id, name = id, description = "", parameters = emptyList(), category = category, requiresConfirmation = confirms)
        for (category in ToolCategory.entries) {
            val offered = ToolAsk.offeredToABrain(tool("some_tool", category))
            assertEquals(!category.changesThePhone, offered, category.name)
            assertTrue(ToolAsk.offeredToABrain(tool("some_tool", category, confirms = true)), "${category.name}, asking first")
        }
        val reading = ToolCategory.entries.first { !it.changesThePhone }
        assertTrue(ToolAsk.onlyWhenAsked("get_volume"))
        assertFalse(ToolAsk.offeredToABrain(tool("get_volume", reading)))
    }
}
