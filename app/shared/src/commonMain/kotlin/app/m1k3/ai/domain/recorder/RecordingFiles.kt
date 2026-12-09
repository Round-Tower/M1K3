package app.m1k3.ai.domain.recorder

/**
 * How the recorder keeps its recordings: one WAV file each, named by the moment it began. The
 * name is all the bookkeeping there is. A transcript is filed in the documents library under an
 * address made from the same moment ([uri]), so the two can be found from each other and no
 * table has to tie them.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file).
 * Context: Kev, 2026-12-09: "would love a recorder with a beautiful visualizer, transcription, and
 * everything pushed into memory".
 * Confidence: 0.75. The ten-minute cap is a choice: at 16 kHz it is 19 MB of sound, about five
 * minutes of transcribing on the Pixel 9a at the speed measured that day (an 11 s clip in about
 * 6 s), with the brain busy throughout.
 */
object RecordingFiles {
    const val SAMPLE_RATE = 16_000

    /** The folder, inside the app's files that are never backed up. */
    const val FOLDER = "recordings"

    /** A recording stops by itself here. */
    const val MAX_SECONDS = 10 * 60

    /** Shorter than this holds no word worth keeping. */
    const val MIN_MS = 1_000L

    /** The room the phone must have before a recording begins: three full recordings' worth. */
    const val ROOM_NEEDED_BYTES = 3L * MAX_SECONDS * SAMPLE_RATE * 2

    private const val EXTENSION = ".wav"
    private const val UNFINISHED = ".wav.part"
    private const val SCHEME = "recording:"
    private const val HEADER_BYTES = 44

    fun name(startedAtMs: Long): String = "$startedAtMs$EXTENSION"

    /** The moment a finished recording began, read from its file name; null for any other file. */
    fun startedAt(name: String): Long? = moment(name, EXTENSION)

    /** The name a recording has while it is still being written, so a half-written file is never listed as a recording. */
    fun unfinished(startedAtMs: Long): String = "$startedAtMs$UNFINISHED"

    fun unfinishedStartedAt(name: String): Long? = moment(name, UNFINISHED)

    private fun moment(
        name: String,
        ending: String,
    ): Long? {
        if (!name.endsWith(ending)) return null
        val digits = name.dropLast(ending.length)
        if (digits.isEmpty() || digits.length > 18 || !digits.all { it in '0'..'9' }) return null
        return digits.toLongOrNull()
    }

    /** Where a recording's transcript is filed in the documents library. */
    fun uri(startedAtMs: Long): String = "$SCHEME$startedAtMs"

    fun startedAtOf(uri: String): Long? = if (uri.startsWith(SCHEME)) moment(uri.removePrefix(SCHEME) + EXTENSION, EXTENSION) else null

    /** How long a recording of [fileBytes] runs: mono, two bytes a sample, after the header. */
    fun durationMs(
        fileBytes: Long,
        sampleRate: Int = SAMPLE_RATE,
    ): Long = if (fileBytes <= HEADER_BYTES || sampleRate <= 0) 0 else (fileBytes - HEADER_BYTES) / 2 * 1000 / sampleRate

    /** A length as minutes and seconds: "1:05". */
    fun clock(ms: Long): String {
        val seconds = ms.coerceAtLeast(0) / 1000
        return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
    }

    /** The transcript's title in the documents list; [whenText] is the phone's own short date and time. */
    fun title(whenText: String): String = "Voice note, $whenText"

    fun worthKeeping(durationMs: Long): Boolean = durationMs >= MIN_MS
}
