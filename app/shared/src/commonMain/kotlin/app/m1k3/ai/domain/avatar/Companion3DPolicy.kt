package app.m1k3.ai.domain.avatar

/**
 * Decides whether the 3D Phosphor Fox companion may render, or whether the
 * always-safe 2D [PixelFace] must stand in.
 *
 * The 3D path (Filament + a skinned glb) co-initialising with a resident LLM
 * once hit **7.08 GB RSS** on an 8 GB device and Android's LMK killed the
 * foreground app (app/.claude/project-memory.md, 2026-04). So 3D is a
 * headroom-gated *enhancement* that degrades cleanly to 2D on:
 *   - a user opt-out,
 *   - a low-RAM device (`ActivityManager.isLowRamDevice`),
 *   - GL ES < 3 (Filament's floor),
 *   - the brain not yet resident (never spin GL up *during* model load — that
 *     is the exact co-init that OOM'd), or
 *   - too little free memory to risk the allocation.
 *
 * Pure so the decision is unit-tested away from any device.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-05, for [Companion3DInputs.forced] and
 * [Companion3DPolicy.reason] only. Prior: Unknown (the gate itself is unsigned).
 * Context: Kev, on his Pixel 9a: "the pixel face never seems to change to a fox".
 * Read off that phone the same day: about 0.7 GB available with a brain loaded,
 * against the 2 GB bar below, so the gate says no every time there. The bar has
 * NOT been moved: the fox's real cost is unmeasured, and the April kill was real.
 * The debug switch exists to take that measurement; the reason is logged so the
 * next "why no fox" is read off the phone, not guessed.
 * Confidence: 0.8 on the switch; none yet on what the bar should be.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-05 (later, from the code review) — the
 * switch skipped the low-RAM check as well as the reading, which its own words
 * did not say. Low-RAM is a hard no again; a test walks every combination to
 * hold `reason` and `decide` together.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 (Kev: "Is there no way to optimize the fox in?") —
 * the bar is measured now, not guessed. Kev's Pixel 9a's own log (the debug switch, used through
 * the day with Big loaded): the fox cost about 120-135 MB, and the worst moment, the fox plus a
 * whole turn, went from 583 MB free to 219 MB against Android's 216 MB low-memory line, with no
 * kill. The bar is the phone's own low-memory line plus [FOX_AND_TURN_MB] (that 364 MB fall plus
 * spare): 716 MB on that Pixel, against 2,048 before. The April co-start guard (no GL while a
 * brain loads) is unchanged. Confidence 0.7: one phone, one day's readings; the fox also draws a
 * quarter of the pixels now (FoxRender), so its cost should be lower still.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-17 — [Companion3DInputs.shortBefore]: once a reading turned the fox
 * down, it comes back only with [RISE_MB] to spare. Kev's Pixel read 267 to 1,045 MB after a brain loaded, against
 * a 716 MB bar, and the face changed between the fox and its stand-in from screen to screen. The margin is on the
 * way back only ([nextShortBefore] clears it once the fox shows): the bar to keep the fox is unchanged, so the
 * April guard is not loosened. Confidence 0.7: the 150 is a judgment from one log, not a measurement.
 */
data class Companion3DInputs(
    val availableMemMb: Long,
    val isLowRamDevice: Boolean,
    val glesMajorVersion: Int,
    val brainResident: Boolean,
    val userEnabled: Boolean = true,
    /**
     * Debug builds only: show the fox whatever the memory READING says, to
     * measure what it costs. It skips that one check. GL 3, a resident brain
     * (the April co-start), a low-RAM class of device and the user's pick all
     * still say no.
     */
    val forced: Boolean = false,
    /** Android's own low-memory line (`MemoryInfo.threshold`), where it starts killing apps. */
    val lowMemoryLineMb: Long = Companion3DPolicy.DEFAULT_LOW_MEMORY_LINE_MB,
    /** An earlier reading in this process was short ([Companion3DPolicy.shortOfMemory]): coming back takes [Companion3DPolicy.RISE_MB] more. */
    val shortBefore: Boolean = false,
)

enum class Companion3DDecision {
    SHOW_3D,
    FALLBACK_2D,
}

object Companion3DPolicy {
    /**
     * Free memory the fox needs above Android's low-memory line: its own cost (about 130 MB
     * measured) plus a turn's growth beside it (the measured worst, fox included, was 364 MB),
     * with spare. Was a flat 2,048 MB, set above the 2026-04 OOM before anything was measured.
     */
    const val FOX_AND_TURN_MB = 500L

    /** Used when a phone does not report its line (the Pixel 9a's is 216 MB). */
    const val DEFAULT_LOW_MEMORY_LINE_MB = 256L

    /** Room to spare the fox needs to come back once a reading turned it down, so the face does not flip from screen to screen. */
    const val RISE_MB = 150L

    /** The free memory (MB) below which the fox stays 2D: higher by [RISE_MB] after a short reading. */
    fun barMb(inputs: Companion3DInputs): Long =
        inputs.lowMemoryLineMb.coerceAtLeast(0) + FOX_AND_TURN_MB + if (inputs.shortBefore) RISE_MB else 0L

    /**
     * What to remember for the next reading: a short one is remembered ([shortOfMemory]) once the fox has shown in
     * this process ([foxShown]), until it shows again, which clears it, so the bar to keep the fox stays at [barMb]
     * without the margin. Before the fox has shown, a short reading is not held against it: the first one after a
     * brain loads is the lowest (final review of #995). A reading that says nothing about memory (no brain yet,
     * another face picked) leaves it as it was.
     */
    fun nextShortBefore(
        inputs: Companion3DInputs,
        foxShown: Boolean,
    ): Boolean =
        when {
            shortOfMemory(inputs) -> foxShown
            decide(inputs) == Companion3DDecision.SHOW_3D -> false
            else -> inputs.shortBefore
        }

    /** Whether the memory reading, and nothing else, is what says 2D. */
    fun shortOfMemory(inputs: Companion3DInputs): Boolean =
        inputs.userEnabled &&
            inputs.glesMajorVersion >= 3 &&
            inputs.brainResident &&
            !inputs.isLowRamDevice &&
            !inputs.forced &&
            inputs.availableMemMb < barMb(inputs)

    fun decide(inputs: Companion3DInputs): Companion3DDecision =
        when {
            !inputs.userEnabled -> Companion3DDecision.FALLBACK_2D
            inputs.glesMajorVersion < 3 -> Companion3DDecision.FALLBACK_2D
            !inputs.brainResident -> Companion3DDecision.FALLBACK_2D
            inputs.isLowRamDevice -> Companion3DDecision.FALLBACK_2D
            inputs.forced -> Companion3DDecision.SHOW_3D
            inputs.availableMemMb < barMb(inputs) -> Companion3DDecision.FALLBACK_2D
            else -> Companion3DDecision.SHOW_3D
        }

    /** Why [decide] chose what it did, with the numbers, for the log. Same order as [decide]. */
    fun reason(inputs: Companion3DInputs): String =
        when {
            !inputs.userEnabled -> "2D: another face is picked"
            inputs.glesMajorVersion < 3 -> "2D: GL ES ${inputs.glesMajorVersion}, needs 3"
            !inputs.brainResident -> "2D: no brain resident yet"
            inputs.isLowRamDevice -> "2D: a low-RAM device"
            inputs.forced -> "3D: forced by the debug switch (${inputs.availableMemMb} MB available, bar ${barMb(inputs)} MB)"
            inputs.availableMemMb < barMb(inputs) ->
                "2D: ${inputs.availableMemMb} MB available, bar ${barMb(inputs)} MB"
            else -> "3D: ${inputs.availableMemMb} MB available, bar ${barMb(inputs)} MB"
        }
}
