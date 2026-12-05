package app.m1k3.ai.domain.chat

/**
 * How M1K3's answers are typeset: a reading-accessibility choice, and the
 * iPhone app's list ("Reply typeface" in its Settings). Dyslexia is first-class
 * here, as there: besides the phone's own font and a serif, there is
 * OpenDyslexic and a bionic-reading transform.
 *
 * It sets M1K3's answers only. What the person types keeps the default.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file). The four modes, their order, names, lines and saved
 * values are the Mac's `ReadingMode` (macos/M1K3App/ReadingMode.swift, Kev +
 * claude-sonnet-4-6, 2026-06-08), word for word; the numbers are its touch
 * table (macos/Sources/M1K3AnswerBlocks/ReadingTypography.swift).
 * Context: Kev, 2026-12-05: "in parity with the iPhone on text - we also need
 * our Default Serif font, dyslexia, bionic reader".
 * Confidence: 0.8. Seen on an emulator, not yet read by Kev on a phone.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 (later) — Kev: "I do think Serif should be
 * the default Chat Font". Serif is the default now, so the system font's card is named
 * "System" (it said "Default"); its saved value "standard" is unchanged, so a choice
 * already made stays. Android departs from the iPhone here on Kev's word. Confidence 0.85.
 */
enum class ReadingMode(
    /** What is saved: the iPhone's raw value. */
    val key: String,
    val displayName: String,
    /** One line under the picker saying what this mode does. */
    val detail: String,
) {
    STANDARD("standard", "System", "The system font — clean and familiar."),
    SERIF("serif", "Serif", "A serif face; some readers find the strokes easier to track."),
    DYSLEXIA("dyslexia", "Dyslexia-friendly", "OpenDyslexic — weighted letterforms + roomier spacing."),
    BIONIC("bionic", "Bionic reader", "Bolds the start of each word to guide the eye."),
    ;

    /** Size, line height and spacing for an answer in this mode. */
    val typography: ChatTypography
        get() = if (this == DYSLEXIA) ChatTypography.DYSLEXIA else ChatTypography.IPHONE

    /** Whether word starts are drawn bold ([BionicText]). */
    val boldsWordStarts: Boolean get() = this == BIONIC

    companion object {
        /** The preference this is saved under: the iPhone's `@AppStorage` key. */
        const val PREF_KEY = "readingMode"

        /** Serif, Kev's call for Android (2026-12-05); the iPhone's default is the system font. */
        val default: ReadingMode = SERIF

        fun fromKey(key: String?): ReadingMode = entries.firstOrNull { it.key == key } ?: default
    }
}
