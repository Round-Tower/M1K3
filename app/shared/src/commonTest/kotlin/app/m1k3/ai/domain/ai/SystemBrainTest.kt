package app.m1k3.ai.domain.ai

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * TDD coverage for [MiniBrainPolicy.resolve] — the rule that decides whether
 * [M1K3Tier.Mini] answers via the platform's own system model (Gemini Nano on
 * Android) or falls back to our Qwen3.5-0.8B weights.
 */
class SystemBrainTest {
    @Test
    fun `available system model resolves to SystemModel`() {
        val result = MiniBrainPolicy.resolve(SystemBrainAvailability.Available)
        assertEquals(MiniBrain.SystemModel, result)
    }

    // Until 2026-12-11 both of these resolved to the system model, and loading Mini then started
    // Gemini Nano's download through Google Play services with nothing asked or shown. Kev, that
    // day: "downloads should be handled via the user accepting them". M1K3 has no ask for Nano's
    // download, so it does not start it: Mini is the system model only where that model is here.
    @Test
    fun `a system model that would have to be downloaded is not Mini's brain`() {
        val result = MiniBrainPolicy.resolve(SystemBrainAvailability.Downloadable(sizeHintMb = 1400))
        assertEquals(MiniBrain.Weights(LlmModel.Qwen35_0B8), result)
    }

    @Test
    fun `a system model the phone is still fetching is not Mini's brain yet`() {
        val result = MiniBrainPolicy.resolve(SystemBrainAvailability.Downloading(percent = 40))
        assertEquals(MiniBrain.Weights(LlmModel.Qwen35_0B8), result)
    }

    @Test
    fun `unavailable system model falls back to Qwen weights`() {
        val result = MiniBrainPolicy.resolve(SystemBrainAvailability.Unavailable("device not eligible"))
        assertEquals(MiniBrain.Weights(LlmModel.Qwen35_0B8), result)
    }

    @Test
    fun `unavailable falls back regardless of qwenDownloaded flag`() {
        val downloaded = MiniBrainPolicy.resolve(SystemBrainAvailability.Unavailable("x"), qwenDownloaded = true)
        val notDownloaded = MiniBrainPolicy.resolve(SystemBrainAvailability.Unavailable("x"), qwenDownloaded = false)
        assertEquals(downloaded, notDownloaded)
    }
}
