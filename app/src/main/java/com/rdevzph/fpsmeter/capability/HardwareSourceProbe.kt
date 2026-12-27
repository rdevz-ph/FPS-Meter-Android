package com.rdevzph.fpsmeter.capability

import android.os.Build
import android.content.pm.PackageManager
import com.rdevzph.fpsmeter.util.GpuMeasurement
import rikka.shizuku.Shizuku
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

internal data class CommandObservation(
    val actual: ExecutionRoute?,
    val availability: Availability,
    val output: String = "",
    val exitCode: Int? = null,
    val failure: String? = null
)

/** Fixed adapter commands. Calls neither request permission nor switch privilege. */
internal object CapabilityCommands {
    private val io = boundedPool(2)
    private val cleanup = boundedPool(2)

    private fun boundedPool(size: Int) =
        ThreadPoolExecutor(0, size, 20, TimeUnit.SECONDS, SynchronousQueue()) { task ->
            Thread(task, "capability-command").apply { isDaemon = true }
        }

    @Suppress("DEPRECATION")
    fun read(route: ExecutionRoute, command: String): CommandObservation {
        val guard = if (route == ExecutionRoute.ROOT) "[ \"\$(id -u)\" = 0 ] || exit 125; " else ""
        val script = "exec 2>&1; $guard$command"
        val lock = Any()
        var process: Process? = null
        var cancelled = false
        val future = try {
            io.submit<CommandObservation> {
                val started = when (route) {
                    ExecutionRoute.APP -> ProcessBuilder("sh", "-c", script).start()
                    ExecutionRoute.ROOT -> ProcessBuilder("su", "-c", script).start()
                    ExecutionRoute.SHIZUKU -> {
                        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                            return@submit CommandObservation(null, Availability.DENIED)
                        }
                        Shizuku.newProcess(arrayOf("sh", "-c", script), null, null)
                    }
                }
                try {
                    synchronized(lock) {
                        if (cancelled) return@submit CommandObservation(null, Availability.TEMPORARY)
                        process = started
                    }
                    val output = ByteArrayOutputStream()
                    started.inputStream.use {
                        val buffer = ByteArray(1024)
                        while (true) {
                            val count = it.read(buffer)
                            if (count < 0) break
                            if (output.size() + count > 32 * 1024) {
                                return@submit CommandObservation(null, Availability.TEMPORARY, failure = "output exceeded 32 KiB")
                            }
                            output.write(buffer, 0, count)
                        }
                    }
                    val exit = started.waitFor()
                    val value = output.toString("UTF-8").trim()
                    val actual = route.takeUnless { route == ExecutionRoute.ROOT && exit != 0 }
                    val state = when {
                        exit == 0 && value.isNotEmpty() -> Availability.RECOGNIZED
                        exit == 125 || value.contains("Permission denied", true) -> Availability.DENIED
                        value.contains("No such file or directory", true) -> Availability.MISSING
                        else -> Availability.UNKNOWN
                    }
                    CommandObservation(actual, state, value, exit)
                } finally {
                    runCatching { started.destroy() }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            return CommandObservation(null, Availability.TEMPORARY)
        }
        return try {
            future.get(2, TimeUnit.SECONDS)
        } catch (_: TimeoutException) {
            val active = synchronized(lock) {
                cancelled = true
                process
            }
            future.cancel(true)
            if (active != null) runCatching { cleanup.execute { runCatching { active.destroy() } } }
            CommandObservation(null, Availability.TEMPORARY, failure = "command timed out after 2 seconds")
        } catch (_: InterruptedException) {
            val active = synchronized(lock) {
                cancelled = true
                process
            }
            future.cancel(true)
            if (active != null) runCatching { cleanup.execute { runCatching { active.destroy() } } }
            Thread.currentThread().interrupt()
            CommandObservation(null, Availability.TEMPORARY)
        } catch (e: java.util.concurrent.ExecutionException) {
            CommandObservation(null, if (e.cause is SecurityException) Availability.DENIED else Availability.TEMPORARY)
        }
    }
}

internal object HardwareSourceProbe {
    private const val CPU = "/sys/devices/system/cpu"
    const val SAMSUNG = "gpu_busy"
    const val KGSL = "kgsl_gpubusy"
    const val WORK = "gpu_work_table"
    const val SAMSUNG_PATH = "/sys/kernel/gpu/gpu_busy"
    const val KGSL_COMMAND = "cat /sys/class/kgsl/kgsl-3d0/gpubusy"
    const val WORK_COMMAND = "dumpsys -t 1 gpu | grep -i -A 200 'GPU work'"
    private val commands = linkedMapOf(
        SourceDefinition(SAMSUNG, MeasurementSemantics.VENDOR_BUSY_PERCENT, "integer percent") to "cat $SAMSUNG_PATH",
        SourceDefinition(KGSL, MeasurementSemantics.BUSY_TOTAL_INTERVAL, "busy total") to KGSL_COMMAND,
        SourceDefinition(WORK, MeasurementSemantics.CUMULATIVE_WORK_NS, "gpu uid active elapsed") to WORK_COMMAND,
        SourceDefinition("ged.gpu_loading", MeasurementSemantics.SCALAR_PERCENT, "integer percent") to
            "cat /sys/module/ged/parameters/gpu_loading",
        SourceDefinition("kgsl.gpu_busy_percentage", MeasurementSemantics.SCALAR_PERCENT, "integer percent") to
            "cat /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage"
    )
    val sources = commands.keys.toList()

    fun soc(): SocIdentity {
        fun valid(value: String?) = value?.trim()?.takeIf { it.isNotEmpty() && !it.equals("unknown", true) }
        if (Build.VERSION.SDK_INT >= 31) {
            valid(Build.SOC_MODEL)?.let { return SocIdentity(it.uppercase(Locale.US), "Build.SOC_MODEL") }
        }
        for (key in listOf("ro.soc.model", "ro.board.platform")) {
            val read = CapabilityCommands.read(ExecutionRoute.APP, "getprop $key")
            if (read.availability == Availability.RECOGNIZED) {
                valid(read.output)?.let { return SocIdentity(it.uppercase(Locale.US), key) }
            }
        }
        return valid(Build.HARDWARE)?.let { SocIdentity(it.uppercase(Locale.US), "Build.HARDWARE") }
            ?: SocIdentity(Build.BOARD.orEmpty().uppercase(Locale.US), "Build.BOARD")
    }

    private fun sysfs(path: String, max: Int): String? = runCatching {
        File(path).inputStream().use { stream ->
            val bytes = ByteArray(max + 1)
            var read = 0
            while (read < bytes.size) {
                val count = stream.read(bytes, read, bytes.size - read)
                if (count < 0) break
                read += count
            }
            if (read > max) null else String(bytes, 0, read, Charsets.UTF_8).trim()
        }
    }.getOrNull()

    fun readCpuKhz(index: Int, field: String): Long? = sysfs("$CPU/cpu$index/cpufreq/$field", 32)
        ?.toLongOrNull()?.takeIf { it > 0 }

    fun cpuIndices(text: String): List<Int>? {
        if (text.isBlank()) return null
        val indices = sortedSetOf<Int>()
        for (group in text.split(',')) {
            val ends = group.split('-')
            val first = ends.first().toIntOrNull() ?: return null
            val last = if (ends.size == 1) first else ends.last().toIntOrNull() ?: return null
            if (ends.size > 2 || first !in 0..last || last > CapabilityProfileCodec.MAX_CPU_INDEX) return null
            for (index in first..last) if (!indices.add(index)) return null
        }
        return indices.toList()
    }

    fun cpu(): CpuMaxima {
        val present = sysfs("$CPU/present", 4096)?.let(::cpuIndices)
        val possible = present ?: sysfs("$CPU/possible", 4096)?.let(::cpuIndices)
        val method = if (present != null) "present" else if (possible != null) "possible" else "legacy 0–15"
        return CpuMaxima((possible ?: (0..15).toList()).associateWith { readCpuKhz(it, "cpuinfo_max_freq") }, method)
    }

    fun probe(source: SourceDefinition, context: ExecutionContext, now: () -> Long): SourceObservation {
        val command = checkNotNull(commands[source])
        val read = CapabilityCommands.read(context.route, command)
        val recognized = read.availability == Availability.RECOGNIZED && when (source.semantics) {
            MeasurementSemantics.VENDOR_BUSY_PERCENT, MeasurementSemantics.SCALAR_PERCENT -> percent(read.output) != null
            MeasurementSemantics.BUSY_TOTAL_INTERVAL -> interval(read.output) != GpuMeasurement.FAILED
            MeasurementSemantics.CUMULATIVE_WORK_NS -> workRows(read.output).isNotEmpty()
        }
        val state = when {
            recognized -> Availability.RECOGNIZED
            read.availability == Availability.RECOGNIZED -> Availability.UNSUPPORTED_FORMAT
            else -> read.availability
        }
        return SourceObservation(source, context, read.actual, state, now(), state.name.lowercase(Locale.US),
            when (state) {
                Availability.MISSING -> false
                Availability.RECOGNIZED, Availability.UNSUPPORTED_FORMAT -> true
                else -> null
            })
    }

    fun percent(text: String): Int? = text.trim().removeSuffix("%").trim().toIntOrNull()?.takeIf { it in 0..100 }

    fun interval(text: String): Int {
        val fields = text.trim().split(Regex("\\s+"))
        if (fields.size != 2) return GpuMeasurement.FAILED
        val busy = fields[0].toLongOrNull() ?: return GpuMeasurement.FAILED
        val total = fields[1].toLongOrNull() ?: return GpuMeasurement.FAILED
        if (busy < 0 || total < 0 || busy > total) return GpuMeasurement.FAILED
        return GpuMeasurement.kgsl(busy, total)
    }

    private val workRow = Regex("""^[ \t]*(\d+)[ \t]+(\d+)[ \t]+(\d+)[ \t]+(\d+)[ \t]*\r?$""", RegexOption.MULTILINE)

    fun workRows(text: String): Map<String, Long> = buildMap {
        for (row in workRow.findAll(text)) {
            val value = row.groupValues[3].toLongOrNull() ?: return emptyMap()
            val key = row.groupValues[1] + ":" + row.groupValues[2]
            if (put(key, value) != null) return emptyMap()
        }
    }
}
