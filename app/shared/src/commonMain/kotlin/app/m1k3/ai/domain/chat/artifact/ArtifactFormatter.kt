// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file; ports the Mac's ArtifactFormatter.swift,
// whose CSP placement was signed there by Kev + claude-opus-5-5, 2026-11-23, measured in WKWebView).
// Context: a small model writes HTML with no doctype, no body, tags left open. The page is repaired into a document
// and the seal is put FIRST in it (after a doctype), never spliced into a head the page wrote, because a head can be
// absent, hidden in a comment or come after a script. Not ported yet: the house stylesheet, the markdown-to-HTML
// path, and the Mac's re-indentation (it rewrites whitespace inside pre and textarea; the Code tab here shows the
// model's own source). Confidence: 0.85.
// Review: Kev + claude-fable-5.2, 2026-12-16 — the page is disarmed before anything else ([ArtifactSandboxPolicy.disarm]):
// the canary found a preconnect link reaching out from a sealed page. And every page now carries the house sheet
// ([ArtifactHouseStyle]; Kev: "can we give the websites a style guide?"), which is the "not ported yet" above, written new.
// Review: Kev + claude-fable-5.2, 2026-12-16 (code review) — closeUnclosedTags: `<` before a non-letter is text, \r ends a
// tag name, and p/li/td/tr/th/option/dt/dd get no closer (each `</p>` after `</html>` was an empty paragraph).
// Review: Kev + claude-fable-5.2, 2026-12-16 (accessibility pass) — the sheet is the reader's: formatHTML takes their
// reading mode. A page shared with someone else is set in the default.
package app.m1k3.ai.domain.chat.artifact

import app.m1k3.ai.domain.chat.ReadingMode

object ArtifactFormatter {
    private val VOID_ELEMENTS = setOf(
        "area", "base", "br", "col", "embed", "hr", "img", "input",
        "link", "meta", "param", "source", "track", "wbr",
    )

    /** Elements the HTML parser closes by itself: a closer added at the end would only make an empty one (`</p>` after `</html>` is a blank paragraph). */
    private val SELF_CLOSING_BY_PARSER = setOf("p", "li", "td", "tr", "th", "option", "dt", "dd")

    /** Elements whose content is text, not markup: a `<` inside one is not a tag. */
    private val RAW_TEXT_ELEMENTS = setOf("script", "style")

    /**
     * The page the Preview loads: tags closed, a full document, and the seal first. It is set for a person who reads
     * in [mode] ([ArtifactHouseStyle.css]); a page that is sent to someone else is set in the default, not the sender's.
     */
    fun formatHTML(
        source: String,
        mode: ReadingMode = ReadingMode.default,
    ): String = withHouseStyle(injectCSPMeta(ensureHTMLStructure(closeUnclosedTags(ArtifactSandboxPolicy.disarm(ArtifactHouseStyle.without(source))))), mode)

    /**
     * The house sheet right after the seal, ahead of every byte the page wrote: a page's own `<style>` comes later
     * and wins, and a page with none (what the brain is asked for) is set by the sheet alone ([ArtifactHouseStyle]).
     */
    private fun withHouseStyle(
        sealed: String,
        mode: ReadingMode,
    ): String {
        val at = sealed.indexOf(ArtifactSandboxPolicy.sealHead)
        if (at < 0) return sealed
        val after = at + ArtifactSandboxPolicy.sealHead.length
        return sealed.substring(0, after) + "\n" + ArtifactHouseStyle.styleTag(mode) + sealed.substring(after)
    }

    fun ensureHTMLStructure(source: String): String {
        val trimmed = source.trim()
        val lower = trimmed.lowercase()

        val hasDoctype = lower.startsWith("<!doctype")
        val hasHtml = "<html" in lower
        val hasHead = "<head" in lower
        val hasBody = "<body" in lower

        val structured = when {
            hasDoctype && hasHtml -> trimmed
            hasDoctype -> {
                // Strips only the bare HTML5 doctype; a legacy PUBLIC/SYSTEM doctype stays (browsers tolerate it).
                val body = Regex("<!doctype html>", RegexOption.IGNORE_CASE).replace(trimmed, "").trim()
                "<!DOCTYPE html>\n<html lang=\"en\">\n$body\n</html>"
            }
            hasHtml -> "<!DOCTYPE html>\n$trimmed"
            hasHead && hasBody -> "<!DOCTYPE html>\n<html lang=\"en\">\n$trimmed\n</html>"
            hasBody -> "<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n  <meta charset=\"UTF-8\">\n</head>\n$trimmed\n</html>"
            else -> "<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n  <meta charset=\"UTF-8\">\n</head>\n<body>\n$trimmed\n</body>\n</html>"
        }
        return injectCSPMeta(structured)
    }

    /**
     * Put the seal first in the document, after a leading doctype only. The HTML parser files a `<meta>` met before
     * `<html>` or `<head>` into an implied head, so the policy is in force before any byte the page wrote. A policy
     * the page adds later can only tighten ours (policies intersect). Idempotent: a document already led by the seal
     * comes back unchanged.
     */
    fun injectCSPMeta(html: String): String {
        val (doctype, rest) = splitLeadingDoctype(html)
        if (rest.startsWith(ArtifactSandboxPolicy.sealHead)) return html
        return doctype + ArtifactSandboxPolicy.sealHead + "\n" + rest
    }

    /** A leading `<!doctype ...>` (kept first so the page stays in standards mode) and the rest, with the blanks between dropped. */
    internal fun splitLeadingDoctype(html: String): Pair<String, String> {
        val start = html.trimStart()
        if (start.startsWith("<!doctype", ignoreCase = true)) {
            val close = start.indexOf('>')
            if (close >= 0) return (start.substring(0, close + 1) + "\n") to start.substring(close + 1).trimStart()
        }
        return "" to start
    }

    /** Best effort for small-model output: closes what was left open, innermost first. Does not read `<` inside an attribute value. */
    fun closeUnclosedTags(source: String): String {
        val stack = ArrayList<String>()
        var pos = 0
        while (true) {
            val open = source.indexOf('<', pos)
            if (open < 0 || open + 1 >= source.length) break
            val after = open + 1
            when (source[after]) {
                '/' -> {
                    val close = source.indexOf('>', after)
                    if (close < 0) break
                    val index = stack.lastIndexOf(tagName(source.substring(after + 1, close)))
                    if (index >= 0) stack.removeAt(index)
                    pos = close + 1
                }
                '!', '?' -> {
                    val close = source.indexOf('>', after)
                    if (close < 0) break
                    pos = close + 1
                }
                else -> {
                    // A `<` not straight before a letter is text ("a < b"), not the start of a tag.
                    if (source[after] !in 'a'..'z' && source[after] !in 'A'..'Z') {
                        pos = after
                        continue
                    }
                    val close = source.indexOf('>', open)
                    if (close < 0) break
                    val content = source.substring(after, close)
                    pos = close + 1
                    if (content.endsWith("/")) continue
                    val name = tagName(content)
                    if (name.isEmpty() || name in VOID_ELEMENTS || name in SELF_CLOSING_BY_PARSER) continue
                    stack.add(name)
                    if (name in RAW_TEXT_ELEMENTS) {
                        // Its content is text: carry on at its end tag (or the end of the source), so "if (a < b)" is not a tag.
                        val end = source.indexOf("</$name", pos, ignoreCase = true)
                        pos = if (end >= 0) end else source.length
                    }
                }
            }
        }
        if (stack.isEmpty()) return source
        return source + stack.asReversed().joinToString("") { "</$it>" }
    }

    private fun tagName(content: String): String {
        val end = content.indexOfFirst { it == ' ' || it == '\t' || it == '\n' || it == '\r' || it == '/' }
        return (if (end < 0) content else content.substring(0, end)).lowercase()
    }
}
