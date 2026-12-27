package perfettolab

import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode

data class StutterConfig(val maxTargetThreads: Int = 3, val maxRunnablePerState: Int = 3, val maxOtherProcesses: Int = 3, val otherCpuFraction: String = "0.25") {
    fun fraction(): BigDecimal {
        require(maxTargetThreads in 1..10 && maxRunnablePerState in 1..10 && maxOtherProcesses in 1..10)
        val f=try { BigDecimal(otherCpuFraction.trim().replace("_", "")) } catch(e: NumberFormatException) { throw IllegalArgumentException("Invalid CPU fraction",e) }
        require(f.signum()>0); return f
    }
    fun json(): Map<String,Any?> = mapOf("max_target_threads" to maxTargetThreads,"max_runnable_per_state" to maxRunnablePerState,"max_other_processes" to maxOtherProcesses,"other_cpu_fraction_of_window" to otherCpuFraction)
    companion object {
        fun decode(v: Any?): StutterConfig {
            val m=v.obj(); require(m.keys==setOf("max_target_threads","max_runnable_per_state","max_other_processes","other_cpu_fraction_of_window"))
            fun limit(k: String): Int { val n=m.integer(k); require(n in BigInteger.ONE..BigInteger.TEN); return n.toInt() }
            return StutterConfig(limit("max_target_threads"),limit("max_runnable_per_state"),limit("max_other_processes"),m.required("other_cpu_fraction_of_window").str()).also { it.fraction() }
        }
    }
}

object Stutter {
    private val sections=setOf("target_cpu","runnable","other_cpu","system_memory","incomplete_sched","incomplete_runnable")
    private val cumulative=setOf("pgscan_kswapd","pgsteal_kswapd","pgscan_direct","pgsteal_direct","allocstall_normal","pswpin","pswpout","oom_kill")
    private val context=MathContext(28,RoundingMode.HALF_EVEN)
    private fun decimal(s: String?): BigDecimal = try { BigDecimal(requireNotNull(s).trim().replace("_", "")) } catch(e: Exception) { throw IllegalArgumentException("Invalid decimal",e) }
    private fun ref(source: String,path: String)=mapOf("source" to source,"pointer" to path)
    private fun delta(rows: List<WindowRow>, truncated: Boolean): List<Map<String,Any?>> {
        val groups=rows.withIndex().filter { it.value.name in cumulative }.groupBy { it.value.entityId to it.value.name!! }
        return groups.entries.sortedWith(compareBy({it.key.second},{it.key.first?.toString() ?: "None"})).map { (key, group) ->
            val items=group.sortedWith(compareBy({it.value.ts!!},{it.value.relatedId ?: BigInteger.valueOf(-1)}))
            var status="unavailable"; var value: String?=null; var unit: String?=null; var start: BigInteger?=null; var end: BigInteger?=null
            val reason: String? = when {
                truncated -> "section_truncated"
                items.size<2 -> "fewer_than_two_samples"
                items.zipWithNext().any { it.first.value.ts==it.second.value.ts } -> "duplicate_timestamps"
                items.map { it.value.unit }.toSet().size!=1 -> "inconsistent_units"
                else -> {
                    val nums=items.map { decimal(it.value.value) }
                    if (nums.any { it.signum()<0 } || nums.zipWithNext().any { it.second < it.first }) "counter_reset_or_conflict"
                    else { status="observed"; value=nums.last().subtract(nums.first(),context).toString(); unit=items.first().value.unit; start=items.first().value.ts; end=items.last().value.ts; null }
                }
            }
            mapOf("track_id" to key.first,"name" to key.second,"status" to status,"value" to value,"unit" to unit,"start_ts_ns" to start,"end_ts_ns" to end,"sample_indexes" to items.map { it.index },"reason" to reason)
        }
    }
    fun buildBytes(windowBytes: ByteArray, qualityBytes: ByteArray, extractionBytes: ByteArray, config: StutterConfig = StutterConfig()): Map<String,Any?> {
        val hashes=mapOf("windows" to Json.sha256(windowBytes),"quality" to Json.sha256(qualityBytes),"extraction" to Json.sha256(extractionBytes))
        return build(WindowEvidence.decode(windowBytes),Json.parse(qualityBytes),EvidenceDecoder.decode(extractionBytes),hashes,config)
    }
    fun build(windows: WindowEvidence, quality: Any?, extraction: Extraction, hashes: Map<String,String>, config: StutterConfig = StutterConfig()): Map<String,Any?> {
        val fraction=config.fraction()
        require(hashes.keys==setOf("windows","quality","extraction") && hashes.values.all { it.matches(Regex("[0-9a-f]{64}")) })
        val q=quality.obj(); require(q["schema_version"]=="phase03b-2" && q["source_sha256"]==hashes["extraction"])
        val assessed=QualityAssessor.assess(extraction,hashes.getValue("extraction"))
        require(assessed.extractionStatus=="valid" && assessed.overall!=Classification.unusable && Json.canonical(assessed.json()).contentEquals(Json.canonical(quality))) { "Quality and extraction mismatch" }
        fun permitted(category: String): Boolean { val c=assessed.categories.getValue(category); return c.availability==Availability.observed && c.classification!=Classification.unusable }
        require(permitted("presentation")) { "Presentation quality unavailable" }
        val pkg=windows.packageName
        require(pkg==extraction.applicationPackage && q["application_package"]==pkg)
        val bounds=windows.bounds; val prior=extraction.records.getValue("trace").single()
        require(bounds.ts==prior.tsNs && bounds.end==prior.endNs && bounds.n1==prior.n1)
        val params=windows.parameters; val candidates=windows.candidates
        require(windows.qualifyingCount.signum()>=0 && BigInteger.valueOf(candidates.size.toLong())==windows.qualifyingCount.min(params.maxCandidates))
        val upids=extraction.records.getValue("process").map { it.entityId }.toSet()
        require(null !in upids && upids.isNotEmpty() && windows.targetCount==BigInteger.valueOf(upids.size.toLong()))
        val threads=extraction.records.getValue("thread").associateBy { it.entityId }
        require(candidates.map { it.id }==candidates.indices.map { BigInteger.valueOf(it.toLong()+1) })
        fun threadIdentity(row: WindowRow, section: String): Pair<String?,BigInteger?> {
            require(row.relatedId in upids && row.entityId!=null)
            var state: String?=null; var tid: String?=null
            if (section=="runnable") { val detail=requireNotNull(row.detail); val index=detail.lastIndexOf(':'); require(index>=0); state=detail.substring(0,index); tid=detail.substring(index+1); require(state in listOf("R","R+")) }
            else tid=row.detail
            if (tid!=null) require(tid.isNotEmpty() && tid.all { it in '0'..'9' })
            val number=tid?.let { BigInteger(it) }; val old=threads[row.entityId]
            if (old!=null) { require(old.relatedId==row.relatedId && (number==null || old.n1==number)); if (old.name!=null && row.name!=null && old.textTruncated==0 && row.textTruncated==BigInteger.ZERO) require(old.name==row.name) }
            else require(extraction.truncated.getValue("thread"))
            return state to number
        }
        fun overlap(a: WindowRow,b: WindowRow) = a.ts!! < b.end!! && b.ts!! < a.end!!
        val gaps=extraction.records.getValue("presentation").map { Triple(it.tsNs,it.endNs,it.n2) }.toSet()
        val reports = mutableListOf<Map<String,Any?>>()
        for ((index,c) in candidates.withIndex()) {
            val g=c.gap; val w=c.window; val start=requireNotNull(g.ts); val end=requireNotNull(g.end); val startw=requireNotNull(w.ts); val endw=requireNotNull(w.end); val gap=requireNotNull(g.n1)
            require(bounds.ts!!<=start && start<end && end<=bounds.end!! && gap==end-start && gap>=params.minGap)
            require(g.name!=null && "[$pkg/" in g.name && startw==bounds.ts.max(start-params.pre) && endw==bounds.end.min(end+params.post))
            val gapOver=candidates.filter { it !== c && overlap(g,it.gap) }.map { it.id }; val winOver=candidates.filter { it !== c && overlap(w,it.window) }.map { it.id }
            require(c.overlaps==mapOf("gaps" to gapOver,"windows" to winOver))
            require(c.evidence.keys==sections && c.coverage.keys==sections)
            for (name in sections) { val rows=c.evidence.getValue(name); val cov=c.coverage.getValue(name); require(rows.size<=params.cap.toInt() && cov.captureCoverage=="unknown" && cov.availability==if (rows.isEmpty()) "not_observed" else "observed") }
            val duration=endw-startw
            for (section in listOf("target_cpu","runnable")) for (z in c.evidence.getValue(section)) { require(z.n1!=null && z.n1>BigInteger.ZERO && z.n1<=duration && z.n2!=null && z.n2>=BigInteger.ONE && z.unit=="ns"); threadIdentity(z,section) }
            for (z in c.evidence.getValue("other_cpu")) require(z.n1!=null && z.n1>BigInteger.ZERO && z.n2!=null && z.n2>=BigInteger.ONE && z.unit=="ns" && z.relatedId!=BigInteger.ZERO && z.entityId !in upids)
            for (z in c.evidence.getValue("system_memory")) { require(z.ts!=null && z.ts>=startw && z.ts<=endw); decimal(z.value) }
            require(Json.canonical(delta(c.evidence.getValue("system_memory"),c.coverage.getValue("system_memory").truncated)).contentEquals(Json.canonical(c.deltas))) { "Memory deltas conflict with samples" }
            require(c.schedulingDelay["availability"]=="not_assessed")
            fun ranked(section: String) = c.evidence.getValue(section).withIndex().sortedWith(compareByDescending<IndexedValue<WindowRow>> { it.value.n1!! }.thenBy { it.value.entityId ?: BigInteger.valueOf(-1) })
            fun threadValue(section: String, row: IndexedValue<WindowRow>): Map<String,Any?> {
                val z=row.value; val (state,tid)=threadIdentity(z,section)
                return mapOf("utid" to z.entityId,"upid" to z.relatedId,"tid" to tid,"name" to z.name,"duration_ns" to z.n1,"contributing_rows" to z.n2,"state" to state,"source_ref" to ref("windows","/candidates/$index/evidence/$section/${row.index}"))
            }
            val target=ranked("target_cpu"); val run=ranked("runnable")
            val stateRows=listOf("R","R+").associateWith { state -> run.filter { it.value.detail!!.substringBeforeLast(':')==state } }
            val stateOut=stateRows.mapValues { (_,rows) -> if (permitted("scheduling")) rows.take(config.maxRunnablePerState).map { threadValue("runnable",it) } else emptyList() }
            val other=ranked("other_cpu").filter { BigDecimal(it.value.n1!!) >= BigDecimal(duration).multiply(fraction,context) }
            val otherOut=if (permitted("other_process_cpu")) other.take(config.maxOtherProcesses).map { (i,z) -> mapOf("upid" to z.entityId,"pid" to z.relatedId,"name" to z.name,"cpu_ns" to z.n1,"contributing_rows" to z.n2,"source_ref" to ref("windows","/candidates/$index/evidence/other_cpu/$i")) } else emptyList()
            val memory=c.evidence.getValue("system_memory").mapIndexed { i,z -> mapOf("track_id" to z.entityId,"name" to z.name,"ts_ns" to z.ts,"value" to z.value,"unit" to z.unit,"source_ref" to ref("windows","/candidates/$index/evidence/system_memory/$i")) }
            val deltas=c.deltas.mapIndexed { i,z -> z+mapOf("source_ref" to ref("windows","/candidates/$index/counter_deltas/$i")) }
            val state=if (memory.isEmpty()) "not_observed" else if (memory.map { it["ts_ns"] }.toSet().size<2) "sparse" else "sampled"
            val deltaState=if (memory.isEmpty()) "not_observed" else if (deltas.none { it["status"]=="observed" }) "unavailable" else if (deltas.any { it["status"]!="observed" }) "partial" else "observed"
            val notes=mutableListOf("Window overlap is temporal evidence only; it does not prove a contributor or cause.","CPU/runnable totals are clipped aggregates; individual slices were not retained for independent audit.","Runnable state durations are not confirmed wakeup-to-run scheduling delays.","Other-process totals can include Android services and multiple threads; activity does not prove interference.","Presentation intervals are not game-engine frame execution times.")
            if (!permitted("scheduling")) notes.add("Target CPU and runnable interpretation withheld because their source-quality category is unusable or not observed.")
            if (!permitted("other_process_cpu")) notes.add("Other-process interpretation withheld because its source-quality category is unusable or not observed.")
            if (!permitted("system_memory")) notes.add("System-memory interpretation withheld because its source-quality category is unusable or not observed.")
            if (c.evidence.values.flatten().any { it.textTruncated==BigInteger.ONE }) notes.add("Some source labels were truncated; identities may be incomplete.")
            if (c.evidence.getValue("incomplete_sched").isNotEmpty() || c.evidence.getValue("incomplete_runnable").isNotEmpty()) notes.add("Incomplete scheduling rows have unknown ends and are not proof of window overlap.")
            if (memory.isEmpty()) notes.add("No in-window system-memory sample was observed; counter activity is unknown, not zero.") else if (deltaState in listOf("unavailable","partial")) notes.add("Some or all cumulative counter deltas are unavailable; missing deltas do not imply zero activity.")
            if (c.coverage.getValue("target_cpu").truncated) notes.add("Target CPU section is truncated.")
            if (c.coverage.getValue("runnable").truncated) notes.add("Runnable section is truncated.")
            if (c.coverage.getValue("other_cpu").truncated) notes.add("Other-process CPU section is truncated.")
            if (c.coverage.getValue("system_memory").truncated) notes.add("System-memory section is truncated; cumulative deltas are unavailable.")
            if (winOver.isNotEmpty()) notes.add("Investigation windows overlap; shared activity must not be counted as separate episodes.")
            fun cover(name: String)=c.coverage.getValue(name)
            val report = linkedMapOf<String,Any?>()
            report["candidate_id"]=c.id
            report["presentation"]=mapOf("start_ts_ns" to start,"end_ts_ns" to end,"duration_ns" to gap,"unit" to "ns","layer" to g.name,"prior_03a_match" to (if (Triple(start,end,gap) in gaps) "matched" else "not_found_in_bounded_output"),"source_ref" to ref("windows","/candidates/$index/gap"))
            report["investigation_window"]=mapOf("start_ts_ns" to startw,"end_ts_ns" to endw,"duration_ns" to duration,"unit" to "ns","source_ref" to ref("windows","/candidates/$index/window"))
            report["overlaps"]=c.overlaps; report["overlaps_source_ref"]=ref("windows","/candidates/$index/overlaps")
            report["target_cpu"]=mapOf("availability" to cover("target_cpu").availability,"source_truncated" to cover("target_cpu").truncated,"display_truncated" to (target.size>config.maxTargetThreads),"interpretation_state" to (if(permitted("scheduling")) "available" else "withheld_quality"),"threads" to (if(permitted("scheduling")) target.take(config.maxTargetThreads).map { threadValue("target_cpu",it) } else emptyList()))
            report["runnable"]=mapOf("availability" to cover("runnable").availability,"source_truncated" to cover("runnable").truncated,"display_truncated" to stateRows.mapValues { it.value.size>config.maxRunnablePerState },"interpretation_state" to (if(permitted("scheduling")) "available" else "withheld_quality"),"states" to stateOut,"scheduling_delay" to "not_assessed")
            report["other_cpu"]=mapOf("availability" to cover("other_cpu").availability,"source_truncated" to cover("other_cpu").truncated,"display_truncated" to (other.size>config.maxOtherProcesses),"interpretation_state" to (if(permitted("other_process_cpu")) "available" else "withheld_quality"),"screening_fraction" to config.otherCpuFraction,"processes" to otherOut)
            report["memory"]=mapOf("availability" to cover("system_memory").availability,"sample_quality" to state,"source_truncated" to cover("system_memory").truncated,"interpretation_state" to (if(permitted("system_memory")) "available" else "withheld_quality"),"samples" to (if(permitted("system_memory")) memory else emptyList()),"counter_deltas" to (if(permitted("system_memory")) deltas else emptyList()),"delta_availability" to (if(permitted("system_memory")) deltaState else "withheld_quality"))
            report["coverage"]=c.raw["coverage"]; report["coverage_source_ref"]=ref("windows","/candidates/$index/coverage")
            report["incomplete_evidence"]=mapOf("sched_rows" to c.evidence.getValue("incomplete_sched").size,"runnable_rows" to c.evidence.getValue("incomplete_runnable").size,"sched_source_ref" to ref("windows","/candidates/$index/evidence/incomplete_sched"),"runnable_source_ref" to ref("windows","/candidates/$index/evidence/incomplete_runnable"))
            report["observation_level"]="confirmed_recorded_measurement"; report["possible_contributors"]=emptyList<Any>(); report["possible_contributors_status"]="not_assessed"
            report["unconfirmed_causes"]=emptyList<Any>(); report["unconfirmed_causes_status"]="not_assessed"; report["limitations"]=notes
            reports.add(report)
        }
        return mapOf("schema_version" to "phase03d2-1","application_package" to pkg,"input_sha256" to hashes,"quality_overall" to assessed.overall.name,"parameters" to config.json(),"window_parameters" to params.raw,"candidate_limit_reached" to windows.candidateLimitReached,"candidates" to reports,"global_integrity_warnings" to assessed.integrityWarnings.map { it.json() },"global_evidence_refs" to listOf(ref("quality","/integrity_warnings"),ref("windows","/integrity")),"limitations" to listOf("Trace-bound equality and package matching are consistency checks, not proof that separately supplied files have the same trace identity.","Integrity effects are unknown for each window; warnings are global, not repeated as proven local impacts.","CPU and runnable aggregates are not independently verified individual slices; sampling completeness is unknown.","Concurrent events are observations, not causation; no wakeup-to-run delay or root cause is calculated."))
    }
}
