package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.design.components.brainArrivalFacts
import app.m1k3.ai.domain.ai.M1K3Tier
import app.m1k3.ai.domain.chat.BrainArrival

/**
 * A brain's download or wake-up as the chat shows it: the phase, the short
 * name of the brain it is about, and the numbers. The row under the face
 * draws it before a conversation starts; one line beside the brain chip says
 * it once there is a transcript in the way.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.8 (pure and
 * tested). Prior: none (new file); it was a private function in ChatScreen
 * that named a download after the brain in use, not the one being fetched
 * (found in review the same day).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — `sees` rides here, worked out from the same model
 * the name comes from. The chat had read it off the brain in use, so fetching Big from Mini never
 * said Big can see, and fetching Lil from Big said Lil can (pre-push review). Confidence 0.8.
 */
data class BrainArrivalStatus(
    val phase: BrainArrival.Phase,
    val name: String,
    val facts: String?,
    /** Whether the brain this row is ABOUT can look at a picture (it has a projector), not the one in use. */
    val sees: Boolean = false,
) {
    /** One line for where the row has no room: "Fetching Big · 42% · 1176 MB of 2800 MB". */
    val line: String
        get() = listOfNotNull(BrainArrival.lines(phase, name, sees = false).first(), facts).joinToString(" · ")
}

/** What to show for this state, or null when no brain is arriving. */
fun ChatUiState.brainArrival(): BrainArrivalStatus? =
    when (val download = modelDownload) {
        is ModelDownloadState.Starting -> {
            BrainArrivalStatus(BrainArrival.Phase.Fetching(0.0), shortBrainName(download.modelName), null, seesByName(download.modelName))
        }

        is ModelDownloadState.InProgress -> {
            // From the megabytes when they are known: a whole-number percent sits
            // at 0 for the first 28 MB of Big, and a started download must not look stalled.
            val fraction =
                if (download.totalMB > 0) {
                    (download.downloadedMB.toDouble() / download.totalMB).coerceIn(0.0, 1.0)
                } else {
                    download.progressPercent / 100.0
                }
            BrainArrivalStatus(
                phase = BrainArrival.phase(downloadFraction = fraction, isLoading = true) ?: BrainArrival.Phase.Waking,
                name = shortBrainName(download.modelName),
                facts = brainArrivalFacts(fraction, download.downloadedMB, download.totalMB),
                sees = seesByName(download.modelName),
            )
        }

        is ModelDownloadState.Complete -> {
            BrainArrivalStatus(BrainArrival.Phase.Arrived, shortBrainName(download.modelName), null, seesByName(download.modelName))
        }

        is ModelDownloadState.Failed -> {
            null
        }

        null -> {
            if (engineState is EngineState.Loading) {
                BrainArrivalStatus(BrainArrival.Phase.Waking, shortBrainName(currentModel.displayName), null, seesByName(currentModel.displayName))
            } else {
                null
            }
        }
    }

/** Whether the tier behind this model name can look and listen. */
private fun seesByName(modelDisplayName: String): Boolean =
    M1K3Tier.all().find { it.model.displayName == modelDisplayName }?.looksAndListens == true

/** "Big" for the model behind Big M1K3; a model no tier offers keeps its own name. */
private fun shortBrainName(modelDisplayName: String): String =
    M1K3Tier
        .all()
        .find { it.model.displayName == modelDisplayName }
        ?.displayName
        ?.removeSuffix(" M1K3")
        ?: modelDisplayName
