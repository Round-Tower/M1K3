package app.m1k3.ai.assistant.home

import app.m1k3.ai.domain.avatar.FaceChoice
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: M1K3 Home runs in its own process and reads M1K3's settings file by hand, so the
 * face Kev picked in Settings is the face on the home. Confidence: 0.8.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MainSettingsPeekTest {
    private fun parse(xml: String) = MainSettingsPeek.parse(xml.byteInputStream())

    @Test
    fun readsTheFaceAndTheSwitches() {
        val settings =
            parse(
                """<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
                <map>
                    <string name="user_name">Kev &amp; co</string>
                    <string name="selected_avatar">pixel-face</string>
                    <boolean name="sound_effects_enabled" value="false" />
                    <boolean name="haptics_enabled" value="false" />
                    <int name="launches" value="4" />
                </map>""",
            )
        assertEquals(MainSettings(face = FaceChoice.PIXEL_FACE, sounds = false, haptics = false), settings)
    }

    @Test
    fun readsTheBrainTheChatSavedAndTheMarkerItsProcessLeft() {
        // Added 2026-12-07: the home's "Brain" row (BrainPresence).
        val settings =
            parse(
                """<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
                <map>
                    <string name="selected_m1k3_tier">big</string>
                    <string name="brain_awake_pid">4242</string>
                </map>""",
            )
        assertEquals("big", settings.brainTierKey)
        assertEquals(4242, settings.brainAwakePid)
        assertEquals(null, MainSettings().brainTierKey)
        assertEquals(null, MainSettings().brainAwakePid)
    }

    @Test
    fun anEmptyFileIsTheDefaults() {
        assertEquals(MainSettings(), parse("<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map />"))
        assertEquals(FaceChoice.default, MainSettings().face)
    }

    // Pre-push review, 2026-12-06: a failed read used to return the defaults, and the default face
    // is the 3D fox, so a read that landed mid-write built Filament for someone who picked None.
    private val dir get() = java.io.File(org.robolectric.RuntimeEnvironment.getApplication().applicationInfo.dataDir, "shared_prefs").apply { mkdirs() }

    private fun file(name: String) = java.io.File(dir, name)

    private val pixel = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><string name=\"selected_avatar\">pixel-face</string></map>"

    @Test
    fun noFileYetIsTheDefaults() {
        file("ma_ai_prefs.xml").delete()
        file("ma_ai_prefs.xml.bak").delete()
        assertEquals(MainSettings(), MainSettingsPeek.read(org.robolectric.RuntimeEnvironment.getApplication()))
    }

    @Test
    fun aHalfWrittenFileIsNoAnswer() {
        file("ma_ai_prefs.xml.bak").delete()
        file("ma_ai_prefs.xml").writeText("<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><string name=\"selected_av")
        org.junit.Assert.assertNull(MainSettingsPeek.read(org.robolectric.RuntimeEnvironment.getApplication()))
    }

    @Test
    fun theBackupIsReadWhileAWriteIsUnderWay() {
        file("ma_ai_prefs.xml").writeText("<?xml version='1.0' ?><map><string name=\"selected_av")
        file("ma_ai_prefs.xml.bak").writeText(pixel)
        assertEquals(FaceChoice.PIXEL_FACE, MainSettingsPeek.read(org.robolectric.RuntimeEnvironment.getApplication())?.face)
        file("ma_ai_prefs.xml.bak").delete()
    }
}
