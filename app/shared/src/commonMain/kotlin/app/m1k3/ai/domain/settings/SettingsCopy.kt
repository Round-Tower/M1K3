package app.m1k3.ai.domain.settings

/*
 * Settings' words on Android, in one place, so a test can hold them to the design doctrine
 * (macos/docs/DESIGN_DOCTRINE.md): one noun per concept ("brain", never model, engine or tier),
 * engineering nouns don't ship, and the voice is warm, dry and brief. The screen is
 * SettingsScreen.kt; strings with their own tested home (FaceChoice, ReadingMode, LogSettings)
 * stay there.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06, Confidence 0.8 (Kev: "Go for it pal - you have creative
 * freedom on it", on overhauling Android Settings to be "more sleek, modern, onbrand, and usable").
 * The section order and the copy are mine; the look is judged on the Pixel. Prior: none (new file).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 (polish pass) — LOOKS_AND_LISTENS, for the one brain
 * that can. Confidence 0.8.
 * Review: Kev + claude-fable-5.2, 2026-12-09 — RECORDER and its line, for the Workspace row that opens the
 * recorder (Kev: "would love a recorder"). Confidence 0.8.
 * Review: Kev + claude-opus-5.5, 2026-12-15 — ANSWER_LENGTH, ABOUT_YOU and THINK_FIRST with their lines
 * (Kev: "user name, a little about them, and chat output style", "model thinking toggle"). The
 * thinking line says what was measured: slower to start, no better on our checks. Confidence 0.7.
 * Review: Kev + claude-opus-5.5, 2026-12-17 — THINK_IN_VOICE and its line: voice mode answers fast unless asked to
 * think there too (Kev: "voice used to use the fast path for voice"). Confidence 0.75.
 */
object SettingsCopy {
    /** The page's sections, top to bottom: what you use most first, what you rarely touch last. */
    enum class Section(
        val title: String,
    ) {
        Workspace("Workspace"),
        Brain("Brain"),
        Face("Face"),
        Reading("Reading"),
        Voice("Voice"),
        SoundAndTouch("Sound and touch"),
        Grounding("Grounding"),
        You("You"),
        Logs("Logs"),
        About("About"),
    }

    /** Under the wordmark at the top: the positioning line (Kev, 2026-11-22). */
    const val TAGLINE = "An AI with a face that lives on your devices."

    const val MEMORIES = "Memories"
    const val MEMORIES_DETAIL = "What you've asked M1K3 to remember"
    const val DOCUMENTS = "Documents"
    const val DOCUMENTS_DETAIL = "Notes and files you've added"
    const val CONVERSATIONS = "Conversations"
    const val CONVERSATIONS_DETAIL = "Every chat, newest first"
    const val RECORDER = "Recorder"
    const val RECORDER_DETAIL = "Say it, and M1K3 writes it down"

    const val BRAIN_FOOTER = "Mini is the quickest and Big thinks hardest. Every brain runs on this phone."
    const val RECOMMENDED = "Best for this phone"
    const val DOWNLOADED = "On this phone"
    const val LOOKS_AND_LISTENS = "Can look at a picture and listen to a sound"

    const val SPEAK_REPLIES = "Speak replies aloud"
    const val SPEAK_REPLIES_DETAIL = "M1K3 reads each answer out once it's written."

    const val SOUND_EFFECTS = "Sound effects"
    const val SOUND_EFFECTS_DETAIL =
        "Short sounds when you tap, an answer lands, something fails, or the mic opens. Never while M1K3 is speaking."
    const val HAPTICS = "Haptics"
    const val HAPTICS_DETAIL = "A touch you can feel on every button. Your phone's own touch setting still applies."

    const val WEB_SEARCH = "Web search in chat"
    const val WEB_SEARCH_DETAIL =
        "M1K3 can look things up on the web. It's the only thing that sends words from a chat off this phone."
    const val DOCUMENT_ANSWERS = "Answer from your documents"
    const val DOCUMENT_ANSWERS_DETAIL = "M1K3 reads the notes and files you add, all on this phone."

    const val NAME_LABEL = "Your name"
    const val NAME_FOOTER = "What M1K3 calls you."
    const val ANSWER_LENGTH = "How long answers are"
    const val ABOUT_YOU = "About you"
    const val ABOUT_YOU_DETAIL = "A few things M1K3 should know. They're your memories: add, change or delete them."
    const val THINK_FIRST = "Think before answering"

    /** Beside the chat's waiting dots while Big thinks before its first word. */
    const val THINKING_WAIT = "Thinking it through…"
    const val THINK_FIRST_DETAIL =
        "Big works the answer out before it writes. Much slower to start, and no better on our checks so far. Starts when M1K3 next opens."

    /** Under [THINK_FIRST], when it is on: voice mode answers fast unless this is on too (Kev + claude-opus-5.5, 2026-12-17). */
    const val THINK_IN_VOICE = "Think in voice mode too"
    const val THINK_IN_VOICE_DETAIL =
        "Off, voice answers come quickly. On, Big thinks there too, and the first word can take half a minute."

    const val VERSION = "Version"
    const val WEBSITE = "m1k3.app"
    const val LICENSES = "Licences"

    /** Every user-facing string above, for the vocabulary test. */
    val all: List<String> =
        Section.entries.map { it.title } +
            listOf(
                TAGLINE,
                MEMORIES,
                MEMORIES_DETAIL,
                DOCUMENTS,
                DOCUMENTS_DETAIL,
                CONVERSATIONS,
                CONVERSATIONS_DETAIL,
                RECORDER,
                RECORDER_DETAIL,
                BRAIN_FOOTER,
                RECOMMENDED,
                DOWNLOADED,
                LOOKS_AND_LISTENS,
                SPEAK_REPLIES,
                SPEAK_REPLIES_DETAIL,
                SOUND_EFFECTS,
                SOUND_EFFECTS_DETAIL,
                HAPTICS,
                HAPTICS_DETAIL,
                WEB_SEARCH,
                WEB_SEARCH_DETAIL,
                DOCUMENT_ANSWERS,
                DOCUMENT_ANSWERS_DETAIL,
                NAME_LABEL,
                NAME_FOOTER,
                ANSWER_LENGTH,
                ABOUT_YOU,
                ABOUT_YOU_DETAIL,
                THINK_FIRST,
                THINKING_WAIT,
                THINK_FIRST_DETAIL,
                THINK_IN_VOICE,
                THINK_IN_VOICE_DETAIL,
                VERSION,
                WEBSITE,
                LICENSES,
            )
}
