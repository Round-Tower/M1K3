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
 * A yes lasts until the file lands, the fetch stops for good, or the person cancels ([withdraw]).
 * In between it survives the app closing, so a download that the app's closing cut short can pick
 * up again by itself where something resumes it (WorkManager's brain and projector workers while
 * the system still retries them; the notes model at launch, when part of it is already here). A
 * fetch that stopped by itself, a dropped connection say, gives its yes back: trying again is asked for.
 * It is not a standing permission. A touch on a brain always asks again, whatever is on record,
 * and a file that was here and is gone (deleted, or left behind by a restore, which carries
 * settings and no model files) needs a new yes.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.75: the ledger
 * and the gate are tested; "resumes by itself once accepted" follows what the brain and projector
 * workers already did, and came out of a challenger pass on the first design, which asked again.
 * Review: Kev + claude-fable-5.2, 2026-12-11 (the pre-push reviews) — a yes was outliving what the
 * person meant: a fetch that failed, or an onboarding pick that was abandoned, left a yes that let a
 * later touch fetch gigabytes unasked. It is now taken back when a fetch stops, and never skips an
 * ask on a touch. Confidence unchanged.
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

    override fun accept(id: String) {
        val now = read()
        if (id !in now) write(now + id)
    }

    override fun withdraw(id: String) {
        val now = read()
        if (id in now) write(now - id)
    }
}

/** The check the download manager makes before it opens any connection. */
object DownloadGate {
    /**
     * What a download that nobody accepted fails with. No screen should reach it: every control
     * that fetches writes its yes first. Seeing it means a caller forgot to ask.
     */
    const val NEEDS_YES = "This download has not been accepted."

    /** Why [id] may not be fetched, or null when the person has said yes to it. */
    fun refusal(
        id: String,
        consent: DownloadConsent,
    ): String? = if (consent.isAccepted(id)) null else NEEDS_YES
}
