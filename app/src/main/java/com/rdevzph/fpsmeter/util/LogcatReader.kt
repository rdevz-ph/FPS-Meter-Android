/*
 * FPS Meter Android
 * Copyright (c) 2026 Romel Brosas (https://github.com/rdevz-ph/FPS-Meter-Android)
 * SPDX-License-Identifier: MIT
 */

package com.rdevzph.fpsmeter.util

import android.os.Process
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LogLevel(val code: Char, val badge: String) {
    VERBOSE('V', "Log.v"),
    DEBUG('D', "Log.d"),
    INFO('I', "Log.i"),
    WARN('W', "Log.w"),
    ERROR('E', "Log.e");

    companion object {
        fun fromCode(code: Char): LogLevel = when (code.uppercaseChar()) {
            'V' -> VERBOSE
            'D' -> DEBUG
            'I' -> INFO
            'W' -> WARN
            'E', 'F', 'A' -> ERROR
            else -> DEBUG
        }
    }
}

data class SystemLogEntry(
    val id: Long,
    val timestamp: String,
    val level: LogLevel,
    val tag: String,
    val message: String,
    val rawLine: String
)

object LogcatReader {
    /**
     * Exact log tags emitted by classes under com.rdevzph.fpsmeter.
     */
    val APP_LOG_TAGS: Set<String> = setOf(
        "BootReceiver",
        "CpuGpuLoadMonitor",
        "CrashHandler",
        "FpsOverlayService",
        "ShellHelper",
        "ShizukuHelper",
        "SocThermalMonitor",
        "SurfaceFlingerMonitor"
    )

    private val THREADTIME_REGEX = Regex(
        """^\d{2}-\d{2}\s+(\d{2}:\d{2}:\d{2}\.\d{3})\s+\d+\s+\d+\s+([VDIWEFA])\s+([^:]+?)\s*:\s*(.*)$"""
    )

    fun isAppLog(entry: SystemLogEntry): Boolean = entry.tag in APP_LOG_TAGS

    /**
     * Reads this app's own process logs directly from Android's in-memory logd ring buffer.
     * Requires zero permissions and writes nothing to app storage.
     * When [appOnly] is true, filters at logcat level to only tags emitted by com.rdevzph.fpsmeter
     * so framework/OEM noise cannot crowd out app logs.
     * Returns entries newest-first for display.
     */
    fun readAppLogs(maxEntries: Int = 500, appOnly: Boolean = true): List<SystemLogEntry> {
        val pid = Process.myPid().toString()
        val command = buildList {
            add("logcat")
            add("-d")
            add("-v")
            add("threadtime")
            add("--pid=$pid")
            add("-t")
            add(maxEntries.toString())
            if (appOnly) {
                add("-s")
                APP_LOG_TAGS.forEach { tag -> add("$tag:V") }
            }
        }
        val output = runLogcatCommand(command)
        val parsed = parseThreadtimeOutput(output)
        val filtered = if (appOnly) parsed.filter(::isAppLog) else parsed
        return filtered.asReversed()
    }

    /**
     * Clears this app's own logcat buffer in RAM.
     */
    fun clearAppLogs(): Boolean {
        return try {
            val process = ProcessBuilder("logcat", "-c")
                .redirectErrorStream(true)
                .start()
            process.waitFor() == 0
        } catch (_: Exception) {
            false
        }
    }

    internal fun parseThreadtimeOutput(output: String): List<SystemLogEntry> {
        val result = mutableListOf<SystemLogEntry>()
        var nextId = 1L
        for (rawLine in output.lineSequence()) {
            val line = rawLine.trimEnd()
            if (line.isEmpty() || line.startsWith("---------")) continue
            val match = THREADTIME_REGEX.matchEntire(line)
            if (match != null) {
                val time = match.groupValues[1]
                val level = LogLevel.fromCode(match.groupValues[2][0])
                val tag = match.groupValues[3].trim()
                val msg = match.groupValues[4]
                result.add(
                    SystemLogEntry(
                        id = nextId++,
                        timestamp = time,
                        level = level,
                        tag = tag,
                        message = msg,
                        rawLine = line
                    )
                )
            } else if (result.isNotEmpty()) {
                // Append multi-line stack traces / continuation lines to the previous entry
                val last = result.removeAt(result.lastIndex)
                result.add(
                    last.copy(
                        message = "${last.message}\n$line",
                        rawLine = "${last.rawLine}\n$line"
                    )
                )
            }
        }
        return result
    }

    fun formatForExport(entries: List<SystemLogEntry>): String {
        val generatedAt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val sb = StringBuilder()
        sb.appendLine("# FPS Meter - System Logs")
        sb.appendLine("# Exported: $generatedAt")
        sb.appendLine("# Entries: ${entries.size}")
        sb.appendLine()
        // Export chronologically (oldest first) for easier debugging
        entries.asReversed().forEach { entry ->
            sb.appendLine(entry.rawLine)
        }
        return sb.toString()
    }

    private fun runLogcatCommand(command: List<String>): String {
        return try {
            val process = ProcessBuilder(command)
                .redirectErrorStream(true)
                .start()
            val text = process.inputStream.bufferedReader().use { it.readText() }
            process.waitFor()
            text
        } catch (_: Exception) {
            ""
        }
    }
}
