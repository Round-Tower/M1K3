package app.m1k3.ai.domain.settings

import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * Settings ▸ About says which build this is, so a build that arrived from the Play Store can be told
 * from the one before it. The code is version × 1000 + build (/VERSIONING.md).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-09, Confidence 0.85. Prior: none (new file).
 */
class VersionLabelTest {
    @Test
    fun `a play build shows its build number beside the version`() {
        assertEquals("1.2.1 (7)", VersionLabel.of("1.2.1", 10201007))
        assertEquals("2.0.0 (999)", VersionLabel.of("2.0.0", 20000999))
    }

    @Test
    fun `a local build has no build number and shows the version alone`() {
        assertEquals("1.2.1", VersionLabel.of("1.2.1", 10201000))
    }

    @Test
    fun `a code from before builds were counted shows the version alone`() {
        assertEquals("1.2.1", VersionLabel.of("1.2.1", 10201))
    }

    @Test
    fun `a missing version name still says something`() {
        assertEquals("?", VersionLabel.of(null, 10201007))
    }
}
