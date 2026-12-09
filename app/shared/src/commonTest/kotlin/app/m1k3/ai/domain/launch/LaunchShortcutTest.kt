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
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — Settings and Look, M1K3 Home's own two; the
 * launcher file's pair is pinned as the first two. Confidence 0.85.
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
    fun `the launcher file's actions come first, unchanged`() {
        assertEquals(listOf("app.m1k3.action.TALK", "app.m1k3.action.ASK"), LaunchShortcut.entries.map { it.action }.take(2))
    }

    // Kev, 2026-12-06: "a settings button for M1K3 on the dash". M1K3 Home sends these two itself.
    @Test
    fun `M1K3 Home can open Settings and Look`() {
        assertEquals(LaunchShortcut.SETTINGS, LaunchShortcut.fromAction("app.m1k3.action.SETTINGS"))
        assertEquals(LaunchShortcut.LOOK, LaunchShortcut.fromAction("app.m1k3.action.LOOK"))
    }

    // Kev, 2026-12-09: "a button to start it from the launcher, or main chat ui". It opens the
    // recorder waiting: Record is still the person's to press, so no way in here opens a microphone.
    @Test
    fun `the recorder can be opened from M1K3 Home, and opening it records nothing`() {
        assertEquals(LaunchShortcut.RECORD, LaunchShortcut.fromAction("app.m1k3.action.RECORD"))
        assertEquals(false, LaunchShortcut.RECORD.opensAMicrophone)
    }

    @Test
    fun `only Talk through its own entry listens at once, whatever else is added`() {
        assertEquals(listOf(LaunchShortcut.TALK), LaunchShortcut.entries.filter { it.opensAMicrophone })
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

    // Added 2026-12-07 (Kev: "make M1K3 the default assistant on device ... push to talk would be
    // awesome"). The phone's assist trigger (hold power, the corner swipe) starts M1K3's own
    // assist entry, which carries Android's action, not one of M1K3's.

    @Test
    fun `the phone's assist trigger is Talk, and it listens at once`() {
        val shortcut = LaunchShortcut.from(action = "android.intent.action.ASSIST", component = LaunchShortcut.ASSIST_ENTRY)
        assertEquals(LaunchShortcut.TALK, shortcut)
        assertTrue(LaunchShortcut.listensAtOnce(component = LaunchShortcut.ASSIST_ENTRY))
    }

    @Test
    fun `the assist action sent anywhere but the assist entry is no shortcut`() {
        // MainActivity is exported: another app sending Android's assist action to it opens nothing.
        assertNull(LaunchShortcut.from(action = "android.intent.action.ASSIST", component = "app.m1k3.ai.assistant.MainActivity"))
        assertNull(LaunchShortcut.from(action = "android.intent.action.ASSIST", component = null))
    }

    @Test
    fun `the assist entry is Talk whatever action it is started with`() {
        // It is told by the entry alone: whatever action the system starts it with, it is Talk.
        assertEquals(LaunchShortcut.TALK, LaunchShortcut.from(action = "android.intent.action.VOICE_COMMAND", component = LaunchShortcut.ASSIST_ENTRY))
        assertEquals(LaunchShortcut.TALK, LaunchShortcut.from(action = null, component = LaunchShortcut.ASSIST_ENTRY))
    }

    @Test
    fun `M1K3's own actions are read as before`() {
        for (shortcut in LaunchShortcut.entries) {
            assertEquals(shortcut, LaunchShortcut.from(action = shortcut.action, component = "app.m1k3.ai.assistant.MainActivity"))
        }
        assertNull(LaunchShortcut.from(action = "android.intent.action.MAIN", component = "app.m1k3.ai.assistant.MainActivity"))
    }
}
