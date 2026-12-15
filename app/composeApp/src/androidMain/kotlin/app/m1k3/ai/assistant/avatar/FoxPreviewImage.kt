package app.m1k3.ai.assistant.avatar

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import app.m1k3.ai.domain.avatar.FoxPreview

/**
 * The Phosphor Fox as a picture ([FoxPreview]): drawn frames, no 3D view, so it can be shown where
 * no brain is loaded yet. Still on its first frame when [animate] is false (reduce motion, battery
 * saver). A frame that will not load is skipped; with none, nothing is drawn.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-15. Prior: none (new file). Confidence 0.7 (see FoxPreview).
 */
@Composable
fun FoxPreviewImage(
    modifier: Modifier = Modifier,
    animate: Boolean = true,
) {
    val context = LocalContext.current
    val frames: List<ImageBitmap> =
        remember(context) {
            (0 until FoxPreview.FRAMES).mapNotNull { index ->
                runCatching { context.assets.open(FoxPreview.asset(index)).use { BitmapFactory.decodeStream(it) }?.asImageBitmap() }.getOrNull()
            }
        }
    if (frames.isEmpty()) return
    var frame by remember { mutableIntStateOf(0) }
    LaunchedEffect(animate, frames.size) {
        if (!animate) return@LaunchedEffect
        var start = -1L
        while (true) {
            withFrameMillis { now ->
                if (start < 0) start = now
                frame = FoxPreview.frameAt(now - start) % frames.size
            }
        }
    }
    Image(
        bitmap = frames[frame.coerceIn(0, frames.lastIndex)],
        // Decorative: the picker under it names the face.
        contentDescription = null,
        modifier = modifier,
        contentScale = ContentScale.Fit,
        // Drawn small and shown large: kept crisp, like the pixel face beside it.
        filterQuality = FilterQuality.None,
    )
}
