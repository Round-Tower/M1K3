package app.m1k3.ai.domain.care

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * The JVM's side of [careRegex] and [phoneRegion]. Android's are its own engine and setting: a phone check.
 *
 * Signed: Kev + claude-sonnet-5-6, 2026-12-31, Confidence 0.8. Prior: none (new file).
 */
class CarePlatformTest {
    @Test
    fun `a letter with an accent is a letter, as ICU reads it`() {
        assertTrue(careRegex("""\bél\b""").containsMatchIn(" él "))
        assertEquals(listOf("vergüenza"), careRegex("""\w+""").findAll("vergüenza").map { it.value }.toList())
    }

    @Test
    fun `the region is the setting's country, or nothing`() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale("en", "IE"))
            assertEquals("IE", phoneRegion())
            Locale.setDefault(Locale("en"))
            assertNull(phoneRegion())
        } finally {
            Locale.setDefault(before)
        }
    }
}
