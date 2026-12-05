package app.m1k3.ai.domain.tts.g2p

// Signed: Kev + claude-sonnet-5.5, 2026-12-04, Confidence 0.8. A port of the Mac app's Swift
// (macos/Sources/M1K3Kokoro), written in a subagent of the session that reviewed it; the model
// is the one its commit trailer names. Prior: none (new file).
// Review: Kev + claude-fable-5.2, 2026-12-04. Run against the Swift sources compiled standalone:
// the same model tokens on 25 lines the port's author never saw. The audio is unheard.

/**
 * Parser for the bundled misaki-gb pronunciation dictionary (Apache 2.0, 197k British
 * English words), plus the file-format constants a caller needs to inflate it.
 *
 * Port of the `parse` functions in `macos/Sources/M1K3Kokoro/KokoroG2P+Bundled.swift`.
 *
 * ## File format
 * `g2p-en-gb.deflate` is `[UInt32 LE uncompressedSize][raw DEFLATE bytes]`: about 1.5 MB
 * compressed from about 7.7 MB of `word<TAB>id,id,...` lines. The DEFLATE stream is RAW
 * (no zlib header, no Adler-32 trailer). Swift's `COMPRESSION_ZLIB` is raw DEFLATE despite
 * its name; on the JVM that is `Inflater(true)`. Inflating belongs to the caller
 * (this module's `commonMain` has no inflater):
 * ```kotlin
 * val out = ByteArray(KokoroDictionary.inflatedSize(file))
 * val inflater = Inflater(true)
 * inflater.setInput(file, KokoroDictionary.HEADER_BYTES, file.size - KokoroDictionary.HEADER_BYTES)
 * // loop inflater.inflate(out, written, out.size - written) until written == out.size
 * val g2p = KokoroG2P.fromInflated(out)
 * ```
 */
object KokoroDictionary {
    /** Bytes of the little-endian size header before the DEFLATE stream. */
    const val HEADER_BYTES = 4

    /** True when [file] is longer than the header, the Swift `data.count > 4` guard. */
    fun hasPayload(file: ByteArray): Boolean = file.size > HEADER_BYTES

    /** The uncompressed size the header promises. */
    fun inflatedSize(file: ByteArray): Int {
        require(file.size >= HEADER_BYTES) { "dictionary file shorter than its header" }
        return (file[0].toInt() and 0xFF) or
            ((file[1].toInt() and 0xFF) shl 8) or
            ((file[2].toInt() and 0xFF) shl 16) or
            ((file[3].toInt() and 0xFF) shl 24)
    }

    /** Parses `word<TAB>id,id,...` text. Convenience over [parse] for bytes. */
    fun parse(text: String): Map<String, IntArray> = parse(text.encodeToByteArray())

    /**
     * Byte-level parser, the load-time hot path: one pass over the UTF-8 buffer, digits
     * accumulated by hand. Tab-less lines are skipped, empty ids are skipped, and an id
     * segment containing any non-digit is dropped whole (so `5x0` never becomes 50).
     * A later duplicate key replaces an earlier one.
     */
    fun parse(bytes: ByteArray): Map<String, IntArray> {
        val dict = HashMap<String, IntArray>(262_144)
        val newline = 0x0A
        val tab = 0x09
        val comma = 0x2C
        var scratch = IntArray(64)
        var index = 0
        val count = bytes.size
        while (index < count) {
            var lineEnd = index
            while (lineEnd < count && bytes[lineEnd].toInt() != newline) lineEnd++
            var tabAt = index
            while (tabAt < lineEnd && bytes[tabAt].toInt() != tab) tabAt++
            if (tabAt > index && tabAt < lineEnd) {
                var ids = 0
                var value = 0
                var hasDigit = false
                var segmentValid = true
                var cursor = tabAt + 1
                while (cursor <= lineEnd) {
                    val byte = if (cursor < lineEnd) bytes[cursor].toInt() else comma
                    if (byte in 0x30..0x39) {
                        value = value * 10 + (byte - 0x30)
                        hasDigit = true
                    } else if (byte == comma) {
                        if (hasDigit && segmentValid) {
                            if (ids == scratch.size) scratch = scratch.copyOf(ids * 2)
                            scratch[ids++] = value
                        }
                        value = 0
                        hasDigit = false
                        segmentValid = true
                    } else {
                        segmentValid = false
                    }
                    cursor++
                }
                if (ids > 0) {
                    dict[bytes.decodeToString(index, tabAt)] = scratch.copyOf(ids)
                }
            }
            index = lineEnd + 1
        }
        return dict
    }
}

/**
 * The rule for picking the Kokoro style vector, and the format of the voice pack.
 *
 * Port of the row rule in `macos/Sources/M1K3Kokoro/KokoroVoices.swift` (file IO is not ported).
 *
 * ## Format of `voices-v1.0.bin`
 * A numpy `.npz`: a ZIP of one `<voice>.npy` per voice (for example `bm_daniel.npy`), entries
 * STORED (uncompressed). Each `.npy` is a float32 array of shape `(510, 1, 256)`: one
 * 256-wide style vector per possible phoneme-token length. The `.npy` data starts at
 * `10 + headerLen` after the magic `\x93NUMPY` (version 1.0, little-endian uint16 header
 * length). numpy's `savez` streams entries, so the ZIP local headers may carry ZIP64
 * sentinels (`0xFFFFFFFF` sizes) with the real sizes in the extra field (id `0x0001`).
 *
 * ## Which row
 * The model's `style` input is `voice[tokenCount]`, a `[1, 256]` row indexed by the count
 * of tokens WITHOUT the pad wrap (`G2PResult.tokens.size` or `phonemeTokens(...).size`),
 * clamped to a valid row. See [rowIndex].
 */
object KokoroVoiceStyle {
    /** Rows per voice array (max phoneme-token length + 1). */
    const val ROWS = 510

    /** Width of one style vector. */
    const val STYLE_WIDTH = 256

    /** Row of the voice array to use for [tokenCount] unwrapped tokens, clamped to 0 until [ROWS]. */
    fun rowIndex(tokenCount: Int): Int = tokenCount.coerceIn(0, ROWS - 1)
}
