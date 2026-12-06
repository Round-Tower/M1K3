package app.m1k3.ai.domain.avatar

/** One cell of a seasonal hat, on a grid as wide as the face ([PixelFace.COLS]). */
data class HatCell(
    val col: Int,
    val row: Int,
    /** The white trim (brim, bobble); otherwise the red body. */
    val trim: Boolean,
)

/**
 * The pixel face's seasonal looks. Christmas only so far, on the Mac's dates
 * (2 December to 7 January, `macos/Sources/M1K3Avatar/SeasonalLook.swift`): the
 * face wears a pixel Santa hat above its eyes.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: M1K3 Home for Christmas (Kev, 2026-12-06), and Kev's seasonal-events stance (11-23:
 * events as often as possible). The Mac's other looks are not ported. Confidence: 0.85.
 */
enum class SeasonalLook(
    val hat: Set<HatCell>,
) {
    CHRISTMAS(
        hat =
            parse(
                "..........W..",
                ".......RRR...",
                ".....RRRRR...",
                "...WWWWWWWW..",
            ),
    ),
    ;

    companion object {
        const val HAT_ROWS = 4

        /** The look for a Gregorian [month] and [day], or null on an ordinary day. */
        fun on(
            month: Int,
            day: Int,
        ): SeasonalLook? =
            when {
                month == 12 && day >= 2 -> CHRISTMAS
                month == 1 && day <= 7 -> CHRISTMAS
                else -> null
            }

    }
}

/** A hat drawn in text: R is the red body, W the white trim, anything else empty. */
private fun parse(vararg rows: String): Set<HatCell> =
    rows
        .flatMapIndexed { row, line ->
            line.mapIndexedNotNull { col, c ->
                when (c) {
                    'R' -> HatCell(col, row, trim = false)
                    'W' -> HatCell(col, row, trim = true)
                    else -> null
                }
            }
        }.toSet()
