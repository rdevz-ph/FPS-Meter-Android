package org.perfettolab.foundation

import com.rdevzph.fpsmeter.util.CpuIntervals
import com.rdevzph.fpsmeter.util.TelemetryUnits
import com.rdevzph.fpsmeter.capability.HardwareSourceProbe
import com.rdevzph.fpsmeter.overlay.SocThermalMonitor
import org.perfettolab.acquisitionresearch.LifecycleQualification
import org.perfettolab.acquisitionresearch.LifecycleStrategy
import org.junit.Assert.*
import org.junit.Test

class PlatformCompatibilityTest {
    @Test fun processBoundary() {
        for (api in 26..36) for (page in listOf(4096L, 16384L)) {
            assertEquals(api >= 29, DiagnosticRuntime.reason(api,true,true,"aarch64",page) == null)
            assertNotNull(DiagnosticRuntime.reason(api,true,false,"aarch64",page))
            assertNotNull(DiagnosticRuntime.reason(api,false,true,"arm64",page))
            assertNotNull(DiagnosticRuntime.reason(api,true,true,"x86_64",page))
        }
        assertNotNull(DiagnosticRuntime.reason(36,true,true,"arm64",0))
    }

    @Test fun sparseCpuAndGuestTicks() {
        val input = CpuIntervals()
        assertEquals(-1,input.read("cpu 10 0 0 10 0 0 0 0 1\ncpu3 2 0 0 2 0 0 0 0",true).total)
        val sample = input.read("cpu 15 0 0 15 0 0 0 0 6\ncpu3 2 0 0 3 0 0 0 0",true)
        assertEquals(50,sample.total)
        assertArrayEquals(intArrayOf(-1,-1,-1,0),sample.cores)
        input.read("",true)
        assertEquals(-1,input.read("cpu3 4 0 0 4 0 0 0 0", true).cores[3])
    }

    @Test fun invalidCpuIntervalsAreNotPreviousMeasurements() {
        val input = CpuIntervals()
        fun read(row: String) = input.read(row,false).total
        read("cpu 20 0 0 5 3 0 0 0")
        assertEquals(50,read("cpu 30 0 0 15 3 0 0 0"))
        assertEquals(-1,read("cpu 40 0 0 20 2 0 0 0"))
        assertEquals(-1,read("cpu 45 ? 0 20 3 0 0 0 0"))
        assertEquals(-1,read("cpu 50 0 0 25 3 0 0 0"))
        assertEquals(-1,read("cpu 50 0 0 25 3 0 0 0"))
        assertEquals(-1,read("Permission denied"))
    }

    @Test fun workResetOverlapAndTurnover() {
        val a = mapOf("0:1" to 10L,"0:2" to 5L)
        fun work(b: Map<String,Long>) = TelemetryUnits.workPercent(a,b,20)
        assertEquals(25,work(a + ("0:2" to 10L)))
        assertNull(work(a + ("0:1" to 1L)))
        assertNull(work(a - "0:2"))
        assertNull(work(a + ("0:2" to 28L)))
        assertTrue(HardwareSourceProbe.workRows("0 1 5 10\n0 1 9 10").isEmpty())
    }

    @Test fun batteryUnitsDoNotFlipAtLowCurrent() {
        assertEquals(-0.35,TelemetryUnits.milliamps(-350)!!,0.000001)
        assertEquals(9.999,TelemetryUnits.milliamps(9999)!!,0.000001)
        assertEquals(0.0,TelemetryUnits.milliamps(0)!!,0.0)
        assertNull(TelemetryUnits.milliamps(Int.MIN_VALUE))
    }

    @Test fun typedThermalScope() {
        val monitor = SocThermalMonitor(onSnapshotUpdate = {},onUnavailable = {})
        val soc = monitor.parseThermalServiceSnapshot("Temperature{mValue=42.0, mType=10, mName=soc_max, mStatus=0}")
        assertEquals(42f,soc!!.soc)
        assertNull(soc.cpu)
        val gpu = monitor.parseThermalServiceSnapshot("Temperature{mValue=35.0, mType=1, mName=cpu_alt, mStatus=0}")
        assertEquals(35f,gpu!!.gpu)
        assertNull(gpu.cpu)
    }

    // Synthetic reconstruction of the four v1 phases. Never authorizes live recording.
    private fun transcript(cancel: Boolean) = longArrayOf(
        if (cancel) 239L else 235L,11,0,if (cancel) 11L else 0L,if (cancel) 194L else 5014L,50366,3,1,1,1,1048576,0,
        0,0,0,-1,-4,-1,0, 0,1,1,-1,0,1,1, 0,1,0,-1,0,1,1, 0,0,0,-1,-4,-1,0
    )

    @Test fun legacyCorroborationCannotReleaseOrCrossStrategies() {
        for (strategy in listOf(LifecycleStrategy.CONNECTION,LifecycleStrategy.GLOBAL_ZERO))
            for (cancel in listOf(false,true)) {
                val v = transcript(cancel)
                assertTrue(LifecycleQualification.corroboratedLegacy(strategy,cancel,v,true,true,true))
                assertFalse(LifecycleQualification.canClear(strategy,v,false,true,true,true))
                assertFalse(LifecycleQualification.corroboratedLegacy(strategy,!cancel,v,true,true,true))
                assertFalse(LifecycleQualification.corroboratedLegacy(LifecycleStrategy.CONTROL,cancel,v,true,true,true))
            }
    }

    @Test fun legacyEvidenceIsConjunctive() {
        val route = LifecycleStrategy.CONNECTION
        fun matches(v: LongArray) = LifecycleQualification.corroboratedLegacy(route,false,v,true,true,true)
        for ((index,value) in listOf(0 to 227L,1 to 9L,2 to 90L,6 to 1L,7 to 0L,8 to 0L,
                13 to -1L,16 to -2L,20 to 2L,23 to -4L,24 to 0L,27 to 0L,28 to 1L,
                30 to -1L,32 to 0L,33 to 90L,34 to 1L,34 to -1L,37 to -3L,39 to 1L))
            assertFalse("field $index",matches(transcript(false).apply { this[index] = value }))
        assertFalse(matches(transcript(false).copyOf(39)))
        for (i in 0..2)
            assertFalse(LifecycleQualification.corroboratedLegacy(route,false,transcript(false),i!=0,i!=1,i!=2))
    }
}