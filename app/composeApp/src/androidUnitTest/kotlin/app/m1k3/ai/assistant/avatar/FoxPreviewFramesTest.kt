package app.m1k3.ai.assistant.avatar

import app.m1k3.ai.domain.avatar.FoxPreview
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The fox's picture at first run is drawn from files in the app's assets. The repo ignores
 * `*.png`, so a frame can be on the machine that wrote it and missing from the build that ships:
 * the picture would then be nothing at all, with no error. Kev + claude-opus-5.5, 2026-12-15.
 */
class FoxPreviewFramesTest {
    @Test
    fun `every frame the fox's picture names is in the app's assets`() {
        val assets = File("src/androidMain/assets")
        assertTrue(assets.isDirectory, "run from the composeApp module: ${assets.absolutePath}")
        val missing = (0 until FoxPreview.FRAMES).map(FoxPreview::asset).filterNot { File(assets, it).isFile }
        assertTrue(missing.isEmpty(), "missing: $missing")
    }
}
