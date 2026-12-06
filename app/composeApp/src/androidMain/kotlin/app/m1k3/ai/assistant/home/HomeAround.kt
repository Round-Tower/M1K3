package app.m1k3.ai.assistant.home

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.core.content.ContextCompat
import app.m1k3.ai.domain.home.BleKinds
import app.m1k3.ai.domain.home.BleSighting
import app.m1k3.ai.domain.home.DeviceVitals
import app.m1k3.ai.domain.home.LanService
import app.m1k3.ai.domain.home.LinkFacts
import app.m1k3.ai.domain.home.LocalNetwork
import app.m1k3.ai.domain.home.Nearby
import app.m1k3.ai.domain.home.NearbySummary
import app.m1k3.ai.domain.home.NetworkSummary
import kotlinx.coroutines.delay
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/*
 * The two senses that look around: Bluetooth in range, and the local network. Each looks for a
 * few seconds and only when asked (a button on the home, with its sense switched on and granted);
 * nothing here runs in the background, and what is found is counted (Around.kt) and then dropped.
 * A device that is not Kev's own is never named: its name is not even read.
 *
 * The Bluetooth scan is declared "never for location" in the manifest, so the system itself
 * strips location beacons from what it hands over.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "buttons for Location based context / intellegence, BLE intellegence,
 * local network intellegence". The network look sends discovery questions (mDNS) on the local
 * network only: the first traffic the home itself ever causes, so it is its own switch.
 * Confidence: 0.5 (built against the emulator, which has no Bluetooth and an empty network; both
 * are Pixel checks).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — the pre-push review: a refused Bluetooth scan is
 * "couldn't look", not "nothing in range"; the network look asks its fifteen service types in two
 * rounds, since Android refuses one app more than a handful of discoveries at once (the limit of
 * ten is recalled, not re-read). Confidence 0.55.
 */
class AroundReader(
    private val context: Context,
) {
    /** A phone can look for Bluetooth here from Android 12, where the scan stopped needing location. */
    val bluetoothAvailable: Boolean
        get() =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)

    fun bluetoothGranted(): Boolean =
        bluetoothAvailable && BLUETOOTH_PERMISSIONS.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    /** Listens for [ms] and counts what was heard. Null when Bluetooth is off or the look is refused. */
    @SuppressLint("MissingPermission")
    suspend fun nearby(ms: Long = LOOK_MS): NearbySummary? {
        if (!bluetoothGranted()) return null
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        if (!adapter.isEnabled) return null
        val scanner = adapter.bluetoothLeScanner ?: return null
        val heard = ConcurrentHashMap<String, BleSighting>()
        val refused = java.util.concurrent.atomic.AtomicBoolean(false)
        val callback =
            object : ScanCallback() {
                // A scan the system refuses (too many in half a minute, say) heard nothing because
                // it never listened: that is "couldn't look", not "nothing in range".
                override fun onScanFailed(errorCode: Int) {
                    refused.set(true)
                }

                override fun onScanResult(
                    callbackType: Int,
                    result: ScanResult,
                ) {
                    heard[result.device.address] = sighting(result)
                }

                override fun onBatchScanResults(results: List<ScanResult>) {
                    results.forEach { heard[it.device.address] = sighting(it) }
                }
            }
        return try {
            scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
            delay(ms)
            if (refused.get() && heard.isEmpty()) null else Nearby.summarise(heard.values.toList(), connected = connectedAudio())
        } catch (_: SecurityException) {
            null
        } finally {
            runCatching { scanner.stopScan(callback) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun sighting(result: ScanResult): BleSighting {
        val record = result.scanRecord
        val services =
            buildSet {
                record?.serviceUuids?.forEach { uuid16(it.uuid)?.let(::add) }
                record?.serviceData?.keys?.forEach { uuid16(it.uuid)?.let(::add) }
            }
        val makers =
            buildMap {
                val data = record?.manufacturerSpecificData ?: return@buildMap
                for (i in 0 until data.size()) put(data.keyAt(i), data.valueAt(i)?.firstOrNull()?.toInt()?.and(0xFF))
            }
        val mine = runCatching { result.device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)
        // A name is read only for a device Kev has paired himself.
        val name = if (mine) runCatching { result.device.name }.getOrNull() else null
        return BleSighting(rssi = result.rssi, mine = mine, kind = BleKinds.of(services, makers), name = name)
    }

    /** The Bluetooth headphones or speaker the phone is playing through, by the name Kev sees for it. */
    private fun connectedAudio(): List<String> =
        runCatching {
            context
                .getSystemService(AudioManager::class.java)
                .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .filter { it.type in BLUETOOTH_OUTPUTS }
                .mapNotNull { it.productName?.toString()?.takeIf(String::isNotBlank) }
                .distinct()
        }.getOrDefault(emptyList())

    /** How the phone is connected, as the system describes it. No network name: that needs precise location. */
    fun link(): LinkFacts =
        runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val network = cm.activeNetwork
            val caps = cm.getNetworkCapabilities(network) ?: return LinkFacts(DeviceVitals.Network.NONE)
            LinkFacts(
                network =
                    when {
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> DeviceVitals.Network.WIFI
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> DeviceVitals.Network.CELLULAR
                        else -> DeviceVitals.Network.OTHER
                    },
                metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
                vpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN),
                privateDns = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && cm.getLinkProperties(network)?.isPrivateDnsActive == true,
                captivePortal = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL),
                validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            )
        }.getOrDefault(LinkFacts(DeviceVitals.Network.UNKNOWN))

    /**
     * Describes the connection and, on Wi-Fi or a cable, asks the local network who is there for
     * [ms] (the system's own discovery, a fixed list of service types). Counts come back; names do not.
     */
    suspend fun network(ms: Long = LOOK_MS): NetworkSummary {
        val link = link()
        val nsd = context.getSystemService(NsdManager::class.java)
        if (!LocalNetwork.looks(link) || nsd == null) return LocalNetwork.summarise(link, emptyList())
        val found = ConcurrentHashMap.newKeySet<LanService>()
        // Android gives one app a handful of open discoveries at a time and refuses the rest, so
        // the list is asked in rounds that fit, each with its share of the look.
        val rounds = LocalNetwork.TYPES.keys.chunked(SEARCHES_AT_ONCE)
        for (round in rounds) {
            val listeners =
                round.mapNotNull { type ->
                    val listener = Listener(type, found)
                    runCatching { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener) }.map { listener }.getOrNull()
                }
            try {
                delay(ms / rounds.size)
            } finally {
                listeners.forEach { runCatching { nsd.stopServiceDiscovery(it) } }
            }
        }
        return LocalNetwork.summarise(link, found.toList())
    }

    private class Listener(
        private val type: String,
        private val found: MutableSet<LanService>,
    ) : NsdManager.DiscoveryListener {
        override fun onServiceFound(info: NsdServiceInfo) {
            info.serviceName?.let { found += LanService(it, type) }
        }

        override fun onServiceLost(info: NsdServiceInfo) = Unit

        override fun onDiscoveryStarted(serviceType: String) = Unit

        override fun onDiscoveryStopped(serviceType: String) = Unit

        // Only the service type (one of our own fixed list) and the system's code: nothing sensed.
        override fun onStartDiscoveryFailed(
            serviceType: String,
            errorCode: Int,
        ) {
            android.util.Log.w("M1K3Home", "network look: $serviceType not started ($errorCode)")
        }

        override fun onStopDiscoveryFailed(
            serviceType: String,
            errorCode: Int,
        ) = Unit
    }

    companion object {
        /** How long one look lasts. */
        const val LOOK_MS = 4_000L

        /** Discoveries open at once: under the ten Android allows one app, as I recall it (unchecked). */
        const val SEARCHES_AT_ONCE = 8

        /** A look this recent is not repeated when its panel opens again, and may ride an ask. */
        const val FRESH_MS = 10 * 60_000L

        val BLUETOOTH_PERMISSIONS: List<String> =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                emptyList()
            }

        private val BLUETOOTH_OUTPUTS =
            buildSet {
                add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
                add(AudioDeviceInfo.TYPE_HEARING_AID)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    add(AudioDeviceInfo.TYPE_BLE_HEADSET)
                    add(AudioDeviceInfo.TYPE_BLE_SPEAKER)
                }
            }

        private const val BASE_LSB = -0x7FFFFF7FA064CB05L // 0x800000805F9B34FB
        private const val BASE_MSB_MASK = -0xFFFF00000001L // 0xFFFF0000FFFFFFFF
        private const val BASE_MSB = 0x0000000000001000L

        /** The 16-bit id of a standard Bluetooth UUID, or null for a maker's own 128-bit one. */
        fun uuid16(uuid: UUID): Int? =
            if (uuid.leastSignificantBits == BASE_LSB && uuid.mostSignificantBits and BASE_MSB_MASK == BASE_MSB) {
                (uuid.mostSignificantBits ushr 32).toInt() and 0xFFFF
            } else {
                null
            }
    }
}
