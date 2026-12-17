package app.m1k3.ai.assistant.chat

import app.m1k3.ai.domain.chat.LongWork

/**
 * Long work's life on the phone (platform-injected). [started] as the ask is sent, while M1K3 is in front, so the
 * phone keeps writing when the person looks away (a minute of writing was frozen the moment M1K3 left the screen:
 * "Idle timer woke late (the process was frozen)" in Kev's log). [finished] always follows, landed or not.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-17. Prior: none (new file).
 * Context: Kev, build 19: "Background work notification". Confidence: 0.7.
 */
interface BackgroundWork {
    fun started(kind: LongWork.Kind)

    /** The work ended: [landed] when an answer came, false when it failed or was stopped. */
    fun finished(
        kind: LongWork.Kind,
        landed: Boolean,
    )
}
