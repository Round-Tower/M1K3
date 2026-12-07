package app.m1k3.ai.assistant.history

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.m1k3.ai.domain.history.HistoryList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * The copy of a chat that is handed to the share sheet: where it is written, that there is only
 * ever one, and that it can be taken away.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.8. Written after ChatShare, not before
 * it (the share was first proved on the emulator). The share sheet itself is not tested here:
 * the test runner has no manifest, so no FileProvider; the sheet and its one file were read on the
 * emulator. Prior: none (new file).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ChatShareTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val folder = File(context.cacheDir, "shared-chats")

    @Test
    fun `the copy is written into the one folder the provider hands out`() {
        val file = ChatShare.write(context, "Name one planet.", HistoryList.Shape.TEXT, "# Name one planet.\n")

        assertEquals(folder.canonicalFile, file.parentFile?.canonicalFile)
        assertEquals("m1k3-chat-name-one-planet.md", file.name)
        assertEquals("# Name one planet.\n", file.readText())
    }

    @Test
    fun `a title that names another folder is still written here`() {
        val file = ChatShare.write(context, "../../databases/m1k3.db", HistoryList.Shape.JSON, "{}")

        assertEquals(folder.canonicalFile, file.canonicalFile.parentFile)
    }

    @Test
    fun `there is only ever one copy - a new share replaces the last`() {
        ChatShare.write(context, "First chat", HistoryList.Shape.TEXT, "one")
        ChatShare.write(context, "Second chat", HistoryList.Shape.JSON, "two")

        assertEquals(listOf("m1k3-chat-second-chat.json"), folder.list()?.toList())
    }

    @Test
    fun `clearing takes every copy away - and is safe when there is none`() {
        ChatShare.clear(context)
        ChatShare.write(context, "A chat", HistoryList.Shape.TEXT, "text")

        ChatShare.clear(context)

        assertTrue(folder.list().isNullOrEmpty())
    }
}
