package app.m1k3.ai.assistant.passages

import app.m1k3.ai.assistant.utils.Logger
import app.m1k3.ai.domain.download.DownloadConsent
import app.m1k3.ai.domain.download.NotesSearchState
import app.m1k3.ai.domain.embedding.EmbeddingModelSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch

private val logger = Logger.withTag("NotesSearchStore")

/**
 * The one owner of the notes model's file (the embedder): whether it is here, and the only way it
 * is ever fetched. Until 2026-12-11 the embedding engine fetched the file itself whenever anything
 * asked it to load: at every launch, at a chat turn, at an import. Now loading never fetches, and a
 * fetch starts only from [accept], which a card and a Settings row call when the person says yes.
 *
 * - [start] runs once at launch: with the file here it loads it and gives vectors to notes that
 *   have none; with a yes on record and no file, it picks the fetch up again (they said yes to the
 *   file, not to one connection); otherwise it does nothing, and says how far any old half got.
 * - [cancel] takes the yes back and throws the half file away.
 *
 * The shape is KokoroVoiceStore's (the voice was already fetched only on a touch). The two should
 * become one store: left for a follow-up, so that a file fetched this carefully is not rewritten
 * in the same change that adds another.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.75: the rules are
 * tested over a stand-in fetch; the real fetch, the load and the backfill are seen only on a device.
 * Context: Kev, 2026-12-11: "downloads should be handled via the user accepting them, with a nice
 * animation for each required".
 */
class NotesSearchStore(
    private val isHere: () -> Boolean,
    private val partBytes: () -> Long,
    private val consent: DownloadConsent,
    private val fetch: () -> Flow<Step>,
    private val removePart: () -> Unit,
    /** The file is on the phone: load the engine, and give vectors to notes saved without one. */
    private val onHere: suspend () -> Unit,
    private val scope: CoroutineScope,
) {
    /** One thing the fetch says on its way. */
    sealed interface Step {
        data class Percent(
            val value: Int?,
        ) : Step

        data object Done : Step

        data class Stopped(
            val why: String,
        ) : Step
    }

    private val current = MutableStateFlow(resting())
    val state: StateFlow<NotesSearchState> = current.asStateFlow()

    private var job: Job? = null

    private fun resting(): NotesSearchState =
        if (isHere()) NotesSearchState.Here else NotesSearchState.Absent(NotesSearchState.percentOf(partBytes()))

    /** At launch. Never the start of a fetch nobody accepted. */
    @Synchronized
    fun start() {
        when {
            isHere() -> {
                current.value = NotesSearchState.Here
                scope.launch { arrive() }
            }
            consent.isAccepted(ID) -> fetchNow()
            else -> current.value = resting()
        }
    }

    /** The person said yes, on a control that named the size and the host. The only way a fetch begins. */
    @Synchronized
    fun accept() {
        if (isHere()) {
            start()
            return
        }
        consent.accept(ID)
        fetchNow()
    }

    /** The person changed their mind, or said no to an old half file: the yes and the half both go. */
    @Synchronized
    fun cancel() {
        job?.cancel()
        job = null
        consent.withdraw(ID)
        removePart()
        current.value = resting()
    }

    private fun fetchNow() {
        if (job?.isActive == true) return
        current.value = NotesSearchState.Fetching(null)
        job =
            scope.launch {
                try {
                    // Done and Stopped are the fetch's last word: stop listening there, so the next
                    // yes starts a new fetch instead of waiting on one that has nothing more to say.
                    fetch()
                        .transformWhile { step ->
                            emit(step)
                            step is Step.Percent
                        }.collect { step ->
                            when (step) {
                                is Step.Percent -> current.value = NotesSearchState.Fetching(step.value)
                                Step.Done -> {
                                    current.value = resting()
                                    if (isHere()) arrive()
                                }
                                is Step.Stopped -> {
                                    logger.w { "The notes model's fetch stopped: ${step.why}" }
                                    current.value = NotesSearchState.Failed(DID_NOT_FINISH)
                                }
                            }
                        }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    logger.w(e) { "The notes model's fetch failed" }
                    current.value = NotesSearchState.Failed(DID_NOT_FINISH)
                }
            }
    }

    private suspend fun arrive() {
        try {
            onHere()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            logger.w(e) { "The notes model is here but did not load" }
        }
    }

    companion object {
        const val ID = EmbeddingModelSpec.MODEL_ID
        const val DID_NOT_FINISH = "The download stopped. Check the connection and try again."
    }
}
