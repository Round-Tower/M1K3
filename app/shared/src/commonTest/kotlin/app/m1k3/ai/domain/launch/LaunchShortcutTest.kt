package app.m1k3.ai.domain.launch

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file).
 * Context: Kev's goal: "Launcher Support". A long press on M1K3's icon offers Talk (voice mode) and
 * Ask (the chat with the keyboard up). The actions are named in res/xml/shortcuts.xml, so a rename
 * here must be made there too.
 * Confidence: 0.85.
 */
class LaunchShortcutTest {
    @Test
    fun `each shortcut is found by its intent action`() {
        assertEquals(LaunchShortcut.TALK, LaunchShortcut.fromAction("app.m1k3.action.TALK"))
        assertEquals(LaunchShortcut.ASK, LaunchShortcut.fromAction("app.m1k3.action.ASK"))
    }

    @Test
    fun `an ordinary launch or a share is no shortcut`() {
        assertNull(LaunchShortcut.fromAction("android.intent.action.MAIN"))
        assertNull(LaunchShortcut.fromAction("android.intent.action.SEND"))
        assertNull(LaunchShortcut.fromAction(null))
    }

    @Test
    fun `the actions are the ones the launcher file names`() {
        assertEquals(listOf("app.m1k3.action.TALK", "app.m1k3.action.ASK"), LaunchShortcut.entries.map { it.action })
    }

    @Test
    fun `talk listens at once only through M1K3's private entry`() {
        // Security and review passes, 2026-12-05: MainActivity is exported, so any app in front could
        // send Talk, and a referrer can be faked. The shortcut opens a non-exported alias that only
        // the launcher (acting as M1K3) can start; anything else opens voice mode paused.
        assertTrue(LaunchShortcut.listensAtOnce(component = LaunchShortcut.TALK_ENTRY))
        assertFalse(LaunchShortcut.listensAtOnce(component = "app.m1k3.ai.assistant.MainActivity"))
        assertFalse(LaunchShortcut.listensAtOnce(component = null))
    }
}
