package app.m1k3.ai.assistant.ai

import app.m1k3.ai.domain.ai.LlmModel

/**
 * The brain this process has loaded (or is loading): app-scoped, so a chat that is closed and
 * opened again gets the engine that is in memory, not the one the app launched with.
 *
 * Before this the app held the launch engine as a singleton and each chat kept its own after a
 * switch. Back at the chat's root and in again handed the new chat the launch engine, already
 * released, while the brain that had been switched to stayed loaded with nobody holding it.
 *
 * Read and written on the main thread (the chat's view model); the pair is volatile because
 * the app's graph may build the next view model from another one.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07
 * Prior: none (new file).
 * Context: Kev, 2026-12-07: "let's persist the model choice across opens and the inference engine".
 * Found while saving the tier: with the tier saved and the engine not carried, a reopened chat
 * would have named one brain and held another.
 * Confidence: 0.75 (the hand-over is unit-tested; back-and-in is seen on the emulator).
 * Open: two chats alive at once (two projects) still hold one engine each way: one switching
 * releases the engine the other holds. That is older than this file, which fixes only a chat
 * opened LATER. It wants the chats to read the brain from here every turn, not keep their own.
 */
class LiveBrain(
    model: LlmModel,
    engine: BaseLlmEngine,
) {
    /** The two change together, as one value: no reader sees one brain's name with another's engine. */
    @Volatile
    private var now: Pair<LlmModel, BaseLlmEngine> = model to engine

    val model: LlmModel get() = now.first

    val engine: BaseLlmEngine get() = now.second

    /** A switch built [engine] for [model]: from here on it is the app's brain. */
    fun becomes(
        model: LlmModel,
        engine: BaseLlmEngine,
    ) {
        now = model to engine
    }
}
