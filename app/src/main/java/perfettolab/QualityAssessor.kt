package perfettolab

import java.math.BigInteger
import java.math.BigDecimal

/** Phase 03B v2 policy port. No Android, processor, filesystem or Python invocation. */
object QualityAssessor {
    private val loss = setOf("long_trace_mode_bytes_overwritten","traced_buf_bytes_overwritten","traced_buf_chunks_overwritten","traced_buf_chunks_discarded","traced_buf_sequence_packet_loss","traced_buf_trace_writer_packet_loss","ftrace_setup_errors","traced_flushes_failed","traced_final_flush_failed")
    private val interesting = setOf("sorter_push_event_out_of_order","traced_chunks_discarded","graphics_frame_event_parser_errors","compact_sched_switch_skipped","compact_sched_waking_skipped")
    private val expected = setOf("traced_buf_bytes_overwritten","traced_buf_chunks_overwritten","traced_buf_chunks_discarded","traced_buf_sequence_packet_loss","traced_buf_trace_writer_packet_loss","ftrace_setup_errors","traced_flushes_requested","traced_flushes_succeeded")
    private val interpretations = mapOf("sorter_push_event_out_of_order" to "An out-of-order event was recorded; affected metrics are unknown.","traced_chunks_discarded" to "Service-level discards differ from buffer-specific discard counters; session impact is unknown.","graphics_frame_event_parser_errors" to "Informational analysis counter; v59.1 source handling can count present-fence events, not proof of lost frames.")
    private fun BigInteger?.positive() = this != null && signum()>0
    private fun BigInteger?.negative() = this != null && signum()<0
    fun assessBytes(bytes: ByteArray): QualityReport {
        val hash=Json.sha256(bytes); var pkg: String?=null
        return try { val tree=Json.parse(bytes); pkg=(tree as? Map<*,*>)?.get("application_package") as? String; assess(EvidenceDecoder.decode(tree),hash) }
        catch(e: IllegalArgumentException) { failed(pkg,hash,e.message ?: "Invalid extraction") }
        catch(e: java.nio.charset.CharacterCodingException) { failed(pkg,hash,"Invalid UTF-8") }
    }
    private fun failed(pkg: String?, hash: String?, error: String) = QualityReport(pkg,hash,Classification.unusable,"failed",error,emptyMap(),emptyList(),listOf("Extraction failed validation; missing or malformed extraction is not evidence of unsupported hardware."))
    fun assess(d: Extraction, sourceSha256: String?=null): QualityReport {
        // Typed callers must also pass the same validated boundary as byte callers.
        require(d.schemaVersion=="phase03a-1" && d.timestampUnit=="ns" && d.counterValueEncoding=="decimal_string")
        val r=d.records; val pkg=d.applicationPackage
        val warnings=mutableListOf<IntegrityWarning>(); val known=linkedMapOf<String,MutableList<Pair<Int,BigInteger?>>>(); val statKeys=linkedMapOf<Pair<String,BigInteger?>,MutableList<BigInteger?>>()
        r.getValue("integrity").forEachIndexed { i,z ->
            val name=z.name ?: return failed(pkg,sourceSha256,"Integrity name missing")
            val v=z.n1; val detail=z.detail ?: ""
            known.getOrPut(name) { mutableListOf() }.add(i to v); statKeys.getOrPut(name to z.entityId) { mutableListOf() }.add(v)
            if(v==null || v.signum()!=0) if(name in loss || name in interesting || detail.startsWith("error:") || detail.startsWith("data_loss:")) {
                var kind=if(v.positive() && (name in loss || detail.startsWith("data_loss:"))) WarningKind.confirmed_loss else WarningKind.warning
                if(name=="ftrace_setup_errors") kind=if(v.positive()) WarningKind.setup_error else WarningKind.warning
                if(name in setOf("traced_flushes_failed","traced_final_flush_failed")) kind=WarningKind.warning
                warnings.add(IntegrityWarning(name,v,detail.ifEmpty { null },kind,interpretations[name] ?: "Reported integrity statistic; individual metric impact is unknown.",mapOf("value" to v),listOf("/records/integrity/$i")))
            }
        }
        val req=known["traced_flushes_requested"].orEmpty(); val succ=known["traced_flushes_succeeded"].orEmpty()
        if(req.size==1 && succ.size==1 && req[0].second!=null && succ[0].second!=null && req[0].second!=succ[0].second) warnings.add(IntegrityWarning("flush_count_discrepancy",null,null,WarningKind.warning,"Requested and successful flush counts differ; subtraction alone does not prove a failed flush.",linkedMapOf("requested" to req[0].second,"succeeded" to succ[0].second),listOf("/records/integrity/${req[0].first}","/records/integrity/${succ[0].first}")))
        val conflicts=statKeys.values.any { it.distinct().size>1 } || loss.any { name -> known[name].orEmpty().any { it.second.negative() } }
        val missing=(expected-known.keys).sorted(); val global=mutableListOf<Reason>()
        fun issue(code: String,message: String,vararg refs: String)=Reason(code,message,refs.toList())
        if(conflicts) global.add(issue("integrity_conflict","Integrity counters conflict or contain impossible negative values.","/records/integrity"))
        if(warnings.isNotEmpty()) global.add(issue("integrity_warnings","Global integrity warnings exist; their effects on individual metrics are not established.","/records/integrity"))
        if(missing.isNotEmpty()) global.add(issue("integrity_stats_missing","Expected integrity statistics are missing; missing is not zero.","/records/integrity"))
        if(d.truncated.getValue("integrity")) global.add(issue("integrity_truncated","The integrity record set is truncated.","/truncated/integrity"))
        val cats=linkedMapOf<String,QualityCategory>()
        fun category(name: String, section: String) {
            val rows=r.getValue(section); val reasons=mutableListOf<Reason>()
            if(rows.isEmpty()) reasons.add(issue("data_not_observed","No matching evidence for: $section. Missing or unsupported cannot be distinguished.","/records/$section"))
            if(d.truncated.getValue(section)) reasons.add(issue("section_truncated","$section is truncated; coverage is incomplete.","/truncated/$section"))
            if(rows.any { it.textTruncated==1 }) reasons.add(issue("text_truncated","$section contains truncated text; identity or labels may be incomplete.","/records/$section"))
            if(name=="integrity") reasons.addAll(global)
            val notAssessed=EvidenceDecoder.mapping.any { (metric,s) -> s==section && d.availability.getValue(metric).state==Availability.not_assessed }
            cats[name]=QualityCategory(if(rows.isEmpty()) Classification.unusable else if(reasons.isNotEmpty()) Classification.usable_with_limitations else Classification.usable,if(rows.isNotEmpty()) Availability.observed else if(notAssessed) Availability.not_assessed else Availability.not_observed,reasons,listOf("/records/$section"),if(name=="integrity") warnings.indices.toList() else emptyList())
        }
        fun add(cat: String,level: Classification?,code: String,message: String,vararg refs: String) {
            val c=cats.getValue(cat); cats[cat]=c.copy(classification=if(level==null) c.classification else maxOf(c.classification,level),reasons=c.reasons+issue(code,message,*refs))
        }
        val bad=Classification.unusable; val limited=Classification.usable_with_limitations
        category("trace_duration","trace"); val traces=r.getValue("trace")
        if(traces.size!=1 || traces[0].tsNs==null || traces[0].endNs==null || !traces[0].n1.positive() || traces[0].endNs!!-traces[0].tsNs!!!=traces[0].n1) add("trace_duration",bad,"invalid_trace_bounds","Trace bounds are missing, nonpositive or inconsistent.","/records/trace")
        category("integrity","integrity")
        if(conflicts) cats["integrity"]=cats.getValue("integrity").copy(classification=bad)
        if(missing.isNotEmpty()) add("integrity",null,"missing_integrity_names",missing.joinToString(", "),"/records/integrity")
        category("target_process","process"); val apps=r.getValue("process"); val upids=apps.mapNotNull { it.entityId }.toSet()
        if(apps.isNotEmpty() && (upids.isEmpty() || apps.any { p -> p.entityId==null || !p.relatedId.positive() || listOf(p.name,p.detail).none { it!=null && (it==pkg || it.startsWith("$pkg:")) } })) add("target_process",bad,"conflicting_process_identity","Selected process identity does not match requested package or has invalid IDs.","/records/process")
        if(apps.any { it.tsNs==null || it.endNs==null }) add("target_process",limited,"lifetime_unknown","Process lifetime bounds are missing; coverage cannot be established.","/records/process")
        if(apps.any { it.tsNs!=null && it.endNs!=null && it.endNs<it.tsNs }) add("target_process",bad,"invalid_process_lifetime","Process end precedes start.","/records/process")
        category("threads","thread")
        if(r.getValue("thread").any { it.relatedId !in upids }) add("threads",bad,"thread_process_conflict","Thread associations conflict with target process evidence.","/records/thread","/records/process")
        category("scheduling","cpu"); val cpu=r.getValue("cpu")
        if(cpu.any { it.entityId !in upids || !it.n1.positive() || it.n2==null || it.n2.negative() }) add("scheduling",bad,"invalid_cpu_evidence","CPU record has inconsistent target association or missing/invalid measurements.","/records/cpu")
        if(cpu.any { it.n3==null }) add("scheduling",limited,"incomplete_count_unknown","Incomplete scheduling row count is unavailable.","/records/cpu")
        if(cpu.any { it.n3.positive() }) add("scheduling",limited,"incomplete_scheduling","Some scheduling durations are incomplete and excluded.","/records/cpu")
        if(r.getValue("runnable").isEmpty()) add("scheduling",limited,"runnable_not_observed","Runnable scheduling evidence is not observed.","/records/runnable")
        category("system_memory","system_memory"); category("process_memory","process_memory")
        for(cat in listOf("system_memory","process_memory")) {
            val system=cat=="system_memory"; val names=if(system) setOf("MemAvailable","SwapFree") else setOf("mem.rss","mem.rss.anon","mem.swap")
            val rows=r.getValue(cat); val seen=rows.filter { it.value!=null }.map { it.name }.toSet(); val hasRam=if(system) "MemAvailable" in seen else seen.any { it in setOf("mem.rss","mem.rss.anon") }
            if(rows.isNotEmpty() && !hasRam) add(cat,bad,"ram_counter_not_observed","Required RAM counter not observed; absence is not zero.","/records/$cat")
            if(rows.isNotEmpty() && (if(system) "SwapFree" else "mem.swap") !in seen) add(cat,limited,"swap_not_observed","Swap counter not observed.","/records/$cat")
            if(rows.any { it.name in names && it.unit==null }) add(cat,limited,"unit_unknown","Some relevant counter units are unknown.","/records/$cat")
            val relevant=rows.filter { it.name in names }
            var malformed=relevant.any { z -> val v=decimal(z.value); v==null || v.signum()<0 || z.tsNs==null || !z.n1.positive() }
            for(group in relevant.groupBy { it.entityId }.values) {
                val first=group.firstOrNull { it.n2==BigInteger.ONE }; val last=group.firstOrNull { it.n3==BigInteger.ONE }
                if(first?.tsNs!=null && last?.tsNs!=null && first.tsNs>last.tsNs) malformed=true
            }
            if(malformed) add(cat,bad,"memory_measurement_conflict","Required counter sample has missing, invalid, negative or inconsistent measurements.","/records/$cat")
            if(!system && rows.any { it.relatedId !in upids }) add(cat,bad,"memory_process_conflict","Memory track associations do not match selected process.","/records/process_memory")
        }
        category("presentation","presentation"); val presentation=r.getValue("presentation")
        if(presentation.any { it.name==null || "[$pkg/" !in it.name }) add("presentation",bad,"presentation_target_conflict","Presentation layer does not match selected package heuristic.","/records/presentation")
        if(presentation.any { it.tsNs==null || it.endNs==null || it.n2==null || it.n2.negative() || it.endNs-it.tsNs!=it.n2 }) add("presentation",bad,"interval_conflict","Presentation interval timestamps and duration conflict.","/records/presentation")
        category("other_process_cpu","background_cpu")
        if(r.getValue("background_cpu").any { it.relatedId==BigInteger.ZERO || it.entityId in upids }) add("other_process_cpu",bad,"other_cpu_identity_conflict","Idle PID 0 or selected-app process included.","/records/background_cpu")
        cats["gpu_load"]=QualityCategory(bad,Availability.not_assessed,listOf(issue("not_assessed","GPU load was not assessed; hardware support is unknown.")),listOf("/availability/gpu_load"),emptyList())
        val overall=if(cats.getValue("trace_duration").classification==bad || cats.getValue("target_process").classification==bad) bad else if(global.isNotEmpty() || cats.any { (k,c) -> k!="gpu_load" && c.classification!=Classification.usable }) limited else Classification.usable
        return QualityReport(pkg,sourceSha256,overall,"valid",null,cats,warnings,listOf("Assessment is rule-based evidence quality, not a performance diagnosis or causal finding.","Loss and warning impact on individual metrics is unknown unless separately established.","This extraction does not establish full foreground gameplay coverage, hardware support, or UI parity.","SurfaceFlinger presentation intervals are not game-engine execution durations."))
    }
    private fun decimal(text: String?): BigDecimal? = try { text?.trim()?.replace("_", "")?.let { BigDecimal(it) } } catch(e: NumberFormatException) { null }
}
