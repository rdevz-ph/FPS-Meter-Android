package perfettolab

import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode

data class FindingsConfig(val presentationIntervalNs: BigInteger = BigInteger("100000000"), val otherCpuFraction: String = "0.25", val maxOtherProcessFindings: Int = 3) {
    fun fraction(): BigDecimal {
        require(presentationIntervalNs.signum() > 0 && maxOtherProcessFindings in 1..10)
        val value = try { BigDecimal(otherCpuFraction.trim().replace("_", "")) } catch (e: NumberFormatException) { throw IllegalArgumentException("Invalid CPU fraction", e) }
        require(value.signum() > 0) { "CPU fraction must be finite and positive" }
        return value
    }
    fun json() = mapOf("presentation_interval_ns" to presentationIntervalNs, "other_cpu_fraction_of_elapsed" to otherCpuFraction, "max_other_process_findings" to maxOtherProcessFindings)
    companion object {
        fun decode(value: Any?): FindingsConfig {
            val d = value.obj()
            require(d.keys == setOf("presentation_interval_ns", "other_cpu_fraction_of_elapsed", "max_other_process_findings"))
            val interval = d["presentation_interval_ns"] as? BigInteger ?: throw IllegalArgumentException("Invalid interval")
            val limit = d["max_other_process_findings"] as? BigInteger ?: throw IllegalArgumentException("Invalid limit")
            require(limit >= BigInteger.ONE && limit <= BigInteger.TEN)
            return FindingsConfig(interval, d["other_cpu_fraction_of_elapsed"].str(), limit.toInt()).also { it.fraction() }
        }
    }
}

/** Offline Phase 03C port. Evidence inputs and quality must correspond exactly. */
object Findings {
    private val minimumPairedSamples = BigInteger.valueOf(2L)
    private data class Pairing(val firstIndex: Int, val first: EvidenceRecord, val lastIndex: Int, val last: EvidenceRecord, val firstValue: BigDecimal, val lastValue: BigDecimal)
    private fun paired(rows: List<EvidenceRecord>, name: String): Pairing? {
        val candidates = rows.withIndex().filter { it.value.name == name }
        val tracks = candidates.map { it.value.entityId }.toSet()
        if (tracks.size != 1 || null in tracks) return null
        val first = candidates.filter { it.value.n2 == BigInteger.ONE }; val last = candidates.filter { it.value.n3 == BigInteger.ONE }
        if (first.size != 1 || last.size != 1) return null
        val (i,a) = first[0]; val (j,b) = last[0]
        if (i == j || a.n1 == null || b.n1 != a.n1 || a.n1 < minimumPairedSamples || a.tsNs == null || b.tsNs == null || a.tsNs >= b.tsNs || a.unit != b.unit || a.relatedId != b.relatedId) return null
        val av = try { BigDecimal(a.value!!.trim().replace("_", "")) } catch (_: Exception) { return null }
        val bv = try { BigDecimal(b.value!!.trim().replace("_", "")) } catch (_: Exception) { return null }
        if (av.signum() < 0 || bv.signum() < 0) return null
        return Pairing(i,a,j,b,av,bv)
    }
    fun createBytes(extractionBytes: ByteArray, qualityBytes: ByteArray, config: FindingsConfig = FindingsConfig()): Map<String, Any?> {
        val hash = Json.sha256(extractionBytes)
        return create(EvidenceDecoder.decode(extractionBytes), Json.parse(qualityBytes), hash, Json.sha256(qualityBytes), config)
    }
    fun create(extraction: Extraction, quality: Any?, extractionSha256: String, qualitySha256: String, config: FindingsConfig = FindingsConfig()): Map<String, Any?> {
        val fraction = config.fraction()
        val q = quality.obj()
        require(q["schema_version"] == "phase03b-2" && q["source_sha256"] == extractionSha256) { "Quality report version or extraction hash mismatch" }
        val expected = QualityAssessor.assess(extraction, extractionSha256)
        require(expected.extractionStatus == "valid" && Json.canonical(expected.json()).contentEquals(Json.canonical(quality))) { "Quality report does not match current validator and extraction" }
        val rec = extraction.records; val cats = expected.categories
        val findings = mutableListOf<Map<String, Any?>>() ; val limits = mutableListOf<Map<String, String>>()
        val bounds = rec.getValue("trace").singleOrNull()
        fun inTrace(start: BigInteger?, end: BigInteger?) = bounds?.tsNs != null && bounds.endNs != null && start != null && end != null && bounds.tsNs <= start && start <= end && end <= bounds.endNs
        fun usable(name: String): Boolean { val c = cats.getValue(name); return expected.overall != Classification.unusable && c.availability == Availability.observed && c.classification != Classification.unusable }
        fun evidence(source: String, pointer: String) = mapOf("source" to source, "pointer" to pointer)
        fun refs(section: String, indexes: List<Int>, category: String) = indexes.map { evidence("extraction", "/records/$section/$it") } + evidence("quality", "/categories/$category")
        fun measurement(name: String, value: Any?, unit: String?, ts: BigInteger? = null, end: BigInteger? = null): Map<String, Any?> = mapOf("name" to name, "value" to value, "unit" to unit, "ts_ns" to ts, "end_ns" to end)
        fun reason(category: String, message: String) { limits.add(mapOf("category" to category, "message" to message)) }
        fun add(id: String, category: String, title: String, explanation: String, severity: String, refs: List<Map<String,String>>, values: List<Map<String,Any?>>, limitations: List<String>, action: String) {
            findings.add(mapOf("id" to id, "category" to category, "title" to title, "technical_explanation" to explanation, "severity" to severity, "evidence_refs" to refs, "measurements" to values, "interpretation_level" to "confirmed_observation", "limitations" to limitations, "suggested_next_action" to action))
        }
        if (expected.integrityWarnings.isNotEmpty()) add("recording_integrity", "recording_quality", "Recording has integrity warnings", "The quality report records trace integrity or parser warnings; their effect on individual metrics is unknown.", "warning", listOf(evidence("quality", "/integrity_warnings")), emptyList(), listOf("Warnings differ in meaning; parser counters are not automatically lost frames.", "No warning is assigned as the cause of another finding."), "Review the integrity warnings alongside the affected evidence.")
        if (usable("scheduling")) {
            rec.getValue("cpu").forEachIndexed { i,z ->
                if (z.n2 != null && z.n2.signum() >= 0) {
                    val r = refs("cpu", listOf(i), "scheduling").toMutableList(); val v = mutableListOf(measurement("summed_thread_cpu",z.n2,"ns"), measurement("sched_rows",z.n1,"count"))
                    val runnable = rec.getValue("runnable").withIndex().filter { it.value.entityId == z.entityId && (it.value.n2?.signum() ?: -1) >= 0 }
                    if (runnable.size == 1) { val (j,row) = runnable[0]; r.add(evidence("extraction", "/records/runnable/$j")); v.add(measurement("summed_thread_runnable",row.n2,"ns")) }
                    add("cpu_execution_$i", "cpu", "App CPU activity recorded", "The selected process accumulated the reported CPU execution time across its threads during the trace.", "info", r, v, listOf("Combined CPU across threads can exceed elapsed time.", "Incomplete scheduling rows are excluded.", "Aggregate data cannot identify a cause of an individual presentation delay."), "Inspect time-aligned thread scheduling before attributing a delay.")
                }
            }
        } else reason("cpu", "CPU scheduling is unavailable or unusable; no CPU finding generated.")
        if (usable("system_memory")) {
            val names = listOf("MemAvailable", "SwapFree", "pgscan_direct", "allocstall_normal")
            val pairs = names.associateWith { paired(rec.getValue("system_memory"), it) }
            if (pairs.values.all { it != null }) {
                val p = names.map { pairs.getValue(it)!! }; val endpoints = p.map { it.first.tsNs to it.last.tsNs }.toSet()
                if (endpoints.size == 1 && endpoints.all { inTrace(it.first,it.second) }) {
                    if (p[2].lastValue > p[2].firstValue && p[3].lastValue > p[3].firstValue) {
                        val indexes = p.flatMap { listOf(it.firstIndex,it.lastIndex) }
                        val values = names.flatMapIndexed { i,name -> listOf(measurement(name+"_first",p[i].first.value,p[i].first.unit,p[i].first.tsNs),measurement(name+"_last",p[i].last.value,p[i].last.unit,p[i].last.tsNs)) }
                        add("system_reclaim_counters", "system_memory", "Memory-reclaim activity was recorded", "Direct-scan and allocation-stall counters both increased between the same system snapshots; available RAM and free swap are included for context.", "info", refs("system_memory",indexes,"system_memory"), values, listOf("Only first and last samples are available; activity timing inside the interval is unknown.", "Counter units may be unspecified; no physical transfer volume is inferred.", "These indicators alone do not establish harmful pressure or a cause of a stall."), "Inspect time-aligned reclaim, memory and scheduling evidence if investigating a delay.")
                    }
                } else reason("system_memory", "Required system counters are not aligned within trace bounds at both endpoints; no combined memory-pressure observation generated.")
            } else reason("system_memory", "First and last samples for available memory, swap, direct scan and allocation stalls are not all available; no combined memory-pressure observation generated.")
        } else reason("system_memory", "System memory evidence is unavailable or unusable; no system-memory finding generated.")
        if (usable("process_memory")) {
            val names = listOf("mem.rss","mem.swap"); val p = names.map { paired(rec.getValue("process_memory"),it) }
            val a=p[0]; val b=p[1]
            if (a != null && b != null && a.first.relatedId == b.first.relatedId && a.first.tsNs == b.first.tsNs && a.last.tsNs == b.last.tsNs && inTrace(a.first.tsNs,a.last.tsNs)) {
                val pairs=listOf(a,b); val indexes=pairs.flatMap { listOf(it.firstIndex,it.lastIndex) }
                val values=names.flatMapIndexed { i,name -> listOf(measurement(name+"_first",pairs[i].first.value,pairs[i].first.unit,pairs[i].first.tsNs),measurement(name+"_last",pairs[i].last.value,pairs[i].last.unit,pairs[i].last.tsNs)) }
                add("process_ram_swap", "process_memory", "App RAM and swap counters were recorded", "The selected process has paired first and last RAM and swap counter values at the same sample times.", "info", refs("process_memory",indexes,"process_memory"), values, listOf("A null unit is unknown and must not be displayed as bytes.", "First and last values do not describe peaks or physical data movement.", "Counter changes do not establish the cause of a frame delay."), "Inspect the counter time series and trace context before drawing conclusions.")
            } else reason("process_memory", "A unique aligned first/last pair for app RAM and swap is unavailable or ambiguous.")
        } else reason("process_memory", "Process-memory evidence is unavailable or unusable; no process-memory finding generated.")
        if (usable("presentation")) {
            val rows=rec.getValue("presentation")
            val valid=rows.withIndex().filter { (it.value.n2?.let { n -> n >= config.presentationIntervalNs } ?: false) && inTrace(it.value.tsNs,it.value.endNs) }
            if (rows.any { !inTrace(it.tsNs,it.endNs) }) reason("presentation", "Some presentation intervals fall outside trace bounds and are not used.")
            val chosen=valid.maxByOrNull { it.value.n2!! }
            if (chosen != null) { val (i,z)=chosen
                add("long_presentation_interval", "presentation", "A long presentation interval was observed", "Two SurfaceFlinger presentation events were separated by at least the configured screening interval.", "warning", refs("presentation",listOf(i),"presentation"), listOf(measurement("presentation_interval",z.n2,"ns",z.tsNs,z.endNs),measurement("screening_threshold",config.presentationIntervalNs,"ns")), listOf("Presentation intervals are not game-engine frame execution times.", "The saved set is bounded and cannot establish the full distribution or foreground coverage.", "No cause is established."), "Inspect the matching time window with aligned CPU, memory and graphics data.")
            }
        } else reason("presentation", "Presentation evidence is unavailable or unusable; no presentation finding generated.")
        if (usable("other_process_cpu") && usable("trace_duration")) {
            val duration=rec.getValue("trace")[0].n1!!
            val threshold=BigDecimal(duration).multiply(fraction, MathContext(28, RoundingMode.HALF_EVEN))
            rec.getValue("background_cpu").withIndex().filter { it.value.n2 != null && BigDecimal(it.value.n2) >= threshold }.take(config.maxOtherProcessFindings).forEach { (i,z) ->
                add("other_cpu_$i", "other_process_cpu", "Other process CPU activity was recorded", "This process accumulated CPU execution time above the configured fraction of trace duration, summed across threads.", "info", refs("background_cpu",listOf(i),"other_process_cpu")+evidence("extraction","/records/trace/0"), listOf(measurement("process_name",z.name,null),measurement("process_upid",z.entityId,"trace_local_upid"),measurement("process_pid",z.relatedId,"pid"),measurement("summed_thread_cpu",z.n2,"ns"),measurement("trace_duration",duration,"ns"),measurement("screening_fraction",config.otherCpuFraction,"cpu_time / elapsed_time")), listOf("The list includes Android services and is truncated.", "CPU time can exceed elapsed time across threads.", "Incomplete scheduling durations are excluded.", "High activity alone does not prove harmful interference."), "Classify the process and inspect time-aligned activity before investigating contention.")
            }
        } else reason("other_process_cpu", "Other-process CPU or trace-duration evidence is unavailable or unusable.")
        reason("gpu_load", "GPU utilization was not assessed by Phase 03A; it is not zero and no GPU finding is generated.")
        reason("correlation", "Per-stall time-aligned CPU, memory, graphics and process windows are unavailable; causal attribution is not attempted.")
        return mapOf("schema_version" to "phase03c-1", "application_package" to extraction.applicationPackage, "extraction_sha256" to extractionSha256, "quality_sha256" to qualitySha256, "quality_overall" to expected.overall.name, "thresholds" to config.json(), "findings" to findings, "limitations" to limits, "global_limitations" to listOf("Offline preliminary observations only; user experience, cause and full trace quality are not established.", "Global integrity warnings remain in the quality report; metric-specific impact is unknown unless independently evidenced."))
    }
}
