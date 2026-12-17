package app.m1k3.ai.assistant.avatar

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import app.m1k3.ai.assistant.design.theme.MaTheme
import app.m1k3.ai.domain.avatar.ChatBackdropTreatment
import app.m1k3.ai.domain.avatar.FaceChoice

/**
 * The face behind the chat: one full-screen avatar across the whole
 * conversation, as on the iPhone app (`ChatBackdrop`), instead of a boxed hero
 * that leaves when the first message is sent. It blooms at rest and recedes
 * (dimmer, softer, still) while M1K3 is working ([isReading]) or the user is
 * writing ([isTyping]); the rule is [ChatBackdropTreatment], shared with the tests.
 *
 * Behind the face is [LifeBackdrop], Conway's Game of Life in dim pixels
 * (Kev's idea, 2026-12-04), which is also what a phone sees when the 3D
 * face has to fall back.
 *
 * It stays mounted for the life of the chat screen, which also means the 3D
 * view is created once and torn down once. Decorative: screen readers skip it.
 *
 * Verify-by-launch: the treatment rule is unit-tested; the blur (Android 12+
 * only), the fade and the 3D view under them are a hand check on a phone.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.65. Seen on the
 * emulator only, where the GPU is software. Prior: none (new file); the face
 * itself is [PhosphorFoxHero].
 *
 * Review: Kev + claude-fable-5.2, 2026-12-04 (same day) — the Life field
 * ([LifeBackdrop]) goes behind the face. It follows the avatar's activity and
 * ignores the receded freeze on purpose: thinking and speaking are when Kev
 * asked for it to move. Seen running on the Pixel 9a. Confidence 0.6.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-04 (later) — the reduce-motion and
 * battery-saver reads are shared with the voice screen, which draws the Life
 * field too. No behaviour change here. Confidence unchanged.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-04 (evening) — takes the face the
 * user picked in Settings ([FaceChoice]): the fox as before, the pixel face
 * (the 3D view is never built), or none (the Life field alone). Seen on an
 * emulator for all three. Confidence 0.65.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-05 — passes a debug build's "force
 * the fox" switch through to the 3D gate. Confidence unchanged.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 (later) — the Life field keeps clear
 * of the face's box (Kev: "the pixelation draws over the avatar too"), and three
 * previews with the fox forced on, for measuring its cost on a device with no
 * brain. Confidence 0.65.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 (fox turntable) — passes the chat's [FoxSteer] to the
 * fox, so a sideways drag on an empty chat turns it. Confidence unchanged.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-17 — the pixel face here is the 3D one ([PixelFaceSolidAvatar]),
 * as on the iPhone. Receded, it holds the pose it had, and the Life field keeps clear of its whole matrix,
 * corners included. Seen on the emulator. Confidence 0.6.
 */
@Composable
fun ChatBackdrop(
    state: AvatarState,
    brainReady: Boolean,
    isReading: Boolean,
    isTyping: Boolean,
    modifier: Modifier = Modifier,
    face: FaceChoice = FaceChoice.default,
    forceFox: Boolean = false,
    steer: FoxSteer? = null,
) {
    val context = LocalContext.current
    val reduceMotion = remember(context) { animationsOff(context) }
    val lowPower = remember(context, state.activity) { powerSaving(context) }
    val treatment =
        ChatBackdropTreatment.resolve(
            isReading = isReading,
            isTyping = isTyping,
            reduceMotion = reduceMotion,
            lowPower = lowPower,
        )
    val fade = if (reduceMotion) 0 else 450
    val opacity by animateFloatAsState(treatment.opacity, tween(fade), label = "backdropOpacity")
    val scale by animateFloatAsState(treatment.scale, tween(fade), label = "backdropScale")
    val blur by animateFloatAsState(treatment.blur, tween(fade), label = "backdropBlur")

    // The face's box on screen, so the Life field can keep clear of it.
    var faceBounds by remember { mutableStateOf<Rect?>(null) }
    // The 3D pixel face fills its box with cubes, so the field keeps clear of the matrix itself, corners and all.
    var solidFace by remember { mutableStateOf(false) }
    Box(modifier = modifier.fillMaxSize().clearAndSetSemantics { }) {
        // Behind the face: the Life field. It keeps moving while M1K3 thinks and
        // speaks (that is when it is meant to be seen), and holds still only for
        // reduce motion and battery saver.
        LifeBackdrop(
            mood = state.activity.lifeMood(),
            animate = !reduceMotion && !lowPower,
            dim = if (isReading || isTyping) LIFE_DIM_BEHIND_TEXT else 1f,
            keepClearOf = if (face.showsFace) faceBounds?.let { if (solidFace) pixelFaceSolidBounds(it) else it } else null,
            keepClearToCorners = solidFace,
        )
        // "None" is no face at all: the Life field is the whole backdrop.
        if (face.showsFace) {
            PhosphorFoxHero(
                state = state,
                brainReady = brainReady,
                // The pixel face is the 3D gate's own fallback, so "not wanted" is all it takes.
                userEnabled = face.wants3D,
                forced = forceFox,
                animate = treatment.animatesMotion,
                steer = steer,
                fallbackSolid = true,
                onSolidFace = { solidFace = it },
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 56.dp, start = 24.dp, end = 24.dp)
                        .fillMaxWidth()
                        .fillMaxHeight(FACE_HEIGHT_FRACTION)
                        .onGloballyPositioned { faceBounds = it.boundsInRoot() }
                        .graphicsLayer {
                            alpha = opacity
                            scaleX = scale
                            scaleY = scale
                        }.blur(blur.dp),
            )
        }
    }
}

// Previews with the fox forced on, for looking and for measuring frame cost on a
// device with no brain loaded (debug builds start them with PreviewActivity).
@androidx.compose.ui.tooling.preview.Preview
@Composable
internal fun ChatBackdropFoxPreview() =
    MaTheme {
        ChatBackdrop(state = AvatarState(), brainReady = true, isReading = false, isTyping = false, forceFox = true)
    }

@androidx.compose.ui.tooling.preview.Preview
@Composable
internal fun ChatBackdropFoxSpeakingPreview() =
    MaTheme {
        ChatBackdrop(
            state = AvatarState(activity = AvatarActivity.SPEAKING),
            brainReady = true,
            isReading = false,
            isTyping = false,
            forceFox = true,
        )
    }

@androidx.compose.ui.tooling.preview.Preview
@Composable
internal fun ChatBackdropFoxRecededPreview() =
    MaTheme {
        ChatBackdrop(state = AvatarState(), brainReady = true, isReading = true, isTyping = false, forceFox = true)
    }

// The pixel face as the chat shows it (the 3D one), over the Life field: at rest, at work, and receded.
@androidx.compose.ui.tooling.preview.Preview
@Composable
internal fun ChatBackdropPixelFacePreview() =
    MaTheme {
        ChatBackdrop(state = AvatarState(), brainReady = true, isReading = false, isTyping = false, face = FaceChoice.PIXEL_FACE)
    }

@androidx.compose.ui.tooling.preview.Preview
@Composable
internal fun ChatBackdropPixelFaceThinkingPreview() =
    MaTheme {
        ChatBackdrop(
            state = AvatarState(activity = AvatarActivity.THINKING),
            brainReady = true,
            isReading = false,
            isTyping = false,
            face = FaceChoice.PIXEL_FACE,
        )
    }

@androidx.compose.ui.tooling.preview.Preview
@Composable
internal fun ChatBackdropPixelFaceRecededPreview() =
    MaTheme {
        ChatBackdrop(state = AvatarState(), brainReady = true, isReading = true, isTyping = false, face = FaceChoice.PIXEL_FACE)
    }

/** The Life field's brightness behind a transcript or a draft, as a share of its own. */
private const val LIFE_DIM_BEHIND_TEXT = 0.6f

/** The face takes the top of the screen; the wordmark sits under it at [WORDMARK_HEIGHT_FRACTION]. */
private const val FACE_HEIGHT_FRACTION = 0.52f

/** Where the wordmark sits, as a fraction of the screen's height: the iPhone app's 66.5%. */
const val WORDMARK_HEIGHT_FRACTION = 0.665f

internal fun animationsOff(context: Context): Boolean =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

internal fun powerSaving(context: Context): Boolean =
    (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
