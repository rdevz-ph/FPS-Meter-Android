package org.perfettolab.foundation

import org.perfettolab.foundation.contracts.DiagnosticReportCodec
import perfettolab.Json

/** Compare retained output only. Never use reference values to choose bindings or generate rows. */
internal object FrozenParity {
    const val STANDARD = "943f64e84dde256707845254113ae710db45ce361b6bdd6fe14b1bf866413815"
    const val BLOCKING = "4c3e40bd70a23475e96381f8204a20c1e5ba971e5c358e7df32b071612ca4905"
    private data class Pin(val count: Int, val digest: String)
    private val pins = mapOf(
        "scheduler-3" to Pin(141, "06a6e63810b94795988d94999bbd705fb6d3430f840ae54aababf7622ef4a4bd"),
        "presentation-2" to Pin(48, "b340c752b2e3761740f7fe1897d4e0ba1152e17be4ef98f669592a0819a25fb0"),
        "blocking" to Pin(51, "48fba2d094032fda9d9cd380a59286af0e6529f93bfbe137ba6ebfb6d90ea2b5")
    )

    // WP3 compares ordered columns and a multiset of rows. Keep duplicate lines and JSON nulls.
    fun compare(key: String, columns: List<String>, rows: List<List<String?>>): String {
        val pin = pins.getValue(key)
        if (rows.size != pin.count) return "mismatch (${rows.size} of ${pin.count} rows)"
        fun line(row: List<String?>) = String(Json.canonical(row), Charsets.UTF_8)
        val encoded = line(columns) + rows.map(::line).sorted().joinToString("")
        return if (Json.sha256(encoded.toByteArray()) == pin.digest) "exact (${pin.count} rows)"
            else "mismatch (content or schema)"
    }

    fun assess(digest: String, bytes: Long, target: String, families: Map<*, *>): Map<String,String> {
        if (target != "com.olzhas.carparking.multyplayer2") return emptyMap()
        val keys = when {
            digest == STANDARD && bytes == 31_868_893L -> listOf("scheduler-3","presentation-2")
            digest == BLOCKING && bytes == 15_213_024L -> listOf("blocking")
            else -> return emptyMap()
        }
        return keys.associateWith { key ->
            val document = families[key]
            if (document !is Map<*,*>) "unavailable"
            else {
                val table = requireNotNull(DiagnosticReportCodec.decode(Json.canonical(document)).outcomes.single().table)
                compare(key, table.columns.map { it.name }, table.rows)
            }
        }
    }
}
