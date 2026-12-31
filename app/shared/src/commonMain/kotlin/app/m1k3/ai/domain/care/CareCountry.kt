package app.m1k3.ai.domain.care

/**
 * Whose number to give: the country whose mobile network the phone is on, else its SIM's, else the region setting's.
 *
 * This departs from the Mac, which has the setting alone. On Android the region comes along with the language, and
 * "English (United States)" is where phones start: Kev's Pixel, in Ireland, is one. The wrong number is worse than none.
 *
 * Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.85: the network and SIM countries were read
 * off Kev's Pixel over adb, not yet through the app. A tablet with no SIM still has only the setting.
 */
object CareCountry {
    fun pick(
        network: String?,
        sim: String?,
        setting: String?,
    ): String? = listOf(network, sim, setting).firstNotNullOfOrNull { it?.trim()?.ifEmpty { null } }?.uppercase()
}
