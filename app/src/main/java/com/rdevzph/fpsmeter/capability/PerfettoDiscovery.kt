package com.rdevzph.fpsmeter.capability

import android.os.SystemClock

internal data class PerfettoInventory(
    val generation: Long,
    val observedMs: Long,
    val route: ExecutionRoute?,
    val shellUid: Int?,
    val version: String?,
    val sources: Set<String>,
    val state: Availability,
    val explanation: String
)

/** Caller runs this on its I/O executor. A service listing cannot admit a capture. */
internal object PerfettoDiscovery {
    private val needed = setOf("linux.ftrace", "linux.process_stats")
    private val relevant = needed + setOf("android.surfaceflinger.frame",
        "android.surfaceflinger.frametimeline", "linux.sys_stats")
    private var recent: PerfettoInventory? = null

    internal fun advertised(output: String): Set<String>? {
        // Older --query uses nested text descriptors. Never accept a producer name as a source.
        val rows = output.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if ("data_sources: {" in rows) {
            val sources = mutableSetOf<String>()
            var count = 0
            for (i in rows.indices) {
                if (rows[i] != "data_sources: {") continue
                if (i + 5 >= rows.size || !rows[i+1].matches(Regex("producer_id: [1-9][0-9]*")) ||
                    rows[i+2] != "descriptor: {" || rows[i+4] != "}" || rows[i+5] != "}") return null
                val name = Regex("""name: "([^"]+)"$""").matchEntire(rows[i+3])?.groupValues?.get(1) ?: return null
                if (name in relevant) sources += name
                count++
            }
            return sources.takeIf { count > 0 && rows.any { it.startsWith("tracing_service_version:") } }
        }
        val lines = output.lineSequence().dropWhile { it.trim() != "DATA SOURCES REGISTERED:" }
            .drop(1).filter { it.isNotBlank() }.iterator()
        if (!lines.hasNext() || lines.next().trim().split(Regex("\\s+")) != listOf("NAME", "PRODUCER", "DETAILS")) return null
        if (!lines.hasNext() || !lines.next().matches(Regex("[=\\s]+"))) return null
        return lines.asSequence().map { it.trim().substringBefore(' ') }.filter { it in relevant }.toSet()
    }

    @Synchronized fun inspect(): PerfettoInventory {
        val access = ShizukuAccess.refresh()
        val now = SystemClock.elapsedRealtime()
        fun result(state: Availability, reason: String, route: ExecutionRoute? = null,
                   uid: Int? = null, version: String? = null, sources: Set<String> = emptySet()) =
            PerfettoInventory(access.generation, now, route, uid, version, sources, state, reason)
        if (!access.granted) return result(access.permission, "Shizuku shell unavailable")
        recent?.takeIf { it.generation == access.generation && now - it.observedMs in 0..10_000L }?.let { return it }
        val route = ExecutionRoute.SHIZUKU
        val uidResult = CapabilityCommands.read(route, "/system/bin/id -u")
        val uid = uidResult.output.toIntOrNull()
        if (uidResult.actual != route || uidResult.exitCode != 0 || uid != 2000)
            return result(Availability.RESTRICTED, "Shell UID 2000 unconfirmed")
        val version = CapabilityCommands.read(route, "/system/bin/perfetto --version")
        if (version.actual != route || version.exitCode != 0 || !version.output.matches(Regex("Perfetto v[0-9][^\\r\\n]{0,100}")))
            return result(Availability.UNKNOWN, "Perfetto version unconfirmed")
        val query = CapabilityCommands.read(route, "/system/bin/perfetto --query")
        if (ShizukuAccess.refresh().generation != access.generation)
            return result(Availability.TEMPORARY, "Shizuku context changed during discovery")
        val sources = if (query.actual == route && query.exitCode == 0) advertised(query.output) else null
        if (sources == null) {
            val reason = when {
                query.availability == Availability.DENIED || query.output.contains("permission denied",true) ->
                    "Access denied to Perfetto service inventory"
                query.actual != route -> "Shizuku query unavailable: ${query.failure ?: "execution failed or interrupted"}"
                query.exitCode != 0 -> "perfetto --query failed (exit ${query.exitCode})"
                query.output.isBlank() -> "Service query returned no inventory"
                query.output.contains("MACHINE") -> "Multi-machine inventory cannot establish local sources"
                else -> "Unknown service inventory format (${query.output.length} characters)"
            }
            return result(if (reason.startsWith("Access denied")) Availability.DENIED else Availability.UNKNOWN,
                "${version.output}: $reason", route, uid, version.output)
        }
        val message = if (sources.containsAll(needed)) "Advertised: ${sources.sorted().joinToString()}. Session ownership unqualified"
            else "Scheduling profile missing " + (needed - sources).joinToString()
        return result(Availability.RECOGNIZED, message, route, uid, version.output, sources).also { recent = it }
    }
}
