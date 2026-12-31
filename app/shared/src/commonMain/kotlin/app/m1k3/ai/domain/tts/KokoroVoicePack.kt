package app.m1k3.ai.domain.tts

/**
 * M1K3's own voice on Android: the Kokoro model and Daniel's voice, as two
 * files fetched once from Hugging Face when the user asks for them. Each is
 * pinned to one commit of the repository, with its exact size and SHA-256, so
 * what runs is the file that was checked and not whatever the repository holds
 * later.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.8. Kev asked for
 * "our kokoro voice". The sizes and hashes are of the files as downloaded and
 * hashed on 2026-12-04. The model is the plain 8-bit build. The smaller build
 * with 16-bit floats (model_q8f16, 86 MB) is NOT usable: the same tokens that
 * gave 2.1 s of speech on a Mac gave 12.6 s of NaN through the app's ONNX
 * Runtime on an arm64 emulator.
 * Prior: none (new file).
 * Review: Kev + claude-opus-5-6, 2026-12-31 — a [PinnedFile] names its repository, so M1K3's ears (EarPack) are pinned the
 * same way. The voice's own files are unchanged.
 */
object KokoroVoicePack {
    const val REPO = "onnx-community/Kokoro-82M-v1.0-ONNX"
    const val REVISION = "1939ad2a8e416c0acfeecc08a694d14ef25f2231"

    data class PinnedFile(
        val remotePath: String,
        /** The name in the app's models folder. It carries the commit, so a new pin never reads an old file. */
        val localName: String,
        val bytes: Long,
        val sha256: String,
        val repo: String = REPO,
        val revision: String = REVISION,
    ) {
        val url: String get() = "https://huggingface.co/$repo/resolve/$revision/$remotePath"

        fun isWhole(bytesOnDisk: Long): Boolean = bytesOnDisk == bytes
    }

    val model =
        PinnedFile(
            remotePath = "onnx/model_quantized.onnx",
            localName = "kokoro-82m-q8-${REVISION.take(8)}.onnx",
            bytes = 92_361_116,
            sha256 = "fbae9257e1e05ffc727e951ef9b9c98418e6d79f1c9b6b13bd59f5c9028a1478",
        )

    val voice =
        PinnedFile(
            remotePath = "voices/bm_daniel.bin",
            localName = "kokoro-bm_daniel-${REVISION.take(8)}.bin",
            bytes = 522_240,
            sha256 = "6b3194bbceffb746733cbc22c8f593dd44e401a71d53895a2dca891bc595a1e8",
        )

    val files: List<PinnedFile> = listOf(model, voice)

    val totalBytes: Long get() = files.sumOf { it.bytes }

    /** "93 MB": what a person is told before they download it. */
    val sizeLabel: String get() = "${(totalBytes + 500_000) / 1_000_000} MB"

    /** How far along the whole download is, 0 to 1, when [bytesOfFile] of file number [fileIndex] have arrived. */
    fun progress(
        fileIndex: Int,
        bytesOfFile: Long,
        of: List<PinnedFile> = files,
    ): Float {
        val total = of.sumOf { it.bytes }.coerceAtLeast(1)
        val before = of.take(fileIndex).sumOf { it.bytes }
        val within = bytesOfFile.coerceIn(0, of.getOrNull(fileIndex)?.bytes ?: 0)
        return ((before + within).toDouble() / total).toFloat().coerceIn(0f, 1f)
    }
}

/** Where M1K3's own voice is on this phone. */
sealed interface VoicePackState {
    /** Not on the phone: M1K3 speaks with the phone's voice. */
    data object NotInstalled : VoicePackState

    data class Downloading(
        val fraction: Float,
    ) : VoicePackState

    data object Installed : VoicePackState

    /** The download did not finish or a file did not match; [message] is for a person. */
    data class Failed(
        val message: String,
    ) : VoicePackState
}
