package org.perfettolab.foundation

import perfettolab.ExtractionAssembler
import perfettolab.WindowAssembler
import java.math.BigDecimal
import java.math.RoundingMode

/** Converts typed SQLite cells to the shell's CSV contract without floating point timestamps. */
internal object ExtractionRows {
    private val integerColumns = setOf("candidate_id", "entity_id", "related_id", "ts_ns", "end_ns", "n1", "n2", "n3", "text_truncated")
    fun convert(columns: Array<String>, row: Array<Any?>, window: Boolean = false, validateSchema: Boolean = true): List<String> {
        if(validateSchema) require(columns.toList() == if(window) WindowAssembler.header else ExtractionAssembler.header) { "Unexpected extraction query schema" }
        require(row.size == columns.size) { "Unexpected extraction row width" }
        return row.mapIndexed { i, cell ->
            if (cell == null) "[NULL]" else when (val name = columns[i]) {
                in integerColumns -> (cell as? Long)?.toString() ?: error("Expected integer in $name")
                "value" -> when (cell) {
                    is Long -> cell.toString()
                    is Double -> {
                        require(cell.isFinite()) { "Non-finite counter value" }
                        val fixed = BigDecimal(cell).setScale(6, RoundingMode.HALF_EVEN).toPlainString()
                        if (cell.toRawBits() < 0 && !fixed.startsWith("-")) "-$fixed" else fixed
                    }
                    else -> error("Expected numeric counter value")
                }
                else -> (cell as? String)?.also { require(it != "[NULL]") { "Reserved NULL marker in $name" } } ?: error("Expected text in $name")
            }
        }
    }
}
