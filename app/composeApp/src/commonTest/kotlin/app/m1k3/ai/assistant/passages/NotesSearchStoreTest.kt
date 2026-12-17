package app.m1k3.ai.assistant.passages

import app.m1k3.ai.domain.download.NotesSearchState
import app.m1k3.ai.domain.download.StoredDownloadConsent
import app.m1k3.ai.domain.embedding.EmbeddingModelSpec
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.8: the rules of
 * when the notes model is fetched, over a stand-in for the fetch.
 * Context: Kev, 2026-12-11: "downloads should be handled via the user accepting them".
 * Review: Kev + claude-opus-5.5, 2026-12-17 — a dropped connection is tried again while the yes stands.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NotesSearchStoreTest {
    private var accepted = emptySet<String>()
    private val consent = StoredDownloadConsent({ accepted }, { accepted = it })
    private var here = false
    private var part = 0L
    private var fetches = 0
    private var arrivals = 0
    private var partsRemoved = 0
    private var filesRemoved = 0
    private var loads: suspend () -> Unit = {}
    private val steps = MutableSharedFlow<NotesSearchStore.Step>(extraBufferCapacity = 16)

    private fun TestScope.store(fetch: () -> Flow<NotesSearchStore.Step> = { fetches++; steps }) =
        NotesSearchStore(
            isHere = { here },
            partBytes = { part },
            consent = consent,
            fetch = fetch,
            removePart = { partsRemoved++; part = 0 },
            removeFile = { filesRemoved++; here = false },
            onHere = { arrivals++; loads() },
            scope = backgroundScope,
        )

    @Test
    fun `at launch with no file and no yes, nothing is fetched`() =
        runTest {
            part = 133_436_378 // an old self-started fetch got 40% of the way
            val store = store()
            store.start()
            runCurrent()
            assertEquals(NotesSearchState.Absent(percentHere = 40), store.state.value)
            assertEquals(0, fetches)
            assertEquals(0, arrivals)
        }

    @Test
    fun `at launch with the file here, it is loaded and notes without vectors are given them`() =
        runTest {
            here = true
            val store = store()
            store.start()
            runCurrent()
            assertEquals(NotesSearchState.Here, store.state.value)
            assertEquals(1, arrivals)
            assertEquals(0, fetches)
        }

    @Test
    fun `a yes starts the fetch, shows it arriving, and ends with the file here`() =
        runTest {
            val store = store()
            store.start()
            store.accept()
            runCurrent()
            assertTrue(consent.isAccepted(EmbeddingModelSpec.MODEL_ID))
            assertEquals(NotesSearchState.Fetching(null), store.state.value)
            steps.emit(NotesSearchStore.Step.Percent(12))
            runCurrent()
            assertEquals(NotesSearchState.Fetching(12), store.state.value)
            here = true
            steps.emit(NotesSearchStore.Step.Done)
            runCurrent()
            assertEquals(NotesSearchState.Here, store.state.value)
            assertEquals(1, arrivals)
            assertEquals(1, fetches)
        }

    @Test
    fun `a yes given before the app closed is still a yes when it opens again`() =
        runTest {
            consent.accept(EmbeddingModelSpec.MODEL_ID)
            part = 200_000_000
            val store = store()
            store.start()
            runCurrent()
            assertEquals(1, fetches, "they said yes to the file, not to one connection")
            assertTrue(store.state.value is NotesSearchState.Fetching)
        }

    @Test
    fun `a fetch that stops says so and gives its yes back, and a second touch is a new yes`() =
        runTest {
            val store = store()
            store.accept()
            runCurrent()
            part = 100_000_000
            steps.emit(NotesSearchStore.Step.Stopped("No connection."))
            runCurrent()
            assertEquals(NotesSearchState.Failed(NotesSearchStore.DID_NOT_FINISH), store.state.value)
            // The fetch is over, so its yes is too: left on record, the next launch would pick the
            // download up again with nothing asked, perhaps on mobile data (the bot's review, #977).
            assertFalse(consent.isAccepted(EmbeddingModelSpec.MODEL_ID))
            store.accept()
            runCurrent()
            assertEquals(2, fetches)
            assertTrue(consent.isAccepted(EmbeddingModelSpec.MODEL_ID))
        }

    // Kev's Pixel, 2026-12-15 and 16: the fetch died twice on a dropped connection minutes in, and
    // waited a day for him to open Settings. The yes was for this fetch: a drop is tried again, in
    // this sitting only, before it gives the yes back.
    @Test
    fun `a dropped connection is tried again while the yes stands`() =
        runTest {
            val store = store()
            store.accept()
            runCurrent()
            part = 200_000_000
            steps.emit(NotesSearchStore.Step.Stopped("Software caused connection abort", dropped = true))
            runCurrent()

            assertTrue(store.state.value is NotesSearchState.Fetching, "${store.state.value}")
            // Final review of #995: while it waits, the yes is not on record, so an app killed in the wait does not
            // pick the download up at its next launch with nothing asked. The try in this sitting has it back.
            assertFalse(consent.isAccepted(EmbeddingModelSpec.MODEL_ID), "no yes on record while it waits")
            assertEquals(1, fetches)
            advanceTimeBy(NotesSearchStore.RETRY_AFTER_MS.first() + 1)
            runCurrent()
            assertEquals(2, fetches)
            assertTrue(consent.isAccepted(EmbeddingModelSpec.MODEL_ID), "the try has its yes back")
        }

    @Test
    fun `a connection that keeps dropping gives up and gives its yes back`() =
        runTest {
            val store = store()
            store.accept()
            runCurrent()
            repeat(NotesSearchStore.RETRY_AFTER_MS.size + 1) {
                steps.emit(NotesSearchStore.Step.Stopped("Software caused connection abort", dropped = true))
                runCurrent()
                advanceTimeBy(NotesSearchStore.RETRY_AFTER_MS.last() + 1)
                runCurrent()
            }

            assertEquals(NotesSearchStore.RETRY_AFTER_MS.size + 1, fetches)
            assertEquals(NotesSearchState.Failed(NotesSearchStore.DID_NOT_FINISH), store.state.value)
            assertFalse(consent.isAccepted(EmbeddingModelSpec.MODEL_ID))
        }

    // Code review, 2026-12-17: a line that gets further before each drop should not run out of tries.
    @Test
    fun `a try that got further earns its tries back, and the wait shows how far it got`() =
        runTest {
            val store = store()
            store.accept()
            runCurrent()
            repeat(NotesSearchStore.RETRY_AFTER_MS.size + 2) { n ->
                part = 50_000_000L * (n + 1)
                steps.emit(NotesSearchStore.Step.Stopped("Software caused connection abort", dropped = true))
                runCurrent()
                assertEquals(NotesSearchState.Fetching(NotesSearchState.percentOf(part)), store.state.value)
                advanceTimeBy(NotesSearchStore.RETRY_AFTER_MS.last() + 1)
                runCurrent()
            }

            assertEquals(NotesSearchStore.RETRY_AFTER_MS.size + 3, fetches)
            assertTrue(consent.isAccepted(EmbeddingModelSpec.MODEL_ID))
        }

    // The bot's review of #995: a line that gains a few bytes a try must not earn its tries back for ever.
    @Test
    fun `a try that got only a little further does not earn its tries back`() =
        runTest {
            val store = store()
            store.accept()
            runCurrent()
            repeat(NotesSearchStore.RETRY_AFTER_MS.size + 1) {
                part += 100
                steps.emit(NotesSearchStore.Step.Stopped("Software caused connection abort", dropped = true))
                runCurrent()
                advanceTimeBy(NotesSearchStore.RETRY_AFTER_MS.last() + 1)
                runCurrent()
            }

            assertEquals(NotesSearchState.Failed(NotesSearchStore.DID_NOT_FINISH), store.state.value)
        }

    @Test
    fun `an app closed while the download waits to try again does not pick it up at the next launch`() =
        runTest {
            val store = store()
            store.accept()
            runCurrent()
            part = 100_000_000
            steps.emit(NotesSearchStore.Step.Stopped("Software caused connection abort", dropped = true))
            runCurrent()

            // The process is killed in the wait; a new one starts.
            val next = store()
            next.start()
            runCurrent()

            assertEquals(1, fetches, "nothing fetched unasked")
        }

    @Test
    fun `cancel while waiting to try again fetches nothing more`() =
        runTest {
            val store = store()
            store.accept()
            runCurrent()
            steps.emit(NotesSearchStore.Step.Stopped("Software caused connection abort", dropped = true))
            runCurrent()
            store.cancel()
            advanceTimeBy(NotesSearchStore.RETRY_AFTER_MS.last() + 1)
            runCurrent()

            assertEquals(1, fetches)
            assertFalse(consent.isAccepted(EmbeddingModelSpec.MODEL_ID))
        }

    @Test
    fun `a second yes while it is arriving starts no second fetch`() =
        runTest {
            val store = store()
            store.accept()
            store.accept()
            runCurrent()
            assertEquals(1, fetches)
        }

    @Test
    fun `cancel takes the yes back and throws the half file away`() =
        runTest {
            var stopped = false
            val store =
                store(fetch = {
                    fetches++
                    flow {
                        emit(NotesSearchStore.Step.Percent(30))
                        try {
                            awaitCancellation()
                        } finally {
                            stopped = true
                        }
                    }
                })
            store.accept()
            runCurrent()
            part = 100_000_000
            store.cancel()
            runCurrent()
            assertTrue(stopped)
            assertFalse(consent.isAccepted(EmbeddingModelSpec.MODEL_ID))
            assertEquals(1, partsRemoved)
            assertEquals(NotesSearchState.Absent(percentHere = 0), store.state.value)
        }

    @Test
    fun `not now on a half file left by an old build can throw it away without ever fetching`() =
        runTest {
            part = 133_436_378
            val store = store()
            store.start()
            store.cancel()
            runCurrent()
            assertEquals(1, partsRemoved)
            assertEquals(0, fetches)
            assertEquals(NotesSearchState.Absent(percentHere = 0), store.state.value)
        }

    @Test
    fun `a yes with nothing fetched yet is not picked up at the next launch`() =
        runTest {
            // Only a fetch that got somewhere resumes by itself. A yes with no part of the file
            // behind it (a file that failed its check, or a process that died at once) is asked again.
            consent.accept(EmbeddingModelSpec.MODEL_ID)
            val store = store()
            store.start()
            runCurrent()
            assertEquals(0, fetches)
            assertFalse(consent.isAccepted(EmbeddingModelSpec.MODEL_ID))
            assertEquals(NotesSearchState.Absent(), store.state.value)
        }

    @Test
    fun `launch happens once however often the screen is rebuilt`() =
        runTest {
            here = true
            val store = store()
            store.start()
            store.start() // a rotation: the activity is made again in the same process
            runCurrent()
            assertEquals(1, arrivals)
        }

    @Test
    fun `a file found whole uses up any yes still on record`() =
        runTest {
            consent.accept(EmbeddingModelSpec.MODEL_ID) // the process died between the file landing and the yes being used up
            here = true
            val store = store()
            store.start()
            runCurrent()
            assertFalse(consent.isAccepted(EmbeddingModelSpec.MODEL_ID), "or the next time the file is gone it would be fetched unasked")
        }

    @Test
    fun `not now after a fetch that stopped takes the yes back and keeps what was fetched`() =
        runTest {
            val store = store()
            store.accept()
            runCurrent()
            part = 100_000_000
            steps.emit(NotesSearchStore.Step.Stopped("No connection."))
            runCurrent()

            store.decline()

            assertFalse(consent.isAccepted(EmbeddingModelSpec.MODEL_ID), "so the next launch does not fetch")
            assertEquals(0, partsRemoved)
            assertEquals(NotesSearchState.Absent(percentHere = 29), store.state.value)
        }

    @Test
    fun `a step that arrives after cancel changes nothing`() =
        runTest {
            val store = store()
            store.accept()
            runCurrent()
            store.cancel()
            steps.emit(NotesSearchStore.Step.Percent(50))
            runCurrent()
            assertEquals(NotesSearchState.Absent(), store.state.value)
        }

    @Test
    fun `a file that is here and will not load says so, and a yes throws it away and fetches again`() =
        runTest {
            here = true
            loads = { error("a torn file") }
            val store = store()
            store.start()
            runCurrent()
            assertEquals(NotesSearchState.Broken, store.state.value)
            assertEquals(0, fetches)

            loads = {}
            store.accept()
            runCurrent()
            assertEquals(1, filesRemoved)
            assertEquals(1, fetches)
            assertTrue(consent.isAccepted(EmbeddingModelSpec.MODEL_ID))
            assertTrue(store.state.value is NotesSearchState.Fetching)
        }

    @Test
    fun `a fetch that stopped is not picked up at the next launch`() =
        runTest {
            val first = store()
            first.accept()
            runCurrent()
            part = 100_000_000
            steps.emit(NotesSearchStore.Step.Stopped("No connection."))
            runCurrent()

            val nextLaunch = store()
            nextLaunch.start()
            runCurrent()

            assertEquals(1, fetches, "only the first, which the person asked for")
            assertEquals(NotesSearchState.Absent(percentHere = 29), nextLaunch.state.value)
        }

    @Test
    fun `a file that lands and will not load says so at once, not at the next launch`() =
        runTest {
            loads = { error("a torn file") }
            val store = store()
            store.accept()
            runCurrent()
            here = true
            steps.emit(NotesSearchStore.Step.Done)
            runCurrent()
            assertEquals(NotesSearchState.Broken, store.state.value)
        }
}
