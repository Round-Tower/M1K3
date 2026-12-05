package app.m1k3.ai.domain.avatar

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file)
 * Context: Kev: "Is there no way to optimize the fox in?" The fox shares the GPU with Big.
 * Confidence: 0.7: the budget is cheaper by construction; how it looks and runs is a Pixel check.
 */
class FoxRenderTest {
    @Test
    fun `the fox draws at most a quarter of the screen's pixels`() {
        assertTrue(FoxRender.SCALE * FoxRender.SCALE <= 0.25f)
        assertTrue(FoxRender.SCALE > 0f)
    }

    @Test
    fun `the glow is lighter than Filament's default`() {
        // Filament's defaults: a 384-pixel bloom buffer and 6 levels.
        assertTrue(FoxRender.BLOOM_RESOLUTION < 384)
        assertTrue(FoxRender.BLOOM_LEVELS < 6)
    }
}
