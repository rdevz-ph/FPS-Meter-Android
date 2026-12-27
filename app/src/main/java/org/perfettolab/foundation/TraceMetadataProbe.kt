package org.perfettolab.foundation

/** Aggregate-only comparison with SQL. No raw strings or inferred identities leave this reader. */
internal class TraceMetadataProbe(
    private val size: Long,
    target: String,
    private val read: (Long,ByteArray,Int) -> Int
) {
    private val buffer = ByteArray(65536)
    private val expected = target.toByteArray()
    private var offset = -1L
    private var available = 0
    private var pos = 0L
    private var budget = 4_000_000
    private var trees = 0
    private var stats = 0
    private var hits = 0
    private var compressed = false
    private val sizes = LongArray(77)
    private var compactBytes = 0L
    private var missingBufferId = 0
    private var otherTypes = 0
    private var presentFences = 0

    private fun byte(end: Long): Int {
        require(pos < end)
        if (pos !in offset until offset + available) {
            offset = pos
            val count = minOf(size-pos,buffer.size.toLong()).toInt()
            available = read(offset,buffer,count)
            require(available in 1..count)
        }
        return buffer[(pos++ - offset).toInt()].toInt() and 255
    }

    private fun number(end: Long): Long {
        var result = 0L
        for (shift in 0..63 step 7) {
            val b = byte(end)
            require(shift < 63 || b <= 1)
            result = result or ((b and 127).toLong() shl shift)
            if (b < 128) return result
        }
        error("Invalid varint")
    }

    private inline fun fields(end: Long, scalar: (Int,Long)->Unit = { _,_ -> }, block: (Int,Long)->Unit) {
        while (pos < end) {
            require(--budget >= 0)
            val tag = number(end)
            require(tag in 8..4294967295L)
            val length = when (tag.toInt() and 7) {
                0 -> { scalar((tag ushr 3).toInt(),number(end)); continue }
                1 -> 8L
                2 -> number(end)
                5 -> 4L
                else -> error("Unsupported wire type")
            }
            require(length in 0..end-pos)
            val next = pos + length
            if ((tag.toInt() and 7) == 2) block((tag ushr 3).toInt(),next)
            pos = next
        }
    }

    private fun process(end: Long) {
        var first = true
        fields(end) { id, next ->
            if (id == 3 && first) {
                first = false
                if (next-pos >= expected.size) {
                    val matches = expected.all { byte(next) == (it.toInt() and 255) }
                    if (matches && (pos == next || byte(next) == 58)) hits++
                }
            }
        }
    }

    // Mirror the two v59.1 BufferEvent counter branches on raw input.
    // A parser may drop a packet before reaching them, so these are comparison counts.
    private fun graphics(end: Long) {
        fields(end) { key, limit ->
            if (key == 1) {
                var hasId = false
                var type = 0L
                fields(limit, { field, value ->
                    if (field == 5) hasId = true
                    if (field == 2) type = value
                }) { _,_ -> }
                if (!hasId) missingBufferId++
                else if (type != 1L && type != 2L && type != 4L && type != 5L) {
                    otherTypes++
                    if (type == 8L) presentFences++
                }
            }
        }
    }

    private fun packet(end: Long) {
        fields(end) { id, next ->
            if (id in sizes.indices) sizes[id] += next-pos
            when (id) {
                1 -> fields(next) { field, limit -> if (field == 4) compactBytes += limit-pos }
                57 -> graphics(next)
                2 -> {
                    trees++
                    fields(next) { field, rowEnd -> if (field == 1) process(rowEnd) }
                }
                9 -> stats++
                50,133 -> compressed = true
            }
        }
    }

    /** Validate packet boundaries in the small uncompressed qualification profile.
     * Coverage and semantic validity are assessed separately by Trace Processor. */
    fun verifyPacketFraming() {
        var populated = false
        while (pos < size) {
            require(--budget >= 0 && number(size) == 10L) { "Unexpected Trace field" }
            val length = number(size)
            require(length in 0..size-pos) { "Truncated trace packet" }
            if (length > 0) {
                fields(pos + length) { _,_ -> }
                populated = true
            }
        }
        require(populated) { "Trace has no populated packets" }
    }

    fun inspect(): String = try {
        require(size in 1..ProcessingSafety.EXPANDED_TRACE_BYTES && expected.isNotEmpty())
        fields(size) { id, next -> if (id == 1) packet(next) else error("Unknown trace format") }
        if (compressed) "Compressed packets present, raw attribution unassessed"
        else "Raw process trees=$trees, target cmdline records=$hits, process stats packets=$stats. " +
            "Payload bytes: ftrace=${sizes[1]} (compact subset=$compactBytes), process tree=${sizes[2]}, " +
            "process stats=${sizes[9]}, system stats=${sizes[7]}, graphics=${sizes[57]}, timeline=${sizes[76]}. " +
            "Raw graphics events: missing buffer ID=$missingBufferId, other types=$otherTypes " +
            "(including $presentFences present fences). Counts include all targets except the cmdline match."
    } catch (_: Exception) {
        "Raw metadata check unavailable or input outside reader bounds"
    }
}
