package org.perfettolab.foundation

/** WP3 Group C system projection. Includes idle intervals and makes no target-load claim. */
internal object RetainedScheduling {
    private const val sql = """SELECT cpu, count(*) AS intervals, sum(dur) AS duration_ns,
min(ts) AS start_ns, max(ts+dur) AS end_ns FROM sched,trace_bounds
WHERE dur>0 AND ts>=start_ts AND ts+dur<=end_ts GROUP BY cpu ORDER BY cpu LIMIT 257"""
    private val columns = listOf("cpu", "intervals", "duration_ns", "start_ns", "end_ns")

    fun extract(processor: NativeProcessor): Map<String, Any?> {
        val rows = mutableListOf<List<Long>>()
        processor.queryRows(sql) { names, cells ->
            rows.add(if (names.toList() == columns && cells.all { it is Long }) cells.map { it as Long } else emptyList())
        }
        return qualify(rows)
    }

    fun qualify(rows: List<List<Long>>): Map<String, Any?> {
        val reason = when {
            rows.isEmpty() -> "no-retained-intervals"
            rows.size > 256 -> "cpu-output-limit"
            rows.any { it.size != 5 || it[0] < 0 || it[1] <= 0 || it[2] <= 0 ||
                it[3] < 0 || it[4] <= it[3] || it[2] > it[4] - it[3] } -> "invalid-retained-intervals"
            rows.map { it[0] }.distinct().size != rows.size -> "duplicate-cpu"
            else -> null
        }
        return mapOf("schema" to "retained-system-scheduling@1", "scope" to "system",
            "availability" to if (reason == null) "observed" else "unavailable",
            "reason" to reason, "columns" to columns,
            "rows" to if (reason == null) rows.map { row -> row.map(Long::toString) } else emptyList())
    }
}
