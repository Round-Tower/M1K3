package app.m1k3.ai.assistant.ui.recorder

import app.m1k3.ai.domain.recorder.Moment

/**
 * What the recorder is opened to play: set by "Hear it" as it navigates there, taken once by the recorder when its list is
 * read. Kept in the process, not in the route: it is the tap's, and does not come back with a restored screen.
 *
 * Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.8.
 */
object RecorderOpening {
    var at: Moment? = null

    fun take(): Moment? = at.also { at = null }
}
