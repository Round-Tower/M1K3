package app.m1k3.ai.assistant.web

import app.m1k3.ai.domain.tools.web.PageFetch
import app.m1k3.ai.domain.tools.web.PageFetcher
import app.m1k3.ai.domain.tools.web.PageText
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.charset.Charset
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Reads one web page the person tapped "Read <site>" for, as HTML text. The app's fourth network
 * caller that leaves the phone (ADR 0006, addendum of 2026-12-15), and the only one besides the
 * private page viewer that opens an address a search returned. Its rules:
 *
 * - **Only a tap.** Nothing calls this but the chip under a web answer, for a source under that
 *   answer (WebGrounding.isSourceOf). No page is fetched because a search ran.
 * - **https only, never this device or this network.** The first address and every redirect go
 *   through [PrivatePageGuard] (WebAddressPolicy and a name lookup) BEFORE they are opened;
 *   redirects are followed here by hand, at most [MAX_REDIRECTS].
 * - **The site gets a request and nothing else.** No cookies are sent or kept (no cookie handler
 *   is installed), no referrer, a plain user agent, and no page resources are loaded: one GET.
 * - **A page of text only**, at most [MAX_BYTES] of it, uncompressed (identity is asked for and a
 *   compressed answer is refused, so the cap is a cap on what is held in memory).
 * - **A wall-clock limit** of [LIMIT_MS] for the whole read, redirects included. A blocking read
 *   cannot be cancelled, so the connection is closed under it.
 *
 * What the site learns: this phone's network address, and that someone asked for that page, as
 * any browser visit would tell it. Known gap, as for the private page: a name can resolve
 * differently for the connection than it did for the check; https is what stands behind that.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-15
 * Prior: none (new file).
 * Context: Kev: "adding better search tool capabilities"; a challenger read turned an automatic
 * fetch of result pages into this tap.
 * Confidence: 0.7. The walk is unit-tested with fakes (PageReaderTest); [openHttps] has met no
 * real site in a test. Open: a phone check on a few real pages (consent walls, bot challenges).
 * Review: Kev + claude-opus-5.5, 2026-12-15 (security read before the first push) — a read that gave
 * up between hops could open the next address with nothing left to close it; the walk now stops
 * once the limit has passed and a late connection is closed as it opens. Read once on the m1k3_dev
 * emulator against nhs.uk (68 KB, 528 ms). Confidence 0.75.
 */
class PageReader(
    private val allows: suspend (String) -> Boolean = { PrivatePageGuard().allows(it) },
    private val open: (url: String, live: (AutoCloseable) -> Unit) -> Hop = ::openHttps,
    private val limitMs: Long = LIMIT_MS,
) : PageFetcher {
    /** What one request came back as. */
    sealed interface Hop {
        data class Redirect(
            val to: String?,
        ) : Hop

        class Page(
            val contentType: String?,
            val bytes: ByteArray,
        ) : Hop

        data object Failed : Hop
    }

    override suspend fun fetch(url: String): PageFetch {
        val live = AtomicReference<AutoCloseable?>(null)
        val gaveUp = AtomicBoolean(false)
        // A connection that opens after the limit is closed as it arrives: nothing else would hold it.
        val hold: (AutoCloseable) -> Unit = { connection ->
            live.set(connection)
            if (gaveUp.get()) runCatching { connection.close() }
        }
        val reading =
            scope.async { runCatching { walk(url, hold, gaveUp::get) }.getOrElse { PageFetch.NotRead(PageFetch.Why.FAILED) } }
        val read = withTimeoutOrNull(limitMs) { reading.await() }
        if (read == null) {
            // The read is still blocked on its socket: closing the connection is what ends it, and
            // the flag stops the walk from opening another (security read, 2026-12-15).
            gaveUp.set(true)
            runCatching { live.get()?.close() }
            reading.cancel()
        }
        val result = read ?: PageFetch.NotRead(PageFetch.Why.TOO_SLOW)
        logger.i { "page read: ${(result as? PageFetch.NotRead)?.why?.word ?: "ok, ${(result as? PageFetch.Read)?.html?.length} chars"}" }
        return result
    }

    private suspend fun walk(
        url: String,
        live: (AutoCloseable) -> Unit,
        gaveUp: () -> Boolean,
    ): PageFetch {
        var at = url
        repeat(MAX_REDIRECTS + 1) {
            if (gaveUp()) return PageFetch.NotRead(PageFetch.Why.TOO_SLOW)
            if (!allows(at)) return PageFetch.NotRead(PageFetch.Why.ADDRESS)
            if (gaveUp()) return PageFetch.NotRead(PageFetch.Why.TOO_SLOW)
            when (val got = open(at, live)) {
                is Hop.Redirect -> at = next(at, got.to) ?: return PageFetch.NotRead(PageFetch.Why.REDIRECTS)
                is Hop.Page -> return page(got)
                Hop.Failed -> return PageFetch.NotRead(PageFetch.Why.FAILED)
            }
        }
        return PageFetch.NotRead(PageFetch.Why.REDIRECTS)
    }

    private fun page(got: Hop.Page): PageFetch {
        if (!PageText.isHtml(got.contentType)) return PageFetch.NotRead(PageFetch.Why.NOT_A_PAGE)
        if (got.bytes.isEmpty()) return PageFetch.NotRead(PageFetch.Why.EMPTY)
        val head = String(got.bytes, 0, minOf(got.bytes.size, HEAD_BYTES), Charsets.ISO_8859_1)
        val charset = runCatching { Charset.forName(PageText.charset(got.contentType, head)) }.getOrDefault(Charsets.UTF_8)
        return PageFetch.Read(String(got.bytes, charset))
    }

    /** Where a redirect leads, whole: a relative Location is read against the page that sent it. */
    private fun next(
        from: String,
        location: String?,
    ): String? = location?.trim()?.takeIf { it.isNotEmpty() }?.let { runCatching { URI(from).resolve(it).toString() }.getOrNull() }

    companion object {
        const val MAX_REDIRECTS = 3
        const val MAX_BYTES = 400_000
        const val LIMIT_MS = 6_000L
        private const val CONNECT_MS = 3_000
        private const val READ_MS = 3_000
        private const val HEAD_BYTES = 2_048
        private const val CHUNK = 8_192
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private val logger = Logger.withTag("PageReader")

        /** Not the caller's scope: a blocked read outlives the turn that gave up on it, until its socket closes. */
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** One GET, with no redirect followed and nothing of the phone sent. */
        fun openHttps(
            url: String,
            live: (AutoCloseable) -> Unit,
        ): Hop {
            val connection = URL(url).openConnection() as? HttpURLConnection ?: return Hop.Failed
            live(AutoCloseable { connection.disconnect() })
            return try {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = CONNECT_MS
                connection.readTimeout = READ_MS
                connection.requestMethod = "GET"
                connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) M1K3")
                connection.setRequestProperty("Accept", "text/html,application/xhtml+xml")
                // Uncompressed, so MAX_BYTES caps what is held: a small compressed body can unpack to anything.
                connection.setRequestProperty("Accept-Encoding", "identity")
                val code = connection.responseCode
                val encoding = connection.contentEncoding?.lowercase()
                when {
                    code in REDIRECT_CODES -> Hop.Redirect(connection.getHeaderField("Location"))
                    code != HttpURLConnection.HTTP_OK -> Hop.Failed
                    encoding != null && encoding != "identity" -> Hop.Failed
                    // Not a page: its body is never read.
                    !PageText.isHtml(connection.contentType) -> Hop.Page(connection.contentType, ByteArray(0))
                    else -> Hop.Page(connection.contentType, connection.inputStream.use { capped(it) })
                }
            } catch (e: Exception) {
                logger.d { "page read failed: ${e::class.simpleName}" }
                Hop.Failed
            } finally {
                connection.disconnect()
            }
        }

        private fun capped(input: java.io.InputStream): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(CHUNK)
            while (out.size() < MAX_BYTES) {
                val n = input.read(chunk, 0, minOf(CHUNK, MAX_BYTES - out.size()))
                if (n < 0) break
                out.write(chunk, 0, n)
            }
            return out.toByteArray()
        }
    }
}
