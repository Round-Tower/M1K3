package app.m1k3.ai.assistant.ui

import app.m1k3.ai.assistant.design.feedback.clickableFelt
import app.m1k3.ai.assistant.design.feedback.feel
import app.m1k3.ai.assistant.design.feedback.feelChange
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaRadius
import app.m1k3.ai.assistant.design.tokens.MaSpacing
import app.m1k3.ai.assistant.design.tokens.MaTypography

/**
 * LicensesScreen — Full attribution for all open source libraries and assets.
 *
 * Every project we ship stands on the shoulders of open source work.
 * This screen gives credit where credit is due.
 *
 * The rest of the old "Meta Screens" (About/Help/Feedback/Privacy/Export) were
 * retired in the chat-is-the-app reduction pass — their content either duplicated
 * Settings → About, or was a TODO stub with no real behaviour to preserve.
 *
 * — MurphySig (https://murphysig.dev) | confidence: high | context: pure Compose, no deps
 *
 * Review: Kev + claude-fable-5.2, 2026-12-05. The entries moved to `LicenseCatalogue` so a test can
 * hold them to the build (`LicenseCatalogueTest`); this file now only draws them. The list itself
 * had drifted (old versions, libraries that had left, four uncredited); see that file's note.
 */
@Composable
fun LicensesScreen(onBack: () -> Unit = {}) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MaColors.bgPrimary())
                .verticalScroll(rememberScrollState())
                .padding(horizontal = MaSpacing.base),
    ) {
        Spacer(modifier = Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
        Spacer(modifier = Modifier.height(MaSpacing.lg))

        IconButton(onClick = feel(onClick = onBack)) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                tint = MaColors.textPrimary(),
            )
        }
        Spacer(modifier = Modifier.height(MaSpacing.xs))

        // Header
        Text(
            text = "Open Source",
            style = MaTypography.displayMedium,
            fontWeight = FontWeight.Bold,
            color = MaColors.accent(),
        )
        Spacer(modifier = Modifier.height(MaSpacing.xs))
        Text(
            text = "Built on the shoulders of giants.",
            style = MaTypography.bodyMedium,
            color = MaColors.textSecondary(),
        )

        Spacer(modifier = Modifier.height(MaSpacing.xl))

        LicenseCatalogue.groups.forEachIndexed { index, group ->
            if (index > 0) Spacer(modifier = Modifier.height(MaSpacing.base))
            LicenseSection(title = group.title, entries = group.entries)
        }

        Spacer(modifier = Modifier.height(48.dp))
    }
}

// ─────────────────────────────────────────────────────────────
// License composables
// ─────────────────────────────────────────────────────────────

@Composable
private fun LicenseSection(
    title: String,
    entries: List<LicenseEntry>,
) {
    val sectionShape = RoundedCornerShape(MaRadius.md)

    Column(verticalArrangement = Arrangement.spacedBy(MaSpacing.sm)) {
        // Section label — small ALL-CAPS
        Text(
            text = title.uppercase(),
            style = MaTypography.labelSmall,
            color = MaColors.accent(),
            modifier = Modifier.padding(start = MaSpacing.xs, bottom = MaSpacing.xs),
        )

        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(sectionShape)
                    .background(MaColors.bgElevated())
                    .border(1.dp, MaColors.borderSubtle(), sectionShape),
        ) {
            entries.forEachIndexed { index, entry ->
                LicenseEntryRow(entry = entry)
                if (index < entries.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = MaSpacing.md),
                        color = MaColors.borderSubtle(),
                    )
                }
            }
        }
    }
}

@Composable
private fun LicenseEntryRow(entry: LicenseEntry) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(MaSpacing.md),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name,
                style = MaTypography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaColors.textPrimary(),
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text =
                    buildString {
                        append(entry.author)
                        entry.version?.let { append(" · $it") }
                    },
                style = MaTypography.labelSmall,
                color = MaColors.textMuted(),
            )
            entry.description?.let { desc ->
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = desc,
                    style = MaTypography.labelSmall,
                    color = MaColors.textMuted(),
                )
            }
        }

        Spacer(modifier = Modifier.width(MaSpacing.sm))
        LicenseBadge(entry.license, entry.licenseType)
    }
}

@Composable
private fun LicenseBadge(
    label: String,
    type: LicenseType,
) {
    val (bgColor, textColor) =
        when (type) {
            LicenseType.CC0, LicenseType.MIT -> MaColors.Success.copy(alpha = 0.12f) to MaColors.Success
            LicenseType.APACHE -> MaColors.Info.copy(alpha = 0.12f) to MaColors.Info
            LicenseType.CCBY, LicenseType.OFL -> MaColors.accent().copy(alpha = 0.12f) to MaColors.accent()
            LicenseType.BSD, LicenseType.TERMS -> MaColors.TextMuted.copy(alpha = 0.12f) to MaColors.TextMuted
        }

    Box(
        modifier =
            Modifier
                .clip(RoundedCornerShape(MaRadius.sm))
                .background(bgColor)
                .padding(horizontal = 6.dp, vertical = 3.dp),
    ) {
        Text(
            text = label,
            style = MaTypography.labelSmall,
            color = textColor,
            fontWeight = FontWeight.Medium,
        )
    }
}
