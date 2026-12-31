package app.m1k3.ai.assistant.ear

/** What the ears ask of tinyasr (tools/ear/m1k3_ear.c). Handles are native pointers; every call comes from one thread ([Ear]). */
interface EarNative {
    /** Loads the two files (not gzipped) and pins the calling thread to the fastest cores. Throws when they will not load. */
    fun open(
        recogniser: String,
        speechOrQuiet: String,
    ): Long

    fun close(models: Long)

    /** A whole piece of 16 kHz sound, as UTF-8 JSON (EarTranscript.whole). */
    fun whole(
        models: Long,
        language: String,
        samples: ShortArray,
    ): ByteArray

    fun begin(
        models: Long,
        language: String,
    ): Long

    /** The next [count] samples of a live listen; its events as UTF-8 JSON (EarTranscript.hear), or null for none. */
    fun push(
        session: Long,
        samples: ShortArray,
        count: Int,
    ): ByteArray?

    fun finish(session: Long): ByteArray?

    fun end(session: Long)
}

/**
 * The library itself, built by tools/ear/build.sh. R8 keeps its name through the rule for native methods.
 *
 * Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.8.
 */
object EarBridge : EarNative {
    init {
        System.loadLibrary("m1k3ear")
    }

    external override fun open(
        recogniser: String,
        speechOrQuiet: String,
    ): Long

    external override fun close(models: Long)

    external override fun whole(
        models: Long,
        language: String,
        samples: ShortArray,
    ): ByteArray

    external override fun begin(
        models: Long,
        language: String,
    ): Long

    external override fun push(
        session: Long,
        samples: ShortArray,
        count: Int,
    ): ByteArray?

    external override fun finish(session: Long): ByteArray?

    external override fun end(session: Long)
}
