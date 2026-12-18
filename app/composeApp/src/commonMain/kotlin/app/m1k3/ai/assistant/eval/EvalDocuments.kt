package app.m1k3.ai.assistant.eval

/**
 * The documents an eval run is asking about, by id. During a run the chat is handed none of the person's library
 * ([EvalAudition.personal]), so a document it reads has to come from the fixture: the runner holds a fixture's text
 * here under the fixture's id, asks about that id the way the "Reading" chip does, and releases it. The chat's own
 * `documentText` reads from [reader] while a run is on, so the question goes down the production route.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-17. Prior: Unknown. Context: the Android read eval
 * (`tools/eval/android/read_blind.py`). Confidence: 0.85.
 */
object EvalDocuments {
    @kotlin.concurrent.Volatile
    private var held: Map<String, String> = emptyMap()

    fun hold(
        id: String,
        text: String,
    ) {
        held = held + (id to text)
    }

    fun release(id: String) {
        held = held - id
    }

    fun clear() {
        held = emptyMap()
    }

    /** Looks a held document up by id: what `ChatScreenViewModel` is given as `documentText` during a run. */
    fun reader(): suspend (String) -> String? = { id -> held[id] }
}
