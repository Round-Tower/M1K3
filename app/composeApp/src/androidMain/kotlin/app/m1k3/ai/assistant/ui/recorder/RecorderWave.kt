package app.m1k3.ai.assistant.ui.recorder

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.domain.recorder.Waveform

/**
 * The recorder's picture: a row of columns built from square cells, mirrored about a middle line
 * that is always there. One drawing serves three moments.
 *
 * - **Recording** ([live]): the newest moment is the rightmost column, drawn brightest; older
 *   ones dim towards the left, as sound that has gone by.
 * - **Transcribing**: the whole recording, with the columns the brain has written down
 *   ([washed], from the left) in the accent colour and the rest waiting in grey.
 * - **Playing**: the column the sound has reached ([playhead]) is bright, what has played stays
 *   lit, and what is to come waits dimmer.
 *
 * Nothing here moves by itself: every change is new sound, a finished piece or the playhead, so
 * there is no motion to switch off for Reduce Motion or battery saver. It says nothing to a
 * screen reader; the words beside it (the time, "Transcribing 2 of 5") carry what it shows.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file). Look's `LevelBars` is the nearest relative: round bars, one colour.
 * Context: Kev, 2026-12-09: "would love a recorder with a beautiful visualizer". Square cells
 * because M1K3's face and its titles are made of pixels.
 * Confidence: 0.5. The cell arithmetic is the domain's ([Waveform], tested); this drawing has
 * been judged by nobody's eye yet, Kev's least of all.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-09 — Kev, having seen it on his Pixel: "The visualizer
 * does look amazing tho". It takes its height in [rows] now, for the stage. Confidence 0.7.
 */
@Composable
internal fun RecorderWave(
    columns: List<Float>,
    modifier: Modifier = Modifier,
    live: Boolean = false,
    washed: Int = columns.size,
    playhead: Int? = null,
    /** Cells a column can light on each side of the middle line: more for the stage, where it is the picture. */
    rows: Int = Waveform.ROWS,
) {
    val accent = MaterialTheme.colorScheme.primary
    val waiting = MaColors.TextMuted
    val line = MaColors.BorderStrong
    val head = MaColors.Ink
    Canvas(modifier.clearAndSetSemantics { }) {
        if (columns.isEmpty()) return@Canvas
        // Square cells: as large as both the width and the height allow.
        val slot = minOf(size.width / columns.size, size.height / (rows * 2 + 1))
        val cell = slot * CELL_FILL
        val left = (size.width - slot * columns.size) / 2f
        val middle = size.height / 2f

        fun cellAt(
            column: Int,
            row: Int,
            color: Color,
        ) = drawRect(
            color = color,
            topLeft = Offset(left + column * slot + (slot - cell) / 2f, middle + row * slot - cell / 2f),
            size = Size(cell, cell),
        )

        columns.forEachIndexed { column, level ->
            val lit = Waveform.cells(level, rows)
            val newest = live && column == columns.lastIndex
            val base =
                when {
                    newest || column == playhead -> head
                    // Playing: what has played is lit and what is to come waits, written down or not.
                    playhead != null -> if (column < playhead) accent else waiting
                    column < washed -> accent
                    else -> waiting
                }
            // Sound that has gone by dims towards the left while recording; a still picture is even.
            val age = if (live) AGED + (1f - AGED) * (column + 1f) / columns.size else 1f
            // The middle line: one cell in every column, lit or not.
            cellAt(column, 0, if (lit > 0) base.copy(alpha = base.alpha * age) else line)
            for (row in 1..lit) {
                // A column is brightest at the line and fades to its tip.
                val reach = 1f - (1f - TIP) * (row.toFloat() / rows)
                val color = base.copy(alpha = base.alpha * age * reach)
                cellAt(column, -row, color)
                cellAt(column, row, color)
            }
        }
    }
}

/** How much of its slot a cell fills; the rest is the gap that makes it read as pixels. */
private const val CELL_FILL = 0.78f

/** How bright the oldest column is beside the newest, while recording. */
private const val AGED = 0.35f

/** How bright the tip of a full column is beside its foot. */
private const val TIP = 0.45f
