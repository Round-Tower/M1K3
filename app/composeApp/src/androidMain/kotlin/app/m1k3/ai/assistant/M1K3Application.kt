package app.m1k3.ai.assistant

import android.app.Application
import android.os.Build
import app.m1k3.ai.assistant.app.AppInitializationManager
import app.m1k3.ai.assistant.app.InitializationResult
import app.m1k3.ai.assistant.app.LoggerAdapter
import app.m1k3.ai.assistant.di.allModules
import app.m1k3.ai.assistant.home.MemorySignals
import app.m1k3.ai.assistant.utils.Logger
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import java.io.File

/**
 * Starts what every M1K3 entry needs, once per process: Koin and the log file.
 * They used to start in MainActivity.onCreate, so a service or a home screen
 * started without it had no Koin, and every single held the first activity.
 *
 * The `:home` process (M1K3 Home, the launcher) starts neither: it draws from
 * the launcher APIs and the shared domain alone, so it comes up fast after any
 * kill and never pays for the database key or the brain.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file; the Koin and log starts moved here from MainActivity).
 * Context: M1K3 Home. A challenger pass: a home started at boot has no MainActivity to start Koin.
 * Confidence: 0.8.
 * Review: Kev + claude-opus-5.5, 2026-12-15 — the person's "Think before answering" switch is read
 * here, before any brain or chat is built, and only counts when Big answers through LiteRT.
 * Confidence 0.6: the rule is tested (ThinkingPolicyTest); this read was not run on a phone.
 */
class M1K3Application : Application() {
    private val logger = Logger.withTag("M1K3Application")

    override fun onCreate() {
        super.onCreate()
        if (isHomeProcess()) return

        // The pixel face for the titles of pages M1K3 writes (ArtifactHouseStyle): a sealed page can load
        // nothing, so the face goes into the page itself, and the app is what holds the file. 30 KB, read once.
        app.m1k3.ai.domain.chat.artifact.ArtifactHouseStyle.pixelFontBase64 =
            runCatching {
                resources.openRawResource(R.font.silkscreen_bold).use { android.util.Base64.encodeToString(it.readBytes(), android.util.Base64.NO_WRAP) }
            }.getOrNull()

        // The person's "Think before answering" switch, read before any brain or chat is built:
        // both read the policy once, when they are made (ThinkingPolicy).
        // Only when Big answers through LiteRT: thinking was measured there, and on llama.cpp it
        // last leaked its reasoning into answers (August 2026).
        val saved = getSharedPreferences("ma_ai_prefs", MODE_PRIVATE)
        app.m1k3.ai.domain.ai.ThinkingPolicy.askedFor =
            saved.getBoolean(app.m1k3.ai.domain.ai.ThinkingPolicy.PREF_KEY, false) &&
            app.m1k3.ai.domain.ai.BigEngineChoice.effective(
                saved.getString(app.m1k3.ai.domain.ai.BrainConfig.BIG_ENGINE_KEY, null),
                app.m1k3.ai.assistant.di.bigEngineMenu(this),
            ) != app.m1k3.ai.domain.ai.BigEngineChoice.LLAMA_CPP

        val koin =
            AppInitializationManager(
                logger = LoggerAdapter(logger),
                koinInitializer = {
                    startKoin {
                        androidContext(this@M1K3Application)
                        modules(allModules)
                    }
                },
            ).initializeKoin()
        if (koin !is InitializationResult.Success) logger.e { "Koin initialization failed" }

        // M1K3's log file (Settings > Logs). Whether to keep one is a saved choice, held in Koin's store.
        runCatching {
            val prefs = org.koin.java.KoinJavaComponent.getKoin().get<app.m1k3.ai.domain.platform.PreferencesStoreInterface>()
            val debug = app.m1k3.ai.assistant.applog.AppLog.isDebugBuild(this)
            app.m1k3.ai.assistant.applog.AppLog.install(
                context = this,
                keep =
                    prefs.getBoolean(
                        app.m1k3.ai.domain.applog.LogSettings.PREF_KEY,
                        app.m1k3.ai.domain.applog.LogSettings.defaultOn(debug),
                    ),
            )
            logger.i { "M1K3 started" }
        }.onFailure { logger.w(it) { "The log file was not started" } }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        MemorySignals.onTrimMemory(level)
    }

    private fun isHomeProcess(): Boolean = processName().endsWith(HOME_PROCESS_SUFFIX)

    private fun processName(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            getProcessName()
        } else {
            runCatching { File("/proc/self/cmdline").readText().trimEnd('\u0000') }.getOrDefault("")
        }

    companion object {
        const val HOME_PROCESS_SUFFIX = ":home"
    }
}
