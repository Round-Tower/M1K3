package app.m1k3.ai.assistant.applog

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import androidx.core.content.FileProvider
import app.m1k3.ai.assistant.utils.LogTap
import app.m1k3.ai.domain.applog.LogFormat
import app.m1k3.ai.domain.applog.LogLevel
import app.m1k3.ai.domain.applog.LogReport
import co.touchlab.kermit.Severity
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * M1K3's log file on Android: what the app's loggers say, written to a file
 * the person can share or delete from Settings.
 *
 * What goes in the file: every line logged through Kermit (the app's own
 * `Logger` and Kermit's global one), and the stack of a crash. What does not:
 * lines written straight to logcat (`android.util.Log` and the native brain
 * code). A shared copy from a DEBUG build adds those from the system's log for
 * this app, as far back as the system still has them; a release build's copy
 * never does, because the native code logs prompt and answer text.
 *
 * Where: `noBackupFilesDir/logs`, so the log is never in a cloud backup. A
 * shared copy is written to `cache/shared-logs` and handed over through a
 * FileProvider that can see that one folder and nothing else.
 *
 * Nothing here sends anything: sharing opens the system's share sheet and the
 * person picks where the file goes.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file).
 * Context: Kev, 2026-12-05: "Can we also [put] logs on Android into a file for
 * easy sharing and debugging?"
 * Confidence: 0.7. The store and the rules are unit-tested. On an emulator the
 * file filled, the share sheet opened and the shared copy held all three
 * parts. The crash line has not been seen written: nothing crashed.
 */
object AppLog {
    private const val SHARED_DIR = "shared-logs"
    private const val SYSTEM_LOG_LINES = "5000"

    private val installed = AtomicBoolean(false)
    private val writer = Executors.newSingleThreadExecutor { task -> Thread(task, "m1k3-log").apply { isDaemon = true } }
    private val lineTime = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS", Locale.US).withZone(ZoneId.systemDefault())

    @Volatile private var store: LogFileStore? = null

    /** Whether lines are being written. Set from the saved choice at start and by the switch in Settings. */
    @Volatile var keeping: Boolean = false

    fun isDebugBuild(context: Context): Boolean = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    /** Start writing (if [keep]) and catch crashes. Safe to call again: a second call only updates [keep]. */
    fun install(
        context: Context,
        keep: Boolean,
    ) {
        keeping = keep
        if (!installed.compareAndSet(false, true)) return
        val files = LogFileStore(File(context.applicationContext.noBackupFilesDir, "logs"))
        store = files

        LogTap.sink = { severity, tag, message, throwable ->
            if (keeping) {
                val line = LogFormat.line(now(), severity.toLevel(), tag, message, throwable?.stackTraceToString())
                writer.execute { runCatching { files.append(line) } }
            }
        }
        co.touchlab.kermit.Logger.addLogWriter(LogTap)

        // A crash's stack is written from the dying thread, before the app goes: the writer thread would not get to it.
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            if (keeping) {
                runCatching {
                    files.append(LogFormat.line(now(), LogLevel.ERROR, "Crash", "Uncaught on ${thread.name}", error.stackTraceToString()))
                }
            }
            before?.uncaughtException(thread, error)
        }
    }

    fun sizeBytes(): Long = store?.sizeBytes() ?: 0L

    fun delete(context: Context) {
        store?.clear()
        File(context.cacheDir, SHARED_DIR).deleteRecursively()
    }

    /**
     * Write one text file holding the header, the saved log and (debug builds)
     * the system's log for this app. Does file work and runs `logcat`: call it
     * off the main thread. Earlier shared copies are removed first.
     */
    fun writeSharedCopy(context: Context): File {
        val debug = isDebugBuild(context)
        val folder = File(context.cacheDir, SHARED_DIR)
        folder.deleteRecursively()
        folder.mkdirs()
        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.US).withZone(ZoneId.systemDefault()).format(Instant.now())
        val file = File(folder, LogReport.fileName(stamp))
        val version =
            runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"

        file.outputStream().buffered().use { out ->
            val header =
                LogReport.header(
                    appVersion = version,
                    debugBuild = debug,
                    device = Build.MODEL ?: "Android device",
                    androidVersion = Build.VERSION.RELEASE ?: "?",
                    writtenAt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US).withZone(ZoneId.systemDefault()).format(Instant.now()),
                    keepingLog = keeping,
                )
            out.write(header.toByteArray())
            out.write("\n===== Saved log =====\n".toByteArray())
            store?.writeTo(out)
            if (debug) {
                out.write("\n===== System log for this app (debug builds only) =====\n".toByteArray())
                runCatching {
                    // An app sees only its own lines here. -d: print what is held and stop.
                    val logcat = ProcessBuilder("logcat", "-d", "-v", "threadtime", "-t", SYSTEM_LOG_LINES).redirectErrorStream(true).start()
                    logcat.inputStream.use { it.copyTo(out) }
                    logcat.waitFor()
                }.onFailure { out.write("(the system log could not be read: ${it.message})\n".toByteArray()) }
            }
        }
        return file
    }

    /** The share sheet for a file made by [writeSharedCopy]. The receiving app may read that one file and nothing else. */
    fun shareIntent(
        context: Context,
        file: File,
    ): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.logs", file)
        val send =
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, file.name)
                clipData = ClipData.newRawUri(file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        return Intent.createChooser(send, "Share M1K3's log")
    }

    private fun now(): String = lineTime.format(Instant.now())

    private fun Severity.toLevel(): LogLevel =
        when (this) {
            Severity.Verbose -> LogLevel.VERBOSE
            Severity.Debug -> LogLevel.DEBUG
            Severity.Info -> LogLevel.INFO
            Severity.Warn -> LogLevel.WARN
            Severity.Error, Severity.Assert -> LogLevel.ERROR
        }
}
