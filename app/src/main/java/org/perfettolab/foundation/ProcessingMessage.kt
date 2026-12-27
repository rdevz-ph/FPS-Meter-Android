package org.perfettolab.foundation

internal object ProcessingMessage {
    fun format(result: String, warning: String?): String = if (warning.isNullOrBlank()) result else "$result\nWarning: $warning"
}
