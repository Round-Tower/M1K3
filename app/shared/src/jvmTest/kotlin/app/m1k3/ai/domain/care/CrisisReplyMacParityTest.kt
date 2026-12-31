package app.m1k3.ai.domain.care

import app.m1k3.ai.domain.care.CrisisReply.Kind
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * One source for the words and the numbers: the Mac's two Swift files are read here, and Kotlin that differs
 * from them fails. `.github/workflows/android-ci.yml` runs this when either of them changes.
 *
 * Left behind on purpose, and so not compared: the brain's pick (`judgeInstructions`, `judgePrompt`, `verdict`)
 * and `feelingInstructions`. How the Swift matches and fills in is not read either; `CrisisReplyTest` holds that.
 *
 * Review: Kev + claude-sonnet-5-6, 2026-12-31 (after an independent review): tables are matched by name, and a field
 * of the numbers table in a shape not read here fails.
 *
 * Signed: Kev + claude-sonnet-5-6, 2026-12-31, Confidence 0.75 (a reader of these two files' shape, not of Swift:
 * a new shape on the Mac fails here rather than passing). Prior: none (new file).
 */
class CrisisReplyMacParityTest {
    private val cues = swift("CrisisCues.swift")
    private val reply = swift("CrisisReply.swift")

    /** The file without its comment lines. */
    private fun swift(name: String): String =
        File("../../macos/Sources/M1K3Chat/$name")
            .readLines()
            .filterNot { it.trimStart().startsWith("//") }
            .joinToString("\n")

    private val token = Regex("""#"(.*?)"#|"((?:[^"\\]|\\.)*)"|[A-Za-z_]\w*(?:\.dropFirst\(\d+\))?|\S""")

    /** A Swift string expression: literals and names joined by `+`. */
    private fun value(
        expression: String,
        names: Map<String, String> = emptyMap(),
    ): String =
        token
            .findAll(expression)
            .filterNot { it.value == "+" }
            .joinToString("") { match ->
                val text = match.value
                when {
                    text.startsWith("#\"") -> match.groupValues[1]
                    text.startsWith("\"") -> match.groupValues[2].replace("\\\"", "\"")
                    ".dropFirst(" in text -> {
                        val name = text.substringBefore('.')
                        names.getValue(name).drop(text.substringAfter('(').substringBefore(')').toInt())
                    }
                    else -> names[text] ?: error("unread in the Swift: $text in $expression")
                }
            }

    /** The pieces of [source] from [start] (just inside a bracket) to its close, split on top-level commas. */
    private fun items(
        source: String,
        start: Int,
    ): List<String> {
        val found = mutableListOf<String>()
        var depth = 0
        var from = start
        var i = start
        while (true) {
            val c = source[i]
            when {
                source.startsWith("#\"", i) -> i = source.indexOf("\"#", i + 2) + 1
                c == '"' -> {
                    i++
                    while (source[i] != '"') i += if (source[i] == '\\') 2 else 1
                }
                c in "([{" -> depth++
                c in ")]}" -> {
                    if (depth == 0) break
                    depth--
                }
                c == ',' && depth == 0 -> {
                    found += source.substring(from, i)
                    from = i + 1
                }
            }
            i++
        }
        found += source.substring(from, i)
        return found.map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun after(
        source: String,
        marker: String,
    ): Int {
        val at = source.indexOf(marker)
        check(at >= 0) { "not in the Swift any more: $marker" }
        return at + marker.length
    }

    /**
     * Every `compile([...])` in the file under the name it is declared by (and its language), with the names
     * `translatedOther` builds its patterns from.
     */
    private fun swiftTables(): Map<String, List<String>> {
        val names = mutableMapOf<String, String>()
        for (name in listOf("word", "de", "fr", "es", "pt", "itself")) {
            val line = Regex("""\n\s*let $name = (.*)""").find(cues)!!.groupValues[1]
            names[name] = value(line, names)
        }
        val calls = Regex("""compile\(\[""").findAll(cues).toList()
        val tables =
            calls.associate { call ->
                val before = cues.substring(0, call.range.first)
                val table = Regex("""static let (\w+)""").findAll(before).last().groupValues[1]
                val language = Regex("""\("(\w\w)", $""").find(before)?.groupValues?.get(1)
                listOfNotNull(table, language).joinToString(" ") to items(cues, call.range.last + 1).map { value(it, names) }
            }
        assertEquals(calls.size, tables.size, "two tables were read under one name")
        return tables
    }

    @Test
    fun `the patterns are the Mac's`() {
        val mac = swiftTables()
        val ours = CrisisCues.tables.toMap()
        assertEquals(mac.keys, ours.keys, "a table was added, taken away or renamed")
        mac.forEach { (name, patterns) -> assertEquals(patterns, ours[name], name) }
    }

    @Test
    fun `the languages are in the Mac's order`() {
        fun named(marker: String) =
            Regex("""\("(\w\w)", compile""").findAll(cues.substring(after(cues, marker))).map { it.groupValues[1] }.take(4).toList()
        assertEquals(named("static let translated:"), CrisisCues.translated.map { it.first })
        assertEquals(named("static let translatedOther:"), CrisisCues.translatedOther.map { it.first })
        assertEquals(named("static let translatedNow:"), CrisisCues.translatedNow.map { it.first })
    }

    @Test
    fun `the spellings are the Mac's`() {
        val start = after(cues, "static let spellings: [(String, String)] = [")
        val mac =
            items(cues, start).map { pair ->
                val (from, to) = items(pair, 1)
                value(from) to value(to)
            }
        assertEquals(mac, CrisisCues.spellings)
    }

    @Test
    fun `the numbers are the Mac's`() {
        val start = after(reply, "private static let lines: [String: Line] = [")
        val mac = items(reply, start).associate(::lineOf)
        assertEquals(mac, CrisisReply.lines)
    }

    /** One entry of the Mac's table of numbers. A field this cannot read fails, rather than reading as absent. */
    private fun lineOf(entry: String): Pair<String, CrisisReply.Line> {
        val labels = Regex("""(\w+):""").findAll(entry.replace(Regex(""""(?:[^"\\]|\\.)*""""), "\"\"")).map { it.groupValues[1] }.toSet()
        check((labels - setOf("name", "call", "text", "emergency")).isEmpty()) { "a field not read here: $entry" }

        fun read(
            field: String,
            shape: String,
        ): MatchResult? {
            if (field !in labels) return null
            return checkNotNull(Regex(shape).find(entry)) { "$field is written some other way: $entry" }
        }
        val region = entry.substringAfter('"').substringBefore('"')
        val name = read("name", """name: "([^"]*)"""")?.groupValues?.get(1)
        val call = checkNotNull(read("call", """call: "([^"]*)"""")).groupValues[1]
        val text =
            read("text", """text: \((nil|"[^"]*"), "([^"]*)"\)""")?.let {
                it.groupValues[1].takeIf { word -> word != "nil" }?.trim('"') to it.groupValues[2]
            }
        val emergency = checkNotNull(read("emergency", """emergency: \[([^\]]*)\]""")).groupValues[1].split(",").map { it.trim().trim('"') }
        return region to CrisisReply.Line(name, call, text, emergency)
    }

    private fun phrases(start: Int): CrisisReply.Phrases {
        val said =
            items(reply, start).associate { field ->
                field.substringBefore(':') to value(field.substringAfter(':'))
            }
        assertEquals(listOf("opening", "call", "textWord", "text", "emergency", "localEmergency", "or", "close"), said.keys.toList())
        val f = said.values.toList()
        return CrisisReply.Phrases(f[0], f[1], f[2], f[3], f[4], f[5], f[6], f[7])
    }

    @Test
    fun `the words are the Mac's`() {
        val english =
            mapOf(
                Kind.IN_DANGER_NOW to "case (_, .inDangerNow): Phrases(",
                Kind.SPEAKER to "case (_, .speaker): Phrases(",
                Kind.SOMEONE_ELSE to "case (_, .someoneElse): Phrases(",
            )
        for ((kind, marker) in english) assertEquals(phrases(after(reply, marker)), CrisisReply.words(kind, "en"), "en $kind")
        val languages = mapOf("de" to "german", "fr" to "french", "es" to "spanish", "pt" to "portuguese")
        val kinds = mapOf(Kind.SPEAKER to "", Kind.IN_DANGER_NOW to "Now", Kind.SOMEONE_ELSE to "Other")
        for ((language, name) in languages) {
            for ((kind, suffix) in kinds) {
                assertEquals(
                    phrases(after(reply, "private static let $name$suffix = Phrases(")),
                    CrisisReply.words(kind, language),
                    "$language $kind",
                )
            }
        }
        assertEquals(15, Regex("""(?<!\w)Phrases\(""").findAll(reply).count(), "a set of words was added on the Mac")
    }

    @Test
    fun `the openings a chat is known by are the Mac's`() {
        val leads =
            items(reply, after(reply, "private static let leads = [")).associate {
                value(it.substringBefore(':')) to value(it.substringAfter(':'))
            }
        assertEquals(leads, CrisisReply.leads)
        val retired =
            items(reply, after(reply, "private static let retired: [(language: String, opening: String)] = [")).map {
                val (language, opening) = items(it, 1)
                value(language) to value(opening)
            }
        assertEquals(retired, CrisisReply.retired)
        fun line(name: String) = value(Regex("""static let $name = (.*)""").find(reply)!!.groupValues[1])
        assertEquals(line("again"), CrisisReply.AGAIN)
        assertEquals(line("safeNow"), CrisisReply.SAFE_NOW)
    }

    @Test
    fun `the short lines are the Mac's`() {
        val listening = reply.substring(after(reply, "static func listening(language: String) -> String {")).substringBefore("static func reach")
        val said = Regex("""(?:case "(\w\w)"|default): ("[^"]*")""").findAll(listening).toList()
        assertEquals(5, said.size)
        said.forEach { assertEquals(value(it.groupValues[2]), CrisisReply.listening(it.groupValues[1].ifEmpty { "en" })) }

        for (language in listOf("de", "fr", "es", "pt")) {
            val start = after(reply, "case \"$language\": (\"")
            val (call, local, or) = items(reply, start - 1).map { value(it) }
            assertEquals(local, CrisisReply.reach(null, language))
            assertEquals(filled(call, "112", "Telefonseelsorge, 142"), CrisisReply.reach("AT", language))
            assertContains(CrisisReply.reach("IE", language), "112${or}999")
        }
        val english = reply.substring(after(reply, "default: (\n"))
        val (call, local, or) = items("(" + english, 1).map { value(it) }
        assertEquals(local, CrisisReply.reach(null, "en"))
        assertEquals(filled(call, "112${or}999", "Samaritans on 116 123"), CrisisReply.reach("IE", "en"))
    }

    private fun filled(
        template: String,
        first: String,
        second: String,
    ) = template.replaceFirst("%@", first).replaceFirst("%@", second)

    @Test
    fun `the said-again answer is the Mac's`() {
        val branch = reply.substring(after(reply, "if again, kind == .speaker, language == \"en\" {")).substringBefore("let words = words(kind")
        val (with, without) = Regex(""""((?:[^"\\]|\\\([^)]*\([^)]*\)\)|\\\([^)]*\))*)"""").findAll(branch).map { it.groupValues[1] }.toList().filter { it.length > 10 }
        val filled =
            with
                .replace("\\(\$0.callPhrase)", "Samaritans on 116 123")
                .replace("\\(\$0.emergencyPhrase(\" or \"))", "112 or 999")
        val opening = CrisisReply.AGAIN + CrisisReply.SAFE_NOW + " "
        assertEquals(opening + filled, CrisisReply.text(Kind.SPEAKER, "IE", "en", again = true))
        assertEquals(opening + without, CrisisReply.text(Kind.SPEAKER, null, "en", again = true))
    }

    @Test
    fun `the gentle instructions are the Mac's`() {
        val block = reply.substringAfter("static let gentleInstructions = \"\"\"\n").substringBefore("\n    \"\"\"")
        val joined =
            block
                .lines()
                .joinToString("\n") { it.removePrefix("    ") }
                .replace("\\\n", "")
                // HostPlatform.noun says "device" on every phone and tablet.
                .replace("\\(HostPlatform.noun)", "device")
        assertEquals(joined, CrisisReply.gentleInstructions)
    }

    @Test
    fun `a field the reader does not understand fails rather than passing`() {
        assertEquals("XX", lineOf("\"XX\": Line(name: \"A\", call: \"1\", emergency: [\"2\"])").first)
        assertFailsWith<IllegalStateException> { lineOf("\"XX\": Line(call: \"1\", text: theText, emergency: [\"2\"])") }
        assertFailsWith<IllegalStateException> { lineOf("\"XX\": Line(name: theName, call: \"1\", emergency: [\"2\"])") }
        assertFailsWith<IllegalStateException> { lineOf("\"XX\": Line(call: \"1\", chat: \"x\", emergency: [\"2\"])") }
    }
}
