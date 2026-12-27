package com.rdevzph.fpsmeter.util

/** /proc/stat includes guest time in user/nice already. Missing slots lose their baselines. */
internal class CpuIntervals {
    private var prior = emptyMap<Int, LongArray>()

    @Synchronized fun reset() { prior = emptyMap() }

    @Synchronized fun read(output: String, cores: Boolean): DeviceHardwareHelper.CpuSample {
        val rows = mutableMapOf<Int, LongArray>()
        val seen = mutableSetOf<Int>()
        for (line in output.lineSequence()) {
            val fields = line.trim().split(Regex("""\s+"""))
            val label = fields.first()
            val slot = if (label == "cpu") -1 else {
                if (!cores || !label.startsWith("cpu")) continue
                label.drop(3).toIntOrNull()?.takeIf { it in 0..31 } ?: continue
            }
            if (!seen.add(slot)) { rows.remove(slot); continue }
            if (fields.size < 8) continue
            val counters = LongArray(minOf(8, fields.size - 1)) { fields[it + 1].toLongOrNull() ?: -1L }
            if (counters.all { it >= 0L }) rows[slot] = counters
        }
        fun load(index: Int): Int {
            val now = rows[index] ?: return -1
            val before = prior[index]?.takeIf { it.size == now.size } ?: return -1
            var total = 0L
            var busy = 0L
            for (i in now.indices) {
                val delta = now[i] - before[i]
                if (delta < 0 || Long.MAX_VALUE - total < delta) return -1
                total += delta
                if (i != 3 && i != 4) busy += delta
            }
            return if (total == 0L) -1 else GpuMeasurement.kgsl(busy, total)
        }
        val samples = DeviceHardwareHelper.CpuSample(load(-1), IntArray((seen.maxOrNull() ?: -1) + 1, ::load))
        prior = rows
        return samples
    }
}

internal object TelemetryUnits {
    fun milliamps(microamps: Int): Double? =
        microamps.takeUnless { it == Int.MIN_VALUE }?.div(1000.0)

    // Same GPU and UID set across both reads. A changing set or overlap cannot yield a load sample.
    fun workPercent(previous: Map<String, Long>, current: Map<String, Long>, ns: Long): Int? {
        if (ns <= 0 || current.isEmpty() || current.keys != previous.keys ||
            current.keys.any { it.substringBefore(':') != current.keys.first().substringBefore(':') }) return null
        var work = 0L
        for ((key, value) in current) {
            val before = previous.getValue(key)
            if (before < 0L || value < before || value - before > ns - work) return null
            work += value - before
        }
        return GpuMeasurement.kgsl(work, ns)
    }
}