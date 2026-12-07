package app.m1k3.ai.assistant.eval

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Who may start an eval run. A debuggable build: anyone with adb, as before. A developer's
 * build that is not debuggable (the R8 `optimized` one): only a launch whose files are in the
 * app's own outside folder, which adb can write and other apps cannot. A store release: no one.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.8 (the rule; the folder's
 * permissions are Android's and were read off the Pixel). Prior: none (new file).
 */
class EvalAccessTest {
    private val dir = "/storage/emulated/0/Android/data/app.m1k3/files/eval"

    @Test
    fun `a debuggable build runs whatever paths it is given`() {
        assertTrue(EvalAccess.allows(debuggable = true, devBuild = true, fixturesOnPhone = true, sdk = 36, paths = listOf("/data/data/app.m1k3/files/f.json"), evalDir = null))
    }

    @Test
    fun `a store release never runs one`() {
        assertFalse(EvalAccess.allows(debuggable = false, devBuild = false, fixturesOnPhone = true, sdk = 36, paths = listOf("$dir/f.json", "$dir/out.json"), evalDir = dir))
    }

    @Test
    fun `a developer's build runs one only from its own eval folder`() {
        assertTrue(EvalAccess.allows(debuggable = false, devBuild = true, fixturesOnPhone = true, sdk = 36, paths = listOf("$dir/f.json", "$dir/out.json"), evalDir = dir))
        // One path outside is enough to refuse: the results must not be written where others read.
        assertFalse(EvalAccess.allows(debuggable = false, devBuild = true, fixturesOnPhone = true, sdk = 36, paths = listOf("$dir/f.json", "/sdcard/Download/out.json"), evalDir = dir))
        assertFalse(EvalAccess.allows(debuggable = false, devBuild = true, fixturesOnPhone = true, sdk = 36, paths = listOf("/data/data/app.m1k3/files/f.json"), evalDir = dir))
    }

    @Test
    fun `a folder that only starts with the same letters is outside`() {
        assertFalse(EvalAccess.allows(debuggable = false, devBuild = true, fixturesOnPhone = true, sdk = 36, paths = listOf("${dir}uation/f.json"), evalDir = dir))
        assertFalse(EvalAccess.allows(debuggable = false, devBuild = true, fixturesOnPhone = true, sdk = 36, paths = listOf(dir), evalDir = dir))
    }

    @Test
    fun `no paths or no folder is a refusal`() {
        assertFalse(EvalAccess.allows(debuggable = false, devBuild = true, fixturesOnPhone = true, sdk = 36, paths = emptyList(), evalDir = dir))
        assertFalse(EvalAccess.allows(debuggable = false, devBuild = true, fixturesOnPhone = true, sdk = 36, paths = listOf("$dir/f.json"), evalDir = null))
    }

    // Pre-push security read, 2026-12-07.
    @Test
    fun `a launch that names a fixtures file which is not there is refused`() {
        assertFalse(EvalAccess.allows(debuggable = false, devBuild = true, fixturesOnPhone = false, sdk = 36, paths = listOf("$dir/f.json", "$dir/out.json"), evalDir = dir))
    }

    @Test
    fun `before Android 11 other apps can write to the folder, so the build is refused there`() {
        assertFalse(EvalAccess.allows(debuggable = false, devBuild = true, fixturesOnPhone = true, sdk = 29, paths = listOf("$dir/f.json", "$dir/out.json"), evalDir = dir))
        assertTrue(EvalAccess.allows(debuggable = false, devBuild = true, fixturesOnPhone = true, sdk = 30, paths = listOf("$dir/f.json", "$dir/out.json"), evalDir = dir))
    }

    @Test
    fun `an eval run reads nothing of the person's own`() {
        var reads = 0
        val saved = {
            reads += 1
            "Sam"
        }
        try {
            EvalAudition.running = true
            assertNull(EvalAudition.personal(saved))
            assertEquals(0, reads)
        } finally {
            EvalAudition.running = false
        }
        assertEquals("Sam", EvalAudition.personal(saved))
    }
}
