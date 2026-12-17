package app.m1k3.ai.assistant.avatar

import android.app.ActivityManager
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.m1k3.ai.assistant.utils.Logger
import app.m1k3.ai.domain.avatar.Companion3DDecision
import app.m1k3.ai.domain.avatar.Companion3DInputs
import app.m1k3.ai.domain.avatar.Companion3DPolicy
import app.m1k3.ai.domain.avatar.CrtTreatment

/**
 * The empty-chat hero's face. Shows the 3D **Phosphor Fox** under a CRT skin
 * when [Companion3DPolicy] clears it (brain resident + memory headroom + GL 3
 * + not opted out); otherwise the always-safe 2D [PixelFaceAvatar].
 *
 * The gate is read once per (brainReady, userEnabled, forced) change — deliberately
 * not on every frame — so a transient memory dip can't tear the surface down
 * mid-render. The fox only ever mounts *after* the brain is resident, which is
 * the whole point of the OOM guard.
 *
 * MurphySig: kev+claude-opus-4-8 / confidence 0.75 / 2026-08-23
 * Prior: ChatHeroSplash (pixel-face hero); companion-fox-3d-plan.md.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-04 — gains [animate], so the chat's
 * backdrop can hold the face still while there is text to read (the iPhone
 * app's receded treatment). The gate is unchanged. Confidence 0.75.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-05 — the gate's reason is logged each
 * time it is read (with the system's own low-memory line beside it), and a
 * debug build can force the fox on ([forced]) to measure what it costs. The
 * gate's bar is unchanged. Confidence 0.75.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 — tells the fox which clip to play
 * ([FoxClip]: Survey at rest and thinking, Walk while speaking). It played Run,
 * the file's first clip, whatever M1K3 was doing. Confidence 0.75.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 (later) — passes the phone's own low-memory
 * line to the gate, whose bar is now measured against it (Companion3DPolicy). Confidence 0.75.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 (later still) — hands the fox what M1K3 is doing, not a
 * clip (the fox's choreography now picks: it sits and lies down when left alone), and a [steer] that
 * lets a finger turn it. Used by voice mode as well as the chat now. Confidence 0.75.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — [fallbackAnimates]: M1K3 Home shows the picked face
 * all day, so the pixel face that stands in for the fox must be able to hold still there (a
 * moving one is a frame clock that never stops). The chat passes nothing and is unchanged.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — [crt]: over the phone's wallpaper the home shows the
 * fox without its tube, so it stands in the picture instead of in a dark box (Kev: "doesn't quite
 * blend"). The chat passes nothing and is unchanged. Confidence 0.7.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 (later) — [resting], passed to the fox's view; the
 * tube's own flicker holds still at rest. The chat passes nothing and is unchanged. Confidence 0.6.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-17 — [fallbackSolid]: the chat and voice mode ask for the 3D pixel
 * face ([PixelFaceSolidAvatar]) as the fox's stand-in (Kev: "the pixel face needs to move to 3D - like iOS /
 * Mac"). It is asked for by the screen, not by the Settings choice: M1K3 Home passes nothing and keeps the
 * flat face, which is small there, in front all day and wears a hat fitted to the flat grid. Confidence 0.7.
 * Review: Kev + claude-opus-5.5, 2026-12-17 — the gate remembers a short reading for the process (the fox then
 * needs room to spare to come back) and logs only a change: on Kev's Pixel the face flipped from screen to screen
 * and the same answer was logged three times in a second. Confidence 0.7: not yet seen on the phone.
 */
@Composable
fun PhosphorFoxHero(
    state: AvatarState,
    brainReady: Boolean,
    modifier: Modifier = Modifier,
    userEnabled: Boolean = true,
    animate: Boolean = true,
    /** Debug builds: show the fox whatever the memory reading says. */
    forced: Boolean = false,
    /** A finger's turntable for the fox, where it can be turned. */
    steer: FoxSteer? = null,
    /** Whether the pixel face that stands in for the fox moves. M1K3 Home holds it still at rest. */
    fallbackAnimates: Boolean = true,
    /** Whether the fox stands inside its tube (scanlines, vignette). Off, it floats on what is behind. */
    crt: Boolean = true,
    /** Moving, but gently (M1K3 Home at rest): the fox draws about half as often and its tube holds still. */
    resting: Boolean = false,
    /** Whether the pixel face that stands in for the fox is the 3D one (the chat, voice mode) or the flat one. */
    fallbackSolid: Boolean = false,
    /** Told true while the 3D pixel face is what is on screen, false when it leaves: it fills its box as the fox does not. */
    onSolidFace: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val decision =
        remember(brainReady, userEnabled, forced) {
            val (read, systemLine) = readCompanion3DInputs(context, brainReady, userEnabled, forced)
            val inputs = read.copy(shortBefore = FoxGateMemory.shortBefore)
            FoxGateMemory.shortBefore = Companion3DPolicy.nextShortBefore(inputs, foxShown = FoxGateMemory.foxShown)
            if (Companion3DPolicy.decide(inputs) == Companion3DDecision.SHOW_3D) FoxGateMemory.foxShown = true
            val reason = Companion3DPolicy.reason(inputs)
            // Said when the answer or its cause changes, not at every screen: the same reading three
            // times in a second filled Kev's log (2026-12-16).
            if (FoxGateMemory.changed(reason, inputs, systemLine)) logger.i { "fox gate: $reason; $systemLine" }
            Companion3DPolicy.decide(inputs)
        }

    when (decision) {
        Companion3DDecision.SHOW_3D -> {
            // If Filament init or the glb load fails, drop to the always-safe
            // 2D face rather than stranding the user on an empty CRT.
            var foxFailed by remember { mutableStateOf(false) }
            if (foxFailed) {
                StandInFace(state, modifier, fallbackAnimates, fallbackSolid, onSolidFace)
            } else {
                val treatment = CrtTreatment.forActivity(state.activity.isActive, state.intensity)
                Box(modifier) {
                    Companion3DView(
                        modifier = Modifier.matchParentSize(),
                        animate = animate,
                        // The fox's choreography picks the clip from this: it walks while M1K3
                        // talks, stands attentive while it thinks, and settles when left alone.
                        mood = state.activity.lifeMood(),
                        steer = steer,
                        onFailure = { foxFailed = true },
                        resting = resting,
                    )
                    if (crt) {
                        CrtOverlay(
                            treatment = treatment,
                            modifier = Modifier.matchParentSize(),
                            animate = animate && !resting,
                        )
                    }
                }
            }
        }

        Companion3DDecision.FALLBACK_2D -> StandInFace(state, modifier, fallbackAnimates, fallbackSolid, onSolidFace)
    }
}

/** The pixel face where the fox is not: the cubes for a screen that asked for them, the flat face otherwise. */
@Composable
private fun StandInFace(
    state: AvatarState,
    modifier: Modifier,
    animate: Boolean,
    solid: Boolean,
    onSolidFace: (Boolean) -> Unit,
) {
    if (solid) {
        val shown by rememberUpdatedState(onSolidFace)
        DisposableEffect(Unit) {
            shown(true)
            onDispose { shown(false) }
        }
        PixelFaceSolidAvatar(state = state, modifier = modifier, animate = animate)
    } else {
        PixelFaceAvatar(state = state, modifier = modifier, animate = animate)
    }
}

private fun readCompanion3DInputs(
    context: Context,
    brainReady: Boolean,
    userEnabled: Boolean,
    forced: Boolean,
): Pair<Companion3DInputs, String> {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    val availMb = mem.availMem / (1024L * 1024L)
    // High 16 bits of reqGlEsVersion carry the device's supported GL ES major.
    val glesMajor = am.deviceConfigurationInfo.reqGlEsVersion ushr 16
    val inputs =
        Companion3DInputs(
            availableMemMb = availMb,
            isLowRamDevice = am.isLowRamDevice,
            glesMajorVersion = glesMajor,
            brainResident = brainReady,
            userEnabled = userEnabled,
            forced = forced,
            lowMemoryLineMb = mem.threshold / (1024L * 1024L),
        )
    // Android's own view, from the SAME reading the gate decides on: where it starts killing,
    // and whether it says memory is low now.
    val mb = 1024L * 1024L
    val systemLine = "system: total ${mem.totalMem / mb} MB, low-memory line ${mem.threshold / mb} MB, lowMemory=${mem.lowMemory}"
    return inputs to systemLine
}

private val logger = Logger.withTag("PhosphorFoxHero")

/**
 * What the fox's gate has seen in this process: whether a reading turned it down (then it needs room to
 * spare to come back, [Companion3DPolicy.RISE_MB]), and what it last said in the log.
 * Kev + claude-opus-5.5, 2026-12-17: on his Pixel the face flipped between the fox and its stand-in
 * from screen to screen, and the gate logged the same answer three times in a second.
 */
private object FoxGateMemory {
    @Volatile
    var shortBefore = false

    /** The fox has shown in this process: only then is a short reading remembered (final review of #995). */
    @Volatile
    var foxShown = false

    @Volatile
    private var lastSaid: String? = null

    @Volatile
    private var lastMb: Long? = null

    /**
     * Whether this reading is worth a line: always under the debug switch (its readings are how the bar was
     * measured); otherwise when the reason, its numbers aside, the bar or Android's own low-memory flag changed,
     * or free memory moved by [MOVED_MB] since the last line (code review, 2026-12-17).
     */
    fun changed(
        reason: String,
        inputs: Companion3DInputs,
        systemLine: String,
    ): Boolean {
        val words = reason.replace(Regex("""\d+"""), "#")
        val gist = "$words bar=${Companion3DPolicy.barMb(inputs)} low=${systemLine.substringAfter("lowMemory=")}"
        val moved = lastMb?.let { kotlin.math.abs(inputs.availableMemMb - it) >= MOVED_MB } ?: true
        if (!inputs.forced && gist == lastSaid && !moved) return false
        lastSaid = gist
        lastMb = inputs.availableMemMb
        return true
    }

    private const val MOVED_MB = 100L
}
