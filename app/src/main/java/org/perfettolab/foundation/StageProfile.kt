package org.perfettolab.foundation

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicLong

/** Bounded attempt-local snapshots; only the worker writes while it is alive. */
internal class StageProfile(private val file: File, private val id: String, private val clock: () -> Long, private val sample: () -> Pair<Long?,Long?>, private val preflightKib: Long? = null, private val buildMode: String = "unspecified", private val timeoutMs: Long = 240_000L) {
    private val started=clock()
    private var active="worker_initialization"
    private var activeSince=started
    private val durations=linkedMapOf<String,Long>()
    private val boundaries=linkedMapOf<String,Pair<Long?,Long?>>()
    private val peak=AtomicLong(-1)
    fun observe(rss: Long?) { rss?.let { value -> peak.updateAndGet { maxOf(it,value) } } }
    init { require(id.matches(Regex("[0-9a-f-]{36}"))); checkpoint() }
    @Synchronized fun enter(next: String) {
        val now=clock(); durations[active]=(durations[active] ?: 0)+(now-activeSince)
        active=next; activeSince=now; checkpoint()
    }
    @Synchronized fun checkpoint() {
        val memory=sample(); boundaries.putIfAbsent(active,memory)
        observe(memory.second)
        val text=buildString {
            append("attempt=").append(id).append('\n'); append("started=").append(started).append('\n')
            append("build_mode=").append(buildMode).append('\n'); append("timeout_ms=").append(timeoutMs).append('\n')
            append("preflight_available_kib=").append(preflightKib ?: "unavailable").append('\n')
            append("active=").append(active).append('\n'); append("active_since=").append(activeSince).append('\n')
            append("checkpoint=").append(clock()).append('\n'); append("sampled_peak_rss_kib=").append(peak.get().takeIf { it>=0 } ?: "unavailable").append('\n')
            append("memory.last_observed=").append(memory.first ?: "unavailable").append(',').append(memory.second ?: "unavailable").append('\n')
            for((name,duration) in durations) append("duration.").append(name).append('=').append(duration).append('\n')
            for((name,values) in boundaries) append("memory.").append(name).append('=').append(values.first ?: "unavailable").append(',').append(values.second ?: "unavailable").append('\n')
        }
        require(text.length<16_384)
        file.parentFile?.mkdirs()
        val temp=File(file.parentFile,"$id.checkpoint.tmp")
        temp.writeText(text,Charsets.UTF_8)
        Files.move(temp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
    }
    companion object {
        fun summary(file: File, id: String, now: Long): String {
            if(!file.isFile || file.length()>16_384) return "Profiling checkpoint unavailable"
            val lines=file.readLines(Charsets.UTF_8); val values=lines.mapNotNull { line -> val p=line.indexOf('='); if(p<1) null else line.substring(0,p) to line.substring(p+1) }.toMap()
            if(values["attempt"]!=id) return "Profiling checkpoint does not match attempt"
            val start=values["started"]?.toLongOrNull(); val since=values["active_since"]?.toLongOrNull()
            val total=start?.takeIf { now>=it }?.let { now-it }; val activeElapsed=since?.takeIf { now>=it }?.let { now-it }
            val age=values["checkpoint"]?.toLongOrNull()?.takeIf { now>=it }?.let { now-it }
            return buildString {
                append("Last checkpoint stage: ").append(values["active"] ?: "unavailable").append(" (observed ").append(activeElapsed ?: "unavailable").append(" ms)\n")
                append("Checkpoint build: ").append(values["build_mode"] ?: "unavailable").append("; timeout: ").append(values["timeout_ms"] ?: "unavailable").append(" ms\n")
                append("Checkpoint age at worker exit: ").append(age ?: "unavailable").append(" ms\n")
                append("Worker elapsed until exit: ").append(total ?: "unavailable").append(" ms; persisted sampled peak RSS: ").append(values["sampled_peak_rss_kib"] ?: "unavailable").append(" KiB\n")
                append("Supervisor preflight available: ").append(values["preflight_available_kib"] ?: "unavailable").append(" KiB\n")
                for(line in lines) if(line.startsWith("duration.") || line.startsWith("memory.")) append(line).append('\n')
            }.trimEnd()
        }
    }
}
