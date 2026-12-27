package org.perfettolab.foundation

import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest

/** Expected identity supplied by an internal capture owner after finalization. */
internal data class CaptureIdentity(val attempt: String, val bytes: Long, val sha256: String) {
    init {
        require(java.util.UUID.fromString(attempt).toString() == attempt)
        require(bytes in 1..ProcessingSafety.EXPANDED_TRACE_BYTES && sha256.matches(Regex("[a-f0-9]{64}")))
    }
    fun verify(size: Long, digest: String) {
        require(bytes == size && sha256 == digest) { "Capture does not match the admitted processing snapshot" }
    }
}

internal object TraceInput {
    /** The parser receives only this private read-only descriptor. Unlink before writing
     * any trace bytes so process death at any later point releases the snapshot. */
    fun ingestSnapshot(source: ParcelFileDescriptor, directory: File, expected: Long, limit: Long,
                       ingest: (ParcelFileDescriptor, String) -> Unit): String {
        check(size(source, limit, "Snapshot") == expected)
        check(directory.usableSpace >= expected + 32L * 1024 * 1024) { "Insufficient trace staging space" }
        val path = File.createTempFile("diagnostic-input-", ".tmp", directory)
        try {
            return ParcelFileDescriptor.open(path, ParcelFileDescriptor.MODE_READ_ONLY).use { reader ->
                val digest = path.outputStream().use { out ->
                    check(path.delete()) { "Could not unlink private trace staging file" }
                    copyDigest(expected, out) { offset, buffer, count ->
                        Os.pread(source.fileDescriptor, buffer, 0, count, offset)
                    }
                }
                check(size(source, limit, "Source after copy") == expected)
                check(size(reader, limit, "Private snapshot") == expected)
                ingest(reader, digest)
                digest
            }
        } finally {
            if (path.exists()) path.delete()
        }
    }

    internal fun copyDigest(size: Long, out: OutputStream, read: (Long, ByteArray, Int) -> Int): String {
        require(size in 1..ProcessingSafety.EXPANDED_TRACE_BYTES)
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(65536)
        var offset = 0L
        var gzipPrefix = false
        while (offset < size) {
            val count = minOf(size - offset, buffer.size.toLong()).toInt()
            val n = read(offset, buffer, count)
            check(n in 1..count) { "Incomplete trace snapshot" }
            if (offset == 0L) gzipPrefix = buffer[0] == 0x1f.toByte()
            if (gzipPrefix && offset < 2 && offset + n >= 2) {
                check(buffer[(1 - offset).toInt()] != 0x8b.toByte()) {
                    "Compressed trace archives require local unpacking before analysis."
                }
            }
            out.write(buffer, 0, n)
            digest.update(buffer, 0, n)
            offset += n
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
    fun validateSize(size: Long, limit: Long, stage: String): Long {
        require(size > 0) { "$stage: file size unavailable or empty (size=$size bytes)" }
        require(size <= limit) { "$stage: file size $size bytes exceeds limit $limit bytes" }
        return size
    }
    fun size(fd: ParcelFileDescriptor, limit: Long, stage: String): Long {
        val stat=try { Os.fstat(fd.fileDescriptor) } catch(e: ErrnoException) { error("$stage: descriptor fstat failed (errno=${e.errno})") }
        check(OsConstants.S_ISREG(stat.st_mode)) { "$stage: descriptor is not a seekable regular file" }
        return validateSize(stat.st_size,limit,stage)
    }
}
