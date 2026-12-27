package com.rdevzph.fpsmeter.capability

import java.io.ByteArrayOutputStream
import java.util.UUID

/** WP1 C_MINIMAL wire profile. The acquisition owner must separately admit and own the route. */
internal object SchedulingCaptureConfig {
    private val durations = setOf(5, 30, 60, 180, 300, 600)

    fun capacity(seconds: Int): Int = (if (seconds == 60) 32 else if (seconds == 30) 16 else 8) shl 20
    fun capacity(seconds: Int, diagnostic: Boolean): Int = if (!diagnostic) capacity(seconds) else when (seconds) {
        5 -> 16 shl 20
        30 -> 80 shl 20
        60 -> 120_000_000
        else -> error("Unqualified diagnostic duration")
    }

    fun encode(session: UUID, requestedSeconds: Int, qualifiedSeconds: Int): ByteArray =
        encodeBounded(session, requestedSeconds, qualifiedSeconds, capacity(requestedSeconds))

    // v1 optional evidence bits. Zero reproduces the WP1 scheduling wire bytes exactly.
    const val DETAIL = 1
    const val FRAME = 2
    const val TIMELINE = 4
    const val MEMORY = 8
    fun select(sources: Set<String>, detailed: Boolean): Int {
        require("linux.ftrace" in sources && "linux.process_stats" in sources)
        if (!detailed) return 0
        var mask = DETAIL
        if ("android.surfaceflinger.frame" in sources) mask = mask or FRAME
        if ("android.surfaceflinger.frametimeline" in sources) mask = mask or TIMELINE
        if ("linux.sys_stats" in sources) mask = mask or MEMORY
        return mask
    }
    fun describe(mask: Int, revision: Int = 2): String = if (mask == 0) "Light scheduling only" else
        buildString {
            append("Diagnostic v$revision, requested thread names and gfx markers")
            val optional = mapOf(FRAME to "frame", TIMELINE to "timeline", MEMORY to "system memory")
            optional.forEach { (bit,label) ->
                append(", $label: " + if (mask and bit != 0) "requested" else "omitted (not advertised)")
            }
        }
    fun configured(session: UUID, seconds: Int, mask: Int): ByteArray {
        require(mask == 0 || (mask in 1..15 && mask and DETAIL != 0)) { "Invalid recording source selection" }
        return encodeBounded(session, seconds, 60, capacity(seconds,mask != 0), mask, mask != 0)
            .also { require(it.size <= 384) }
    }
    fun previous(session: UUID, seconds: Int, mask: Int): ByteArray {
        require(mask == 0 || (mask in 1..15 && mask and DETAIL != 0))
        return encodeBounded(session,seconds,60,capacity(seconds),mask)
    }

    fun legacyDigest(session: UUID, seconds: Int) =
        perfettolab.Json.sha256(encodeBounded(session,seconds,30,8 shl 20))

    private fun encodeBounded(session: UUID, requestedSeconds: Int, qualifiedSeconds: Int, limit: Int, mask: Int = 0, diagnosticV2: Boolean = false): ByteArray {
        require(requestedSeconds in durations) { "Unknown scheduling capture duration" }
        require(requestedSeconds <= qualifiedSeconds) { "Requested duration exceeds the qualified recording envelope" }
        return message {
            bytes(1, message { number(1, 1024); number(4, 1) })
            if (diagnosticV2) {
                // Separate process metadata from bursts of graphics and scheduling events.
                bytes(1, message { number(1,256); number(4,1) })
                bytes(21, message { number(1,5000) }) // WP1 incremental state refresh
            }
            source("linux.ftrace", 100, message {
                text(1, "sched/sched_switch"); text(1, "sched/sched_waking"); text(1, "task/task_newtask")
                if (mask != 0) {
                    text(1, "task/task_rename")
                    text(2, "gfx")
                    number(11, 100)
                }
            })
            source("linux.process_stats", 103, message {
                number(2, 1)
                if (mask != 0) number(3, 1)
                if (diagnosticV2) number(4,5000) // low-rate status counters
            }, if (diagnosticV2) 1 else 0)
            if (mask and FRAME != 0) plain("android.surfaceflinger.frame")
            if (mask and TIMELINE != 0) plain("android.surfaceflinger.frametimeline")
            if (mask and MEMORY != 0) source("linux.sys_stats",104,message {
                number(1,1000); number(2,3) // MemAvailable only, 1 Hz
            })
            if (mask != 0) number(13, 1000) // periodic producer flush
            number(3, requestedSeconds * 1000)
            number(8, 1); number(9, if (mask == 0) 1000 else 250); number(10, limit)
            text(22, session.toString())
        }
    }

    private fun message(fill: Wire.() -> Unit) = Wire().apply(fill).toByteArray()
    private class Wire : ByteArrayOutputStream() {
        private fun varint(value: Int) {
            var rest = value
            while (rest >= 128) { write((rest and 127) or 128); rest = rest ushr 7 }
            write(rest)
        }
        fun number(field: Int, value: Int) { varint(field shl 3); varint(value) }
        fun bytes(field: Int, value: ByteArray) { varint((field shl 3) or 2); varint(value.size); write(value) }
        fun text(field: Int, value: String) = bytes(field, value.toByteArray(Charsets.UTF_8))
        fun plain(name: String) = bytes(2, message { bytes(1, message { text(1,name); number(2,0) }) })
        fun source(name: String, extension: Int, config: ByteArray, buffer: Int = 0) =
            bytes(2, message { bytes(1, message { text(1, name); number(2, buffer); bytes(extension, config) }) })
    }
}
