package app.m1k3.ai.assistant.history

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import app.m1k3.ai.assistant.MainActivity
import app.m1k3.ai.domain.history.HistoryList
import java.io.File

/**
 * Hands one chat to the app the person picks in the share sheet, as a file.
 *
 * A file, not text in the intent: a chat that has been carried on for weeks is larger than an
 * intent may carry. The copy is written to `cache/shared-chats`, the one folder besides the log's
 * that the app's FileProvider can hand out, and the grant covers that one file. The chat database
 * is encrypted and this copy is not, so [clear] removes every copy whenever the list is opened and
 * whenever a chat is deleted, and [write] removes the last one before it writes the next.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.7 (shared on the emulator; the copy's
 * lifetime is my design). Until today Export printed the chat's first hundred characters to the
 * system log and shared nothing. Prior: none (new file).
 */
object ChatShare {
    private const val FOLDER = "shared-chats"

    private fun folder(context: Context) = File(context.cacheDir, FOLDER)

    /** Removes every shared copy. Safe to call when there is none. */
    fun clear(context: Context) {
        folder(context).listFiles()?.forEach { it.delete() }
    }

    /** Writes [text] as the one shared copy, named for the chat. File work: call it off the main thread. */
    fun write(
        context: Context,
        title: String?,
        shape: HistoryList.Shape,
        text: String,
    ): File {
        clear(context)
        val file = File(folder(context).apply { mkdirs() }, HistoryList.fileName(title, shape))
        file.writeText(text)
        return file
    }

    /** The share sheet for a file made by [write]. The receiving app may read that one file and nothing else. */
    fun intent(
        context: Context,
        file: File,
        shape: HistoryList.Shape,
    ): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.logs", file)
        val send =
            Intent(Intent.ACTION_SEND).apply {
                type = shape.mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, file.name)
                clipData = ClipData.newRawUri(file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        return Intent.createChooser(send, "Share this chat").apply {
            // M1K3 takes shared text, not files: offered here, it would take its own chat and do nothing.
            putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context, MainActivity::class.java)))
        }
    }
}
