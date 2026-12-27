package org.perfettolab.foundation

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class ExportAttemptTest {
    @Test fun cancellationAcrossTraceReceiptReportAndFinalization() {
        for (stop in 1..10) {
            val operation = ExportAttempt()
            val source = ByteArray(67000) { it.toByte() }
            val original = source.copyOf()
            var stage = 0
            var deleted = 0
            val failure = runCatching {
                operation.run({ deleted++; ExportCleanup.REMOVED }) {
                    writeBundle(ByteArrayOutputStream(), "original", listOf("receipt" to byteArrayOf(1), "report" to source), {
                        if (++stage == stop) operation.cancel()
                        operation.checkpoint()
                    }) {
                        it.write(source)
                        if (++stage == stop) operation.cancel()
                        operation.checkpoint()
                    }
                    if (++stage == stop) operation.cancel()
                }
            }.exceptionOrNull()
            assertTrue("stage $stop", failure?.message?.contains("cancelled") == true)
            assertEquals(1, deleted)
            assertArrayEquals(original, source)
        }
    }

    @Test fun cancellationDuringReadbackOrImmediatelyBeforeCommitCannotPublish() {
        for (provider in 0..2) {
            val op = ExportAttempt()
            val stopped = runCatching {
                op.run({ if (provider == 0) error("denied") else ExportCleanup.REFUSED }) {
                    op.cancel()
                    if (provider == 1) op.checkpoint()
                    "verified"
                }
            }.exceptionOrNull()
            assertTrue(stopped?.message?.contains("may remain") == true)
        }
    }

    @Test fun priorExportSurvivesLaterFailureAndLateCancellation() {
        val op = ExportAttempt()
        val destination = ByteArrayOutputStream()
        var deleted = false
        op.run({ deleted = true; ExportCleanup.REMOVED }) {
            writeBundle(destination, "trace", listOf("receipt.json" to byteArrayOf(9)), op::checkpoint) { it.write(8) }
        }
        assertFalse(op.cancel())
        assertTrue(runCatching { ExportAttempt().run({ ExportCleanup.REFUSED }) { error("checksum mismatch") } }.isFailure)
        assertFalse(deleted)
        ZipInputStream(destination.toByteArray().inputStream()).use {
            assertEquals("trace", it.nextEntry.name)
            assertEquals(8, it.read())
            assertEquals("receipt.json", it.nextEntry.name)
            assertEquals(9, it.read())
        }
    }

    @Test fun cleanupRequiresSystemProviderAndExactName() {
        val name = "perfetto-recording-unique-token.pftrace.gz"
        val downloads = "com.android.providers.downloads.documents"
        assertTrue(canRemoveExportDocument(downloads, name, name))
        assertTrue(canRemoveExportDocument("com.android.externalstorage.documents", name, name))
        assertFalse(canRemoveExportDocument("unverified.provider", name, name))
        assertFalse(canRemoveExportDocument(downloads, null, name))
        assertFalse(canRemoveExportDocument(downloads, "copy-$name", name))
    }

    @Test fun cleanupReportsTheActualSafetyGate() {
        for (outcome in ExportCleanup.entries) {
            val attempt = ExportAttempt()
            val failure = runCatching {
                attempt.run({ outcome }) { check(attempt.cancel()); attempt.checkpoint() }
            }.exceptionOrNull()
            assertTrue(failure?.message?.contains(outcome.detail) == true)
        }
    }

    @Test fun cancelledBeforeDispatchCannotPublish() {
        val op = ExportAttempt()
        assertTrue(op.cancel())
        var wrote = false
        assertTrue(runCatching { op.run({ ExportCleanup.NOT_OPENED }) { wrote = true } }.isFailure)
        assertFalse(wrote)
    }
}
