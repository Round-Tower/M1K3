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
import app.m1k3.ai.domain.settings.VersionLabel
import co.touchlab.kermit.Severity
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import app.m1k3.ai.domain.applog.LogSettings
import app.m1k3.ai.assistant.MainActivity
import java.util.concurrent.TimeUnit
import android.content.ComponentName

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
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 (the review and security passes) — a
 * release build keeps INFO and above only (LogSettings.keepsLine); the lines still
 * queued are written before a crash's line; a delete runs on the writer, after
 * the lines already queued; a shared copy left from last time is removed at start;
 * M1K3 is not offered in its own share sheet (it reads only shared text, so the
 * log went nowhere). Confidence 0.75.
 */
object AppLog {
    private const val SHARED_DIR = "shared-logs"
    private const val SYSTEM_LOG_LINES = "5000"
    private const val CRASH_FLUSH_MS = 300L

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
        val debug = isDebugBuild(context)
        val cache = context.applicationContext.cacheDir
        // A shared copy from last time holds parts of chats; the app it went to has had its turn.
        writer.execute { quietly { File(cache, SHARED_DIR).deleteRecursively() } }

        LogTap.sink = { severity, tag, message, throwable ->
            val level = severity.toLevel()
            if (keeping && LogSettings.keepsLine(level, debug)) {
                val line = LogFormat.line(now(), level, tag, message, throwable?.stackTraceToString())
                writer.execute { quietly { files.append(line) } }
            }
        }
        co.touchlab.kermit.Logger.addLogWriter(LogTap)

        // A crash's stack is written from the dying thread, before the app goes: the writer thread would not get to it.
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            if (keeping) {
                // The lines queued before the crash explain it: let the writer finish them first.
                quietly {
                    writer.shutdown()
                    writer.awaitTermination(CRASH_FLUSH_MS, TimeUnit.MILLISECONDS)
                }
                quietly {
                    files.append(LogFormat.line(now(), LogLevel.ERROR, "Crash", "Uncaught on ${thread.name}", error.stackTraceToString()))
                }
            }
            before?.uncaughtException(thread, error)
        }
    }

    fun sizeBytes(): Long = store?.sizeBytes() ?: 0L

    /** Deletes the log and any shared copy, after the lines already queued (else they would bring the file back). */
    fun delete(context: Context) {
        val cache = context.applicationContext.cacheDir
        val files = store
        writer.execute {
            quietly { files?.clear() }
            quietly { File(cache, SHARED_DIR).deleteRecursively() }
        }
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
        // The build number too ("1.2.1 (7)"), as Settings ▸ About shows it: Kev's shared log said
        // "1.2.1" and nobody could tell which Play build had written it (2026-12-15).
        val version =
            runCatching {
                val info = context.packageManager.getPackageInfo(context.packageName, 0)
                VersionLabel.of(
                    info.versionName,
                    androidx.core.content.pm.PackageInfoCompat
                        .getLongVersionCode(info),
                )
            }.getOrNull() ?: "?"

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
        return Intent.createChooser(send, "Share M1K3's log").apply {
            // M1K3 takes shared text, not files: offered here, it would take the log and do nothing.
            putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context, MainActivity::class.java)))
        }
    }

    private fun now(): String = lineTime.format(Instant.now())

    /** Runs [block] and drops a failure: the log cannot log its own faults (that would loop back into it). */
    private inline fun quietly(block: () -> Unit) {
        try {
            block()
        } catch (_: Exception) {
            // Nothing to do: see above.
        }
    }

    private fun Severity.toLevel(): LogLevel =
        when (this) {
            Severity.Verbose -> LogLevel.VERBOSE
            Severity.Debug -> LogLevel.DEBUG
            Severity.Info -> LogLevel.INFO
            Severity.Warn -> LogLevel.WARN
            Severity.Error, Severity.Assert -> LogLevel.ERROR
        }
}
