package app.m1k3.ai.assistant.memory

import app.m1k3.ai.domain.memory.KeptMemory
import app.m1k3.ai.domain.memory.MemoryBook
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Memories screen's state: everything the person asked M1K3 to remember, one they can add by
 * hand, one they can forget, and a filter once the list is long.
 *
 * Pure Kotlin: it takes a [CoroutineScope] rather than owning one (the shape of
 * [app.m1k3.ai.assistant.passages.DocumentsViewModel]), so a test passes a test scope and the
 * screen passes its own. The book is read and written on [io] when one is given.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — rewritten over [MemoryBook]. It was a search, on
 * submit, over a table nothing on the phone wrote to (Kev: "no memories either.."). It now lists
 * what is kept, adds and forgets. Prior: Unknown (the file was unsigned). Confidence 0.8
 * (MemoriesViewModelTest).
 */
class MemoriesViewModel(
    private val book: MemoryBook,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher? = null,
) {
    private val _state = MutableStateFlow(MemoriesUiState())
    val state: StateFlow<MemoriesUiState> = _state.asStateFlow()

    /**
     * Does [work] on the book and shows the list it returns. A book that throws is said on the
     * screen ([MemoriesUiState.failed]) and the list stays as it was: a database fault inside the
     * screen's own scope must not take the app down (pre-push review, 2026-12-07).
     */
    private fun onBook(work: MemoryBook.() -> List<KeptMemory>) {
        scope.launch {
            try {
                val kept = if (io != null) withContext(io) { book.work() } else book.work()
                _state.update { it.copy(memories = kept, loaded = true, failed = false) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(loaded = true, failed = true) }
            }
        }
    }

    /** Reads the book. Safe to call again: a memory kept in a chat shows on the next load. */
    fun load() = onBook { all() }

    fun updateQuery(text: String) {
        _state.update { it.copy(query = text) }
    }

    /** Keeps [text]. An empty one adds nothing; one already kept adds no twin. */
    fun add(text: String) {
        if (!canAdd(text)) return
        onBook {
            keep(text)
            all()
        }
    }

    fun forget(id: String) =
        onBook {
            forget(id)
            all()
        }

    companion object {
        /** The text being typed to add: it can hold no more than a memory may. The screen keeps it (it survives a turn of the phone). */
        fun draft(text: String): String = text.take(KeptMemory.MAX_CHARS)

        fun canAdd(text: String): Boolean = KeptMemory.clean(text) != null
    }
}

data class MemoriesUiState(
    val memories: List<KeptMemory> = emptyList(),
    val query: String = "",
    /** False until the book has been read once: an unread book is not an empty one. */
    val loaded: Boolean = false,
    /** The book could not be read or written just now. */
    val failed: Boolean = false,
) {
    /** What the list shows: everything, or what the filter's words are in. */
    val shown: List<KeptMemory>
        get() = if (query.isBlank()) memories else memories.filter { it.text.contains(query.trim(), ignoreCase = true) }

    /** A filter is offered once there is enough to look through. */
    val offersFilter: Boolean get() = memories.size >= FILTER_FROM

    companion object {
        const val FILTER_FROM = 8
    }
}
