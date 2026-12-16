// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file). Context: the one fence rule both parsers share.
// Confidence: 0.85.
package app.m1k3.ai.domain.chat.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FencesTest {
    @Test
    fun `an opening fence reads its backtick run and its tag`() {
        assertEquals(Fences.Opening(3, "html"), Fences.opening("```html"))
        assertEquals(Fences.Opening(4, "html"), Fences.opening("  ````html  "))
        assertEquals(Fences.Opening(3, ""), Fences.opening("```"))
    }

    @Test
    fun `fewer than three backticks, or text first, is no fence`() {
        assertNull(Fences.opening("``"))
        assertNull(Fences.opening("use ```x``` here"))
        assertNull(Fences.opening(""))
    }

    @Test
    fun `a fence closes on at least as many backticks and nothing else`() {
        assertTrue(Fences.closes("```", 3))
        assertTrue(Fences.closes("  ````  ", 3))
        assertFalse(Fences.closes("```js", 3))
        assertFalse(Fences.closes("```", 4))
        assertFalse(Fences.closes("", 3))
    }
}
