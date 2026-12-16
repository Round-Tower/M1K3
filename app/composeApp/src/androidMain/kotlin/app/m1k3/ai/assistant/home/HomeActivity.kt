package app.m1k3.ai.assistant.home

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import app.m1k3.ai.domain.home.HomeBackdrop

/**
 * M1K3 Home: the launcher. It runs in its own `:home` process with no Koin, no
 * database and no brain, so it draws at once after any kill and Android can
 * take the brain (in the main process) without taking the home screen with it.
 * An ask leaves through [askM1K3] to the app's chat.
 *
 * Back never finishes it (a home has nowhere to go back to); the screen's own
 * back handling folds the field and the app list first.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "we want to deeply integrate M1K3 into my Android device for Christmas".
 * Kev chose it as home himself, from the system's Default home app setting.
 * Confidence: 0.75 (launcher behaviour is a device check).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — the window can let the phone's wallpaper through
 * (Kev: "live wallpaper support (so Cartogram can run also...)"), set before the first frame and
 * again when the backdrop pick changes. Confidence 0.6 until a live wallpaper has run behind it on a Pixel.
 */
class HomeActivity : ComponentActivity() {
    private lateinit var catalog: AppCatalog
    private lateinit var prefs: HomePrefs
    private var homePressed by mutableIntStateOf(0)
    private var resumed by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        // Lowest priority: registered before the screen's own handlers, so it only
        // catches a back press nothing on screen wanted.
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = Unit
            },
        )
        catalog = AppCatalog(this).also { it.start() }
        prefs = HomePrefs(this)
        // The window is see-through from its first frame, and the home paints its own black when
        // the wallpaper is not wanted. Made see-through later, the renderer went on treating it as
        // solid and left stale pixels behind every panel (seen on an emulator, 2026-12-06).
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        showWallpaper(prefs.backdrop() == HomeBackdrop.WALLPAPER)
        setContent { HomeScreen(catalog, prefs, homePressed, resumed, onShowWallpaper = ::showWallpaper) }
    }

    /**
     * Lets the phone's wallpaper (a live one included) show behind the home, or not. Without
     * the flag the system stops drawing the wallpaper, so a live one costs nothing unseen.
     */
    private fun showWallpaper(show: Boolean) {
        val flag = android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER
        if (show) window.addFlags(flag) else window.clearFlags(flag)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Home pressed while the home is in front: fold everything back.
        if (intent.hasCategory(Intent.CATEGORY_HOME)) homePressed++
    }

    override fun onResume() {
        super.onResume()
        resumed++
    }

    override fun onDestroy() {
        catalog.stop()
        super.onDestroy()
    }
}
