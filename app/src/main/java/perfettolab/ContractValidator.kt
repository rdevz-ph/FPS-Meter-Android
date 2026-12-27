package perfettolab

import java.math.BigInteger

/** Phase 03E's deliberately limited checked-in schema keyword subset, not general JSON Schema. */
internal object ContractValidator {
    private val allowed=setOf("\$schema","\$id","\$defs","\$ref","title","type","properties","additionalProperties","required","items","maxItems","minimum","maximum","enum","const")
    fun validate(value: Any?, bytes: ByteArray) {
        val schema=Json.parse(bytes).obj()
        fun check(node: Any?, spec: Map<String,Any?>, path: String) {
            require(spec.keys.all { it in allowed }) { "Unsupported schema keyword at $path" }
            val reference=spec["\$ref"]
            if (reference!=null) {
                val ref=reference.str(); require(ref.startsWith("#/$"+"defs/") && '/' !in ref.substring(8)) { "Unsupported schema reference" }
                check(node,schema.getValue("\$defs").obj().getValue(ref.substring(8)).obj(),path); return
            }
            val types=spec["type"]?.let { if(it is String) listOf(it) else it.arr().map { t -> t.str() } }
            fun matches(t: String): Boolean = when(t) { "object" -> node is Map<*,*>; "array" -> node is List<*>; "string" -> node is String; "integer" -> node is BigInteger; "boolean" -> node is Boolean; "null" -> node==null; else -> throw IllegalArgumentException("Unsupported schema type") }
            require(types==null || types.any { matches(it) }) { "Invalid type at $path" }
            if(spec.containsKey("const")) require(node==spec["const"]) { "Invalid constant at $path" }
            if(spec.containsKey("enum")) require(spec.getValue("enum").arr().any { node==it }) { "Invalid enum at $path" }
            if(node is BigInteger) { val min=spec["minimum"] as BigInteger?; val max=spec["maximum"] as BigInteger?; require((min==null || node>=min) && (max==null || node<=max)) { "Number out of range at $path" } }
            if(node is List<*>) {
                val max=spec["maxItems"] as BigInteger?; require(max==null || BigInteger.valueOf(node.size.toLong())<=max) { "Array too long at $path" }
                val child=spec["items"]; if(child!=null) node.forEachIndexed { i,v -> check(v,child.obj(),"$path/$i") }
            }
            if(node is Map<*,*>) {
                val obj=node.obj(); val required=spec["required"]?.arr()?.map { it.str() } ?: emptyList(); require(obj.keys.containsAll(required)) { "Missing property at $path" }
                val props=spec["properties"]?.obj() ?: emptyMap()
                for ((k,v) in obj) { val child=props[k] ?: spec["additionalProperties"] ?: true; require(child!=false) { "Unexpected property at $path" }; if(child is Map<*,*>) check(v,child.obj(),"$path/"+k.replace("~","~0").replace("/","~1")) }
            }
        }
        check(value,schema,"")
    }
}
