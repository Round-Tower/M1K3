package app.m1k3.ai.domain.tts.g2p

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Port of the two parser tests in `KokoroG2PBundledTests.swift`, plus the file header and style-index rules. */
class KokoroDictionaryTest {
    @Test
    fun `parse builds a lookup table, skipping malformed lines`() {
        val dict = KokoroDictionary.parse("hello\t50,83,54\nnotab\nempty\t\nworld\t65,156\n")
        assertContentEquals(intArrayOf(50, 83, 54), dict["hello"])
        assertContentEquals(intArrayOf(65, 156), dict["world"])
        assertNull(dict["notab"])
        assertNull(dict["empty"])
    }

    @Test
    fun `the byte parser keeps the Int init contract, junk id segments drop whole`() {
        // "5x0" must not become 50 (digit accumulation across junk). A final line
        // without a trailing newline parses too.
        val dict = KokoroDictionary.parse("mixed\t12,5x0,7\nlast\t9")
        assertContentEquals(intArrayOf(12, 7), dict["mixed"])
        assertContentEquals(intArrayOf(9), dict["last"])
    }

    @Test
    fun `parse reads multi-byte UTF-8 words from bytes`() {
        val dict = KokoroDictionary.parse("café\t1,2\n".encodeToByteArray())
        assertContentEquals(intArrayOf(1, 2), dict["café"])
    }

    @Test
    fun `a G2P can be built straight from inflated bytes`() {
        val g2p = KokoroG2P.fromInflated("aa\t101\nbb\t102\n".encodeToByteArray())
        assertEquals(listOf(101, 16, 102), g2p.phonemeTokens("aa bb"))
    }

    @Test
    fun `the file header is a little-endian uncompressed size then raw deflate`() {
        val file = byteArrayOf(0x0B, 0x01, 0x00, 0x00, 0x55, 0x66)
        assertEquals(4, KokoroDictionary.HEADER_BYTES)
        assertEquals(267, KokoroDictionary.inflatedSize(file))
        assertFalse(KokoroDictionary.hasPayload(byteArrayOf(1, 2, 3, 4)))
        assertTrue(KokoroDictionary.hasPayload(file))
    }

    @Test
    fun `the style row is the unwrapped token count, clamped to the last row`() {
        assertEquals(14, KokoroVoiceStyle.rowIndex(14))
        assertEquals(0, KokoroVoiceStyle.rowIndex(0))
        assertEquals(0, KokoroVoiceStyle.rowIndex(-3))
        assertEquals(509, KokoroVoiceStyle.rowIndex(9999))
        assertEquals(510, KokoroVoiceStyle.ROWS)
        assertEquals(256, KokoroVoiceStyle.STYLE_WIDTH)
    }
}
