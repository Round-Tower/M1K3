package app.m1k3.ai.assistant.ai.ondevice

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.m1k3.ai.domain.ai.SystemBrainAvailability
import app.m1k3.ai.domain.ai.SystemBrainProbe
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Loading Mini never starts Gemini Nano's download.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.8: the engine
 * against a stand-in probe; no phone with a downloadable Nano has been tried.
 * Context: Kev, 2026-12-11: "downloads should be handled via the user accepting them". The engine
 * used to start the download itself, inside a load, with nothing asked.
 */
@RunWith(RobolectricTestRunner::class)
class GeminiNanoNeverDownloadsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private class Probe(
        private val now: SystemBrainAvailability,
    ) : SystemBrainProbe {
        var downloads = 0

        override suspend fun availability(): SystemBrainAvailability = now

        override fun download(): Flow<SystemBrainAvailability> {
            downloads++
            return flowOf(SystemBrainAvailability.Available)
        }
    }

    @Test
    fun `a model that is not on the phone fails the load, and nothing is fetched`() =
        runBlocking {
            for (state in listOf(SystemBrainAvailability.Downloadable(sizeHintMb = 1400), SystemBrainAvailability.Downloading(percent = 40))) {
                val probe = Probe(state)
                val loaded = GeminiNanoEngine(context, probe, clientProvider = { error("no client is needed to refuse") }).initialize()
                assertTrue(loaded.isFailure, "$state")
                assertEquals(0, probe.downloads, "$state")
            }
        }

    @Test
    fun `a model that is on the phone loads`() =
        runBlocking {
            val probe = Probe(SystemBrainAvailability.Available)
            assertTrue(GeminiNanoEngine(context, probe, clientProvider = { error("not needed to load") }).initialize().isSuccess)
            assertEquals(0, probe.downloads)
        }
}
