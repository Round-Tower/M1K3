package app.m1k3.ai.domain.chat.artifact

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
 */
class ArtifactHouseStyleTest {
    @AfterTest
    fun reset() {
        ArtifactHouseStyle.pixelFontBase64 = null
    }

    @Test
    fun `the sheet loads nothing - a sealed page could not fetch it`() {
        ArtifactHouseStyle.pixelFontBase64 = "AAEC"
        val css = ArtifactHouseStyle.css()
        assertFalse("@import" in css)
        // The grain's own filter is named inside its SVG (url(%23n)): a pointer within the picture, not an address.
        // A signal's address ([PageFeel]) is answered by the app itself and is on no network.
        assertFalse(Regex("""url\(\s*+["']?+(?!data:|%23|${PageFeel.SCHEME}:)""").containsMatchIn(css), "a url that is not data:")
        assertFalse("http://" in css.replace("http://www.w3.org/2000/svg", ""), "an address in the sheet")
        assertFalse("https://" in css)
    }

    @Test
    fun `titles are in the pixel face when the app has handed it over - and still titles when it has not`() {
        assertFalse("@font-face" in ArtifactHouseStyle.css())
        assertTrue("h1" in ArtifactHouseStyle.css())

        ArtifactHouseStyle.pixelFontBase64 = "AAEC"
        val css = ArtifactHouseStyle.css()
        assertTrue("@font-face" in css && "url(data:font/ttf;base64,AAEC)" in css)
    }

    @Test
    fun `words are in a serif - on off-white paper or black - by the phone's own light or dark`() {
        val css = ArtifactHouseStyle.css()
        assertTrue("serif" in css)
        assertTrue("prefers-color-scheme: dark" in css)
        assertTrue("background-image" in css, "the paper's grain")
    }

    @Test
    fun `the sheet is one style element that can be found again`() {
        val tag = ArtifactHouseStyle.styleTag()
        assertTrue(tag.startsWith("<style id=\"${ArtifactHouseStyle.ID}\">") && tag.endsWith("</style>"))
        assertEquals("<p>x</p>", ArtifactHouseStyle.without("${tag}<p>x</p>"))
        assertEquals("<p>x</p>", ArtifactHouseStyle.without("<p>x</p>"))
    }

    @Test
    fun `nothing in the sheet can end its own element early`() {
        ArtifactHouseStyle.pixelFontBase64 = "AAEC"
        assertFalse("</style" in ArtifactHouseStyle.css().lowercase())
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
    fun `a list of dates is a timeline - a ticked line is struck - a bar is a bar`() {
        val css = ArtifactHouseStyle.css()
        assertTrue("ol:has(> li > time)" in css)
        assertTrue("""label:has(input[type="checkbox"]:checked)""" in css)
        assertTrue("progress" in css && "::-webkit-progress-value" in css)
        assertTrue("aside" in css && "dl" in css)
    }

    // Seen on the emulator: a flashcard's front is a whole sentence, and a sentence in capitals of pixels is hard
    // to read (harder still for a dyslexic reader). The pixel face is for titles and short labels.
    @Test
    fun `a card's front is set in the reading face - the pixel face is kept for titles`() {
        val css = ArtifactHouseStyle.css()
        assertTrue("h1, h2, h3, h4, th { font-family:" in css)
        assertFalse(Regex("""summary[^{]*\{[^}]*text-transform""").containsMatchIn(css))
    }
}
