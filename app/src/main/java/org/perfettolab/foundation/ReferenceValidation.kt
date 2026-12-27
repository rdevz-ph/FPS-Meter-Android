package org.perfettolab.foundation

import perfettolab.DiagnosticPipeline
import perfettolab.Json
import java.io.FileNotFoundException
import java.io.IOException

internal enum class ValidationKind { CORE, REPORT }
internal enum class ValidationState { NOT_PERFORMED, PASS, MISMATCH, MISSING_REFERENCE, INVALID_JSON, INCOMPATIBLE_SCHEMA, READ_ERROR, MISSING_GENERATED }
internal data class ValidationResult(val kind: ValidationKind, val state: ValidationState) {
    fun text(): String {
        val title=if(kind==ValidationKind.CORE) "Core Evidence" else "Diagnostic Report"
        val detail=when(state) {
            ValidationState.PASS -> if(kind==ValidationKind.CORE) "Generated Phase 03A evidence matches the reference structurally." else "Diagnostic content matches under the documented rules. Input hashes, derived quality hash, input sizes, analysis ID, association and association note are excluded."
            ValidationState.MISMATCH -> "Reference content does not match."
            ValidationState.MISSING_REFERENCE -> "Reference file is missing or unavailable."
            ValidationState.INVALID_JSON -> "Generated or reference file contains invalid JSON."
            ValidationState.INCOMPATIBLE_SCHEMA -> "Generated or reference file has an incompatible schema."
            ValidationState.READ_ERROR -> "A file could not be read."
            ValidationState.MISSING_GENERATED -> if(kind==ValidationKind.CORE) "No generated core evidence is available." else "No generated diagnostic report is available."
            ValidationState.NOT_PERFORMED -> "Validation not performed."
        }
        val label=when(state) { ValidationState.PASS -> "PASS"; ValidationState.MISMATCH -> "MISMATCH"; else -> "NOT PERFORMED" }
        return "$title — $label\n$detail"
    }
}
internal object ReferenceValidation {
    fun compare(kind: ValidationKind, generated: () -> ByteArray, reference: () -> ByteArray?): ValidationResult {
        fun result(state: ValidationState)=ValidationResult(kind,state)
        val actual=try { generated() } catch(_: FileNotFoundException) { return result(ValidationState.MISSING_GENERATED) } catch(_: IllegalStateException) { return result(ValidationState.MISSING_GENERATED) } catch(_: Exception) { return result(ValidationState.READ_ERROR) }
        val expected=try { reference() ?: return result(ValidationState.MISSING_REFERENCE) } catch(_: FileNotFoundException) { return result(ValidationState.MISSING_REFERENCE) } catch(_: Exception) { return result(ValidationState.READ_ERROR) }
        val trees=try { listOf(Json.parse(actual),Json.parse(expected)) } catch(_: Exception) { return result(ValidationState.INVALID_JSON) }
        val schema=if(kind==ValidationKind.CORE) "phase03a-1" else "phase03e-1"
        if(trees.any { it !is Map<*,*> || it["schema_version"]!=schema }) return result(ValidationState.INCOMPATIBLE_SCHEMA)
        try {
            if(kind==ValidationKind.CORE) {
                if(listOf(actual,expected).any { DiagnosticPipeline.analyze(it).fields["quality"]==null }) return result(ValidationState.INCOMPATIBLE_SCHEMA)
            } else {
                val required=setOf("schema_version","status","application_package","analysis_id","provenance","parameters","stages","quality","metric_display_status","findings","stutter","source_refs","source_limitations","limitations")
                for((index,bytes) in listOf(actual,expected).withIndex()) {
                    val tree=trees[index] as Map<*,*>; require(tree.keys==required); decode(bytes)
                    val provenance=tree["provenance"] as? Map<*,*> ?: error("Missing provenance")
                    require(provenance.keys.containsAll(setOf("input_sha256","input_bytes","association","association_note","trace_provenance","config_sha256","quality_sha256")))
                    val hashes=provenance["input_sha256"] as? Map<*,*> ?: error("Missing hashes"); require(hashes.keys.containsAll(listOf("extraction","windows")))
                }
            }
        } catch(_: Exception) { return result(ValidationState.INCOMPATIBLE_SCHEMA) }
        val equal=try { if(kind==ValidationKind.CORE) Json.canonical(trees[0]).contentEquals(Json.canonical(trees[1])) else ReportComparison.equivalent(actual,expected) }
        catch(_: IllegalArgumentException) { false }
        catch(_: IllegalStateException) { return result(ValidationState.INCOMPATIBLE_SCHEMA) }
        return result(if(equal) ValidationState.PASS else ValidationState.MISMATCH)
    }
}
