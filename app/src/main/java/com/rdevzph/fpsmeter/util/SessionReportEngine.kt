package com.rdevzph.fpsmeter.util

import com.rdevzph.fpsmeter.model.FpsSessionRecord
import com.rdevzph.fpsmeter.ui.screen.AnalyticsData
import com.rdevzph.fpsmeter.ui.screen.buildCoreReport
import java.util.Locale

/**
 * Factual telemetry summary output model.
 * Purely descriptive, non-prescriptive reporting of hardware performance.
 */
data class FactualSessionReport(
    val sessionDurationSeconds: Long,
    val summaryTitle: String,
    val fpsVerdict: String,
    val cpuVerdict: String,
    val gpuVerdict: String,
    val systemVerdict: String,
    val rawHighlights: List<String>
)

/**
 * Session Reporter Engine.
 * Analyzes continuous HUD log history and post-session trace metrics to generate
 * an objective, factual summary report after gameplay completes ("Produce Result").
 */
object SessionReportEngine {

    fun generateFactualReport(
        stats: AnalyticsData,
        appName: String = "Application",
        sessions: List<FpsSessionRecord> = emptyList()
    ): FactualSessionReport {
        val duration = stats.durationSeconds
        val avgFps = stats.avgFps
        val minFps = stats.minFps
        val maxFps = stats.maxFps
        val low5 = stats.low5Fps

        val fpsVerdictText = when {
            avgFps >= 55 -> String.format(Locale.US, "%s maintained a stable %d FPS average (P99 Low: %.1f FPS).", appName, avgFps, low5)
            avgFps >= 30 -> String.format(Locale.US, "%s averaged %d FPS with frame fluctuations down to %d FPS (P99 Low: %.1f FPS).", appName, avgFps, minFps, low5)
            else -> String.format(Locale.US, "%s operated below 30 FPS, averaging %d FPS (Min: %d FPS).", appName, avgFps, minFps)
        }

        val validCpu = stats.cpuLoadSamples.filter { it >= 0 }
        val avgCpuLoad = if (validCpu.isNotEmpty()) validCpu.average().toInt() else 0

        val coreReport = if (sessions.isNotEmpty()) buildCoreReport(sessions) else null

        val cpuVerdictText = if (coreReport != null && coreReport.clusters.size >= 2) {
            val clusterAvgs = coreReport.clusters.map { range ->
                val vals = range.map { coreReport.avg.getOrElse(it) { -1 } }.filter { it >= 0 }
                if (vals.isNotEmpty()) vals.average().toInt() else -1
            }
            val effAvg = clusterAvgs.firstOrNull { it >= 0 } ?: -1
            val perfAvg = clusterAvgs.lastOrNull { it >= 0 } ?: -1

            if (perfAvg >= 85 && effAvg in 0..39) {
                String.format(
                    Locale.US,
                    "CPU load averaged %d%% overall with heavy performance cluster utilization (%d%% avg vs %d%% efficiency cluster).",
                    avgCpuLoad, perfAvg, effAvg
                )
            } else if (avgCpuLoad >= 80) {
                String.format(
                    Locale.US,
                    "High CPU utilization recorded across clusters. Overall load averaged %d%% (Efficiency: %d%%, Performance: %d%%).",
                    avgCpuLoad, effAvg, perfAvg
                )
            } else if (perfAvg >= 0 && effAvg >= 0) {
                String.format(
                    Locale.US,
                    "CPU load remained moderate, averaging %d%% overall (Performance cluster: %d%%, Efficiency cluster: %d%%).",
                    avgCpuLoad, perfAvg, effAvg
                )
            } else {
                String.format(Locale.US, "CPU load averaged %d%% overall throughout the session.", avgCpuLoad)
            }
        } else if (avgCpuLoad >= 80) {
            String.format(Locale.US, "High overall CPU utilization recorded, averaging %d%% throughout the session.", avgCpuLoad)
        } else {
            String.format(Locale.US, "CPU load remained moderate, averaging %d%% overall throughout the session.", avgCpuLoad)
        }

        val validGpu = stats.gpuLoadSamples.filter { it >= 0 }
        val avgGpuLoad = if (validGpu.isNotEmpty()) validGpu.average().toInt() else -1

        val gpuVerdictText = when {
            avgGpuLoad >= 90 -> String.format(Locale.US, "GPU load averaged %d%% across available samples.", avgGpuLoad)
            avgGpuLoad >= 50 -> String.format(Locale.US, "GPU load remained moderate, averaging %d%% utilization.", avgGpuLoad)
            avgGpuLoad >= 0 -> String.format(Locale.US, "GPU utilization was low, averaging %d%% busy time.", avgGpuLoad)
            else -> "GPU telemetry was unexposed or unavailable during this session."
        }

        val maxTemp = stats.maxTemp
        val maxCpuT = stats.maxCpuTemp

        val systemVerdictText = when {
            maxTemp >= 45f || maxCpuT >= 75f -> String.format(Locale.US, "Elevated system temperatures recorded. Peak battery temp reached %.1f°C (CPU Peak: %.1f°C).", maxTemp, maxCpuT)
            maxTemp > 0f -> String.format(Locale.US, "SoC thermal status remained stable. Peak battery temp reached %.1f°C.", maxTemp)
            else -> "System thermals remained within normal operational thresholds."
        }

        val highlights = mutableListOf<String>()
        highlights.add("Duration: ${duration / 60}m ${duration % 60}s")
        highlights.add("FPS Range: $minFps – $maxFps FPS (Avg: $avgFps)")
        if (avgGpuLoad >= 0) highlights.add("Avg GPU Load: $avgGpuLoad%")
        highlights.add("Avg CPU Load: $avgCpuLoad%")
        if (maxTemp > 0f) highlights.add("Peak Temp: ${String.format(Locale.US, "%.1f°C", maxTemp)}")

        return FactualSessionReport(
            sessionDurationSeconds = duration,
            summaryTitle = "Factual Telemetry Summary",
            fpsVerdict = fpsVerdictText,
            cpuVerdict = cpuVerdictText,
            gpuVerdict = gpuVerdictText,
            systemVerdict = systemVerdictText,
            rawHighlights = highlights
        )
    }
}
