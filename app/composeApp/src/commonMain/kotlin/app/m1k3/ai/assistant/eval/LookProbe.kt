package app.m1k3.ai.assistant.eval

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One picture or sound through Big's LiteRT file, timed and weighed: how a look on LiteRT is
 * measured on a phone. It is launched like an eval run and passes the same door
 * ([EvalAccess]): on the build a person carries, the picture and the result file must both be in
 * the app's own eval folder, and the picture must already be there.
 *
 *     --es m1k3.eval.look <picture or sound on the phone>  --es m1k3.eval.out <result file>
 *     [--es m1k3.eval.look.backend cpu|gpu]   [--es m1k3.eval.look.ask "<question>"]
 *     [--ez m1k3.eval.look.media false]   loads WITHOUT the encoders and answers the question
 *                                         as text
 *     [--ez m1k3.eval.look.show false]    loads WITH the encoders but shows no picture: the
 *                                         question is answered as text
 *
 * Three cells tell the costs apart, each read AFTER its answer (the weights are paged in as they
 * are used, so the app's weight straight after a load says little): no encoders, encoders loaded
 * but unused, and a look.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07
 * Prior: none (new file; the spike held this inline in EvalHarness, debuggable builds only).
 * Context: Kev, 2026-12-07: "let's do lookthrough on LiteRT". Whether the encoders are loaded
 * always, or only for a look, turns on what they cost on the Pixel, so the probe has to run on
 * the optimized build the Pixel carries.
 * Confidence: 0.8 for the parsing and the result's shape (tested). Run so far on an emulator's
 * optimized build only (CPU): it named the stock picture's three shapes.
 */
data class LookProbeRequest(
    val lookPath: String,
    val outPath: String,
    val gpu: Boolean,
    /** False loads without the encoders and answers [ask] as plain text. */
    val media: Boolean,
    /** False shows no picture: [ask] is answered as text, whatever was loaded. Never true without [media]. */
    val show: Boolean,
    val ask: String,
) {
    /** The files this launch names: what [EvalAccess] checks. */
    val paths: List<String> get() = listOf(lookPath, outPath)

    companion object {
        const val EXTRA_LOOK = "m1k3.eval.look"
        const val EXTRA_BACKEND = "m1k3.eval.look.backend"
        const val EXTRA_ASK = "m1k3.eval.look.ask"
        const val EXTRA_MEDIA = "m1k3.eval.look.media"
        const val EXTRA_SHOW = "m1k3.eval.look.show"

        const val DEFAULT_ASK = "What is in this picture? Two short sentences."

        /** A question from the launch is cut to this: it goes into a prompt. */
        const val MAX_ASK_CHARS = 400

        /** A picture or a clip is read whole into memory; anything larger than this is not one. */
        const val MAX_MEDIA_BYTES = 25L * 1024 * 1024

        fun fitsInMemory(bytes: Long): Boolean = bytes in 1..MAX_MEDIA_BYTES

        /** Null when the launch names no picture or nowhere to write: it is not a probe. */
        fun fromExtras(
            look: String?,
            out: String?,
            backend: String?,
            ask: String?,
            media: Boolean?,
            show: Boolean? = null,
        ): LookProbeRequest? {
            if (look.isNullOrBlank() || out.isNullOrBlank()) return null
            val withEncoders = media ?: true
            return LookProbeRequest(
                lookPath = look,
                outPath = out,
                gpu = backend?.lowercase() == "gpu",
                media = withEncoders,
                show = withEncoders && (show ?: true),
                ask = (ask?.takeIf { it.isNotBlank() } ?: DEFAULT_ASK).take(MAX_ASK_CHARS),
            )
        }
    }
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class LookProbeResult(
    val media: Boolean,
    val backend: String,
    /** Whether the picture was shown (false: the question was answered as text). */
    val show: Boolean = media,
    val loadMs: Long? = null,
    val firstMs: Long? = null,
    val totalMs: Long? = null,
    /** The app's memory once the model is loaded, and again after the answer. */
    val pssLoadedKb: Long? = null,
    val pssAfterKb: Long? = null,
    /** What the runtime measured, in its own words. */
    val bench: String? = null,
    val said: String? = null,
    val error: String? = null,
    @EncodeDefault val probe: String = "look",
) {
    /** One line of JSON, for the result file. */
    fun toJson(): String = lookProbeJson.encodeToString(serializer(), this)

    /** For the log: the numbers, and never what was said about the picture. */
    fun logLine(): String =
        "look probe: media=$media show=$show backend=$backend loadMs=$loadMs firstMs=$firstMs totalMs=$totalMs " +
            "pssLoadedKb=$pssLoadedKb pssAfterKb=$pssAfterKb error=${error != null}"

    companion object {
        fun failed(
            media: Boolean,
            backend: String,
            error: Throwable,
            show: Boolean = media,
        ): LookProbeResult =
            LookProbeResult(
                media = media,
                backend = backend,
                show = show,
                error = "${error::class.simpleName}: ${error.message.orEmpty().replace('\n', ' ').take(400)}",
            )
    }
}

private val lookProbeJson = Json { encodeDefaults = true }
