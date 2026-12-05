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
)

enum class Companion3DDecision {
    SHOW_3D,
    FALLBACK_2D,
}

object Companion3DPolicy {
    /**
     * Minimum free memory (MB) to risk bringing Filament up alongside the
     * brain. Set above the ~1.5 GB danger zone seen in the 2026-04 OOM so the
     * GL surface + glb upload has room without tripping the LMK.
     */
    const val MIN_HEADROOM_MB = 2048L

    fun decide(inputs: Companion3DInputs): Companion3DDecision =
        when {
            !inputs.userEnabled -> Companion3DDecision.FALLBACK_2D
            inputs.glesMajorVersion < 3 -> Companion3DDecision.FALLBACK_2D
            !inputs.brainResident -> Companion3DDecision.FALLBACK_2D
            inputs.isLowRamDevice -> Companion3DDecision.FALLBACK_2D
            inputs.forced -> Companion3DDecision.SHOW_3D
            inputs.availableMemMb < MIN_HEADROOM_MB -> Companion3DDecision.FALLBACK_2D
            else -> Companion3DDecision.SHOW_3D
        }

    /** Why [decide] chose what it did, with the numbers, for the log. Same order as [decide]. */
    fun reason(inputs: Companion3DInputs): String =
        when {
            !inputs.userEnabled -> "2D: another face is picked"
            inputs.glesMajorVersion < 3 -> "2D: GL ES ${inputs.glesMajorVersion}, needs 3"
            !inputs.brainResident -> "2D: no brain resident yet"
            inputs.isLowRamDevice -> "2D: a low-RAM device"
            inputs.forced -> "3D: forced by the debug switch (${inputs.availableMemMb} MB available, bar $MIN_HEADROOM_MB MB)"
            inputs.availableMemMb < MIN_HEADROOM_MB ->
                "2D: ${inputs.availableMemMb} MB available, bar $MIN_HEADROOM_MB MB"
            else -> "3D: ${inputs.availableMemMb} MB available, bar $MIN_HEADROOM_MB MB"
        }
}
