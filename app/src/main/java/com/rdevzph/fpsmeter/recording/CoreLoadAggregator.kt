package com.rdevzph.fpsmeter.recording

/** Final per-core numbers for one session. Lists are indexed by core number. */
data class CoreSummary(
    val coreCount: Int,
    val avg: List<Int>,            // average load per core (%), -1 = no readings for that core
    val peak: List<Int>,           // highest one-second load per core (%)
    val busyPercent: List<Int>,    // share of seconds the core was at or above BUSY_LEVEL (%)
    val busiestIndex: List<Int>,   // per recorded second: which core was busiest (-1 = no reading that second)
    val busiestLoad: List<Int>     // per recorded second: that core's load (%)
)

/**
 * Collects per-core CPU loads one second at a time and keeps only small running totals,
 * so the cost is a few numbers per core plus two integers per second.
 * Pure Kotlin on purpose: no Android classes, so it can be tested off-device.
 */
class CoreLoadAggregator {
    companion object {
        const val MAX_CORES = 32
        const val BUSY_LEVEL = 90
    }

    private val sum = LongArray(MAX_CORES)
    private val count = IntArray(MAX_CORES)
    private val peak = IntArray(MAX_CORES)
    private val busy = IntArray(MAX_CORES)
    private var coreCount = 0
    private var secondsWithData = 0
    private val busiestIndex = ArrayList<Int>()
    private val busiestLoad = ArrayList<Int>()

    /** loads[i] = load of core i in percent, -1 = no reading. An empty array means per-core was not collected. */
    fun add(loads: IntArray) {
        var bestIndex = -1
        var bestLoad = -1
        for (i in 0 until minOf(loads.size, MAX_CORES)) {
            val v = loads[i]
            if (v < 0) continue
            sum[i] += v.toLong()
            count[i]++
            if (v > peak[i]) peak[i] = v
            if (v >= BUSY_LEVEL) busy[i]++
            if (v > bestLoad) { bestLoad = v; bestIndex = i }
            if (i + 1 > coreCount) coreCount = i + 1
        }
        busiestIndex.add(bestIndex)
        busiestLoad.add(bestLoad)
        if (bestIndex >= 0) secondsWithData++
    }

    fun reset() {
        sum.fill(0L); count.fill(0); peak.fill(0); busy.fill(0)
        coreCount = 0
        secondsWithData = 0
        busiestIndex.clear()
        busiestLoad.clear()
    }

    /** null when no per-core data was collected in this session. */
    fun summary(): CoreSummary? {
        if (secondsWithData == 0) return null
        val n = coreCount
        return CoreSummary(
            coreCount = n,
            avg = List(n) { if (count[it] > 0) (sum[it] / count[it]).toInt() else -1 },
            peak = List(n) { if (count[it] > 0) peak[it] else -1 },
            busyPercent = List(n) { if (count[it] > 0) busy[it] * 100 / count[it] else -1 },
            busiestIndex = busiestIndex.toList(),
            busiestLoad = busiestLoad.toList()
        )
    }
}
