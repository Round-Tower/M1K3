package app.m1k3.ai.domain.text

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Android compiles a Regex with ICU, which refuses a `}` that closes nothing unless it is written `\}`. The JVM these
 * tests run on takes it as a plain brace, so such a pattern passes every unit test and throws the first time a phone
 * reads it: voice mode crashed on its first spoken answer in builds 20 and 21 (`SpokenAnswer`, #999). This reads the
 * source of both modules instead.
 *
 * Signed: Kev + Claude Code, 2026-12-24. Prior: none (new file).
 * Confidence: 0.8. It sees triple-quoted patterns handed straight to `Regex(`; one built from pieces it does not.
 */
class AndroidRegexTest {
    private val triple = "\"\"\""
    private val literal = Regex("Regex\\(\\s*$triple(.*?)$triple", RegexOption.DOT_MATCHES_ALL)

    /** Whether [pattern] has a brace outside a character class that is neither escaped, a quantifier's, nor a `\p{..}`'s. */
    private fun hasBareBrace(pattern: String): Boolean {
        var i = 0
        var inClass = false
        while (i < pattern.length) {
            val c = pattern[i]
            when {
                c == '\\' -> {
                    val property = Regex("""^\\[pPx]\{[^}]*\}""").find(pattern.substring(i))
                    i += property?.value?.length ?: 2
                    continue
                }
                inClass -> if (c == ']') inClass = false
                c == '[' -> inClass = true
                c == '$' && pattern.getOrNull(i + 1) == '{' -> {
                    i = pattern.indexOf('}', i) + 1
                    continue
                }
                c == '{' -> {
                    val times = Regex("""^\{\d+(?:,\d*)?\}""").find(pattern.substring(i)) ?: return true
                    i += times.value.length
                    continue
                }
                c == '}' -> return true
            }
            i++
        }
        return false
    }

    @Test
    fun `the check knows a bare brace from an escaped one`() {
        assertTrue(hasBareBrace("""\{[^{}\n]*}[ \t]*$"""))
        listOf("""\{[^{}\n]*\}""", """a{2,3}""", """(?<=\p{Ll})(?=\p{Lu})""", """[{}]""").forEach { assertEquals(false, hasBareBrace(it), it) }
    }

    @Test
    fun `no pattern in the app has a brace Android's regex engine refuses`() {
        val sources =
            listOf(File("src"), File("../composeApp/src"))
                .flatMap { it.walkTopDown() }
                .filter { it.extension == "kt" && "Test/" !in it.path }
        val read = sources.flatMap { file -> literal.findAll(file.readText()).map { file.name to it.groupValues[1] } }
        assertTrue(read.size > 100, "only ${read.size} patterns found: is this looking in the right place?")
        assertEquals(emptyList(), read.filter { hasBareBrace(it.second) })
    }
}
