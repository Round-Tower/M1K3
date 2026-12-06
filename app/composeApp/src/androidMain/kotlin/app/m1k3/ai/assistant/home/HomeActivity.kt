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
        setContent { HomeScreen(catalog, prefs, homePressed, resumed) }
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
