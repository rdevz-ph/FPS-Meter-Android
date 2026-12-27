package org.perfettolab.foundation

import org.junit.Assert.*
import org.junit.Test

class ProcessingSafetyTest {
    @Test fun buildTimeoutConfiguration() {
        assertEquals(if(BuildConfig.BUILD_TYPE=="diagnostic") 600_000L else 240_000L,BuildConfig.PROCESSING_TIMEOUT_MS)
        assertEquals(600_000L, BuildConfig.EXTENDED_PROCESSING_TIMEOUT_MS)
        assertEquals(600_000L,BuildConfig.EXTENDED_PROCESSING_TIMEOUT_MS)
        val normal=SafetySample(900L*1024,100L, null,240_000L)
        assertEquals(SafetyDecision.TIMEOUT,ProcessingSafety.check(normal,null,240_000L))
        assertEquals(SafetyDecision.CONTINUE,ProcessingSafety.check(normal,null,600_000L))
        assertEquals(SafetyDecision.TIMEOUT,ProcessingSafety.check(normal.copy(elapsedMs=600_000L),null,600_000L))
        assertEquals(SafetyDecision.LOW_MEMORY,ProcessingSafety.check(normal.copy(availableKiB=512L*1024-1),null,600_000L))
        assertEquals(SafetyDecision.RSS_LIMIT,ProcessingSafety.check(normal.copy(workerRssKiB=768L*1024+1),null,600_000L))
    }
    @Test fun memoryBoundariesAndMissingTelemetry() {
        assertFalse(ProcessingSafety.preflight(null)); assertFalse(ProcessingSafety.preflight(899L*1024))
        assertTrue(ProcessingSafety.preflight(900L*1024))
        assertFalse(ProcessingSafety.preflight(900L*1024-1)); assertFalse(ProcessingSafety.preflight(-1))
        val normal=SafetySample(512L*1024,768L*1024,5,239_999)
        assertEquals(SafetyDecision.CONTINUE,ProcessingSafety.check(normal,5))
        assertEquals(SafetyDecision.CONTINUE,ProcessingSafety.check(normal.copy(workerRssKiB=768L*1024-1),5))
        assertEquals(SafetyDecision.LOW_MEMORY,ProcessingSafety.check(normal.copy(availableKiB=512L*1024-1),5))
        assertEquals(SafetyDecision.RSS_LIMIT,ProcessingSafety.check(normal.copy(workerRssKiB=768L*1024+1),5))
        assertEquals(SafetyDecision.OOM_INCREASE,ProcessingSafety.check(normal.copy(oomKills=6),5))
        assertEquals(SafetyDecision.TIMEOUT,ProcessingSafety.check(normal.copy(elapsedMs=240_000),5))
        assertEquals(SafetyDecision.WORKER_RSS_UNAVAILABLE,ProcessingSafety.check(normal.copy(workerRssKiB=null),5))
        assertEquals(SafetyDecision.AVAILABLE_MEMORY_UNAVAILABLE,ProcessingSafety.check(normal.copy(availableKiB=null),5))
        assertEquals(SafetyDecision.WORKER_RSS_UNAVAILABLE,ProcessingSafety.check(normal.copy(workerRssKiB=-1),5))
        assertEquals(SafetyDecision.AVAILABLE_MEMORY_UNAVAILABLE,ProcessingSafety.check(normal.copy(availableKiB=-1),5))
        assertEquals(SafetyDecision.CONTINUE,ProcessingSafety.check(normal.copy(oomKills=null),null))
        assertEquals(SafetyDecision.CONTINUE,ProcessingSafety.check(normal.copy(oomKills=null),5))
        assertEquals(SafetyDecision.OOM_INCREASE,ProcessingSafety.check(normal.copy(oomKills=6),5))
        assertEquals(SafetyDecision.CONTINUE,ProcessingSafety.check(normal.copy(oomKills=6),null))
    }
    @Test fun procValuesRejectMissingAndAmbiguousCounters() {
        assertEquals(123L,ProcessingSafety.procValue("MemAvailable: 123 kB\nMemFree: 9 kB", "MemAvailable"))
        assertEquals(7L,ProcessingSafety.procValue("oom_kill 7\n", "oom_kill"))
        assertNull(ProcessingSafety.procValue("oom_kill 7\noom_kill 8", "oom_kill"))
        assertNull(ProcessingSafety.procValue("oom_kill -1", "oom_kill"))
        assertNull(ProcessingSafety.readProc({ throw java.io.FileNotFoundException("EACCES") }, "oom_kill"))
        assertNull(ProcessingSafety.readProc({ throw SecurityException("denied") }, "oom_kill"))
        assertNull(ProcessingSafety.readProc({ "no_counter 5" }, "oom_kill"))
    }
    @Test fun oomWarningRemainsSeparateFromFatalError() {
        assertEquals("failed: fopen errno=13\nWarning: OOM counter unavailable", ProcessingMessage.format("failed: fopen errno=13", "OOM counter unavailable"))
        assertEquals("failed: descriptor errno=9", ProcessingMessage.format("failed: descriptor errno=9", null))
    }
}
