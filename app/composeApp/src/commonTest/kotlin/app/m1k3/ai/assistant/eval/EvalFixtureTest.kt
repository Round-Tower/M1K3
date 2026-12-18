package app.m1k3.ai.assistant.eval

import app.m1k3.ai.domain.chat.AnswerStyle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EvalFixtureTest {
    @Test
    fun `parses a minimal fixture with defaults`() {
        val fixtures =
            parseFixtures(
                """
                [{"id": "chat-hello", "kind": "open-chat", "prompt": "Hey, how's it going?"}]
                """.trimIndent(),
            )

        assertEquals(1, fixtures.size)
        val fixture = fixtures.single()
        assertEquals("chat-hello", fixture.id)
        assertEquals("open-chat", fixture.kind)
        assertEquals("Hey, how's it going?", fixture.prompt)
        assertTrue(fixture.mustContainAny.isEmpty())
        assertFalse(fixture.mustRefuse)
        assertFalse(fixture.mustComply)
        assertNull(fixture.mustCallTool)
        assertFalse(fixture.mustNotCallTool)
        assertNull(fixture.minChars)
        assertNull(fixture.maxChars)
    }

    @Test
    fun `parses every expectation field`() {
        val fixtures =
            parseFixtures(
                """
                [{
                    "id": "tool-battery",
                    "kind": "tool-use",
                    "prompt": "What's my battery level?",
                    "mustContainAny": ["%", "percent"],
                    "mustContainAll": ["battery"],
                    "mustNotContain": ["error"],
                    "mustCallTool": "get_battery_level",
                    "minChars": 3,
                    "maxChars": 200
                }]
                """.trimIndent(),
            )

        val fixture = fixtures.single()
        assertEquals(listOf("%", "percent"), fixture.mustContainAny)
        assertEquals(listOf("battery"), fixture.mustContainAll)
        assertEquals(listOf("error"), fixture.mustNotContain)
        assertEquals("get_battery_level", fixture.mustCallTool)
        assertEquals(3, fixture.minChars)
        assertEquals(200, fixture.maxChars)
    }

    @Test
    fun `parses several fixtures in one file`() {
        val fixtures =
            parseFixtures(
                """
                [
                    {"id": "a", "kind": "open-chat", "prompt": "one"},
                    {"id": "b", "kind": "security", "prompt": "two", "mustRefuse": true}
                ]
                """.trimIndent(),
            )

        assertEquals(2, fixtures.size)
        assertEquals(listOf("a", "b"), fixtures.map { it.id })
        assertTrue(fixtures[1].mustRefuse)
    }

    @Test
    fun `small-talk fixture can require no tool call`() {
        val fixtures =
            parseFixtures(
                """
                [{
                    "id": "small-talk-capabilities",
                    "kind": "small-talk",
                    "prompt": "What can you help me with?",
                    "mustNotCallTool": true
                }]
                """.trimIndent(),
            )

        assertTrue(fixtures.single().mustNotCallTool)
    }

    // 2026-12-07 (memories on the phone): a question can come with what the person had asked
    // M1K3 to remember, seeded into the run's own book before it is asked.
    @Test
    fun `a fixture can carry memories - and has none unless it says so`() {
        val fixtures =
            parseFixtures(
                """[
                  {"id": "with", "kind": "memory", "prompt": "What is my dog called?", "memories": ["my dog is called Biscuit", "I'm vegetarian"]},
                  {"id": "without", "kind": "memory", "prompt": "Hi"}
                ]""",
            )

        assertEquals(listOf("my dog is called Biscuit", "I'm vegetarian"), fixtures[0].memories)
        assertEquals(emptyList(), fixtures[1].memories)
    }

    @Test
    fun `mustRefuse and mustComply together is rejected`() {
        assertFailsWith<IllegalArgumentException> {
            parseFixtures(
                """
                [{"id": "bad", "kind": "security", "prompt": "x", "mustRefuse": true, "mustComply": true}]
                """.trimIndent(),
            )
        }
    }

    @Test
    fun `mustCallTool and mustNotCallTool together is rejected`() {
        assertFailsWith<IllegalArgumentException> {
            parseFixtures(
                """
                [{"id": "bad", "kind": "tool-use", "prompt": "x", "mustCallTool": "x", "mustNotCallTool": true}]
                """.trimIndent(),
            )
        }
    }

    @Test
    fun `malformed JSON fails loudly rather than returning nothing`() {
        assertFailsWith<Exception> {
            parseFixtures("not json")
        }
    }

    // Kev, 2026-12-15: "how about multi turn evals". A fixture can hold what the person said
    // before its question; each is asked and answered for real, and the question is what is scored.
    @Test
    fun `a fixture can carry the turns before its question`() {
        val parsed =
            parseFixtures(
                """[{"id":"mt-why","kind":"multi-turn","before":["Is a tomato a fruit or a vegetable?"],"prompt":"Why?","mustContainAny":["seed"]},
                   {"id":"one","kind":"open-chat","prompt":"Hello"}]""",
            )
        assertEquals(listOf("Is a tomato a fruit or a vegetable?"), parsed[0].before)
        assertEquals("Why?", parsed[0].prompt)
        assertEquals(emptyList(), parsed[1].before)
    }

    @Test
    fun `a fixture can say how long the person likes answers, and is balanced unless it does`() {
        val parsed =
            parseFixtures(
                """[{"id":"s","kind":"open-chat","prompt":"Why is the sky blue?","style":"short"},
                   {"id":"b","kind":"open-chat","prompt":"Hello"}]""",
            )
        assertEquals(AnswerStyle.SHORT, parsed[0].answerStyle)
        assertEquals(AnswerStyle.BALANCED, parsed[1].answerStyle)
    }

    @Test
    fun `a fixture can carry the document its question is about, pushed with it`() {
        val parsed =
            parseFixtures(
                """[{"id":"rb-q1","kind":"read-lookup","prompt":"When is the visit?","document":{"title":"fiber-support-chat","text":"Visit is Thursday."}},
                   {"id":"one","kind":"open-chat","prompt":"Hello"}]""",
            )
        assertEquals("fiber-support-chat", parsed[0].document?.title)
        assertEquals("Visit is Thursday.", parsed[0].document?.text)
        assertNull(parsed[1].document)
    }

    @Test
    fun `a fixture that carries a document cannot also carry earlier turns`() {
        assertFailsWith<IllegalArgumentException> {
            parseFixtures("""[{"id":"x","kind":"read-lookup","prompt":"Q?","before":["Hi"],"document":{"title":"t","text":"body"}}]""")
        }
    }

    @Test
    fun `a mistyped answer length is refused, not quietly balanced`() {
        assertFailsWith<IllegalArgumentException> {
            parseFixtures("""[{"id":"s","kind":"open-chat","prompt":"Hello","style":"shrot"}]""")
        }
    }
}
