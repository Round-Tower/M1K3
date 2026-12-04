package app.m1k3.ai.domain.tts.g2p

import java.io.File
import java.util.zip.Inflater

/**
 * Test fixture: loads the real misaki-gb dictionary the Android app ships, from the
 * repo by a path relative to the `:shared` module. Inflating lives here (JVM) because
 * `commonMain` stays pure Kotlin; the app inflates with the same raw-DEFLATE call.
 */
internal object BundledDictionary {
    private const val RELATIVE_PATH = "../composeApp/src/androidMain/assets/kokoro/g2p-en-gb.deflate"

    private fun locate(): File {
        val candidates = listOf(File(RELATIVE_PATH), File("app/shared/$RELATIVE_PATH"), File("shared/$RELATIVE_PATH"))
        return candidates.firstOrNull { it.isFile }
            ?: error(
                "Kokoro dictionary missing. Looked for $RELATIVE_PATH relative to ${File(".").absoluteFile.normalize()} " +
                    "(copy macos/Sources/M1K3Kokoro/Resources/g2p-en-gb.deflate to " +
                    "app/composeApp/src/androidMain/assets/kokoro/).",
            )
    }

    /** `[UInt32 LE size][raw DEFLATE]` to the UTF-8 dictionary bytes. */
    fun inflate(file: ByteArray): ByteArray {
        check(KokoroDictionary.hasPayload(file)) { "dictionary file is too short" }
        val out = ByteArray(KokoroDictionary.inflatedSize(file))
        val inflater = Inflater(true) // nowrap: raw DEFLATE, no zlib header or Adler-32
        try {
            inflater.setInput(file, KokoroDictionary.HEADER_BYTES, file.size - KokoroDictionary.HEADER_BYTES)
            var written = 0
            while (written < out.size && !inflater.finished()) {
                val n = inflater.inflate(out, written, out.size - written)
                check(n > 0 || !inflater.needsInput()) { "inflate stalled at $written of ${out.size}" }
                written += n
            }
            check(written == out.size) { "inflated $written bytes, header said ${out.size}" }
        } finally {
            inflater.end()
        }
        return out
    }

    val inflated: ByteArray by lazy { inflate(locate().readBytes()) }

    val dictionary: Map<String, IntArray> by lazy { KokoroDictionary.parse(inflated) }

    val g2p: KokoroG2P by lazy { KokoroG2P(dictionary) }
}
