package app.m1k3.ai.assistant.privacy

import app.m1k3.ai.domain.launch.SharedIn
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-16
 * Prior: none (new file; the manifest reading follows MicrophoneEntriesTest).
 * Context: Kev, 2026-12-16: "any new android apis you think would add to the application". "Ask M1K3" in
 * the menu over a text selection (Android's PROCESS_TEXT). These pin what the manifest offers: one entry,
 * for plain text, named for what it does, on the activity that already takes shared text.
 * Confidence: 0.8 for the manifest as written. What Android shows in the menu is a phone check.
 */
class SelectionEntryTest {
    private val android = "http://schemas.android.com/apk/res/android"

    private fun parse(path: String): Element =
        DocumentBuilderFactory
            .newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(File(path))
            .documentElement

    private val application: Element = parse("src/androidMain/AndroidManifest.xml").getElementsByTagName("application").item(0) as Element

    private fun Element.children(tag: String): List<Element> {
        val found = getElementsByTagName(tag)
        return (0 until found.length).map { found.item(it) as Element }
    }

    private fun Element.attr(name: String): String = getAttributeNS(android, name)

    /** Every intent filter that takes a text selection, with the component it sits on. */
    private fun selectionFilters(): List<Pair<Element, Element>> =
        listOf("activity", "activity-alias", "service", "receiver")
            .flatMap { application.children(it) }
            .flatMap { component -> component.children("intent-filter").map { component to it } }
            .filter { (_, filter) -> filter.children("action").any { it.attr("name") == SharedIn.PROCESS_TEXT } }

    @Test
    fun `one entry takes a text selection, and it is the activity that takes shared text`() {
        val (component, _) = selectionFilters().single()
        assertEquals(".MainActivity", component.attr("name"))
        assertEquals("true", component.attr("exported")) // Android starts it from the other app
        val shares = component.children("intent-filter").filter { f -> f.children("action").any { it.attr("name") == SharedIn.SEND } }
        assertEquals(1, shares.size)
    }

    @Test
    fun `it is offered for plain text only, and does nothing else`() {
        val (_, filter) = selectionFilters().single()
        assertEquals(listOf(SharedIn.PROCESS_TEXT), filter.children("action").map { it.attr("name") })
        assertEquals(listOf("android.intent.category.DEFAULT"), filter.children("category").map { it.attr("name") })
        assertEquals(listOf(SharedIn.PLAIN_TEXT), filter.children("data").map { it.attr("mimeType") })
    }

    @Test
    fun `the menu says what it does`() {
        val (_, filter) = selectionFilters().single()
        assertEquals("@string/selection_ask", filter.attr("label"))
        val label = parse("src/androidMain/res/values/strings.xml").children("string").single { it.getAttribute("name") == "selection_ask" }
        assertEquals("Ask M1K3", label.textContent)
        assertTrue(label.textContent.length <= 20, "a menu entry is a couple of words")
    }
}
