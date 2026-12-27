package org.perfettolab.foundation

import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class TraceSnapshotTest {
    @Test fun shortReadsHashExactlyTheDeliveredBytes() {
        val out = ByteArrayOutputStream()
        val digest = TraceInput.copyDigest(3, out) { offset, bytes, _ ->
            bytes[0] = "abc"[offset.toInt()].code.toByte()
            1
        }
        assertArrayEquals("abc".toByteArray(), out.toByteArray())
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", digest)
    }

    @Test(expected = IllegalStateException::class)
    fun earlyEndFailsBeforeIngestion() {
        TraceInput.copyDigest(10, ByteArrayOutputStream()) { _, _, _ -> 0 }
    }
}
