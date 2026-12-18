package app.m1k3.ai.assistant.eval

import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class EvalDocumentsTest {
    @AfterTest
    fun tidy() = EvalDocuments.clear()

    @Test
    fun `a document held for a question is read back by its id`() =
        runTest {
            EvalDocuments.hold("rb-q1", "The visit is on Thursday.")

            assertEquals("The visit is on Thursday.", EvalDocuments.reader()("rb-q1"))
        }

    @Test
    fun `an id nobody held reads as no document`() =
        runTest {
            assertNull(EvalDocuments.reader()("rb-other"))
        }

    @Test
    fun `a released document is gone`() =
        runTest {
            EvalDocuments.hold("rb-q1", "text")
            EvalDocuments.release("rb-q1")

            assertNull(EvalDocuments.reader()("rb-q1"))
        }

    @Test
    fun `clear drops every document`() =
        runTest {
            EvalDocuments.hold("a", "one")
            EvalDocuments.hold("b", "two")
            EvalDocuments.clear()

            assertNull(EvalDocuments.reader()("a"))
            assertNull(EvalDocuments.reader()("b"))
        }
}
