package org.perfettolab.foundation

import com.rdevzph.fpsmeter.capability.SchedulingCaptureConfig

/** Immutable when submitted. The analysis operation always reads its own saved receipt. */
internal enum class CaptureSelection {
    LIGHT, DIAGNOSTIC;

    fun write(put: (String,String) -> Unit) = put(KEY,name)

    fun resolve(advertised: Set<String>): Int =
        SchedulingCaptureConfig.select(advertised,this == DIAGNOSTIC).also(::validate)

    fun validate(mask: Int) {
        require(if (this == LIGHT) mask == 0 else mask in 1..15 && mask and 1 != 0) {
            "Selected profile and recorder sources disagree"
        }
    }

    fun receipt(mask: Int): Map<String,String> {
        validate(mask)
        return mapOf("requested_profile" to name,"source_mask_v1" to mask.toString())
    }

    companion object {
        private const val KEY = "capture_selection_v1"
        fun read(get: (String) -> String?): CaptureSelection =
            entries.firstOrNull { it.name == get(KEY) } ?: error("Recording profile missing or unsupported")

        fun fromOverlay(diagnostic: Boolean) = if (diagnostic) DIAGNOSTIC else LIGHT
        fun fromDiagnostics(diagnostic: Boolean) = if (diagnostic) DIAGNOSTIC else LIGHT
    }
}
