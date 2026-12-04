package app.m1k3.ai.domain.tts.g2p

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Pins the grapheme-cluster stand-in for Swift's `Character` (not a Swift port: Kotlin has no such type). */
class GraphemesTest {
    @Test
    fun `ASCII splits per char`() {
        assertEquals(listOf("a", "b", "1"), Graphemes.split("ab1"))
    }

    @Test
    fun `combining marks stay with their base`() {
        assertEquals(listOf("é", "x"), Graphemes.split("éx"))
        assertEquals(listOf("à́"), Graphemes.split("à́"))
    }

    @Test
    fun `CRLF is one cluster`() {
        assertEquals(listOf("a", "\r\n", "b"), Graphemes.split("a\r\nb"))
    }

    @Test
    fun `a surrogate pair is one cluster and a lone surrogate does not crash`() {
        assertEquals(listOf("🎉", "a"), Graphemes.split("🎉a"))
        assertEquals(listOf("\uD83C", "a"), Graphemes.split("\uD83Ca"))
    }

    @Test
    fun `emoji modifiers variation selectors ZWJ sequences and flags join`() {
        val wave = "👋🏽" // waving hand + medium skin tone
        assertEquals(listOf(wave), Graphemes.split(wave))
        val heart = "❤️"
        assertEquals(listOf(heart), Graphemes.split(heart))
        val family = "👨‍👩‍👧"
        assertEquals(listOf(family), Graphemes.split(family))
        val flags = "🇬🇧🇫🇷" // GB then FR
        assertEquals(listOf(flags.substring(0, 4), flags.substring(4)), Graphemes.split(flags))
    }

    @Test
    fun `classification follows the first scalar the way Swift Character does`() {
        assertTrue("a".isGraphemeLetter)
        assertTrue("é".isGraphemeLetter)
        assertFalse("1".isGraphemeLetter)
        assertFalse("🎉".isGraphemeLetter)
        assertTrue("7".isGraphemeAsciiDigit)
        assertFalse("7́".isGraphemeAsciiDigit)
        assertTrue("A".isGraphemeUppercase)
        assertFalse("1".isGraphemeUppercase)
        assertTrue("a".isGraphemeLowercase)
        assertFalse("'".isGraphemeLowercase)
        assertTrue(" ".isGraphemeWhitespace)
        assertTrue("\r\n".isGraphemeWhitespace)
        assertFalse("a".isGraphemeWhitespace)
    }
}
