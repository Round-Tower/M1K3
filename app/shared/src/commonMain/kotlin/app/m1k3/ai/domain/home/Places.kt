package app.m1k3.ai.domain.home

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * A place Kev has named, where it was named ([lat], [lon]). [pinnedWithin] is how sure that
 * reading was, in metres, when it was a precise one; null for a place named from an approximate
 * reading, whose saved position is itself a kilometre or two out.
 */
data class Place(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val pinnedWithin: Double? = null,
    /** The street this place is on, when Kev asked for it to be looked up ([PlaceAddress]). Only a pinned place has one. */
    val address: String? = null,
)

/**
 * A street address for a pinned place, looked up once, when Kev taps for it.
 *
 * Everything else the home senses stays on the phone. This does not: the phone's address service
 * (Google's, on a phone with Google Play) is sent the place's position and answers with a
 * street. So it is never done unasked. It is offered on the place's own sheet, the offer says
 * what leaves and to whom ([COST]), and it happens on a tap, once per place: the answer is kept
 * with the place and not asked for again (a lookup that fails can be tapped again). What is
 * kept is the street and the town, not the house number ([line]), and it can be forgotten from
 * the same sheet. The lookup and its saving outlive the screen (StreetLookups): a turn of the
 * phone mid-lookup must not throw the answer away and offer to send the position a second time.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07
 * Prior: none (new in this file).
 * Context: Kev, 2026-12-07: "Yes on using precise location, we could geo-location and resolve
 * the address at street level to give contest to M1K3 also" (context). I had said it would send
 * coordinates to Google and waited for his yes; he gave it ("Let's do all 3 pal").
 * Confidence: 0.7. The rules are tested; the lookup was run on the emulator, not on his phone.
 * The tap, the once, and leaving the house number out are my design.
 */
object PlaceAddress {
    const val ASK = "Look up the street"
    const val COST =
        "Tapping this sends this spot's position to your phone's address service (Google's, on most phones), " +
            "to get the street it is on. Once it answers, the street is kept with the place and it is not asked again. " +
            "M1K3 is told the street when you ask it something here."
    const val LOOKING = "Looking up the street…"
    const val FAILED = "No street came back. That needs a connection and the phone's address service; you can try again."
    const val FORGET = "Forget the street"

    /** Longest an address may run: a street and a town. */
    const val MAX_CHARS = 80

    /** Whether to offer the lookup: a pinned place with no street yet. A rough place's saved spot is a kilometre or two out. */
    fun offered(place: Place?): Boolean = place != null && Places.isPrecise(place.pinnedWithin) && place.address == null

    /**
     * The address to keep, from what the service sent back: the street (or, with none, the area)
     * and the town. Null when there is neither a street nor an area: a town alone is not an
     * address, and the lookup found no street. One clean line: it is saved, and told to the brain.
     *
     * No house number. The service's own number field is never read, and a number at either end
     * of the street ("12 Main Street", "Hauptstraße 12") is taken off, because some phones and
     * some countries put it there; a numbered road ("Route 66", "N 11") keeps its number. A
     * location code ("9C5M8QXR+2V", a 14 metre square) or "Unnamed Road" is not a street or an
     * area. This is as far as it can promise: an area's name can still be a building's.
     */
    fun line(
        street: String?,
        area: String?,
        town: String?,
    ): String? {
        val where = clean(street)?.let(::withoutNumber) ?: clean(area)?.takeUnless(::notAName) ?: return null
        val parts = listOfNotNull(where, clean(town)).distinct()
        val joined = parts.joinToString(", ")
        return if (joined.length <= MAX_CHARS) joined else joined.take(MAX_CHARS).trimEnd(',', ' ')
    }

    private fun clean(part: String?): String? = part?.let { TurnFacts.clean(it).replace("\t", " ").trim() }?.ifEmpty { null }

    // A house number as its own word: "12", "12A", "12-14".
    private val houseNumber = Regex("""\d{1,5}[A-Za-z]?(?:-\d{1,5}[A-Za-z]?)?""")

    // A location code has a plus sign in a run of letters and digits ("9C5M8QXR+2V").
    private val locationCode = Regex("""[A-Z0-9]{2,8}\+[A-Z0-9]{2,3}""")

    // Roads whose number is their name: "Route 66", "Highway 1", "N 11", "US 101", "County Road 12".
    private val numberedRoad =
        Regex(
            """^(?:[A-Za-z]{1,2}|route|highway|hwy|interstate|motorway|autoroute|autobahn|ruta|carretera|strada|(?:county|state|national|regional)\s+(?:road|route|highway))\s+\d""",
            RegexOption.IGNORE_CASE,
        )

    /** Whether [part] names no street or area at all: a location code, or the service's word for a road with no name. */
    private fun notAName(part: String): Boolean = locationCode.containsMatchIn(part) || part.equals("Unnamed Road", ignoreCase = true)

    /** [street] with a house number at either end taken off; null when what is left is no street. */
    private fun withoutNumber(street: String): String? {
        if (notAName(street)) return null
        var words = street.split(' ').filter { it.isNotEmpty() }
        if (words.size > 1 && houseNumber.matches(words.first().trimEnd(','))) words = words.drop(1)
        // At the end too ("Hauptstraße 12"), unless the number is the road's own name ("Route 66").
        if (words.size > 1 && houseNumber.matches(words.last()) && !numberedRoad.containsMatchIn(words.joinToString(" "))) words = words.dropLast(1)
        return words.joinToString(" ").trimEnd(',').ifEmpty { null }
    }

    /** The sheet's line for a place that has one. */
    fun shown(address: String): String = "On $address."
}

/** What the place sheet offers when the reading and the place do not match in kind. */
sealed interface PlaceHint {
    val text: String

    companion object {
        /** The sheet's headline once "Somewhere else" is chosen: the field below now names a new place. */
        const val NEW_PLACE_HEADLINE = "Somewhere else, then. Name this place."
    }

    /** The phone only gives an approximate reading: offer the precise one. */
    data object AllowPrecise : PlaceHint {
        override val text =
            "With an approximate reading, anywhere within about 2 km of a place you named is that place. " +
                "Allow precise location and M1K3 can tell places a street apart. " +
                "The reading stays on the phone, unless you later ask for a pinned place's street."
        const val LABEL = "Allow precise location"
        const val DECLINE = "Keep approximate"
    }

    /** A place named from a rough reading, met with a precise one: is this really it? */
    data class RoughPlace(
        val name: String,
    ) : PlaceHint {
        override val text =
            "$name was named from a rough reading, so it still reaches about 2 km. " +
                "If you are there now, pin it here. If you are somewhere else, say so and name this place."
        val pinLabel = "Pin $name here"
        val elsewhereLabel = "Somewhere else"
    }
}

/**
 * Where the phone is. With an approximate reading, anything within [NEAR_METRES] of a named
 * place is that place; any other reading is a cell about two kilometres across, which is what
 * Android's approximate location resolves to anyway. With a precise reading, a precisely pinned
 * place reaches only [AT_METRES] ([reach]), so two places a street apart are two places.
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
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — precise places. Kev named his gym and the home
 * kept saying he was there: a kilometre away is inside [NEAR_METRES]. He asked for "actual
 * latlng" and said yes to precise location. A place pinned under a precise reading reaches
 * [AT_METRES]; one named from a rough reading keeps its long reach until it is pinned
 * ([PlaceHint.RoughPlace]), because its saved position is itself that far out. Still true: only
 * places Kev names are kept, coordinates never reach a prompt, and the home's file is out of
 * every backup. Confidence 0.65: the rules are tested; [AT_METRES] and [PRECISE_WITHIN_METRES]
 * are first guesses and nothing has been walked.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 (the pre-push review of the above) — a pinned
 * place's reach now follows the reading's own accuracy (it took 2.5 km back on any reading over
 * 100 m); a pinned place beats a rough one; a new precise place's id is a bare number, not its
 * coordinates; only a precise reading may place a new spot; and someone who keeps approximate
 * is not asked again. Confidence 0.7.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 (the bot review of #963) — a pinned place beats a
 * rough one only under a precise reading. Under an approximate one a pinned place reaches 2 km
 * and would have won over the rough place you stand in: the same sticking, the other way round.
 */
object Places {
    /** Degrees of latitude per cell: about 2.2 km. */
    const val CELL_DEGREES = 0.02

    /** A reading this close to a named place is that place, when either is only approximately known. */
    const val NEAR_METRES = 2_500.0

    /** A reading that says it is within this is a precise one (a Wi-Fi or satellite fix; an approximate one says about 2 km). */
    const val PRECISE_WITHIN_METRES = 100.0

    /** A precise reading this close to a precisely pinned place is that place: about a large building and its car park. */
    const val AT_METRES = 150.0

    fun isPrecise(accuracyMetres: Double?): Boolean = accuracyMetres != null && accuracyMetres <= PRECISE_WITHIN_METRES

    /**
     * How far [place] reaches for a reading of this accuracy. A pinned place reaches as far as
     * the two uncertainties together, never less than [AT_METRES] and never more than
     * [NEAR_METRES]: a reading good to 300 m a kilometre away is not the place, whoever the
     * reading came from. A place named from a rough reading, or a reading that says nothing of
     * how sure it is, reaches [NEAR_METRES] as before.
     */
    fun reach(
        place: Place,
        accuracyMetres: Double?,
    ): Double {
        val pinned = place.pinnedWithin
        if (accuracyMetres == null || !isPrecise(pinned)) return NEAR_METRES
        return (accuracyMetres + pinned!!).coerceIn(AT_METRES, NEAR_METRES)
    }

    /** Whether this reading can place a NEW spot beside a rough place: only a precise one tells them apart. */
    fun canPlaceNewSpot(accuracyMetres: Double?): Boolean = isPrecise(accuracyMetres)

    /** One of the phone's recent readings: how old, and how sure it says it is. */
    data class Reading(
        val ageMs: Long,
        val accuracyMetres: Double?,
    )

    /**
     * Which of [readings] to use (its index): the surest of those no more than [withinMs] older
     * than the newest. The newest alone is often a network fix that lands seconds after a far
     * better one. Null when there are none.
     */
    fun surest(
        readings: List<Reading>,
        withinMs: Long,
    ): Int? {
        val newest = readings.minOfOrNull { it.ageMs } ?: return null
        return readings.indices
            .filter { readings[it].ageMs - newest <= withinMs }
            .minWithOrNull(compareBy({ readings[it].accuracyMetres ?: Double.MAX_VALUE }, { readings[it].ageMs }))
    }

    /** How sure the reading is, for the place panel: a round number, and never where. Null when it did not say. */
    fun readingNote(accuracyMetres: Double?): String? {
        val metres = accuracyMetres ?: return null
        val about =
            when {
                metres >= 950 -> "${kotlin.math.round(metres / 1000).toInt().coerceAtLeast(1)} km"
                metres >= 100 -> "${(kotlin.math.round(metres / 100) * 100).toInt()} m"
                else -> "${(kotlin.math.round(metres / 10) * 10).toInt().coerceAtLeast(10)} m"
            }
        return "This reading is good to about $about."
    }

    /** A coordinate as it is kept: about a metre for a precise reading, about a kilometre for an approximate one. */
    fun kept(
        degrees: Double,
        precise: Boolean,
    ): Double {
        val scale = if (precise) 100_000.0 else 100.0
        return kotlin.math.round(degrees * scale) / scale
    }

    private const val PIN = "pin:"

    /**
     * The id for a place being named here for the first time. Under a precise reading it is a
     * number of its own ("pin:3"): two places a kilometre apart share a square, and by the
     * square the second replaced the first. It says nothing of where the place is, because it
     * goes into the day's trail and the habit counts; the position stays in the place. Under an
     * approximate reading it is the square's, as before. A number is used again once the place
     * that held it is forgotten; forgetting a place takes its habits and its trail entries with
     * it (HomePrefs.namePlace), so nothing of the old place is left under the number.
     */
    fun idForNew(
        lat: Double,
        lon: Double,
        accuracyMetres: Double?,
        named: List<Place>,
    ): String {
        if (!isPrecise(accuracyMetres)) return cell(lat, lon)
        val last = named.mapNotNull { it.id.removePrefix(PIN).takeIf { n -> it.id.startsWith(PIN) }?.toLongOrNull() }.maxOrNull() ?: 0L
        return "$PIN${last + 1}"
    }

    /**
     * What the place sheet should offer, if anything. [here] is the named place the reading
     * resolved to. [preciseDeclined]: the person said to keep it approximate, and is not asked again.
     */
    fun hint(
        here: Place?,
        accuracyMetres: Double?,
        preciseAllowed: Boolean,
        preciseDeclined: Boolean = false,
    ): PlaceHint? =
        when {
            !preciseAllowed -> PlaceHint.AllowPrecise.takeUnless { preciseDeclined }
            here != null && isPrecise(accuracyMetres) && !isPrecise(here.pinnedWithin) -> PlaceHint.RoughPlace(here.name)
            else -> null
        }

    private const val TAB = "\t"

    /** A place as one saved line. A place with no [Place.pinnedWithin] is written as it always was. */
    fun encode(place: Place): String =
        // The street is not in this line: it is kept beside the place (HomePrefs). A sixth field
        // here made an older build read the whole place as nothing (pre-push review, 2026-12-07).
        listOfNotNull(place.id, place.name, place.lat, place.lon, place.pinnedWithin).joinToString(TAB)

    /** A saved line as a place; null for anything else. Four fields is a place saved before readings were precise. */
    fun decode(line: String): Place? {
        val parts = line.split(TAB)
        if (parts.size !in 4..5) return null
        val lat = parts[2].toDoubleOrNull() ?: return null
        val lon = parts[3].toDoubleOrNull() ?: return null
        return Place(parts[0], parts[1], lat, lon, pinnedWithin = parts.getOrNull(4)?.toDoubleOrNull())
    }

    private const val METRES_PER_DEGREE = 111_320.0

    fun cell(
        lat: Double,
        lon: Double,
    ): String = "cell:${floor(lat / CELL_DEGREES).toLong()}:${floor(lon / CELL_DEGREES).toLong()}"

    /**
     * The id of the named place this reading is at, or its own cell. Of the places that reach
     * it the nearest wins, except that under a PRECISE reading a pinned place beats any rough
     * one: a rough place's saved point is rounded to about a kilometre and can land beside you.
     * Under an approximate reading that preference would be wrong (a pinned place then reaches
     * 2 km, and would win over the rough place you are standing in), so nearest decides alone.
     */
    fun resolve(
        lat: Double,
        lon: Double,
        named: List<Place>,
        accuracyMetres: Double? = null,
    ): String =
        named
            .map { it to metres(lat, lon, it.lat, it.lon) }
            .filter { (place, away) -> away <= reach(place, accuracyMetres) }
            .minWithOrNull(compareBy({ (place, _) -> if (isPrecise(accuracyMetres) && isPrecise(place.pinnedWithin)) 0 else 1 }, { it.second }))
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
