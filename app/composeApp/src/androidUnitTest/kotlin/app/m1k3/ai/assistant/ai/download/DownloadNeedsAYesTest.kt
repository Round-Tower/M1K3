package app.m1k3.ai.assistant.ai.download

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.m1k3.ai.domain.download.DownloadGate
import app.m1k3.ai.domain.download.StoredDownloadConsent
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The one place every downloaded file passes through refuses a file nobody said yes to, before it
 * opens a connection.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.8: the refusal
 * is held here against the real manager; a real fetch after a yes is seen only on a device.
 * Context: Kev, 2026-12-11: "downloads should be handled via the user accepting them". The notes
 * model had fetched itself at every launch.
 * Review: Kev + claude-opus-5.5, 2026-12-17 — a dropped connection is told from a refusal, so the notes store
 * can try a drop again.
 */
@RunWith(RobolectricTestRunner::class)
class DownloadNeedsAYesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    // An address nothing answers at: a test that reached the network would fail on it, not hang.
    private val nowhere = "http://127.0.0.1:9/never.gguf"

    @Test
    fun `a file nobody accepted is refused without a connection`() =
        runBlocking {
            var kept = emptySet<String>()
            val manager = HttpModelDownloadManager(context, StoredDownloadConsent({ kept }, { kept = it }))
            val said = manager.download("notes-model", "Notes model", nowhere, "never.gguf").toList()
            assertEquals(listOf<DownloadProgress>(DownloadProgress.Failed("notes-model", DownloadGate.NEEDS_YES)), said)
            assertEquals(0L, manager.partialBytes("never.gguf"), "nothing was started")
        }

    @Test
    fun `an accepted file gets past the gate`() =
        runBlocking {
            var kept = setOf("notes-model")
            val manager = HttpModelDownloadManager(context, StoredDownloadConsent({ kept }, { kept = it }))
            val said = manager.download("notes-model", "Notes model", nowhere, "never.gguf").toList()
            // It tried (and found nothing there): whatever it says, it is not the gate's refusal.
            assertFalse(said.any { it is DownloadProgress.Failed && it.error == DownloadGate.NEEDS_YES })
            assertTrue(said.last() is DownloadProgress.Failed, "nothing answers at that address")
            assertTrue("notes-model" in kept, "a yes is kept until the file lands, so the next try needs no second ask")
        }

    /** A server on this machine that answers one path with [body]: the real download path, end to end, with no network. */
    private fun serving(
        body: ByteArray,
        during: (url: String) -> Unit,
    ) {
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/file.bin") { exchange ->
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            during("http://127.0.0.1:${server.address.port}/file.bin")
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `a file that lands uses its yes up, so if it is ever gone it is asked for again`() =
        serving(ByteArray(4_096) { it.toByte() }) { url ->
            runBlocking {
                var kept = setOf("notes-model", "another-file")
                val manager = HttpModelDownloadManager(context, StoredDownloadConsent({ kept }, { kept = it }))
                val said = manager.download("notes-model", "Notes model", url, "landed.bin").toList()
                assertTrue(said.last() is DownloadProgress.Complete, "$said")
                assertEquals(4_096L, java.io.File((said.last() as DownloadProgress.Complete).filePath).length())
                assertEquals(setOf("another-file"), kept, "this file's yes is used up; another file's is not touched")
            }
        }

    @Test
    fun `a file that is not the one that was pinned is thrown away, and nothing is left to resume`() =
        serving(ByteArray(4_096) { 7 }) { url ->
            runBlocking {
                var kept = setOf("notes-model")
                val manager = HttpModelDownloadManager(context, StoredDownloadConsent({ kept }, { kept = it }))
                val said = manager.download("notes-model", "Notes model", url, "wrong.bin", sha256 = "0".repeat(64)).toList()
                assertTrue(said.last() is DownloadProgress.Failed, "$said")
                assertEquals(null, manager.localPath("wrong.bin", minFileSizeMb = 0), "never kept")
                assertEquals(0L, manager.partialBytes("wrong.bin"), "and no half is left for a launch to pick up by itself")
            }
        }

    @Test
    fun `the phone's own ledger is one object for the whole process`() {
        assertTrue(PhoneDownloadConsent.of(context) === PhoneDownloadConsent.of(context.applicationContext))
    }

    @Test
    fun `the phone's own ledger is one file, shared by every manager, and forgets a file that landed`() {
        val consent = PhoneDownloadConsent.of(context)
        consent.accept("qwen35_2b")
        assertTrue(PhoneDownloadConsent.of(context).isAccepted("qwen35_2b"))
        consent.withdraw("qwen35_2b")
        assertFalse(PhoneDownloadConsent.of(context).isAccepted("qwen35_2b"))
    }

    // Kev's Pixel, 2026-12-15 and 16: "Software caused connection abort", twice. A connection that
    // failed is worth another try; a server that says no is not.
    @Test
    fun `a connection that fails is said to have dropped`() =
        runBlocking {
            val manager = HttpModelDownloadManager(context, StoredDownloadConsent({ setOf("notes-model") }, {}))
            val said = manager.download("notes-model", "Notes model", nowhere, "dropped.gguf").toList()
            val failed = said.last() as DownloadProgress.Failed
            assertTrue(failed.dropped, "$failed")
        }

    @Test
    fun `a server that has no such file has not dropped`() {
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/missing.bin") { exchange ->
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
        }
        server.start()
        try {
            runBlocking {
                val manager = HttpModelDownloadManager(context, StoredDownloadConsent({ setOf("notes-model") }, {}))
                val url = "http://127.0.0.1:${server.address.port}/missing.bin"
                val failed = manager.download("notes-model", "Notes model", url, "missing.bin").toList().last() as DownloadProgress.Failed
                assertFalse(failed.dropped, "$failed")
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `a body cut short is a drop, and a refused certificate is not`() {
        assertTrue(droppedConnection(java.net.ProtocolException("unexpected end of stream")))
        assertTrue(droppedConnection(javax.net.ssl.SSLException("Connection reset")))
        assertFalse(droppedConnection(javax.net.ssl.SSLHandshakeException("certificate not trusted")))
        assertFalse(droppedConnection(javax.net.ssl.SSLPeerUnverifiedException("no peer certificate")))
        assertFalse(droppedConnection(java.io.FileNotFoundException("404")))
    }
}
