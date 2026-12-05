package app.m1k3.ai.domain.tts.g2p

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Port of `LetterToSoundTests.swift`, plus the phoneme-map refusal cases from `KokoroPhonemeMapTests.swift`. */
class LetterToSoundTest {
    @Test
    fun `the names that started this, Kev is speakable`() {
        assertEquals("kˈɛv", LetterToSound.ipa("Kev"))
        assertEquals("kˈɛvɪn", LetterToSound.ipa("Kevin"))
    }

    @Test
    fun `rule families produce the expected IPA`() {
        assertEquals("ʃˈeɪn", LetterToSound.ipa("shane")) // sh + magic-e
        assertEquals("glˈɑːp", LetterToSound.ipa("glarp")) // ar
        assertEquals("θɹˈɒk", LetterToSound.ipa("throck")) // th + ck
        assertEquals("nˈæp", LetterToSound.ipa("knapp")) // kn + doubled p
        assertEquals("ɹˈɛnləʊ", LetterToSound.ipa("wrenlow")) // wr + final ow
        assertEquals("kwˈɛnbi", LetterToSound.ipa("quenby")) // qu + final y
        assertEquals("mˈɔɪl", LetterToSound.ipa("moyle")) // oy + silent e
        assertEquals("kɹˈiːl", LetterToSound.ipa("creel")) // ee
        assertEquals("flˈʌmp", LetterToSound.ipa("flump")) // short u default
        assertEquals("sˈɪndə", LetterToSound.ipa("cinder")) // soft c + final er
        assertEquals("ʤˈaɪɹ", LetterToSound.ipa("gyre")) // soft g + magic-e
    }

    @Test
    fun `soft c and g survive the dropped final e, face is not fake`() {
        assertEquals("fˈeɪs", LetterToSound.ipa("face"))
        assertEquals("kˈeɪʤ", LetterToSound.ipa("cage"))
        assertEquals("ɹˈeɪs", LetterToSound.ipa("race"))
        assertEquals("sˈɪns", LetterToSound.ipa("since"))
        assertEquals("vˈɔɪs", LetterToSound.ipa("voice"))
        assertEquals("lˈɑːʤ", LetterToSound.ipa("large"))
        assertEquals("bɹˈaɪs", LetterToSound.ipa("bryce"))
    }

    @Test
    fun `stress lands before the first vowel`() {
        assertEquals("stɹˈænd", LetterToSound.ipa("strand"))
    }

    @Test
    fun `non-ASCII letters refuse, the old silence is preserved for them`() {
        assertNull(LetterToSound.ipa("Zoë"))
        assertNull(LetterToSound.ipa("こころ"))
        assertNull(LetterToSound.tokens("Zoë"))
    }

    @Test
    fun `tokens render through the phoneme map`() {
        // kˈɛv = k(53) ˈ(156) ɛ(86) v(64), the ids the bundled vocab uses.
        assertEquals(listOf(53, 156, 86, 64), LetterToSound.tokens("kev"))
    }

    @Test
    fun `an unmapped character fails the whole phoneme string, no half-words`() {
        assertNull(KokoroPhonemeMap.tokens("kˈɛ⟡v"))
        assertNull(KokoroPhonemeMap.tokens(""))
    }

    @Test
    fun `phoneme map is longest match, diphthongs are single tokens`() {
        assertEquals(listOf(24), KokoroPhonemeMap.tokens("eɪ"))
        assertEquals(listOf(156, 33), KokoroPhonemeMap.tokens("ˈəʊ"))
        // ɹ and r share a token; long vowels are vowel + length mark.
        assertEquals(listOf(123), KokoroPhonemeMap.tokens("r"))
        assertEquals(listOf(51, 158), KokoroPhonemeMap.tokens("iː"))
    }
}
