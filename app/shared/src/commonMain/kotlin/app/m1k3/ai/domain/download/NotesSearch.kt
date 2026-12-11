package app.m1k3.ai.domain.download

import app.m1k3.ai.domain.chat.BrainArrival
import app.m1k3.ai.domain.embedding.EmbeddingModelSpec

/**
 * Where the file that finds notes by meaning (the embedder) stands on this phone.
 *
 * Until 2026-12-11 that file fetched itself: at every launch until it was here, at any chat turn
 * that looked for notes, at any import. Nobody was asked and nothing was shown. Kev, that day:
 * "downloads should be handled via the user accepting them, with a nice animation for each
 * required". So the file is fetched only after a yes on a card or a row that names its size and
 * where it comes from, and until then a note is found by its exact words only.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.75: the states
 * and the words are tested; that the card appears on the Documents screen and in Settings (not at
 * onboarding) is my reading of "for each required".
 */
sealed interface NotesSearchState {
    /** Not on the phone. [percentHere] is how far an earlier fetch got before it stopped (0: never started). */
    data class Absent(
        val percentHere: Int = 0,
    ) : NotesSearchState

    /** A fetch the person said yes to is running. [percent] is null until the size is known. */
    data class Fetching(
        val percent: Int?,
    ) : NotesSearchState

    /** On the phone: notes are found by meaning. */
    data object Here : NotesSearchState

    /** The fetch did not finish; [message] is for a person. */
    data class Failed(
        val message: String,
    ) : NotesSearchState

    /** The file is on the phone and would not load. Only another download mends it, and that is asked for. */
    data object Broken : NotesSearchState

    companion object {
        /** How far a stopped fetch got, as a whole percent of the listed size: never 100 without the whole file. */
        fun percentOf(partBytes: Long): Int =
            if (partBytes <= 0) 0 else (partBytes * 100 / EmbeddingModelSpec.LISTED_BYTES).toInt().coerceIn(0, 99)
    }
}

/** The words that ask for the file, and the words that say where it stands. No screen: [OfferCard] and Settings draw them. */
object NotesSearchOffer {
    const val TITLE = "FIND NOTES BY MEANING"
    const val ROW_TITLE = "Find notes by meaning"

    /** The pixel title over the file while it arrives. */
    const val ARRIVING = "NOTES SEARCH"

    /**
     * The status line beside the picture while it arrives. It types on, so it holds still: the
     * number that ticks is [count].
     */
    fun arriving(state: NotesSearchState.Fetching): String = if (state.percent == null) "Starting…" else "$size, from Hugging Face"

    /** The number after the bar, or null before the size is known. */
    fun count(state: NotesSearchState.Fetching): String? = state.percent?.let { "$it%" }

    private val size: String get() = BrainArrival.sizeLabel(EmbeddingModelSpec.downloadMb)

    private const val WHAT =
        "M1K3 can match a question to the right note even when the words differ. That takes one more file"

    private const val UNTIL = "Until then it finds a note by its exact words only."

    private const val BROKEN = "The file for this is on the phone but would not load."

    /** The card on the Documents screen: only when there is a document to find and the file is not here or on its way. */
    fun card(
        state: NotesSearchState,
        documents: Int,
        /** The person said "Not now" to the plain ask before: it is not asked again here (Settings' row is the way back). */
        setAside: Boolean = false,
    ): DownloadOffer? =
        when {
            documents <= 0 -> null
            setAside && (state == NotesSearchState.Absent(percentHere = 0) || state == NotesSearchState.Broken) -> null
            state == NotesSearchState.Broken ->
                DownloadOffer(TITLE, "$BROKEN Downloading it again throws that file away and fetches $size from Hugging Face. $UNTIL", "Not now", "Download again")
            state is NotesSearchState.Absent && state.percentHere > 0 ->
                // "Remove it", not "Not now": a half nobody finishes is dead weight on the phone.
                DownloadOffer(TITLE, "$WHAT: $size, from Hugging Face. The download stopped at ${state.percentHere}%. $UNTIL", "Remove it", "Finish the download")
            state is NotesSearchState.Absent ->
                DownloadOffer(TITLE, "$WHAT: $size, fetched once from Hugging Face. $UNTIL", "Not now", "Download")
            state is NotesSearchState.Failed ->
                DownloadOffer(TITLE, "${state.message} $UNTIL", "Not now", "Try again")
            else -> null
        }

    /** The line under Settings' row, whatever the state. */
    fun row(state: NotesSearchState): String =
        when (state) {
            is NotesSearchState.Absent ->
                if (state.percentHere > 0) {
                    "Stopped at ${state.percentHere}%. $size, once, from Hugging Face."
                } else {
                    "$size, once, from Hugging Face. Until then notes are found by exact words."
                }
            is NotesSearchState.Fetching -> state.percent?.let { "Downloading, $it%" } ?: "Downloading…"
            NotesSearchState.Here -> "On this phone"
            is NotesSearchState.Failed -> state.message
            NotesSearchState.Broken -> "$BROKEN Downloading it again fetches $size from Hugging Face."
        }
}
