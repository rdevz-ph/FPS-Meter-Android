package com.rdevzph.fpsmeter.capability

internal data class SourceRequirement(
    val context: ExecutionContext,
    val primary: Set<MeasurementSemantics>,
    val narrower: Set<MeasurementSemantics> = emptySet(),
    val maxAgeMs: Long,
    val capability: String = "gpu.load"
)

internal sealed interface Resolution {
    data class Selected(val observation: SourceObservation, val narrower: Boolean, val rejected: List<String>) : Resolution
    data class NeedsProbe(val sources: List<SourceDefinition>, val reasons: List<String>) : Resolution
    data class Withheld(val reasons: List<String>) : Resolution
}

internal fun resolveSource(
    ordered: List<SourceDefinition>,
    observations: Map<String, SourceObservation>,
    request: SourceRequirement,
    nowMs: Long
): Resolution {
    val reasons = mutableListOf<String>()
    val pendingPrimary = mutableListOf<SourceDefinition>()
    val pendingNarrower = mutableListOf<SourceDefinition>()
    var narrower: SourceObservation? = null
    for (source in ordered) {
        if (source.capability != request.capability) continue
        if (source.semantics !in request.primary && source.semantics !in request.narrower) {
            reasons += "${source.id}: incompatible semantics"
            continue
        }
        val seen = observations[source.id]
        if (seen == null || seen.source != source || seen.context != request.context || !seen.isFresh(nowMs, request.maxAgeMs)) {
            if (source.semantics in request.primary) pendingPrimary += source else pendingNarrower += source
            val why = if (seen != null && seen.context == request.context && seen.source == source) "stale"
                else "unassessed in current context"
            reasons += "${source.id}: $why"
            continue
        }
        if (seen.availability != Availability.RECOGNIZED || seen.actualRoute != request.context.route) {
            reasons += "${source.id}: ${seen.reason}"
            continue
        }
        if (source.semantics in request.primary) {
            return if (pendingPrimary.isEmpty()) Resolution.Selected(seen, false, reasons)
            else Resolution.NeedsProbe(pendingPrimary, reasons)
        }
        if (narrower == null) narrower = seen
    }
    if (pendingPrimary.isNotEmpty()) return Resolution.NeedsProbe(pendingPrimary, reasons)
    if (pendingNarrower.isNotEmpty()) return Resolution.NeedsProbe(pendingNarrower, reasons)
    return narrower?.let { Resolution.Selected(it, true, reasons) } ?: Resolution.Withheld(reasons)
}
