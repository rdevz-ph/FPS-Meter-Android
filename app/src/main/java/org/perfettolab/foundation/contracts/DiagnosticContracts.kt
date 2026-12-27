package org.perfettolab.foundation.contracts

import java.util.UUID

private val slug = Regex("[a-z][a-z0-9-]{0,63}")
internal fun contractId(value: String) { require(slug.matches(value)) { "Invalid contract ID" } }
internal fun attemptId(value: String) { require(UUID.fromString(value).toString() == value) }
internal fun digestId(value: String) { require(Regex("[0-9a-f]{64}").matches(value)) }

internal data class FamilyId(val name: String, val version: Int) {
    init { contractId(name); require(version > 0) }
}

internal data class TraceSpan(val startNs: Long, val endNs: Long) {
    init { require(startNs < endNs) }
    operator fun contains(other: TraceSpan) = other.startNs >= startNs && other.endNs <= endNs
}

/** IDs and lifetimes are local to the owning trace. Names alone carry no attribution. */
internal sealed interface TraceScope {
    object System : TraceScope
    data class Application(val packageName: String) : TraceScope {
        init { require(packageName.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")) && packageName.length <= 255) }
    }
    data class Process(val application: Application, val upid: Long, val lifetime: TraceSpan) : TraceScope {
        init { require(upid >= 0) }
    }
    data class Thread(val process: Process, val utid: Long, val lifetime: TraceSpan) : TraceScope {
        init { require(utid >= 0 && lifetime in process.lifetime) }
    }
    data class Surface(val process: Process, val layerId: Long, val lifetime: TraceSpan) : TraceScope {
        init { require(layerId >= 0 && lifetime in process.lifetime) }
    }
}

internal enum class Coverage { PARTIAL, RETAINED_WINDOW }
internal enum class Ingestion { FULL_RAW, REDUCED_RAW }
internal enum class OutcomeGrade { QUALIFIED, PARTIAL, UNAVAILABLE, RESTRICTED, UNCERTAIN, FAILED }
internal enum class CellUnit { NS, COUNT, TRACE_ID, FLAG, TEXT, KIND_DEPENDENT }

internal data class TraceIdentity(val sha256: String, val bytes: Long, val parser: String, val ingestion: Ingestion, val span: TraceSpan) {
    init {
        digestId(sha256)
        require(bytes in 1..org.perfettolab.foundation.ProcessingSafety.EXPANDED_TRACE_BYTES && parser.isNotBlank() && parser.length <= 128)
    }
}

/** Receipt for retained evidence produced for this attempt, with trace-local clock and scope. */
internal data class EvidenceReceipt(
    val id: String,
    val operation: String,
    val worker: String,
    val traceSha256: String,
    val contentSha256: String,
    val byteCount: Int,
    val semantics: String,
    val unit: CellUnit,
    val span: TraceSpan,
    val scope: TraceScope,
    val coverage: Coverage
) {
    init {
        contractId(id)
        attemptId(operation)
        attemptId(worker)
        contractId(semantics)
        digestId(traceSha256)
        digestId(contentSha256)
        require(byteCount in 1..1_000_000)
        when (scope) {
            is TraceScope.Process -> require(span in scope.lifetime)
            is TraceScope.Thread -> require(span in scope.lifetime)
            is TraceScope.Surface -> require(span in scope.lifetime)
            else -> Unit
        }
    }
}

internal data class EvidenceNeed(
    val id: String,
    val semantics: String,
    val unit: CellUnit,
    val span: TraceSpan,
    val scope: TraceScope,
    val requireFullRaw: Boolean = false,
    val requireWindowCoverage: Boolean = true
) {
    init { contractId(id); contractId(semantics) }

    fun accepts(receipt: EvidenceReceipt?, trace: TraceIdentity): Boolean =
        receipt != null && receipt.id == id && receipt.traceSha256 == trace.sha256 &&
            receipt.semantics == semantics && receipt.unit == unit && span in receipt.span &&
            receipt.scope == scope && (!requireWindowCoverage || receipt.coverage == Coverage.RETAINED_WINDOW) &&
            (!requireFullRaw || trace.ingestion == Ingestion.FULL_RAW)
}

internal data class FamilySlot(
    val family: FamilyId,
    val required: Boolean,
    val requiredEvidence: List<EvidenceNeed>,
    val optionalEvidence: List<EvidenceNeed> = emptyList(),
    val acceptPartial: Boolean = false
) {
    init {
        val ids = (requiredEvidence + optionalEvidence).map { it.id }
        require(requiredEvidence.isNotEmpty() && ids.size <= 16 && ids.distinct().size == ids.size)
    }

    fun missing(trace: TraceIdentity, receipts: Map<String, EvidenceReceipt>) =
        (requiredEvidence + optionalEvidence).filterNot { it.accepts(receipts[it.id], trace) }.map { it.id }
}

internal data class OperationPlan(
    val operation: String,
    val worker: String,
    val trace: TraceIdentity,
    val target: TraceScope.Application?,
    val slots: List<FamilySlot>
) {
    init {
        attemptId(operation)
        attemptId(worker)
        require(operation != worker && slots.size in 1..16 && slots.any { it.required })
        require(slots.map { it.family.name }.distinct().size == slots.size)
        for (need in slots.flatMap { it.requiredEvidence + it.optionalEvidence }) {
            require(need.span in trace.span && applicationOf(need.scope).let { it == null || it == target })
        }
    }

    fun validateReceipts(receipts: Map<String, EvidenceReceipt>) {
        require(receipts.size <= 64)
        val declared = slots.flatMap { it.requiredEvidence + it.optionalEvidence }.map { it.id }.toSet()
        receipts.forEach { (id, receipt) ->
            require(id in declared && id == receipt.id && receipt.operation == operation && receipt.worker == worker &&
                receipt.traceSha256 == trace.sha256 && receipt.span in trace.span)
            require(applicationOf(receipt.scope).let { it == null || it == target })
        }
    }
}

private fun applicationOf(scope: TraceScope): TraceScope.Application? = when (scope) {
    TraceScope.System -> null
    is TraceScope.Application -> scope
    is TraceScope.Process -> scope.application
    is TraceScope.Thread -> scope.process.application
    is TraceScope.Surface -> scope.process.application
}

internal data class DiagnosticColumn(val name: String, val unit: CellUnit, val nullable: Boolean = false) {
    init { require(name.matches(Regex("[a-z][a-z0-9_]{0,63}"))) }
}

internal data class DiagnosticTable(val columns: List<DiagnosticColumn>, val rows: List<List<String?>>) {
    val cellCount: Int = rows.size * columns.size
    val characterCount: Long

    init {
        require(columns.size in 1..32 && columns.map { it.name }.distinct().size == columns.size)
        require(rows.size in 1..10_000)
        var chars = 0L
        for (row in rows) {
            require(row.size == columns.size)
            for ((index, cell) in row.withIndex()) {
                val column = columns[index]
                require(cell != null || column.nullable)
                if (cell == null) continue
                require(cell.length <= 16_384)
                chars += cell.length
                require(chars <= 500_000)
                when (column.unit) {
                    CellUnit.NS -> require(cell.toLongOrNull()?.toString() == cell)
                    CellUnit.COUNT, CellUnit.TRACE_ID -> require(cell.toLongOrNull()?.let { it >= 0 && it.toString() == cell } == true)
                    CellUnit.FLAG -> require(cell == "0" || cell == "1")
                    CellUnit.TEXT, CellUnit.KIND_DEPENDENT -> Unit
                }
            }
        }
        characterCount = chars
    }
}

internal data class FamilyOutcome(
    val family: FamilyId,
    val grade: OutcomeGrade,
    val reason: String,
    val evidence: List<String>,
    val table: DiagnosticTable? = null
) {
    init {
        contractId(reason)
        require(evidence.size <= 16 && evidence.distinct().size == evidence.size)
        evidence.forEach(::contractId)
        require((table != null) == (grade == OutcomeGrade.QUALIFIED || grade == OutcomeGrade.PARTIAL))
    }
}

internal data class DiagnosticReport(
    val plan: OperationPlan,
    val receipts: Map<String, EvidenceReceipt>,
    val outcomes: List<FamilyOutcome>
) {
    init {
        require(receipts.size <= 64 && outcomes.size == plan.slots.size)
        require(withinResultBudget(outcomes.mapNotNull { it.table }))
    }
}

internal fun withinResultBudget(tables: List<DiagnosticTable>) =
    tables.sumOf { it.cellCount.toLong() } <= 100_000 && tables.sumOf { it.characterCount } <= 500_000

internal interface FamilyContract {
    val id: FamilyId
    fun validate(plan: OperationPlan, slot: FamilySlot, inputs: Map<String, RetainedEvidence>, table: DiagnosticTable)
}

/** Accept only confirmed release of this worker in its own operation and sound monitoring. */
internal data class PublicationReceipt(val operation: String, val releasedWorker: String, val monitorSound: Boolean)
