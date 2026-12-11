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

    @Test
    fun `the phone's own ledger is one file, shared by every manager, and forgets a file that landed`() {
        val consent = PhoneDownloadConsent.of(context)
        consent.accept("qwen35_2b")
        assertTrue(PhoneDownloadConsent.of(context).isAccepted("qwen35_2b"))
        consent.withdraw("qwen35_2b")
        assertFalse(PhoneDownloadConsent.of(context).isAccepted("qwen35_2b"))
    }
}
