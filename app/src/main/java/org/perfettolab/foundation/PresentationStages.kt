package org.perfettolab.foundation

import perfettolab.WindowEvidence
import perfettolab.toLongExact

/** Bounded Phase 04A rows belong to the same loaded trace and selected windows. */
internal object PresentationStages {
    private val header = listOf("section","window_id","source_id","event_name","ts_ns","duration_ns","track_id","track_type","track_name","layer_name","frame_number","clipped_start_ns","clipped_end_ns","observed_count","truncated","detail")
    private val names = setOf("Queue", "Latch", "AcquireFenceSignaled", "PresentFenceSignaled")
    private const val CAP = 50

    fun render(template: String, windows: WindowEvidence): String {
        require(windows.candidates.isNotEmpty() && windows.candidates.size <= 5)
        val values = windows.candidates.map { c ->
            val layer = requireNotNull(c.gap.name)
            require(layer.length <= 4096 && !layer.contains('\u0000') && layer.contains("[${windows.packageName}/"))
            val id = c.id.toLongExact(); val start = requireNotNull(c.window.ts).toLongExact()
            val end = requireNotNull(c.window.end).toLongExact(); val gapEnd = requireNotNull(c.gap.end).toLongExact()
            val fence = requireNotNull(c.gap.entityId).toLongExact()
            require(id in 1L..5L && start < end && gapEnd in start..end && fence >= 0)
            "($id,$start,$end,$gapEnd,$fence,'${layer.replace("'", "''")}')"
        }
        require(template.indexOf("{{WINDOW_ROWS}}") >= 0 && template.indexOf("{{WINDOW_ROWS}}") == template.lastIndexOf("{{WINDOW_ROWS}}"))
        return template.replace("{{WINDOW_ROWS}}", values.joinToString(",\n"))
    }

    fun assemble(windows: WindowEvidence, rows: List<Map<String, Any?>>): Map<String, Any?> {
        require(rows.size <= 266)
        val bounds = rows.filter { it["section"] == "trace_bounds" }.single()
        require(bounds["ts_ns"] == windows.bounds.ts?.toLongExact() && bounds["duration_ns"] == windows.bounds.end?.toLongExact())
        val results = windows.candidates.map { c ->
            val id = c.id.toLongExact(); val layer = requireNotNull(c.gap.name)
            val start = requireNotNull(c.window.ts).toLongExact(); val end = requireNotNull(c.window.end).toLongExact()
            val fence = rows.filter { it["section"] == "fence_check" && it["window_id"] == id }.single()
            require(fence["detail"] == "match" && fence["observed_count"] == 1L && fence["source_id"] == c.gap.entityId?.toLongExact() && fence["ts_ns"] == c.gap.end?.toLongExact() && fence["layer_name"] == layer)
            val summary = rows.filter { it["section"] == "window_summary" && it["window_id"] == id }.single()
            require(summary["ts_ns"] == start && summary["duration_ns"] == end && summary["layer_name"] == layer)
            val count = summary["observed_count"] as? Long ?: error("Missing event count")
            require(count >= 0 && summary["truncated"] == if (count > CAP) 1L else 0L)
            val events = rows.filter { it["section"] == "event" && it["window_id"] == id }
            require(events.size.toLong() == minOf(count, (CAP + 1).toLong()))
            var last: Pair<Long, Long>? = null
            for (event in events) {
                val ts = event["ts_ns"] as? Long ?: error("Missing timestamp")
                val dur = event["duration_ns"] as? Long ?: error("Missing duration")
                val source = event["source_id"] as? Long ?: error("Missing source ID")
                require(event["event_name"] in names && event["layer_name"] == layer && source >= 0 && ts >= 0)
                require(last == null || ts > last!!.first || (ts == last!!.first && source > last!!.second))
                last = ts to source
                if (dur > 0) {
                    require(ts < end && dur <= Long.MAX_VALUE - ts && ts + dur > start)
                    require(event["clipped_start_ns"] == maxOf(ts, start) && event["clipped_end_ns"] == minOf(ts + dur, end))
                } else {
                    require(ts >= start && ts < end)
                    if (dur == 0L) require(event["clipped_start_ns"] == ts && event["clipped_end_ns"] == ts)
                    else require(event["clipped_start_ns"] == null && event["clipped_end_ns"] == null)
                }
            }
            mapOf("window_id" to id, "matching_event_count" to count, "detail_count" to minOf(count, CAP.toLong()),
                "truncated" to (count > CAP), "availability" to if (count == 0L) "not_observed_capture_unknown" else "observed",
                "events" to events.take(CAP).map { e -> e.filterKeys { it in setOf("source_id","event_name","ts_ns","duration_ns","track_id","track_type","track_name","layer_name","frame_number","clipped_start_ns","clipped_end_ns") } })
        }
        require(rows.size == 1 + windows.candidates.size * 2 + results.sumOf { minOf(it["matching_event_count"] as Long, (CAP + 1).toLong()).toInt() })
        return mapOf("schema_version" to "phase04a-1", "timestamp_unit" to "ns", "windows" to results,
            "source" to "same worker trace; window selection from hash-checked windows.json", "capture_coverage" to "unknown",
            "limitations" to "Overlapping windows share events. Presentation stages do not establish GPU utilization or cause.")
    }

    fun collect(columns: Array<String>, row: Array<Any?>): Map<String, Any?> {
        require(columns.toList() == header && row.size == header.size)
        require(row.all { it == null || it is Long || (it is String && it.length <= 4096) })
        return header.zip(row.toList()).toMap()
    }
}
