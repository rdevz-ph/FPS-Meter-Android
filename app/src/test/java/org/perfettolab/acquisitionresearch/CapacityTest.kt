package org.perfettolab.acquisitionresearch

import com.rdevzph.fpsmeter.capability.SchedulingCaptureConfig
import org.perfettolab.foundation.TraceMetadataProbe
import org.junit.Assert.*
import org.junit.Test

class CapacityTest {
    @Test fun profileAndSinkBounds() {
        val config = SchedulingCaptureConfig
        for ((seconds, light, diagnostic) in listOf(Triple(5,8388608,16777216),
            Triple(30,16777216,83886080),Triple(60,33554432,120000000))) {
            assertEquals(light,config.capacity(seconds,false))
            assertEquals(diagnostic,config.capacity(seconds,true))
            val cap = diagnostic.toLong()
            RecorderProof.validateSink(seconds,cap,cap-1,true)
            assertThrows(IllegalStateException::class.java) { RecorderProof.validateSink(seconds,cap,cap,true) }
            assertThrows(IllegalStateException::class.java) { RecorderProof.validateSink(seconds,cap,cap-1,false) }
            assertTrue(RecorderProof.retainable(127,0,1,true,seconds,5000,cap-1,0,true))
            assertFalse(RecorderProof.retainable(127,0,1,true,seconds,5000,cap,0,true))
        }
    }
    @Test fun earlyTerminationIsNotProofOfCause() {
        for ((ms,bytes) in listOf(9432L to 16763363L,8392L to 16771987L)) {
            assertTrue(RecorderProof.endReason(0,ms,30000,bytes,16777216).contains("likely"))
            assertTrue(RecorderProof.endReason(0,ms,30000,bytes,83886080).contains("unconfirmed"))
            assertEquals(RecorderProof.reason(9),RecorderProof.endReason(9,ms,30000,bytes,16777216))
        }
    }
    private fun message(tag: Int, body: ByteArray) = byteArrayOf(tag.toByte(),body.size.toByte()) + body
    private fun tree(pkg: String) = message(10,message(18,message(10,message(26,pkg.toByteArray()))))
    private fun scan(bytes: ByteArray) = TraceMetadataProbe(bytes.size.toLong(),"test.pkg") { at,out,n ->
        val len = minOf(n,3)
        bytes.copyInto(out,0,at.toInt(),at.toInt()+len)
        len
    }.inspect()
    @Test fun graphicsAndCompactCountsAreIndependentOfTarget() {
        val graphic = message(10, byteArrayOf(0xca.toByte(),3,10,10,4,16,8,40,1,10,2,16,3))
        val bundle = message(10,message(10,message(34,byteArrayOf(8,1))))
        val result = scan(graphic + bundle)
        assertTrue(result.contains("graphics=10"))
        assertTrue(result.contains("missing buffer ID=1, other types=1 (including 1 present fences)"))
        assertTrue(result.contains("ftrace=4 (compact subset=2)"))
        assertTrue(result.contains("target cmdline records=0"))
    }
    @Test fun onlyExactAndChildCmdlinesCount() {
        val data = tree("test.pkg") + tree("test.pkg:worker") + tree("test.pkg.other") + message(10,message(74,byteArrayOf()))
        assertTrue(scan(data).startsWith("Raw process trees=3, target cmdline records=2, process stats packets=1"))
        assertTrue(scan(data.copyOf(data.size-1)).contains("unavailable"))
        assertTrue(scan(byteArrayOf(10,3,0x92.toByte(),3,0)).contains("unassessed"))
        assertTrue(scan(byteArrayOf(10,127)).contains("unavailable"))
    }
}
