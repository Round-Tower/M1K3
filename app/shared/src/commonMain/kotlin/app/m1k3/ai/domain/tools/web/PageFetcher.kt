package app.m1k3.ai.domain.tools.web

/**
 * Fetches one web page the person asked to have read ("Read <site>" under a web answer).
 *
 * The contract every implementation keeps (ADR 0006, addendum of 2026-12-15): only an address the
 * person tapped; https only, and never this device or this network, checked on the first address
 * and on every redirect ([WebAddressPolicy]); no cookies and no referrer; a web page only; a cap on
 * what is read and a wall-clock limit on how long it may take.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-15. Prior: none (new file). Confidence: 0.8 (an interface).
 */
interface PageFetcher {
    suspend fun fetch(url: String): PageFetch
}

/** One tap on "Read <site>": the source's address, and the question its answer was for. */
data class PageAsk(
    val url: String,
    val question: String,
)

sealed interface PageFetch {
    /** The page's HTML, already decoded and cut to the implementation's cap. */
    data class Read(
        val html: String,
    ) : PageFetch

    data class NotRead(
        val why: Why,
    ) : PageFetch

    /** Why a page was not read. [word] is what the turn's log line says: never the address. */
    enum class Why(
        val word: String,
    ) {
        /** Not https, or an address on this device or network, or a host that could not be looked up. */
        ADDRESS("address"),

        /** More redirects than allowed, or one with nowhere to go. */
        REDIRECTS("redirects"),

        /** Not a web page: a PDF, an image, a download. */
        NOT_A_PAGE("type"),

        /** It ran past the wall-clock limit. */
        TOO_SLOW("slow"),

        /** No connection, or the site answered with an error. */
        FAILED("failed"),

        /** It was read, and held no text. */
        EMPTY("empty"),
    }
}
