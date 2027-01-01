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
 *
 * Review: Kev + claude-fable-5.2, 2026-12-09 — Kev, with the first build on his Pixel: "less verbose
 * text explanations". Every notice is one short line now, the round buttons have one-word labels
 * (with a fuller line for a screen reader), and [ABOUT] is shorter and lives at the foot of the
 * list of recordings, off the stage. Confidence 0.7.
 *
 * Review: Kev + claude-opus-5-6, 2026-12-31 — M1K3's ears (ADR 0016) or Big does the writing, so [ABOUT] no longer says
 * which, and [NEEDS_EARS] names the ears first where they know the phone's language: they are the smaller thing to get.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (asking recordings) — [hearIt], for the chip under an answer.
 */
object RecorderCopy {
    const val TITLE = "Recorder"
    const val RECORD = "Record"
    const val STOP = "Stop"
    const val RECORD_SAYS = "Start recording"
    const val STOP_SAYS = "Stop and keep the recording"
    const val STOP_PLAYING_SAYS = "Stop playing"
    const val WRITING = "Writing"
    const val LEAVE_SAYS = "Leave the recorder"

    /** The button on M1K3 Home's dash and in the chat's bar. It opens the recorder; it does not record. */
    const val OPEN_SAYS = "Open the recorder"
    const val WRITTEN = "Written down"
    const val TRANSCRIBE = "Write it down"
    const val PLAY = "Play"
    const val STOP_PLAYING = "Stop"
    const val DELETE = "Delete"
    const val KEEP = "Keep"
    const val LIST = "Recordings"
    const val EMPTY = "Nothing recorded yet"
    const val EMPTY_DETAIL = "Press Record and say it."

    const val ABOUT =
        "Recordings and what M1K3 writes down stay on this phone. M1K3 may get words " +
            "wrong, so the sound is kept. The words are filed in your documents. Record other people only " +
            "when they know and agree."

    const val RECORDING = "Recording"
    const val KEEP_OPEN = "Keep this open while M1K3 writes."

    /** The same moment with M1K3's ears, which carry on out of sight. */
    const val FREE_TO_GO = "You can leave. M1K3 keeps writing."
    const val WRITING_SAYS = "M1K3 is writing it down"

    /** Under the time while recording, when the phone could not show the recording's card. */
    const val NO_CARD = "Notifications are off, so this stops if you leave."
    const val TOO_SHORT = "That was too short to keep."
    const val NEEDS_LISTENER = "Kept. This brain cannot listen: switch to Big to write it down."
    const val NEEDS_EARS = "Kept. To write it down, get M1K3's ears from the list, or switch to Big."
    const val STOPPED = "Kept. Paused part of the way: it carries on when you are back."
    const val FAILED = "Kept, but not written down. Try Write it down again."
    const val NO_SPEECH = "Kept. Nothing was said in it."
    const val NOT_FILED = "Written, but not filed in your documents. Try Write it down again."
    const val NO_MICROPHONE = "M1K3 needs the microphone to record."
    const val MIC_BUSY = "The microphone would not open. Something else may be using it."
    const val FULL = "Stopped at ten minutes, the longest one recording runs."
    const val NO_ROOM = "That recording could not be saved. The phone may be short of room."
    const val WRITING_FIRST = "M1K3 is writing that one down. Delete it when it has finished."
    const val NOT_DELETED = "That could not be deleted. Nothing was removed; try again."

    /** Under an answer that came from a recording. The time is where it starts to play. */
    fun hearIt(moment: Moment): String = "Hear it" + (moment.atMs?.let { " · ${RecordingFiles.clock(it)}" } ?: "")

    /** "Hear it" while M1K3 is recording, or writing another recording down. */
    const val HEAR_AFTER = "M1K3 is busy with another recording. This one is ready to play after."

    fun hearItSays(moment: Moment): String = "Play ${moment.title}" + (moment.atMs?.let { " from ${RecordingFiles.clock(it)}" } ?: "")

    const val DELETE_TITLE = "Delete this recording?"
    const val DELETE_BODY = "The recording goes, and so does what M1K3 wrote down from it in your documents."

    fun transcribing(
        done: Int,
        of: Int,
    ): String = if (of <= 1) "Writing it down" else "Writing it down, ${(done + 1).coerceAtMost(of)} of $of"

    /** The list button's line for a screen reader. */
    fun listSays(count: Int): String =
        when (count) {
            0 -> "Recordings: none yet"
            1 -> "Recordings: 1"
            else -> "Recordings: $count"
        }

    fun detail(
        durationMs: Long,
        transcribed: Boolean,
    ): String = "${RecordingFiles.clock(durationMs)} · ${if (transcribed) "written down" else "not written down yet"}"

    /**
     * What goes into the documents library: the title, then the words, as ONE paragraph. The
     * library cuts a document into passages by paragraph: a title on a paragraph of its own became
     * a passage of its own, too short to be kept, and the day went missing from every long
     * recording (pre-push review, 2026-12-09).
     */
    fun filed(
        title: String,
        transcript: String,
    ): String = "$title. $transcript"

    /** What was said, as the recorder shows it: what was [filed], without the title line the library carries. */
    fun spoken(
        filed: String,
        title: String,
    ): String = filed.trim().removePrefix("$title.").trim()
}
