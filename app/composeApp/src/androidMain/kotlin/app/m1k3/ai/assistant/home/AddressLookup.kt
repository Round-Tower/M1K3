package app.m1k3.ai.assistant.home

import android.content.Context
import android.location.Geocoder
import app.m1k3.ai.domain.home.PlaceAddress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Asks the phone's address service for the street a spot is on.
 *
 * This is the one thing the home does that sends a position off the phone: Android's Geocoder
 * hands the latitude and longitude to the system's backend (Google's, on a phone with Google
 * Play services) and gets an address back. So nothing calls it by itself. It runs on the
 * person's tap on a pinned place's sheet, once for that place, after the sheet has said what
 * leaves and to whom ([PlaceAddress.COST], ADR 0009's 2026-12-07 review).
 *
 * Only the street, the area and the town are read from the answer: the house number, the
 * postcode and the feature's name are never taken ([PlaceAddress.line]).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.65 (run on the emulator; not on a
 * phone, and not on one without Google Play, where [Geocoder.isPresent] is false and this
 * answers null). Prior: none (new file). Kev: "resolve the address at street level to give
 * contest to M1K3 also", and "Let's do all 3 pal" once told it sends coordinates to Google.
 */
object AddressLookup {
    /** The street and town for this spot, or null when the service has none or cannot be reached. Never throws. */
    suspend fun street(
        context: Context,
        lat: Double,
        lon: Double,
    ): String? =
        withContext(Dispatchers.IO) {
            if (!Geocoder.isPresent()) return@withContext null
            try {
                // The blocking form, on the IO dispatcher: it is the one every API level this app runs on has.
                @Suppress("DEPRECATION")
                val found = Geocoder(context, Locale.getDefault()).getFromLocation(lat, lon, 1)?.firstOrNull() ?: return@withContext null
                PlaceAddress.line(street = found.thoroughfare, area = found.subLocality, town = found.locality ?: found.subAdminArea)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // No connection, or the service refused: no street. Nothing is logged: the reason could carry the position.
                null
            }
        }
}
