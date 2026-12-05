package app.m1k3.ai.domain.launch

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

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
}
