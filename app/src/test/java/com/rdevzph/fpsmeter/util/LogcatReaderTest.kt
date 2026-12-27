/*
 * FPS Meter Android
 * Copyright (c) 2026 Romel Brosas (https://github.com/rdevz-ph/FPS-Meter-Android)
 * SPDX-License-Identifier: MIT
 */

package com.rdevzph.fpsmeter.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogcatReaderTest {

    @Test
    fun parseThreadtimeOutput_parsesStandardLevelsAndContinuationLines() {
        val sample = """
            --------- beginning of main
            12-26 03:36:21.190  4201  4201 D FpsOverlayService: Overlay started
            12-26 03:36:22.078  4201  4215 W SocThermalMonitor: Thermal HAL timeout
            12-26 03:36:24.531  4201  4201 E CpuGpuLoadMonitor: Failed to read sysfs
            java.io.IOException: Permission denied
            12-26 03:36:25.001  4201  4201 I UpdateChecker: Checked GitHub releases
        """.trimIndent()

        val entries = LogcatReader.parseThreadtimeOutput(sample)
        assertEquals(4, entries.size)

        assertEquals("03:36:21.190", entries[0].timestamp)
        assertEquals(LogLevel.DEBUG, entries[0].level)
        assertEquals("FpsOverlayService", entries[0].tag)
        assertEquals("Overlay started", entries[0].message)

        assertEquals(LogLevel.WARN, entries[1].level)
        assertEquals("SocThermalMonitor", entries[1].tag)

        assertEquals(LogLevel.ERROR, entries[2].level)
        assertTrue(entries[2].message.contains("java.io.IOException: Permission denied"))

        assertEquals(LogLevel.INFO, entries[3].level)
        assertEquals("UpdateChecker", entries[3].tag)
    }

    @Test
    fun formatForExport_containsHeaderAndEntriesInChronologicalOrder() {
        val sample = """
            12-26 03:36:21.190  4201  4201 D TagA: First
            12-26 03:36:22.000  4201  4201 E TagB: Second
        """.trimIndent()
        val newestFirst = LogcatReader.parseThreadtimeOutput(sample).asReversed()
        val exported = LogcatReader.formatForExport(newestFirst)

        assertTrue(exported.contains("# FPS Meter - System Logs"))
        assertTrue(exported.contains("# Entries: 2"))
        val firstIdx = exported.indexOf("TagA: First")
        val secondIdx = exported.indexOf("TagB: Second")
        assertTrue(firstIdx in 0 until secondIdx)
    }

    @Test
    fun isAppLog_matchesOnlyAppFunctionTags() {
        val sample = """
            12-26 03:36:21.190  4201  4201 D FpsOverlayService: Overlay started
            12-26 03:36:21.200  4201  4201 D SurfaceFlingerMonitor: Resolved target layer
            12-26 03:36:21.210  4201  4201 I CrashHandler: CrashHandler installed
            12-26 03:36:21.220  4201  4201 I VRI[MainActivityGlass]: enqueueInputEvent
            12-26 03:36:21.230  4201  4201 W WindowOnBackDispatcher: sendCancelIfRunning
            12-26 03:36:21.240  4201  4201 D TranScrollOptimizer: scroll
        """.trimIndent()

        val entries = LogcatReader.parseThreadtimeOutput(sample)
        assertEquals(6, entries.size)

        assertTrue(LogcatReader.isAppLog(entries[0]))
        assertTrue(LogcatReader.isAppLog(entries[1]))
        assertTrue(LogcatReader.isAppLog(entries[2]))
        assertFalse(LogcatReader.isAppLog(entries[3]))
        assertFalse(LogcatReader.isAppLog(entries[4]))
        assertFalse(LogcatReader.isAppLog(entries[5]))
    }
}
