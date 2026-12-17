package app.m1k3.ai.assistant.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.m1k3.ai.assistant.chat.ReadingDocument
import app.m1k3.ai.assistant.design.feedback.feel
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaSpacing

/**
 * The document the chat has in hand, above the composer: while it shows, every question is read
 * from that document alone. The X puts it down and the next question is an ordinary turn.
 *
 * Plain body type, not pixel type: a document's title is the person's words, not M1K3's.
 * TalkBack hears "Reading <title>" as the chip arrives (a polite live region).
 */
@Composable
fun ReadingChip(
    reading: ReadingDocument,
    onPutDown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .clip(RoundedCornerShape(16.dp))
                .background(MaColors.bgSecondary())
                .padding(start = MaSpacing.md, end = MaSpacing.xs)
                .semantics(mergeDescendants = false) {
                    liveRegion = LiveRegionMode.Polite
                },
    ) {
        Icon(
            Icons.Default.Book,
            contentDescription = null,
            tint = MaColors.textSecondary(),
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(MaSpacing.sm))
        Text(
            text = "Reading: ${reading.title}",
            color = MaColors.textPrimary(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier =
                Modifier
                    .weight(1f, fill = false)
                    .semantics { contentDescription = "Reading ${reading.title}. Questions are answered from it alone." },
        )
        IconButton(onClick = feel(onClick = onPutDown)) {
            Icon(
                Icons.Default.Close,
                contentDescription = "Stop reading ${reading.title}",
                tint = MaColors.textSecondary(),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/*
Signed: Kev + claude-opus-5.5, 2026-12-17
Prior: Unknown
Context: step 1 of the learning ambition (Read). The chip is the visible half of ChatUiState.reading;
the Documents screen's Ask puts a document here.
Confidence: 0.7 — not yet seen by Kev; the wording "Reading:" is a first try.
*/
