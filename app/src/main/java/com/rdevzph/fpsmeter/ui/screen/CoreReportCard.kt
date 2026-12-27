package com.rdevzph.fpsmeter.ui.screen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rdevzph.fpsmeter.model.FpsSessionRecord

private val CrGroupColors = listOf(
    Color(0xFF4FC3F7), Color(0xFFFFB74D), Color(0xFFE57373), Color(0xFFBA68C8), Color(0xFF81C784)
)

/**
 * Compact per-core report. Reads the per-core summary saved in each FpsSessionRecord (written while
 * recording with Per-Core CPU Logging on), so it follows the selected-session / all-sessions choice
 * of the screen. Core count and cluster layout come from the saved data, never from assumptions:
 * with an unknown layout every core uses one neutral color.
 */
@Composable
fun CoreReportCard(sessions: List<FpsSessionRecord>) {
    val report = remember(sessions) { buildCoreReport(sessions) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "CPU Core Breakdown",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (report != null && report.secondsCovered > 0) {
                    Text(
                        text = "${report.secondsCovered}s recorded",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            if (report == null) {
                Text(
                    text = "No per-core data for this selection. Turn on Per-Core CPU Logging in Heavy Metrics and record a new session. Older sessions don't have it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                CrBody(report)
            }
        }
    }
}

/** Cluster color, or the neutral color when the layout is unknown. */
private fun crColor(report: CoreReportData, core: Int, neutral: Color): Color {
    val group = report.clusters.indexOfFirst { core in it }
    return if (group < 0) neutral else CrGroupColors[group % CrGroupColors.size]
}

@Composable
private fun CrBody(report: CoreReportData) {
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val neutral = MaterialTheme.colorScheme.primary
    val n = report.coreCount

    // Busiest core by average; N/A if no core has a reading at all
    val busiest = report.busiestCore
    val busiestAvg = report.avg.getOrElse(busiest) { -1 }
    val highestPeak = report.peak.maxOrNull() ?: -1
    val peakCore = if (highestPeak >= 0) report.peak.indexOf(highestPeak) else -1
    val busiestColor = crColor(report, busiest, neutral)
    val busyShare = report.busyPercent.getOrElse(busiest) { -1 }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        CrTile(
            "BUSIEST CORE",
            if (busiestAvg >= 0) "C$busiest" else "N/A",
            if (busiestAvg >= 0) "avg $busiestAvg%" else "no readings",
            busiestColor, Modifier.weight(1f)
        )
        CrTile(
            "HIGHEST PEAK",
            if (highestPeak >= 0) "$highestPeak%" else "N/A",
            if (peakCore >= 0) "on C$peakCore" else "no readings",
            if (peakCore >= 0) crColor(report, peakCore, neutral) else labelColor, Modifier.weight(1f)
        )
        CrTile(
            "TIME AT 90%+",
            if (busyShare >= 0) "$busyShare%" else "N/A",
            if (busyShare >= 0) "on C$busiest" else "no readings",
            busiestColor, Modifier.weight(1f)
        )
    }

    Spacer(Modifier.height(12.dp))

    // Two columns: first half of the cores on the left, second half on the right (C0|C4, C1|C5 ... for 8 cores).
    // Row count follows the real core count; an odd count simply leaves one empty cell.
    val rows = (n + 1) / 2
    for (r in 0 until rows) {
        val right = r + rows
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CrCell(report, r, neutral, Modifier.weight(1f))
            Spacer(Modifier.width(14.dp))
            if (right < n) {
                CrCell(report, right, neutral, Modifier.weight(1f))
            } else {
                Spacer(Modifier.weight(1f))
            }
        }
    }

    // Cluster averages, only when the layout is known
    if (report.clusters.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            report.clusters.forEachIndexed { g, range ->
                val values = range.map { report.avg.getOrElse(it) { -1 } }.filter { it >= 0 }
                if (values.isNotEmpty()) {
                    val label = if (range.first == range.last) "C${range.first}" else "C${range.first}-${range.last}"
                    Text(
                        text = "$label avg ${values.average().toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = CrGroupColors[g % CrGroupColors.size]
                    )
                }
            }
        }
    }

    // Busiest core each second
    val timeline = report.timeline
    if (timeline.count { it >= 0 } >= 2) {
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Busiest core each second",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = labelColor
        )
        Spacer(Modifier.height(4.dp))
        val gridColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
        Canvas(modifier = Modifier.fillMaxWidth().height(48.dp)) {
            val count = timeline.size
            drawLine(color = gridColor, start = Offset(0f, 0f), end = Offset(size.width, 0f), strokeWidth = 1f)
            drawLine(color = gridColor, start = Offset(0f, size.height), end = Offset(size.width, size.height), strokeWidth = 1f)
            val path = Path()
            var penDown = false
            for (i in 0 until count) {
                val v = timeline[i]
                if (v < 0) {
                    penDown = false
                    continue
                }
                val x = size.width * i / (count - 1)
                val y = size.height * (1f - v / 100f)
                if (penDown) {
                    path.lineTo(x, y)
                } else {
                    path.moveTo(x, y)
                    penDown = true
                }
            }
            drawPath(path = path, color = busiestColor, style = Stroke(width = 2f, cap = StrokeCap.Round))
        }
    }

    Spacer(Modifier.height(6.dp))
    Text(
        text = "Device-wide load from /proc/stat, once per second while recording. A busy core is a hint, not proof of a bottleneck.",
        style = MaterialTheme.typography.labelSmall,
        color = labelColor
    )
}

@Composable
private fun CrCell(report: CoreReportData, core: Int, neutral: Color, modifier: Modifier) {
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val avg = report.avg.getOrElse(core) { -1 }
    val color = crColor(report, core, neutral)
    val isBusiest = core == report.busiestCore && avg >= 0

    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "C$core",
            modifier = Modifier.width(24.dp),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            fontWeight = if (isBusiest) FontWeight.Bold else FontWeight.Normal,
            color = if (isBusiest) color else labelColor
        )
        Canvas(modifier = Modifier.weight(1f).height(8.dp)) {
            drawRect(color = trackColor, size = size)
            if (avg >= 0) {
                drawRect(color = color, size = Size(size.width * avg / 100f, size.height))
            }
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = if (avg >= 0) "$avg%" else "N/A",
            modifier = Modifier.width(34.dp),
            textAlign = TextAlign.End,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            fontWeight = if (isBusiest) FontWeight.Bold else FontWeight.Normal,
            color = if (avg >= 0) MaterialTheme.colorScheme.onSurface else labelColor
        )
    }
}

@Composable
private fun CrTile(label: String, value: String, sub: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
            fontWeight = FontWeight.Bold,
            color = color,
            maxLines = 1
        )
        Text(
            text = sub,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}
