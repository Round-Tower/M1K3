package app.m1k3.ai.assistant.web

import app.m1k3.ai.domain.tools.web.PageFetch
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-15
 * Prior: none (new file).
 * Context: "Read <site>" fetches one page the person tapped. These pin the rules of ADR 0006's
 * addendum that code can check without a network: every address and every redirect is asked of the
 * policy first, redirects are counted, only a web page is read, and a slow page is abandoned.
 * Confidence: 0.8 for the walk (fakes); the real connection is a device check.
 */
class PageReaderTest {
    private val html = PageReader.Hop.Page("text/html; charset=utf-8", "<p>Jazz at the Triskel</p>".toByteArray())

    private class Web(
        private val pages: Map<String, PageReader.Hop>,
    ) {
        val opened = mutableListOf<String>()

        fun open(
            url: String,
            @Suppress("UNUSED_PARAMETER") live: (AutoCloseable) -> Unit,
        ): PageReader.Hop {
            opened += url
            return pages[url] ?: PageReader.Hop.Failed
        }
    }

    private fun read(
        web: Web,
        url: String,
        allows: (String) -> Boolean = { it.startsWith("https://") },
    ): PageFetch = runBlocking { PageReader(allows = { allows(it) }, open = web::open).fetch(url) }

    @Test
    fun `a page is read as its text`() {
        val web = Web(mapOf("https://a.ie/x" to html))
        assertEquals(PageFetch.Read("<p>Jazz at the Triskel</p>"), read(web, "https://a.ie/x"))
    }

    @Test
    fun `an address the policy refuses is never opened`() {
        val web = Web(mapOf("https://192.168.1.1/" to html))
        assertEquals(PageFetch.NotRead(PageFetch.Why.ADDRESS), read(web, "https://192.168.1.1/") { false })
        assertTrue(web.opened.isEmpty())
    }

    @Test
    fun `every redirect is asked of the policy before it is followed`() {
        val web =
            Web(
                mapOf(
                    "https://a.ie/x" to PageReader.Hop.Redirect("/y"),
                    "https://a.ie/y" to PageReader.Hop.Redirect("https://router.local/admin"),
                    "https://router.local/admin" to html,
                ),
            )
        val asked = mutableListOf<String>()
        val got =
            read(web, "https://a.ie/x") {
                asked += it
                "router.local" !in it
            }
        assertEquals(PageFetch.NotRead(PageFetch.Why.ADDRESS), got)
        assertEquals(listOf("https://a.ie/x", "https://a.ie/y", "https://router.local/admin"), asked)
        assertEquals(listOf("https://a.ie/x", "https://a.ie/y"), web.opened)
    }

    @Test
    fun `a redirect down to plain http is refused`() {
        val web = Web(mapOf("https://a.ie/x" to PageReader.Hop.Redirect("http://a.ie/x"), "http://a.ie/x" to html))
        assertEquals(PageFetch.NotRead(PageFetch.Why.ADDRESS), read(web, "https://a.ie/x"))
        assertEquals(listOf("https://a.ie/x"), web.opened)
    }

    @Test
    fun `a page that keeps redirecting is stopped`() {
        val web = Web((0..9).associate { "https://a.ie/$it" to PageReader.Hop.Redirect("https://a.ie/${it + 1}") })
        assertEquals(PageFetch.NotRead(PageFetch.Why.REDIRECTS), read(web, "https://a.ie/0"))
        assertEquals(PageReader.MAX_REDIRECTS + 1, web.opened.size)
    }

    @Test
    fun `a redirect to nowhere is stopped`() {
        val web = Web(mapOf("https://a.ie/x" to PageReader.Hop.Redirect(null)))
        assertEquals(PageFetch.NotRead(PageFetch.Why.REDIRECTS), read(web, "https://a.ie/x"))
    }

    @Test
    fun `only a web page is read`() {
        val web = Web(mapOf("https://a.ie/x.pdf" to PageReader.Hop.Page("application/pdf", ByteArray(8))))
        assertEquals(PageFetch.NotRead(PageFetch.Why.NOT_A_PAGE), read(web, "https://a.ie/x.pdf"))
    }

    @Test
    fun `a site that fails says so`() {
        assertEquals(PageFetch.NotRead(PageFetch.Why.FAILED), read(Web(emptyMap()), "https://a.ie/x"))
    }

    @Test
    fun `a page with no bytes is empty`() {
        val web = Web(mapOf("https://a.ie/x" to PageReader.Hop.Page("text/html", ByteArray(0))))
        assertEquals(PageFetch.NotRead(PageFetch.Why.EMPTY), read(web, "https://a.ie/x"))
    }

    @Test
    fun `bytes are read in the charset the page declares`() {
        val latin = "<meta charset=\"iso-8859-1\"><p>café</p>".toByteArray(Charsets.ISO_8859_1)
        val web = Web(mapOf("https://a.ie/x" to PageReader.Hop.Page("text/html", latin)))
        assertEquals(PageFetch.Read("<meta charset=\"iso-8859-1\"><p>café</p>"), read(web, "https://a.ie/x"))
    }

    @Test
    fun `a charset nobody knows falls back to UTF-8`() {
        val web = Web(mapOf("https://a.ie/x" to PageReader.Hop.Page("text/html; charset=klingon-1", "<p>ok</p>".toByteArray())))
        assertEquals(PageFetch.Read("<p>ok</p>"), read(web, "https://a.ie/x"))
    }

    @Test
    fun `a page that takes too long is abandoned and its connection closed`() {
        val closed = CountDownLatch(1)
        val reader =
            PageReader(
                allows = { true },
                open = { _, live ->
                    live(AutoCloseable { closed.countDown() })
                    // A read that never returns by itself: only closing the connection ends it.
                    closed.await(10, TimeUnit.SECONDS)
                    PageReader.Hop.Failed
                },
                limitMs = 150,
            )
        val started = System.currentTimeMillis()
        val got = runBlocking { reader.fetch("https://slow.example/") }
        assertEquals(PageFetch.NotRead(PageFetch.Why.TOO_SLOW), got)
        assertTrue(System.currentTimeMillis() - started < 3_000, "it waited for the page")
        assertTrue(closed.await(2, TimeUnit.SECONDS), "the connection was left open")
    }

    // Security read, 2026-12-15: a read that gave up between two hops went on to open the next
    // address, and nothing was left holding that connection to close it.
    @Test
    fun `once the limit has passed nothing more is opened`() {
        val closed = CountDownLatch(1)
        val opened = java.util.concurrent.CopyOnWriteArrayList<String>()
        val lateClosed = java.util.concurrent.atomic.AtomicBoolean(false)
        val reader =
            PageReader(
                allows = { true },
                open = { url, live ->
                    opened += url
                    if (opened.size == 1) {
                        live(AutoCloseable { closed.countDown() })
                        closed.await(10, TimeUnit.SECONDS)
                        PageReader.Hop.Redirect("https://slow.example/2")
                    } else {
                        live(AutoCloseable { lateClosed.set(true) })
                        PageReader.Hop.Failed
                    }
                },
                limitMs = 150,
            )
        assertEquals(PageFetch.NotRead(PageFetch.Why.TOO_SLOW), runBlocking { reader.fetch("https://slow.example/1") })
        Thread.sleep(400)
        assertEquals(listOf("https://slow.example/1"), opened.toList())
    }

    @Test
    fun `a connection that opens after the limit is closed at once`() {
        val gate = CountDownLatch(1)
        val closedLate = CountDownLatch(1)
        val reader =
            PageReader(
                allows = { true },
                open = { _, live ->
                    // Slow to connect: the handle only exists after the reader has given up.
                    gate.await(10, TimeUnit.SECONDS)
                    live(AutoCloseable { closedLate.countDown() })
                    PageReader.Hop.Failed
                },
                limitMs = 100,
            )
        assertEquals(PageFetch.NotRead(PageFetch.Why.TOO_SLOW), runBlocking { reader.fetch("https://slow.example/") })
        gate.countDown()
        assertTrue(closedLate.await(2, TimeUnit.SECONDS), "a connection opened after the limit was left open")
    }
}
