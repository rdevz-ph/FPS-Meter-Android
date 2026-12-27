package perfettolab

import java.math.BigDecimal
import java.math.BigInteger

/** Phase 03D.1 saved-row contract; defaults match the Python extractor. */
object WindowAssembler {
    val header=listOf("candidate_id")+ExtractionAssembler.header
    private val globals=setOf("trace","candidate_summary","target_summary","integrity")
    private val sections=setOf("candidate","window","target_cpu","runnable","other_cpu","system_memory","incomplete_sched","incomplete_runnable")
    private val cumulative=setOf("pgscan_kswapd","pgsteal_kswapd","pgscan_direct","pgsteal_direct","allocstall_normal","pswpin","pswpout","oom_kill")
    private val integers=setOf("candidate_id","entity_id","related_id","ts_ns","end_ns","n1","n2","n3","text_truncated")
    private fun num(row: Map<String,Any?>,key: String): BigInteger = row[key] as? BigInteger ?: error("Missing integer: $key")
    private val zero=BigInteger.ZERO
    fun render(template: String, packageName: String): String {
        var sql=ExtractionAssembler.render(template,packageName)
        for((key,value) in mapOf("MIN_GAP_NS" to "100000000","PRE_NS" to "250000000","POST_NS" to "250000000","MAX_CANDIDATES" to "5","CAP" to "50")) {
            val token="{{$key}}"; require(sql.indexOf(token)>=0 && sql.indexOf(token)==sql.lastIndexOf(token)); sql=sql.replace(token,value)
        }
        return sql
    }
    fun assemble(packageName: String, rows: Sequence<List<String>>): Map<String,Any?> {
        ExtractionAssembler.render("{{PACKAGE_LITERAL}}",packageName)
        val grouped=linkedMapOf<Pair<Int,String>,MutableList<Map<String,Any?>>>()
        rows.forEach { row ->
            require(row.size==header.size) { "Unexpected window row width" }
            val parsed=linkedMapOf<String,Any?>()
            for(i in header.indices) { val key=header[i]; val text=row[i]
                parsed[key]=if(text=="[NULL]") null else if(key in integers) text.toBigIntegerOrNull() ?: error("Invalid integer: $key") else if(key=="value") { BigDecimal(text); text } else text
            }
            val section=parsed["section"] as? String ?: error("Missing section")
            val cid=num(parsed,"candidate_id").toIntExact()
            require((section in globals && cid==0) || (section in sections && cid in 1..5)) { "Invalid candidate or section" }
            require(num(parsed,"text_truncated") in listOf(zero,BigInteger.ONE))
            val bucket=grouped.getOrPut(cid to section) { mutableListOf() }; bucket.add(parsed); require(bucket.size<=51) { "Window section cap exceeded" }
        }
        fun get(id:Int,section:String): Pair<List<Map<String,Any?>>,Boolean> { val all=grouped[id to section] ?: emptyList(); return all.take(50) to (all.size>50) }
        fun one(id:Int,section:String): Map<String,Any?> { val (rows,cut)=get(id,section); require(rows.size==1 && !cut) { "Missing or ambiguous $section" }; return rows.single() }
        val bounds=one(0,"trace"); val summary=one(0,"candidate_summary"); val target=one(0,"target_summary")
        val start=num(bounds,"ts_ns"); val end=num(bounds,"end_ns"); require(end-start==num(bounds,"n1") && end>start)
        val count=num(summary,"n1"); require(count>=zero && num(target,"n1")>=zero)
        val ids=grouped.keys.map { it.first }.filter { it>0 }.distinct().sorted(); require(ids==(1..ids.size).toList() && ids.size==count.min(BigInteger.valueOf(5)).toInt())
        val candidates=mutableListOf<MutableMap<String,Any?>>()
        for(id in ids) {
            val gap=one(id,"candidate"); val window=one(id,"window"); val gs=num(gap,"ts_ns"); val ge=num(gap,"end_ns")
            require(ge-gs==num(gap,"n1") && ge-gs>=BigInteger.valueOf(100000000) && (gap["name"] as? String)?.contains("[$packageName/")==true)
            require(gs>=start && ge<=end && gs<ge && num(window,"ts_ns")==start.max(gs-BigInteger.valueOf(250000000)) && num(window,"end_ns")==end.min(ge+BigInteger.valueOf(250000000)))
            val evidence=linkedMapOf<String,Any?>(); val coverage=linkedMapOf<String,Any?>()
            for(name in (sections-setOf("candidate","window")).sorted()) {
                val (items,cut)=get(id,name)
                if(name=="system_memory") items.forEach { require(it["value"]!=null && num(it,"ts_ns")>=num(window,"ts_ns") && num(it,"ts_ns")<=num(window,"end_ns")) }
                if(name in setOf("target_cpu","runnable","other_cpu")) items.forEach { require(num(it,"n1")>=zero && num(it,"n2")>zero) }
                evidence[name]=items
                coverage[name]=mapOf("availability" to if(items.isEmpty()) "not_observed" else "observed","truncated" to cut,"capture_coverage" to "unknown","reason" to if(items.isEmpty()) "No matching rows; absence, unsupported data, filtering and capture gaps cannot be distinguished." else "Observed rows do not prove complete capture or coverage.")
            }
            @Suppress("UNCHECKED_CAST") val memory=evidence.getValue("system_memory") as List<Map<String,Any?>>
            val truncated=(coverage.getValue("system_memory") as Map<*,*>)["truncated"] as Boolean
            candidates.add(linkedMapOf("candidate_id" to id,"gap" to gap,"window" to window,"overlaps" to linkedMapOf<String,Any?>("gaps" to mutableListOf<Int>(),"windows" to mutableListOf<Int>()),"evidence" to evidence,"coverage" to coverage,"counter_deltas" to deltas(memory,truncated),"scheduling_delay" to mapOf("availability" to "not_assessed","reason" to "Runnable R/R+ state duration is not a wakeup-to-run scheduling delay.")))
        }
        for(a in candidates) for(b in candidates) if(a!==b) for((key,field) in listOf("gaps" to "gap","windows" to "window")) {
            @Suppress("UNCHECKED_CAST") val x=a[field] as Map<String,Any?>; @Suppress("UNCHECKED_CAST") val y=b[field] as Map<String,Any?>
            if(num(x,"ts_ns")<num(y,"end_ns") && num(y,"ts_ns")<num(x,"end_ns")) { @Suppress("UNCHECKED_CAST") val overlap=(a["overlaps"] as Map<String,Any?>)[key] as MutableList<Int>; overlap.add(b["candidate_id"] as Int) }
        }
        val (integrity,cut)=get(0,"integrity")
        return mapOf("schema_version" to "phase03d1-1","application_package" to packageName,"parameters" to mapOf("min_gap_ns" to 100000000,"pre_ns" to 250000000,"post_ns" to 250000000,"max_candidates" to 5,"cap_per_section" to 50),"timestamp_unit" to "ns","trace_bounds" to bounds,"target_process_count_observed" to target["n1"],"qualifying_candidate_count" to count,"candidate_limit_reached" to (count>BigInteger.valueOf(ids.size.toLong())),"candidates" to candidates,"integrity" to integrity,"integrity_truncated" to cut,"integrity_scope" to "Global selected nonzero statistics only; absence does not prove zero loss or complete coverage.","limitations" to listOf("Presentation intervals are SurfaceFlinger event intervals, not game-engine frame execution times.","Overlapping gaps and windows are identified, not deduplicated; shared evidence must not be added twice.","R and R+ are separate trace-state labels; neither total alone is a wakeup-to-run scheduling delay.","System counters are sparse samples; deltas cover sample timestamps only and are not instantaneous activity.","Global integrity warnings cannot be localized to these windows from this query.","CPU and runnable durations sum clipped intervals; unknown or incomplete rows may affect coverage.","No cause, unsupported-hardware conclusion, or foreground gameplay guarantee is inferred."))
    }
    private fun deltas(rows: List<Map<String,Any?>>, truncated: Boolean): List<Map<String,Any?>> {
        val groups=rows.withIndex().filter { it.value["name"] in cumulative }.groupBy { it.value["entity_id"] to it.value["name"] }
        return groups.entries.sortedWith(compareBy({it.key.second.toString()},{it.key.first.toString()})).map { (key,items) ->
            val sorted=items.sortedWith(compareBy({num(it.value,"ts_ns")},{(it.value["related_id"] as? BigInteger) ?: BigInteger.valueOf(-1)}))
            val entry=linkedMapOf<String,Any?>("track_id" to key.first,"name" to key.second,"status" to "unavailable","value" to null,"unit" to null,"start_ts_ns" to null,"end_ts_ns" to null,"sample_indexes" to sorted.map { it.index })
            val reason=when { truncated -> "section_truncated"; sorted.size<2 -> "fewer_than_two_samples"; sorted.zipWithNext().any { num(it.first.value,"ts_ns")==num(it.second.value,"ts_ns") } -> "duplicate_timestamps"; sorted.map { it.value["unit"] }.distinct().size!=1 -> "inconsistent_units"; else -> null }
            if(reason!=null) entry["reason"]=reason else {
                val values=sorted.map { BigDecimal(it.value["value"] as String) }
                if(values.any { it.signum()<0 } || values.zipWithNext().any { it.second<it.first }) entry["reason"]="counter_reset_or_conflict" else {
                    entry["status"]="observed"; entry["reason"]=null; entry["value"]=(values.last()-values.first()).toPlainString(); entry["unit"]=sorted.first().value["unit"]; entry["start_ts_ns"]=sorted.first().value["ts_ns"]; entry["end_ts_ns"]=sorted.last().value["ts_ns"]
                }
            }; entry
        }
    }
}
