package app.m1k3.ai.domain.avatar

/**
 * A picture of the Phosphor Fox for first run: [FRAMES] drawn frames of it looking about, shown
 * one after another. A picture, not the fox itself: the 3D fox only mounts once a brain is loaded
 * with memory to spare ([Companion3DPolicy]), and first run has no brain yet, so until now picking
 * the fox there changed nothing on screen.
 *
 * The frames are every other one of the 48 the Claude Code mod bakes from the same model
 * (`.claude/skills/m1k3/assets/frames/phosphor-Survey-*`), baked at 16 a second, so every other one plays at 8. Model: Fox, Khronos glTF Sample
 * Assets (PixelMannen; rig and clips tomkranis), the same one the app ships as `companions/fox.glb`.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-15. Prior: none (new file).
 * Context: Kev: "adding the fox to the onboarding - it doesn't switch when I selected it".
 * Confidence: 0.75. Seen on the m1k3_dev emulator; not on a phone.
 */
object FoxPreview {
    const val FRAMES = 24
    const val FRAME_MS = 125L

    /** The frame to show [elapsedMs] after the picture appeared. */
    fun frameAt(elapsedMs: Long): Int = ((elapsedMs.coerceAtLeast(0) / FRAME_MS) % FRAMES).toInt()

    /** The app asset a frame is drawn from. */
    fun asset(frame: Int): String = "companions/fox_preview/${frame.toString().padStart(2, '0')}.png"
}

/** What first run shows above "Pick a face." for each pick. */
enum class FirstRunFace {
    PIXEL_FACE,
    FOX_PICTURE,
    NOTHING,
    ;

    companion object {
        fun of(choice: FaceChoice): FirstRunFace =
            when (choice) {
                FaceChoice.PHOSPHOR_FOX -> FOX_PICTURE
                FaceChoice.PIXEL_FACE -> PIXEL_FACE
                FaceChoice.NONE -> NOTHING
            }
    }
}
