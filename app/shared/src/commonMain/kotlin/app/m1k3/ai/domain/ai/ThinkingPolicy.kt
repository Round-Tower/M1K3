package app.m1k3.ai.domain.ai

/**
 * ThinkingPolicy — which brains get to reason in <think> before answering.
 *
 * None, by default. On the Pixel 9a (2026-08-22) Mini (Qwen3.5-0.8B) burned
 * its whole 2048-token budget reasoning about the prompt's own structure —
 * 171s of silence, then an empty bubble — and Lil (2B) did the same (a 180s,
 * empty answer on 2026-08-23). Big (Gemma 4 E2B) was the last tier left
 * thinking-on; the 2026-08-23 re-baseline settled it: thinking-ON scored
 * WORSE than off (14/24 vs 16/24), ran 4.3x slower (53.9s vs 12.6s median),
 * AND leaked its <|channel>thought reasoning into visible answers (the parser
 * has no Gemma channel arm). So on-device reasoning is off for every tier on
 * a phone; the model answers better fast than it reasons slow. Qwen's
 * documented soft switch (an empty <think></think> block pre-filled in the
 * assistant turn) turns it off without touching the weights. Revisit per
 * model with the eval harness, never by feel.
 *
 * Signed: Kev + claude-opus-4-8, 2026-08-23, Confidence 0.85 (each tier's
 * failure is read off a device eval — Mini/Lil the empty-answer burn, Big the
 * 14-vs-16 + 53.9s + channel-leak measurement; single-run, so the Big deltas
 * carry run noise, but the direction and the channel leak are unambiguous).
 * Prior: Kev + claude-fable-5 (2026-08-22).
 *
 * [override] is the eval harness's seam (`tools/eval/android`): the matrix
 * needs to force thinking on/off per cell regardless of tier, so the
 * per-model default below isn't the only word. Set before any
 * `ChatScreenViewModel`/`ChatWithToolsUseCase` is constructed — both read
 * [enabled] once, at construction/prime time, not on every turn. `null`
 * (the default) restores the per-model default.
 */
object ThinkingPolicy {
    var override: Boolean? = null

    /**
     * The person's own switch (Settings ▸ Brain, "Think before answering"), read from their
     * settings when the app starts. Big only: the brains under it burned their whole budget
     * thinking and answered nothing. Off unless asked for.
     *
     * Signed: Kev + claude-opus-5.5, 2026-12-15, for [askedFor] only.
     * Context: Kev: "I was wondering about model thinking toggle - if Gemma supports this". It
     * does, and LiteRT has the switch. Measured the same day on the emulator (LiteRT · CPU, 32
     * questions, one run): with thinking on the first word came after 10.3 s against 0.6 s, 28
     * passed against 31, and none of the reasoning reached an answer (the August leak is gone).
     * So it is offered, off, with the cost said beside it.
     * Confidence: 0.6. One run on an emulator's CPU; not timed on a phone's GPU.
     */
    var askedFor: Boolean = false

    /** Big under both its names: the tier's, which the chat holds, and the LiteRT file's, which that engine holds. */
    private val BIG = setOf(LlmModel.Gemma4_E2B, LlmModel.Gemma4_E2B_LiteRt)

    /** What [askedFor] is saved under. */
    const val PREF_KEY = "think_before_answering"

    /**
     * The person's switch for voice mode (the Think button on the voice screen, VoiceControls.think): off, a spoken turn is
     * answered without thinking first, whatever [askedFor] says ([thinksThisTurn]). Read every turn.
     *
     * Signed (this, [VOICE_PREF_KEY] and [thinksThisTurn]): Kev + claude-opus-5.5, 2026-12-17.
     * Context: Kev, after voice said nothing with thinking on: "voice used to use the fast path for voice", and the
     * Mac and iPhone's voice mode does not think unless its own switch is on (VoiceThinkingPolicy, "latency is the UX
     * there"). On the Pixel thinking put the first word about 27 s out. Confidence 0.8.
     * Review: Kev + claude-opus-5.5, 2026-12-17 (evening) — the switch moved from Settings to the voice screen (Kev:
     * "perhaps the voice screen should have this toggle"). Confidence unchanged.
     */
    var voiceThinks: Boolean = false

    /** What [voiceThinks] is saved under. */
    const val VOICE_PREF_KEY = "think_in_voice_mode"

    /**
     * Whether this turn is thought out first: as the brain does ([brainThinks], [enabled]), except a [spoken] turn,
     * which thinks only when the person asked for that in voice mode too ([voiceThinks]).
     */
    fun thinksThisTurn(
        brainThinks: Boolean,
        spoken: Boolean,
        voiceThinks: Boolean,
    ): Boolean = brainThinks && (!spoken || voiceThinks)

    fun enabled(model: LlmModel): Boolean = override ?: (DEFAULT_THINKING || (askedFor && model in BIG))

    /**
     * No tier reasons on-device by default (2026-08-23). Left as a named
     * constant, not an inline `false`, so the next model measured to benefit
     * from thinking has one obvious place to re-open the question — per model,
     * with the eval harness.
     */
    private const val DEFAULT_THINKING = false
}
