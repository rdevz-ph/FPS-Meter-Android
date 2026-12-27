package org.perfettolab.foundation

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile

class WorkerReleaseTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun completedAttemptRequiresAccessibleExistingLock() {
        val lock = File(folder.root, "processing-worker.lock")
        assertFalse(WorkerRelease.observed(lock, true))
        assertFalse(lock.exists())
        assertFalse(WorkerRelease.observed(folder.root, true))
        assertTrue(WorkerRelease.observed(lock, false))
        assertTrue(WorkerRelease.observed(lock, true))
    }

    @Test fun heldLockWithholdsReleaseUntilOwnerLetsGo() {
        val lock = folder.newFile()
        RandomAccessFile(lock, "rw").use { file ->
            file.channel.lock().use {
                assertFalse(WorkerRelease.observed(lock, true))
            }
        }
        assertTrue(WorkerRelease.observed(lock, true))
    }
}
