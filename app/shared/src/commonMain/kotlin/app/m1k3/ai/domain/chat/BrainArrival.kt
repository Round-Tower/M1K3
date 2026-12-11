package app.m1k3.ai.domain.chat

/**
 * The brain-download moment under the face: a pixel-block bar and ONE line of
 * narration at a time, typed on in the pixel font. This is the pure part:
 * which phase a load is in, what M1K3 says in it, and how many blocks are lit.
 *
 * A port of the iPhone app's `BrainArrival`
 * (macos/Sources/M1K3Chat/BrainArrival.swift): same lines, same block count,
 * same timings, so the download reads the same on both phones. Every line is
 * true and app-written (the pixel font's house rule, [BrainWordmark.suitsPixelFace]).
 * The strings are English only here; the Android app has no translations yet.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.8 (pure and tested;
 * the feel is a hand check). Prior: none (new file).
 * Review: Kev + claude-fable-5.2, 2026-12-05 — ARRIVAL_HOLD_MS is gone: first run no longer
 * opens the chat by itself after a hold, it waits for "Say hello", and nothing else used it.
 * Review: Kev + claude-fable-5.2, 2026-12-11 — [sizeLabel] says "about", not "~" (the house word
 * for a measured number), now that what it is handed is the file's real size and not a floor.
 */
object BrainArrival {
    sealed interface Phase {
        /** Bytes are coming: the bar has a number. */
        data class Fetching(
            val fraction: Double,
        ) : Phase

        /** The bytes are in (or were on disk) and the brain is loading into memory: no honest number. */
        data object Waking : Phase

        /** The brain just became ready: a short beat before the row goes. */
        data object Arrived : Phase
    }

    /** Blocks in the bar. Twenty is 5% a block. */
    const val BLOCK_COUNT = 20

    /** How long one narration line stands before the next types on. */
    const val LINE_PERIOD_MS = 5_000L

    /** One letter of a narration line typing on. */
    const val TYPING_STEP_MS = 45L

    /**
     * The phase a load is in, or null when there is nothing to show.
     * [downloadFraction] is null when no download is running.
     */
    fun phase(
        downloadFraction: Double?,
        isLoading: Boolean,
    ): Phase? =
        when {
            downloadFraction != null && downloadFraction < 1.0 -> Phase.Fetching(downloadFraction)
            downloadFraction != null || isLoading -> Phase.Waking
            else -> null
        }

    /**
     * What M1K3 says in a phase, in order. Fetching rotates through these;
     * waking and arrival are one line each. [name] is the brain's short name.
     */
    fun lines(
        phase: Phase,
        name: String,
        sees: Boolean,
    ): List<String> =
        when (phase) {
            is Phase.Fetching -> {
                buildList {
                    add("Fetching $name")
                    add("Works offline once it lands")
                    if (sees) add("$name can see photos too")
                    add("It stays on this device")
                }
            }

            Phase.Waking -> {
                listOf("Waking $name")
            }

            Phase.Arrived -> {
                listOf("$name is ready")
            }
        }

    /**
     * Lit blocks for a fraction: one as soon as bytes move (a started download
     * never shows an empty bar), all of them only at 1.
     */
    fun litBlocks(fraction: Double): Int {
        if (fraction <= 0.0) return 0
        if (fraction >= 1.0) return BLOCK_COUNT
        return (fraction * BLOCK_COUNT).toInt().coerceIn(1, BLOCK_COUNT - 1)
    }

    /** A download's size as a person would say it: "about 533 MB", "about 2.6 GB". Megabytes in, decimal units out. */
    fun sizeLabel(megabytes: Int): String {
        if (megabytes < 1000) return "about $megabytes MB"
        val tenths = (megabytes + 50) / 100
        return if (tenths % 10 == 0) "about ${tenths / 10} GB" else "about ${tenths / 10}.${tenths % 10} GB"
    }

    /** The bar's number: a started download under half a percent reads "<1%". */
    fun percentLabel(fraction: Double): String {
        if (fraction <= 0.0) return "0%"
        if (fraction >= 1.0) return "100%"
        val percent = (fraction * 100).toInt()
        return if (percent < 1) "<1%" else "$percent%"
    }
}

/**
 * The small pixel tag beside the M1K3 wordmark on an empty chat: MINI M1K3,
 * LIL M1K3, BIG M1K3. It says which brain is in and types on when it changes.
 * A port of the iPhone app's `BrainWordmark` (macos/Sources/M1K3Chat/BrainWordmark.swift).
 */
object BrainWordmark {
    /** The tag for the brain that answers, or null when it is not on this device. */
    fun tag(
        shortName: String,
        elsewhere: Boolean,
    ): String? = if (elsewhere) null else shortName.uppercase()

    /**
     * Whether a working line ("Thinking…") may wear the pixel font. The rule is
     * short app-written strings only: some labels quote the user's search or
     * name a site, and those keep the system font.
     */
    fun suitsPixelFace(label: String): Boolean {
        if (label.isEmpty() || label.length > 28) return false
        return label.none { it in "“”\"'‘’." }
    }

    /** The tag as typed so far: [step] letters of it. */
    fun typed(
        tag: String,
        step: Int,
    ): String = tag.take(step.coerceAtLeast(0))
}
