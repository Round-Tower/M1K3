package app.m1k3.ai.domain.download

import app.m1k3.ai.domain.chat.BrainArrival

/** The words on a card that asks before a download: what, how big, where from, and the two answers. */
data class DownloadOffer(
    val title: String,
    val detail: String,
    val no: String,
    val yes: String,
)

/**
 * The words that ask before a brain's file is fetched. The size is the size of the file that will
 * really come down (Big's LiteRT file for a new Big), handed in by the caller that knows which.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.8: the words
 * are tested; they have been read on an emulator, not by Kev on a phone.
 * Context: Kev, 2026-12-11: "downloads should be handled via the user accepting them". A touch on
 * a brain's row in Settings fetched over a gigabyte, and "Download again" deleted a file and
 * fetched it again, with no size said at the moment of the touch.
 */
object BrainFetchOffer {
    fun card(
        /** The brain as it is named on a row: "Mini", "Lil", "Big". */
        brain: String,
        megabytes: Int,
        /** A file that is on the phone would be thrown away first. */
        again: Boolean,
        /** The brain whose download is running now and would be stopped by a yes, as it is named on a row. */
        stops: String? = null,
    ): DownloadOffer {
        val size = BrainArrival.sizeLabel(megabytes)
        val alsoStops = if (stops == null) "" else " Saying yes stops $stops's download."
        val words = words(brain, size, again)
        return words.copy(detail = words.detail + alsoStops)
    }

    private fun words(
        brain: String,
        size: String,
        again: Boolean,
    ): DownloadOffer =
        if (again) {
            DownloadOffer(
                title = "DOWNLOAD ${brain.uppercase()} AGAIN?",
                detail =
                    "$brain's file is on this phone and would not load. Downloading again throws that file away " +
                        "and fetches $size from Hugging Face.",
                no = "Not now",
                yes = "Download again",
            )
        } else {
            DownloadOffer(
                title = "DOWNLOAD ${brain.uppercase()}?",
                detail = "$brain is one file, $size, fetched once from Hugging Face and kept on this phone. M1K3 uses it as soon as it lands.",
                no = "Not now",
                yes = "Download",
            )
        }
}
