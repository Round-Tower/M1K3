package app.m1k3.ai.domain.avatar

/**
 * The face M1K3 wears behind the chat and in voice mode, as the user picked it
 * in Settings. The iPhone app's list ("Pixel face", the creatures, "None"),
 * with the one creature Android has: the Phosphor Fox.
 *
 * A choice is a wish, not a promise: the fox is 3D and only mounts when
 * [Companion3DPolicy] clears it (a brain loaded, memory to spare), and the
 * pixel face stands in until then. Adding a creature is one entry here plus its
 * model file.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.75. Kev asked for
 * "an avatar selector"; the list, its order and the "None" line are the
 * iPhone's (macos/M1K3iOSApp/CompanionPickerSection.swift). The fox's and the
 * pixel face's lines are mine. Prior: none (new file).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-05 — the fox's line owns up to the
 * memory gate ("or when memory is short"): on Kev's Pixel the gate has kept the
 * fox away every time, and the line said only "while a brain loads".
 */
enum class FaceChoice(
    /** What is saved. The fox and None use the Mac's ids. */
    val key: String,
    val displayName: String,
    /** One line under the picker saying what this choice is. */
    val footer: String,
) {
    PHOSPHOR_FOX(
        key = "PhosphorFox",
        displayName = "Phosphor Fox",
        footer = "A fox drawn in phosphor light. The pixel face stands in while a brain loads, or when memory is short.",
    ),
    PIXEL_FACE(
        key = "pixel-face",
        displayName = "Pixel face",
        footer = "M1K3's face in chat.",
    ),
    NONE(
        key = "avatar-none",
        displayName = "None",
        footer = "No face — just the conversation.",
    ),
    ;

    /** Whether this choice asks for the 3D view (still subject to [Companion3DPolicy]). */
    val wants3D: Boolean get() = this == PHOSPHOR_FOX

    /** False only for [NONE]. */
    val showsFace: Boolean get() = this != NONE

    companion object {
        /** The preference this is saved under. */
        const val PREF_KEY = "selected_avatar"

        val default: FaceChoice = PHOSPHOR_FOX

        fun fromKey(key: String?): FaceChoice = entries.firstOrNull { it.key == key } ?: default

        /** The order the picker lists them in: pixel face, creatures, None. */
        fun picker(): List<FaceChoice> = listOf(PIXEL_FACE, PHOSPHOR_FOX, NONE)
    }
}
