package app.m1k3.ai.domain.applog

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file).
 * Context: Kev, 2026-12-05: "Can we also [put] logs on Android into a file for easy sharing and
 * debugging?" These pin what a line looks like, when the file turns over, what the shared file
 * says about itself, and that keeping a log is a choice.
 * Confidence: 0.85.
 */
class AppLogRulesTest {
    @Test
    fun `a line reads like logcat with time, level, tag and message`() {
        assertEquals(
            "12-05 14:03:22.123 I/EarconPlayer: tick played",
            LogFormat.line("12-05 14:03:22.123", LogLevel.INFO, "EarconPlayer", "tick played"),
        )
    }

    @Test
    fun `a failure's stack follows its line`() {
        val line = LogFormat.line("12-05 14:03:22.123", LogLevel.ERROR, "Crash", "Uncaught on main", "java.lang.IllegalStateException: no\n\tat A.b(A.kt:1)\n")

        assertEquals("12-05 14:03:22.123 E/Crash: Uncaught on main\njava.lang.IllegalStateException: no\n\tat A.b(A.kt:1)", line)
    }

    @Test
    fun `every level has its own letter`() {
        assertEquals(listOf('V', 'D', 'I', 'W', 'E'), LogLevel.entries.map { it.letter })
    }

    @Test
    fun `the file turns over when the next line would pass the cap`() {
        assertFalse(LogRetention.shouldRotate(currentBytes = 900, incomingBytes = 100, maxBytes = 1000))
        assertTrue(LogRetention.shouldRotate(currentBytes = 901, incomingBytes = 100, maxBytes = 1000))
    }

    @Test
    fun `an empty file never turns over, however long the line`() {
        // One line longer than the cap must still be written somewhere.
        assertFalse(LogRetention.shouldRotate(currentBytes = 0, incomingBytes = 5000, maxBytes = 1000))
    }

    @Test
    fun `two files of a megabyte are the most that is kept`() {
        assertEquals(1_048_576L, LogRetention.MAX_BYTES_PER_FILE)
        assertEquals(2, LogRetention.FILES_KEPT)
    }

    @Test
    fun `the shared file is named for when it was made`() {
        assertEquals("m1k3-log-20261205-140322.txt", LogReport.fileName("20261205-140322"))
    }

    @Test
    fun `the shared file opens by saying what it is and what it may hold`() {
        val header =
            LogReport.header(
                appVersion = "1.2.1",
                debugBuild = true,
                device = "Pixel 9a",
                androidVersion = "16",
                writtenAt = "2026-12-05 14:03",
                keepingLog = true,
            )

        assertTrue("M1K3 for Android 1.2.1 (debug)" in header, header)
        assertTrue("Pixel 9a, Android 16" in header, header)
        assertTrue("2026-12-05 14:03" in header, header)
        assertTrue("parts of your chats" in header, "the reader is told before they send it on: $header")
    }

    @Test
    fun `the header says so when no log was being kept`() {
        val header = LogReport.header("1.2.1", debugBuild = false, device = "Pixel 9a", androidVersion = "16", writtenAt = "now", keepingLog = false)

        assertTrue("(release)" in header, header)
        assertTrue("Keeping a log was off" in header, header)
    }

    @Test
    fun `keeping a log is on for a debug build and off for a release one, until the person says`() {
        assertTrue(LogSettings.defaultOn(debugBuild = true))
        assertFalse(LogSettings.defaultOn(debugBuild = false))
        assertEquals("keep_log_file", LogSettings.PREF_KEY)
    }

    @Test
    fun `the words in Settings warn that a log can hold chat text and is never sent by itself`() {
        assertTrue("parts of your chats" in LogSettings.KEEP_FOOTER)
        assertTrue("Nothing is sent" in LogSettings.KEEP_FOOTER)
        assertTrue("Read it before you send it" in LogSettings.SHARE_DETAIL)
    }

    @Test
    fun `a release build's log keeps info and above, a debug build's keeps everything`() {
        // Review pass, 2026-12-05 (Kev + claude-opus-5.5): the app's Logger runs at Verbose in every
        // build (its BuildConfig.DEBUG is a constant true), so a release log held debug lines.
        assertFalse(LogSettings.keepsLine(LogLevel.DEBUG, debugBuild = false))
        assertFalse(LogSettings.keepsLine(LogLevel.VERBOSE, debugBuild = false))
        assertTrue(LogSettings.keepsLine(LogLevel.INFO, debugBuild = false))
        assertTrue(LogSettings.keepsLine(LogLevel.ERROR, debugBuild = false))
        assertTrue(LogLevel.entries.all { LogSettings.keepsLine(it, debugBuild = true) })
    }
}
