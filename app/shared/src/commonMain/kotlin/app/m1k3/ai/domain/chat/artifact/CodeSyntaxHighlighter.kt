// Signed: Kev + claude-opus-5.5, 2026-12-17. Prior: ports the Mac's CodeSyntaxHighlighter.swift (Kev + claude-sonnet-5, 2026-07-22).
// Context: the Android artifact sheet shows code as plain monospace; this is the tokenizer that will let it be coloured.
// Pure token kinds (no colours), same contract as the Mac: tokens joined reproduce the input exactly and unterminated
// input never throws. Scans UTF-16 code units, not grapheme clusters (a Swift Character), so a combining mark after a
// letter is its own plain token and a CRLF line comment keeps its CR; both still join back losslessly. Confidence: 0.85.
package app.m1k3.ai.domain.chat.artifact

enum class CodeTokenKind { KEYWORD, STRING, COMMENT, NUMBER, TYPE, PLAIN }

data class CodeToken(
    val kind: CodeTokenKind,
    val text: String,
)

object CodeSyntaxHighlighter {
    /**
     * Tokenize [code] for [language] (a fence info string, e.g. "swift", "py", "ts"; case-insensitive, aliases
     * resolved). A null or unrecognized language is one PLAIN token holding the whole string; empty code is no tokens.
     */
    fun tokenize(
        code: String,
        language: String?,
    ): List<CodeToken> {
        when (language?.lowercase()) {
            "html", "htm", "xhtml", "xml", "svg" -> return tokenizeHtml(code)
            "css", "scss" -> return tokenizeCss(code)
        }
        val rules = rulesFor(language) ?: return if (code.isEmpty()) emptyList() else listOf(CodeToken(CodeTokenKind.PLAIN, code))
        return scan(code, rules)
    }

    private class LanguageRules(
        val lineComment: String? = null,
        val blockOpen: String? = null,
        val blockClose: String? = null,
        val stringQuotes: Set<Char> = setOf('"', '\''),
        val tripleQuotes: List<String> = emptyList(),
        val keywords: Set<String> = emptySet(),
        /** A bare identifier starting uppercase reads as a type (String, URLSession); not idiomatic in Python/Bash/JSON. */
        val detectsTypes: Boolean = true,
    )

    private fun normalize(language: String): String =
        when (val l = language.lowercase()) {
            "swift" -> "swift"
            "kt", "kotlin" -> "kotlin"
            "py", "python", "python3" -> "python"
            "js", "javascript", "jsx", "mjs", "cjs", "ts", "typescript", "tsx" -> "javascript"
            "json", "jsonc" -> "json"
            "sh", "bash", "zsh", "shell", "console" -> "bash"
            "c", "cpp", "c++", "objc", "objective-c", "java", "csharp", "c#", "go", "rust", "php" -> "clike"
            else -> l
        }

    private fun rulesFor(language: String?): LanguageRules? {
        if (language.isNullOrEmpty()) return null
        return when (normalize(language)) {
            "swift" -> {
                LanguageRules("//", "/*", "*/", tripleQuotes = listOf("\"\"\""), keywords = SWIFT_KEYWORDS)
            }

            "kotlin" -> {
                LanguageRules("//", "/*", "*/", tripleQuotes = listOf("\"\"\""), keywords = KOTLIN_KEYWORDS)
            }

            "python" -> {
                LanguageRules(
                    lineComment = "#",
                    tripleQuotes = listOf("\"\"\"", "'''"),
                    keywords = PYTHON_KEYWORDS,
                    detectsTypes = false,
                )
            }

            "javascript" -> {
                LanguageRules("//", "/*", "*/", setOf('"', '\'', '`'), keywords = JS_KEYWORDS)
            }

            "json" -> {
                LanguageRules(stringQuotes = setOf('"'), keywords = setOf("true", "false", "null"), detectsTypes = false)
            }

            "bash" -> {
                LanguageRules(lineComment = "#", keywords = BASH_KEYWORDS, detectsTypes = false)
            }

            "clike" -> {
                LanguageRules("//", "/*", "*/", keywords = CLIKE_KEYWORDS)
            }

            else -> {
                null
            }
        }
    }

    /**
     * One left-to-right pass: at each position try comment, triple-quoted string, quoted string, identifier
     * (keyword/type/plain), number, else one plain character. Adjacent same-kind tokens merge.
     */
    private fun scan(
        code: String,
        rules: LanguageRules,
    ): List<CodeToken> {
        val out = TokenBuilder()
        val n = code.length
        var i = 0
        while (i < n) {
            val c = code[i]
            if (rules.lineComment != null && code.startsWith(rules.lineComment, i)) {
                var j = i
                while (j < n && code[j] != '\n') j++
                out.append(CodeTokenKind.COMMENT, code, i, j)
                i = j
                continue
            }
            if (rules.blockOpen != null && rules.blockClose != null && code.startsWith(rules.blockOpen, i)) {
                var j = i + rules.blockOpen.length
                while (j < n && !code.startsWith(rules.blockClose, j)) j++
                j = minOf(j + rules.blockClose.length, n)
                out.append(CodeTokenKind.COMMENT, code, i, j)
                i = j
                continue
            }
            val triple = rules.tripleQuotes.firstOrNull { code.startsWith(it, i) }
            if (triple != null) {
                var j = i + triple.length
                while (j < n && !code.startsWith(triple, j)) j++
                j = minOf(j + triple.length, n)
                out.append(CodeTokenKind.STRING, code, i, j)
                i = j
                continue
            }
            if (c in rules.stringQuotes) {
                var j = i + 1
                while (j < n && code[j] != c) j += if (code[j] == '\\' && j + 1 < n) 2 else 1
                j = minOf(j + 1, n)
                out.append(CodeTokenKind.STRING, code, i, j)
                i = j
                continue
            }
            if (c.isLetter() || c == '_') {
                var j = i
                while (j < n && (code[j].isLetter() || code[j].isNumeric() || code[j] == '_')) j++
                val word = code.substring(i, j)
                val kind =
                    when {
                        word in rules.keywords -> CodeTokenKind.KEYWORD
                        rules.detectsTypes && c.isUpperCase() -> CodeTokenKind.TYPE
                        else -> CodeTokenKind.PLAIN
                    }
                out.append(kind, code, i, j)
                i = j
                continue
            }
            if (c.isNumeric()) {
                var j = i
                while (j < n && (code[j].isNumeric() || code[j] == '.' || code[j] == '_' || code[j].isHexDigit())) j++
                out.append(CodeTokenKind.NUMBER, code, i, j)
                i = j
                continue
            }
            out.append(CodeTokenKind.PLAIN, code, i, i + 1)
            i++
        }
        return out.finish()
    }

    // ===== HTML and CSS: their own scanners, like the Mac's CodeSyntaxHighlighter+Markup =====

    private const val IMPORTANT = "!important"

    private fun isNameChar(c: Char) = c.isLetter() || c.isNumeric() || c == '-' || c == '_' || c == ':' || c == '.'

    private fun tokenizeHtml(code: String): List<CodeToken> {
        val out = TokenBuilder()
        val n = code.length
        var i = 0
        while (i < n) {
            val c = code[i]
            if (code.startsWith("<!--", i)) {
                var j = i + 4
                while (j < n && !code.startsWith("-->", j)) j++
                j = minOf(j + 3, n)
                out.append(CodeTokenKind.COMMENT, code, i, j)
                i = j
                continue
            }
            if (c != '<' || i + 1 >= n || !(code[i + 1].isLetter() || code[i + 1] == '/' || code[i + 1] == '!')) {
                out.append(CodeTokenKind.PLAIN, code, i, i + 1)
                i++
                continue
            }
            // A tag: `<`, optional `/` or `!`, the name.
            var j = i + 1
            if (code[j] == '/' || code[j] == '!') j++
            val nameStart = j
            while (j < n && isNameChar(code[j])) j++
            val name = code.substring(nameStart, j).lowercase()
            val isClosing = code[i + 1] == '/'
            out.append(CodeTokenKind.KEYWORD, code, i, j)
            // Attributes, up to the tag's `>`.
            while (j < n && code[j] != '>') {
                val a = code[j]
                if (a == '"' || a == '\'') {
                    var k = j + 1
                    while (k < n && code[k] != a) k++
                    k = minOf(k + 1, n)
                    out.append(CodeTokenKind.STRING, code, j, k)
                    j = k
                } else if (a.isLetter() || a == '_' || a == '@' || a == ':') {
                    var k = j
                    while (k < n && (isNameChar(code[k]) || code[k] == '@')) k++
                    out.append(CodeTokenKind.TYPE, code, j, k)
                    j = k
                } else if (a == '/') {
                    out.append(CodeTokenKind.KEYWORD, code, j, j + 1)
                    j++
                } else {
                    out.append(CodeTokenKind.PLAIN, code, j, j + 1)
                    j++
                }
            }
            if (j < n) {
                out.append(CodeTokenKind.KEYWORD, code, j, j + 1)
                j++
            }
            i = j
            // <style> / <script> bodies read as CSS / JavaScript until their close tag.
            if (!isClosing && (name == "style" || name == "script")) {
                val closeTag = "</$name"
                var k = j
                while (k < n && !code.startsWith(closeTag, k, ignoreCase = true)) k++
                val body = code.substring(j, k)
                out.appendAll(if (name == "style") tokenizeCss(body) else tokenize(body, "javascript"))
                i = k
            }
        }
        return out.finish()
    }

    private fun tokenizeCss(code: String): List<CodeToken> {
        val out = TokenBuilder()
        val n = code.length
        var i = 0
        var depth = 0

        // A `:` after an identifier in a block is a declaration only when a `;` or `}` (not a `{`) comes next.
        fun isDeclaration(colon: Int): Boolean {
            var k = colon + 1
            while (k < n) {
                when (code[k]) {
                    '{' -> return false
                    ';', '}' -> return true
                    else -> k++
                }
            }
            return true
        }

        while (i < n) {
            val c = code[i]
            if (code.startsWith("/*", i)) {
                var j = i + 2
                while (j < n && !code.startsWith("*/", j)) j++
                j = minOf(j + 2, n)
                out.append(CodeTokenKind.COMMENT, code, i, j)
                i = j
            } else if (c == '"' || c == '\'') {
                var j = i + 1
                while (j < n && code[j] != c) j += if (code[j] == '\\' && j + 1 < n) 2 else 1
                j = minOf(j + 1, n)
                out.append(CodeTokenKind.STRING, code, i, j)
                i = j
            } else if (c == '{') {
                depth++
                out.append(CodeTokenKind.PLAIN, code, i, i + 1)
                i++
            } else if (c == '}') {
                depth = maxOf(0, depth - 1)
                out.append(CodeTokenKind.PLAIN, code, i, i + 1)
                i++
            } else if (c == '@' && i + 1 < n && code[i + 1].isLetter()) {
                var j = i + 1
                while (j < n && (code[j].isLetter() || code[j] == '-')) j++
                out.append(CodeTokenKind.KEYWORD, code, i, j)
                i = j
            } else if (c == '!' && code.startsWith(IMPORTANT, i)) {
                out.append(CodeTokenKind.KEYWORD, code, i, i + IMPORTANT.length)
                i += IMPORTANT.length
            } else if (c == '#' && depth > 0 && i + 1 < n && code[i + 1].isHexDigit()) {
                var j = i + 1
                while (j < n && code[j].isHexDigit()) j++
                out.append(CodeTokenKind.NUMBER, code, i, j)
                i = j
            } else if (c.isNumeric() || ((c == '.' || c == '-') && i + 1 < n && code[i + 1].isNumeric() && depth > 0)) {
                var j = i + 1
                while (j < n && (code[j].isNumeric() || code[j] == '.')) j++
                while (j < n && (code[j].isLetter() || code[j] == '%')) j++
                out.append(CodeTokenKind.NUMBER, code, i, j)
                i = j
            } else if (c.isLetter() || c == '_' || c == '-') {
                var j = i
                while (j < n && (code[j].isLetter() || code[j].isNumeric() || code[j] == '-' || code[j] == '_')) j++
                var k = j
                while (k < n && (code[k] == ' ' || code[k] == '\t')) k++
                val isProperty = depth > 0 && k < n && code[k] == ':' && isDeclaration(k)
                out.append(if (isProperty) CodeTokenKind.KEYWORD else CodeTokenKind.PLAIN, code, i, j)
                i = j
            } else {
                out.append(CodeTokenKind.PLAIN, code, i, i + 1)
                i++
            }
        }
        return out.finish()
    }

    // ===== Character classes (Swift's Character.isNumber / isHexDigit, on a UTF-16 unit) =====

    private fun Char.isNumeric(): Boolean =
        when (category) {
            CharCategory.DECIMAL_DIGIT_NUMBER, CharCategory.LETTER_NUMBER, CharCategory.OTHER_NUMBER -> true
            else -> false
        }

    private fun Char.isHexDigit(): Boolean = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

    /**
     * Accumulates tokens without the quadratic rebuild of merging per character: a run of one kind grows in a
     * pending buffer and is flushed when the kind changes. Empty slices are dropped.
     */
    private class TokenBuilder {
        private val tokens = ArrayList<CodeToken>()
        private var pendingKind: CodeTokenKind? = null
        private val pending = StringBuilder()

        fun append(
            kind: CodeTokenKind,
            source: String,
            start: Int,
            end: Int,
        ) {
            if (start >= end) return
            if (kind != pendingKind) {
                flush()
                pendingKind = kind
            }
            pending.append(source, start, end)
        }

        /** An embedded language's tokens, kept apart from the tag that opened them (the first never merges back). */
        fun appendAll(more: List<CodeToken>) {
            flush()
            for (token in more) append(token.kind, token.text, 0, token.text.length)
        }

        private fun flush() {
            pendingKind?.let { tokens.add(CodeToken(it, pending.toString())) }
            pendingKind = null
            pending.setLength(0)
        }

        fun finish(): List<CodeToken> {
            flush()
            return tokens
        }
    }

    private val SWIFT_KEYWORDS =
        setOf(
            "func",
            "var",
            "let",
            "if",
            "else",
            "guard",
            "return",
            "struct",
            "class",
            "enum",
            "protocol",
            "extension",
            "import",
            "for",
            "while",
            "switch",
            "case",
            "default",
            "break",
            "continue",
            "in",
            "try",
            "catch",
            "throw",
            "throws",
            "async",
            "await",
            "private",
            "public",
            "internal",
            "fileprivate",
            "static",
            "final",
            "override",
            "init",
            "deinit",
            "self",
            "Self",
            "nil",
            "true",
            "false",
            "where",
            "is",
            "as",
            "some",
            "any",
            "typealias",
            "associatedtype",
            "inout",
            "mutating",
            "lazy",
            "weak",
            "unowned",
            "defer",
            "repeat",
            "subscript",
            "willSet",
            "didSet",
            "get",
            "set",
        )
    private val KOTLIN_KEYWORDS =
        setOf(
            "fun",
            "val",
            "var",
            "if",
            "else",
            "when",
            "for",
            "while",
            "do",
            "class",
            "object",
            "interface",
            "override",
            "private",
            "public",
            "internal",
            "protected",
            "companion",
            "data",
            "sealed",
            "enum",
            "is",
            "as",
            "in",
            "null",
            "true",
            "false",
            "return",
            "import",
            "package",
            "suspend",
            "try",
            "catch",
            "finally",
            "throw",
            "init",
            "this",
            "super",
            "typealias",
            "vararg",
            "inline",
            "reified",
            "lateinit",
            "const",
        )
    private val PYTHON_KEYWORDS =
        setOf(
            "def",
            "class",
            "if",
            "elif",
            "else",
            "for",
            "while",
            "try",
            "except",
            "finally",
            "with",
            "as",
            "import",
            "from",
            "return",
            "yield",
            "lambda",
            "pass",
            "break",
            "continue",
            "in",
            "is",
            "not",
            "and",
            "or",
            "None",
            "True",
            "False",
            "self",
            "global",
            "nonlocal",
            "assert",
            "raise",
            "del",
            "async",
            "await",
        )
    private val JS_KEYWORDS =
        setOf(
            "function",
            "var",
            "let",
            "const",
            "if",
            "else",
            "for",
            "while",
            "do",
            "switch",
            "case",
            "default",
            "break",
            "continue",
            "return",
            "try",
            "catch",
            "finally",
            "throw",
            "class",
            "extends",
            "super",
            "new",
            "this",
            "typeof",
            "instanceof",
            "in",
            "of",
            "import",
            "export",
            "from",
            "as",
            "async",
            "await",
            "yield",
            "null",
            "undefined",
            "true",
            "false",
            "void",
            "delete",
            "static",
            "get",
            "set",
            "interface",
            "type",
            "enum",
            "implements",
            "public",
            "private",
            "protected",
            "readonly",
            "namespace",
            "declare",
            "abstract",
        )
    private val BASH_KEYWORDS =
        setOf(
            "if",
            "then",
            "else",
            "elif",
            "fi",
            "for",
            "while",
            "do",
            "done",
            "case",
            "esac",
            "function",
            "return",
            "local",
            "export",
            "echo",
            "in",
            "until",
            "select",
            "break",
            "continue",
            "exit",
            "source",
            "alias",
            "unset",
            "readonly",
            "declare",
            "shift",
            "test",
        )
    private val CLIKE_KEYWORDS =
        setOf(
            "if",
            "else",
            "for",
            "while",
            "do",
            "switch",
            "case",
            "default",
            "break",
            "continue",
            "return",
            "class",
            "struct",
            "void",
            "int",
            "float",
            "double",
            "char",
            "bool",
            "const",
            "static",
            "public",
            "private",
            "protected",
            "new",
            "this",
            "super",
            "import",
            "package",
            "namespace",
            "using",
            "typedef",
            "enum",
            "interface",
            "extends",
            "implements",
            "throw",
            "try",
            "catch",
            "finally",
            "func",
            "fn",
            "let",
            "mut",
        )
}
