package app.m1k3.ai.assistant.ai.download

import java.io.File
import java.security.MessageDigest

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: the pre-push security read. A downloaded projector went to llama.cpp's native parser
 * on a size check alone; this is the hash it is now held to before it is renamed into place.
 * Confidence: 0.9 (pinned by the FIPS vectors in FileDigestTest).
 */

/** A file's SHA-256 as lower-case hex, read in pieces so a gigabyte file never sits in memory. */
object FileDigest {
    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
