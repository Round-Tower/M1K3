package app.m1k3.ai.assistant.applog

import app.m1k3.ai.domain.applog.LogRetention
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/**
 * M1K3's log on disk: the file being written (`m1k3.log`) and the one before
 * it (`m1k3.1.log`). When the next line would pass the cap the current file
 * becomes the previous one, and what was the previous one is deleted, so the
 * log never grows past two files ([LogRetention]).
 *
 * Every method takes the same lock: a crash writes its last line from the
 * dying thread while the log's own thread may be mid-write.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file).
 * Context: Kev: "logs on Android into a file for easy sharing and debugging".
 * Confidence: 0.8. Tested on a real folder; a full disk is not tested (a write
 * that fails is swallowed by the caller, never thrown into the app).
 */
class LogFileStore(
    private val dir: File,
    private val maxBytesPerFile: Long = LogRetention.MAX_BYTES_PER_FILE,
) {
    private val current: File get() = File(dir, "m1k3.log")
    private val previous: File get() = File(dir, "m1k3.1.log")

    @Synchronized
    fun append(line: String) {
        dir.mkdirs()
        val bytes = (line + "\n").toByteArray(Charsets.UTF_8)
        if (LogRetention.shouldRotate(current.length(), bytes.size.toLong(), maxBytesPerFile)) {
            previous.delete()
            current.renameTo(previous)
        }
        FileOutputStream(current, true).use { it.write(bytes) }
    }

    /** Everything kept, oldest first. */
    @Synchronized
    fun writeTo(out: OutputStream) {
        for (file in listOf(previous, current)) {
            if (file.isFile) file.inputStream().use { it.copyTo(out) }
        }
    }

    @Synchronized
    fun clear() {
        previous.delete()
        current.delete()
    }

    @Synchronized
    fun sizeBytes(): Long = previous.length() + current.length()
}
