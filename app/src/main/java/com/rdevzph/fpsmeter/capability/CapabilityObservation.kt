package com.rdevzph.fpsmeter.capability

internal enum class ExecutionRoute { APP, SHIZUKU, ROOT }
internal enum class Availability {
    UNASSESSED, UNKNOWN, MISSING, RESTRICTED, DENIED, TEMPORARY, UNSUPPORTED_FORMAT, RECOGNIZED
}
internal enum class MeasurementSemantics { VENDOR_BUSY_PERCENT, BUSY_TOTAL_INTERVAL, SCALAR_PERCENT, CUMULATIVE_WORK_NS }

internal data class SourceDefinition(
    val id: String,
    val semantics: MeasurementSemantics,
    val format: String,
    val adapterRevision: Int = 1,
    val semanticRevision: Int = 1,
    val capability: String = "gpu.load"
)

internal data class ExecutionContext(val route: ExecutionRoute, val generation: Long)
internal data class SourceObservation(
    val source: SourceDefinition,
    val context: ExecutionContext,
    val actualRoute: ExecutionRoute?,
    val availability: Availability,
    val observedAtMs: Long,
    val reason: String,
    val exists: Boolean? = null,
    val advertised: Boolean? = null
) {
    // Recognition qualifies this format for a labelled display only.
    fun isFresh(nowMs: Long, maxAgeMs: Long) = nowMs - observedAtMs in 0..maxAgeMs
}

internal data class CpuMaxima(val khz: Map<Int, Long?>, val method: String) {
    val complete get() = method == "present" && khz.isNotEmpty() && khz.values.all { it != null }
    val indexedValues: List<Long> by lazy { (0..(khz.keys.maxOrNull() ?: -1)).map { khz[it] ?: -1L } }
}

internal data class SocIdentity(val value: String, val method: String)
