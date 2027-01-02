package xyz.draumaz.tabletka.features.journal

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import xyz.draumaz.tabletka.R

@Composable
internal fun SessionEffectEstimates(reading: EffectReading?, timeLabel: String?, excludedCount: Int) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = colors.surfaceContainer) {
        BoxWithConstraints(Modifier.padding(16.dp)) {
            val scale = LocalDensity.current.fontScale
            val width = maxWidth / scale
            val twoColumns = width >= 296.dp
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    itemVerticalAlignment = Alignment.CenterVertically,
                    maxItemsInEachRow = if (twoColumns) 2 else 1,
                ) {
                    val title = if (twoColumns && width < 343.dp) type.titleSmallEmphasized else type.titleMediumEmphasized
                    Text(stringResource(R.string.effect_estimates), Modifier.padding(end = 8.dp), style = title)
                    if (reading != null) {
                        // Reserve the day offset so crossing midnight doesn't reflow the header.
                        Text(
                            timeLabel ?: stringResource(R.string.peaks),
                            modifier = if (twoColumns) Modifier.widthIn(min = 76.dp * scale) else Modifier,
                            style = type.labelMediumEmphasized.copy(fontFeatureSettings = "tnum"),
                            textAlign = TextAlign.End,
                            color = colors.primary,
                        )
                    }
                }
                if (reading == null) {
                    Text(stringResource(R.string.no_effect_estimates), style = type.bodyMedium, color = colors.onSurfaceVariant)
                    return@Column
                }
                // At larger text sizes put each value beside its label, then stack at the narrowest widths.
                FlowRow(
                    Modifier.fillMaxWidth(),
                    maxItemsInEachRow = if (twoColumns) 2 else 1,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val inline = !twoColumns && width >= 210.dp
                    val cell = Modifier.weight(1f)
                    EffectValue(stringResource(R.string.mood), reading.mood, inline, cell)
                    EffectValue(stringResource(R.string.focus_label), reading.focus, inline, cell)
                    EffectValue(stringResource(R.string.body_label), reading.body, inline, cell)
                    EffectValue(stringResource(R.string.hr_shift), reading.hrShift, inline, cell)
                }
                if (excludedCount > 0) {
                    val skipped = pluralStringResource(R.plurals.entries, excludedCount, excludedCount)
                    Text(stringResource(R.string.exclude_count, skipped), style = type.bodySmall, color = colors.onSurfaceVariant)
                }
                Text(stringResource(R.string.estimate_disclaimer), style = type.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun EffectValue(label: String, value: String, inline: Boolean, modifier: Modifier) {
    FlowRow(
        modifier.semantics(mergeDescendants = true) {},
        maxItemsInEachRow = if (inline) 2 else 1,
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmallEmphasized.copy(fontFeatureSettings = "tnum"))
    }
}
