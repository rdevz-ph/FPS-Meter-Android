package org.perfettolab.foundation

internal object BuildConfig {
    const val DEBUG = false
    const val BUILD_TYPE = "normal"
    const val PROCESSING_TIMEOUT_MS = 240000L
    const val EXTENDED_PROCESSING_TIMEOUT_MS = 600000L
}

internal fun android.content.Context.memoryQualificationEnabled(): Boolean =
    applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
