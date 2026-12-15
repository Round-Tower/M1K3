package app.m1k3.ai.domain.avatar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-15. Prior: none (new file).
 * Context: Kev, on onboarding's "Pick a face": the fox "doesn't switch when I selected it". The
 * face above the picker was the pixel face whatever was picked. Confidence: 0.85.
 */
class FoxPreviewTest {
    @Test
    fun `the frames loop, one after another`() {
        assertEquals(0, FoxPreview.frameAt(0))
        assertEquals(1, FoxPreview.frameAt(FoxPreview.FRAME_MS))
        assertEquals(FoxPreview.FRAMES - 1, FoxPreview.frameAt(FoxPreview.FRAME_MS * (FoxPreview.FRAMES - 1)))
        assertEquals(0, FoxPreview.frameAt(FoxPreview.FRAME_MS * FoxPreview.FRAMES))
        assertEquals(0, FoxPreview.frameAt(-5))
    }

    @Test
    fun `each frame has its own file, in order`() {
        val files = (0 until FoxPreview.FRAMES).map(FoxPreview::asset)
        assertEquals("companions/fox_preview/00.png", files.first())
        assertEquals("companions/fox_preview/23.png", files.last())
        assertEquals(FoxPreview.FRAMES, files.toSet().size)
    }

    @Test
    fun `what first run shows above the picker is the face that was picked`() {
        assertEquals(FirstRunFace.FOX_PICTURE, FirstRunFace.of(FaceChoice.PHOSPHOR_FOX))
        assertEquals(FirstRunFace.PIXEL_FACE, FirstRunFace.of(FaceChoice.PIXEL_FACE))
        assertEquals(FirstRunFace.NOTHING, FirstRunFace.of(FaceChoice.NONE))
        assertTrue(FaceChoice.entries.all { FirstRunFace.of(it) in FirstRunFace.entries })
    }
}
