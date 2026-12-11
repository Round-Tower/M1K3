package app.m1k3.ai.assistant.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.m1k3.ai.assistant.design.theme.MaTheme
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.domain.download.DownloadKind

/*
 * The download pictures, laid out to be LOOKED at: on a debug build, with no brain loaded,
 *
 *   adb -s <emulator> shell am start -S -n app.m1k3/androidx.compose.ui.tooling.PreviewActivity \
 *     --es composable app.m1k3.ai.assistant.design.components.DownloadGlyphPreviewsKt.DownloadGlyphSheetPreview
 *
 * and the same with DownloadArrivalPreview. The sheet shows every picture as a download would move
 * it: nothing yet, 15, 40, 75 and 100 percent, then landed; and once more at 28 dp and 72 dp, the
 * smallest and largest it is meant to read at.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.5: it compiles;
 * it had been opened on no screen when this was written.
 * Context: Kev, 2026-12-11: "downloads should be handled via the user accepting them, with a nice
 * animation for each required".
 */

private val steps: List<Pair<String, Int?>> = listOf("WAIT" to null, "0" to 0, "15" to 15, "40" to 40, "75" to 75, "100" to 100)

@androidx.compose.ui.tooling.preview.Preview(widthDp = 412, heightDp = 892)
@Composable
fun DownloadGlyphSheetPreview() =
    MaTheme {
        Column(
            modifier = Modifier.fillMaxSize().background(MaColors.BgPrimary).padding(horizontal = 12.dp, vertical = 40.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text = "", style = pixelStyle(size = 12.sp), modifier = Modifier.width(52.dp))
                for ((label, _) in steps) {
                    Text(
                        text = label,
                        style = pixelStyle(size = 12.sp, color = MaColors.Ink.copy(alpha = 0.6f)),
                        modifier = Modifier.width(36.dp),
                    )
                }
                Text(
                    text = "DONE",
                    style = pixelStyle(size = 12.sp, color = MaColors.Ink.copy(alpha = 0.6f)),
                    modifier = Modifier.width(36.dp),
                )
            }
            for (kind in DownloadKind.entries) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(text = kind.name, style = pixelStyle(size = 12.sp), modifier = Modifier.width(52.dp), maxLines = 1)
                    for ((_, percent) in steps) {
                        DownloadGlyphView(kind = kind, percent = percent, modifier = Modifier.size(36.dp))
                    }
                    DownloadGlyphView(kind = kind, percent = 100, landed = true, modifier = Modifier.size(36.dp))
                }
            }
            // The smallest and the largest it is meant to read at, part-way down.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "28 DP",
                    style = pixelStyle(size = 12.sp, color = MaColors.Ink.copy(alpha = 0.6f)),
                    modifier = Modifier.width(52.dp),
                )
                for (kind in DownloadKind.entries) {
                    DownloadGlyphView(kind = kind, percent = 60, modifier = Modifier.size(28.dp))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (kind in DownloadKind.entries) {
                    DownloadGlyphView(kind = kind, percent = 60, modifier = Modifier.size(72.dp))
                }
            }
            // With the phone's animations off: the fill alone.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "STILL",
                    style = pixelStyle(size = 12.sp, color = MaColors.Ink.copy(alpha = 0.6f)),
                    modifier = Modifier.width(52.dp),
                )
                DownloadGlyphView(kind = DownloadKind.NOTES, percent = null, animate = false)
                DownloadGlyphView(kind = DownloadKind.NOTES, percent = 40, animate = false)
                DownloadGlyphView(kind = DownloadKind.NOTES, percent = 100, landed = true, animate = false)
            }
        }
    }

@androidx.compose.ui.tooling.preview.Preview(widthDp = 412, heightDp = 892)
@Composable
fun DownloadArrivalPreview() =
    MaTheme {
        Column(
            modifier = Modifier.fillMaxSize().background(MaColors.BgPrimary).padding(horizontal = 20.dp, vertical = 48.dp),
            verticalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            DownloadArrival(kind = DownloadKind.BRAIN, title = "LIL", line = "WAITING FOR THE FIRST BYTES", percent = null)
            DownloadArrival(kind = DownloadKind.ENGINE, title = "BIG ON LITERT", line = "390 MB OF 2.6 GB", percent = 15)
            DownloadArrival(kind = DownloadKind.NOTES, title = "NOTES SEARCH", line = "128 MB OF 318 MB", percent = 40)
            DownloadArrival(kind = DownloadKind.VOICE, title = "M1K3'S VOICE", line = "70 MB OF 93 MB", percent = 75)
            DownloadArrival(kind = DownloadKind.EYES, title = "EYES AND EARS", line = "HERE. READY TO LOOK.", percent = 100, landed = true)
            DownloadArrival(kind = DownloadKind.NOTES, title = "NOTES SEARCH", line = "128 MB OF 318 MB", percent = 40, animate = false)
        }
    }
