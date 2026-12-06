package app.m1k3.ai.assistant.home

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import app.m1k3.ai.domain.home.AppEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** An app M1K3 Home can open: the shared [entry] plus what Android needs to start it. */
data class LaunchableApp(
    val entry: AppEntry,
    val component: ComponentName,
    val user: UserHandle,
)

/**
 * The phone's launchable apps, from [LauncherApps] (a launcher's own API; the
 * manifest's `<queries>` for MAIN/LAUNCHER makes them visible, with no
 * QUERY_ALL_PACKAGES). Kept current by the platform's package callback.
 *
 * Icons are the monochrome layer of an adaptive icon, tinted ink, where the app
 * ships one (Android 13+), so the home reads as one quiet surface; otherwise the
 * app's own icon.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: M1K3 Home, the launcher jam. The main user only: work-profile apps are out of scope.
 * Confidence: 0.8.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — [launch] takes the icon's place on screen and an
 * opening animation, so an app opens out of its icon. Confidence unchanged.
 */
class AppCatalog(
    private val context: Context,
) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val user = Process.myUserHandle()
    private val _apps = MutableStateFlow<List<LaunchableApp>>(emptyList())
    val apps: StateFlow<List<LaunchableApp>> = _apps.asStateFlow()

    // Written on the main thread by refresh(), read on IO by icon().
    private val infos = java.util.concurrent.ConcurrentHashMap<String, LauncherActivityInfo>()
    private val icons = LruCache<String, ImageBitmap>(512)

    private val callback =
        object : LauncherApps.Callback() {
            override fun onPackageRemoved(
                packageName: String,
                user: UserHandle,
            ) = refresh()

            override fun onPackageAdded(
                packageName: String,
                user: UserHandle,
            ) = refresh()

            override fun onPackageChanged(
                packageName: String,
                user: UserHandle,
            ) = refresh()

            override fun onPackagesAvailable(
                packageNames: Array<out String>,
                user: UserHandle,
                replacing: Boolean,
            ) = refresh()

            override fun onPackagesUnavailable(
                packageNames: Array<out String>,
                user: UserHandle,
                replacing: Boolean,
            ) = refresh()
        }

    fun start() {
        refresh()
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
    }

    fun stop() {
        launcherApps.unregisterCallback(callback)
    }

    fun refresh() {
        val list = runCatching { launcherApps.getActivityList(null, user) }.getOrDefault(emptyList())
        infos.clear()
        icons.evictAll()
        _apps.value =
            list
                .map { info ->
                    val key = info.componentName.flattenToShortString()
                    infos[key] = info
                    LaunchableApp(AppEntry(label = info.label.toString(), key = key), info.componentName, info.user)
                }.sortedBy { it.entry.label.lowercase() }
    }

    /** The app's icon at [sizePx], cached. Call off the main thread the first time. */
    fun icon(
        app: LaunchableApp,
        sizePx: Int,
        tint: Int,
        plate: Int = Color.TRANSPARENT,
    ): ImageBitmap? {
        // Keyed by its colours too: the home changes palette with its backdrop.
        val cacheKey = "${app.entry.key}|$tint|$plate"
        icons.get(cacheKey)?.let { return it }
        val info = infos[app.entry.key] ?: return null
        val drawable = runCatching { info.getIcon(context.resources.displayMetrics.densityDpi) }.getOrNull() ?: return null
        val bitmap =
            runCatching { quiet(drawable, tint, plate).toBitmap(sizePx, sizePx).asImageBitmap() }.getOrNull() ?: return null
        icons.put(cacheKey, bitmap)
        return bitmap
    }

    private fun quiet(
        drawable: Drawable,
        tint: Int,
        plate: Int,
    ): Drawable {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || drawable !is AdaptiveIconDrawable) return drawable
        val mono = drawable.monochrome ?: return drawable
        return AdaptiveIconDrawable(ColorDrawable(plate), mono.mutate().apply { setTint(tint) })
    }

    /** Opens [app]. [from] is its icon's place on screen and [options] the opening animation, if any. */
    fun launch(
        app: LaunchableApp,
        from: android.graphics.Rect? = null,
        options: android.os.Bundle? = null,
    ) {
        launcherApps.startMainActivity(app.component, app.user, from, options)
    }

    fun openAppInfo(app: LaunchableApp) {
        launcherApps.startAppDetailsActivity(app.component, app.user, null, null)
    }
}
