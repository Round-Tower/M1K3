package app.m1k3.ai.domain.recorder

/**
 * Cuts a recording into the pieces the brain transcribes one at a time. Each cut is moved to the
 * quietest moment in the last few seconds of its window, so a word is not split across two
 * pieces where a pause was on offer.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file).
 * Context: Kev, 2026-12-09: "would love a recorder with a beautiful visualizer, transcription, and
 * everything pushed into memory".
 * Confidence: 0.6. The sums are tested. The window is a choice, not a measured best: Big's LiteRT
 * file transcribed a 59 s synthetic clip in one call on an emulator and got the last two of its
 * thirty items wrong, and thirty seconds is the clip length its audio encoder is described as
 * built for. Nobody has compared window lengths on real speech.
 */
object RecordingSegments {
    /** The longest piece sent to the brain, before any stretch. */
    const val WINDOW_SECONDS = 30

    /** How far back from the end of a window a pause is looked for. */
    const val SEARCH_SECONDS = 3

    /** A remainder this short rides with the piece before it: a scrap of a second transcribes badly alone. */
    const val STRETCH_SECONDS = 2

    /** The length of the moments whose loudness is compared. */
    const val FRAME_MS = 100

    /** Samples [from] up to, not including, [until]. */
    data class Span(
        val from: Int,
        val until: Int,
    ) {
        val size: Int get() = until - from
    }

    fun cut(
        samples: ShortArray,
        sampleRate: Int,
    ): List<Span> {
        if (samples.isEmpty() || sampleRate <= 0) return emptyList()
        val window = WINDOW_SECONDS * sampleRate
        val stretch = STRETCH_SECONDS * sampleRate
        val search = SEARCH_SECONDS * sampleRate
        val frame = (sampleRate.toLong() * FRAME_MS / 1000).toInt().coerceAtLeast(1)
        val spans = mutableListOf<Span>()
        var from = 0
        while (samples.size - from > window + stretch) {
            val cut = quietest(samples, from + window - search, from + window, frame)
            spans += Span(from, cut)
            from = cut
        }
        spans += Span(from, samples.size)
        return spans
    }

    /** The middle of the quietest frame between [from] and [until]; the latest one when several are as quiet. */
    private fun quietest(
        samples: ShortArray,
        from: Int,
        until: Int,
        frame: Int,
    ): Int {
        var best = until
        var bestEnergy = Long.MAX_VALUE
        var at = from
        while (at + frame <= until) {
            var energy = 0L
            for (i in at until at + frame) energy += kotlin.math.abs(samples[i].toInt())
            if (energy <= bestEnergy) {
                bestEnergy = energy
                best = at + frame / 2
            }
            at += frame
        }
        return best
    }
}
