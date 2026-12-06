package app.m1k3.ai.assistant.chat

import app.m1k3.ai.domain.ai.LlmModel
import app.m1k3.ai.domain.chat.BrainArrival
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class BrainArrivalStatusTest {
    private fun state(
        download: ModelDownloadState? = null,
        engine: EngineState = EngineState.Ready,
        current: LlmModel = LlmModel.Qwen35_0B8,
    ) = ChatUiState(engineState = engine, modelDownload = download, currentModel = current)

    @Test
    fun `a ready brain with no download shows nothing`() {
        assertNull(state().brainArrival())
    }

    @Test
    fun `a brain loading from disk is waking, by the name of the brain in use`() {
        val status = state(engine = EngineState.Loading, current = LlmModel.Qwen35_2B).brainArrival()
        assertIs<BrainArrival.Phase.Waking>(status?.phase)
        assertEquals("Lil", status?.name)
        assertEquals("Waking Lil", status?.line)
    }

    @Test
    fun `a download is named for the brain being fetched, not the one in use`() {
        val status =
            state(
                download = ModelDownloadState.InProgress(LlmModel.Gemma4_E2B.displayName, 42, 1176, 2800),
                current = LlmModel.Qwen35_0B8,
            ).brainArrival()
        assertEquals("Big", status?.name)
        assertEquals("Fetching Big · 42% · 1176 MB of 2800 MB", status?.line)
    }

    // Pre-push review, 2026-12-06: the chat read "can see" off the brain in use.
    @Test
    fun `whether it can see is said of the brain being fetched, not the one in use`() {
        val big = state(download = ModelDownloadState.InProgress(LlmModel.Gemma4_E2B.displayName, 42, 1176, 2800), current = LlmModel.Qwen35_0B8)
        val lil = state(download = ModelDownloadState.InProgress(LlmModel.Qwen35_2B.displayName, 42, 400, 1100), current = LlmModel.Gemma4_E2B)

        assertEquals(true, big.brainArrival()?.sees)
        assertEquals(false, lil.brainArrival()?.sees)
        assertEquals(true, state(engine = EngineState.Loading, current = LlmModel.Gemma4_E2B).brainArrival()?.sees)
    }

    @Test
    fun `progress comes from the megabytes, so the first megabyte already shows`() {
        // A whole-number percent reads 0 for the first 28 MB of Big.
        val status = state(download = ModelDownloadState.InProgress(LlmModel.Gemma4_E2B.displayName, 0, 5, 2800)).brainArrival()
        val phase = assertIs<BrainArrival.Phase.Fetching>(status?.phase)
        assertEquals(1, BrainArrival.litBlocks(phase.fraction))
    }

    @Test
    fun `a download with no size yet falls back to the percent`() {
        val status = state(download = ModelDownloadState.InProgress("Something else", 50, 0, 0)).brainArrival()
        val phase = assertIs<BrainArrival.Phase.Fetching>(status?.phase)
        assertEquals(0.5, phase.fraction)
        assertEquals("Something else", status?.name)
    }

    @Test
    fun `a starting download is fetching with nothing lit and a failed one shows no row`() {
        val starting = state(download = ModelDownloadState.Starting(LlmModel.Qwen35_2B.displayName)).brainArrival()
        assertEquals(BrainArrival.Phase.Fetching(0.0), starting?.phase)
        assertNull(state(download = ModelDownloadState.Failed(LlmModel.Qwen35_2B.displayName, "no room")).brainArrival())
    }
}
