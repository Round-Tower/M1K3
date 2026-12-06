package app.m1k3.ai.assistant.home

import android.Manifest
import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.Process
import android.os.StatFs
import android.provider.CalendarContract
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.m1k3.ai.domain.home.DeviceVitals
import app.m1k3.ai.domain.home.NextEvent
import app.m1k3.ai.domain.home.ScreenTime
import app.m1k3.ai.domain.home.ScreenTimeTally
import app.m1k3.ai.domain.home.Sense
import app.m1k3.ai.domain.home.SenseConsent
import app.m1k3.ai.domain.home.SenseState
import app.m1k3.ai.domain.home.UsageEvent
import app.m1k3.ai.domain.home.Waiting
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Calendar

/*
 * What M1K3 Home reads, all on the phone: the vitals (no permission) and three
 * senses, each off until switched on in M1K3 and then granted by the system
 * (SenseConsent). Summaries only: counts, minutes, the next event's title and
 * time. Nothing here is written to disk, saved to memory or sent anywhere.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file; the usage reader replaces the cut ScreenTimeContextProvider, 9a6e9821^).
 * Context: Kev, 2026-12-06: "activity summary, overall device and user intelligence"; he picked
 * usage access, notifications and calendar. Every reader fails soft to null.
 * Confidence: 0.75 (readers are device checks).
 */

/** The phone's own state; no permission needed. */
object DeviceVitalsReader {
    fun read(context: Context): DeviceVitals {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val storage =
            runCatching {
                val fs = StatFs(Environment.getDataDirectory().path)
                (100 - fs.availableBytes * 100 / fs.totalBytes).toInt()
            }.getOrNull()
        val mem = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        val hot =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                context.getSystemService(PowerManager::class.java).currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
        val (network, metered) = network(context)
        return DeviceVitals(
            batteryPct = if (level >= 0 && scale > 0) level * 100 / scale else null,
            charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL,
            storageUsedPct = storage,
            ramAvailableMb = mem.availMem / (1024 * 1024),
            ramTotalMb = mem.totalMem / (1024 * 1024),
            hot = hot,
            network = network,
            metered = metered,
        )
    }

    private fun network(context: Context): Pair<DeviceVitals.Network, Boolean> =
        runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return DeviceVitals.Network.NONE to false
            val kind =
                when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> DeviceVitals.Network.WIFI
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> DeviceVitals.Network.CELLULAR
                    else -> DeviceVitals.Network.OTHER
                }
            kind to !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        }.getOrDefault(DeviceVitals.Network.UNKNOWN to false)
}

/** The switches (home prefs) joined with the system's grants. */
class HomeSenses(
    private val context: Context,
    private val prefs: HomePrefs,
) {
    fun state(sense: Sense): SenseState = SenseConsent.state(prefs.senseOn(sense), granted(sense))

    fun granted(sense: Sense): Boolean =
        when (sense) {
            Sense.USAGE -> {
                usageGranted()
            }

            Sense.CALENDAR -> {
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
            }

            Sense.NOTIFICATIONS -> {
                NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
            }
        }

    /** The system screen where [sense] is granted (calendar is a runtime prompt instead: null). */
    fun grantIntent(sense: Sense): Intent? =
        when (sense) {
            Sense.USAGE -> {
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).setData(Uri.parse("package:${context.packageName}"))
            }

            Sense.NOTIFICATIONS -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                        .putExtra(
                            Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                            ComponentName(context, HomeNotificationListener::class.java).flattenToString(),
                        )
                } else {
                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                }
            }

            Sense.CALENDAR -> {
                null
            }
        }?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Today's usage: the pulse's summary and the minutes per package that rank the app list. */
    data class UsageToday(
        val screenTime: ScreenTime,
        val minutesByPackage: Map<String, Long>,
    )

    /** One read of the day's usage events (null while the sense is off). */
    fun usageToday(): UsageToday? {
        val tally = tallyToday() ?: return null
        return UsageToday(
            screenTime =
                ScreenTime(
                    totalMinutes = tally.sumOf { it.second } / 60_000L,
                    topApps = tally.filter { it.second >= 60_000L }.take(3).map { labelOf(it.first) },
                ),
            minutesByPackage = tally.associate { it.first to it.second / 60_000L },
        )
    }

    /** The app's own name (the package label), not one of its launcher entries: a debug build's
     *  LeakCanary entry shares M1K3's package and was read as "Leaks". */
    fun labelOf(pkg: String): String =
        runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg.substringAfterLast('.'))

    private fun tallyToday(): List<Pair<String, Long>>? {
        if (!SenseConsent.reads(state(Sense.USAGE))) return null
        return runCatching {
            val usm = context.getSystemService(UsageStatsManager::class.java)
            val start = startOfDay()
            val now = System.currentTimeMillis()
            val list = ArrayList<UsageEvent>()
            val events = usm.queryEvents(start, now)
            val e = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                when (e.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> {
                        list += UsageEvent(e.packageName, e.className, resumed = true, atMs = e.timeStamp)
                    }

                    UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> {
                        list += UsageEvent(e.packageName, e.className, resumed = false, atMs = e.timeStamp)
                    }
                }
            }
            // The home is in front between everything else: its own time would top every day.
            ScreenTimeTally.byApp(list, start, now) { it.className == HomeActivity::class.java.name }
        }.getOrNull()
    }

    fun nextEvent(): NextEvent? {
        if (!SenseConsent.reads(state(Sense.CALENDAR))) return null
        return runCatching {
            val now = System.currentTimeMillis()
            val range = CalendarContract.Instances.CONTENT_URI.buildUpon()
            android.content.ContentUris.appendId(range, now)
            android.content.ContentUris.appendId(range, now + 24 * 60 * 60_000L)
            val uri = range.build()
            // Calendars the person has hidden, cancelled events and invitations they declined stay
            // off the home screen; the next event that has not started beats one already running
            // (a long block would read "now" for hours). Pre-push review, 2026-12-06.
            val events =
                context.contentResolver
                    .query(
                        uri,
                        arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN),
                        "${CalendarContract.Instances.ALL_DAY} = 0 AND ${CalendarContract.Instances.END} > ? AND " +
                            "${CalendarContract.Instances.VISIBLE} = 1 AND " +
                            "(${CalendarContract.Instances.STATUS} IS NULL OR ${CalendarContract.Instances.STATUS} != ${CalendarContract.Events.STATUS_CANCELED}) AND " +
                            "${CalendarContract.Instances.SELF_ATTENDEE_STATUS} != ${CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED}",
                        arrayOf(now.toString()),
                        "${CalendarContract.Instances.BEGIN} ASC",
                    )?.use { c ->
                        buildList {
                            while (c.moveToNext()) add((c.getString(0)?.takeIf { it.isNotBlank() } ?: "An event") to c.getLong(1))
                        }
                    }.orEmpty()
            val (title, begin) = events.firstOrNull { it.second >= now } ?: events.firstOrNull() ?: return@runCatching null
            NextEvent(
                title = title,
                startsInMinutes = ((begin - now) / 60_000L).coerceAtLeast(0),
                startLabel = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(begin)),
            )
        }.getOrNull()
    }

    fun waiting(): Waiting? {
        if (!SenseConsent.reads(state(Sense.NOTIFICATIONS))) return null
        val counts = HomeNotificationListener.counts.value
        if (counts.isEmpty()) return Waiting(0, emptyList())
        val ordered = counts.entries.sortedByDescending { it.value }
        return Waiting(count = ordered.sumOf { it.value }, apps = ordered.map { labelOf(it.key) })
    }

    private fun usageGranted(): Boolean =
        runCatching {
            val ops = context.getSystemService(AppOpsManager::class.java)
            val mode =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
                } else {
                    @Suppress("DEPRECATION")
                    ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
                }
            mode == AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)

    private fun startOfDay(): Long =
        Calendar
            .getInstance()
            .apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
}

/**
 * The notifications sense: how many notifications are waiting, per app, held in
 * memory only. No title or text is ever read. Runs in `:home`; while the sense is
 * switched off in M1K3 it keeps nothing, even with the system's grant in place.
 */
class HomeNotificationListener : NotificationListenerService() {
    internal fun recount() {
        val on = HomePrefs(this).senseOn(Sense.NOTIFICATIONS)
        if (!on) {
            _counts.value = emptyMap()
            return
        }
        val active: Array<StatusBarNotification> = runCatching { activeNotifications }.getOrNull() ?: emptyArray()
        _counts.value =
            active
                .filter {
                    !it.isOngoing && it.packageName != packageName &&
                        (it.notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY) == 0
                }.groupingBy { it.packageName }
                .eachCount()
    }

    override fun onListenerConnected() {
        live = this
        recount()
    }

    override fun onListenerDisconnected() {
        live = null
        _counts.value = emptyMap()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = recount()

    override fun onNotificationRemoved(sbn: StatusBarNotification?) = recount()

    companion object {
        private val _counts = MutableStateFlow<Map<String, Int>>(emptyMap())

        /** Waiting notifications per package (this process only). */
        val counts: StateFlow<Map<String, Int>> = _counts.asStateFlow()

        @Volatile
        private var live: HomeNotificationListener? = null

        /** Called when the switch changes: a switch-off forgets at once, a switch-on counts now. */
        fun refresh() {
            val service = live
            if (service == null) _counts.value = emptyMap() else service.recount()
        }
    }
}
