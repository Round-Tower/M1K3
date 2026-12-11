package app.m1k3.ai.assistant.home

import android.content.Context
import android.content.SharedPreferences
import app.m1k3.ai.domain.home.AppListLayout
import app.m1k3.ai.domain.home.DayBand
import app.m1k3.ai.domain.home.HomeBackdrop
import app.m1k3.ai.domain.home.Place
import app.m1k3.ai.domain.home.PlaceTrail
import app.m1k3.ai.domain.home.Places
import app.m1k3.ai.domain.home.TurnFacts

/**
 * What M1K3 Home keeps: the pinned apps (in order, five at most) and how often
 * each app was opened from home (the matcher's tie-break). Its own file: the
 * `:home` process must never share a SharedPreferences file with the app, which
 * caches it per process and would overwrite the other's writes.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: M1K3 Home, the launcher jam. Confidence: 0.85.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — the second pass keeps three more things here: the
 * backdrop pick, the places Kev has named (their coordinates, as finely as they were read, this phone only, out of
 * backups with the rest of this file), and what was opened from home at each place and time of
 * day (Habits). Confidence 0.8.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — starter apps (Kev: "a few default apps set - like
 * Phone, Messages, Email, and Settings"): the pins are seeded once, behind a flag, and the row
 * holds five so an earlier pin and the four fit. Confidence 0.8.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — when each app was last opened from home, for the
 * app list's suggestions (Kev: "depending on usage / recently open"). A time per app, in this
 * file only; uninstalling M1K3 or clearing its data removes it.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — one more thing kept: the day's trail, the ids of
 * the NAMED places the home was opened at today, in order, six at most (Kev: "location based
 * intelligence summarise appearing on the laucher"). No time, and no position: an id is the
 * place's coarse cell for a place named from a rough reading, and a bare number for a pinned
 * one (Places.idForNew); where a place is stays in the place, above. The next reading after
 * the day turns takes it off the disk, as does the place sense no longer reading (switched off
 * here or in the phone's settings); forgetting a place takes that place out. This is
 * new retention, so it is named in ADR 0009 for Kev to rule on. Confidence 0.7.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — `visit` and the forgetting half of `namePlace` take
 * one lock (a follow-up from the 12-06 review: a forget between a visit's read and its write was
 * undone). Confidence 0.7: the rule each keeps is tested; the interleaving itself is not.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — precise places. A place is saved through
 * `Places.encode` (a fifth field, how sure the reading was, when it was precise; places saved
 * before read as rough), kept to about a metre when read precisely, and `pinPlace` moves a rough
 * place onto a precise reading. Still out of every backup. Confidence 0.75 (HomePrefsTest).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 (the pre-push review) — one more flag kept: that the
 * person said to keep the Place sense approximate, so precise is not offered again. A pinned
 * place's id is a bare number now, so the day's trail holds no position at all.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-11 — one more pick kept: the app list's layout, grid or
 * list (Kev: "a grid view on the apps menu would be great"). Confidence 0.9 (HomePrefsTest).
 */
class HomePrefs(
    context: Context,
) {
    private val prefs: SharedPreferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun pins(): List<String> = prefs.getString(PINS, null)?.split(SEP)?.filter { it.isNotBlank() } ?: emptyList()

    /** Pins [key] at the end, or unpins it if pinned. A sixth pin is refused. Returns the new pins. */
    fun togglePin(key: String): List<String> {
        val now = pins()
        val next =
            when {
                key in now -> now - key
                now.size >= MAX_PINS -> now
                else -> now + key
            }
        prefs.edit().putString(PINS, next.joinToString(SEP)).apply()
        return next
    }

    /** Whether the starter apps (StarterPins) have been offered. They are offered once, ever. */
    fun startersDone(): Boolean = prefs.getBoolean(STARTERS_DONE, false)

    /** Sets the pins to [keys] the first time only; after that it changes nothing. Returns the pins. */
    fun seedPins(keys: List<String>): List<String> {
        if (startersDone()) return pins()
        val next = keys.filter { it.isNotBlank() }.distinct().take(MAX_PINS)
        prefs
            .edit()
            .putString(PINS, next.joinToString(SEP))
            .putBoolean(STARTERS_DONE, true)
            .apply()
        return next
    }

    fun launches(key: String): Long = prefs.getLong(LAUNCH_PREFIX + key, 0L)

    /** When [key] was last opened from home (wall-clock ms), or null: not since this was first recorded. */
    fun lastOpened(key: String): Long? = prefs.getLong(LAST_PREFIX + key, 0L).takeIf { it > 0L }

    fun recordLaunch(key: String) {
        prefs.edit().putLong(LAUNCH_PREFIX + key, launches(key) + 1).apply()
    }

    /** Whether [sense] is switched on in M1K3 (off until Kev switches it on; SenseConsent). */
    fun senseOn(sense: app.m1k3.ai.domain.home.Sense): Boolean = prefs.getBoolean(SENSE_PREFIX + sense.name, false)

    fun setSense(
        sense: app.m1k3.ai.domain.home.Sense,
        on: Boolean,
    ) {
        val edit = prefs.edit().putBoolean(SENSE_PREFIX + sense.name, on)
        // Switching the place sense off takes the day's trail with it.
        if (sense == app.m1k3.ai.domain.home.Sense.PLACE && !on) edit.remove(TRAIL)
        edit.apply()
    }

    /** The named places the home was opened at today (PlaceTrail): ids only, one day, six at most. */
    fun trail(): PlaceTrail = PlaceTrail.decode(prefs.getString(TRAIL, null))

    /**
     * The trail as it may stand on [today] (PlaceTrail.current). What may no longer be kept is
     * taken off the disk here: yesterday's, or any once the place sense has stopped reading,
     * however it was stopped.
     */
    fun trail(
        today: Long,
        placeReads: Boolean,
    ): PlaceTrail {
        val stored = trail()
        val kept = PlaceTrail.current(stored, today, placeReads)
        if (kept != stored) prefs.edit().remove(TRAIL).apply()
        return kept
    }

    /** The home was seen at the named place [id] on [epochDay]; written only when the trail changes. */
    fun visit(
        id: String,
        epochDay: Long,
    ): PlaceTrail =
        synchronized(trailLock) {
            val was = trail()
            // A reading taken just before its place was forgotten must not write the place back.
            if (places().none { it.id == id }) return@synchronized was
            val next = PlaceTrail.visit(was, id, epochDay)
            if (next != was) prefs.edit().putString(TRAIL, PlaceTrail.encode(next)).apply()
            next
        }

    fun backdrop(): HomeBackdrop = HomeBackdrop.fromKey(prefs.getString(HomeBackdrop.PREF_KEY, null))

    fun setBackdrop(choice: HomeBackdrop) {
        prefs.edit().putString(HomeBackdrop.PREF_KEY, choice.key).apply()
    }

    /** The app list's layout: a grid until the list is picked (Kev + claude-fable-5.2, 2026-12-11). */
    fun appListLayout(): AppListLayout = AppListLayout.fromKey(prefs.getString(AppListLayout.PREF_KEY, null))

    fun setAppListLayout(layout: AppListLayout) {
        prefs.edit().putString(AppListLayout.PREF_KEY, layout.key).apply()
    }

    /** Whether the person said to keep the Place sense approximate: the offer of precise is not made again. */
    fun preciseDeclined(): Boolean = prefs.getBoolean(PRECISE_DECLINED, false)

    fun setPreciseDeclined() {
        prefs.edit().putBoolean(PRECISE_DECLINED, true).apply()
    }

    /** The places Kev has named. */
    fun places(): List<Place> =
        prefs.getString(PLACES, null).orEmpty().split(SEP).mapNotNull(Places::decode).map { place ->
            // A pinned place's street is kept beside it, under a key of its own (PlaceAddress).
            if (Places.isPrecise(
                    place.pinnedWithin,
                )
            ) {
                place.copy(address = prefs.getString(STREET_PREFIX + place.id, null)?.takeIf(String::isNotBlank))
            } else {
                place
            }
        }

    /**
     * Moves the place [id] to this reading and marks it pinned ([accuracyMetres] is the reading's
     * own word): for a place named from a rough reading, once Kev stands in it with a precise one.
     * Its name, and what was opened there, stay. A reading that is not precise pins nothing.
     */
    fun pinPlace(
        id: String,
        lat: Double,
        lon: Double,
        accuracyMetres: Double?,
    ): List<Place> =
        synchronized(trailLock) {
            val all = places()
            if (!Places.isPrecise(accuracyMetres)) return@synchronized all
            val next =
                all.map {
                    // A place that moves leaves its street behind: the one it had was the old spot's.
                    if (it.id ==
                        id
                    ) {
                        it.copy(
                            lat = Places.kept(lat, precise = true),
                            lon = Places.kept(lon, precise = true),
                            pinnedWithin = accuracyMetres,
                            address = null,
                        )
                    } else {
                        it
                    }
                }
            prefs
                .edit()
                .putString(PLACES, next.joinToString(SEP, transform = Places::encode))
                .remove(STREET_PREFIX + id)
                .apply()
            next
        }

    /**
     * Keeps the street the place [id] is on ([app.m1k3.ai.domain.home.PlaceAddress]), looked up
     * for the position [lat], [lon]. Kept only if the place is still pinned at that position
     * and has no street yet: an answer for where a place used to be is not its street, and a
     * second answer does not replace the first. Returns whether it was kept: an answer that is
     * dropped must not be announced as saved.
     */
    fun setPlaceAddress(
        id: String,
        address: String,
        lat: Double,
        lon: Double,
    ): Boolean =
        synchronized(trailLock) {
            val place = places().firstOrNull { it.id == id }
            val stillThere =
                place != null &&
                    Places.isPrecise(place.pinnedWithin) &&
                    place.address == null &&
                    place.lat == Places.kept(lat, precise = true) &&
                    place.lon == Places.kept(lon, precise = true)
            val keep = stillThere && address.isNotBlank()
            if (keep) prefs.edit().putString(STREET_PREFIX + id, address).apply()
            keep
        }

    /** Forgets the street of the place [id]; the place keeps its name and its pin. Returns the places. */
    fun forgetPlaceAddress(id: String): List<Place> =
        synchronized(trailLock) {
            prefs.edit().remove(STREET_PREFIX + id).apply()
            places()
        }

    /**
     * Names the place [id] (first seen at [lat], [lon], by a reading within [accuracyMetres]); a
     * blank name forgets it. Returns the places.
     */
    fun namePlace(
        id: String,
        name: String,
        lat: Double,
        lon: Double,
        accuracyMetres: Double? = null,
    ): List<Place> =
        synchronized(trailLock) {
            val clean =
                TurnFacts
                    .clean(name)
                    .replace(TAB, " ")
                    .take(MAX_PLACE_NAME)
                    .trim()
            val all = places()
            val kept = all.filter { it.id != id }
            // A rename keeps where the place was first named: the phone may be at its edge now.
            val was = all.firstOrNull { it.id == id }
            // Kept as finely as it was read and no finer: about a metre for a precise reading,
            // about a kilometre for an approximate one (Places.kept).
            val precise = Places.isPrecise(accuracyMetres)
            val fresh =
                Place(id, clean, Places.kept(lat, precise), Places.kept(lon, precise), pinnedWithin = accuracyMetres.takeIf { precise })
            val next = if (clean.isEmpty()) kept else kept + (was?.copy(name = clean) ?: fresh)
            val edit = prefs.edit().putString(PLACES, next.joinToString(SEP, transform = Places::encode))
            // A forgotten place takes what was opened there with it, and leaves the day's trail.
            if (clean.isEmpty()) {
                // And its street: a place named again at the same spot starts with none.
                edit.remove(STREET_PREFIX + id)
                prefs.all.keys
                    .filter { it.startsWith("$HABIT_PREFIX$id$BAR") }
                    .forEach { edit.remove(it) }
                val was = trail()
                if (id in was.ids) edit.putString(TRAIL, PlaceTrail.encode(was.copy(ids = was.ids.filter { it != id })))
            }
            edit.apply()
            next
        }

    /** An app opened from home: its launch count and its habit count, in one write. */
    fun recordOpen(
        appKey: String,
        placeId: String,
        band: DayBand,
    ) {
        val habit = habitKey(placeId, band, appKey)
        prefs
            .edit()
            .putLong(LAUNCH_PREFIX + appKey, launches(appKey) + 1)
            .putLong(LAST_PREFIX + appKey, System.currentTimeMillis())
            .putLong(habit, prefs.getLong(habit, 0L) + 1)
            .apply()
    }

    /** One more launch of [appKey] from home at [placeId] in [band]. */
    fun recordHabit(
        placeId: String,
        band: DayBand,
        appKey: String,
    ) {
        val key = habitKey(placeId, band, appKey)
        prefs.edit().putLong(key, prefs.getLong(key, 0L) + 1).apply()
    }

    /** Launch counts at [placeId]: in [band], and at any time of day. */
    fun habits(
        placeId: String,
        band: DayBand,
    ): Pair<Map<String, Long>, Map<String, Long>> {
        val hereNow = HashMap<String, Long>()
        val here = HashMap<String, Long>()
        val prefix = "$HABIT_PREFIX$placeId$BAR"
        for ((key, value) in prefs.all) {
            if (!key.startsWith(prefix) || value !is Long) continue
            val rest = key.removePrefix(prefix).split(BAR, limit = 2)
            val app = rest.getOrNull(1) ?: continue
            here[app] = (here[app] ?: 0L) + value
            if (rest[0] == band.name) hereNow[app] = value
        }
        return hereNow to here
    }

    private fun habitKey(
        placeId: String,
        band: DayBand,
        appKey: String,
    ) = "$HABIT_PREFIX$placeId$BAR${band.name}$BAR$appKey"

    companion object {
        /**
         * One writer of the trail at a time. A visit reads the trail and the places, then writes;
         * a forget landing between the two had its place written straight back into the day's
         * trail. Both run in the `:home` process, and more than one HomePrefs can exist there, so
         * the lock is the class's.
         */
        private val trailLock = Any()

        /** Where habits are kept while the place sense is off. */
        const val ANYWHERE = app.m1k3.ai.domain.home.Habits.ANYWHERE
        const val MAX_PLACE_NAME = 24
        private const val PLACES = "places"
        private const val PRECISE_DECLINED = "place_precise_declined"
        private const val TRAIL = "place_trail"
        private const val HABIT_PREFIX = "habit:"

        /** A pinned place's street, by the place's id. Its own key: the place's saved line stays as older builds read it. */
        private const val STREET_PREFIX = "place_street:"
        private const val BAR = "|"
        private const val TAB = "\t"
        private const val SENSE_PREFIX = "sense:"
        const val FILE = "m1k3_home"
        const val MAX_PINS = app.m1k3.ai.domain.home.StarterPins.MAX
        private const val STARTERS_DONE = "starters_done"
        private const val PINS = "pins"
        private const val LAUNCH_PREFIX = "launches:"
        private const val LAST_PREFIX = "last:"
        private const val SEP = "\n"
    }
}
