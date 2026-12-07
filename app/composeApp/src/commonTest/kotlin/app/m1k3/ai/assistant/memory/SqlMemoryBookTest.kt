package app.m1k3.ai.assistant.memory

import app.m1k3.ai.assistant.database.MaDatabase
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The book of memories the person asked for, over the phone's (encrypted) database.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.85. Prior: none (new file).
 */
class SqlMemoryBookTest {
    private var clock = 1_000L

    private fun book(
        project: String = "default",
        database: MaDatabase = TestDatabaseFactory.createInMemoryDatabase(),
    ) = SqlMemoryBook(database, project) { clock++ }

    @Test
    fun `what is kept comes back - newest first - in the person's words`() {
        val book = book()
        book.keep("I'm vegetarian")
        book.keep("my dog is called Biscuit")

        assertEquals(listOf("my dog is called Biscuit", "I'm vegetarian"), book.all().map { it.text })
        assertTrue(book.all()[0].savedAt > book.all()[1].savedAt)
    }

    @Test
    fun `keeping says what was kept - cleaned to one line`() {
        val kept = book().keep("  I'm   vegetarian \n")

        assertEquals("I'm vegetarian", kept?.memory?.text)
        assertEquals(false, kept?.alreadyKept)
    }

    @Test
    fun `the same thing said twice is kept once - and the second time says so`() {
        val book = book()
        val first = book.keep("I'm vegetarian")
        val again = book.keep("i'm vegetarian.")

        assertEquals(true, again?.alreadyKept)
        assertEquals(first?.memory?.id, again?.memory?.id)
        assertEquals(1, book.all().size)
    }

    @Test
    fun `a phone keyboard's curly apostrophe does not make a second memory`() {
        val book = book()
        book.keep("I\u2019m vegetarian")
        val again = book.keep("I'm vegetarian")

        assertEquals(true, again?.alreadyKept)
        assertEquals(listOf("I'm vegetarian"), book.all().map { it.text })
    }

    @Test
    fun `nothing to keep is nothing kept`() {
        val book = book()

        assertNull(book.keep("   "))
        assertTrue(book.all().isEmpty())
    }

    @Test
    fun `a forgotten memory is gone - and only that one`() {
        val book = book()
        val veg = book.keep("I'm vegetarian")!!.memory
        book.keep("I work nights")

        book.forget(veg.id)

        assertEquals(listOf("I work nights"), book.all().map { it.text })
    }

    @Test
    fun `one project's book never shows or forgets another's - an eval run has its own`() {
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val mine = book("default", database)
        val evals = book("eval", database)
        val kept = mine.keep("I'm vegetarian")!!.memory
        evals.keep("my dog is called Biscuit")

        assertEquals(listOf("I'm vegetarian"), mine.all().map { it.text })
        assertEquals(listOf("my dog is called Biscuit"), evals.all().map { it.text })

        evals.forget(kept.id)
        assertEquals(1, mine.all().size)

        evals.forgetAll()
        assertTrue(evals.all().isEmpty())
        assertEquals(1, mine.all().size)
    }

    @Test
    fun `two kept in the same instant are two memories`() {
        val book = SqlMemoryBook(TestDatabaseFactory.createInMemoryDatabase(), "default") { 5L }
        book.keep("I'm vegetarian")
        book.keep("I work nights")

        assertEquals(2, book.all().size)
    }
}
