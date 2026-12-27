package org.perfettolab.foundation

import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

internal object TraceGzip {
    private const val BUFFER_SIZE = 64 * 1024

    fun encoder(output: OutputStream): OutputStream =
        object : GZIPOutputStream(output, BUFFER_SIZE) {
            init { def.setLevel(Deflater.BEST_SPEED) }
        }

    // Conservative allowance for deflate block expansion and container overhead.
    fun outputLimit(bytes: Long): Long = bytes + bytes / 100 + BUFFER_SIZE

    fun verify(input: InputStream, bytes: Long, sha256: String, cancelled: () -> Unit) {
        require(bytes in 1..ProcessingSafety.EXPANDED_TRACE_BYTES)
        val capped = object : FilterInputStream(input) {
            private var remaining = outputLimit(bytes)

            override fun read(): Int {
                cancelled()
                if (remaining == 0L) {
                    check(super.read() == -1) { "Compressed document exceeds its size limit." }
                    return -1
                }
                return super.read().also { if (it >= 0) remaining-- }
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                cancelled()
                if (length == 0) return 0
                if (remaining == 0L) return read()
                val count = super.read(buffer, offset, minOf(length.toLong(), remaining).toInt())
                if (count > 0) remaining -= count
                return count
            }
        }
        GZIPInputStream(capped, BUFFER_SIZE).use { decoded ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(BUFFER_SIZE)
            var remaining = bytes
            while (remaining > 0) {
                cancelled()
                val count = decoded.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                check(count > 0) { "Compressed trace ended before the expected size." }
                digest.update(buffer, 0, count)
                remaining -= count
            }
            check(decoded.read() == -1 && digest.digest().joinToString("") { "%02x".format(it) } == sha256) {
                "Decompressed size or SHA-256 differs from the recording receipt."
            }
        }
    }
}
