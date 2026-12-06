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
    fun anEmptyFileIsTheDefaults() {
        assertEquals(MainSettings(), parse("<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map />"))
        assertEquals(FaceChoice.default, MainSettings().face)
    }
}
