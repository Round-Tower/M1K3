package app.m1k3.ai.assistant.home

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import app.m1k3.ai.assistant.avatar.animationsOff
import app.m1k3.ai.assistant.avatar.powerSaving
import app.m1k3.ai.domain.avatar.LifeField
import app.m1k3.ai.domain.avatar.LifeMood
import app.m1k3.ai.domain.avatar.LifePatterns
import app.m1k3.ai.domain.avatar.LifeRun
import kotlin.math.ceil
import kotlin.random.Random

/**
 * M1K3's Life as a live wallpaper, so the phone can wear it on its lock screen (or behind any
 * home): Conway's Game of Life in dim pixels, starting from M1K3's face. Woken after a while
 * away, it starts again from the face, holds it a moment, and lets it dissolve.
 *
 * It ticks twice a second and only while the system says it is on screen; in battery saver or
 * with animations off it holds still. It reads nothing: no sense, no setting, no data of Kev's
 * is drawn where a locked phone shows it. It runs in the home's light process.
 *
 * The rules and tempo are LifeField, LifeRun and LifeMood (unit-tested); this only ticks and draws.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file; the drawing follows LifeBackdrop, Kev + claude-fable-5.2, 2026-12-04).
 * Context: Kev, 2026-12-06: "then lets also visit lock screen functionality". A wallpaper is the
 * one lock-screen surface an app can own outright, and the one that can show nothing private.
 * Confidence: 0.5 (seen as a wallpaper on an emulator; the lock screen, the always-on display
 * and a day's battery are Pixel checks).
 */
class LifeWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = LifeEngine()

    private inner class LifeEngine : Engine() {
        private val handler = Handler(Looper.getMainLooper())
        private val paint = Paint()
        private val random = Random(SystemClock.elapsedRealtime())
        private var run: LifeRun? = null
        private var rows = 1
        private var cell = 1f
        private var hiddenAtMs = 0L
        private val beat =
            object : Runnable {
                override fun run() {
                    this@LifeEngine.run = this@LifeEngine.run?.advance(LifeMood.REST, random)
                    draw()
                    handler.postDelayed(this, PERIOD_MS)
                }
            }

        override fun onSurfaceChanged(
            holder: SurfaceHolder,
            format: Int,
            width: Int,
            height: Int,
        ) {
            super.onSurfaceChanged(holder, format, width, height)
            if (width <= 0 || height <= 0) return
            cell = width / COLUMNS.toFloat()
            rows = ceil(height / cell).toInt().coerceAtLeast(1)
            run = LifeRun(LifeField.opening(COLUMNS, rows))
            draw()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            handler.removeCallbacks(beat)
            if (!visible) {
                hiddenAtMs = SystemClock.elapsedRealtime()
                return
            }
            if (hiddenAtMs != 0L && SystemClock.elapsedRealtime() - hiddenAtMs > FRESH_START_MS) {
                run = LifeRun(LifeField.opening(COLUMNS, rows))
            }
            draw()
            val still = powerSaving(this@LifeWallpaperService) || animationsOff(this@LifeWallpaperService)
            // The face it starts from is worth a look before it dissolves.
            if (!still) handler.postDelayed(beat, if (run?.generation == 0) OPENING_HOLD_MS else PERIOD_MS)
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            handler.removeCallbacks(beat)
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            handler.removeCallbacks(beat)
            super.onDestroy()
        }

        /** A tap on the wallpaper (where the launcher passes taps on) drops a glider there. */
        override fun onCommand(
            action: String?,
            x: Int,
            y: Int,
            z: Int,
            extras: Bundle?,
            resultRequested: Boolean,
        ): Bundle? {
            if (action == WallpaperManager.COMMAND_TAP) {
                val now = run
                if (now != null) {
                    run = now.copy(field = now.field.stamped(LifePatterns.glider, (x / cell).toInt() - 1, (y / cell).toInt() - 1))
                    draw()
                }
            }
            return null
        }

        /** Black, so the system draws its lock-screen clock and icons light. */
        override fun onComputeColors(): WallpaperColors = WallpaperColors(Color.valueOf(Color.BLACK), null, null)

        private fun draw() {
            val now = run ?: return
            val holder = surfaceHolder
            val canvas = runCatching { holder.lockCanvas() }.getOrNull() ?: return
            try {
                canvas.drawColor(Color.BLACK)
                val gap = cell * GAP_FRACTION
                val alive = (LifeMood.REST.brightness * GLOW * 255).toInt().coerceIn(0, 255)
                val dying = (alive * AFTERGLOW).toInt()
                for (row in 0 until rows) {
                    for (col in 0 until COLUMNS) {
                        paint.color =
                            when {
                                now.field.isAlive(col, row) -> Color.argb(alive, 255, 255, 255)
                                now.justDied(col, row) -> Color.argb(dying, 255, 255, 255)
                                else -> continue
                            }
                        val left = col * cell + gap / 2
                        val top = row * cell + gap / 2
                        canvas.drawRect(left, top, left + cell - gap, top + cell - gap, paint)
                    }
                }
            } finally {
                runCatching { holder.unlockCanvasAndPost(canvas) }
            }
        }
    }

    private companion object {
        /** As LifeBackdrop: 27 cells across, a thin dark line between them, a moment of afterglow. */
        const val COLUMNS = 27
        const val GAP_FRACTION = 0.14f
        const val AFTERGLOW = 0.35f
        const val OPENING_HOLD_MS = 1_200L
        const val PERIOD_MS = 500L

        /** Nothing but a clock sits over a wallpaper, so it can glow more than the field behind a chat. */
        const val GLOW = 2.4f

        /** Out of sight for this long, the field starts again from the face. */
        const val FRESH_START_MS = 10 * 60_000L
    }
}
