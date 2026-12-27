package org.perfettolab.foundation

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.channels.OverlappingFileLockException

internal object WorkerRelease {
    /** Called after matching Binder death while the durable attempt gate is held. */
    fun observed(lock: File, requireExisting: Boolean): Boolean {
        if (requireExisting && !lock.isFile) return false
        return try {
            RandomAccessFile(lock, "rw").use { file ->
                file.channel.tryLock()?.use { true } ?: false
            }
        } catch (_: IOException) {
            false
        } catch (_: OverlappingFileLockException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
