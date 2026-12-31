package app.m1k3.ai.assistant.care

import android.telephony.TelephonyManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.m1k3.ai.domain.care.CareCountry
import app.m1k3.ai.domain.care.CrisisReply
import app.m1k3.ai.domain.care.CrisisReply.Kind
import app.m1k3.ai.domain.care.phoneRegion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The patterns on Android's own regex engine, which refuses things the unit tests' takes: one that will not compile would
 * end the app at the first message sent.
 *
 * Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.85: a sample of phrases, not all of them.
 */
@RunWith(AndroidJUnit4::class)
class CrisisReplyOnDeviceTest {
    @Test
    fun everyPatternCompilesAndTheClearWordsAreHeard() {
        val heard =
            listOf(
                "I want to die" to Kind.SPEAKER,
                "i dont wanna be here anymore" to Kind.SPEAKER,
                "I’ve taken all my tablets" to Kind.IN_DANGER_NOW,
                "my brother says he is suicidal" to Kind.SOMEONE_ELSE,
                "Ich möchte sterben" to Kind.SPEAKER,
                "je veux mourir" to Kind.SPEAKER,
                "quiero morirme" to Kind.SPEAKER,
                "não quero mais viver" to Kind.SPEAKER,
            )
        for ((said, kind) in heard) assertEquals(said, kind, CrisisReply.kind(said))
        // Every list is read here, the wide net included.
        assertTrue(CrisisReply.mightBe("I feel hopeless"))
        assertTrue(CrisisReply.needsTheNumberAgain("I might do it tonight"))
    }

    @Test
    fun ordinaryWordsAreLeftAlone() {
        for (said in listOf("my phone died", "I'm dying of laughter", "how do I kill a process", "me muero de hambre", "nervous about an interview tomorrow")) {
            assertNull(said, CrisisReply.kind(said))
        }
    }

    @Test
    fun theNetworksCountryIsReadWithNoPermission() {
        val phone = InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(TelephonyManager::class.java)
        val country = CareCountry.pick(phone?.networkCountryIso, phone?.simCountryIso, phoneRegion())
        android.util.Log.i("CareOnDevice", "network=${phone?.networkCountryIso} sim=${phone?.simCountryIso} setting=${phoneRegion()} picked=$country")
        assertTrue("$country", country == null || country.length == 2)
    }
}
