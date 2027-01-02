package xyz.draumaz.tabletka.features.journal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import xyz.draumaz.tabletka.R
import xyz.draumaz.tabletka.design.ChartSeries
import xyz.draumaz.tabletka.design.SpringIconButton
import xyz.draumaz.tabletka.domain.doseFormatted
import kotlin.math.roundToInt

internal data class CurveReading(val line: ChartSeries, val level: Double, val value: String)

internal fun SessionCurve.readAt(timeMs: Long, percent: (Int) -> String = { "$it% of peak" }): CurveReading? {
    val level = levelAt(line.points, timeMs)?.coerceIn(0.0, 1.0) ?: return null
    val value = if (body == null) {
        percent((level * 100).roundToInt())
    } else {
        "${(level * body.peakAmount).doseFormatted()} ${body.unit}"
    }
    return CurveReading(line, level, value)
}

@Composable
internal fun SessionReadout(
    curves: List<SessionCurve>, time: String?, readings: List<CurveReading>, onClear: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (time == null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for ((line, body) in curves.take(4)) {
                    val mixed = body != null && curves.count { it.line.label == line.label } > 1
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.size(8.dp).background(line.color, CircleShape))
                        Text(if (mixed) "${line.label} · ${body.unit}" else line.label,
                            style = type.labelSmall, color = colors.onSurfaceVariant)
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp),
                    itemVerticalAlignment = Alignment.CenterVertically, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        time, Modifier.background(colors.primaryContainer, CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
                        style = type.titleSmallEmphasized.copy(fontFeatureSettings = "tnum"), color = colors.onPrimaryContainer,
                    )
                    Text(stringResource(R.string.chart_estimates), style = type.labelMedium, color = colors.onSurfaceVariant)
                }
                SpringIconButton(onClear, Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.clear_marker))
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // Keep the layout stable as a number gains or loses a digit during a drag.
                val stacked = maxWidth < 264.dp * LocalDensity.current.fontScale
                val numeric = type.labelMediumEmphasized.copy(fontFeatureSettings = "tnum")
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (reading in readings) {
                        Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(8.dp).background(reading.line.color, CircleShape))
                            Column(Modifier.weight(1f)) {
                                Text(reading.line.label, style = type.labelMedium, color = colors.onSurfaceVariant)
                                if (stacked) Text(reading.value, style = numeric)
                            }
                            if (!stacked) Text(reading.value, style = numeric, textAlign = TextAlign.End)
                        }
                    }
                }
            }
        }
        if (curves.isEmpty()) {
            Text(stringResource(R.string.no_amount_estimate), style = type.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}
