package app.m1k3.ai.assistant.ai.download

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: the pre-push security read: a downloaded projector went to the native parser on a
 * size check alone. Confidence: 0.9.
 */
class FileDigestTest {
    @Test
    fun `a file's SHA-256 is the well-known one for its bytes`() {
        val file = File.createTempFile("digest", ".bin").apply { deleteOnExit() }
        file.writeText("abc")
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", FileDigest.sha256(file))
    }

    @Test
    fun `a file larger than one read buffer is hashed whole`() {
        val file = File.createTempFile("digest", ".bin").apply { deleteOnExit() }
        file.writeBytes(ByteArray(1_000_000) { 'a'.code.toByte() })
        // SHA-256 of one million 'a' (FIPS 180-2's long message).
        assertEquals("cdc76e5c9914fb9281a1c7e284d73e67f1809a48a497200e046d39ccc7112cd0", FileDigest.sha256(file))
    }
}
