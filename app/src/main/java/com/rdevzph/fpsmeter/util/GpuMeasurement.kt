package com.rdevzph.fpsmeter.util

/** Negative sample values preserve why a fresh GPU measurement is absent. */
internal object GpuMeasurement {
    const val FAILED = -1
    const val STALE = -2
    const val SOURCE_UNAVAILABLE = -3 // No accessible source; unsupported hardware is not proven.
    const val NO_INTERVAL = -4
    const val WORK_ESTIMATE = -5 // Display separately. Never aggregate as device busy percent.
    data class Reading(val display: Int, val sample: Int)

    fun kgsl(busy: Long, total: Long): Int = when {
        total <= 0 -> NO_INTERVAL
        busy < 0 || busy > total -> FAILED
        busy <= Long.MAX_VALUE / 100L -> ((busy * 100L) / total).toInt()
        else -> java.math.BigInteger.valueOf(busy).multiply(java.math.BigInteger.valueOf(100))
            .divide(java.math.BigInteger.valueOf(total)).toInt()
    }

    fun noInterval(last: Int, ageMs: Long): Reading =
        if (last >= 0 && ageMs in 0L until 3_000L) Reading(last, STALE)
        else Reading(-1, NO_INTERVAL)

    fun summary(samples: List<Int>): Pair<Int, Int> {
        val valid = samples.filter { it in 0..100 }
        return if (valid.isEmpty()) -1 to -1 else valid.average().toInt() to valid.max()
    }
}
