package app.m1k3.ai.domain.chat.artifact

import app.m1k3.ai.domain.chat.ReadingMode
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file; the Mac has an ArtifactHouseStyle of its own).
 * Context: Kev: "can we give the websites a style guide? Like, a minimal, good looking template, pixel titles,
 * with serif font, textured off white / black background, with good typography and spacing". The page is sealed, so
 * the sheet can load nothing: every font and picture in it is inside it. Confidence: 0.8 for what is pinned here;
 * how it looks is read on a screen, not in a test.
 * Review: Kev + claude-fable-5.2, 2026-12-16 (accessibility pass) — Kev: "some of the pixel fonts there are too heavy
 * and unreadable... Let's do an accessibility pass". What can be held by a test is held here: the pixel face on the
 * title only and in its lighter weight, the person's own reading face, contrast worked out from the colours, marks in
 * words, the size of what is tapped, and selectors the engine will take (a `:has()` inside a `:has()` is dropped whole,
 * which is how the finished-quiz signal never fired). How it reads is still judged on a screen.
 */
class ArtifactHouseStyleTest {
    @AfterTest
    fun reset() {
        ArtifactHouseStyle.pixelFont = { null }
        ArtifactHouseStyle.dyslexiaFont = { null }
    }

    private fun withFonts() {
        ArtifactHouseStyle.pixelFont = { "AAEC" }
        ArtifactHouseStyle.dyslexiaFont = { "T1RUTw" }
    }

    /** The declarations of the first rule whose selector is exactly [selector]. */
    private fun rule(
        css: String,
        selector: String,
    ): String = Regex("""(?m)^\s*${Regex.escape(selector)} \{([^}]*)\}""").find(css)?.groupValues?.get(1) ?: error("no rule for $selector")

    @Test
    fun `the sheet loads nothing - a sealed page could not fetch it - in any reading mode`() {
        withFonts()
        for (mode in ReadingMode.entries) {
            val css = ArtifactHouseStyle.css(mode)
            assertFalse("@import" in css)
            // The grain's own filter is named inside its SVG (url(%23n)): a pointer within the picture, not an address.
            // A signal's address ([PageFeel]) is answered by the app itself and is on no network.
            assertFalse(Regex("""url\(\s*+["']?+(?!data:|%23|${PageFeel.SCHEME}:)""").containsMatchIn(css), "a url that is not data: ($mode)")
            assertFalse("http://" in css.replace("http://www.w3.org/2000/svg", ""), "an address in the sheet")
            assertFalse("https://" in css)
            assertFalse("</style" in css.lowercase(), "nothing in the sheet can end its own element early")
        }
    }

    // Kev, 2026-12-16: "some of the pixel fonts there are too heavy and unreadable". It was on every heading, label
    // and mark, bold and in capitals.
    @Test
    fun `the pixel face is the page's title and nothing else - in its lighter weight`() {
        withFonts()
        val css = ArtifactHouseStyle.css(ReadingMode.SERIF)
        assertTrue("url(data:font/ttf;base64,AAEC)" in css)
        val uses = Regex("""(?m)^\s*([^@{}\n]+) \{[^}]*font-family:[^;}]*M1K3 Pixel""").findAll(css).map { it.groupValues[1].trim() }.toList()
        assertEquals(listOf("h1"), uses)
        assertTrue("font-weight: 400" in rule(css, "h1"))
        assertFalse("text-transform" in css, "no words are forced into capitals")
        assertFalse("letter-spacing: .0" in rule(css, "h1"))
    }

    @Test
    fun `with no pixel face handed over the title is still a title - in the reading face`() {
        val css = ArtifactHouseStyle.css()
        assertFalse("@font-face" in css)
        assertTrue("font-weight: 700" in rule(css, "h1"))
    }

    @Test
    fun `words are in the person's own reading face`() {
        withFonts()
        val serif = rule(ArtifactHouseStyle.css(ReadingMode.SERIF), "body")
        assertTrue("Georgia" in serif && "font-size: 1.063rem" in serif && "line-height: 1.68" in serif, serif)
        for (mode in listOf(ReadingMode.STANDARD, ReadingMode.BIONIC)) {
            val body = rule(ArtifactHouseStyle.css(mode), "body")
            assertTrue("system-ui" in body && "serif;" !in body.replace("sans-serif", ""), "$mode: $body")
        }
        assertEquals(ArtifactHouseStyle.css(ReadingMode.default), ArtifactHouseStyle.css())
    }

    @Test
    fun `a person who reads in OpenDyslexic gets a page in it - set as the chat sets it - and no pixel face at all`() {
        withFonts()
        val css = ArtifactHouseStyle.css(ReadingMode.DYSLEXIA)
        assertTrue("url(data:font/otf;base64,T1RUTw)" in css)
        val body = rule(css, "body")
        // The chat's own numbers for the face (ChatTypography.DYSLEXIA): 15 on a line of 33, letters half a point apart.
        assertTrue("\"M1K3 Dyslexic\"" in body && "font-size: 0.938rem" in body && "line-height: 2.2;" in body && "letter-spacing: 0.033em" in body, body)
        assertFalse("M1K3 Pixel" in css)
        // 216 KB of face is carried only by the pages of the person who reads in it.
        for (mode in ReadingMode.entries - ReadingMode.DYSLEXIA) assertFalse("M1K3 Dyslexic" in ArtifactHouseStyle.css(mode), "$mode")
    }

    @Test
    fun `contrast is worked out the way WCAG does`() {
        assertEquals(21.0, ArtifactHouseStyle.contrast("#000000", "#ffffff"), 0.01)
        assertEquals(1.0, ArtifactHouseStyle.contrast("#777777", "#777777"), 0.0001)
        assertEquals(4.54, ArtifactHouseStyle.contrast("#767676", "#ffffff"), 0.01)
        assertEquals(ArtifactHouseStyle.contrast("#1c1a17", "#f3eee4"), ArtifactHouseStyle.contrast("#f3eee4", "#1c1a17"), 0.0001)
    }

    @Test
    fun `every colour words are set in can be read on the paper and on a card - light and dark`() {
        for ((name, p) in listOf("light" to ArtifactHouseStyle.LIGHT, "dark" to ArtifactHouseStyle.DARK)) {
            for ((what, colour) in listOf("ink" to p.ink, "soft" to p.soft, "mark" to p.mark, "good" to p.good, "miss" to p.miss)) {
                for ((ground, on) in listOf("paper" to p.paper, "card" to p.card)) {
                    val ratio = ArtifactHouseStyle.contrast(colour, on)
                    assertTrue(ratio >= ArtifactHouseStyle.AA, "$name $what on $ground is $ratio")
                }
            }
            // The edge of a thing to tap is not text: 3 to 1 (WCAG 1.4.11).
            for (on in listOf(p.paper, p.card)) assertTrue(ArtifactHouseStyle.contrast(p.edge, on) >= ArtifactHouseStyle.AA_EDGE, "$name edge")
        }
    }

    @Test
    fun `no colour is written into a rule - each comes from the palette that was checked`() {
        val css = ArtifactHouseStyle.css()
        val rules = css.lines().filterNot { it.trimStart().startsWith(":root") || it.trimStart().startsWith("@media") }.joinToString("\n")
        assertFalse(Regex("""#[0-9a-fA-F]{3,8}\b""").containsMatchIn(rules), "a colour outside the palette")
        for (p in listOf(ArtifactHouseStyle.LIGHT, ArtifactHouseStyle.DARK)) {
            for (colour in listOf(p.paper, p.card, p.ink, p.soft, p.rule, p.edge, p.mark, p.good, p.miss)) assertTrue(colour in css, colour)
        }
        assertTrue("prefers-color-scheme: dark" in css && "background-image" in css, "by the phone's own light or dark, on grained paper")
    }

    @Test
    fun `the sheet is one style element that can be found again`() {
        val tag = ArtifactHouseStyle.styleTag()
        assertTrue(tag.startsWith("<style id=\"${ArtifactHouseStyle.ID}\">") && tag.endsWith("</style>"))
        assertEquals("<p>x</p>", ArtifactHouseStyle.without("${tag}<p>x</p>"))
        assertEquals("<p>x</p>", ArtifactHouseStyle.without("${ArtifactHouseStyle.styleTag(ReadingMode.STANDARD)}<p>x</p>"))
        assertEquals("<p>x</p>", ArtifactHouseStyle.without("<p>x</p>"))
    }

    // Kev, 2026-12-16: "interactive learning, visualization, and content summarisation". No script runs in a sealed
    // page, so what a page does when it is touched is done by the sheet: these are the hooks the briefs write to.
    @Test
    fun `a tapped answer is marked by the sheet alone - right by its value, wrong by not having it`() {
        val css = ArtifactHouseStyle.css()
        assertTrue("""label:has(input[value="right"]:checked)""" in css)
        assertTrue("""label:has(input[type="radio"]:checked:not([value="right"]))""" in css)
        assertTrue("counter-increment: right" in css && "counter(right)" in css, "the score is counted by the sheet")
    }

    @Test
    fun `a mark is said in words and a sign - never by colour alone`() {
        val css = ArtifactHouseStyle.css()
        assertTrue(Regex("""label:has\(input\[value="right"]:checked\)::after \{ content: "\\2713  Right";""").containsMatchIn(css), "a tick and the word")
        assertTrue(Regex("""::after \{ content: "\\2715  Not quite";""").containsMatchIn(css), "a cross and the words")
        // After a wrong answer the right one is shown, by a dashed edge and in words.
        assertTrue("border-style: dashed" in css && "The answer" in css)
        assertTrue(Regex("""content: "Score: " counter\(right\) " of " counter\(asked\)""").containsMatchIn(css))
    }

    @Test
    fun `what is tapped is 48 pixels high or more - and shows where the focus is`() {
        val css = ArtifactHouseStyle.css()
        // 3rem is 48 CSS pixels at the root's 16, and grows with the phone's font size.
        assertTrue("min-height: 3rem" in rule(css, "label"))
        assertTrue("min-height: 3rem" in rule(css, "summary"))
        assertTrue(":focus-visible { outline:" in css)
        assertTrue("var(--edge)" in rule(css, "label"), "an answer's edge can be seen")
        // A long answer wraps beside its button and the mark keeps its own column: nothing drops under the button.
        assertTrue("grid-template-columns: auto 1fr auto" in rule(css, "label"))
    }

    @Test
    fun `nothing is set in italics - a slanted line is harder to read`() {
        for (mode in ReadingMode.entries) assertFalse("italic" in ArtifactHouseStyle.css(mode))
        assertTrue("font-style: normal" in rule(ArtifactHouseStyle.css(), "em, i, cite, dfn, address"))
    }

    @Test
    fun `the page's text follows the phone's font size - within what the phone's own setting covers`() {
        assertEquals(100, ArtifactHouseStyle.textZoom(1f))
        assertEquals(130, ArtifactHouseStyle.textZoom(1.3f))
        assertEquals(200, ArtifactHouseStyle.textZoom(2f))
        assertEquals(200, ArtifactHouseStyle.textZoom(3.5f))
        assertEquals(85, ArtifactHouseStyle.textZoom(0.5f))
        assertEquals(100, ArtifactHouseStyle.textZoom(Float.NaN))
    }

    @Test
    fun `nothing moves for a person who asked for less motion`() {
        assertTrue("prefers-reduced-motion: reduce" in ArtifactHouseStyle.css())
    }

    // Selectors 4: `:has()` may not sit inside `:has()`, and the engine drops a rule that does it. The first cut's
    // finished-quiz rules did, so a finished quiz was never felt and no test saw it.
    @Test
    fun `no rule puts a has inside a has - the engine would drop it whole`() {
        withFonts()
        val css = ArtifactHouseStyle.css()
        var at = css.indexOf(":has(")
        var seen = 0
        while (at >= 0) {
            var depth = 1
            var i = at + 5
            while (depth > 0) {
                when (css[i]) {
                    '(' -> depth++
                    ')' -> depth--
                }
                i++
            }
            assertFalse(":has(" in css.substring(at + 5, i - 1), css.substring(at, i))
            seen++
            at = css.indexOf(":has(", at + 5)
        }
        assertTrue(seen > 50, "the walk found the sheet's rules ($seen)")
    }

    @Test
    fun `a quiz of any length up to twelve is finished when each of its questions has an answer - and perfect when each is right`() {
        val css = ArtifactHouseStyle.css()
        val three = """body:has(input[name="q3"]):not(:has(input[name="q4"])):has(input[name="q1"]:checked):has(input[name="q2"]:checked):has(input[name="q3"]:checked)::after { background-image: url(m1k3-felt:finished); }"""
        assertTrue(three in css)
        val perfect = """body:has(input[name="q2"]):not(:has(input[name="q3"])):has(input[name="q1"][value="right"]:checked):has(input[name="q2"][value="right"]:checked)::after { background-image: url(m1k3-felt:perfect); }"""
        assertTrue(perfect in css)
        assertEquals(PageFeel.SLOTS, Regex("""url\(m1k3-felt:finished\)""").findAll(css).count())
        assertEquals(PageFeel.SLOTS, Regex("""url\(m1k3-felt:perfect\)""").findAll(css).count())
        // Perfect is said instead of finished, not as well: of two rules that both apply the more exact one wins,
        // and each of perfect's parts names one thing more ([value="right"]) than finished's. Looked at in Chrome
        // 159: a quiz with every answer right asks for perfect only.
        assertTrue(Regex("""body:has\(input\[name="q1"]\):not\(:has\(input\[name="q2"]\)\):has\(input\[name="q1"]\[value="right"]:checked\)::after""").containsMatchIn(css))
    }

    @Test
    fun `a signal's picture is never drawn - no rule after it sets the whole background and so undoes that`() {
        val css = ArtifactHouseStyle.css()
        assertTrue("label, summary, body::after { background-repeat: no-repeat; background-size: 0 0; }" in css)
        for (selector in listOf("label", "summary")) {
            assertFalse(Regex("""(?m)^\s*${selector}[^{\n]*\{[^}]*background:""").containsMatchIn(css), "$selector sets the background shorthand")
        }
    }

    @Test
    fun `a list of dates is a timeline - a ticked line is struck - a bar is a bar`() {
        val css = ArtifactHouseStyle.css()
        assertTrue("ol:has(> li > time)" in css)
        assertTrue("""label:has(input[type="checkbox"]:checked)""" in css)
        assertTrue("ul:has(> li > label)" in css, "a checklist's lines are boxes to tick, with no bullet beside each")
        assertTrue("progress" in css && "::-webkit-progress-value" in css)
        assertTrue("aside" in css && "dl" in css)
    }
}
