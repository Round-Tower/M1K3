package app.m1k3.ai.assistant.ai.litert

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One answer's bridge from LiteRT-LM's callbacks to a coroutine. The runtime
 * calls back on its own threads, and nothing promises it calls back once, or
 * stops calling the moment it is cancelled, so the rules live here where they
 * can be tested without the native library:
 *
 * - the first of done / error decides the turn; later ones are ignored;
 * - an error after [stop] is the stop being reported, not a failure;
 * - once the turn has [settle]d, text goes nowhere (the caller's turn is over);
 * - [settle] waits, briefly, for the runtime to say it has finished before the
 *   caller closes the conversation under it.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.75 (pure and
 * tested; what LiteRT-LM really does after cancelProcess is not known). Prior:
 * none (new file); the logic was inline in GoogleLiteRtRuntime with a
 * check-then-resume and no wait before close (found in review).
 */
internal class LiteRtTurn(
    private val onText: (String) -> Unit,
) {
    private val finished = CompletableDeferred<Unit>()

    @Volatile
    private var open = true

    @Volatile
    var stopped = false
        private set

    fun text(piece: String) {
        if (open && piece.isNotEmpty()) onText(piece)
    }

    fun done() {
        finished.complete(Unit)
    }

    fun failed(error: Throwable) {
        if (stopped) finished.complete(Unit) else finished.completeExceptionally(error)
    }

    fun stop() {
        stopped = true
    }

    /** Suspends until the runtime reports done, or throws what it reported. */
    suspend fun await() = finished.await()

    /** Ends the turn for the caller, then gives the runtime up to [timeoutMs] to report it has finished. */
    suspend fun settle(timeoutMs: Long) {
        open = false
        withContext(NonCancellable) {
            withTimeoutOrNull(timeoutMs) { runCatching { finished.await() } }
        }
    }
}
