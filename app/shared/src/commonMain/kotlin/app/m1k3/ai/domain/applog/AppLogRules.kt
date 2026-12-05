package app.m1k3.ai.domain.applog

/*
 * The rules for M1K3's log file: what a line looks like, when the file turns
 * over, what a shared copy says about itself, and the words Settings uses.
 * Pure, so they are tested without a phone; the file itself is the app's
 * `LogFileStore`.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file).
 * Context: Kev, 2026-12-05: "Can we also [put] logs on Android into a file for
 * easy sharing and debugging?"
 * Mine, not Kev's: that keeping a log is a switch (on in a debug build, off in
 * a release one), because a log can hold chat text and the chats themselves
 * are kept encrypted; the 2 MB ceiling; and every word on screen.
 * Confidence: 0.75.
 */

enum class LogLevel(
    val letter: Char,
) {
    VERBOSE('V'),
    DEBUG('D'),
    INFO('I'),
    WARN('W'),
    ERROR('E'),
}

object LogFormat {
    /** One line as logcat would print it, with a failure's stack on the lines after it. */
    fun line(
        time: String,
        level: LogLevel,
        tag: String,
        message: String,
        stack: String? = null,
    ): String {
        val head = "$time ${level.letter}/$tag: $message"
        val trace = stack?.trimEnd().orEmpty()
        return if (trace.isEmpty()) head else "$head\n$trace"
    }
}

object LogRetention {
    /** One megabyte a file: a few days of ordinary use, and small enough to send. */
    const val MAX_BYTES_PER_FILE = 1_048_576L

    /** The file being written and the one before it. Older lines are dropped. */
    const val FILES_KEPT = 2

    /** Whether the file turns over before the next line. An empty file never does: one long line is still kept. */
    fun shouldRotate(
        currentBytes: Long,
        incomingBytes: Long,
        maxBytes: Long = MAX_BYTES_PER_FILE,
    ): Boolean = currentBytes > 0 && currentBytes + incomingBytes > maxBytes
}

object LogReport {
    fun fileName(stamp: String): String = "m1k3-log-$stamp.txt"

    /**
     * The first lines of a shared log. No account, serial or other identifier:
     * the model name and Android version are what a fault report needs.
     */
    fun header(
        appVersion: String,
        debugBuild: Boolean,
        device: String,
        androidVersion: String,
        writtenAt: String,
        keepingLog: Boolean,
    ): String =
        buildString {
            appendLine("M1K3 for Android $appVersion (${if (debugBuild) "debug" else "release"})")
            appendLine("$device, Android $androidVersion")
            appendLine("Written $writtenAt")
            if (!keepingLog) appendLine("Keeping a log was off, so there may be nothing saved below.")
            appendLine("This file can include parts of your chats. Read it before you send it on.")
        }
}

object LogSettings {
    const val PREF_KEY = "keep_log_file"

    /** Until the person chooses: a debug build keeps a log, a release build does not. */
    fun defaultOn(debugBuild: Boolean): Boolean = debugBuild

    /**
     * Whether a line at [level] goes in the file. A release build keeps INFO and
     * above: debug lines are for a developer's logcat. Review: Kev + claude-opus-5.5,
     * 2026-12-05 (review pass; the app's Logger runs at Verbose in every build).
     */
    fun keepsLine(
        level: LogLevel,
        debugBuild: Boolean,
    ): Boolean = debugBuild || level >= LogLevel.INFO

    const val KEEP_LABEL = "Keep a log on this phone"
    const val KEEP_FOOTER =
        "M1K3 writes what it is doing to a file on this phone, to help find faults. " +
            "It can include parts of your chats. Nothing is sent anywhere unless you share it."
    const val SHARE_LABEL = "Share the log"
    const val SHARE_DETAIL = "Opens the share sheet with one text file. Read it before you send it."
    const val DELETE_LABEL = "Delete the log"
}
