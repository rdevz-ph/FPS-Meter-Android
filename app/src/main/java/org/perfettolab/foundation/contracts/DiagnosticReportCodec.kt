package org.perfettolab.foundation.contracts

import perfettolab.Json
import perfettolab.arr
import perfettolab.obj
import perfettolab.str

/** Envelope and family versions are independent. Exact integers are decimal strings. */
internal object DiagnosticReportCodec {
    const val MAX_DOCUMENT = 1_000_000

    fun plan(plan: OperationPlan): Map<String, Any?> = mapOf(
        "schema" to "diagnostic-plan@1",
        "operation" to plan.operation, "worker" to plan.worker,
        "target" to plan.target?.packageName,
        "trace" to mapOf(
            "sha256" to plan.trace.sha256, "bytes" to plan.trace.bytes.toString(),
            "parser" to plan.trace.parser, "ingestion" to plan.trace.ingestion.name,
            "clock" to "trace-local-ns", "span" to span(plan.trace.span)
        ),
        "slots" to plan.slots.map {
            mapOf("family" to family(it.family), "required" to it.required, "accept_partial" to it.acceptPartial,
                "required_evidence" to it.requiredEvidence.map(::need),
                "optional_evidence" to it.optionalEvidence.map(::need))
        }
    )

    fun encode(report: DiagnosticReport): ByteArray = Json.canonical(mapOf(
        "schema" to "diagnostic-report@1",
        "plan" to plan(report.plan),
        "receipts" to report.receipts.values.sortedBy { it.id }.map(::receipt),
        "outcomes" to report.outcomes.map(::outcome)
    )).also { require(it.size in 1..MAX_DOCUMENT) }

    fun decode(bytes: ByteArray): DiagnosticReport {
        require(bytes.size in 1..MAX_DOCUMENT)
        val doc = Json.parse(bytes).obj()
        require(doc["schema"] == "diagnostic-report@1") { "Unsupported report version" }
        val receipts = doc["receipts"].arr()
        val outcomes = doc["outcomes"].arr()
        require(receipts.size <= 64 && outcomes.size <= 16)
        val report = DiagnosticReport(readPlan(doc["plan"].obj()),
            receipts.map { readReceipt(it.obj()) }.associateBy { it.id },
            outcomes.map { readOutcome(it.obj()) })
        // Reject extra fields, alternate encodings and duplicated entries before publication/read.
        require(encode(report).contentEquals(bytes)) { "Noncanonical diagnostic report" }
        return report
    }

    private fun family(id: FamilyId) = listOf(id.name, id.version.toString())
    private fun readFamily(value: Any?): FamilyId {
        val parts = value.arr()
        require(parts.size == 2)
        return FamilyId(parts[0].str(), parts[1].str().toInt())
    }
    private fun span(value: TraceSpan) = listOf(value.startNs.toString(), value.endNs.toString())
    private fun readSpan(value: Any?): TraceSpan {
        val parts = value.arr()
        require(parts.size == 2)
        return TraceSpan(parts[0].str().toLong(), parts[1].str().toLong())
    }
    private fun scope(value: TraceScope): List<Any?> = when (value) {
        TraceScope.System -> listOf("system")
        is TraceScope.Application -> listOf("application", value.packageName)
        is TraceScope.Process -> listOf("process", scope(value.application), value.upid.toString(), span(value.lifetime))
        is TraceScope.Thread -> listOf("thread", scope(value.process), value.utid.toString(), span(value.lifetime))
        is TraceScope.Surface -> listOf("surface", scope(value.process), value.layerId.toString(), span(value.lifetime))
    }

    private fun readScope(value: Any?, depth: Int = 0): TraceScope {
        require(depth <= 2)
        val parts = value.arr()
        return when (parts.first()) {
            "system" -> TraceScope.System
            "application" -> TraceScope.Application(parts[1].str())
            "process" -> TraceScope.Process(readScope(parts[1], depth + 1) as TraceScope.Application,
                parts[2].str().toLong(), readSpan(parts[3]))
            "thread" -> TraceScope.Thread(readScope(parts[1], depth + 1) as TraceScope.Process,
                parts[2].str().toLong(), readSpan(parts[3]))
            "surface" -> TraceScope.Surface(readScope(parts[1], depth + 1) as TraceScope.Process,
                parts[2].str().toLong(), readSpan(parts[3]))
            else -> error("Unsupported trace scope")
        }
    }

    private fun need(value: EvidenceNeed) = mapOf(
        "id" to value.id, "semantics" to value.semantics, "unit" to value.unit.name,
        "span" to span(value.span), "scope" to scope(value.scope),
        "full_raw" to value.requireFullRaw, "window_coverage" to value.requireWindowCoverage
    )

    private fun readNeed(doc: Map<String, Any?>) = EvidenceNeed(
        doc["id"].str(), doc["semantics"].str(), CellUnit.valueOf(doc["unit"].str()),
        readSpan(doc["span"]), readScope(doc["scope"]), doc["full_raw"] as Boolean,
        doc["window_coverage"] as Boolean
    )

    private fun readPlan(doc: Map<String, Any?>): OperationPlan {
        require(doc["schema"] == "diagnostic-plan@1")
        val t = doc["trace"].obj()
        require(t["clock"] == "trace-local-ns")
        val trace = TraceIdentity(t["sha256"].str(), t["bytes"].str().toLong(), t["parser"].str(),
            Ingestion.valueOf(t["ingestion"].str()), readSpan(t["span"]))
        val slots = doc["slots"].arr()
        require(slots.size in 1..16)
        return OperationPlan(doc["operation"].str(), doc["worker"].str(), trace,
            doc["target"]?.str()?.let { TraceScope.Application(it) }, slots.map {
                val slot = it.obj()
                val required = slot["required_evidence"].arr()
                val optional = slot["optional_evidence"].arr()
                require(required.size + optional.size <= 16)
                FamilySlot(readFamily(slot["family"]), slot["required"] as Boolean, required.map { n -> readNeed(n.obj()) },
                    optional.map { n -> readNeed(n.obj()) }, slot["accept_partial"] as Boolean)
            })
    }

    private fun receipt(value: EvidenceReceipt) = mapOf(
        "id" to value.id, "operation" to value.operation, "worker" to value.worker, "trace_sha256" to value.traceSha256,
        "sha256" to value.contentSha256, "bytes" to value.byteCount.toString(),
        "semantics" to value.semantics, "unit" to value.unit.name, "span" to span(value.span),
        "scope" to scope(value.scope), "coverage" to value.coverage.name
    )

    private fun readReceipt(doc: Map<String, Any?>) = EvidenceReceipt(
        doc["id"].str(), doc["operation"].str(), doc["worker"].str(),
        doc["trace_sha256"].str(), doc["sha256"].str(), doc["bytes"].str().toInt(),
        doc["semantics"].str(), CellUnit.valueOf(doc["unit"].str()), readSpan(doc["span"]),
        readScope(doc["scope"]), Coverage.valueOf(doc["coverage"].str())
    )

    private fun outcome(value: FamilyOutcome) = mapOf(
        "family" to family(value.family), "grade" to value.grade.name, "reason" to value.reason,
        "evidence" to value.evidence,
        "table" to value.table?.let { table ->
            mapOf("columns" to table.columns.map { listOf(it.name, it.unit.name, it.nullable) }, "rows" to table.rows)
        }
    )

    private fun readOutcome(doc: Map<String, Any?>): FamilyOutcome {
        val table = doc["table"]?.obj()?.let { data ->
            val columns = data["columns"].arr()
            val rows = data["rows"].arr()
            require(columns.size in 1..32 && rows.size in 1..10_000)
            DiagnosticTable(columns.map {
                val fields = it.arr()
                require(fields.size == 3)
                DiagnosticColumn(fields[0].str(), CellUnit.valueOf(fields[1].str()), fields[2] as Boolean)
            }, rows.map { row ->
                val cells = row.arr()
                require(cells.size == columns.size)
                cells.map { it?.str() }
            })
        }
        val evidence = doc["evidence"].arr()
        require(evidence.size <= 16)
        return FamilyOutcome(readFamily(doc["family"]), OutcomeGrade.valueOf(doc["grade"].str()),
            doc["reason"].str(), evidence.map { it.str() }, table)
    }
}
