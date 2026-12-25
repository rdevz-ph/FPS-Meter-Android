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
    private val THREADTIME_REGEX = Regex(
        """^\d{2}-\d{2}\s+(\d{2}:\d{2}:\d{2}\.\d{3})\s+\d+\s+\d+\s+([VDIWEFA])\s+([^:]+?)\s*:\s*(.*)$"""
    )

    /**
     * Reads this app's own process logs directly from Android's in-memory logd ring buffer.
     * Requires zero permissions and writes nothing to app storage.
     * Returns entries newest-first for display.
     */
    fun readAppLogs(maxEntries: Int = 500): List<SystemLogEntry> {
        val pid = Process.myPid().toString()
        val output = runLogcatCommand(
            listOf("logcat", "-d", "-v", "threadtime", "--pid=$pid", "-t", maxEntries.toString())
        )
        return parseThreadtimeOutput(output).asReversed()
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
