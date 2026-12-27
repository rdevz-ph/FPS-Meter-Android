package com.rdevzph.fpsmeter.capability

import com.rdevzph.fpsmeter.util.GpuMeasurement
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

class CapabilityFoundationTest {
    private val first = SourceDefinition("interval", MeasurementSemantics.BUSY_TOTAL_INTERVAL, "pair")
    private val alternate = SourceDefinition("external-adapter", MeasurementSemantics.SCALAR_PERCENT, "percent")
    private val context = ExecutionContext(ExecutionRoute.SHIZUKU, 4)
    private val requirements = SourceRequirement(context, setOf(first.semantics), setOf(alternate.semantics), 60)
    private fun observed(source: SourceDefinition, ctx: ExecutionContext = context, time: Long = 30,
                         route: ExecutionRoute = ctx.route, state: Availability = Availability.RECOGNIZED) =
        SourceObservation(source, ctx, route, state, time, state.name)

    @Test fun resolutionRequiresCurrentRouteAndSemanticsBeforePreference() {
        val order = listOf(alternate, first)
        val good = mapOf(first.id to observed(first), alternate.id to observed(alternate))
        val choice = resolveSource(order, good, requirements, 40) as Resolution.Selected
        assertEquals(first, choice.observation.source)
        assertFalse(choice.narrower)
        val wrongRoute = good + (first.id to observed(first, route = ExecutionRoute.ROOT))
        val fallback = resolveSource(order, wrongRoute, requirements, 40) as Resolution.Selected
        assertEquals(alternate, fallback.observation.source)
        assertTrue(fallback.narrower)
        assertTrue(resolveSource(order, wrongRoute, requirements.copy(narrower = emptySet()), 40) is Resolution.Withheld)
        assertTrue(resolveSource(order, good, requirements, 91) is Resolution.NeedsProbe)
    }

    @Test fun supportedGpuContractsKeepZeroAndNoIntervalSeparate() {
        assertEquals(0, HardwareSourceProbe.interval("0 200"))
        assertEquals(GpuMeasurement.NO_INTERVAL, HardwareSourceProbe.interval("0 0"))
        assertEquals(GpuMeasurement.FAILED, HardwareSourceProbe.interval("3 0"))
        assertEquals(GpuMeasurement.FAILED, HardwareSourceProbe.interval("3 5 7"))
        assertEquals(GpuMeasurement.FAILED, HardwareSourceProbe.interval("-3 5"))
        assertEquals(100, HardwareSourceProbe.interval("${Long.MAX_VALUE} ${Long.MAX_VALUE}"))
        assertEquals(0, HardwareSourceProbe.percent("0 %"))
        assertNull(HardwareSourceProbe.percent("95 / 100"))
        assertEquals(mapOf("0:101" to 5L, "1:101" to 6L), HardwareSourceProbe.workRows("0 101 5 9\n1 101 6 9"))
    }

    @Test fun sparseCpuCoverageAndBoundary() {
        assertEquals(listOf(0, 1, 8, 20), HardwareSourceProbe.cpuIndices("0-1,8,20"))
        assertNull(HardwareSourceProbe.cpuIndices("0-9999999"))
        assertNull(HardwareSourceProbe.cpuIndices("0-4,3"))
        assertFalse(CpuMaxima(mapOf(1 to null), "present").complete)
        assertFalse(CpuMaxima(mapOf(1 to 100L), "possible").complete)
    }

    private class MemoryStorage : ProfileStorage {
        var bytes = byteArrayOf()
        var writes = 0
        var interrupt = false
        override fun <T> read(decode: (InputStream) -> T): T = decode(ByteArrayInputStream(bytes))
        override fun write(encode: (OutputStream) -> Unit) {
            val pending = ByteArrayOutputStream()
            encode(pending)
            if (interrupt) throw IOException("interrupted before commit")
            bytes = pending.toByteArray()
            writes++
        }
    }

    @Test fun profileSurvivesRecreationAndInvalidatesOnlyChangedAdapter() {
        val storage = MemoryStorage()
        val original = ProfileData(SocIdentity("Example", "Build.SOC_MODEL"),
            CpuMaxima(mapOf(2 to 100L, 20 to 200L), "present"),
            listOf(ProfileHint(first.id, 1, 1, "SHIZUKU"), ProfileHint(alternate.id, 1, 1, "APP")))
        CapabilityProfile(storage, "firmware", listOf(first, alternate)).write(original)
        assertEquals(original, CapabilityProfile(storage, "firmware", listOf(first, alternate)).initial)
        assertEquals(original.copy(hints = original.hints.drop(1)),
            CapabilityProfile(storage, "firmware", listOf(first.copy(adapterRevision = 2), alternate)).initial)
        assertEquals(ProfileData(), CapabilityProfile(storage, "other firmware", listOf(first, alternate)).initial)
        assertTrue(storage.bytes.size < 1024)
        println("Representative profile bytes: ${storage.bytes.size}")
        storage.interrupt = true
        CapabilityProfile(storage, "firmware", listOf(first, alternate)).write(ProfileData())
        assertEquals(original, CapabilityProfile(storage, "firmware", listOf(first, alternate)).initial)
    }

    @Test fun corruptedAndFutureProfilesHaveDistinctRecovery() {
        val storage = MemoryStorage()
        storage.bytes = byteArrayOf(0x46, 0x50, 0x43, 0x50, 0, 0, 0, 9)
        val futureBytes = storage.bytes.copyOf()
        val future = CapabilityProfile(storage, "fw", listOf(first))
        assertEquals(ProfileData(), future.initial)
        future.write(ProfileData(SocIdentity("SoC", "Build")))
        assertArrayEquals(futureBytes, storage.bytes)
        storage.bytes = byteArrayOf(1, 2, 3)
        val corrupt = CapabilityProfile(storage, "fw", listOf(first))
        assertEquals(ProfileData(), corrupt.initial)
        corrupt.write(ProfileData(SocIdentity("SoC", "Build")))
        assertEquals("SoC", CapabilityProfile(storage, "fw", listOf(first)).initial.soc?.value)
    }

    @Test fun concurrentRequestsShareOneProbeAndDiscardOldGeneration() {
        val entered = CountDownLatch(1)
        val unblock = CountDownLatch(1)
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val status = java.util.concurrent.atomic.AtomicReference(AccessState(true, Availability.RECOGNIZED, 13, 4))
        val store = CapabilityStore(null, { 30 }, status::get, { source, ctx, _ ->
            calls.incrementAndGet()
            entered.countDown()
            check(unblock.await(5, TimeUnit.SECONDS))
            observed(source, ctx)
        }, { SocIdentity("example", "Build") }, { CpuMaxima(mapOf(0 to 12L), "present") }, listOf(first))
        val old = FutureTask { store.gpu() }
        Thread(old).start()
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        status.set(AccessState(false, Availability.DENIED, 13, 5))
        unblock.countDown()
        assertTrue(old.get(5, TimeUnit.SECONDS) is Resolution.Withheld)
        assertEquals("example", store.soc().value)
        assertTrue(store.gpu() is Resolution.Withheld)
        status.set(AccessState(true, Availability.RECOGNIZED, 13, 6))
        val current = List(2) { FutureTask { store.gpu() }.also { Thread(it).start() } }
        current.forEach { assertEquals(6L, (it.get(5, TimeUnit.SECONDS) as Resolution.Selected).observation.context.generation) }
        assertEquals(2, calls.get())
    }

    @Test fun monitoringProbeDoesNotWriteProfileAndStableHintsAreReusable() {
        val storage = MemoryStorage()
        val profile = CapabilityProfile(storage, "fw", listOf(first))
        var maxReads = 0
        fun store(profile: CapabilityProfile) = CapabilityStore(profile, { 30 },
            { AccessState(true, Availability.RECOGNIZED, 13, 4) }, { source, ctx, _ -> observed(source, ctx) },
            { SocIdentity("example", "Build") }, { maxReads++; CpuMaxima(mapOf(4 to 120L), "present") }, listOf(first))
        val current = store(profile)
        current.cpu()
        assertTrue(current.gpu() is Resolution.Selected)
        current.gpu()
        assertEquals(1, storage.writes)
        current.gpu(remember = true)
        assertEquals(2, storage.writes)
        val recreated = store(CapabilityProfile(storage, "fw", listOf(first)))
        assertEquals(120L, recreated.cpu().khz[4])
        assertEquals(listOf(first.id), recreated.historicalHints().map { it.id })
        assertEquals(1, maxReads)
    }

    @Test fun deferredWritesCoalesceAndMemoryOnlyDiscoverySurvivesStorageFailure() {
        val storage = MemoryStorage()
        val queued = mutableListOf<() -> Unit>()
        val store = CapabilityStore(CapabilityProfile(storage, "fw", listOf(first)), { 50 },
            { AccessState(true, Availability.RECOGNIZED, 13, 4) }, { source, ctx, _ -> observed(source, ctx) },
            { SocIdentity("example", "Build") }, { CpuMaxima(mapOf(4 to 120L), "present") },
            listOf(first), queued::add)
        store.soc()
        store.cpu()
        store.cpu()
        assertEquals(1, queued.size)
        storage.interrupt = true
        queued.removeAt(0).invoke()
        assertEquals(0, storage.writes)
        assertEquals(120L, store.cpu().khz[4])
        assertTrue(store.gpu() is Resolution.Selected)
        assertTrue(queued.isEmpty())
        storage.interrupt = false
        store.gpu(remember = true)
        queued.removeAt(0).invoke()
        assertEquals(1, storage.writes)
        assertEquals("example", CapabilityProfile(storage, "fw", listOf(first)).initial.soc?.value)
    }

    @Test fun profileCanGrowBeyondIllustrativeTestPointsAndRejectUnboundedFields() {
        val adapters = List(80) { first.copy(id = "adapter-$it") }
        val hints = adapters.map { ProfileHint(it.id, 1, 1, "x".repeat(1000)) }
        val storage = MemoryStorage()
        val data = ProfileData(hints = hints)
        CapabilityProfile(storage, "fw", adapters).write(data)
        assertTrue(storage.bytes.size > 64 * 1024)
        assertEquals(data, CapabilityProfile(storage, "fw", adapters).initial)
        val excessive = data.copy(soc = SocIdentity("x".repeat(4097), "test"))
        CapabilityProfile(storage, "fw", adapters).write(excessive)
        assertEquals(1, storage.writes)
        assertEquals(data, CapabilityProfile(storage, "fw", adapters).initial)
    }
}

