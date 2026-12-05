package app.m1k3.ai.assistant.applog

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file).
 * Context: Kev: "logs on Android into a file for easy sharing and debugging". The file is real
 * here (a temp folder), so the turn-over and the delete are tested on a disk, not on a fake.
 * Confidence: 0.85.
 */
class LogFileStoreTest {
    private val dir: File = Files.createTempDirectory("m1k3-logs").toFile()

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun read(store: LogFileStore): String = ByteArrayOutputStream().also { store.writeTo(it) }.toString(Charsets.UTF_8)

    @Test
    fun `lines are kept in the order they were written`() {
        val store = LogFileStore(dir)

        store.append("one")
        store.append("two")

        assertEquals("one\ntwo\n", read(store))
    }

    @Test
    fun `the folder is made when the first line arrives`() {
        val nested = File(dir, "not/yet/here")

        LogFileStore(nested).append("hello")

        assertTrue(File(nested, "m1k3.log").isFile)
    }

    @Test
    fun `a full file turns over and the older lines are still read first`() {
        val store = LogFileStore(dir, maxBytesPerFile = 20)

        store.append("aaaaaaaaaaaa") // 13 bytes with its newline
        store.append("bbbbbbbbbbbb") // would pass 20: the first file turns over

        assertEquals("aaaaaaaaaaaa\nbbbbbbbbbbbb\n", read(store))
        assertEquals(setOf("m1k3.log", "m1k3.1.log"), dir.list().orEmpty().toSet())
    }

    @Test
    fun `only two files are ever kept, so the oldest lines go`() {
        val store = LogFileStore(dir, maxBytesPerFile = 20)

        store.append("aaaaaaaaaaaa")
        store.append("bbbbbbbbbbbb")
        store.append("cccccccccccc")

        assertEquals("bbbbbbbbbbbb\ncccccccccccc\n", read(store))
        assertEquals(2, dir.list().orEmpty().size)
    }

    @Test
    fun `deleting the log leaves nothing behind`() {
        val store = LogFileStore(dir, maxBytesPerFile = 20)
        store.append("aaaaaaaaaaaa")
        store.append("bbbbbbbbbbbb")

        store.clear()

        assertEquals("", read(store))
        assertEquals(0L, store.sizeBytes())
        assertFalse(File(dir, "m1k3.log").exists())
        assertFalse(File(dir, "m1k3.1.log").exists())
    }

    @Test
    fun `reading a log that was never written gives nothing, not an error`() {
        assertEquals("", read(LogFileStore(File(dir, "empty"))))
    }

    @Test
    fun `the size counts both files`() {
        val store = LogFileStore(dir, maxBytesPerFile = 20)
        store.append("aaaaaaaaaaaa")
        store.append("bbbbbbbbbbbb")

        assertEquals(26L, store.sizeBytes())
    }
}
