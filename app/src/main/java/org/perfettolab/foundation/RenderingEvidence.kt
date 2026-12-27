package org.perfettolab.foundation

import perfettolab.WindowEvidence
import perfettolab.toLongExact
import java.util.Locale

/** Optional, trace-local, bounded results from the benchmarked Phase 04B query. */
internal object RenderingEvidence {
    private val header = listOf("section", "family", "event_id", "ts_ns", "duration_ns", "event_name", "track_id", "pid", "tid", "thread_name", "process_name", "attribution", "matching_count", "retained_count", "truncated", "longest_duration_ns", "first_ts_ns", "last_ts_ns")
    private val families = listOf("vulkan", "swappy", "wait")
    private const val CAP = 50

    fun render(template: String, packageName: String): String {
        require(packageName.isNotBlank() && packageName.length <= 255 && !packageName.contains('\u0000'))
        val token = "{{TARGET_PACKAGE}}"
        require(template.indexOf(token) >= 0 && template.indexOf(token) == template.lastIndexOf(token))
        return template.replace(token, "'${packageName.replace("'", "''")}'")
    }

    fun collect(columns: Array<String>, row: Array<Any?>): Map<String, Any?> {
        require(columns.toList() == header && row.size == header.size)
        require(row.all { it == null || it is Long || (it is String && it.length <= 4096) })
        return header.zip(row.toList()).toMap()
    }

    fun assemble(packageName: String, windows: WindowEvidence, rows: List<Map<String, Any?>>): Map<String, Any?> {
        require(rows.size in 4..154 && windows.packageName == packageName)
        val bounds = rows.filter { it["section"] == "trace_bounds" }.single()
        val start = bounds["ts_ns"] as? Long ?: error("Missing trace start")
        val length = bounds["duration_ns"] as? Long ?: error("Missing trace duration")
        require(start >= 0 && length > 0 && length <= Long.MAX_VALUE - start)
        val end = start + length
        require(start == windows.bounds.ts?.toLongExact() && end == windows.bounds.end?.toLongExact())
        val summaries = rows.filter { it["section"] == "summary" }
        val events = rows.filter { it["section"] == "event" }
        require(summaries.size == 3 && rows.size == 1 + summaries.size + events.size)
        val results = families.map { family ->
            val summary = summaries.single { it["family"] == family }
            val count = summary["matching_count"] as? Long ?: error("Missing count")
            val retained = summary["retained_count"] as? Long ?: error("Missing retained count")
            require(count >= 0 && retained == minOf(count, CAP.toLong()) && summary["truncated"] == if (count > CAP) 1L else 0L)
            val selected = events.filter { it["family"] == family }
            require(selected.size.toLong() == retained)
            val first = summary["first_ts_ns"] as? Long
            val last = summary["last_ts_ns"] as? Long
            val longest = summary["longest_duration_ns"] as? Long
            if (count == 0L) require(first == null && last == null && longest == null)
            else require(first != null && last != null && first in start..end && last in first..end && (longest == null || longest >= 0))
            var previous: Pair<Long, Long>? = null
            val details = selected.map { event ->
                val id = event["event_id"] as? Long ?: error("Missing marker ID")
                val ts = event["ts_ns"] as? Long ?: error("Missing marker timestamp")
                val dur = event["duration_ns"] as? Long ?: error("Missing marker duration")
                val name = (event["event_name"] as? String)?.lowercase(Locale.ROOT) ?: error("Missing marker name")
                val actualFamily = when {
                    "waituntil" in name -> "wait"
                    "swappy" in name -> "swappy"
                    listOf("queuesubmit", "queuepresentkhr", "acquirenextimagekhr").any { it in name } -> "vulkan"
                    else -> error("Unexpected marker")
                }
                require(actualFamily == family && id >= 0 && ts in start..end && dur >= -1 && (event["track_id"] as? Long)?.let { it >= 0 } == true)
                require(first != null && last != null && ts in first..last && (dur < 0 || (longest != null && dur <= longest)))
                require(previous == null || ts > previous!!.first || (ts == previous!!.first && id > previous!!.second))
                previous = ts to id
                val attribution = event["attribution"]
                val process = event["process_name"] as? String
                require(attribution == "same_thread_surfaceview" || (attribution == "process_name" && (process == packageName || process?.startsWith("$packageName:") == true)))
                event.filterKeys { it in setOf("event_id", "ts_ns", "duration_ns", "event_name", "track_id", "pid", "tid", "thread_name", "process_name", "attribution") }
            }
            require(selected.isEmpty() || selected.first()["ts_ns"] == first)
            mapOf("family" to family, "availability" to if (count == 0L) "not_observed_capture_unknown" else "observed",
                "matching_count" to count, "retained_count" to retained, "truncated" to (count > CAP),
                "longest_duration_ns" to longest, "first_ts_ns" to first, "last_ts_ns" to last, "events" to details)
        }
        require(events.size == results.sumOf { (it["retained_count"] as Long).toInt() })
        return mapOf("schema_version" to "phase04b-1", "timestamp_unit" to "ns", "application_package" to packageName,
            "trace_bounds_start_ns" to start, "trace_bounds_end_ns" to end, "source" to "same loaded worker trace as hash-checked evidence and windows",
            "capture_coverage" to "unknown", "families" to results,
            "limitations" to listOf("Same-thread SurfaceView attribution is indirect; process names may be missing.",
                "Marker durations are not GPU utilization, active CPU time, physical presentation timestamps, or proof of cause.",
                "Details are capped per family. No presentation-window correlation is inferred."))
    }
}
