package app.m1k3.ai.domain.launch

/**
 * The launcher's shortcuts: a long press on M1K3's icon (or a pinned one on a
 * home screen). [action] is the intent action `res/xml/shortcuts.xml` sends.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file).
 * Context: Kev's goal: "Launcher Support".
 * Confidence: 0.85.
 */
enum class LaunchShortcut(
    val action: String,
) {
    /** Straight into voice mode. */
    TALK("app.m1k3.action.TALK"),

    /** The chat, with the keyboard up. */
    ASK("app.m1k3.action.ASK"),
    ;

    companion object {
        fun fromAction(action: String?): LaunchShortcut? = entries.firstOrNull { it.action == action }
    }
}
