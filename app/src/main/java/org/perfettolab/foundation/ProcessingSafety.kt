package org.perfettolab.foundation

/** Values are Linux procfs KiB, not Java heap sizes. Null means unavailable. */
internal data class SafetySample(val availableKiB: Long?, val workerRssKiB: Long?, val oomKills: Long?, val elapsedMs: Long)
internal enum class SafetyDecision { CONTINUE, LOW_MEMORY, RSS_LIMIT, OOM_INCREASE, TIMEOUT, AVAILABLE_MEMORY_UNAVAILABLE, WORKER_RSS_UNAVAILABLE }
internal enum class MemoryConfiguration(val mib: Long, val floorMiB: Long) {
    A(900, 512), B(750, 448), C(600, 384), D(600, 384);
    companion object {
        fun decode(value: String?, debug: Boolean): MemoryConfiguration? =
            entries.find { it.name == (value ?: "A") && (debug || it == A) }
    }
}
internal object ProcessingSafety {
    const val PREFLIGHT_KIB = 900L * 1024
    const val MIN_AVAILABLE_KIB = 512L * 1024
    const val MAX_RSS_KIB = 768L * 1024
    fun rssCeilingKiB(qualification: Boolean) = if (qualification) 1024L * 1024 else MAX_RSS_KIB
    const val DEADLINE_MS = 240_000L
    const val MAX_TRACE_BYTES = 2L * 1024 * 1024
    const val MAX_EXTRACTION_TRACE_BYTES = 32L * 1024 * 1024
    const val EXPANDED_TRACE_BYTES = 120_000_000L
    fun traceLimit(extracting: Boolean, expanded: Boolean = false): Long = when {
        !extracting -> MAX_TRACE_BYTES
        expanded -> EXPANDED_TRACE_BYTES
        else -> MAX_EXTRACTION_TRACE_BYTES
    }

    fun requiredPreflight(configuration: MemoryConfiguration = MemoryConfiguration.A): Long =
        configuration.mib * 1024
    fun procValue(text: String, key: String): Long? {
        val entries = text.lineSequence().map { it.trim().split(Regex("\\s+")) }.filter { it.isNotEmpty() && it[0].removeSuffix(":") == key }.toList()
        if (entries.size != 1 || entries[0].size < 2) return null
        return entries[0][1].toLongOrNull()?.takeIf { it >= 0 }
    }
    /** Procfs access can be denied independently for each metric. */
    fun readProc(read: () -> String, key: String): Long? = try { procValue(read(), key) } catch (_: java.io.IOException) { null } catch (_: SecurityException) { null }
    fun preflight(availableKiB: Long?): Boolean = availableKiB != null && availableKiB >= PREFLIGHT_KIB
    fun check(sample: SafetySample, baselineOom: Long?, deadlineMs: Long = DEADLINE_MS, configuration: MemoryConfiguration = MemoryConfiguration.A, qualification: Boolean = false): SafetyDecision {
        require(deadlineMs == 120_000L || deadlineMs == 240_000L || deadlineMs == 600_000L) { "Invalid processing timeout" }
        if (sample.elapsedMs >= deadlineMs) return SafetyDecision.TIMEOUT
        val available = sample.availableKiB?.takeIf { it >= 0 } ?: return SafetyDecision.AVAILABLE_MEMORY_UNAVAILABLE
        val rss = sample.workerRssKiB?.takeIf { it >= 0 } ?: return SafetyDecision.WORKER_RSS_UNAVAILABLE
        val oom = sample.oomKills?.takeIf { it >= 0 }
        return when { available < configuration.floorMiB * 1024 -> SafetyDecision.LOW_MEMORY; rss > rssCeilingKiB(qualification) -> SafetyDecision.RSS_LIMIT; baselineOom != null && oom != null && oom > baselineOom -> SafetyDecision.OOM_INCREASE; else -> SafetyDecision.CONTINUE }
    }
}
