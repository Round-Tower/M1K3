// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file).
// Context: the seal's decisions as the WebView client makes them, run for real (Robolectric) instead of read from the
// source: a refused request must get an empty answer and an allowed one must pass; a refused navigation must come back
// true (= the view does NOT follow it). Confidence: 0.8.
package app.m1k3.ai.assistant.ui

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SealedWebViewClientTest {
    @Test
    fun `a network request is answered with nothing and never passed on`() {
        for (url in listOf("https://evil.example/?d=secret", "http://127.0.0.1:8080/x", "file:///data/x", "content://a/b", "ws://x", "")) {
            val answer = SealedWebViewClient.answerFor(url)
            assertNotNull(answer, url)
            assertEquals(403, answer.statusCode, url)
            assertEquals(0, answer.data.readBytes().size, url)
        }
    }

    @Test
    fun `an inert request is let through`() {
        assertNull(SealedWebViewClient.answerFor("data:image/png;base64,AAAA"))
        assertNull(SealedWebViewClient.answerFor("about:blank"))
    }

    @Test
    fun `a navigation off the page is refused, and one within it is followed`() {
        assertTrue(SealedWebViewClient.refusesNavigation("https://evil.example/"))
        assertTrue(SealedWebViewClient.refusesNavigation("data:text/html,<p>x</p>"))
        assertTrue(SealedWebViewClient.refusesNavigation("javascript:alert(1)"))
        assertFalse(SealedWebViewClient.refusesNavigation("about:blank#top"))
        assertFalse(SealedWebViewClient.refusesNavigation("#section"))
    }
}
