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
import app.m1k3.ai.domain.home.DayHeartbeat
import app.m1k3.ai.domain.home.Heartbeat
import app.m1k3.ai.domain.home.NoteSignal
import app.m1k3.ai.domain.home.NotificationTriage
import app.m1k3.ai.domain.home.Place
import app.m1k3.ai.domain.home.Places
import app.m1k3.ai.domain.home.ScreenTime
import app.m1k3.ai.domain.home.Triage
import android.location.LocationManager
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
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — the second pass (Kev: "heartbeat of activity",
 * "notification summaries / classifications", "location"). Usage is read since yesterday began,
 * so the day has a heartbeat and a "this time yesterday"; notifications carry the system's
 * labels (category, conversation, importance) and still no words; a fourth sense reads the
 * phone's approximate place, used on the spot and kept only as a name Kev types. Confidence 0.65:
 * the place reader has only seen an emulator.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — the pre-push review: the notification listener
 * counts off the main thread and a few times a second at most; a place reading is asked for only
 * when the last is over ten minutes old, is cancellable, and goes stale after 45 minutes (was six
 * hours); the screen-time total an ask carries is the heartbeat's. Confidence 0.65, unchanged.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 (third pass) — two senses that look around when
 * asked, Nearby (Bluetooth) and Network, live in HomeAround; here they only join the switches
 * and grants. Confidence unchanged.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — the Place sense asks for precise location (Kev:
 * "Yes on using precise location"; the person may still answer "Approximate", and either reads).
 * `Here` carries the reading's own accuracy and the place it resolved to, and a precise reading
 * goes off after three minutes where an approximate one lasts ten. Confidence 0.6: seen on the
 * emulator with set positions; no phone has walked it.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 (the pre-push review) — the surest of the phone's
 * recent readings is used, not merely the newest, and with precise readings the blended provider
 * is asked first: a network fix good to 300 m had been taken over a satellite one seconds older.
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
    /** The two senses that look around when asked (HomeAround). */
    val around = AroundReader(context)

    fun state(sense: Sense): SenseState = SenseConsent.state(prefs.senseOn(sense), granted(sense))

    /** A sense this phone can not have is not offered at all. */
    fun available(sense: Sense): Boolean = sense != Sense.NEARBY || around.bluetoothAvailable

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

            // Either will do: the person may answer the prompt "Approximate", and the sense still reads.
            Sense.PLACE -> {
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                    preciseAllowed()
            }

            Sense.NEARBY -> {
                around.bluetoothGranted()
            }

            // Asking the local network who is there needs no grant of its own: the switch is the consent.
            Sense.NETWORK -> {
                true
            }
        }

    /** Whether the phone gives M1K3 precise readings (the person chose "Precise" for the Place sense). */
    fun preciseAllowed(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** The runtime permissions [sense] is granted by, for the senses that have any. */
    fun permissionsFor(sense: Sense): List<String> =
        when (sense) {
            Sense.CALENDAR -> listOf(Manifest.permission.READ_CALENDAR)
            // Both, as Android requires of a request for the precise one; its prompt offers "Approximate" too.
            Sense.PLACE -> listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            Sense.NEARBY -> AroundReader.BLUETOOTH_PERMISSIONS
            Sense.USAGE, Sense.NOTIFICATIONS, Sense.NETWORK -> emptyList()
        }

    /** The system screen where [sense] is granted (calendar and place are runtime prompts instead: null). */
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

            Sense.CALENDAR, Sense.PLACE, Sense.NEARBY, Sense.NETWORK -> {
                null
            }
        }?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Today's usage: the pulse's summary, the minutes per package that rank the app list, and the heartbeat. */
    data class UsageToday(
        val screenTime: ScreenTime,
        val minutesByPackage: Map<String, Long>,
        val heartbeat: Heartbeat,
        /** Screen minutes by this time yesterday, or null when yesterday has no record. */
        val yesterdayByNowMinutes: Int?,
        /** The day's most used apps by name, with their minutes. */
        val topApps: List<Pair<String, Int>>,
    )

    /** One read of the usage events since yesterday began (null while the sense is off). */
    fun usageToday(): UsageToday? {
        if (!SenseConsent.reads(state(Sense.USAGE))) return null
        return runCatching {
            val usm = context.getSystemService(UsageStatsManager::class.java)
            val start = startOfDay()
            val yesterdayStart = startOfDay(daysAgo = 1)
            val now = System.currentTimeMillis()
            val list = ArrayList<UsageEvent>()
            val unlocks = ArrayList<Long>()
            val events = usm.queryEvents(yesterdayStart, now)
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

                    // The lock screen went away: the phone was picked up.
                    UsageEvents.Event.KEYGUARD_HIDDEN -> {
                        unlocks += e.timeStamp
                    }

                    UsageEvents.Event.SCREEN_NON_INTERACTIVE, UsageEvents.Event.DEVICE_SHUTDOWN -> {
                        list += UsageEvent("", null, resumed = false, atMs = e.timeStamp, screenOff = true)
                    }
                }
            }
            // A home screen is in front between everything else: its time would top every day.
            // That goes for this one and for any other launcher on the phone.
            val homes = homePackages()
            val ignore: (UsageEvent) -> Boolean = { it.className == HomeActivity::class.java.name || (it.app in homes && it.app != context.packageName) }
            val spans = ScreenTimeTally.spans(list, start, now, ignore)
            val tally = ScreenTimeTally.byApp(spans)
            // The same clock time yesterday, read from the same events.
            val thenNow = now - (start - yesterdayStart)
            val before = ScreenTimeTally.spans(list.filter { it.atMs <= thenNow }, yesterdayStart, thenNow, ignore)
            val beat = DayHeartbeat.of(spans, unlocks, start, now)
            UsageToday(
                screenTime =
                    ScreenTime(
                        // One total for the home and for an ask: the heartbeat's (set just below).
                        totalMinutes = beat.totalMinutes.toLong(),
                        topApps = tally.filter { it.second >= 60_000L }.take(3).map { labelOf(it.first) },
                    ),
                minutesByPackage = tally.associate { it.first to it.second / 60_000L },
                heartbeat = beat,
                yesterdayByNowMinutes = if (before.isEmpty()) null else DayHeartbeat.of(before, emptyList(), yesterdayStart, thenNow).totalMinutes,
                topApps = tally.filter { it.second >= 60_000L }.take(5).map { labelOf(it.first) to (it.second / 60_000L).toInt() },
            )
        }.getOrNull()
    }

    /** The app's own name (the package label), not one of its launcher entries: a debug build's
     *  LeakCanary entry shares M1K3's package and was read as "Leaks". */
    fun labelOf(pkg: String): String =
        runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg.substringAfterLast('.'))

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

    /** The waiting notifications sorted by kind, with apps by name (null while the sense is off). */
    fun triage(): Triage? {
        if (!SenseConsent.reads(state(Sense.NOTIFICATIONS))) return null
        return NotificationTriage.sort(HomeNotificationListener.notes.value.map { it.copy(app = labelOf(it.app)) })
    }

    /** Waiting notifications per package, for the dots on app icons. */
    fun badges(): Map<String, Int> =
        if (!SenseConsent.reads(state(Sense.NOTIFICATIONS))) {
            emptyMap()
        } else {
            HomeNotificationListener.notes.value
                .groupingBy { it.app }
                .eachCount()
        }

    /**
     * Where the phone is: a place Kev named ([place]), or an unnamed cell. [accuracyMetres] is the
     * reading's own word on how sure it is (about 2,000 for an approximate one); null when it gave none.
     */
    data class Here(
        val id: String,
        val name: String?,
        val lat: Double,
        val lon: Double,
        val accuracyMetres: Double? = null,
        val place: Place? = null,
    )

    /**
     * The place the phone was last seen at (null while the sense is off, or with no recent
     * reading). Precise when the person allowed it, approximate otherwise; the reading is used
     * here and not kept. Of the phone's recent readings the surest is used (Places.surest): the
     * newest alone is often a network fix that lands seconds after a far better one.
     */
    @android.annotation.SuppressLint("MissingPermission")
    fun here(): Here? {
        if (!SenseConsent.reads(state(Sense.PLACE))) return null
        return runCatching {
            val lm = context.getSystemService(LocationManager::class.java)
            val now = System.currentTimeMillis()
            val fixes = lm.getProviders(true).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            val pick =
                Places.surest(
                    fixes.map { Places.Reading(ageMs = now - it.time, accuracyMetres = if (it.hasAccuracy()) it.accuracy.toDouble() else null) },
                    withinMs = PLACE_SAME_MOMENT_MS,
                ) ?: return@runCatching null
            val fix = fixes[pick]
            if (now - fix.time > PLACE_STALE_MS) return@runCatching null
            val named = prefs.places()
            val accuracy = if (fix.hasAccuracy()) fix.accuracy.toDouble() else null
            val id = Places.resolve(fix.latitude, fix.longitude, named, accuracy)
            val place = named.firstOrNull { it.id == id }
            Here(id, place?.name, fix.latitude, fix.longitude, accuracy, place)
        }.getOrNull()
    }

    /**
     * Asks the phone for one reading (precise when the person allowed it), then calls [onFix]. A no-op while the sense is
     * off, and while the last reading is recent: a home screen is returned to all day, and each
     * request can wake a radio. Returns the request, to cancel when the screen leaves.
     */
    @android.annotation.SuppressLint("MissingPermission")
    fun freshenPlace(onFix: () -> Unit): android.os.CancellationSignal? {
        if (!SenseConsent.reads(state(Sense.PLACE)) || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return runCatching {
            val lm = context.getSystemService(LocationManager::class.java)
            val newest = lm.getProviders(true).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxOfOrNull { it.time } ?: 0L
            // Precise places are a street apart, so a reading goes off sooner: ten minutes old, the
            // home would still say the place just left.
            val fresh = if (preciseAllowed()) PLACE_FRESH_PRECISE_MS else PLACE_FRESH_MS
            if (System.currentTimeMillis() - newest < fresh) return@runCatching null
            // With precise readings the blended provider comes first: the network's own fix is often
            // good only to a few hundred metres indoors, and a pinned place reaches no further than that.
            val order =
                if (preciseAllowed()) {
                    listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
                } else {
                    listOf(LocationManager.NETWORK_PROVIDER, "fused", LocationManager.GPS_PROVIDER)
                }
            val provider = order.firstOrNull { lm.isProviderEnabled(it) } ?: return@runCatching null
            val signal = android.os.CancellationSignal()
            lm.getCurrentLocation(provider, signal, context.mainExecutor) { onFix() }
            signal
        }.getOrNull()
    }

    private fun homePackages(): Set<String> =
        runCatching {
            context.packageManager
                .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
                .map { it.activityInfo.packageName }
                .toSet()
        }.getOrDefault(emptySet())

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

    private fun startOfDay(daysAgo: Int = 0): Long =
        Calendar
            .getInstance()
            .apply {
                add(Calendar.DAY_OF_YEAR, -daysAgo)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
}

/**
 * The notifications sense: what is waiting, as the labels the system already carries (the app,
 * the category, whether it is a conversation, the channel's importance), held in memory only.
 * No title or text is ever read. Runs in `:home`; while the sense is switched off in M1K3 it
 * keeps nothing, even with the system's grant in place.
 */
class HomeNotificationListener : NotificationListenerService() {
    /**
     * Counts again soon, off the main thread (this process's main thread is the home screen's),
     * and at most a few times a second however fast notifications arrive.
     */
    internal fun recount() {
        if (scheduled.compareAndSet(false, true)) {
            worker.postDelayed({
                scheduled.set(false)
                runCatching { countNow() }
            }, RECOUNT_DELAY_MS)
        }
    }

    private fun countNow() {
        val on = HomePrefs(this).senseOn(Sense.NOTIFICATIONS)
        if (!on) {
            _notes.value = emptyList()
            return
        }
        val active: Array<StatusBarNotification> = runCatching { activeNotifications }.getOrNull() ?: emptyArray()
        val ranking = runCatching { currentRanking }.getOrNull()
        val rank = Ranking()
        _notes.value =
            active
                .filter {
                    !it.isOngoing && it.packageName != packageName &&
                        (it.notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY) == 0
                }.map { sbn ->
                    val ranked = ranking?.getRanking(sbn.key, rank) == true
                    NoteSignal(
                        app = sbn.packageName,
                        category = sbn.notification.category,
                        conversation = ranked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && rank.isConversation,
                        importance = if (ranked) rank.importance else DEFAULT_IMPORTANCE,
                    )
                }
    }

    override fun onListenerConnected() {
        live = this
        recount()
    }

    override fun onListenerDisconnected() {
        live = null
        _notes.value = emptyList()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = recount()

    override fun onNotificationRemoved(sbn: StatusBarNotification?) = recount()

    override fun onNotificationRankingUpdate(rankingMap: RankingMap?) = recount()

    companion object {
        private const val DEFAULT_IMPORTANCE = 3
        private const val RECOUNT_DELAY_MS = 200L
        private val scheduled = java.util.concurrent.atomic.AtomicBoolean(false)
        private val worker by lazy {
            android.os.Handler(
                android.os
                    .HandlerThread("home-notes")
                    .apply { start() }
                    .looper,
            )
        }
        private val _notes = MutableStateFlow<List<NoteSignal>>(emptyList())

        /** The waiting notifications' labels, by package (this process only). */
        val notes: StateFlow<List<NoteSignal>> = _notes.asStateFlow()

        @Volatile
        private var live: HomeNotificationListener? = null

        /** Called when the switch changes: a switch-off forgets at once, a switch-on counts now. */
        fun refresh() {
            val service = live
            // A switch-off forgets now, not after the next count.
            if (service == null || !HomePrefs(service).senseOn(Sense.NOTIFICATIONS)) _notes.value = emptyList() else service.recount()
        }
    }
}

/** A reading older than this says nothing about where the phone is now (six hours until the pre-push review). */
private const val PLACE_STALE_MS = 45 * 60_000L

/** A reading newer than this is not asked for again. */
private const val PLACE_FRESH_MS = 10 * 60_000L

/**
 * The same, when readings are precise. A first guess (2026-12-07): the home asks only when it is
 * opened, so this is at most one request every three minutes of use; what that costs the
 * battery is not measured.
 */
private const val PLACE_FRESH_PRECISE_MS = 3 * 60_000L

/** Readings this close in time are of the same moment: the surest of them is the one to use. */
private const val PLACE_SAME_MOMENT_MS = 2 * 60_000L
