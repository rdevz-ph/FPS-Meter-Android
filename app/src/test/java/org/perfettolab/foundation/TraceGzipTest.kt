package org.perfettolab.foundation

import org.junit.Assert.assertThrows
import org.junit.Test
import perfettolab.Json
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.random.Random

class TraceGzipTest {
    private val raw = Random(20).nextBytes(200_003)
    private val compressed = ByteArrayOutputStream().also { bytes ->
        TraceGzip.encoder(bytes).use { it.write(raw) }
    }.toByteArray()

    @Test fun verifiesIncompressibleTraceAcrossBufferBoundaries() {
        check(compressed.size <= TraceGzip.outputLimit(raw.size.toLong()))
        TraceGzip.verify(compressed.inputStream(), raw.size.toLong(), Json.sha256(raw)) {}
    }

    @Test fun rejectsTruncatedTrailerAndWrongDigest() {
        assertThrows(IOException::class.java) {
            TraceGzip.verify(compressed.copyOf(compressed.size - 3).inputStream(), raw.size.toLong(), Json.sha256(raw)) {}
        }
        assertThrows(IllegalStateException::class.java) {
            TraceGzip.verify(compressed.inputStream(), raw.size.toLong(), "0".repeat(64)) {}
        }
    }

    @Test fun refusesDecodedBytesAboveReceiptAndHonorsCancellation() {
        val excess = ByteArrayOutputStream().also { bytes ->
            TraceGzip.encoder(bytes).use { it.write(ByteArray(128 * 1024)) }
        }.toByteArray()
        assertThrows(IllegalStateException::class.java) {
            TraceGzip.verify(excess.inputStream(), 16, "0".repeat(64)) {}
        }
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            TraceGzip.verify(compressed.inputStream(), raw.size.toLong(), Json.sha256(raw)) {
                throw java.util.concurrent.CancellationException()
            }
        }
    }

    @Test fun blocksGzipAtTheAnalysisSnapshotEvenWithSplitHeader() {
        assertThrows(IllegalStateException::class.java) {
            TraceInput.copyDigest(compressed.size.toLong(), ByteArrayOutputStream()) { offset, buffer, _ ->
                buffer[0] = compressed[offset.toInt()]
                1
            }
        }
    }
}
