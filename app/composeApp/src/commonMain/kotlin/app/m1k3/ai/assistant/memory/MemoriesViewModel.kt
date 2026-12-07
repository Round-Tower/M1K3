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

    private suspend fun <T> onBook(work: MemoryBook.() -> T): T = if (io != null) withContext(io) { book.work() } else book.work()

    /** Reads the book. Safe to call again: a memory kept in a chat shows on the next load. */
    fun load() {
        scope.launch {
            val kept = onBook { all() }
            _state.update { it.copy(memories = kept, loaded = true) }
        }
    }

    fun updateQuery(text: String) {
        _state.update { it.copy(query = text) }
    }

    /** The text being typed to add. It can hold no more than a memory may. */
    fun updateDraft(text: String) {
        _state.update { it.copy(draft = text.take(KeptMemory.MAX_CHARS)) }
    }

    /** Keeps the draft. An empty one adds nothing; one already kept adds no twin. */
    fun add() {
        val draft = _state.value.draft
        if (KeptMemory.clean(draft) == null) return
        scope.launch {
            val kept =
                onBook {
                    keep(draft)
                    all()
                }
            _state.update { it.copy(memories = kept, draft = "", loaded = true) }
        }
    }

    fun forget(id: String) {
        scope.launch {
            val kept =
                onBook {
                    forget(id)
                    all()
                }
            _state.update { it.copy(memories = kept, loaded = true) }
        }
    }
}

data class MemoriesUiState(
    val memories: List<KeptMemory> = emptyList(),
    val query: String = "",
    val draft: String = "",
    /** False until the book has been read once: an unread book is not an empty one. */
    val loaded: Boolean = false,
) {
    /** What the list shows: everything, or what the filter's words are in. */
    val shown: List<KeptMemory>
        get() = if (query.isBlank()) memories else memories.filter { it.text.contains(query.trim(), ignoreCase = true) }

    val canAdd: Boolean get() = KeptMemory.clean(draft) != null

    /** A filter is offered once there is enough to look through. */
    val offersFilter: Boolean get() = memories.size >= FILTER_FROM

    companion object {
        const val FILTER_FROM = 8
    }
}
