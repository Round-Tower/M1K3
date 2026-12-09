package app.m1k3.ai.domain.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/*
 * Looking and listening: one image or audio clip, one question, one answer, on the phone.
 * A brain sees and hears through a second file, its projector (llama.cpp calls it "mmproj").
 * Only Big (Gemma 4 E2B) has one; it is a separate download of about 1 GB, asked for the first
 * time someone presses Look or Listen, never fetched unasked.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "using Gemma's audio, and visual capabilities for visual
 * understanding". Found the same day: no Android brain could see or hear; the bridge was
 * text-only. A turn with media stands alone (no history, no tools): my choice, to keep the first
 * cut simple and the picture out of the chat's cache.
 * Confidence: 0.6 (the reading is tested; what Gemma makes of a photo on a phone is a device check).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — the pre-push security read: the projector came from
 * the repository's moving `main` and was checked by size alone. It is now one fixed commit and a
 * SHA-256 the download must meet. Confidence 0.85: both values read live today, and the hash
 * matches the file the Mac harness has been running.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — the LiteRT gap audit: the gate read the brain's
 * tier only, so with Big answering through LiteRT (text only there, ADR 0008) the panel offered a
 * look, or a 986 MB download, and the send then failed. `LookGate.TextOnlyEngine` says so first.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 (evening) — `LookGates.of` takes `liteRtSees`: a
 * LiteRT engine loaded with its own encoders is Ready, with no projector to fetch (Kev: "let's
 * do lookthrough on LiteRT"). llama.cpp's gate is unchanged. Confidence 0.8 for the rule.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-09 — `Wav` gains [Wav.header] (the header alone, which
 * a file being recorded starts with) and [Wav.samples] (a file back to its samples, read to the
 * end whatever length the header claims), for the recorder. `pcm16` writes the same bytes as
 * before, through `header`. Confidence 0.85: tested both ways round.
 */

enum class MediaKind { IMAGE, AUDIO }

/** What came back from a look or a listen. */
sealed interface MediaAnswer {
    data class Said(
        val text: String,
        val kind: MediaKind,
    ) : MediaAnswer

    data class Failed(
        val reason: String,
    ) : MediaAnswer
}

/** Reads the native call's JSON: {"content","kind"} or {"error"}. Never throws. */
object MediaAnswers {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(raw: String): MediaAnswer {
        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return MediaAnswer.Failed("unreadable answer")
        obj["error"]?.let { return MediaAnswer.Failed(runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() ?: "unknown error") }
        val text = runCatching { obj["content"]?.jsonPrimitive?.contentOrNull }.getOrNull()?.trim().orEmpty()
        val kind =
            when (runCatching { obj["kind"]?.jsonPrimitive?.contentOrNull }.getOrNull()) {
                "image" -> MediaKind.IMAGE
                "audio" -> MediaKind.AUDIO
                else -> return MediaAnswer.Failed("unknown kind of media")
            }
        return if (text.isEmpty()) MediaAnswer.Failed("nothing was said") else MediaAnswer.Said(text, kind)
    }
}

/** A brain's projector file: where it comes from, what it is kept as, and what it gives. */
data class Projector(
    /** The download's id (one download of it at a time). */
    val id: String,
    /** The brain's own repository on Hugging Face. */
    val repo: String,
    /** Its name in that repository (every repo calls it the same thing). */
    val remoteName: String,
    /** The repository commit the file is taken from: a fixed one, never a branch that can move. */
    val revision: String,
    /** The SHA-256 the downloaded file must have before it is kept. */
    val sha256: String,
    /** Its name on the phone, beside the brain's file. */
    val filename: String,
    /** Smaller than this on disk, the download did not finish. */
    val minFileSizeMb: Int,
    val sees: Boolean,
    val hears: Boolean,
) {
    val url: String get() = "https://huggingface.co/$repo/resolve/$revision/$remoteName"
}

object Projectors {
    /** The projector for [model], or null: that brain reads text only. */
    fun of(model: LlmModel): Projector? =
        when (model) {
            LlmModel.Gemma4_E2B ->
                Projector(
                    id = "gemma-4-e2b-projector",
                    repo = "unsloth/gemma-4-E2B-it-GGUF",
                    remoteName = "mmproj-F16.gguf",
                    // Read on 2026-12-06: the repo's head commit, and the file's hash as Hugging Face
                    // reports it (x-linked-etag), which is also the hash of the copy the Mac harness ran.
                    revision = "0314792d7f1f7e229411f620751375812bb9faf2",
                    sha256 = "140be8d7849741f88c50757d529b84373ee8e27052cc2236855b537f4a8215fa",
                    filename = "gemma-4-E2B-it-mmproj-F16.gguf",
                    // In MiB, as the download manager counts: the file is 985,654,080 bytes (939.99).
                    minFileSizeMb = 900,
                    sees = true,
                    hears = true,
                )

            else -> null
        }
}

/** The questions asked when the person adds none. */
object MediaPrompts {
    const val LOOK = "Describe what is in this picture in two or three sentences. If there is text, read it out."
    /**
     * Asked to "describe what you hear", Gemma 4 E2B twice in three runs answered that a spoken
     * clip was "not an audio recording"; asked to write down what is said, it transcribed the
     * same clip three times in three (one 17 s clip, on a Mac, 2026-12-06: a small sample).
     */
    const val LISTEN = "Listen to this recording. If someone is speaking, write down what they say. Then say in one sentence what else you can hear."

    /** A description, not an essay: two or three sentences fit well inside this. */
    const val MAX_TOKENS = 320

    /** What the model is asked: the person's own question, or the plain one for that kind. */
    fun ask(
        kind: MediaKind,
        question: String,
    ): String = question.trim().ifEmpty { if (kind == MediaKind.IMAGE) LOOK else LISTEN }

    /** The person's side of the turn as the chat shows and saves it: the picture itself is never kept. */
    fun shown(
        kind: MediaKind,
        question: String,
    ): String =
        when (kind) {
            MediaKind.IMAGE -> PICTURE_MARK + question.trim().ifEmpty { "What is this?" }
            MediaKind.AUDIO -> SOUND_MARK + question.trim().ifEmpty { "What do you hear?" }
        }

    private const val PICTURE_MARK = "[picture] "
    private const val SOUND_MARK = "[sound] "

    /**
     * Whether [text] is the line a look or a listen left in the chat ([shown]). Its words are about
     * something only M1K3 was shown, so they are never borrowed as a web search on their own.
     */
    fun isShown(text: String): Boolean = text.startsWith(PICTURE_MARK) || text.startsWith(SOUND_MARK)
}

/**
 * The part of the native bridge that takes media. Separate from [MaInferenceBackend] so a
 * backend without the multimodal library (the test fake, a future iOS bind) need not pretend.
 */
interface MaMediaBackend {
    /**
     * Answers [prompt] about [media] (a whole JPEG, PNG, WAV, MP3 or FLAC file) with the model on
     * [handle] and the projector at [projectorPath]. Returns the JSON [MediaAnswers.parse] reads.
     */
    fun describeMedia(
        handle: Long,
        projectorPath: String,
        media: ByteArray,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        onToken: ((String) -> Unit)?,
    ): String
}

/** What stands between the person and a look: the brain, then the download; or nothing. */
sealed interface LookGate {
    /** The brain in use reads text only. */
    data object NeedsBig : LookGate

    /** Big is here; its projector is not. [megabytes] is the size to say before fetching. */
    data class NeedsDownload(
        val megabytes: Int,
    ) : LookGate

    data class Downloading(
        val percent: Int,
    ) : LookGate

    data object Ready : LookGate

    /** Big is here, but the engine answering for it ([engine], a label) reads text only for now. */
    data class TextOnlyEngine(
        val engine: String,
    ) : LookGate
}

object LookGates {
    /** The size the projector's repository lists for it (2026-12-06). */
    private const val BIG_PROJECTOR_MB = 986

    fun of(
        model: LlmModel,
        projectorOnPhone: Boolean,
        downloadPercent: Int?,
        bigEngine: BigEngineChoice = BigEngineChoice.LLAMA_CPP,
        /** LiteRT was loaded with its own picture and sound encoders: there is no projector to fetch. */
        liteRtSees: Boolean = false,
    ): LookGate =
        when {
            Projectors.of(model) == null -> LookGate.NeedsBig
            bigEngine != BigEngineChoice.LLAMA_CPP && liteRtSees -> LookGate.Ready
            // Before the download: a file fetched for an engine that cannot use it is 986 MB wasted.
            bigEngine != BigEngineChoice.LLAMA_CPP -> LookGate.TextOnlyEngine(bigEngine.label)
            projectorOnPhone -> LookGate.Ready
            downloadPercent != null -> LookGate.Downloading(downloadPercent)
            else -> LookGate.NeedsDownload(BIG_PROJECTOR_MB)
        }
}

/** Shrinks a photo before the brain sees it: a 12 MP frame is far more than the projector reads. */
object PictureFit {
    /** The longest side handed to the brain. */
    const val LONG_SIDE = 1280

    /** The power of two to decode at, leaving the long side no shorter than [longSide]. */
    fun sampleSize(
        width: Int,
        height: Int,
        longSide: Int = LONG_SIDE,
    ): Int {
        var sample = 1
        while (maxOf(width, height) / (sample * 2) >= longSide) sample *= 2
        return sample
    }

    /** The size to scale to: the long side at most [longSide], the shape kept, never enlarged. */
    fun target(
        width: Int,
        height: Int,
        longSide: Int = LONG_SIDE,
    ): Pair<Int, Int> {
        val long = maxOf(width, height)
        if (long <= 0) return 1 to 1
        if (long <= longSide) return width.coerceAtLeast(1) to height.coerceAtLeast(1)
        val scale = longSide.toDouble() / long
        return kotlin.math.round(width * scale).toInt().coerceAtLeast(1) to kotlin.math.round(height * scale).toInt().coerceAtLeast(1)
    }
}

/** Whether a recording holds anything worth asking the brain about. */
object Loudness {
    /** Root-mean-square level under which a recording counts as silence (of 32,767). My pick; unmeasured on a real microphone. */
    private const val QUIET_RMS = 40.0

    /** A single loud moment (a clap, a door) counts as something, whatever the average. */
    private const val LOUD_PEAK = 2_000

    fun tooQuiet(samples: ShortArray): Boolean {
        if (samples.isEmpty()) return true
        var sum = 0.0
        var peak = 0
        for (sample in samples) {
            val value = sample.toInt()
            sum += value.toDouble() * value
            peak = maxOf(peak, kotlin.math.abs(value))
        }
        return peak < LOUD_PEAK && kotlin.math.sqrt(sum / samples.size) < QUIET_RMS
    }

    /** The quietest level the listening bar shows, in decibels below full scale. */
    private const val FLOOR_DB = -60.0

    /**
     * How loud [count] samples from [from] are, for the bar shown while M1K3 listens: 0 in
     * silence, 1 at full scale, even steps per decibel between (speech sits around two thirds).
     */
    fun level(
        samples: ShortArray,
        from: Int = 0,
        count: Int = samples.size - from,
    ): Float {
        if (count <= 0 || from < 0 || from + count > samples.size) return 0f
        var sum = 0.0
        for (i in from until from + count) {
            val value = samples[i].toDouble()
            sum += value * value
        }
        val rms = kotlin.math.sqrt(sum / count)
        if (rms < QUIET_RMS) return 0f
        val db = 20.0 * kotlin.math.log10(rms / 32_768.0)
        return ((db - FLOOR_DB) / -FLOOR_DB).coerceIn(0.0, 1.0).toFloat()
    }
}

/**
 * Recorded samples as a WAV file: mono, 16-bit, the form the brain's audio reader takes. Also the
 * header alone ([header], what a file being written starts with) and the way back ([samples]).
 */
object Wav {
    /** The bytes before the sound begins. */
    const val HEADER_BYTES = 44

    fun pcm16(
        samples: ShortArray,
        sampleRate: Int,
    ): ByteArray {
        val out = header(samples.size * 2, sampleRate).copyOf(HEADER_BYTES + samples.size * 2)
        samples.forEachIndexed { i, sample ->
            out[HEADER_BYTES + i * 2] = sample.toInt().toByte()
            out[HEADER_BYTES + i * 2 + 1] = (sample.toInt() shr 8).toByte()
        }
        return out
    }

    /** The header of a file holding [dataBytes] of sound. */
    fun header(
        dataBytes: Int,
        sampleRate: Int,
    ): ByteArray {
        val out = ByteArray(HEADER_BYTES)

        fun text(
            at: Int,
            value: String,
        ) = value.forEachIndexed { i, c -> out[at + i] = c.code.toByte() }

        fun le32(
            at: Int,
            value: Int,
        ) {
            for (i in 0..3) out[at + i] = (value shr (8 * i)).toByte()
        }

        fun le16(
            at: Int,
            value: Int,
        ) {
            out[at] = value.toByte()
            out[at + 1] = (value shr 8).toByte()
        }

        text(0, "RIFF")
        le32(4, 36 + dataBytes)
        text(8, "WAVEfmt ")
        le32(16, 16) // the format block's size
        le16(20, 1) // PCM
        le16(22, 1) // mono
        le32(24, sampleRate)
        le32(28, sampleRate * 2) // bytes a second
        le16(32, 2) // bytes a sample frame
        le16(34, 16) // bits a sample
        text(36, "data")
        le32(40, dataBytes)
        return out
    }

    /**
     * The samples in a file [pcm16] or the recorder wrote; null for anything else. The sound is
     * read to the end of the file whatever length its header claims: a recording cut off before
     * its header was finished is still whole up to its last sample.
     */
    fun samples(wav: ByteArray): ShortArray? {
        if (wav.size < HEADER_BYTES) return null
        if (wav.decodeToString(0, 4) != "RIFF" || wav.decodeToString(8, 16) != "WAVEfmt " || wav.decodeToString(36, 40) != "data") return null
        val mono16 = wav[20].toInt() == 1 && wav[22].toInt() == 1 && wav[34].toInt() == 16
        if (!mono16) return null
        return ShortArray((wav.size - HEADER_BYTES) / 2) { i ->
            val at = HEADER_BYTES + i * 2
            ((wav[at].toInt() and 0xFF) or (wav[at + 1].toInt() shl 8)).toShort()
        }
    }
}
