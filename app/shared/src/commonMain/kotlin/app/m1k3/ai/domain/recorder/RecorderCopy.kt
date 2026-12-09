package app.m1k3.ai.domain.recorder

/**
 * The recorder's words.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file).
 * Context: Kev, 2026-12-09: "would love a recorder with a beautiful visualizer, transcription, and
 * everything pushed into memory". "Stay on this phone" is true of recordings and transcripts both:
 * the recordings are in the app's files that are never backed up, and the documents database is
 * left out of the phone's backup (backup_rules.xml). It would not be true of anything in the
 * app's ordinary files or preferences (Kev's ruling, 2026-12-06: backup stays on).
 * Confidence: 0.7. Unread by Kev.
 */
object RecorderCopy {
    const val TITLE = "Recorder"
    const val RECORD = "Record"
    const val STOP = "Stop and keep"
    const val TRANSCRIBE = "Write it down"
    const val PLAY = "Play"
    const val PAUSE = "Pause"
    const val DELETE = "Delete"
    const val KEEP = "Keep"
    const val LIST = "Recordings"
    const val EMPTY = "Nothing recorded yet"
    const val EMPTY_DETAIL = "Press Record and say it. M1K3 keeps the sound and writes down what was said."

    const val ABOUT =
        "Recordings and what M1K3 writes down from them stay on this phone. Big does the writing, and it " +
            "may get words wrong, so the sound is kept for you to check. What was said is filed in " +
            "your documents, where M1K3 can find it when you ask."

    const val RECORDING = "Recording"
    const val KEEP_OPEN = "Keep this screen open while M1K3 writes it down."
    const val TOO_SHORT = "That was too short to keep."
    const val NEEDS_LISTENER = "Kept. This brain cannot listen, so it is not written down yet. Switch to Big, then press Write it down."
    const val NOT_READY = "Kept. M1K3's brain is not ready yet. Press Write it down in a moment."
    const val STOPPED = "Kept. M1K3 stopped part of the way through; press Write it down to carry on."
    const val FAILED = "Kept. M1K3 could not write that down; press Write it down to try again."
    const val NO_SPEECH = "Kept. M1K3 heard nothing said in it."
    const val NOT_FILED = "Written down, but it could not be filed in your documents. Press Write it down to try again."
    const val NO_MICROPHONE = "M1K3 needs the microphone to record."
    const val MIC_BUSY = "The microphone would not open. Something else may be using it."
    const val FULL = "Stopped at ten minutes, the longest one recording runs."

    const val DELETE_TITLE = "Delete this recording?"
    const val DELETE_BODY = "The recording goes, and so does what M1K3 wrote down from it in your documents."

    fun transcribing(
        done: Int,
        of: Int,
    ): String = if (of <= 1) "Writing it down" else "Writing it down, ${(done + 1).coerceAtMost(of)} of $of"

    fun detail(
        durationMs: Long,
        transcribed: Boolean,
    ): String = "${RecordingFiles.clock(durationMs)} · ${if (transcribed) "written down" else "not written down yet"}"

    /** What goes into the documents library: the title first, so the day it was said travels with the words. */
    fun filed(
        title: String,
        transcript: String,
    ): String = "$title.\n\n$transcript"

    /** What was said, as the recorder shows it: what was [filed], without the title line the library carries. */
    fun spoken(
        filed: String,
        title: String,
    ): String = filed.trim().removePrefix("$title.").trim()
}
