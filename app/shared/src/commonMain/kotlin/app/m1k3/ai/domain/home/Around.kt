package app.m1k3.ai.domain.home

/*
 * What is around the phone, counted: the Bluetooth it hears and the things that answer on the
 * local network. Both look only when asked (a button on the home), for a few seconds, and what
 * they find is held in memory for the panel and for one ask. Counted, never listed: a device that
 * is not the user's own has no name here.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "buttons for Location based context / intellegence, BLE intellegence,
 * local network intellegence". That strangers' devices are only counted is my rule, not his words:
 * a café's "Aoife's AirPods" is somebody's name, and M1K3 has no business showing it or putting it
 * in a prompt.
 * Confidence: 0.7 (the counting is tested; the advert tables are from public specs and unwalked).
 */

// ---------------------------------------------------------------- Bluetooth

enum class BleKind { TRACKER, AUDIO, WEARABLE, PHONE_OR_COMPUTER, OTHER }

/** One advertiser heard in a scan. [name] is kept only when the device is the user's own (paired). */
data class BleSighting(
    val rssi: Int,
    val mine: Boolean,
    val kind: BleKind,
    val name: String? = null,
)

/** Sorts an advert by its 16-bit service ids and its makers' ids (each with its payload's first byte). */
object BleKinds {
    private const val APPLE = 0x004C
    private const val MICROSOFT = 0x0006

    // Apple's advert types (the payload's first byte), from public reverse-engineering write-ups.
    private const val APPLE_FIND_MY = 0x12
    private const val APPLE_AIRPODS = 0x07
    private val APPLE_PHONE_OR_MAC = setOf(0x05, 0x0C, 0x0F, 0x10)

    /** Tile, Samsung SmartTag, Chipolo, and the cross-maker "unwanted tracker" service. */
    private val TRACKER_SERVICES = setOf(0xFEED, 0xFEEC, 0xFD5A, 0xFE33, 0xFCB2)

    /** LE Audio's services, hearing access, and Google Fast Pair (nearly all earbuds). */
    private val AUDIO_SERVICES = setOf(0x184E, 0x1850, 0x1853, 0x1854, 0xFE2C)

    /** Heart rate, running and cycling sensors, and Xiaomi's bands. */
    private val WEARABLE_SERVICES = setOf(0x180D, 0x1814, 0x1816, 0xFEE0)

    /** Google's Nearby and Quick Share adverts. */
    private val PHONE_SERVICES = setOf(0xFEF3, 0xFE9F)

    fun of(
        services: Set<Int>,
        makers: Map<Int, Int?>,
    ): BleKind {
        val apple = makers[APPLE]
        return when {
            services.any { it in TRACKER_SERVICES } || apple == APPLE_FIND_MY -> BleKind.TRACKER
            services.any { it in AUDIO_SERVICES } || apple == APPLE_AIRPODS -> BleKind.AUDIO
            services.any { it in WEARABLE_SERVICES } -> BleKind.WEARABLE
            services.any { it in PHONE_SERVICES } || apple in APPLE_PHONE_OR_MAC || MICROSOFT in makers -> BleKind.PHONE_OR_COMPUTER
            else -> BleKind.OTHER
        }
    }
}

/** A scan, counted. [mine] holds the names of the user's own devices that were heard. */
data class NearbySummary(
    val total: Int,
    val close: Int,
    val mine: List<String>,
    val kinds: Map<BleKind, Int>,
    val headline: String,
    val lines: List<String>,
    /** What an ask from home carries: counts only, with no name at all. */
    val fact: String,
)

object Nearby {
    /** Louder than this is within a few metres, give or take a pocket. */
    const val CLOSE_RSSI = -62

    /**
     * [scanned] is what the scan heard; [connected] names the user's own audio devices the phone
     * is playing through, which often stay quiet while connected and are counted as close.
     */
    fun summarise(
        scanned: List<BleSighting>,
        connected: List<String> = emptyList(),
    ): NearbySummary {
        val heardNames = scanned.filter { it.mine }.mapNotNull { it.name }.toSet()
        val quiet = connected.distinct().filter { it !in heardNames }.map { BleSighting(CLOSE_RSSI, mine = true, kind = BleKind.AUDIO, name = it) }
        val heard = scanned + quiet
        val total = heard.size
        val close = heard.count { it.rssi >= CLOSE_RSSI }
        val own = heard.filter { it.mine }
        val mine = own.mapNotNull { it.name?.let(TurnFacts::clean)?.takeIf(String::isNotBlank) }.distinct()
        val kinds = heard.groupingBy { it.kind }.eachCount()
        val counted = if (total == 1) "1 device in range" else "$total devices in range"
        val headline =
            when {
                total == 0 -> "Nothing in range."
                close == 0 -> "$counted."
                else -> "$counted, $close close by."
            }
        val lines =
            buildList {
                if (mine.isNotEmpty()) add("Yours: ${mine.joinToString(", ")}.")
                val sorted =
                    listOfNotNull(
                        kinds[BleKind.AUDIO]?.let { if (it == 1) "1 set of headphones or a speaker" else "$it headphones or speakers" },
                        kinds[BleKind.PHONE_OR_COMPUTER]?.let { if (it == 1) "1 phone or computer" else "$it phones or computers" },
                        kinds[BleKind.WEARABLE]?.let { if (it == 1) "1 watch or band" else "$it watches or bands" },
                    )
                if (sorted.isNotEmpty()) add(sorted.joinToString(", ") + ".")
                kinds[BleKind.TRACKER]?.let { add(if (it == 1) "1 looks like a tracker tag." else "$it look like tracker tags.") }
            }
        val fact =
            buildString {
                append("Bluetooth around the user: ")
                append(if (total == 0) "nothing in range" else counted)
                if (close > 0) append(", $close close by")
                if (own.isNotEmpty()) append(", ${own.size} of the user's own")
                append('.')
            }
        return NearbySummary(total, close, mine, kinds, headline, lines, fact)
    }
}

// ---------------------------------------------------------------- The local network

enum class LanKind { PRINTER, COMPUTER, PLAYS, HOME, OTHER }

/** One answer to a local discovery: an instance name and its service type ("_ipp._tcp"). */
data class LanService(
    val name: String,
    val type: String,
)

/** The phone's own connection, as the system describes it. No network name: that needs precise location. */
data class LinkFacts(
    val network: DeviceVitals.Network,
    val metered: Boolean = false,
    val vpn: Boolean = false,
    val privateDns: Boolean = false,
    val captivePortal: Boolean = false,
    val validated: Boolean = true,
)

data class NetworkSummary(
    val link: LinkFacts,
    val things: Int,
    val kinds: Map<LanKind, Int>,
    val headline: String,
    val lines: List<String>,
    /** What an ask from home carries: counts only, with no name at all. */
    val fact: String,
)

object LocalNetwork {
    /** The service types asked for, and what kind of thing answers each. */
    val TYPES: Map<String, LanKind> =
        mapOf(
            "_googlecast._tcp" to LanKind.PLAYS,
            "_airplay._tcp" to LanKind.PLAYS,
            "_raop._tcp" to LanKind.PLAYS,
            "_spotify-connect._tcp" to LanKind.PLAYS,
            "_sonos._tcp" to LanKind.PLAYS,
            "_ipp._tcp" to LanKind.PRINTER,
            "_ipps._tcp" to LanKind.PRINTER,
            "_pdl-datastream._tcp" to LanKind.PRINTER,
            "_smb._tcp" to LanKind.COMPUTER,
            "_ssh._tcp" to LanKind.COMPUTER,
            "_rfb._tcp" to LanKind.COMPUTER,
            "_hap._tcp" to LanKind.HOME,
            "_matter._tcp" to LanKind.HOME,
            "_hue._tcp" to LanKind.HOME,
            "_home-assistant._tcp" to LanKind.HOME,
        )

    fun kindOf(type: String): LanKind = TYPES[type.trim().trim('.').lowercase()] ?: LanKind.OTHER

    /** Only a network the phone shares with other things is looked over: never mobile data. */
    fun looks(link: LinkFacts): Boolean = link.network == DeviceVitals.Network.WIFI || link.network == DeviceVitals.Network.OTHER

    fun summarise(
        link: LinkFacts,
        found: List<LanService>,
    ): NetworkSummary {
        // One thing answers several ways (a speaker is AirPlay, RAOP and HomeKit): it is counted
        // once, as the first kind in LanKind's order that it answered as.
        val byThing =
            found
                .groupBy { it.name.substringAfter('@').trim().lowercase() }
                .filterKeys { it.isNotEmpty() }
                .mapValues { (_, answers) -> answers.minOf { kindOf(it.type) } }
        val things = if (looks(link)) byThing.size else 0
        val kinds = if (things == 0) emptyMap() else byThing.values.groupingBy { it }.eachCount()
        val on =
            when (link.network) {
                DeviceVitals.Network.WIFI -> "Wi-Fi"
                DeviceVitals.Network.CELLULAR -> "mobile data"
                DeviceVitals.Network.OTHER -> "a network"
                DeviceVitals.Network.NONE -> "offline"
                DeviceVitals.Network.UNKNOWN -> "unknown"
            }
        val counted = if (things == 1) "1 thing" else "$things things"
        val headline =
            when {
                link.network == DeviceVitals.Network.NONE -> "Offline."
                link.network == DeviceVitals.Network.UNKNOWN -> "The network is not saying."
                !looks(link) -> "On $on."
                things == 0 -> "On $on. Nothing else answered."
                else -> "On $on, with $counted on this network."
            }
        val sorted =
            listOfNotNull(
                kinds[LanKind.PLAYS]?.let { "$it to play to" },
                kinds[LanKind.PRINTER]?.let { if (it == 1) "1 printer" else "$it printers" },
                kinds[LanKind.COMPUTER]?.let { if (it == 1) "1 computer" else "$it computers" },
                kinds[LanKind.HOME]?.let { if (it == 1) "1 smart-home thing" else "$it smart-home things" },
            ).joinToString(", ")
        val lines =
            buildList {
                if (sorted.isNotEmpty()) add("$sorted.")
                if (link.captivePortal) add("This network wants a sign-in page.")
                if (!link.validated && link.network != DeviceVitals.Network.NONE) add("Connected, but the internet is not answering.")
                if (link.vpn) add("Through a VPN.")
                if (link.privateDns) add("Private DNS is on.")
                if (link.metered) add("Metered.")
            }
        val fact =
            buildString {
                append("Network: $on")
                if (things > 0) {
                    append(", $counted on the local network")
                    if (sorted.isNotEmpty()) append(" ($sorted)")
                }
                append('.')
            }
        return NetworkSummary(link, things, kinds, headline, lines, fact)
    }
}
