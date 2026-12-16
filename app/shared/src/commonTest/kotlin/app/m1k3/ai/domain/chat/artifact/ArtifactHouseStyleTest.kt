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
        assertFalse(Regex("""url\(\s*+["']?+(?!data:|%23)""").containsMatchIn(css), "a url that is not data:")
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
}
