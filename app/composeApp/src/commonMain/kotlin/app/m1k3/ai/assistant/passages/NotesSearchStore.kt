package app.m1k3.ai.assistant.passages

import app.m1k3.ai.assistant.utils.Logger
import app.m1k3.ai.domain.download.DownloadConsent
import app.m1k3.ai.domain.download.NotesSearchState
import app.m1k3.ai.domain.embedding.EmbeddingModelSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val logger = Logger.withTag("NotesSearchStore")

/**
 * The one owner of the notes model's file (the embedder): whether it is here, and the only way it
 * is ever fetched. Until 2026-12-11 the embedding engine fetched the file itself whenever anything
 * asked it to load: at every launch, at a chat turn, at an import. Now loading never fetches, and a
 * fetch starts only from [accept], which a card and a Settings row call when the person says yes.
 *
 * - [start] runs once a process: with the file here it loads it and gives vectors to notes that
 *   have none; with a yes on record and part of the file fetched (a fetch the app's closing cut
 *   short), it picks the fetch up again; otherwise it does nothing, and says how far any old half
 *   got. A fetch that stopped by itself gave its yes back, so it is never picked up unasked.
 * - [cancel] takes the yes back and throws the half file away; [decline] takes the yes back and
 *   keeps what was fetched.
 *
 * The shape is KokoroVoiceStore's (the voice was already fetched only on a touch). The two should
 * become one store: left for a follow-up, so that a file fetched this carefully is not rewritten
 * in the same change that adds another.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.75: the rules are
 * tested over a stand-in fetch; the real fetch, the load and the backfill are seen only on a device.
 * Review: Kev + claude-fable-5.2, 2026-12-11 (the pre-push reviews) — [start] ran at every rebuild of
 * the activity (a rotation restarted a stopped fetch and doubled the backfill), picked up a yes
 * with nothing fetched behind it, and left a yes beside a landed file; a late step could repaint
 * "Downloading" after a cancel; "Not now" on a stopped fetch took nothing back ([decline]); and a
 * file that was here and would not load read as "On this phone" for ever ([NotesSearchState.Broken]).
 * Context: Kev, 2026-12-11: "downloads should be handled via the user accepting them, with a nice
 * animation for each required".
 * Review: Kev + claude-opus-5.5, 2026-12-17 — a dropped connection ([Step.Stopped.dropped]) is tried again,
 * [RETRY_AFTER_MS], before the fetch gives its yes back: on Kev's Pixel it died twice on a drop minutes in and
 * waited a day for him to open Settings. The tries are this sitting's only: the yes is off record while a try
 * waits (final review of #995), so it never outlives a fetch that stopped or an app killed in the wait. A try that got further earns the tries back. The yes never named a network, so a retry
 * may finish on mobile data where the drop was on Wi-Fi, as the first try could have. Confidence 0.8: tested
 * over the stand-in; the real drop is seen only on a phone.
 */
class NotesSearchStore(
    private val isHere: () -> Boolean,
    private val partBytes: () -> Long,
    private val consent: DownloadConsent,
    private val fetch: () -> Flow<Step>,
    private val removePart: () -> Unit,
    /** Throws the finished file away (letting go of an engine that holds it first): only for one that would not load, after a yes. */
    private val removeFile: suspend () -> Unit,
    /** The file is on the phone: load the engine, and give vectors to notes saved without one. Throws when it will not load. */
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
            /** The connection dropped (not a wrong file or a refusal): worth trying again from where it got to. */
            val dropped: Boolean = false,
        ) : Step
    }

    private var broken = false
    private val current = MutableStateFlow(resting())
    val state: StateFlow<NotesSearchState> = current.asStateFlow()

    private var job: Job? = null
    private var started = false

    /** Goes up at every fetch and every cancel: a step from an older fetch finds it moved on and changes nothing. */
    private var turn = 0
    private val arriving = Mutex()

    private fun resting(): NotesSearchState =
        when {
            isHere() && broken -> NotesSearchState.Broken
            isHere() -> NotesSearchState.Here
            else -> NotesSearchState.Absent(NotesSearchState.percentOf(partBytes()))
        }

    /**
     * At launch, once a process (an activity is rebuilt on every rotation). Never the start of a
     * fetch nobody accepted, and never the restart of one that had fetched nothing.
     */
    @Synchronized
    fun start() {
        if (started) return
        started = true
        when {
            isHere() -> {
                // A yes still on record beside a whole file is used up: it is not a standing one.
                consent.withdraw(ID)
                current.value = resting()
                scope.launch { arrive() }
            }
            consent.isAccepted(ID) && partBytes() > 0 -> fetchNow()
            else -> {
                consent.withdraw(ID)
                current.value = resting()
            }
        }
    }

    /** The person said yes, on a control that named the size and the host. The only way a fetch begins. */
    @Synchronized
    fun accept() {
        if (isHere() && !broken) {
            current.value = resting()
            scope.launch { arrive() }
            return
        }
        consent.accept(ID)
        fetchNow(throwAwayFirst = broken)
    }

    /** The person changed their mind, or said no to an old half file: the yes and the half both go. */
    @Synchronized
    fun cancel() {
        turn++
        job?.cancel()
        consent.withdraw(ID)
        removePart()
        current.value = resting()
    }

    /** "Not now" after a fetch that stopped: the yes goes, so nothing resumes; what was fetched stays for a later yes. */
    @Synchronized
    fun decline() {
        if (job?.isActive == true) return
        consent.withdraw(ID)
        current.value = resting()
    }

    @Synchronized
    private fun show(
        mine: Int,
        state: NotesSearchState,
    ) {
        if (mine == turn) current.value = state
    }

    private fun fetchNow(throwAwayFirst: Boolean = false) {
        if (job?.isActive == true) return
        val mine = ++turn
        current.value = NotesSearchState.Fetching(null)
        val before = job
        job =
            scope.launch {
                // A fetch just cancelled may still be letting go of the file: two at once would be refused.
                before?.join()
                try {
                    if (throwAwayFirst) {
                        removeFile()
                        broken = false
                    }
                    var tries = 0
                    while (true) {
                        val partBefore = partBytes()
                        // Done and Stopped are the fetch's last word: stop listening there, so the next
                        // yes starts a new fetch instead of waiting on one that has nothing more to say.
                        var last: Step? = null
                        fetch()
                            .transformWhile { step ->
                                emit(step)
                                step is Step.Percent
                            }.collect { step ->
                                last = step
                                when (step) {
                                    is Step.Percent -> show(mine, NotesSearchState.Fetching(step.value))
                                    Step.Done -> {
                                        show(mine, resting())
                                        if (isHere()) arrive(inFetch = mine)
                                    }
                                    is Step.Stopped -> {}
                                }
                            }
                        val stop = last as? Step.Stopped ?: break
                        // A try that got [MIN_GAIN_BYTES] further earns its tries back: a flaky line still gets there
                        // (code review), and one that gains a few bytes a try does not wait for ever (the bot's review of #995).
                        if (partBytes() - partBefore >= MIN_GAIN_BYTES) tries = 0
                        val wait = RETRY_AFTER_MS.getOrNull(tries)
                        if (!stop.dropped || wait == null) {
                            logger.w { "The notes model's fetch stopped: ${stop.why}" }
                            stopped(mine)
                            break
                        }
                        tries++
                        logger.i {
                            "The notes model's connection dropped; trying again in ${wait / 1000} s ($tries of ${RETRY_AFTER_MS.size})"
                        }
                        // The bar stays where the fetch got to while it waits.
                        show(mine, NotesSearchState.Fetching(NotesSearchState.percentOf(partBytes())))
                        // No yes on record while it waits: an app killed in the wait must not pick the download up
                        // at its next launch with nothing asked ([start]). The try in this sitting has it back.
                        consent.withdraw(ID)
                        delay(wait)
                        consent.accept(ID)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    logger.w(e) { "The notes model's fetch failed" }
                    stopped(mine)
                }
            }
    }

    /**
     * The fetch is over without the file: it says so, and its yes goes with it. Left on record,
     * the yes would let the next launch pick the download up again with nothing asked, perhaps on
     * mobile data. What resumes by itself is only a fetch the app's closing cut short ([start]):
     * that one never reached here. "Try again" is a new yes.
     */
    @Synchronized
    private fun stopped(mine: Int) {
        if (mine != turn) return
        consent.withdraw(ID)
        current.value = NotesSearchState.Failed(DID_NOT_FINISH)
    }

    /**
     * Loads the file and backfills. One at a time; a file that will not load is said to be
     * [NotesSearchState.Broken], at once. [inFetch] is the fetch this was called from, if any: that
     * fetch's own job is still running here, so "no fetch is running" cannot be what lets it speak.
     */
    private suspend fun arrive(inFetch: Int? = null) {
        arriving.withLock {
            try {
                onHere()
                broken = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                logger.w(e) { "The notes model is here but did not load" }
                broken = true
            }
            synchronized(this) {
                val mayShow = if (inFetch != null) inFetch == turn else job?.isActive != true
                if (mayShow) current.value = resting()
            }
        }
    }

    companion object {
        const val ID = EmbeddingModelSpec.MODEL_ID
        const val DID_NOT_FINISH = "The download stopped. Check the connection and try again."

        /** How long to wait before each try after a dropped connection: about two minutes in all, then it stops. */
        val RETRY_AFTER_MS = listOf(10_000L, 30_000L, 90_000L)

        /** How much further a try must get to earn the tries back. */
        const val MIN_GAIN_BYTES = 1_000_000L
    }
}
