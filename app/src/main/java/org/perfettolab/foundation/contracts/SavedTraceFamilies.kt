package org.perfettolab.foundation.contracts

import perfettolab.Json
import perfettolab.arr
import perfettolab.str

/**
 * Contracts for retained projections. Increment 3 supplies verified source identity, lifetimes
 * and the actual extraction results from the protected worker.
 */
internal object SavedTraceFamilies {
    val scheduler = FamilyId("scheduler-window", 1)
    val blocking = FamilyId("blocking-inventory", 1)
    val presentation = FamilyId("compositor-stages", 1)

    val contracts: List<FamilyContract> = listOf(
        ProjectionContract(scheduler, TraceScope.Thread::class.java, false,
            columns("section", "state", "relationship", "cpu", "category", "upid", "utid", "name", "duration_ns", "intervals"),
            setOf("category", "check_bounds", "check_fence", "check_health", "pairing", "process", "reference", "thread")),
        ProjectionContract(blocking, TraceScope.Process::class.java, true,
            columns("section", "name", "upid", "utid", "category", "value", "duration_ns"),
            setOf("bounds", "event", "system_function_coverage", "system_io_wait", "target", "target_blocked_function",
                "target_io_wait", "target_thread_io_wait")),
        ProjectionContract(presentation, TraceScope.Surface::class.java, false,
            columns("section", "window_id", "source_id", "event_name", "ts_ns", "duration_ns", "track_id", "track_type",
                "track_name", "layer_name", "frame_number", "clipped_start_ns", "clipped_end_ns", "observed_count",
                "truncated", "detail"),
            setOf("event", "fence_check", "trace_bounds", "window_summary"))
    )

    private fun columns(vararg names: String) = names.map { name ->
        val unit = when (name) {
            "ts_ns", "duration_ns", "clipped_start_ns", "clipped_end_ns" -> CellUnit.NS
            "upid", "utid", "cpu", "source_id", "track_id", "window_id" -> CellUnit.TRACE_ID
            "observed_count" -> CellUnit.COUNT
            "truncated" -> CellUnit.FLAG
            // The preserved research table reuses value/intervals for trace bounds and diagnostics.
            "value", "intervals" -> CellUnit.KIND_DEPENDENT
            else -> CellUnit.TEXT
        }
        DiagnosticColumn(name, unit, nullable = name != "section")
    }

    fun decodeProjection(family: FamilyId, bytes: ByteArray): DiagnosticTable {
        val contract = contracts.single { it.id == family } as ProjectionContract
        return contract.parse(bytes)
    }

    private class ProjectionContract(
        override val id: FamilyId,
        private val scope: Class<out TraceScope>,
        private val fullRaw: Boolean,
        private val columns: List<DiagnosticColumn>,
        private val sections: Set<String>
    ) : FamilyContract {
        fun parse(bytes: ByteArray): DiagnosticTable {
            require(bytes.size in 1..DiagnosticReportCodec.MAX_DOCUMENT)
            val records = Json.parse(bytes).arr()
            require(records.size in 2..10_001 && records.first().arr() == columns.map { it.name })
            val rows = records.drop(1).map {
                it.arr().also { row -> require(row.size == columns.size) }.map { cell -> cell?.str() }
            }
            require(rows.all { it[0] in sections }) { "Unsupported projection section" }
            return DiagnosticTable(columns, rows)
        }

        override fun validate(
            plan: OperationPlan,
            slot: FamilySlot,
            inputs: Map<String, RetainedEvidence>,
            table: DiagnosticTable
        ) {
            val need = slot.requiredEvidence.single()
            require(need.semantics == id.name && need.unit == CellUnit.KIND_DEPENDENT &&
                scope.isInstance(need.scope) && (!fullRaw || need.requireFullRaw))
            val expected = parse(inputs.getValue(need.id).bytes)
            require(table.columns == expected.columns && table.rows.size == expected.rows.size &&
                table.rows.groupingBy { it }.eachCount() == expected.rows.groupingBy { it }.eachCount()) {
                "Projection and retained evidence differ"
            }
            when (id) {
                scheduler -> {
                    val bounds = table.rows.single { it[0] == "check_bounds" }
                    require(bounds[8]?.toLongOrNull() == plan.trace.span.startNs &&
                        bounds[9]?.toLongOrNull() == plan.trace.span.endNs)
                }
                blocking -> {
                    val process = need.scope as TraceScope.Process
                    val bounds = table.rows.filter { it[0] == "bounds" }.map { it[1] to it[5]?.toLongOrNull() }
                    require(bounds.size == 2 && bounds.toMap() == mapOf(
                        "trace_start" to plan.trace.span.startNs, "trace_end" to plan.trace.span.endNs
                    ))
                    require(table.rows.single { it[0] == "target" }[1] == process.application.packageName)
                    require(table.rows.filter { it[0]?.startsWith("target") == true }
                        .all { it[2]?.toLongOrNull() == process.upid }) { "Blocking target attribution mismatch" }
                }
                presentation -> validatePresentation(plan.trace.span, need.span, table.rows)
            }
        }

        private fun validatePresentation(trace: TraceSpan, coverage: TraceSpan, rows: List<List<String?>>) {
            val bounds = rows.single { it[0] == "trace_bounds" }
            val summary = rows.single { it[0] == "window_summary" }
            val fence = rows.single { it[0] == "fence_check" }
            require(bounds[4]?.toLongOrNull() == trace.startNs && bounds[5]?.toLongOrNull() == trace.endNs)
            require(summary[4]?.toLongOrNull() == coverage.startNs && summary[5]?.toLongOrNull() == coverage.endNs)
            val layer = requireNotNull(summary[9])
            val window = requireNotNull(summary[1])
            require(layer.isNotBlank() && fence[1] == window && fence[9] == layer && fence[15] == "match")
            val events = rows.filter { it[0] == "event" }
            require(events.isNotEmpty() && summary[13]?.toIntOrNull() == events.size)
            for (event in events) {
                val start = requireNotNull(event[11]).toLong()
                val end = requireNotNull(event[12]).toLong()
                require(event[1] == window && event[9] == layer && start in coverage.startNs until coverage.endNs &&
                    end in start..coverage.endNs) { "Stage event outside the qualified layer or window" }
            }
        }
    }
}
