package org.perfettolab.foundation

import org.junit.Assert.*
import org.junit.Test

class TraceInputTest {
    @Test fun acceptedActivityWorkDrainsAndLateCallbacksCannotSubmitToClosedExecutor() {
        val queue = ActivityWorkQueue()
        val count = java.util.concurrent.atomic.AtomicInteger()
        queue.submit { count.incrementAndGet() }
        queue.close()
        queue.submit { count.incrementAndGet() }
        assertTrue(queue.executor.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS))
        assertEquals(1, count.get())
    }
    @Test fun captureReceiptMustMatchSnapshotBeforeIngestionAndOnReopen() {
        val digest = "ab".repeat(32)
        val capture = CaptureIdentity(java.util.UUID.randomUUID().toString(), 512L, digest)
        capture.verify(512, digest)
        assertThrows(IllegalArgumentException::class.java) { capture.verify(511, digest) }
        assertThrows(IllegalArgumentException::class.java) { capture.verify(512, "bc".repeat(32)) }
        val worker = java.util.UUID.randomUUID().toString()
        val receipt = mapOf("schema" to "saved-snapshot@1", "worker_attempt" to worker, "bytes" to "512",
            "sha256" to digest, "capture_attempt" to capture.attempt, "capture_bytes" to "512", "capture_sha256" to digest)
        EvidencePublication.verifySnapshot(mapOf("trace_input" to receipt), worker)
        assertThrows(IllegalArgumentException::class.java) {
            EvidencePublication.verifySnapshot(mapOf("trace_input" to receipt + ("capture_bytes" to "500")), worker)
        }
    }

    @Test fun syntheticBlockingProjectionRequiresAResolvedTarget() {
        val projection = """
            [
              ["section","name","upid","utid","category","value","duration_ns"],
              ["target","com.example.trace","1",null,null,null,null],
              ["target_io_wait","example-worker","1","11","io","2","300"],
              ["system_io_wait",null,null,null,"io","3","360"]
            ]
        """.trimIndent().encodeToByteArray()
        val family = org.perfettolab.foundation.contracts.SavedTraceFamilies
        val rows = family.decodeProjection(family.blocking, projection).rows
        val found = RetainedBlocking.inventory(rows)
        assertEquals("observed", found["availability"])
        assertEquals(rows, found["rows"])
        assertEquals("target-unresolved", RetainedBlocking.inventory(rows.drop(1))["reason"])

        val wrongProcess = rows[1].toMutableList().apply { this[2] = "2" }
        val unbound = RetainedBlocking.inventory(listOf(rows[0], wrongProcess, rows[2]))
        assertEquals("unbound-target", unbound["reason"])
        assertEquals(emptyList<List<String?>>(), unbound["rows"])
    }

    @Test fun configurationGatesPreserveTheExpandedAndRuntimeLimits() {
        for ((choice, mib) in MemoryConfiguration.entries.zip(listOf(900, 750, 600, 600))) {
            assertEquals(mib * 1024L, ProcessingSafety.requiredPreflight(choice))
            val floor = listOf(512L, 448L, 384L, 384L)[choice.ordinal] * 1024
            val sample = SafetySample(floor, 1048576, null, 0)
            assertEquals(SafetyDecision.CONTINUE, ProcessingSafety.check(sample, null, configuration = choice, qualification = true))
            assertEquals(SafetyDecision.LOW_MEMORY, ProcessingSafety.check(sample.copy(availableKiB = floor-1), null, configuration = choice, qualification = true))
            assertEquals(SafetyDecision.RSS_LIMIT, ProcessingSafety.check(sample.copy(workerRssKiB = 1048577), null, configuration = choice, qualification = true))
            assertEquals(choice, MemoryConfiguration.decode(choice.name, true))
            assertEquals(choice.takeIf { it == MemoryConfiguration.A }, MemoryConfiguration.decode(choice.name, false))
        }
        assertNull(MemoryConfiguration.decode("E", true))
    }
    @Test fun retainedSystemRowsAreIndependentOfTargetOrWindowIdentity() {
        assertEquals("observed", RetainedScheduling.qualify(listOf(listOf(0L, 2, 10, 5, 15)))["availability"])
        assertEquals("no-retained-intervals", RetainedScheduling.qualify(emptyList())["reason"])
        assertEquals("invalid-retained-intervals", RetainedScheduling.qualify(listOf(listOf(0L, 2, 11, 5, 15)))["reason"])
    }
    @Test fun expandedBudgetIsSpecificToExtraction() {
        val limit = ProcessingSafety.traceLimit(true, true)
        assertEquals(120_000_000L, limit)
        assertEquals(2L * 1024 * 1024, ProcessingSafety.traceLimit(false, true))
        assertEquals(limit, TraceInput.validateSize(limit, limit, "test"))
        org.junit.Assert.assertTrue(runCatching { TraceInput.validateSize(limit + 1, limit, "test") }.isFailure)
        assertEquals(921600L, ProcessingSafety.requiredPreflight())

    }
    @Test fun pathLimitsAndUnknownSizeFailClosed() {
        val small=ProcessingSafety.MAX_TRACE_BYTES; val large=ProcessingSafety.MAX_EXTRACTION_TRACE_BYTES
        assertEquals(small,ProcessingSafety.traceLimit(false)); assertEquals(large,ProcessingSafety.traceLimit(true))
        assertEquals(small,TraceInput.validateSize(small,small,"test"))
        assertThrows(IllegalArgumentException::class.java) { TraceInput.validateSize(small+1,small,"test") }
        assertEquals(31000000L,TraceInput.validateSize(31000000L,large,"test"))
        assertEquals(large,TraceInput.validateSize(large,large,"test"))
        for (size in listOf(large+1,0,-1,Long.MAX_VALUE)) assertThrows(IllegalArgumentException::class.java) { TraceInput.validateSize(size,large,"test") }
    }
}
