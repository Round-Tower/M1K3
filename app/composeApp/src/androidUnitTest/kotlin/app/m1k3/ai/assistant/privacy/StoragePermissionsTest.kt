package app.m1k3.ai.assistant.privacy

import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-11
 * Prior: none (new file).
 * Context: the manifest asked for WRITE_EXTERNAL_STORAGE (to API 28) and READ_EXTERNAL_STORAGE (to
 * API 32) "for project file management", a feature that does not exist. Nothing reads or writes
 * shared storage: models, chats, logs and recordings are in the app's own folders, a document or
 * picture comes through the system's picker, a photo and a shared chat go through a FileProvider
 * over the cache, and the eval door reads the app's OWN external folder, which needs no permission.
 * No library asked for them either (the merge report named only our manifest). A permission the
 * app does not use is one a person is asked to trust for nothing, and one Play asks about.
 * Confidence: 0.8. The search was of the source and the merged manifest; no phone on Android 9
 * or 12 was tried after the removal.
 * What this test holds is OUR manifest only: a library that brought one of these in through the
 * merged manifest would pass it. A line that takes a library's permission OUT
 * (tools:node="remove") is the cure for that, so such a line is not counted as asking.
 */
class StoragePermissionsTest {
    private val android = "http://schemas.android.com/apk/res/android"
    private val tools = "http://schemas.android.com/tools"

    private fun asked(): List<String> {
        val manifest =
            DocumentBuilderFactory
                .newInstance()
                .apply { isNamespaceAware = true }
                .newDocumentBuilder()
                .parse(File("src/androidMain/AndroidManifest.xml"))
                .documentElement
        return listOf("uses-permission", "uses-permission-sdk-23").flatMap { tag ->
            val found = manifest.getElementsByTagName(tag)
            (0 until found.length)
                .map { found.item(it) as Element }
                .filter { it.getAttributeNS(tools, "node") != "remove" }
                .map { it.getAttributeNS(android, "name") }
        }
    }

    @Test
    fun `the app asks for no access to shared storage`() {
        val shared = asked().filter { it.contains("EXTERNAL_STORAGE") || it.contains("READ_MEDIA") || it.contains("MEDIA_LOCATION") }
        assertEquals(emptyList(), shared)
    }
}
