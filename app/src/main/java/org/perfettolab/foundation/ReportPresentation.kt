package org.perfettolab.foundation

import perfettolab.Json
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.util.Locale

internal data class Section(val title: String, val content: String, val initiallyExpanded: Boolean = false)
internal data class ScreenReport(val status: String, val sections: List<Section>)
internal fun reportHeading(status: String): String = when (status) {
    "complete" -> "Diagnostic report — analysis complete"
    "partial" -> "Diagnostic report — analysis partial"
    else -> "Diagnostic report — analysis failed"
}
private fun formatMemoryMeasurement(value: Any?, name: Any?, unit: Any?): String? {
    val raw = value?.toString() ?: return null
    if (raw.length > 128) return null
    val number = raw.toBigDecimalOrNull() ?: return null
    if (number.precision() > 128 || number.scale() !in -128..128) return null
    if (unit == "bytes") return "${number.divide(BigDecimal.valueOf(1048576L), 1, RoundingMode.HALF_UP).toPlainString()} MiB"
    val counter = (name as? String)?.let { n ->
        listOf("pgscan_", "pgsteal_", "allocstall_", "pswpin_", "pswpout_", "oom_kill_").any { n.startsWith(it) }
    } == true || unit == "count"
    val stripped = number.stripTrailingZeros()
    val formatted = if (counter && stripped.scale() <= 0 && stripped.scale() >= -128) stripped.toBigIntegerExact().toString() else raw
    return "$formatted (${unit ?: "unit unknown"})"
}
private fun obj(v: Any?): Map<*, *> = v as? Map<*, *> ?: emptyMap<Any, Any>()
private fun arr(v: Any?): List<*> = v as? List<*> ?: emptyList<Any>()
private fun duration(v: Any?): String = v?.toString()?.toDoubleOrNull()?.let { String.format(Locale.US, "%.1f ms", it / 1_000_000.0) } ?: "Unavailable"
private fun available(v: Any?): String = when (v) {
    "observed" -> "Evidence recorded"
    "not_observed", "not_observed_capture_unknown" -> "No matching evidence recorded"
    "unsupported" -> "Instrumentation unsupported"
    "not_assessed" -> "Not yet assessed"
    else -> "Evidence unavailable"
}

internal fun decode(bytes: ByteArray, evidenceBytes: ByteArray? = null, windowBytes: ByteArray? = null): ScreenReport {
    val root = Json.parse(bytes) as? Map<*, *> ?: error("Expected a diagnostic report")
    require(root["schema_version"] == "phase03e-1") { "Unsupported report version" }
    val status = root["status"] as? String ?: error("Missing report status")
    require(status in setOf("complete", "partial", "failed")) { "Invalid report status" }
    val stages = root["stages"] as? Map<*, *> ?: error("Missing stages")
    for (key in listOf("extraction", "quality", "findings", "windows", "stutter")) {
        val stage = stages[key] as? Map<*, *> ?: error("Missing stage: $key")
        require(stage["status"] in setOf("complete", "partial", "unavailable", "failed")) { "Invalid stage status: $key" }
    }
    var evidence: Map<*, *> = emptyMap<Any, Any>()
    var windows: Map<*, *> = emptyMap<Any, Any>()
    val hashes = obj(obj(root["provenance"])["input_sha256"])
    if (evidenceBytes != null) {
        require(hashes["extraction"] == Json.sha256(evidenceBytes)) { "Evidence does not match report" }
        evidence = Json.parse(evidenceBytes) as? Map<*, *> ?: error("Invalid evidence")
        require(evidence["schema_version"] == "phase03a-1" && evidence["application_package"] == root["application_package"] && evidence["records"] is Map<*, *>) { "Evidence association mismatch" }
    }
    if (windowBytes != null) {
        require(hashes["windows"] == Json.sha256(windowBytes)) { "Windows do not match report" }
        windows = Json.parse(windowBytes) as? Map<*, *> ?: error("Invalid windows")
        require(windows["schema_version"] == "phase03d1-1" && windows["application_package"] == root["application_package"]) { "Window association mismatch" }
    }
    val candidates = arr(windows["candidates"])
    val findings = arr(obj(root["findings"])["findings"]).map { obj(it) }
    fun qualityAllows(category: String): Boolean {
        val quality = obj(root["quality"])
        val item = obj(obj(quality["categories"])[category])
        return quality["overall"] in setOf("usable", "usable_with_limitations") &&
            item["availability"] == "observed" && item["classification"] in setOf("usable", "usable_with_limitations")
    }
    fun findingSupported(finding: Map<*, *>): Boolean {
        val category = when (finding["category"]) {
            "cpu" -> "scheduling"
            "other_process_cpu" -> "other_process_cpu"
            "system_memory" -> "system_memory"
            "process_memory" -> "process_memory"
            "presentation" -> "presentation"
            else -> return true
        }
        return qualityAllows(category)
    }
    val overview = mutableListOf("Application: ${root["application_package"] ?: "Unavailable"}")
    overview += "Analysis ID: ${root["analysis_id"] ?: "Unavailable"}"
    val snapshot = obj(root["trace_input"])
    if (snapshot.isNotEmpty()) {
        overview += "Worker attempt: ${snapshot["worker_attempt"] ?: "Unavailable"}"
        overview += "Trace input: ${snapshot["bytes"] ?: "Unknown"} bytes\nSHA-256: ${snapshot["sha256"] ?: "Unavailable"}"
    } else overview += "Trace fingerprint unavailable for this report."
    val recording = obj(obj(root["trace_input"])["recorder"])
    if (recording.isNotEmpty()) {
        if (recording["incomplete"] == true) {
            val stop = recording["stop"].toString().toInt()
            overview += "Incomplete recording (stop $stop): " + (recording["termination"] ?: org.perfettolab.acquisitionresearch.RecorderProof.reason(stop))
        }
        val mask = recording["source_mask_v1"]?.toString()?.toIntOrNull() ?: 0
        overview += com.rdevzph.fpsmeter.capability.SchedulingCaptureConfig.describe(mask,recording["wire_revision"]?.toString()?.toIntOrNull() ?: 1)
        overview += "${recording["capture_ms"]} ms elapsed of ${recording["duration_ms"]} ms requested. Retained coverage depends on trace evidence."
    }
    (root["raw_metadata_check"] as? String)?.let { overview += it }
    val retained = obj(evidence["records"])
    val capped = obj(evidence["truncated"])
    obj(root["wp3_comparison_v1"]).forEach { (key,value) ->
        overview += "WP3 frozen reference $key: $value"
    }
    if (retained.isNotEmpty()) {
        val counts = listOf("process","thread","cpu","presentation","system_memory","process_memory")
            .joinToString(", ") { section -> "$section=${arr(retained[section]).size}" }
        overview += "Retained evidence rows: $counts. Zero rows means no retained evidence."
        val limited = capped.filterValues { it == true }.keys
        if (limited.isNotEmpty()) overview += "Row limits reached for ${limited.joinToString()}. Counts cover retained rows only."
        val stats = arr(retained["integrity"]).map(::obj)
        val flushCounts = setOf("traced_flushes_requested","traced_flushes_succeeded")
        fun uniqueCounter(name: String) = stats.singleOrNull { it["name"] == name }?.get("n1")?.toString()?.toLongOrNull()
        val requested = uniqueCounter("traced_flushes_requested")
        val succeeded = uniqueCounter("traced_flushes_succeeded")
        if (requested != null && succeeded != null && requested > succeeded && succeeded >= 0)
            overview += "${requested-succeeded} flush requests lack matching successes in the counters. Lost data volume is unknown."
        stats.filter { it["name"].toString() in flushCounts }.forEach {
            overview += "${it["name"]} = ${it["n1"] ?: "unknown"}"
        }
        stats.filter { it["name"].toString() !in flushCounts && (it["n1"]?.toString()?.toLongOrNull() ?: 0L) > 0 }
            .take(8).forEach {
                val explanation = if (it["name"] == "graphics_frame_event_parser_errors")
                    "Parser counter includes present-fence events. It cannot count lost frames."
                else "Coverage may be limited."
                overview += "Trace health: ${it["name"]} = ${it["n1"]}. $explanation"
            }
    }
    obj(windows["trace_bounds"])["n1"]?.let { overview += "Trace duration: ${duration(it)}" }
    if (windowBytes != null) {
        val total = windows["qualifying_candidate_count"] as? BigInteger ?: error("Eligible count missing")
        require(windows["candidates"] is List<*> && total >= BigInteger.valueOf(candidates.size.toLong())) { "Invalid candidate count" }
        overview += if (total == BigInteger.ZERO) "No matching presentation gaps recorded; recording completeness is unknown." else "$total presentation gaps identified"
        overview += "${candidates.size} investigated in detail"
        overview += "${total - BigInteger.valueOf(candidates.size.toLong())} not individually investigated"
    } else overview += "Presentation gap coverage unavailable"
    findings.filter { findingSupported(it) }.mapNotNull { it["title"] as? String }.take(5).forEach { overview += "• $it" }
    overview += "Insufficient evidence: recording completeness could not be verified and a cause has not been established."
    val stutterCandidates = arr(obj(root["stutter"])["candidates"]).map { obj(it) }
    if (stutterCandidates.isNotEmpty() && stutterCandidates.all { it["possible_contributors_status"] == "not_assessed" })
        overview += "Possible contributors were not assessed; timing alone does not establish a cause."
    if (status != "complete") overview += "Report status: $status; some evidence may be unavailable."

    val graphics = mutableListOf<String>()
    if (capped["presentation"] == true) graphics += "Only the largest retained presentation intervals are listed. Their distribution cannot establish overall frame pacing."
    if (windows["candidate_limit_reached"] == true)
        graphics += "Showing ${candidates.size} of ${windows["qualifying_candidate_count"]} qualifying gaps."
    val stageEvidence = root["presentation_stages"] as? Map<*, *>
    val stageWindows = arr(stageEvidence?.get("windows")).map { obj(it) }
    if (!root.containsKey("presentation_stages")) graphics += "Presentation-stage evidence was not collected in this report."
    else if (stageEvidence == null) graphics += "Presentation-stage evidence is unavailable for this report."
    if (candidates.isEmpty()) graphics += "No investigation windows available."
    if (candidates.isNotEmpty()) graphics += "Confirmed observation: these gaps are intervals between recorded SurfaceFlinger presentation events, not engine frame times."
    candidates.forEachIndexed { index, raw ->
        val candidate = obj(raw)
        val lines = mutableListOf("Presentation Gap ${index + 1}", "Gap duration: ${duration(obj(candidate["gap"])["n1"])}")
        val window = obj(candidate["window"])
        val start = window["ts_ns"]?.toString()?.toBigIntegerOrNull()
        val end = window["end_ns"]?.toString()?.toBigIntegerOrNull()
        if (start != null && end != null && end > start) {
            lines += "Investigation window: ${duration(end - start)} ($start to $end ns on the trace clock)."
            lines += "CPU execution and runnable intervals cover this window. Runnable totals do not measure individual wakeup-to-run delays."
        }
        val stage = stageWindows.singleOrNull { it["window_id"] == candidate["candidate_id"] }
        if (stage != null) {
            lines += available(stage["availability"])
            stage["matching_event_count"]?.let { lines += "Matching events: $it" }
            stage["detail_count"]?.let { lines += "Retained detailed events: $it" }
            val events = arr(stage["events"]).map { obj(it) }
            if (stage["events"] is List<*>) {
                lines += "Stage counts from retained details:"
                for ((name, label) in listOf("Queue" to "Queue", "Latch" to "Latch", "AcquireFenceSignaled" to "Acquire-fence", "PresentFenceSignaled" to "Presentation-fence"))
                    lines += "$label events: ${events.count { it["event_name"] == name }}"
            }
            if (stage["truncated"] == true) lines += "Only part of the detailed evidence is displayed; stage counts are partial."
            lines += "Recording completeness could not be verified."
        } else if (stageEvidence != null) lines += "Presentation-stage evidence unavailable for this window."
        graphics += lines.joinToString("\n")
    }
    graphics += "Windows may overlap. Presentation events do not establish GPU utilization or a cause."
    val rendering = root["rendering_evidence"] as? Map<*, *>
    val renderingLines = mutableListOf("Rendering Activity")
    when {
        !root.containsKey("rendering_evidence") -> renderingLines += "Rendering evidence was not collected in this report."
        rendering == null || rendering["availability"] == "unavailable" -> renderingLines += "Rendering evidence is unavailable."
        else -> {
            val families = arr(rendering["families"]).map { obj(it) }
            for ((id, label) in listOf("vulkan" to "Vulkan", "swappy" to "Swappy", "wait" to "Synchronization waits")) {
                val family = families.singleOrNull { it["family"] == id }
                if (family == null) renderingLines += "$label: Evidence unavailable."
                else if (family["availability"] != "observed") renderingLines += "$label: ${available(family["availability"])}. Recording completeness is unknown."
                else {
                    renderingLines += "$label: ${family["matching_count"]} matching markers; longest recorded duration ${duration(family["longest_duration_ns"])}."
                    if (family["truncated"] == true) renderingLines += "$label details are truncated (${family["retained_count"]} retained)."
                }
            }
            val details = families.flatMap { arr(it["events"]) }.map { obj(it) }
            val threads = details.map { event ->
                val name = event["thread_name"] as? String ?: "Thread"
                val tid = event["tid"]?.let { " (TID $it)" } ?: ""
                "$name$tid"
            }.distinct().take(3)
            if (threads.isNotEmpty()) renderingLines += "Threads in retained details: ${threads.joinToString(", ")}"
            if (details.any { it["attribution"] == "same_thread_surfaceview" })
                renderingLines += "Some attribution is indirect: the same thread recorded a target SurfaceView marker. Process identity may be unavailable."
            if (details.any { it["attribution"] == "process_name" })
                renderingLines += "Some markers have a target process-name association."
            renderingLines += "Swappy CPU and GPU timings are frame-timing markers, not active CPU time or GPU utilization. Queue submission does not prove GPU completion; a presentation call is not a physical display timestamp. Acquisition and pacing waits can include waiting. Markers do not establish a cause and are not correlated with individual gaps."
        }
    }
    graphics += renderingLines.joinToString("\n")
    val cpu = mutableListOf<String>()
    val targetIds = arr(retained["process"]).mapNotNull { obj(it)["entity_id"]?.toString()?.toLongOrNull() }.toSet()
    if (targetIds.size > 1) cpu += "Observed ${targetIds.size} target process identities. Trace-local UPIDs distinguish processes and restarts."
    if (qualityAllows("scheduling")) {
        for (section in listOf("cpu","runnable")) {
            val label = if (section == "cpu") "execution" else "runnable activity"
            val rows = arr(retained[section]).map(::obj).filter { it["entity_id"].toString().toLongOrNull() in targetIds &&
                it["unit"] == "ns" && it["n2"].toString().toLongOrNull()?.let { n -> n >= 0 } == true }
            for (r in rows.take(8)) cpu += "UPID ${r["entity_id"]} · retained $label across threads: ${duration(r["n2"])}. Incomplete intervals: ${r["n3"] ?: "unknown"}."
            if (rows.size > 8) cpu += "Additional process totals in Technical Details."
        }
    }
    findings.filter { it["category"] in setOf("cpu", "other_process_cpu") && findingSupported(it) }.mapNotNull { it["title"] as? String }.distinct().forEach { cpu += it }
    for (raw in arr(obj(root["stutter"])["candidates"])) {
        val c = obj(raw); val lines = mutableListOf("Presentation Gap ${c["candidate_id"] ?: "?"}")
        for ((key, label) in listOf("target_cpu" to "Thread execution", "runnable" to "Runnable activity", "other_cpu" to "Other-process CPU")) {
            val item = obj(c[key]); lines += "$label: ${available(item["availability"])}"
            val category = if (key == "other_cpu") "other_process_cpu" else "scheduling"
            if (item["interpretation_state"] == "withheld_quality" || (item["availability"] == "observed" && !qualityAllows(category)))
                lines += "$label: Insufficient evidence for interpretation because recording quality is limited."
            if (item["source_truncated"] == true || item["display_truncated"] == true || obj(item["display_truncated"]).values.any { it == true })
                lines += "$label details are incomplete."
        }
        val targetCpu = obj(c["target_cpu"])
        if (qualityAllows("scheduling") && targetCpu["availability"] == "observed" && targetCpu["interpretation_state"] == "available") arr(targetCpu["threads"]).map { obj(it) }.take(3).forEach { thread ->
            lines += "${thread["name"] ?: "Thread"}: ${duration(thread["duration_ns"])} execution (UPID ${thread["upid"]}, UTID ${thread["utid"]})"
        }
        val runnable = obj(c["runnable"])
        if (qualityAllows("scheduling") && runnable["availability"] == "observed" && runnable["interpretation_state"] == "available") {
            val states = obj(runnable["states"])
            for (state in listOf("R", "R+")) {
                val thread = arr(states[state]).firstOrNull()?.let { obj(it) }
                if (thread != null && thread["duration_ns"] != null && thread["state"] == state)
                    lines += "Recorded $state runnable intervals: ${thread["name"] ?: "Thread"}, ${duration(thread["duration_ns"])} in this window (UPID ${thread["upid"]}, UTID ${thread["utid"]})."
            }
        }
        val other = obj(c["other_cpu"])
        if (qualityAllows("other_process_cpu") && other["availability"] == "observed" && other["interpretation_state"] == "available") {
            val process = arr(other["processes"]).firstOrNull()?.let { obj(it) }
            if (process != null && process["cpu_ns"] != null)
                lines += "Other-process activity: ${process["name"] ?: "Process"}, ${duration(process["cpu_ns"])} CPU execution in this window."
        }
        val incomplete = obj(c["incomplete_evidence"])
        if (incomplete["runnable_rows"]?.toString()?.toLongOrNull()?.let { it > 0 } == true ||
            incomplete["sched_rows"]?.toString()?.toLongOrNull()?.let { it > 0 } == true)
            lines += "Some scheduling records are incomplete."
        lines += "These are recorded aggregates, not verified wakeup-to-run delays or proof of interference. Recording completeness is unknown."
        cpu += lines.joinToString("\n")
    }
    if (cpu.isEmpty()) cpu += "CPU and scheduling evidence unavailable."
    val memory = mutableListOf<String>()
    var hasMemorySamples = false
    findings.filter { it["category"] in setOf("process_memory", "system_memory") && findingSupported(it) }.forEach { finding ->
        (finding["title"] as? String)?.let { memory += it }
        if (finding["id"] == "system_reclaim_counters" && finding["interpretation_level"] == "confirmed_observation" && qualityAllows("system_memory"))
            memory += "Confirmed observation: direct-scan and allocation-stall counters increased between recorded samples; timing within that interval is unknown."
        arr(finding["measurements"]).map { obj(it) }.forEach { m ->
            val formatted = formatMemoryMeasurement(m["value"], m["name"], m["unit"])
            if (formatted != null) {
                memory += "${m["name"]}: $formatted"
                if (m["ts_ns"] != null) hasMemorySamples = true
            }
        }
    }
    for (category in listOf("system_memory","process_memory")) {
        if (!qualityAllows(category)) continue
        val samples = arr(retained[category]).map(::obj).filter { r ->
            if (category == "system_memory") r["name"] in setOf("MemAvailable","SwapFree")
            else r["name"] in setOf("mem.rss","mem.rss.anon","mem.swap") && r["related_id"].toString().toLongOrNull() in targetIds
        }
        for (sample in samples.take(24)) {
            val value = formatMemoryMeasurement(sample["value"],sample["name"],sample["unit"]) ?: continue
            val scope = if (category == "system_memory") "System" else "UPID ${sample["related_id"]}"
            val ts = sample["ts_ns"] ?: continue
            memory += "$scope · ${sample["name"]} at $ts ns: $value (sample ${sample["n2"]} of ${sample["n1"]})"
            hasMemorySamples = true
        }
        if (samples.size > 24) memory += "Additional $category endpoints in Technical Details."
    }
    if (memory.isEmpty()) memory += "Memory observations unavailable."
    if (hasMemorySamples) memory += "Insufficient evidence: first and last samples do not establish peaks or whether memory activity caused a gap. Sample timestamps and coverage are in Technical Details."
    val technical = render(mapOf("report" to root, "evidence" to evidence, "windows" to windows))
    (root["retained_families_v1"] as? Map<*,*>)?.forEach { (key, result) ->
        val section = if (key.toString().startsWith("presentation")) graphics else cpu
        section.add("$key: " + (result as? String ?: "Partial retained evidence. Exact projection in technical details and export."))
    }
    (root["blocking_inventory"] as? Map<*, *>)?.let { inventory ->
        val reason = inventory["reason"]
        cpu.add(if (reason != null) "Blocking inventory inconclusive: $reason" else
            "Target blocking metadata observed in the retained trace. Per-process and per-thread rows are available in the exported report.")
    }
    return ScreenReport(status, listOf(Section("Overview", overview.joinToString("\n"), true), Section("Graphics & Frame Pacing", graphics.joinToString("\n\n"), true), Section("CPU & Scheduling", cpu.joinToString("\n\n")), Section("Memory", memory.joinToString("\n")), Section("Technical Details", technical)))
}

private fun render(value: Any?): String = when (value) {
    null -> "Unknown / not available"
    is Map<*, *> -> if (value.isEmpty()) "None recorded" else value.entries.joinToString("\n") { (key, v) -> "$key: ${render(v)}" }
    is List<*> -> if (value.isEmpty()) "None recorded" else value.joinToString("\n") { "• ${render(it)}" }
    else -> value.toString()
}
