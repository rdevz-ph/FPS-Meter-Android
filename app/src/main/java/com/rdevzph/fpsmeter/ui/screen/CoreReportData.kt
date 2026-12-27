package com.rdevzph.fpsmeter.ui.screen

import com.rdevzph.fpsmeter.model.FpsSessionRecord

/** Per-core numbers for the report card, combined over one or more sessions. No Compose here, so it is testable off-device. */
internal class CoreReportData(
    val coreCount: Int,
    val avg: List<Int>,            // % per core, -1 = no readings
    val peak: List<Int>,
    val busyPercent: List<Int>,    // % of seconds at 90% or more
    val clusters: List<IntRange>,  // e.g. [0..5, 6..7]; EMPTY when the layout is unknown (use a neutral colour)
    val busiestCore: Int,          // core with the highest average
    val timeline: List<Int>,       // busiest core's load per second, -1 = no reading
    val secondsCovered: Int
)

/** "0-5|6-7" -> [0..5, 6..7]. Blank or unreadable text gives an EMPTY list: the layout is not guessed. */
internal fun parseClusters(text: String, coreCount: Int): List<IntRange> {
    val parsed = text.split('|').mapNotNull { part ->
        val bits = part.trim().split('-')
        val a = bits.getOrNull(0)?.toIntOrNull()
        val b = (bits.getOrNull(1) ?: bits.getOrNull(0))?.toIntOrNull()
        if (a != null && b != null && b >= a && a < coreCount) a..minOf(b, coreCount - 1) else null
    }
    return parsed
}

/** Returns null when none of the sessions has per-core data (older sessions, or the switch was off). */
internal fun buildCoreReport(sessions: List<FpsSessionRecord>): CoreReportData? {
    val withData = sessions.filter { it.coreAvgLoad.isNotEmpty() }
    if (withData.isEmpty()) return null

    val n = withData.maxOf { it.coreAvgLoad.size }
    val avgNum = LongArray(n)
    val avgDen = LongArray(n)
    val busyNum = LongArray(n)
    val busyDen = LongArray(n)
    val peak = IntArray(n) { -1 }
    var seconds = 0
    val timeline = ArrayList<Int>()

    for (s in withData) {
        val w = maxOf(1, s.busiestCoreLoadSamples.count { it >= 0 }).toLong()
        seconds += w.toInt()
        timeline.addAll(s.busiestCoreLoadSamples)
        for (i in 0 until n) {
            val a = s.coreAvgLoad.getOrNull(i) ?: -1
            if (a >= 0) { avgNum[i] += a * w; avgDen[i] += w }
            val b = s.coreBusyPercent.getOrNull(i) ?: -1
            if (b >= 0) { busyNum[i] += b * w; busyDen[i] += w }
            val p = s.corePeakLoad.getOrNull(i) ?: -1
            if (p > peak[i]) peak[i] = p
        }
    }

    val avg = List(n) { if (avgDen[it] > 0) (avgNum[it] / avgDen[it]).toInt() else -1 }
    val busy = List(n) { if (busyDen[it] > 0) (busyNum[it] / busyDen[it]).toInt() else -1 }
    var busiest = 0
    for (i in 1 until n) if (avg[i] > avg[busiest]) busiest = i

    val clusterText = withData.firstOrNull { it.coreClusters.isNotEmpty() }?.coreClusters ?: ""
    return CoreReportData(n, avg, peak.toList(), busy, parseClusters(clusterText, n), busiest, timeline, seconds)
}
