package org.perfettolab.foundation

import android.os.Build
import android.os.Process
import android.system.Os
import android.system.OsConstants

/** Local process prerequisite only. Each isolated consumer must load its own JNI library. */
internal object DiagnosticRuntime {
    fun reason(api: Int, advertised: Boolean, bit64: Boolean, machine: String, page: Long): String? = when {
        api < 29 -> "Advanced Diagnostics requires Android 10 or later."
        !advertised || !bit64 || machine.lowercase() !in setOf("aarch64", "arm64", "arm64-v8a") ->
            "Advanced Diagnostics requires a 64-bit ARM process."
        page != 4096L && page != 16384L -> "Unverified native memory page size ($page bytes)."
        else -> null
    }

    @JvmStatic fun unavailable(): String? = try {
        reason(Build.VERSION.SDK_INT, "arm64-v8a" in Build.SUPPORTED_64_BIT_ABIS,
            Process.is64Bit(), System.getProperty("os.arch").orEmpty(), Os.sysconf(OsConstants._SC_PAGESIZE))
    } catch (_: Exception) { "Cannot verify the native process environment." }

    @JvmStatic fun requireCompatible() {
        unavailable()?.let { error(it) }
    }
}