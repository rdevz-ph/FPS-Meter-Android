package org.perfettolab.foundation

import perfettolab.Json

/** Compares report contents while preserving byte-derived provenance differences as explicit exclusions. */
internal object ReportComparison {
    fun equivalent(actualBytes: ByteArray, referenceBytes: ByteArray): Boolean {
        @Suppress("UNCHECKED_CAST") val actual=Json.parse(actualBytes) as? MutableMap<String,Any?> ?: error("Invalid actual report")
        @Suppress("UNCHECKED_CAST") val reference=Json.parse(referenceBytes) as? Map<String,Any?> ?: error("Invalid reference report")
        require(actual["schema_version"]=="phase03e-1" && reference["schema_version"]=="phase03e-1")
        @Suppress("UNCHECKED_CAST") val ap=actual["provenance"] as? MutableMap<String,Any?> ?: error("Missing actual provenance")
        val rp=reference["provenance"] as? Map<*,*> ?: error("Missing reference provenance")
        val ah=ap["input_sha256"] as? Map<*,*> ?: error("Missing actual hashes")
        val rh=rp["input_sha256"] as? Map<*,*> ?: error("Missing reference hashes")
        val replacements=mutableMapOf<String,String>()
        for(key in listOf("extraction","windows")) { val a=ah[key]; val r=rh[key]; if(a is String && r is String) replacements[a]=r else require(a==r) { "Evidence availability differs" } }
        val aq=ap["quality_sha256"]; val rq=rp["quality_sha256"]; if(aq is String && rq is String) replacements[aq]=rq else require(aq==rq)
        actual["analysis_id"]=reference["analysis_id"]
        for(key in listOf("input_bytes","association","association_note")) ap[key]=rp[key]
        fun normalize(value: Any?): Any? = when(value) {
            is String -> replacements[value] ?: value
            is Map<*,*> -> value.entries.associate { it.key to normalize(it.value) }
            is List<*> -> value.map { normalize(it) }
            else -> value
        }
        return Json.canonical(normalize(actual)).contentEquals(Json.canonical(reference))
    }
}
