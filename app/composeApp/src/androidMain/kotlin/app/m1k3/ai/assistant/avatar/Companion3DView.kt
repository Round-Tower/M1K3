package app.m1k3.ai.assistant.avatar

import android.opengl.Matrix
import android.view.Choreographer
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.m1k3.ai.assistant.utils.Logger
import com.google.android.filament.ColorGrading
import com.google.android.filament.View
import com.google.android.filament.android.UiHelper
import com.google.android.filament.utils.ModelViewer
import com.google.android.filament.utils.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer

private val logger = Logger.withTag("Companion3DView")

/**
 * The 3D Phosphor Fox, rendered with Filament core (not SceneView — cut in the
 * reduction, and stuck at 2.3.0 against this Kotlin 2.4.10 / CMP 1.11.1
 * toolchain). Loads the baked wire glb (cream, graded to white here) from
 * `assets/companions/fox.glb` — a dark body plus an *emissive* triangle
 * lattice, so the wire self-illuminates against the charcoal even with no
 * scene lighting. Bloom turns that emission into a phosphor glow; the
 * [CrtOverlay] laid on top adds the scanlines, vignette and flicker.
 *
 * Rendered into a [TextureView] (not a z-on-top SurfaceView) so it composits
 * inside the view hierarchy — the [CrtOverlay] Compose layer draws *over* it.
 * Transparent (isOpaque=false swapchain + alpha-0 clear + no skybox) so it
 * floats over the charcoal. The fox renders STATIC (the CRT overlay carries the
 * motion) — a self-spin about the root swung it out of frame, and the Khronos
 * clips carry root motion that walks it off-frame.
 *
 * Robustness (per review):
 *  - The ~950 KB glb is read on [Dispatchers.IO], not the main thread, then
 *    handed to Filament on the main thread.
 *  - Any attach/load failure fires [onFailure] so the hero can fall back to the
 *    2D face instead of stranding the user on an empty CRT.
 *  - The Choreographer render loop pauses on `ON_PAUSE` and resumes on
 *    `ON_RESUME`, so it never burns GPU (or renders to a torn-down surface)
 *    while the app is backgrounded.
 *
 * ⚠️ Only ever mounted behind [Companion3DPolicy] (brain resident + memory
 * headroom) — Filament co-initialising with the LLM once OOM'd an 8 GB device.
 *
 * MurphySig: kev+claude-opus-4-8 / confidence 0.78 / 2026-08-24
 * Prior: companion-fox-3d-plan.md; SharedModelCache.kt (SceneView era).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-04 — two changes. (1) The app crashed
 * whenever the fox left the screen: Filament 1.75's ModelViewer destroys itself
 * when its view detaches, and the holder destroyed it a second time. The detach
 * now owns the teardown. Seen on the emulator; the fix is a launch check, there
 * is no unit test for a native double free. (2) The amber grade became white
 * phosphor, as on the iPhone app. (3) The fox drew into a 0 by 0 viewport when
 * the surface beat the model read; the viewer now attaches before the surface
 * exists. Confidence 0.7: (1) is read off Filament's bytecode and one crash
 * log, (3) off a logged viewport on the Pixel 9a.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-04 (later, from the code review) —
 * teardown no longer hangs off the lifecycle owner, the loop does not start
 * behind a paused screen, and the unreachable setDesiredSize branch is gone.
 * Known and left: if a still-composed view were ever detached and attached
 * again (a pager, movable content; nothing does today) the fox would stay
 * blank and the 2D face would not take over. Confidence unchanged.
 */
@Composable
fun Companion3DView(
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    onFailure: () -> Unit = {},
) {
    val holder = remember { FoxSceneHolder() }
    // Behind a chat that is being read or written the picture holds still: the
    // loop drops to a few frames a second and leaves the cores to the brain.
    androidx.compose.runtime.SideEffect { holder.frameStride = if (animate) 1 else IDLE_FRAME_STRIDE }
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    AndroidView(
        modifier = modifier,
        factory = { context ->
            TextureView(context).also { textureView ->
                textureView.isOpaque = false
                // Attach now, before the view has a surface, so Filament hears the
                // surface arrive with its real size. Only the model waits for the read.
                val attached =
                    runCatching { holder.attach(textureView) }
                        .onFailure { logger.e(it) { "fox attach failed" } }
                        .isSuccess
                if (!attached) {
                    onFailure()
                    return@also
                }
                scope.launch {
                    val bytes =
                        withContext(Dispatchers.IO) {
                            runCatching {
                                context.assets.open("companions/fox.glb").use { it.readBytes() }
                            }.getOrNull()
                        }
                    if (bytes == null) {
                        logger.e { "fox.glb read failed" }
                        onFailure()
                        return@launch
                    }
                    // Back on the main thread — Filament wants the GL thread.
                    val ok =
                        runCatching {
                            holder.load(bytes)
                            // Not behind a system sheet or a paused screen: the
                            // lifecycle observer starts the loop on the next resume.
                            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                                holder.resume()
                            }
                        }.onFailure { logger.e(it) { "fox load failed" } }.isSuccess
                    if (!ok) onFailure()
                }
            }
        },
    )

    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> holder.pause()
                    Lifecycle.Event.ON_RESUME -> holder.resume()
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // Teardown belongs to this composable leaving, not to the lifecycle owner
    // changing under a view that is still on screen.
    DisposableEffect(Unit) {
        onDispose { holder.destroy() }
    }
}

/**
 * Owns the Filament [ModelViewer], the Choreographer loop and teardown. Kept
 * off the composable so its imperative lifecycle is explicit and disposable.
 * Every method runs on the main thread (Choreographer callbacks, Compose
 * lifecycle events, and the post-IO continuation are all main-thread), so the
 * flags need no synchronisation.
 */
/** Where ModelViewer puts the fitted model: its default object position, 4 units in front of the camera. */
private const val OBJECT_Z = -4f

/** The fox stands three-quarters on to the viewer. */
private const val YAW_DEGREES = 38f

/** ModelViewer's default lens is 28 mm; 62 brings the fox to about twice the size. */
private const val FOCAL_LENGTH_MM = 62f

/** One drawn frame in fifteen while the face holds still: about four a second at 60 Hz. */
private const val IDLE_FRAME_STRIDE = 15

private class FoxSceneHolder {
    private var modelViewer: ModelViewer? = null
    private var choreographer: Choreographer? = null
    private var frameCallback: Choreographer.FrameCallback? = null
    private var loaded = false
    private var running = false
    private var destroyed = false
    private var frameCount = 0L

    /** Draw every Nth display frame: 1 is every frame. */
    var frameStride = 1

    // ModelViewer destroys ITSELF when its view leaves the window (its own
    // detach listener calls destroy()). Once the view has been in a window,
    // that listener owns the native teardown, and a second destroy() from here
    // is a use-after-free in gltfio (SIGSEGV in ResourceLoader::asyncCancelLoad,
    // seen 2026-12-04 on the first sent message, when the hero left the chat).
    private var everInWindow = false

    fun attach(textureView: TextureView) {
        if (destroyed) return
        val helper =
            UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK).apply {
                isOpaque = false
                // No setDesiredSize: this helper must attach BEFORE the view has a
                // surface (the factory does that), so that Filament hears the real
                // size arrive. Attached after, it sizes the viewport from its unset
                // "desired size", 0 by 0: a fox drawn into nothing (Pixel 9a,
                // 2026-12-04: 2 renderables in the scene, viewport 0x0).
            }
        val viewer = ModelViewer(textureView = textureView, uiHelper = helper)
        modelViewer = viewer
        everInWindow = textureView.isAttachedToWindow
        // Registered after ModelViewer's own listener, so it runs after it: by
        // then the engine is gone, and nothing here may touch the viewer again.
        textureView.addOnAttachStateChangeListener(
            object : android.view.View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: android.view.View) {
                    everInWindow = true
                }

                override fun onViewDetachedFromWindow(v: android.view.View) {
                    stopForGood()
                }
            },
        )

        // Float over the charcoal: no skybox, translucent blend, alpha-0 clear.
        viewer.scene.skybox = null
        viewer.view.blendMode = View.BlendMode.TRANSLUCENT
        viewer.renderer.clearOptions =
            viewer.renderer.clearOptions.apply {
                // Default clearColor is already transparent black {0,0,0,0};
                // just enable the clear so the tube shows through.
                clear = true
            }

        // Bloom turns the emissive wire into a phosphor glow.
        viewer.view.bloomOptions =
            viewer.view.bloomOptions.apply {
                enabled = true
                strength = 0.55f
            }

        // The default camera is f/16 daylight — far too dark for an
        // emissive-only model. Open up (f/1, 1/5 s, ISO 100) so the wire glows
        // and crosses the bloom threshold without the whole body burning out.
        viewer.camera.setExposure(1.0f, 0.2f, 100.0f)

        // White phosphor, as on the iPhone app (a white lattice on black). The
        // baked wire is cream, so the picture is mixed down to its own
        // luminance in-Filament: a Compose overlay can't tint a separate render
        // surface. (This was an amber grade until 2026-12-04.)
        val luminance = floatArrayOf(0.2126f, 0.7152f, 0.0722f)
        viewer.view.colorGrading =
            ColorGrading
                .Builder()
                .channelMixer(luminance, luminance, luminance)
                .build(viewer.engine)

        choreographer = Choreographer.getInstance()
        frameCallback =
            object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    if (destroyed || !running) return
                    frameCount += 1
                    if (frameCount % frameStride.coerceAtLeast(1) == 0L) {
                        modelViewer?.render(frameTimeNanos)
                    }
                    choreographer?.postFrameCallback(this)
                }
            }
    }

    fun load(glb: ByteArray) {
        val mv = modelViewer ?: return
        if (destroyed) return
        mv.loadModelGlb(ByteBuffer.wrap(glb))
        mv.transformToUnitCube()
        turnAboutCentre(mv, YAW_DEGREES)
        // Closer: the face is the chat's backdrop now, not a 180 dp hero.
        mv.cameraFocalLength = FOCAL_LENGTH_MM
        loaded = true
    }

    /**
     * A fixed three-quarter turn, about the centre of the unit cube the model
     * was fitted to (ModelViewer's object position), not about the model's own
     * root: the Khronos Fox's pivot is not its centre, and a turn about the
     * root swings it out of frame (the 2026-08 "invisible fox").
     */
    private fun turnAboutCentre(
        mv: ModelViewer,
        degrees: Float,
    ) {
        val root = mv.asset?.root ?: return
        val transforms = mv.engine.transformManager
        val instance = transforms.getInstance(root)
        val fitted = FloatArray(16)
        transforms.getTransform(instance, fitted)
        val turn = FloatArray(16)
        Matrix.setIdentityM(turn, 0)
        Matrix.translateM(turn, 0, 0f, 0f, OBJECT_Z)
        Matrix.rotateM(turn, 0, degrees, 0f, 1f, 0f)
        Matrix.translateM(turn, 0, 0f, 0f, -OBJECT_Z)
        val turned = FloatArray(16)
        Matrix.multiplyMM(turned, 0, turn, 0, fitted, 0)
        transforms.setTransform(instance, turned)
    }

    /** Start (or resume) the render loop — no-op unless attached + loaded. */
    fun resume() {
        if (destroyed || running || !loaded) return
        val cb = frameCallback ?: return
        running = true
        choreographer?.postFrameCallback(cb)
    }

    /** Stop rendering while backgrounded; safe to call repeatedly. */
    fun pause() {
        running = false
        frameCallback?.let { choreographer?.removeFrameCallback(it) }
    }

    /**
     * The composable is gone. If the view was ever in a window, ModelViewer's
     * detach listener has destroyed the engine (or will, when the view leaves);
     * only a viewer whose view never reached a window is destroyed from here.
     */
    fun destroy() {
        if (destroyed) return
        val viewer = modelViewer
        val ownsTeardown = !everInWindow
        stopForGood()
        if (ownsTeardown) {
            runCatching { viewer?.destroy() }
                .onFailure { logger.e(it) { "ModelViewer destroy failed" } }
        }
    }

    /** Stop the loop and drop the viewer without touching its native side. */
    private fun stopForGood() {
        destroyed = true
        running = false
        frameCallback?.let { choreographer?.removeFrameCallback(it) }
        frameCallback = null
        choreographer = null
        modelViewer = null
    }

    companion object {
        init {
            // Loads filament-jni + gltfio-jni + filament-utils-jni once.
            Utils.init()
        }
    }
}
