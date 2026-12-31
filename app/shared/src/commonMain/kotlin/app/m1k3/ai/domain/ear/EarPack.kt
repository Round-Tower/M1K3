package app.m1k3.ai.domain.ear

import app.m1k3.ai.domain.tts.KokoroVoicePack.PinnedFile

/**
 * M1K3's ears on Android: tinyasr's recogniser for English, Spanish, Italian and Portuguese, and the small file that
 * tells speech from quiet. Fetched once from Hugging Face when the person asks, each pinned to one commit with its
 * size and SHA-256, as M1K3's voice is. They stay gzipped on the phone, as they are served (ADR 0016).
 *
 * Signed: Kev + claude-opus-5-6, 2026-12-31
 * Prior: none (new file).
 * Context: Kev: "I'd love to get TinyASR running on device for our recording feature, and for speech rec".
 * The en-ru-uk pack heard three Irish speakers a little better (14.7% of words wrong against 15.9%, 450 clips); this one was
 * chosen for its languages: docs/evals/2026-12-31-ears.
 * Confidence: 0.8. Only its English has been measured here.
 */
object EarPack {
    const val REPO = "TelegramMessenger/TinyASR"
    const val REVISION = "0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239"

    val recogniser =
        PinnedFile(
            remotePath = "models/en-es-it-pt.tzf.gz",
            localName = "tinyasr-en-es-it-pt-${REVISION.take(8)}.tzf.gz",
            bytes = 32_201_841,
            sha256 = "7f2dcfcf16abd076769291aff538afa48ae08697c1ec69b90c7b9896f28b2e20",
            repo = REPO,
            revision = REVISION,
        )

    val speechOrQuiet =
        PinnedFile(
            remotePath = "models/silero_vad.onnx.gz",
            localName = "tinyasr-silero-vad-${REVISION.take(8)}.onnx.gz",
            bytes = 1_936_861,
            sha256 = "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13",
            repo = REPO,
            revision = REVISION,
        )

    val files: List<PinnedFile> = listOf(recogniser, speechOrQuiet)

    /** "34 MB": what a person is told before they download it. */
    val sizeLabel: String get() = "${(files.sumOf { it.bytes } + 500_000) / 1_000_000} MB"

    private val languages = setOf("en", "es", "it", "pt")

    /**
     * The language to listen in, from the phone's own list ([tags], first choice first), or null when the first is one
     * these ears do not know. tinyasr never guesses: given the wrong one it writes down nonsense.
     */
    fun languageFor(tags: List<String>): String? = tags.firstOrNull()?.split('-', '_')?.first()?.lowercase()?.takeIf { it in languages }
}
