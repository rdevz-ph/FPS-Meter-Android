package org.perfettolab.foundation

import perfettolab.ExtractionAssembler

/** Retained metadata inventory; system rows do not establish target blocking. */
internal object RetainedBlocking {
    private val header = listOf("section", "name", "upid", "utid", "category", "value", "duration_ns")

    fun extract(processor: NativeProcessor, template: String, target: String): Map<String, Any?> {
        val rows = mutableListOf<List<String?>>()
        var chars = 0
        var failure: String? = null
        processor.queryRows(ExtractionAssembler.render(template, target)) { columns, cells ->
            if (failure == null) {
                when {
                    columns.toList() != header || cells.size != header.size -> failure = "unrecognized-schema"
                    rows.size == 1024 -> failure = "row-limit"
                    cells.any { it != null && it !is Long && it !is String } -> failure = "unrecognized-type"
                    else -> {
                        val row = cells.map { it?.toString() }
                        chars += row.sumOf { it?.length ?: 0 }
                        if (chars > 100_000) failure = "output-limit" else rows.add(row)
                    }
                }
            }
        }
        return inventory(rows, failure)
    }

    fun inventory(rows: List<List<String?>>, failure: String? = null): Map<String, Any?> {
        val targetIds = rows.filter { it[0] == "target" }.mapNotNull { it[2]?.toLongOrNull() }.toSet()
        val reason = failure ?: when {
            targetIds.isEmpty() -> "target-unresolved"
            rows.any { it[0]?.startsWith("target_") == true && it[2]?.toLongOrNull() !in targetIds } -> "unbound-target"
            rows.any { it[0] == "health" } -> "trace-health-warning"
            rows.none { it[0] == "target_io_wait" } -> "no-retained-target-blocking-intervals"
            else -> null
        }
        return mapOf("schema" to "blocking-inventory@1", "reason" to reason,
            "availability" to if (reason == null) "observed" else "inconclusive",
            "columns" to header, "rows" to if (failure == null && reason != "unbound-target") rows else emptyList())
    }
}
