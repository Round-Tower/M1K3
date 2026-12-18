package app.m1k3.ai.domain.read

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-17. Prior: ports ReadContextTests.swift's ReadCompressorTests
 * (Kev + claude-opus-5.5, 2026-11-14, Confidence 0.8).
 * Context: Kev, 17 Dec: Android reads documents (the Mac's measured read route, 50/53 on its blind set with
 * the 12B). The Mac's cases first, then the ones the port adds because Kotlin counts UTF-16 units (a hard
 * slice must not split an emoji), rounds half to even where Swift rounds away from zero (the even spread),
 * and has no Swift Set order to lean on. Confidence: 0.8.
 */
class ReadCompressorTest {
    /** Paragraph `index` of a long document: unique filler words plus a marker. */
    private fun paragraph(
        index: Int,
        extra: String = "",
    ): String {
        val filler = (0 until 40).joinToString(" ") { "word${index}x$it" }
        return "Paragraph $index. $filler $extra".trim { it == ' ' || it == '\t' }
    }

    private fun document(
        count: Int,
        inject: Map<Int, String> = emptyMap(),
    ): String = (0 until count).joinToString("\n\n") { paragraph(it, inject[it] ?: "") }

    @Test
    fun `text that fits comes back whole and uncut`() {
        val fit = ReadCompressor.fit("Short note.", question = "what?", budget = 100, strategy = ReadCompressor.Strategy.EXTRACTIVE)
        assertEquals("Short note.", fit.text)
        assertFalse(fit.cut)
    }

    @Test
    fun `head keeps the start and marks the cut`() {
        val fit = ReadCompressor.fit(document(30), question = "anything", budget = 1500, strategy = ReadCompressor.Strategy.HEAD)
        assertTrue(fit.cut)
        assertTrue(fit.text.startsWith("Paragraph 0."))
        assertTrue(fit.text.length <= 1500)
        assertFalse(fit.text.contains("Paragraph 29."))
        assertTrue(fit.text.endsWith(ReadCompressor.GAP_MARKER))
    }

    @Test
    fun `extractive keeps the passage that answers, from the middle, under the budget`() {
        val doc = document(40, mapOf(21 to "The harbour toll for a kayak is twelve euros."))
        val fit =
            ReadCompressor.fit(
                doc,
                question = "What is the kayak toll?",
                budget = 1500,
                strategy = ReadCompressor.Strategy.EXTRACTIVE,
            )
        assertTrue(fit.cut)
        assertTrue(fit.text.contains("kayak is twelve euros"))
        assertTrue(fit.text.length <= 1500)
        assertTrue(fit.text.contains(ReadCompressor.GAP_MARKER))
    }

    @Test
    fun `extractive keeps the lead and the document's order`() {
        val doc = document(40, mapOf(30 to "Kayak tolls rise in May.", 12 to "The kayak shed is blue."))
        val fit = ReadCompressor.fit(doc, question = "kayak", budget = 2000, strategy = ReadCompressor.Strategy.EXTRACTIVE)
        assertTrue(fit.text.startsWith("Paragraph 0."))
        val shed = fit.text.indexOf("kayak shed")
        val tolls = fit.text.indexOf("Kayak tolls")
        assertTrue(shed >= 0 && tolls >= 0)
        assertTrue(shed < tolls)
    }

    @Test
    fun `plurals and ing forms match their stems`() {
        val doc = document(40, mapOf(25 to "Parking costs four euros a day."))
        val fit =
            ReadCompressor.fit(
                doc,
                question = "how much does it cost to park",
                budget = 1500,
                strategy = ReadCompressor.Strategy.EXTRACTIVE,
            )
        assertTrue(fit.text.contains("Parking costs four euros"))
    }

    @Test
    fun `a question that matches nothing gets passages from across the whole text`() {
        val fit =
            ReadCompressor.fit(
                document(40),
                question = "summarise this",
                budget = 2500,
                strategy = ReadCompressor.Strategy.EXTRACTIVE,
            )
        assertTrue(fit.text.startsWith("Paragraph 0."))
        assertTrue(fit.text.contains("Paragraph 3") || fit.text.contains("Paragraph 2"))
        // Something from the back half of the document too.
        assertTrue((20 until 40).any { fit.text.contains("Paragraph $it.") })
    }

    @Test
    fun `one giant paragraph with no blank lines is still split and fitted`() {
        val sentences = (0 until 400).map { "Sentence $it says little." }
        val doc = (sentences.take(300) + "The vault code is 4471." + sentences.drop(300)).joinToString(" ")
        val fit =
            ReadCompressor.fit(
                doc,
                question = "What is the vault code?",
                budget = 1200,
                strategy = ReadCompressor.Strategy.EXTRACTIVE,
            )
        assertTrue(fit.text.length <= 1200)
        assertTrue(fit.text.contains("4471"))
    }

    @Test
    fun `filled keeps the hit, then spends the rest of the budget across the text`() {
        val doc = document(60, mapOf(21 to "The harbour toll for a kayak is twelve euros."))
        val lean = ReadCompressor.fit(doc, question = "kayak toll", budget = 6000, strategy = ReadCompressor.Strategy.EXTRACTIVE)
        val filled = ReadCompressor.fit(doc, question = "kayak toll", budget = 6000, strategy = ReadCompressor.Strategy.FILLED)
        assertTrue(filled.text.contains("kayak is twelve euros"))
        assertTrue(filled.text.length <= 6000)
        assertTrue(filled.text.length > lean.text.length * 2)
        // Something from the text's last quarter, far from the hit.
        assertTrue((45 until 60).any { filled.text.contains("Paragraph $it.") })
    }

    @Test
    fun `a huge paste with many hits still fits, in one pass per passage`() {
        val doc = document(900, (0 until 900).associateWith { "kayak" })
        val fit = ReadCompressor.fit(doc, question = "kayak", budget = 24000, strategy = ReadCompressor.Strategy.FILLED)
        assertTrue(fit.text.length <= 24000)
        assertTrue(fit.keptPassages > 10)
    }

    @Test
    fun `Chinese sentence ends split a long paragraph too`() {
        assertEquals(2, ReadCompressor.sentences("今天。明天！").size)
    }

    @Test
    fun `every strategy respects the budget on every size`() {
        for (count in listOf(1, 3, 10, 60)) {
            val doc = document(count, mapOf(0 to "kayak"))
            for (strategy in ReadCompressor.Strategy.entries) {
                for (budget in listOf(300, 900, 4000)) {
                    val fit = ReadCompressor.fit(doc, question = "kayak", budget = budget, strategy = strategy)
                    assertTrue(fit.text.length <= budget, "$strategy $count paragraphs, budget $budget")
                }
            }
        }
    }

    // The port's own cases.

    @Test
    fun `a budget too small for a marker gives nothing and says it was cut`() {
        val fit = ReadCompressor.fit(document(10), question = "kayak", budget = 5, strategy = ReadCompressor.Strategy.EXTRACTIVE)
        assertEquals("", fit.text)
        assertTrue(fit.cut)
        assertEquals(0, fit.keptPassages)
    }

    @Test
    fun `a hard slice never splits an emoji, and loses nothing`() {
        val runOn = "a" + "😀".repeat(700)
        val fit = ReadCompressor.fit(runOn, question = "q", budget = 5000, strategy = ReadCompressor.Strategy.HEAD)
        assertEquals(runOn, fit.text)
        val passages = ReadCompressor.passages(runOn)
        assertTrue(passages.size > 1)
        assertEquals(runOn, passages.joinToString(""))
        for (passage in passages) {
            assertFalse(passage.first().isLowSurrogate(), "slice starts mid-pair")
            assertFalse(passage.last().isHighSurrogate(), "slice ends mid-pair")
        }
    }

    @Test
    fun `words with combining marks stay whole`() {
        assertEquals(listOf("हिन्दी"), ReadCompressor.terms("हिन्दी"))
        assertEquals(listOf("cafe\u0301"), ReadCompressor.terms("cafe\u0301"))
    }

    @Test
    fun `a head cut near a budget made of emoji never ends in half of one`() {
        val doc = "😀".repeat(3000)
        for (budget in 20..40) {
            val text = ReadCompressor.fit(doc, question = "q", budget = budget, strategy = ReadCompressor.Strategy.HEAD).text
            assertTrue(text.length <= budget)
            val body = text.removeSuffix(ReadCompressor.PASSAGE_SEPARATOR + ReadCompressor.GAP_MARKER)
            assertTrue(body.isEmpty() || !body.last().isHighSurrogate(), "budget $budget")
        }
    }

    @Test
    fun `passages pack paragraphs up to the target, then split by line, sentence and slice`() {
        val short = ReadCompressor.passages("one\n\ntwo\n  \nthree")
        assertEquals(listOf("one\n\ntwo\n\nthree"), short)
        val big = "a".repeat(1300)
        assertEquals(listOf(600, 600, 100), ReadCompressor.passages(big).map { it.length })
        val lines = (0 until 30).joinToString("\n") { "line number $it of the log with some words" }
        assertTrue(ReadCompressor.passages(lines).all { it.length <= ReadCompressor.PASSAGE_TARGET })
    }

    @Test
    fun `the even spread walks the whole range, middle first, and visits every index once`() {
        assertEquals(listOf(0, 4, 2, 6, 1, 5, 3, 7), ReadCompressor.spreadOrder(8))
        assertEquals(listOf(0), ReadCompressor.spreadOrder(1))
        assertEquals(emptyList(), ReadCompressor.spreadOrder(0))
        for (count in listOf(2, 3, 5, 10, 33, 100)) {
            assertEquals((0 until count).toSet(), ReadCompressor.spreadOrder(count).toSet())
            assertEquals(count, ReadCompressor.spreadOrder(count).size)
        }
    }

    @Test
    fun `the cheap length count equals the rendered length`() {
        val passages = (0 until 12).map { "passage $it".repeat(it + 1) }
        val lengths = passages.map { it.length }
        for (chosen in listOf(setOf(0), setOf(3), setOf(0, 1, 2), setOf(0, 5, 11), setOf(11), setOf(2, 3, 7, 8), (0 until 12).toSet())) {
            assertEquals(
                ReadCompressor.render(passages, chosen).length,
                ReadCompressor.renderedLength(lengths, chosen),
                "chosen $chosen",
            )
        }
    }

    @Test
    fun `render marks every gap in document order`() {
        val out = ReadCompressor.render(listOf("a", "b", "c", "d", "e"), setOf(1, 3))
        assertEquals("[…]\n\nb\n\n[…]\n\nd\n\n[…]", out)
        assertEquals("a\n\nb\n\n[…]", ReadCompressor.render(listOf("a", "b", "c"), setOf(0, 1)))
    }

    @Test
    fun `the stemmer is the Mac's crude one`() {
        val expected =
            mapOf(
                "parking" to "park",
                "costs" to "cost",
                "ferries" to "ferry",
                "classes" to "class",
                "addresses" to "address",
                "walked" to "walk",
                "bus" to "bus",
                "status" to "status",
                "analysis" to "analysis",
                "glass" to "glass",
                "cats" to "cats",
            )
        for ((word, stem) in expected) assertEquals(stem, ReadCompressor.stem(word), word)
    }

    @Test
    fun `terms drop stopwords, split on punctuation and lowercase`() {
        assertEquals(listOf("kayak", "toll"), ReadCompressor.terms("What is the Kayak-toll?"))
        assertEquals(listOf("4471"), ReadCompressor.terms("The 4471 is it."))
        assertEquals(emptyList(), ReadCompressor.terms("tell me about it, please"))
    }

    @Test
    fun `BM25 ranks the passage with the rarer matching word first`() {
        val passages = listOf("ferry ferry ferry harbour", "the harbour toll is twelve euros", "kayak harbour harbour")
        val scores = Bm25.scores(query = listOf("toll"), passages = passages.map { ReadCompressor.terms(it) })
        assertTrue(scores[1] > 0.0)
        assertEquals(0.0, scores[0])
        assertEquals(0.0, scores[2])
        assertEquals(listOf(0.0, 0.0), Bm25.scores(query = emptyList(), passages = listOf(listOf("a"), listOf("b"))))
        assertEquals(emptyList(), Bm25.scores(query = listOf("a"), passages = emptyList()))
        // Same words, shorter passage wins (b = 0.75).
        val tied = Bm25.scores(listOf("toll"), listOf(listOf("toll", "x", "y", "z"), listOf("toll"), listOf("q", "r", "s")))
        assertTrue(tied[1] > tied[0])
    }

    @Test
    fun `the best passage over the budget is cut at its start and marked`() {
        val long = "kayak ".repeat(300).trim() // 1,799 characters of one run-on: three 600-character passages
        val doc = long + "\n\n" + "x ".repeat(2000)
        val fit = ReadCompressor.fit(doc, question = "kayak", budget = 300, strategy = ReadCompressor.Strategy.EXTRACTIVE)
        assertTrue(fit.text.length <= 300)
        assertTrue(fit.text.contains("kayak"))
        assertTrue(fit.text.endsWith(ReadCompressor.GAP_MARKER))
        assertTrue(fit.cut)
        assertEquals(1, fit.keptPassages)
    }

    @Test
    fun `a short lead rides along even when no hit fits, as on the Mac`() {
        val long = "kayak ".repeat(300).trim()
        val doc = "intro\n\n" + long + "\n\n" + "x ".repeat(2000)
        val fit = ReadCompressor.fit(doc, question = "kayak", budget = 300, strategy = ReadCompressor.Strategy.EXTRACTIVE)
        assertEquals("intro\n\n${ReadCompressor.GAP_MARKER}", fit.text)
    }
}
