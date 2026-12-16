package app.m1k3.ai.assistant.tools

import androidx.test.core.app.ApplicationProvider
import app.m1k3.ai.assistant.eval.EvalRehearsal
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-07
 * Prior: none (new file; from the pre-push review of the eval rehearsal).
 * Context: an eval run rehearses a tool by its category, and nothing else guards it. A new tool
 * that changes the phone, filed under a category that only reads, would run for real in a run.
 * This names the tools that do run for real, so adding one is a decision made here.
 * Confidence: 0.8.
 * Review: Kev + claude-fable-5.2, 2026-12-16 — the whole list is pinned too: the torch came out
 * (Kev: "isn't a real use case for an app like this"), and a tool is added or dropped here on purpose.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AndroidToolRegistryRehearsalTest {
    @Test
    fun `the tools an eval run really runs are the four that only read or search`() {
        val registry = AndroidToolRegistry(ApplicationProvider.getApplicationContext())

        val real = registry.getAllTools().filterNot { EvalRehearsal.changesThePhone(it.category) }.map { it.id }.toSet()

        assertEquals(setOf("get_battery_level", "get_current_time", "get_volume", "web_search"), real)
    }

    @Test
    fun `the phone's tools are these eleven - and the torch is not one`() {
        val registry = AndroidToolRegistry(ApplicationProvider.getApplicationContext())

        assertEquals(
            setOf(
                "get_battery_level", "get_current_time", "get_volume", "set_volume", "set_alarm", "set_timer",
                "open_camera", "open_browser", "open_settings", "open_maps", "web_search",
            ),
            registry.getAllTools().map { it.id }.toSet(),
        )
    }
}
