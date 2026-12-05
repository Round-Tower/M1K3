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

        /**
         * The Talk shortcut's own way in: a non-exported alias of MainActivity
         * (AndroidManifest.xml). Only the launcher, starting M1K3's own shortcut,
         * can open it; another app can send the Talk action only to MainActivity.
         */
        const val TALK_ENTRY = "app.m1k3.ai.assistant.TalkShortcut"

        /**
         * Whether Talk opens the microphone at once: only when it came in through
         * [TALK_ENTRY] ([component] is the started class). Anything else opens voice
         * mode paused (security and review passes, 2026-12-05: MainActivity is
         * exported, and a referrer can be faked).
         */
        fun listensAtOnce(component: String?): Boolean = component == TALK_ENTRY
    }
}
