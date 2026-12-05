package app.m1k3.ai.domain.avatar

/**
 * What the 3D fox may cost the GPU per frame. It sits under a CRT skin that pixelates it anyway,
 * so it is drawn at half the width and height (a quarter of the pixels) and scaled up, with a
 * smaller, shallower bloom and no anti-aliasing. The chat's brain (Big on LiteRT's GPU) shares the
 * same GPU, so every pixel the fox does not draw is one the answer can have.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file)
 * Context: Kev: "Is there no way to optimize the fox in?" (the fox ran 2D beside Big, and was not
 * smooth when it ran 3D).
 * Confidence: 0.7: cheaper by construction; whether it looks right and runs smoothly is a Pixel check.
 */
object FoxRender {
    /** The fraction of the view's width and of its height the fox is drawn at. */
    const val SCALE = 0.5f

    /** The bloom buffer's size in pixels (Filament's default is 384). */
    const val BLOOM_RESOLUTION = 256

    /** The bloom's blur levels (Filament's default is 6). */
    const val BLOOM_LEVELS = 4
}
