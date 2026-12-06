package app.m1k3.ai.domain.ai

/**
 * Is a finished weights download the file the server promised? Pure so the
 * network-bound manager can stay untested and this can't.
 *
 * Short by >1% → TRUNCATED (HTTP streams can end early without an IOException).
 * Longer than promised → OVERSIZE: that is never a successful download, it's two
 * writers on one file (seen live 2026-08-21 — a 2x .tmp passed the old ≥99% check
 * and was renamed into place).
 */
object DownloadIntegrity {
    enum class Verdict { COMPLETE, TRUNCATED, OVERSIZE }

    fun check(actualBytes: Long, expectedBytes: Long): Verdict {
        if (expectedBytes <= 0) return Verdict.COMPLETE
        if (actualBytes > expectedBytes) return Verdict.OVERSIZE
        if (actualBytes < expectedBytes * 99 / 100) return Verdict.TRUNCATED
        return Verdict.COMPLETE
    }

    /** What the person is told when a file arrives whole but is not the one that was pinned. */
    const val WRONG_FILE = "The file that arrived is not the one M1K3 expected, so it was thrown away."

    /**
     * May a download follow a redirect to [location]? Only to https: a hop to plain http (or to
     * any other scheme) would carry a gigabyte of model weights where anyone on the path can
     * change them.
     */
    fun redirectAllowed(location: String): Boolean = location.trim().startsWith("https://", ignoreCase = true)

    /** Does the hash of what arrived match the pinned one? A missing hash on either side never does. */
    fun digestMatches(
        expected: String,
        actual: String,
    ): Boolean = expected.isNotBlank() && actual.isNotBlank() && expected.trim().equals(actual.trim(), ignoreCase = true)
}
