package com.rdevzph.fpsmeter.util

import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock
import com.rdevzph.fpsmeter.capability.CapabilityCommands
import com.rdevzph.fpsmeter.capability.CapabilityStore
import com.rdevzph.fpsmeter.capability.ExecutionRoute
import com.rdevzph.fpsmeter.capability.HardwareSourceProbe
import com.rdevzph.fpsmeter.capability.Resolution
import com.rdevzph.fpsmeter.capability.ShizukuAccess

object DeviceHardwareHelper {

    private val intervals = CpuIntervals()

    /** total = all cores (0-100, -1 unavailable). cores = one value per core, -1 = no reading; empty when per-core is off. */
    class CpuSample(val total: Int, val cores: IntArray)

    // Recent GPU readings, averaged to calm the jumps
    private val gpuHistory = ArrayDeque<Int>()

    // Which GPU load source this phone has. Detected once, then remembered.
    private enum class GpuSource { UNKNOWN, SAMSUNG, KGSL, WORK, NONE }
    @Volatile private var gpuSource = GpuSource.UNKNOWN
    private var lastGpuDetect = 0L
    private var gpuFailStreak = 0
    private var gpuGeneration = -1L
    private var failedGpuSource: String? = null
    private var sampleRoute = ExecutionRoute.SHIZUKU

    // Returned internally when a source has no valid interval right now (e.g. Adreno "0 0").
    // Not a failure: the source is kept, and the last good value is held briefly.
    private const val NO_INTERVAL = -2
    private var lastGoodGpu = -1
    private var lastGoodGpuAt = 0L

    // "GPU work period" source: per-app GPU active time from `dumpsys gpu`
    private var prevWorkActive: Map<String, Long>? = null
    private var prevWorkTimeNs = 0L
    fun getSocModel(): String = CapabilityStore.shared.soc().value

    /** Picks the CPU with the highest max frequency; ties go to the higher index. -1 entries = unreadable. */
    internal fun pickPerformanceCpu(maxFreqsKhz: List<Long>): Int {
        var best = -1
        var bestMax = 0L
        for ((i, f) in maxFreqsKhz.withIndex()) {
            if (f > 0L && f >= bestMax) { best = i; bestMax = f }
        }
        return if (best >= 0) best else 0
    }

    /** Groups neighbouring cores that share the same max frequency, e.g. "0-5|6-7". Unreadable (<= 0) entries end a group. */
    internal fun clustersFromMaxFreqs(maxKhz: List<Long>): String {
        fun fmt(a: Int, b: Int) = if (a == b) "$a" else "$a-$b"
        val groups = mutableListOf<String>()
        var start = -1
        var current = 0L
        for ((i, f) in maxKhz.withIndex()) {
            if (f <= 0L) {
                if (start >= 0) { groups.add(fmt(start, i - 1)); start = -1 }
                continue
            }
            if (start < 0) {
                start = i; current = f
            } else if (f != current) {
                groups.add(fmt(start, i - 1)); start = i; current = f
            }
        }
        if (start >= 0) groups.add(fmt(start, maxKhz.size - 1))
        return groups.joinToString("|")
    }

    /** Groups are inferred from adjacent CPUs with equal observed maximum frequencies. */
    fun getCoreClusters(): String = clustersFromMaxFreqs(CapabilityStore.shared.cpu().indexedValues)

    fun getCpuFrequencyMhz(): Int {
        val performanceCpu = pickPerformanceCpu(CapabilityStore.shared.cpu().indexedValues)
        val current = HardwareSourceProbe.readCpuKhz(performanceCpu, "scaling_cur_freq")
            ?: if (performanceCpu != 0) HardwareSourceProbe.readCpuKhz(0, "scaling_cur_freq") else null
        return ((current ?: 0L) / 1000L).toInt()
    }

    fun getUsedRamMb(context: Context): Int {
        return try {
            val actManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            actManager?.getMemoryInfo(memInfo)
            if (memInfo.totalMem > 0L) {
                ((memInfo.totalMem - memInfo.availMem) / (1024L * 1024L)).toInt()
            } else {
                0
            }
        } catch (_: Exception) {
            0
        }
    }

    /**
     * Call when load monitoring (re)starts after a pause, so the first reading is not
     * averaged over the whole time it was switched off.
     */
    fun resetLoadBaselines() {
        intervals.reset()
        resetGpuBaselines()
    }

    private fun resetGpuBaselines() {
        gpuHistory.clear()
        lastGoodGpu = -1
        lastGoodGpuAt = 0L
        prevWorkActive = null
        prevWorkTimeNs = 0L
    }

    /**
     * CPU load measured since the last call, from /proc/stat running totals.
     * One shell command either way: the first line only (all cores together), or all
     * "cpu" lines when includeCores is true. iowait counts as idle (the usual convention).
     */
    fun getCpuLoads(includeCores: Boolean): CpuSample {
        try {
            val command = if (includeCores) "grep '^cpu' /proc/stat" else "head -1 /proc/stat"
            val output = ShellHelper.runShellCommand(command)
            return intervals.read(output, includeCores)
        } catch (_: Exception) {
            intervals.reset()
            return CpuSample(-1, IntArray(0))
        }
    }
    /** All-cores CPU load only. */
    fun getCpuLoad(): Int = getCpuLoads(false).total

    /** Per-core CPU loads (kept so older code that calls this still compiles). */
    fun getPerCoreCpuLoad(): IntArray = getCpuLoads(true).cores

    /**
     * GPU load (0-100), or -1 when this phone has no readable source (show N/A).
     * Sources, tried in this order on first use:
     *   SAMSUNG: /sys/kernel/gpu/gpu_busy, a ready-made percentage.
     *   KGSL:    /sys/class/kgsl/kgsl-3d0/gpubusy, "busy total" in microseconds for the last
     *            ~1 s window (confirmed per-interval on a Snapdragon 680 / Adreno 610).
     *   WORK:    `dumpsys gpu` "GPU work information": GPU active time per app, summed and
     *            divided by elapsed time. Same idea as rdevz-ph's v3.9 CpuGpuLoadMonitor.
     */
    internal fun getGpuLoadReading(): GpuMeasurement.Reading {
        val now = SystemClock.elapsedRealtime()
        val access = ShizukuAccess.states.value
        if (gpuGeneration != access.generation) {
            gpuGeneration = access.generation
            gpuSource = GpuSource.UNKNOWN
            failedGpuSource = null
            resetGpuBaselines()
        }
        if (gpuSource == GpuSource.UNKNOWN ||
            (gpuSource == GpuSource.NONE && now - lastGpuDetect > 60_000L)
        ) {
            val previous = gpuSource
            val resolution = CapabilityStore.shared.gpu(avoid = failedGpuSource)
            val current = ShizukuAccess.states.value
            gpuGeneration = current.generation
            val selected = (resolution as? Resolution.Selected)?.observation
                ?.takeIf { it.context.generation == current.generation && current.granted }
            gpuSource = when (selected?.source?.id) {
                HardwareSourceProbe.SAMSUNG -> GpuSource.SAMSUNG
                HardwareSourceProbe.KGSL -> GpuSource.KGSL
                HardwareSourceProbe.WORK -> GpuSource.WORK
                else -> GpuSource.NONE
            }
            sampleRoute = selected?.actualRoute ?: ExecutionRoute.SHIZUKU
            failedGpuSource = null
            if (previous != gpuSource) resetGpuBaselines()
            lastGpuDetect = SystemClock.elapsedRealtime()
            gpuFailStreak = 0
        }

        val value = when (gpuSource) {
            GpuSource.SAMSUNG -> trySamsungGpuBusy()
            GpuSource.KGSL -> tryKgslGpubusy()
            GpuSource.WORK -> tryGpuWork()
            else -> -1
        }

        if (gpuGeneration != ShizukuAccess.states.value.generation) {
            resetGpuBaselines()
            return GpuMeasurement.Reading(-1, GpuMeasurement.SOURCE_UNAVAILABLE)
        }

        // "No valid interval right now" is not a failed source: keep the source, don't count a
        // failure, and show the last good value for up to 3 s before falling back to N/A.
        if (value == NO_INTERVAL) {
            if (gpuSource == GpuSource.WORK) return GpuMeasurement.Reading(-1, GpuMeasurement.NO_INTERVAL)
            return GpuMeasurement.noInterval(lastGoodGpu, now - lastGoodGpuAt)
        }
        if (value >= 0) {
            lastGoodGpu = value
            lastGoodGpuAt = now
        }

        if (gpuSource == GpuSource.SAMSUNG || gpuSource == GpuSource.KGSL || gpuSource == GpuSource.WORK) {
            if (value < 0) {
                gpuFailStreak++
                // The first WORK reading is always -1 (nothing to compare with yet),
                // so only a longer run of failures means the source stopped answering.
                if (gpuFailStreak >= 5) {
                    failedGpuSource = getGpuSourceName()
                    gpuSource = GpuSource.UNKNOWN
                    gpuFailStreak = 0
                }
            } else {
                gpuFailStreak = 0
            }
        }
        if (gpuSource == GpuSource.WORK && value >= 0)
            return GpuMeasurement.Reading(value, GpuMeasurement.WORK_ESTIMATE)
        return GpuMeasurement.Reading(value, if (value >= 0) value else if (gpuSource == GpuSource.NONE) GpuMeasurement.SOURCE_UNAVAILABLE else GpuMeasurement.FAILED)
    }

    fun getGpuLoad(): Int = getGpuLoadReading().display

    /** Which GPU load source is in use, for saving with a session. */
    fun getGpuSourceName(): String = when (gpuSource) {
        GpuSource.SAMSUNG -> "gpu_busy"
        GpuSource.KGSL -> "kgsl_gpubusy"
        GpuSource.WORK -> "gpu_work_table"
        GpuSource.NONE -> "none"
        GpuSource.UNKNOWN -> "unknown"
    }

    private fun smoothGpu(value: Int, window: Int): Int {
        gpuHistory.addLast(value)
        while (gpuHistory.size > window) gpuHistory.removeFirst()
        return gpuHistory.average().toInt()
    }

    /** Samsung/MediaTek: reads gpu_busy 4 times (0.2s apart), averages, then smooths over 3 results. */
    private fun trySamsungGpuBusy(): Int {
        return try {
            val result = CapabilityCommands.read(sampleRoute,
                "for i in 1 2 3 4; do cat ${HardwareSourceProbe.SAMSUNG_PATH} || exit 1; sleep 0.2; done")
            if (result.exitCode != 0) return -1
            val samples = result.output.lines().mapNotNull(HardwareSourceProbe::percent)
            if (samples.size != 4) return -1

            smoothGpu(samples.average().toInt(), 3)
        } catch (_: Exception) {
            -1
        }
    }

    /**
     * Qualcomm Adreno: one read, busy / total. The file already holds the last ~1 s window,
     * so no second read and no smoothing. "0 0" is NOT 0% (no data), see NO_INTERVAL.
     */
    private fun tryKgslGpubusy(): Int {
        return try {
            val read = CapabilityCommands.read(sampleRoute, HardwareSourceProbe.KGSL_COMMAND)
            if (read.exitCode != 0) return -1
            val result = HardwareSourceProbe.interval(read.output)
            if (result == GpuMeasurement.NO_INTERVAL) NO_INTERVAL else result
        } catch (_: Exception) {
            -1
        }
    }

    /**
     * GPU load from the driver's per-app "work period" counters (`dumpsys gpu`).
     * Each row holds the total time the GPU was active for one app since it started using
     * the GPU. We add up how much every app's counter grew since the last reading and divide
     * by the real time that passed. The first reading has nothing to compare with, so -1.
     * Only comparable, stable rows on one GPU are shown as a work estimate.
     */
    private fun tryGpuWork(): Int {
        return try {
            val t0 = SystemClock.elapsedRealtimeNanos()
            val read = CapabilityCommands.read(sampleRoute, HardwareSourceProbe.WORK_COMMAND)
            if (read.exitCode != 0) return -1
            val t1 = SystemClock.elapsedRealtimeNanos()
            val current = HardwareSourceProbe.workRows(read.output)
            if (current.isEmpty()) return -1

            val nowNs = (t0 + t1) / 2L
            val previous = prevWorkActive
            val previousNs = prevWorkTimeNs
            prevWorkActive = current
            prevWorkTimeNs = nowNs
            if (previous == null || previousNs == 0L) return -1

            val elapsedNs = nowNs - previousNs
            val percent = TelemetryUnits.workPercent(previous, current, elapsedNs)
            if (percent == null) {
                gpuHistory.clear()
                return NO_INTERVAL
            }
            return smoothGpu(percent, 2)
        } catch (_: Exception) {
            -1
        }
    }

    /** GPU clock values come as MHz, kHz or Hz depending on the driver; GPU clocks are 100-3000 MHz. */
    private fun toMhz(raw: Long): Int = when {
        raw >= 10_000_000L -> (raw / 1_000_000L).toInt()   // Hz
        raw >= 10_000L -> (raw / 1_000L).toInt()           // kHz
        else -> raw.toInt()                                // already MHz
    }

    /**
     * GPU clock in MHz. Tries the Samsung/MediaTek file (kHz), then the Qualcomm KGSL files
     * (Hz; not readable on the tested Huawei, so unverified). 0 = a file answered but gave no
     * usable value (the A15 file reads 0 even under load, so 0 does NOT mean idle).
     * -1 = nothing readable on this phone.
     */
    fun getGpuClockMhz(): Int {
        var sawFile = false
        val paths = arrayOf(
            "/sys/kernel/gpu/gpu_clock",
            "/sys/class/kgsl/kgsl-3d0/devfreq/cur_freq",
            "/sys/class/kgsl/kgsl-3d0/gpuclk"
        )
        for (path in paths) {
            try {
                val out = ShellHelper.runShellCommand("cat $path 2>/dev/null").trim()
                val raw = Regex("""\d+""").find(out)?.value?.toLongOrNull() ?: continue
                sawFile = true
                if (raw > 0L) return toMhz(raw)
            } catch (_: Exception) {
            }
        }
        return if (sawFile) 0 else -1
    }

    /**
     * GPU temperature is not available through this helper (it returns 0).
     * SocThermalMonitor provides GPU temperature on phones that expose it.
     */
    fun getGpuTemperature(): Float {
        return 0f
    }
}
