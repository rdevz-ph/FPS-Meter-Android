package org.perfettolab.foundation

import org.perfettolab.foundation.contracts.*
import perfettolab.Json
import perfettolab.WindowEvidence
import perfettolab.toLongExact
import java.util.UUID

/** One independently validated, partial observation per retained scope. No capture-completeness claim. */
internal object WorkerFamilies {
    private val eligibility = DiagnosticEligibility(SavedTraceFamilies.contracts)
    private fun projection(table: DiagnosticTable) =
        Json.canonical(listOf(table.columns.map { it.name }) + table.rows)

    fun produce(trace: TraceIdentity, operation: String, worker: String, target: TraceScope.Application,
                family: FamilyId, scope: TraceScope, span: TraceSpan, raw: ByteArray): Any {
        val id = family.name
        val need = EvidenceNeed(id,id,CellUnit.KIND_DEPENDENT,span,scope,
            requireFullRaw = family == SavedTraceFamilies.blocking, requireWindowCoverage = false)
        val plan = OperationPlan(operation,worker,trace,target,
            listOf(FamilySlot(family,true,listOf(need),acceptPartial=true)))
        val receipt = EvidenceReceipt(id,operation,worker,trace.sha256,Json.sha256(raw),raw.size,
            id,need.unit,span,scope,Coverage.PARTIAL)
        val inputs = mapOf(id to RetainedEvidence(receipt,raw))
        val result = eligibility.compose(plan,inputs,mapOf(family to { evidence ->
            FamilyOutcome(family,OutcomeGrade.PARTIAL,"retained-only",listOf(id),
                SavedTraceFamilies.decodeProjection(family,evidence.getValue(id).bytes))
        }))
        eligibility.validate(result,inputs)
        return requireNotNull(Json.parse(DiagnosticReportCodec.encode(result)))
    }

    fun verify(document: Any?, operation: String, digest: String, size: Long, target: String? = null) {
        val report = DiagnosticReportCodec.decode(Json.canonical(document))
        require(report.plan.operation == operation && report.plan.trace.sha256 == digest && report.plan.trace.bytes == size)
        if (target != null) require(report.plan.target?.packageName == target)
        val receipt = report.receipts.values.single()
        val raw = projection(requireNotNull(report.outcomes.single().table))
        eligibility.validate(report,mapOf(receipt.id to RetainedEvidence(receipt,raw)))
    }

    fun primary(evidence: Map<*,*>, target: String, expected: Long): Long? {
        if (expected !in 1L..200L || evidence["application_package"] != target ||
            (evidence["truncated"] as? Map<*,*>)?.get("process") != false) return null
        val processes = (evidence["records"] as? Map<*,*>)?.get("process") as? List<*> ?: return null
        if (processes.size.toLong() != expected) return null
        val ids = mutableSetOf<Long>()
        val main = mutableListOf<Long>()
        for (item in processes) {
            val row = item as? Map<*,*> ?: return null
            val id = row["entity_id"].toString().toLongOrNull() ?: return null
            if (id < 0 || !ids.add(id) || row["text_truncated"].toString() != "0") return null
            val names = listOfNotNull(row["name"] as? String, row["detail"] as? String)
            val child = names.any { it.startsWith("$target:") }
            if (target in names && !child) main += id
            else if (!child || target in names) return null
        }
        return main.singleOrNull()
    }

    fun extract(processor: NativeProcessor, operation: String, digest: String, size: Long, windows: WindowEvidence, evidence: Map<*,*>,
                stages: List<Map<String,Any?>>, blocking: Map<String,Any?>, template: String): Map<String,Any> {
        val bounds = TraceSpan(windows.bounds.ts!!.toLongExact(),windows.bounds.end!!.toLongExact())
        val trace = TraceIdentity(digest,size,"perfetto-59.1-descriptor",Ingestion.FULL_RAW,bounds)
        val app = TraceScope.Application(windows.packageName)
        val worker = UUID.randomUUID().toString()
        val results = linkedMapOf<String,Any>()
        var budget = 800_000
        fun retain(key: String, build: () -> Any) {
            try {
                val value = build()
                val cost = Json.canonical(value).size
                if (cost <= budget) { results[key] = value; budget -= cost }
                else results[key] = "result-budget-exceeded"
            } catch (_: Exception) { results[key] = "insufficient-or-inconsistent-evidence" }
        }

        val count = windows.targetCount.toLongExact()
        val upid = primary(evidence,app.packageName,count)
            ?: return mapOf("attribution" to "unique-target-unconfirmed")
        // Restrict this scope to retained trace time, without asserting creation or death outside it.
        val process = TraceScope.Process(app,upid,bounds)
        if (count != 1L) results["blocking"] = "unique-target-unconfirmed"
        else retain("blocking") {
            require(blocking["reason"] == null)
            val raw = Json.canonical(listOf(blocking["columns"]) + (blocking["rows"] as List<*>))
            produce(trace,operation,worker,app,SavedTraceFamilies.blocking,process,bounds,raw)
        }
        for (candidate in windows.candidates) {
            val id = candidate.id.toLongExact()
            val span = TraceSpan(candidate.window.ts!!.toLongExact(),candidate.window.end!!.toLongExact())
            if (count != 1L) results["presentation-$id"] = "unique-target-unconfirmed"
            else retain("presentation-$id") {
                val layer = requireNotNull(candidate.gap.name)
                val layerId = layer.substringAfterLast('#',"").toLong()
                val rows = stages.filter { it["section"] == "trace_bounds" || it["window_id"] == id }
                require(rows.single { it["section"]=="window_summary" }["truncated"] == 0L)
                val raw = Json.canonical(listOf(rows.first().keys.toList()) + rows.map { row -> row.values.map { it?.toString() } })
                produce(trace,operation,worker,app,SavedTraceFamilies.presentation,
                    TraceScope.Surface(process,layerId,span),span,raw)
            }
            retain("scheduler-$id") {
                val runnable = candidate.evidence["runnable"].orEmpty().filter { it.relatedId?.toLongExact() == upid }
                val thread = runnable.firstOrNull { it.name=="UnityMain" } ?: runnable.first()
                val utid = thread.entityId!!.toLongExact()
                val fence = candidate.gap.entityId!!.toLongExact()
                require(utid >= 0 && fence >= 0 && span in bounds)
                val sql = template.replace("{{UTID}}",utid.toString()).replace("{{UPID}}",upid.toString())
                    .replace("{{START}}",span.startNs.toString()).replace("{{END}}",span.endNs.toString())
                    .replace("{{FENCE}}",fence.toString())
                val data = mutableListOf<List<String?>>()
                var chars = 0
                processor.queryRows(sql) { columns,row ->
                    if (data.isEmpty()) data.add(columns.toList())
                    check(data.size <= 2048 && row.all { it == null || it is Long || it is String })
                    val cells = row.map { it?.toString() }
                    chars += cells.sumOf { it?.length ?: 0 }
                    check(chars <= 150000)
                    data.add(cells)
                }
                val check = data.single { it[0]=="check_fence" }
                require(check[7]==candidate.gap.name && check[8]==candidate.gap.end.toString())
                require(data.any { it[0]=="pairing" })
                produce(trace,operation,worker,app,SavedTraceFamilies.scheduler,
                    TraceScope.Thread(process,utid,span),span,Json.canonical(data))
            }
        }
        return results
    }
}
