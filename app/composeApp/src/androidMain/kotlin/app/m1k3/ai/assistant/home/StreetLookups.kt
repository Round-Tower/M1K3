package app.m1k3.ai.assistant.home

import android.content.Context
import app.m1k3.ai.domain.home.Place
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The one street lookup that may be running, held by the home's process and not by its screen.
 *
 * A lookup sends a place's position to the phone's address service ([AddressLookup]) and cannot
 * be called back once sent. Run in the screen's own scope, a turn of the phone mid-lookup threw
 * the answer away and put the offer back, so a second tap sent the position a second time. Here
 * the lookup and the saving of its answer finish whatever the screen does, and the screen that
 * comes back reads the same state: still looking, or failed, for which place.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.7 (from the pre-push security read of
 * the street lookup; the state is plain flows, the lookup was run on the emulator).
 * Prior: none (new file).
 */
object StreetLookups {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _looking = MutableStateFlow<String?>(null)
    private val _failed = MutableStateFlow<String?>(null)
    private val _saved = MutableStateFlow(0)

    /** The id of the place a lookup is running for, if one is. */
    val looking: StateFlow<String?> = _looking.asStateFlow()

    /** The id of the place the last lookup failed for, until another is started. */
    val failed: StateFlow<String?> = _failed.asStateFlow()

    /** Counts the streets saved: a screen watching it knows to read the places again. */
    val saved: StateFlow<Int> = _saved.asStateFlow()

    /**
     * Looks up [place]'s street and keeps it, unless a lookup is already running. What is sent is
     * the place's own saved pin; the answer is kept only if the place is still there with no
     * street ([HomePrefs.setPlaceAddress]). Call it only from the person's tap.
     */
    fun lookUp(
        context: Context,
        prefs: HomePrefs,
        place: Place,
        /** The lookup itself; a test hands in its own so that nothing is sent. */
        find: suspend (Context, Double, Double) -> String? = AddressLookup::street,
    ) {
        if (_looking.value != null) return
        _looking.value = place.id
        _failed.value = null
        val app = context.applicationContext
        scope.launch {
            try {
                val street = find(app, place.lat, place.lon)
                when {
                    street == null -> _failed.value = place.id
                    // Kept only if the place is still where it was (HomePrefs): an answer that is
                    // dropped is not a save, and nothing chimes for it.
                    prefs.setPlaceAddress(place.id, street, place.lat, place.lon) -> _saved.value += 1
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // A lookup or a save that throws is a failed lookup. Nothing escapes this scope:
                // it has no parent to catch it, and the home's process would die of it.
                _failed.value = place.id
            } finally {
                _looking.value = null
            }
        }
    }
}
