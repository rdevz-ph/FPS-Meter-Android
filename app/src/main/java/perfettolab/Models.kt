package perfettolab

import java.math.BigInteger

enum class Classification { usable, usable_with_limitations, unusable }
enum class Availability { observed, not_observed, not_assessed }
data class EvidenceRecord(val entityId: BigInteger?, val relatedId: BigInteger?, val name: String?, val tsNs: BigInteger?, val endNs: BigInteger?, val n1: BigInteger?, val n2: BigInteger?, val n3: BigInteger?, val value: String?, val unit: String?, val detail: String?, val textTruncated: Int)
data class MetricAvailability(val state: Availability, val reason: String?, val integrityWarningRefs: List<BigInteger>, val integrityWarningListTruncated: Boolean)
data class Extraction(val applicationPackage: String, val records: Map<String,List<EvidenceRecord>>, val truncated: Map<String,Boolean>, val availability: Map<String,MetricAvailability>, val nullEncoding: String, val limitations: List<String>, val schemaVersion: String="phase03a-1", val timestampUnit: String="ns", val counterValueEncoding: String="decimal_string")
data class Reason(val code: String, val message: String, val evidenceRefs: List<String> = emptyList()) {
    fun json(): Any = mapOf("code" to code,"message" to message,"evidence_refs" to evidenceRefs)
}
data class QualityCategory(val classification: Classification, val availability: Availability, val reasons: List<Reason>, val evidenceRefs: List<String>, val integrityWarningRefs: List<Int>) {
    fun displayStatus(): String = when(availability) { Availability.not_assessed -> "not_measured"; Availability.not_observed -> "not_observed"; else -> classification.name }
    fun json(): Any = mapOf("classification" to classification.name,"availability" to availability.name,"reasons" to reasons.map { it.json() },"evidence_refs" to evidenceRefs,"integrity_warning_refs" to integrityWarningRefs)
}
enum class WarningKind { confirmed_loss, setup_error, warning }
data class IntegrityWarning(val code: String, val value: BigInteger?, val sourceDetail: String?, val kind: WarningKind, val explanation: String, val evidenceValues: Map<String,BigInteger?>, val evidenceRefs: List<String>) {
    val metricImpact: String get() = "unknown"
    fun json(): Any = mapOf("code" to code,"value" to value,"source_detail" to sourceDetail,"kind" to kind.name,"metric_impact" to metricImpact,"explanation" to explanation,"evidence_values" to evidenceValues,"evidence_refs" to evidenceRefs)
}
data class QualityReport(val applicationPackage: String?, val sourceSha256: String?, val overall: Classification, val extractionStatus: String, val extractionError: String?, val categories: Map<String,QualityCategory>, val integrityWarnings: List<IntegrityWarning>, val limitations: List<String>) {
    val schemaVersion: String get() = "phase03b-2"
    fun json(): Any = mapOf("schema_version" to schemaVersion,"application_package" to applicationPackage,"source_sha256" to sourceSha256,"overall" to overall.name,"extraction_status" to extractionStatus,"extraction_error" to extractionError,"categories" to categories.mapValues { it.value.json() },"integrity_warnings" to integrityWarnings.map { it.json() },"limitations" to limitations)
    fun canonicalBytes(): ByteArray = Json.canonical(json())
}

object EvidenceDecoder {
    val sections = listOf("trace","integrity","process","thread","cpu","runnable","system_memory","process_memory","presentation","background_cpu")
    val mapping = linkedMapOf("application" to "process","threads" to "thread","cpu_execution" to "cpu","cpu_runnable" to "runnable","system_memory" to "system_memory","process_memory" to "process_memory","presentation_intervals" to "presentation","background_cpu" to "background_cpu")
    fun decode(raw: ByteArray): Extraction = decode(Json.parse(raw))
    fun decode(value: Any?): Extraction {
        val d=value.obj(); require(d["schema_version"]=="phase03a-1") { "Unsupported extraction schema" }
        val pkg=d.required("application_package").str()
        require(pkg.length<=255 && Regex("[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)+").matches(pkg)) { "Expected an Android package identifier with at least two dot-separated segments" }
        require(d["timestamp_unit"]=="ns" && d["counter_value_encoding"]=="decimal_string") { "Unexpected units or encoding" }
        val rec=d.required("records").obj(); val cut=d.required("truncated").obj(); val av=d.required("availability").obj()
        val records=sections.associateWith { section ->
            require(rec[section] is List<*> && cut[section] is Boolean) { "Missing section or truncation flag: $section" }
            val rows=rec[section].arr(); require(rows.size<=200 && rows.all { it is Map<*,*> }) { "Invalid records: $section" }
            rows.map { item ->
                val r=item.obj()
                for(k in listOf("entity_id","related_id","name","ts_ns","end_ns","n1","n2","n3","value","unit","detail","text_truncated")) require(r.containsKey(k)) { "Missing record field: $section.$k" }
                fun s(k: String): String? { val v=r[k]; require(v==null || v is String) { "Invalid string: $section.$k" }; return v as String? }
                fun n(k: String): BigInteger? { val v=r[k]; require(v==null || v is BigInteger) { "Invalid integer: $section.$k" }; return v as BigInteger? }
                val text=r["text_truncated"]; require(text is BigInteger && text in listOf(BigInteger.ZERO,BigInteger.ONE)) { "Invalid text truncation flag: $section" }
                EvidenceRecord(n("entity_id"),n("related_id"),s("name"),n("ts_ns"),n("end_ns"),n("n1"),n("n2"),n("n3"),s("value"),s("unit"),s("detail"),text.toInt())
            }
        }
        val availability=(mapping.keys+"gpu_load").associateWith { metric ->
            val a=av[metric].obj(); val state=a["state"]
            require(state is String && state in Availability.entries.map { it.name }) { "Missing availability: $metric" }
            if(metric=="gpu_load") require(state=="not_assessed") { "Invalid GPU availability metadata" }
            else require((state=="observed")==records.getValue(mapping.getValue(metric)).isNotEmpty()) { "Conflicting availability and records: $metric" }
            val reason=a.required("reason"); require(reason==null || reason is String)
            val refs=a.required("integrity_warning_refs").arr().map { require(it is BigInteger && it.signum()>=0); it }
            val truncated=a.required("integrity_warning_list_truncated"); require(truncated is Boolean)
            MetricAvailability(Availability.valueOf(state), reason as String?,refs,truncated)
        }
        return Extraction(pkg,records,sections.associateWith { cut[it] as Boolean },availability,d.required("null_encoding").str(),d.required("limitations").arr().map { it.str() })
    }
}
