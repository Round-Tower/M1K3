package app.m1k3.ai.assistant.privacy

import app.m1k3.ai.domain.launch.LaunchShortcut
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-07
 * Prior: none (new file).
 * Context: Kev, 2026-12-07: "make M1K3 the default assistant on device ... push to talk". The
 * phone's assist trigger opens voice mode listening, through an entry of its own. Android only
 * offers an app as the assistant when that entry is exported (seen on the emulator, Android 16:
 * a private one "does not qualify for the role"), and an exported entry that opens the
 * microphone is one any app could start. So it is exported AND held behind a permission only
 * the system has. These pin both halves, and that no other way in listens at once.
 * Confidence: 0.8 for the manifest as written. That a non-system start is refused was seen on
 * the emulator ("Permission Denial ... requires android.permission.BIND_VOICE_INTERACTION").
 * Review: Kev + claude-opus-5-6, 2026-12-31 — the recorder's service is a short one too, for writing with no microphone.
 */
class MicrophoneEntriesTest {
    private val android = "http://schemas.android.com/apk/res/android"

    private val application: Element =
        DocumentBuilderFactory
            .newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(File("src/androidMain/AndroidManifest.xml"))
            .documentElement
            .getElementsByTagName("application")
            .item(0) as Element

    private fun entries(): List<Element> =
        listOf("activity", "activity-alias").flatMap { tag ->
            val found = application.getElementsByTagName(tag)
            (0 until found.length).map { found.item(it) as Element }
        }

    private fun Element.attr(name: String): String = getAttributeNS(android, name)

    /** A name that starts with a dot is relative to the app's code namespace. */
    private fun Element.className(): String = attr("name").let { if (it.startsWith(".")) "app.m1k3.ai.assistant$it" else it }

    private fun Element.actions(): List<String> {
        val found = getElementsByTagName("action")
        return (0 until found.length).map { (found.item(it) as Element).attr("name") }
    }

    private fun entry(className: String): Element = entries().single { it.className() == className }

    @Test
    fun `the assist entry is exported, as Android requires of an assistant, and only the system may start it`() {
        val assist = entry(LaunchShortcut.ASSIST_ENTRY)
        assertEquals("true", assist.attr("exported"))
        assertEquals("android.permission.BIND_VOICE_INTERACTION", assist.attr("permission"))
        assertEquals(listOf("android.intent.action.ASSIST"), assist.actions())
        assertEquals(".MainActivity", assist.attr("targetActivity"))
    }

    @Test
    fun `every way in that opens the microphone at once is private or held behind a system permission`() {
        val listening = entries().filter { LaunchShortcut.listensAtOnce(it.className()) }
        assertEquals(setOf(LaunchShortcut.TALK_ENTRY, LaunchShortcut.ASSIST_ENTRY), listening.map { it.className() }.toSet())
        for (way in listening) {
            val private = way.attr("exported") == "false"
            val systemOnly = way.attr("permission") == "android.permission.BIND_VOICE_INTERACTION"
            assertTrue(private || systemOnly, "${way.className()} can be started by any app and listens at once")
        }
    }

    // The recorder's card (ADR 0013, decision 2 as revised 2026-12-09): the service that keeps a
    // recording going out of sight. Another app must not be able to start it or press its Stop.
    @Test
    fun `the recorder's service is private, and is declared as a microphone service`() {
        val found = application.getElementsByTagName("service")
        val service =
            (0 until found.length)
                .map { found.item(it) as Element }
                .single { it.className() == "app.m1k3.ai.assistant.recorder.RecorderService" }
        assertEquals("false", service.attr("exported"))
        // The short service is for writing down with no microphone in it (ADR 0016).
        assertEquals("microphone|shortService", service.attr("foregroundServiceType"))
        assertEquals(0, service.getElementsByTagName("intent-filter").length)
    }

    @Test
    fun `nothing else answers the phone's assist action`() {
        val answering = entries().filter { "android.intent.action.ASSIST" in it.actions() }.map { it.className() }
        assertEquals(listOf(LaunchShortcut.ASSIST_ENTRY), answering)
    }
}
