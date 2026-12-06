package app.m1k3.ai.domain.home

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sqrt

/** A place Kev has named. [lat] and [lon] are approximate (the first reading it was named at). */
data class Place(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
)

/**
 * Where the phone is, coarsely. A reading within [NEAR_METRES] of a named place is that
 * place; any other reading is a cell about two kilometres across, which is what Android's
 * approximate location resolves to anyway.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "combine location and sense hear and could form location based
 * intellegence". Read as "sense here". Approximate location only; nothing leaves the phone.
 * Confidence: 0.6 (cell size and the "near" distance are first guesses for a Pixel to test).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — the pre-push review: launches are counted under a
 * place only once Kev has named it (Habits.placeFor); an unnamed square's id gives its position
 * away, and the screens say only names are kept. Confidence 0.75 for that rule.
 */
object Places {
    /** Degrees of latitude per cell: about 2.2 km. */
    const val CELL_DEGREES = 0.02

    /** A reading this close to a named place is that place. */
    const val NEAR_METRES = 2_500.0

    private const val METRES_PER_DEGREE = 111_320.0

    fun cell(
        lat: Double,
        lon: Double,
    ): String = "cell:${floor(lat / CELL_DEGREES).toLong()}:${floor(lon / CELL_DEGREES).toLong()}"

    /** The id of the named place this reading is at, or its own cell. */
    fun resolve(
        lat: Double,
        lon: Double,
        named: List<Place>,
    ): String =
        named
            .map { it to metres(lat, lon, it.lat, it.lon) }
            .filter { it.second <= NEAR_METRES }
            .minByOrNull { it.second }
            ?.first
            ?.id ?: cell(lat, lon)

    /** Close enough over a few kilometres: a flat map scaled by the latitude. */
    private fun metres(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double,
    ): Double {
        val dLat = (lat2 - lat1) * METRES_PER_DEGREE
        val dLon = (lon2 - lon1) * METRES_PER_DEGREE * cos((lat1 + lat2) / 2 * PI / 180)
        return sqrt(dLat * dLat + dLon * dLon)
    }
}

/** The part of the day, for habits that differ by it. */
enum class DayBand {
    MORNING,
    AFTERNOON,
    EVENING,
    NIGHT,
    ;

    companion object {
        fun of(hourOfDay: Int): DayBand =
            when (hourOfDay) {
                in 5..11 -> MORNING
                in 12..16 -> AFTERNOON
                in 17..21 -> EVENING
                else -> NIGHT
            }
    }
}

/**
 * The apps usually opened from home at this place, weighted to this time of day. Counts only:
 * what was opened where, kept in the home's own prefs.
 */
object Habits {
    const val MAX = 4

    /** Where launches are counted when the phone is nowhere Kev has named. */
    const val ANYWHERE = "anywhere"

    /**
     * The place a launch is counted under: a place Kev [name]d, else [ANYWHERE]. An unnamed
     * spot's id is its map square, so counting under it would keep a trail of where the phone
     * had been (pre-push review, 2026-12-06).
     */
    fun placeFor(
        id: String?,
        name: String?,
    ): String = if (id != null && name != null) id else ANYWHERE

    /** Opened here at least this often before it is "usual". */
    const val MIN_HERE = 3

    fun usual(
        hereNow: Map<String, Long>,
        here: Map<String, Long>,
        exclude: Set<String> = emptySet(),
        max: Int = MAX,
    ): List<String> =
        here
            .filter { it.value >= MIN_HERE && it.key !in exclude }
            .map { (app, count) -> app to count + 2 * (hereNow[app] ?: 0L) }
            .sortedWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first })
            .take(max)
            .map { it.first }
}

/** What M1K3 Home draws behind everything. */
enum class HomeBackdrop(
    val key: String,
    val title: String,
    val detail: String,
) {
    LIFE("life", "Life", "Conway's Game of Life, started from M1K3's face. Touch it to feed it."),
    WALLPAPER("wallpaper", "Your wallpaper", "Whatever the phone's wallpaper is, live ones included."),
    PLAIN("plain", "Plain black", "Nothing at all."),
    ;

    companion object {
        const val PREF_KEY = "backdrop"

        fun fromKey(key: String?): HomeBackdrop = entries.firstOrNull { it.key == key } ?: LIFE
    }
}

/** Where a dragged panel goes when the finger lifts. [velocity] is in px/s, down is positive. */
object DrawerSettle {
    const val FLICK = 700f
    const val HALFWAY = 0.45f

    fun opens(
        progress: Float,
        velocity: Float,
    ): Boolean =
        when {
            velocity <= -FLICK -> true
            velocity >= FLICK -> false
            else -> progress >= HALFWAY
        }
}
