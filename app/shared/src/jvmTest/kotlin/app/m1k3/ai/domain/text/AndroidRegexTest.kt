package app.m1k3.ai.domain.text

import app.m1k3.ai.domain.care.CrisisCues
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
 * Confidence: 0.85. It joins the string pieces inside each `Regex(...)` and reads `"...".toRegex()`; a pattern kept in a
 * constant of its own it does not see.
 * Review: Kev + claude-sonnet-5-6, 2026-12-31: the crisis reply's patterns are kept in tables, so they are read from
 * the tables themselves, also for what ICU refuses in a lookbehind. Prior: Kev + Claude Code, 2026-12-24.
 * Only a phone proves they compile and match on Android's ICU. Confidence 0.8.
 */
class AndroidRegexTest {
    private val triple = "\"\"\""

    /** The string starting at [at] in [source] as the compiler reads it, and where it ends. */
    private fun string(
        source: String,
        at: Int,
    ): Pair<String, Int> {
        if (source.startsWith(triple, at)) {
            var end = source.indexOf(triple, at + 3)
            while (source.getOrNull(end + 3) == '"') end++
            return source.substring(at + 3, end) to end + 3
        }
        val said = StringBuilder()
        var i = at + 1
        while (source[i] != '"') {
            if (source[i] == '\\') i++
            // Only what matters to a brace: `\\` is one backslash. The rest ("\n", "\u2019") reads as an ordinary letter.
            said.append(source[i])
            i++
        }
        return said.toString() to i + 1
    }

    /** Every pattern in [source]: the pieces inside each `Regex(...)` joined, and each `"...".toRegex()`. */
    private fun patterns(source: String): List<String> {
        val calls =
            Regex("""\bRegex\(""").findAll(source).mapNotNull { call ->
                var i = call.range.last + 1
                var depth = 1
                val pieces = StringBuilder()
                while (depth > 0 && i < source.length) {
                    when (source[i]) {
                        '"' -> {
                            val (said, end) = string(source, i)
                            pieces.append(said)
                            i = end
                            continue
                        }
                        '\'' -> i += if (source[i + 1] == '\\') 2 else 1
                        '(' -> depth++
                        ')' -> depth--
                    }
                    i++
                }
                pieces.toString().ifEmpty { null }
            }
        val made =
            Regex("""(?:$triple(.*?)$triple|"((?:[^"\\\n]|\\.)*)")\s*\.toRegex\(""", RegexOption.DOT_MATCHES_ALL)
                .findAll(source)
                .map { it.groupValues[1].ifEmpty { it.groupValues[2].replace("\\\\", "\\") } }
        return (calls + made).toList()
    }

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
        val q = "\""
        assertEquals(listOf(true), patterns("Regex(${q}x}$q)").map(::hasBareBrace), "double-quoted")
        assertEquals(listOf(true), patterns("Regex(${triple}a(b)$triple +\n    ${triple}c}$triple, OPTION)").map(::hasBareBrace), "in pieces")
        assertEquals(listOf(true), patterns("${q}x}$q.toRegex()").map(::hasBareBrace), "toRegex")
        assertEquals(listOf(false), patterns("Regex(${q}a\\\\}$q)").map(::hasBareBrace), "escaped, double-quoted")
        listOf("""\{[^{}\n]*\}""", """a{2,3}""", """(?<=\p{Ll})(?=\p{Lu})""", """[{}]""").forEach { assertEquals(false, hasBareBrace(it), it) }
    }

    @Test
    fun `no pattern in the app has a brace Android's regex engine refuses`() {
        val sources =
            listOf(File("src"), File("../composeApp/src"))
                .flatMap { it.walkTopDown() }
                .filter { it.extension == "kt" && "Test/" !in it.path }
        val read = sources.flatMap { file -> patterns(file.readText()).map { file.name to it } }
        assertTrue(read.size > 250, "only ${read.size} patterns found: is this looking in the right place?")
        assertEquals(emptyList(), read.filter { hasBareBrace(it.second) })
    }

    /** The crisis reply's patterns, which the source scan above cannot see: they are handed to `Regex` from lists. */
    private val carePatterns = CrisisCues.tables.flatMap { it.second } + CrisisCues.spellings.map { it.first }

    /** ICU needs a lookbehind with a longest possible length: no `*`, `+` or open `{n,}` inside one. */
    private fun unboundedLookBehind(pattern: String): Boolean =
        Regex("""\(\?<[=!]""").findAll(pattern).any { open ->
            var depth = 1
            var i = open.range.last + 1
            val inside = StringBuilder()
            while (depth > 0) {
                val c = pattern[i]
                if (c == '\\') {
                    i += 2
                    continue
                }
                if (c == '(') depth++
                if (c == ')') depth--
                if (depth > 0) inside.append(c)
                i++
            }
            Regex("""[*+]|\{\d+,\}""").containsMatchIn(inside)
        }

    @Test
    fun `the check knows a lookbehind with no longest length`() {
        assertTrue(unboundedLookBehind("""(?<=a+)b"""))
        assertTrue(unboundedLookBehind("""(?<!x(a|b*))c"""))
        assertEquals(false, unboundedLookBehind("""(?:(?<=^ )|(?<=[.!?] ))(please )*"""))
    }

    @Test
    fun `the crisis reply's patterns are ones Android's regex engine takes`() {
        assertTrue(carePatterns.size > 100, "only ${carePatterns.size} patterns")
        assertEquals(emptyList(), carePatterns.filter(::hasBareBrace), "a bare brace")
        assertEquals(emptyList(), carePatterns.filter(::unboundedLookBehind), "a lookbehind with no longest length")
        // Java's own flags, which ICU does not have.
        assertEquals(emptyList(), carePatterns.filter { Regex("""\(\?[a-zA-Z-]*[Udu]""").containsMatchIn(it) }, "a Java-only flag")
    }
}
