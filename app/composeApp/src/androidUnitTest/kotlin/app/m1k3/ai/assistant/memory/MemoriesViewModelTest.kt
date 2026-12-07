package app.m1k3.ai.assistant.memory

import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.memory.KeptMemory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Memories screen's view model over a real book (an in-memory database): what is listed, what
 * can be added by hand, what is forgotten, and the filter.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — rewritten with the view model. The screen was a
 * search over a table nothing wrote to; these pinned that search. Prior: Unknown (the file was
 * unsigned). Confidence 0.85.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MemoriesViewModelTest {
    private var clock = 1_000L
    private val book = SqlMemoryBook(TestDatabaseFactory.createInMemoryDatabase(), "default") { clock++ }
    private val scope = TestScope(StandardTestDispatcher())

    private fun open(): MemoriesViewModel = MemoriesViewModel(book, scope).also { it.load() }.also { scope.advanceUntilIdle() }

    @Test
    fun `before anything is loaded the screen claims nothing`() {
        val state = MemoriesViewModel(book, scope).state.value

        assertFalse(state.loaded)
        assertTrue(state.shown.isEmpty())
    }

    @Test
    fun `it lists everything kept - newest first`() {
        book.keep("I'm vegetarian")
        book.keep("my dog is called Biscuit")

        val state = open().state.value

        assertTrue(state.loaded)
        assertEquals(listOf("my dog is called Biscuit", "I'm vegetarian"), state.shown.map { it.text })
    }

    @Test
    fun `a memory typed by hand is kept`() {
        val vm = open()

        vm.add("  I take my tea black ")
        scope.advanceUntilIdle()

        assertEquals(listOf("I take my tea black"), vm.state.value.shown.map { it.text })
        assertEquals(listOf("I take my tea black"), book.all().map { it.text })
    }

    @Test
    fun `an empty field adds nothing`() {
        val vm = open()
        assertFalse(MemoriesViewModel.canAdd("   "))

        vm.add("   ")
        scope.advanceUntilIdle()

        assertTrue(book.all().isEmpty())
    }

    @Test
    fun `the field takes no more than a memory may hold`() {
        assertEquals(KeptMemory.MAX_CHARS, MemoriesViewModel.draft("y".repeat(KeptMemory.MAX_CHARS + 50)).length)
        assertTrue(MemoriesViewModel.canAdd("I take my tea black"))
    }

    @Test
    fun `adding what is already kept adds no twin`() {
        book.keep("I'm vegetarian")
        val vm = open()

        vm.add("i'm vegetarian.")
        scope.advanceUntilIdle()

        assertEquals(1, vm.state.value.shown.size)
    }

    // From the pre-push review: a database that throws inside the screen's own scope took the app down.
    @Test
    fun `a book that cannot be read or written says so - and the screen stays up`() {
        val broken =
            object : app.m1k3.ai.domain.memory.MemoryBook {
                override fun all(): List<KeptMemory> = error("database closed")

                override fun keep(text: String): app.m1k3.ai.domain.memory.MemoryBook.Kept? = error("disk full")

                override fun forget(id: String): Unit = error("database closed")
            }
        val vm = MemoriesViewModel(broken, scope)

        vm.load()
        vm.add("I take my tea black")
        vm.forget("x")
        scope.advanceUntilIdle()

        assertTrue(vm.state.value.failed)
        assertTrue(vm.state.value.shown.isEmpty())
    }

    @Test
    fun `forgetting takes one memory off the list and out of the book`() {
        val veg = book.keep("I'm vegetarian")!!.memory
        book.keep("I work nights")
        val vm = open()

        vm.forget(veg.id)
        scope.advanceUntilIdle()

        assertEquals(listOf("I work nights"), vm.state.value.shown.map { it.text })
        assertEquals(listOf("I work nights"), book.all().map { it.text })
    }

    @Test
    fun `the filter narrows the list as it is typed - whatever the case`() {
        book.keep("I'm vegetarian")
        book.keep("my dog is called Biscuit")
        val vm = open()

        vm.updateQuery("BISC")

        assertEquals(listOf("my dog is called Biscuit"), vm.state.value.shown.map { it.text })
        vm.updateQuery("")
        assertEquals(2, vm.state.value.shown.size)
    }

    @Test
    fun `the filter is offered only once the list is long enough to need one`() {
        repeat(MemoriesUiState.FILTER_FROM - 1) { book.keep("fact number $it") }
        assertFalse(open().state.value.offersFilter)

        book.keep("one more")
        assertTrue(open().state.value.offersFilter)
    }

    @Test
    fun `a memory kept in a chat while the screen is open shows on the next load`() {
        val vm = open()
        book.keep("I'm vegetarian")

        vm.load()
        scope.advanceUntilIdle()

        assertEquals(1, vm.state.value.shown.size)
    }
}
