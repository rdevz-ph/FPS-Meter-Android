package perfettolab

import java.math.BigInteger
import java.math.BigDecimal

/** Phase 03A row assembly. Inputs are the CLI-compatible textual fields, not floating point timestamps. */
object ExtractionAssembler {
    val header = listOf("section","entity_id","related_id","name","ts_ns","end_ns","n1","n2","n3","value","unit","detail","text_truncated")
    private val integers=setOf("entity_id","related_id","ts_ns","end_ns","n1","n2","n3","text_truncated")
    private val packageRegex=Regex("[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)+")
    fun render(template: String, packageName: String): String {
        require(packageName.length<=255 && packageRegex.matches(packageName)) { "Invalid package" }
        val token="{{PACKAGE_LITERAL}}"; require(template.indexOf(token)>=0 && template.indexOf(token)==template.lastIndexOf(token))
        return template.replace(token,"'$packageName'")
    }
    fun assemble(packageName: String, rows: Sequence<List<String>>, completed: Boolean): Map<String,Any?> {
        require(completed) { "Query did not complete" }
        require(packageName.length<=255 && packageRegex.matches(packageName)) { "Invalid package" }
        val records=EvidenceDecoder.sections.associateWith { mutableListOf<Map<String,Any?>>() }
        rows.forEach { row ->
            require(row.size==header.size) { "Unexpected row width" }
            val section=row[0]; require(section in records) { "Unexpected record section" }
            val item=linkedMapOf<String,Any?>()
            for(i in 1 until header.size) {
                val key=header[i]; val text=row[i]
                val value: Any? = if(text=="[NULL]") null else if(key in integers) text.toBigIntegerOrNull() ?: throw IllegalArgumentException("Invalid integer: $key") else if(key=="value") { try { BigDecimal(text) } catch(e: NumberFormatException) { throw IllegalArgumentException("Invalid counter value",e) }; text } else text
                item[key]=value
            }
            require(item["text_truncated"] in listOf(BigInteger.ZERO,BigInteger.ONE)) { "Invalid text truncation indicator" }
            val target=records.getValue(section); target.add(item); require(target.size<=201) { "SQL output cap exceeded" }
        }
        val truncated=records.mapValues { it.value.size>200 }
        val bounded=records.mapValues { it.value.take(200) }
        require(bounded.getValue("trace").size==1 && bounded.getValue("trace")[0]["n1"]!=null) { "Trace bounds missing or ambiguous" }
        val refs=bounded.getValue("integrity").mapIndexedNotNull { i,item -> if(item["n1"]==null || item["n1"]!=BigInteger.ZERO) i else null }
        val availability=linkedMapOf<String,Any?>()
        for((metric,section) in EvidenceDecoder.mapping) {
            val observed=bounded.getValue(section).isNotEmpty()
            availability[metric]=mapOf("state" to if(observed) "observed" else "not_observed", "reason" to if(observed) null else "No matching rows; unsupported or absent cannot be distinguished", "integrity_warning_refs" to refs,"integrity_warning_list_truncated" to truncated.getValue("integrity"))
        }
        availability["gpu_load"]=mapOf("state" to "not_assessed","reason" to "No generic GPU load extraction in Phase 03A","integrity_warning_refs" to refs,"integrity_warning_list_truncated" to truncated.getValue("integrity"))
        return mapOf("schema_version" to "phase03a-1","application_package" to packageName,"timestamp_unit" to "ns","counter_value_encoding" to "decimal_string","null_encoding" to "JSON null; CSV [NULL] is reserved","records" to bounded,"truncated" to truncated,"availability" to availability,"limitations" to listOf("Presentation intervals are between SurfaceFlinger presentation events, not engine frame times.","Warnings are conservatively associated with every metric; impact is not established.","Process lifetime NULL is unknown; missing metric data is not zero.","No findings, causal claims, foreground qualification, or GPU support conclusions are generated."))
    }
}
