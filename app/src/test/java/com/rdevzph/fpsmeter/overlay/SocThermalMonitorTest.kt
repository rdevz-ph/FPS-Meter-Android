/*
 * FPS Meter Android
 * Copyright (c) 2026 Romel Brosas (https://github.com/rdevz-ph/FPS-Meter-Android)
 * SPDX-License-Identifier: MIT
 */

package com.rdevzph.fpsmeter.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SocThermalMonitorTest {

    private val monitor = SocThermalMonitor(
        onSnapshotUpdate = {},
        onUnavailable = {}
    )

    @Test
    fun testRetroidPocket5_Snapdragon865_ignoresBatterySocAndParsesCpuCores() {
        // Exact thermal dump from Retroid Pocket 5 (Qualcomm SM8250 / Snapdragon 865)
        val sysfsDump = """
            aoss0-usr: 26900
            cpu-0-0-usr: 29200
            cpu-1-3-usr: 28000
            cpu-1-4-usr: 32600
            cpu-1-5-usr: 30700
            cpu-1-6-usr: 28800
            cpu-1-7-usr: 28800
            gpuss-0-usr: 27300
            aoss-1-usr: 27500
            cwlan-usr: 27500
            video-usr: 27900
            ddr-usr: 28300
            cpu-0-1-usr: 29600
            q6-hvx-usr: 27500
            camera-usr: 27100
            cmpss-usr: 28300
            npu-usr: 26700
            gpuss-1-usr: 27900
            gpuss-max-step: 27900
            apc-0-max-step: 29900
            apc-1-max-step: 33400
            pop-mem-step: 28300
            cpu-0-0-step: 29600
            cpu-0-2-usr: 28400
            cpu-0-1-step: 29600
            cpu-0-2-step: 28800
            cpu-0-3-step: 29900
            cpu-1-0-step: 34600
            cpu-1-1-step: 33000
            cpu-1-2-step: 29200
            cpu-1-3-step: 28800
            cpu-1-4-step: 32600
            cpu-1-5-step: 33400
            cpu-1-6-step: 29200
            cpu-0-3-usr: 30700
            cpu-1-7-step: 29900
            cwlan-step: 27500
            video-step: 28700
            ddr-step: 29000
            q6-hvx-step: 28300
            camera-step: 27100
            cmpss-step: 28700
            npu-step: 27100
            cpuss-0-usr: 29900
            cpuss-1-usr: 31900
            pm8150_tz: 29801
            pm8150b_tz: 26590
            pm8150b-ibat-lvl0: 546
            pm8150b-ibat-lvl1: 781
            pm8150b-vbat-lvl0: 3986
            pm8150b-vbat-lvl1: 3986
            cpu-1-0-usr: 31900
            pm8150b-vbat-lvl2: 3986
            pm8150b-bcl-lvl0: 0
            soc: 72
            pm8150l_tz: 31359
            pm8150l-vph-lvl0: 0
            pm8150l-bcl-lvl0: -274000
            cpu-1-1-usr: 34200
            conn-therm-usr: 27616
            xo-therm-usr: 28423
            skin-therm-usr: 28652
            mmw-pa1-usr: 28923
            camera-therm-usr: -40000
            skin-msm-therm-usr: -40000
            mmw-pa2-usr: -40000
            gpu-skin-avg-step: 7600
            cpu-1-2-usr: 29600
            bms: 25500
            battery: 25500
        """.trimIndent()

        val parsed = monitor.parseSysfsThermalOutput(sysfsDump)
        assertNotNull("Should parse a valid CPU/SoC temperature", parsed)

        // Must NOT match the battery percentage 72%
        assertTrue("Temperature should be real CPU reading, not battery %", parsed!! != 72.0f)
        assertTrue("Temperature should be in realistic 25-45C range", parsed in 25.0f..45.0f)

        // cpu-1-1-usr is the hottest CPU core at 34200 millidegrees (34.2C)
        assertEquals(34.2f, parsed, 0.05f)

        // Test snapshot extraction
        val snapshot = monitor.parseSysfsThermalSnapshot(sysfsDump)
        assertNotNull(snapshot)
        assertEquals(34.2f, snapshot!!.cpu!!, 0.05f)
        assertEquals(27.9f, snapshot.gpu!!, 0.05f) // gpuss-1-usr is 27900
        assertEquals(34.2f, snapshot.soc!!, 0.05f)
    }

    @Test
    fun testMediaTek_PocoX8ProMax_parsedCorrectly() {
        val halOutput = """
            Current temperatures from HAL:
            Temperature{mValue=43.5, mType=10, mName=soc_max, mStatus=0}
            Temperature{mValue=42.1, mType=0, mName=mtktscpu, mStatus=0}
            Temperature{mValue=35.0, mType=2, mName=battery, mStatus=0}
            Current cooling devices from HAL:
        """.trimIndent()

        val parsed = monitor.parseThermalServiceOutput(halOutput)
        assertNotNull(parsed)
        assertEquals(43.5f, parsed!!, 0.05f)

        val snapshot = monitor.parseThermalServiceSnapshot(halOutput)
        assertNotNull(snapshot)
        assertEquals(43.5f, snapshot!!.soc!!, 0.05f)
        assertEquals(42.1f, snapshot.cpu!!, 0.05f)
        org.junit.Assert.assertNull(snapshot.gpu)
    }

    @Test
    fun testQualcommHalWithSocBatteryPercentage_ignoresSocAndUsesCpuAndGpu() {
        val halOutput = """
            Current temperatures from HAL:
            Temperature{mValue=74.0, mType=8, mName=soc, mStatus=0}
            Temperature{mValue=33.5, mType=0, mName=cpu-1-4-usr, mStatus=0}
            Temperature{mValue=35.2, mType=1, mName=gpuss-0-usr, mStatus=0}
            Temperature{mValue=30.0, mType=0, mName=cpu-0-0-usr, mStatus=0}
            Temperature{mValue=25.0, mType=2, mName=battery, mStatus=0}
            Current cooling devices from HAL:
        """.trimIndent()

        val snapshot = monitor.parseThermalServiceSnapshot(halOutput)
        assertNotNull(snapshot)
        // Should ignore mName=soc with mValue=74.0
        assertEquals(33.5f, snapshot!!.cpu!!, 0.05f)
        assertEquals(35.2f, snapshot.gpu!!, 0.05f)
        // SoC tracks the peak silicon hotspot: max(CPU 33.5, GPU 35.2) = 35.2
        assertEquals(35.2f, snapshot.soc!!, 0.05f)
    }

    @Test
    fun testExclusionOfStepAndPmicZones() {
        assertTrue(monitor.isExcludedZone("soc"))
        assertTrue(monitor.isExcludedZone("soc-step"))
        assertTrue(monitor.isExcludedZone("gpu-skin-avg-step"))
        assertTrue(monitor.isExcludedZone("pm8150_tz"))
        assertTrue(monitor.isExcludedZone("pm8150b-vbat-lvl0"))
        assertTrue(monitor.isExcludedZone("bms"))
        assertTrue(monitor.isExcludedZone("battery"))
        assertTrue(monitor.isExcludedZone("skin-therm-usr"))

        // Genuine sensors must NOT be excluded
        org.junit.Assert.assertFalse(monitor.isExcludedZone("cpu-0-0-usr"))
        org.junit.Assert.assertFalse(monitor.isExcludedZone("cpu-1-1-usr"))
        org.junit.Assert.assertFalse(monitor.isExcludedZone("cpuss-0-usr"))
        org.junit.Assert.assertFalse(monitor.isExcludedZone("soc_thermal"))
        org.junit.Assert.assertFalse(monitor.isExcludedZone("mtktscpu"))
    }

    @Test
    fun testSamsungGalaxyTabS9Ultra_combinesHalApWithSysfsGpu() {
        // Exact HAL dump reported by user in GitHub Issue #13 on Galaxy Tab S9 Ultra (Snapdragon 8 Gen 2)
        val samsungHalOutput = """
            Current temperatures from HAL:
            Temperature{mValue=45.5, mType=0, mName=AP, mStatus=0}
            Temperature{mValue=32.2, mType=2, mName=BAT, mStatus=0}
            Temperature{mValue=35.1, mType=3, mName=SKIN, mStatus=0}
            Temperature{mValue=33.0, mType=3, mName=PA, mStatus=0}
            Temperature{mValue=31.0, mType=3, mName=USB, mStatus=0}
            Current cooling devices from HAL:
        """.trimIndent()

        val halSnapshot = monitor.parseThermalServiceSnapshot(samsungHalOutput)
        assertNotNull(halSnapshot)
        assertEquals(45.5f, halSnapshot!!.cpu!!, 0.05f)
        assertEquals(45.5f, halSnapshot.soc!!, 0.05f)
        org.junit.Assert.assertNull("HAL dump alone lacks GPU sensor", halSnapshot.gpu)

        // Sysfs thermal dump on Snapdragon 8 Gen 2 / kalama exposing Adreno GPU zones
        val sysfsDump = """
            cpu-1-5-usr: 44200
            gpuss-0-usr: 42100
            gpuss-1-usr: 41800
        """.trimIndent()

        val sysfsSnapshot = monitor.parseSysfsThermalSnapshot(sysfsDump)
        assertNotNull(sysfsSnapshot)
        assertEquals(42.1f, sysfsSnapshot!!.gpu!!, 0.05f)

        // Combined snapshot should preserve CPU from HAL and supplement GPU from sysfs
        val combined = monitor.combineSnapshots(halSnapshot, sysfsSnapshot)
        assertNotNull(combined)
        assertEquals(45.5f, combined!!.cpu!!, 0.05f)
        assertEquals(42.1f, combined.gpu!!, 0.05f)
        assertEquals(45.5f, combined.soc!!, 0.05f)
    }

    @Test
    fun testGpuSensorDetection_and_normalization() {
        assertTrue(monitor.isGpuSensor("gpuss-0-usr"))
        assertTrue(monitor.isGpuSensor("gpu-thermal"))
        assertTrue(monitor.isGpuSensor("g3d-thermal"))
        assertTrue(monitor.isGpuSensor("mali_thermal"))
        assertTrue(monitor.isGpuSensor("kgsl-3d0"))

        org.junit.Assert.assertFalse(monitor.isGpuSensor("gpuss-max-step"))
        org.junit.Assert.assertFalse(monitor.isGpuSensor("gpu-skin-avg-step"))
        org.junit.Assert.assertFalse(monitor.isGpuSensor("cpu-0-0-usr"))

        // Direct Celsius normalization for GPU sensor
        val normGpu = monitor.normalizeSysfsTemp(43.5f, "gpuss-0-usr")
        assertEquals(43.5f, normGpu!!, 0.05f)

        // Millidegrees normalization for GPU sensor
        val normMilli = monitor.normalizeSysfsTemp(43500f, "gpuss-0-usr")
        assertEquals(43.5f, normMilli!!, 0.05f)
    }

    @Test
    fun testNpuTemp_fromThermalServiceHal() {
        val sampleHal = """
            Current temperatures from HAL:
            	Temperature{mValue=49.884, mType=0, mName=CPU, mStatus=0}
            	Temperature{mValue=47.5, mType=1, mName=GPU, mStatus=0}
            	Temperature{mValue=34.7, mType=2, mName=BATTERY, mStatus=0}
            	Temperature{mValue=52.368, mType=9, mName=NPU, mStatus=0}
            	Temperature{mValue=51.43, mType=10, mName=TPU, mStatus=0}
            	Temperature{mValue=48.284, mType=13, mName=SOC, mStatus=0}
            Current cooling devices from HAL:
        """.trimIndent()

        val snapshot = monitor.parseThermalServiceSnapshot(sampleHal)
        assertNotNull(snapshot)
        assertEquals(49.884f, snapshot!!.cpu!!, 0.05f)
        assertEquals(47.5f, snapshot.gpu!!, 0.05f)
        assertEquals(52.368f, snapshot.npu!!, 0.05f)
        assertEquals(49.884f, snapshot.soc!!, 0.05f)
    }

    @Test
    fun testNpuTemp_fromSysfs_and_combine() {
        assertTrue(monitor.isNpuSensor("npu"))
        assertTrue(monitor.isNpuSensor("nspss-0-usr"))
        assertTrue(monitor.isNpuSensor("apu_thermal"))
        assertTrue(monitor.isNpuSensor("mdla-thermal"))
        assertTrue(monitor.isNpuSensor("tpu_therm"))
        org.junit.Assert.assertFalse(monitor.isNpuSensor("nspss-max-step"))
        org.junit.Assert.assertFalse(monitor.isNpuSensor("cpu-0-0-usr"))
        org.junit.Assert.assertFalse(monitor.isNpuSensor("output-thermal"))

        val sysfsOutput = """
            cpu-0-0-usr:46200
            gpuss-0-usr:41800
            nspss-0-usr:44900
            nspss-max-step:85000
        """.trimIndent()

        val sysfsSnapshot = monitor.parseSysfsThermalSnapshot(sysfsOutput)
        assertNotNull(sysfsSnapshot)
        assertEquals(44.9f, sysfsSnapshot!!.npu!!, 0.05f)

        val halOnlyCpuGpu = ThermalSnapshot(soc = 47.0f, cpu = 47.0f, gpu = 42.0f, npu = null)
        val combined = monitor.combineSnapshots(halOnlyCpuGpu, sysfsSnapshot)
        assertNotNull(combined)
        assertEquals(47.0f, combined!!.cpu!!, 0.05f)
        assertEquals(42.0f, combined.gpu!!, 0.05f)
        assertEquals(44.9f, combined.npu!!, 0.05f)
    }

    @Test
    fun testHighLoadCriticalStatus4_isNotDropped() {
        val sampleHal = """
            Current temperatures from HAL:
            	Temperature{mValue=92.4, mType=0, mName=CPU, mStatus=4}
            	Temperature{mValue=90.8, mType=1, mName=GPU, mStatus=4}
            	Temperature{mValue=91.2, mType=9, mName=NPU, mStatus=4}
            	Temperature{mValue=92.4, mType=13, mName=SOC, mStatus=4}
            Current cooling devices from HAL:
        """.trimIndent()

        val snapshot = monitor.parseThermalServiceSnapshot(sampleHal)
        assertNotNull(snapshot)
        assertEquals(92.4f, snapshot!!.cpu!!, 0.05f)
        assertEquals(90.8f, snapshot.gpu!!, 0.05f)
        assertEquals(91.2f, snapshot.npu!!, 0.05f)
        assertEquals(92.4f, snapshot.soc!!, 0.05f)
    }
}
