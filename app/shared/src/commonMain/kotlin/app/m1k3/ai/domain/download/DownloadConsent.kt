package app.m1k3.ai.domain.download

/**
 * What the person has said yes to fetching, by the file's id.
 *
 * Kev, 2026-12-11: "downloads should be handled via the user accepting them". The rule is held at
 * the one place every file passes through: the download manager refuses an id that is not in here
 * ([DownloadGate]). So a new caller cannot fetch a file by forgetting to ask; it has to be given a
 * yes, and [accept] is called only by a control that names the file's size and where it comes from
 * before it is touched.
 *
 * A yes lasts until the file lands or the person cancels ([withdraw]). In between it survives the
 * app closing, so a download somebody accepted picks up again by itself: they said yes to the
 * file, not to one connection. A file that was here and is gone again (deleted, or left behind by
 * a restore, which carries settings and no model files) needs a new yes.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.75: the ledger
 * and the gate are tested; "resumes by itself once accepted" follows what the brain and projector
 * workers already did, and came out of a challenger pass on the first design, which asked again.
 */
interface DownloadConsent {
    fun isAccepted(id: String): Boolean

    /** The person said yes to this file, on a control that showed its size and its host. Nothing else calls this. */
    fun accept(id: String)

    /** The file landed, or the person cancelled: the yes is used up. */
    fun withdraw(id: String)
}

/** [DownloadConsent] over any place that can keep a set of strings (the phone's preferences; a variable in a test). */
class StoredDownloadConsent(
    private val read: () -> Set<String>,
    private val write: (Set<String>) -> Unit,
) : DownloadConsent {
    override fun isAccepted(id: String): Boolean = id in read()

    override fun accept(id: String) = write(read() + id)

    override fun withdraw(id: String) {
        val now = read()
        if (id in now) write(now - id)
    }
}

/** The check the download manager makes before it opens any connection. */
object DownloadGate {
    /** What a download that nobody accepted fails with. Screens show their own ask, never this line. */
    const val NEEDS_YES = "This download has not been accepted."

    /** Why [id] may not be fetched, or null when the person has said yes to it. */
    fun refusal(
        id: String,
        consent: DownloadConsent,
    ): String? = if (consent.isAccepted(id)) null else NEEDS_YES
}
