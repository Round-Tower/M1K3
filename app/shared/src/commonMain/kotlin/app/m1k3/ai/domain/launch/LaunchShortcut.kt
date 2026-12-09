package app.m1k3.ai.domain.launch

/**
 * The launcher's shortcuts: a long press on M1K3's icon (or a pinned one on a
 * home screen). [action] is the intent action `res/xml/shortcuts.xml` sends.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file).
 * Context: Kev's goal: "Launcher Support".
 * Confidence: 0.85.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — Kev: "we also need a settings button for M1K3 on
 * the dash" and "we do need Vision on device". [SETTINGS] and [LOOK] are M1K3 Home's own ways in;
 * neither is in the launcher's shortcut file. Any app can send them to MainActivity (it is
 * exported): Settings only opens a screen, and Look only opens the picker, where the person
 * still chooses the picture. Confidence 0.8.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — Kev: "we need the open to make M1K3 the default
 * assistant on device ... push to talk would be awesome". The phone's assist trigger is Talk,
 * through an entry of its own ([ASSIST_ENTRY]) that listens at once like the launcher's. The rule
 * that an exported way in never opens the microphone is unchanged. Confidence 0.8 for the rule.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-09 — [RECORD], for M1K3 Home's dash and the recorder's
 * own card (Kev, 2026-12-09: "a button to start it from the launcher, or main chat ui"). It opens the recorder
 * waiting and never recording, so it is not a way in that opens a microphone. Confidence 0.8.
 */
enum class LaunchShortcut(
    val action: String,
    /** Whether this one may open a microphone (and so needs [listensAtOnce]'s check). */
    val opensAMicrophone: Boolean = false,
) {
    /** Straight into voice mode. */
    TALK("app.m1k3.action.TALK", opensAMicrophone = true),

    /** The chat, with the keyboard up. */
    ASK("app.m1k3.action.ASK"),

    /** M1K3's Settings, from M1K3 Home's dash. */
    SETTINGS("app.m1k3.action.SETTINGS"),

    /** The chat, about to look at a picture the person picks or takes. */
    LOOK("app.m1k3.action.LOOK"),

    /** The recorder, waiting: Record is still the person's to press, so this opens no microphone. */
    RECORD("app.m1k3.action.RECORD"),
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
        fun listensAtOnce(component: String?): Boolean = component == TALK_ENTRY || component == ASSIST_ENTRY

        /**
         * The phone's assist trigger's way in, once M1K3 is the phone's assistant app (hold the
         * power button, the corner swipe): an alias of MainActivity that is exported, as Android
         * requires of an assistant, and held behind a permission only the system has
         * (AndroidManifest.xml), so another app cannot start it. It arrives with Android's own
         * action, so it is told by the entry, never by the action: the same action sent to
         * MainActivity by another app is nothing.
         */
        const val ASSIST_ENTRY = "app.m1k3.ai.assistant.AssistEntry"

        /** The shortcut a launch asks for: Talk through [ASSIST_ENTRY] whatever its action, else by [action]. */
        fun from(
            action: String?,
            component: String?,
        ): LaunchShortcut? = if (component == ASSIST_ENTRY) TALK else fromAction(action)
    }
}
