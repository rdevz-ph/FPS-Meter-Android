package com.rdevzph.fpsmeter.util

import org.junit.Assert.*
import org.junit.Test
import com.rdevzph.fpsmeter.model.FpsSessionRecord

class GpuMeasurementTest {
    @Test fun missingAndMeasuredZeroStayDistinct() {
        assertEquals(-1 to -1, GpuMeasurement.summary(emptyList()))
        assertEquals(-1 to -1, GpuMeasurement.summary(listOf(-1, -2, -3, -4)))
        assertEquals(0 to 0, GpuMeasurement.summary(listOf(0, -1)))
        assertEquals(25 to 50, GpuMeasurement.summary(listOf(0, 50, -2)))
    }
    @Test fun heldValueIsNeverARecordedMeasurement() {
        assertEquals(GpuMeasurement.NO_INTERVAL, GpuMeasurement.kgsl(0, 0))
        assertEquals(0, GpuMeasurement.kgsl(0, 100))
        assertEquals(GpuMeasurement.FAILED, GpuMeasurement.kgsl(101, 100))
        assertEquals(GpuMeasurement.Reading(0, GpuMeasurement.STALE), GpuMeasurement.noInterval(0, 2999))
        assertEquals(GpuMeasurement.Reading(-1, GpuMeasurement.NO_INTERVAL), GpuMeasurement.noInterval(0, 3000))
        assertEquals(GpuMeasurement.Reading(-1, GpuMeasurement.NO_INTERVAL), GpuMeasurement.noInterval(-1, 0))
    }
    @Test fun oldAndNewSessionRecordsPreserveMissingness() {
        val base = FpsSessionRecord(packageName="a.b",appName="a",startTime=1,endTime=2,durationSeconds=1,avgFps=60,maxFps=60,minFps=60)
        val missing = FpsSessionRecord.fromJson(base.toJson())!!
        assertEquals(-1, missing.avgGpuLoad)
        val zero = base.copy(avgGpuLoad=0,maxGpuLoad=0,gpuLoadSamples=listOf(0, -2))
        assertEquals(0, FpsSessionRecord.fromJson(zero.toJson())!!.avgGpuLoad)
        val old = zero.toJson().apply { remove("avgGpuLoad"); remove("maxGpuLoad") }
        assertEquals(0, FpsSessionRecord.fromJson(old)!!.avgGpuLoad)
        val ambiguous = base.toJson().apply { remove("avgGpuLoad"); remove("maxGpuLoad"); remove("gpuLoadSamples") }
        assertEquals(-1, FpsSessionRecord.fromJson(ambiguous)!!.avgGpuLoad)
    }
}
