package com.rdevzph.fpsmeter.capability

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.util.concurrent.Executors

internal data class AccessState(val running: Boolean, val permission: Availability, val version: Int, val generation: Long) {
    val granted get() = running && permission == Availability.RECOGNIZED
}

internal class CapabilityStore(
    private val profile: CapabilityProfile?,
    private val clock: () -> Long,
    private val access: () -> AccessState,
    private val probe: (SourceDefinition, ExecutionContext, () -> Long) -> SourceObservation,
    private val readSoc: () -> SocIdentity,
    private val readCpu: () -> CpuMaxima,
    private val sources: List<SourceDefinition> = HardwareSourceProbe.sources,
    private val dispatchWrite: ((() -> Unit) -> Unit) = { it() }
) {
    companion object {
        private const val GPU_FRESH_MS = 60_000L
        // A single owner is installed by FpsApplication in the default process.
        @Volatile private var application: Context? = null
        fun install(context: Context) { application = context.applicationContext }

        val shared: CapabilityStore by lazy {
            val profile = application?.let {
                @Suppress("DEPRECATION")
                val installed = runCatching { it.packageManager.getPackageInfo(it.packageName, 0).lastUpdateTime }.getOrNull()
                val environment = listOf(Build.FINGERPRINT, Build.VERSION.SDK_INT, Build.SUPPORTED_ABIS.joinToString(),
                    installed, "adapters-2").joinToString("|")
                if (installed == null) null else CapabilityProfile(AtomicProfileStorage(File(it.noBackupFilesDir, "capabilities/profile.bin")), environment, HardwareSourceProbe.sources)
            }
            val writer = Executors.newSingleThreadExecutor { task -> Thread(task, "capability-profile") }
            CapabilityStore(profile, SystemClock::elapsedRealtime, ShizukuAccess::refresh, HardwareSourceProbe::probe,
                HardwareSourceProbe::soc, HardwareSourceProbe::cpu, dispatchWrite = { writer.execute(it) })
        }
    }

    private val stableLock = Any()
    private var durable: ProfileData? = null
    private var soc: SocIdentity? = null
    private var cpu: CpuMaxima? = null
    private var pendingWrite: ProfileData? = null
    private var writeScheduled = false
    private val gpuLock = Any()
    private val observations = mutableMapOf<String, SourceObservation>()
    private var lastContext: ExecutionContext? = null
    @Volatile private var refreshSequence = 0L

    private fun stable() = durable ?: (profile?.initial ?: ProfileData()).also {
        durable = it
        Log.d("Capabilities", "Profile loaded soc=${it.soc != null} cpu=${it.cpu != null} hints=${it.hints.size}")
    }

    private fun save(data: ProfileData) {
        if (data != stable()) {
            durable = data
            if (profile != null) {
                pendingWrite = data
                if (!writeScheduled) {
                    writeScheduled = true
                    dispatchWrite(::flushWrites)
                }
            }
        }
    }

    private fun flushWrites() {
        while (true) {
            val data = synchronized(stableLock) {
                val next = pendingWrite
                pendingWrite = null
                if (next == null) writeScheduled = false
                next
            } ?: return
            profile?.write(data)
        }
    }

    fun soc(refresh: Boolean = false): SocIdentity = synchronized(stableLock) {
        val prior = stable()
        if (!refresh) (soc ?: prior.soc)?.let { return it }
        readSoc().also {
            soc = it
            if (it.value.isNotBlank()) save(prior.copy(soc = it))
        }
    }

    fun cpu(refresh: Boolean = false): CpuMaxima = synchronized(stableLock) {
        val prior = stable()
        if (!refresh) (cpu ?: prior.cpu)?.let { return it }
        readCpu().also {
            cpu = it
            save(prior.copy(cpu = it.takeIf(CpuMaxima::complete)))
        }
    }

    fun historicalHints(): List<ProfileHint> = synchronized(stableLock) { stable().hints }

    fun accessGeneration(): Long = access().generation

    /**
     * One bounded GPU discovery pass per requested context. Monitoring retains its
     * selected reader and only asks again on invalidation or its existing retry threshold.
     */
    fun gpu(
        refresh: Boolean = false,
        remember: Boolean = false,
        includeScalar: Boolean = false,
        avoid: String? = null
    ): Resolution {
        val sequenceAtRequest = refreshSequence
        val result = synchronized(gpuLock) {
            val state = access()
            if (!state.granted) return Resolution.Withheld(listOf("Shizuku: ${state.permission.name.lowercase()}"))
            val context = ExecutionContext(ExecutionRoute.SHIZUKU, state.generation)
            if (lastContext != context) {
                observations.clear()
                lastContext = context
            }
            val primary = setOf(MeasurementSemantics.VENDOR_BUSY_PERCENT, MeasurementSemantics.BUSY_TOTAL_INTERVAL,
                MeasurementSemantics.CUMULATIVE_WORK_NS)
            val request = SourceRequirement(context, primary,
                if (includeScalar) setOf(MeasurementSemantics.SCALAR_PERCENT) else emptySet(), GPU_FRESH_MS)
            val ordered = sources.filter { it.id != avoid }
            if (refresh && sequenceAtRequest == refreshSequence) {
                observations.clear()
                refreshSequence++
            }
            if (avoid != null) observations.remove(avoid)
            for (source in ordered) {
                val choice = resolveSource(ordered, observations, request, clock())
                if (choice !is Resolution.NeedsProbe) break
                if (source !in choice.sources) continue
                val seen = probe(source, context, clock)
                if (access().generation != context.generation) {
                    return Resolution.Withheld(listOf("Execution context changed; requalification required"))
                }
                observations[source.id] = seen
                Log.d("Capabilities", "Probe ${source.id} ${seen.availability} route=${seen.actualRoute} epoch=${context.generation}")
            }
            if (access().generation != context.generation) {
                return Resolution.Withheld(listOf("Execution context changed; requalification required"))
            }
            resolveSource(ordered, observations, request, clock())
        }
        // A Diagnostics request may remember a source hint. Polling paths never write GPU hints.
        if (remember && result is Resolution.Selected) synchronized(stableLock) {
            val source = result.observation.source
            val hint = ProfileHint(source.id, source.adapterRevision, source.semanticRevision, result.observation.actualRoute!!.name)
            val prior = stable()
            save(prior.copy(hints = (prior.hints.filter { it.id != hint.id } + hint).sortedBy { it.id }))
        }
        return result
    }
}
