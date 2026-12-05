package app.m1k3.ai.assistant.onboarding

import app.m1k3.ai.domain.avatar.LifeMood
import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file).
 * Context: Kev, 2026-12-05: "onboarding needs Conways game too". The field behind first run is
 * the chat's; these pin how fast it runs at each point of setup.
 * Confidence: 0.8. That it quickens while the brain downloads is mine.
 */
class OnboardingLifeMoodTest {
    @Test
    fun `the field idles while a brain is being picked`() {
        assertEquals(LifeMood.REST, OnboardingUiState().lifeMood)
    }

    @Test
    fun `the field quickens while the brain is on its way`() {
        assertEquals(LifeMood.THINKING, OnboardingUiState(downloadState = OnboardingDownloadState.Starting).lifeMood)
        assertEquals(
            LifeMood.THINKING,
            OnboardingUiState(downloadState = OnboardingDownloadState.Downloading(40, 400, 1000)).lifeMood,
        )
    }

    @Test
    fun `the field settles when the brain is in, and when the download failed`() {
        assertEquals(LifeMood.REST, OnboardingUiState(downloadState = OnboardingDownloadState.Complete).lifeMood)
        assertEquals(LifeMood.REST, OnboardingUiState(downloadState = OnboardingDownloadState.Failed("no network")).lifeMood)
    }
}
