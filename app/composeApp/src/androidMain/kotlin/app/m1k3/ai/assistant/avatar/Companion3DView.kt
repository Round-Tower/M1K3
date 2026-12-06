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
import app.m1k3.ai.domain.avatar.FoxChoreography
import app.m1k3.ai.domain.avatar.FoxClip
import app.m1k3.ai.domain.avatar.FoxClock
import app.m1k3.ai.domain.avatar.FoxFrames
import app.m1k3.ai.domain.avatar.FoxRender
import app.m1k3.ai.domain.avatar.LifeMood
import com.google.android.filament.ColorGrading
import com.google.android.filament.View
import com.google.android.filament.android.UiHelper
import com.google.android.filament.utils.Manipulator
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
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 — Kev: "the fox is still not running
 * smoothly on my pixel". Two things, read off Filament 1.81's bytecode and measured on
 * the emulator. ModelViewer plays the model's FIRST clip on its own clock by default
 * (autoPlayAnimations), and the first clip in fox.glb is Run; and behind a conversation
 * the loop drew one display frame in fifteen, so the fox ran at about four frames a
 * second. Now the clip follows what M1K3 is doing ([FoxClip], the Apple apps' Survey /
 * Walk), on the fox's own clock ([FoxClock]) that stops when the face is still, and a
 * still fox draws the few frames it takes to settle and then none ([FoxFrames]): the
 * view keeps its last picture. The "STATIC" note above was not true of this Filament.
 * Confidence 0.7: measured on an emulator, where the fox itself did not appear before
 * or after this change (a host-GPU matter, unexplained); smoothness is Kev's eye on the Pixel.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 (later) — Kev: "Is there no way to optimize the
 * fox in?" The fox now draws a quarter of the pixels (Filament's dynamic resolution fixed at
 * half scale), with a smaller, shallower bloom and no anti-aliasing ([FoxRender]): the CRT
 * skin pixelates it anyway, and Big shares the GPU. The memory gate is unchanged until its
 * cost is measured on the Pixel. Confidence 0.65: unseen on a device yet.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 (later still) — Kev: "max the fox rotatable" and "can you
 * add more animations pal? Like sit, and lay down?" The view takes what M1K3 is doing ([LifeMood]),
 * and [FoxChoreography] picks the clip (Sit and Lie are new in fox.glb; a file without them falls
 * back to Survey). A [FoxSteer] turns the fox about the same centre as its resting three-quarter
 * view, and the loop keeps drawing while it turns. Each change of clip is logged. Confidence 0.7:
 * the rules are tested; the look and feel are a Pixel check. From the pre-push review: the steer
 * takes touches only while this fox is loaded, running and moving, and a teardown clears only its
 * own nudge.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — [resting]: the fox keeps moving but is drawn about
 * thirty times a second ([FoxFrames.REST_INTERVAL_NANOS]). M1K3 Home asks for it once the arrival
 * is over, where it used to stop the fox dead (Kev: "sometimes the avatar stops / hangs on the
 * Launcher"). Confidence 0.5: the emulator cannot draw the fox, so this is unseen until the Pixel.
 */
@Composable
fun Companion3DView(
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    mood: LifeMood = LifeMood.REST,
    steer: FoxSteer? = null,
    onFailure: () -> Unit = {},
    /** Moving, but gently: about thirty frames a second (M1K3 Home, once the arrival is over). */
    resting: Boolean = false,
) {
    val holder = remember { FoxSceneHolder() }
    // Behind a chat that is being read or written the picture holds still: no
    // frames at all, and the cores go to the brain.
    androidx.compose.runtime.SideEffect {
        holder.setMotion(animate, mood, resting)
        holder.setSteer(steer)
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    AndroidView(
        modifier = modifier,
        factory = { context ->
            TextureView(context).also { textureView ->
                textureView.isOpaque = false
                // A new size needs a new picture, even from a still fox.
                textureView.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
                    if (r - l != or - ol || b - t != ob - ot) holder.poke()
                }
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

private class FoxSceneHolder {
    private var modelViewer: ModelViewer? = null
    private var choreographer: Choreographer? = null
    private var frameCallback: Choreographer.FrameCallback? = null
    private var loaded = false
    private var running = false
    private var destroyed = false
    private var looping = false
    private var lastDrawNanos = 0L
    private var helper: UiHelper? = null
    private var animating = true
    private var mood = LifeMood.REST
    private var choreography = FoxChoreography()
    private var shownClip: FoxClip? = null
    private var steer: FoxSteer? = null
    private var fitted: FloatArray? = null
    private var turnedTo = Float.NaN
    private var clock = FoxClock()
    private var lastFrameNanos = 0L
    private var settleLeft = FoxFrames.SETTLE
    private var resting = false
    private var clipIndex: Map<FoxClip, Int> = emptyMap()

    /** What the face is doing: moving or held still, and what M1K3 is up to. */
    fun setMotion(
        animate: Boolean,
        mood: LifeMood,
        resting: Boolean = false,
    ) {
        val changed = animate != animating || mood != this.mood
        animating = animate
        this.resting = resting
        this.mood = mood
        syncSteer()
        if (changed) poke()
    }

    /** This holder's nudge, so a late teardown clears only its own and never a newer holder's. */
    private val nudge: () -> Unit = { poke() }

    /** The finger's turntable, if this fox can be turned here. */
    fun setSteer(steer: FoxSteer?) {
        if (steer === this.steer) return
        releaseSteer()
        this.steer = steer
        steer?.onChange = nudge
        syncSteer()
    }

    /** A finger may turn the fox only while it is on screen in 3D and moving. */
    private fun syncSteer() {
        steer?.accepting = !destroyed && loaded && running && animating
    }

    private fun releaseSteer() {
        val s = steer ?: return
        if (s.onChange === nudge) {
            s.onChange = null
            s.accepting = false
        }
    }

    /** Something changed: draw again, even if only the few frames a still fox takes to settle. */
    fun poke() {
        settleLeft = FoxFrames.SETTLE
        ensureLooping()
    }

    private fun ensureLooping() {
        if (destroyed || !running || !loaded || looping) return
        val cb = frameCallback ?: return
        looping = true
        logger.d { "fox loop starts: animating=$animating" }
        lastFrameNanos = 0L
        choreographer?.postFrameCallback(cb)
    }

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
        this.helper = helper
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

        // Bloom turns the emissive wire into a phosphor glow: a smaller, shallower
        // one than Filament's default (FoxRender).
        viewer.view.bloomOptions =
            viewer.view.bloomOptions.apply {
                enabled = true
                strength = 0.55f
                resolution = FoxRender.BLOOM_RESOLUTION
                levels = FoxRender.BLOOM_LEVELS
            }

        // The CRT skin pixelates the fox anyway: draw a quarter of the pixels and
        // scale up, with no anti-aliasing. Big shares this GPU (FoxRender).
        viewer.view.dynamicResolutionOptions =
            viewer.view.dynamicResolutionOptions.apply {
                enabled = true
                homogeneousScaling = true
                minScale = FoxRender.SCALE
                maxScale = FoxRender.SCALE
                quality = View.QualityLevel.LOW
            }
        viewer.view.antiAliasing = View.AntiAliasing.NONE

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
                    val mv = modelViewer
                    // Keep drawing until the model's resources have all arrived.
                    val stillLoading = mv != null && mv.progress < 1f
                    val turning = steer?.spin?.moving == true
                    if (destroyed || !running || mv == null || !(stillLoading || turning || FoxFrames.wanted(animating, settleLeft))) {
                        looping = false
                        logger.d { "fox loop stops: still, load ${mv?.progress}" }
                        return
                    }
                    val dt = if (lastFrameNanos == 0L) 0f else (frameTimeNanos - lastFrameNanos) / 1_000_000_000f
                    lastFrameNanos = frameTimeNanos
                    // Taken every frame, so a flick on a still fox is not saved up for later.
                    val zoom = steer?.takeZoom() == true
                    if (animating) {
                        choreography = choreography.advance(dt, mood)
                        if (zoom) choreography = choreography.zoom()
                    }
                    val clip = choreography.clip
                    if (clip != shownClip) {
                        logger.d { "fox clip: $clip (mood $mood)" }
                        shownClip = clip
                    }
                    clock = clock.advance(dt, clip, animating)
                    steer?.let { s ->
                        s.advance(dt)
                        turn(mv, s.spin.degrees)
                    }
                    val since = if (lastDrawNanos == 0L) null else frameTimeNanos - lastDrawNanos
                    if (FoxFrames.due(since, resting) && drawFrame(mv, frameTimeNanos)) {
                        lastDrawNanos = frameTimeNanos
                        if (!animating && !stillLoading) settleLeft -= 1
                    }
                    choreographer?.postFrameCallback(this)
                }
            }
    }

    fun load(glb: ByteArray) {
        val mv = modelViewer ?: return
        if (destroyed) return
        // The fox's clips are played on its own clock (pose), not on ModelViewer's.
        mv.autoPlayAnimations = false
        mv.loadModelGlb(ByteBuffer.wrap(glb))
        mv.transformToUnitCube()
        // ModelViewer adds the model to its scene from inside its own render, which
        // this view does not call (drawFrame); the glb's buffers are embedded, so it
        // is all here now.
        mv.asset?.let { mv.scene.addEntities(it.entities) }
        aimCamera(mv)
        val animator = mv.animator
        clipIndex =
            if (animator == null) {
                emptyMap()
            } else {
                val byName = (0 until animator.animationCount).associateBy { animator.getAnimationName(it) }
                FoxClip.entries.mapNotNull { clip -> byName[clip.modelName]?.let { clip to it } }.toMap()
            }
        if (clipIndex.size < FoxClip.entries.size) logger.w { "fox clips found: ${clipIndex.keys}" }
        fitted =
            mv.asset?.root?.let { root ->
                FloatArray(16).also { mv.engine.transformManager.getTransform(mv.engine.transformManager.getInstance(root), it) }
            }
        turn(mv, 0f)
        // Closer: the face is the chat's backdrop now, not a 180 dp hero.
        mv.cameraFocalLength = FOCAL_LENGTH_MM
        loaded = true
        syncSteer()
    }

    /**
     * The resting three-quarter turn plus the finger's [spin], about the centre of
     * the unit cube the model was fitted to (ModelViewer's object position), not
     * about the model's own root: the Khronos Fox's pivot is not its centre, and a
     * turn about the root swings it out of frame (the 2026-08 "invisible fox").
     */
    private fun turn(
        mv: ModelViewer,
        spin: Float,
    ) {
        if (spin == turnedTo) return
        val root = mv.asset?.root ?: return
        val base = fitted ?: return
        val transforms = mv.engine.transformManager
        val turn = FloatArray(16)
        Matrix.setIdentityM(turn, 0)
        Matrix.translateM(turn, 0, 0f, 0f, OBJECT_Z)
        Matrix.rotateM(turn, 0, YAW_DEGREES + spin, 0f, 1f, 0f)
        Matrix.translateM(turn, 0, 0f, 0f, -OBJECT_Z)
        val turned = FloatArray(16)
        Matrix.multiplyMM(turned, 0, turn, 0, base, 0)
        transforms.setTransform(transforms.getInstance(root), turned)
        turnedTo = spin
    }

    /**
     * One frame, drawn through Filament's renderer directly. ModelViewer.render
     * would first ask its frame pacer, which turns a frame down whenever it judges
     * the GPU behind: on the emulator that was every frame (the fox never drew),
     * and on a busy phone it drops some and keeps others, which reads as stutter.
     * This keeps the rate down itself ([FoxFrames.due]) instead.
     */
    private fun drawFrame(
        mv: ModelViewer,
        frameTimeNanos: Long,
    ): Boolean {
        if (helper?.isReadyToRender != true) return false
        val swapChain = mv.swapChain ?: return false
        pose(mv)
        val renderer = mv.renderer
        if (!renderer.beginFrame(swapChain, frameTimeNanos)) return false
        renderer.render(mv.view)
        renderer.endFrame()
        return true
    }

    /** Set the skeleton to the clock's pose: the clip, and the one fading out under it. */
    private fun pose(mv: ModelViewer) {
        val animator = mv.animator ?: return
        val pose = clock.pose
        // A fox.glb without the newer clips stands and looks around instead.
        val current = clipIndex[pose.clip] ?: clipIndex[FoxClip.SURVEY] ?: return
        animator.applyAnimation(current, pose.seconds)
        val from = pose.fadeFrom?.let { clipIndex[it] ?: clipIndex[FoxClip.SURVEY] }
        if (from != null) animator.applyCrossFade(from, pose.fadeFromSeconds, pose.weight)
        animator.updateBoneMatrices()
    }

    /**
     * Where ModelViewer's own render would have put the camera on every frame: its
     * default orbit manipulator's home, looking at the fitted model. Set once, as
     * this view draws through the renderer directly ([drawFrame]).
     */
    private fun aimCamera(mv: ModelViewer) {
        val eye = DoubleArray(3)
        val target = DoubleArray(3)
        val up = DoubleArray(3)
        Manipulator
            .Builder()
            .targetPosition(0f, 0f, OBJECT_Z)
            .build(Manipulator.Mode.ORBIT)
            .getLookAt(eye, target, up)
        mv.camera.lookAt(eye[0], eye[1], eye[2], target[0], target[1], target[2], up[0], up[1], up[2])
    }

    /** Start (or resume) the render loop — no-op unless attached + loaded. */
    fun resume() {
        if (destroyed || running || !loaded) return
        running = true
        syncSteer()
        poke()
    }

    /** Stop rendering while backgrounded; safe to call repeatedly. */
    fun pause() {
        running = false
        syncSteer()
        looping = false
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
        looping = false
        frameCallback?.let { choreographer?.removeFrameCallback(it) }
        frameCallback = null
        choreographer = null
        modelViewer = null
        releaseSteer()
        steer = null
    }

    companion object {
        init {
            // Loads filament-jni + gltfio-jni + filament-utils-jni once.
            Utils.init()
        }
    }
}
