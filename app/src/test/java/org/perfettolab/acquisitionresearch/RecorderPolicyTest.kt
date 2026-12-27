package org.perfettolab.acquisitionresearch

import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.perfettolab.foundation.*
import perfettolab.Json

class RecorderPolicyTest {
    @Test fun projectedReserveStopHasMeasurementsAndRetainsOnlyReleasedNonCancelledOutput() {
        val pressure = GameplayPressure(128L shl 20,true)
        for (i in 0..4) assertEquals(0,pressure.observe(1000L+i*200,0L,(300L-20*i) shl 20))
        assertEquals(9,pressure.observe(2000,0,200L shl 20))
        assertTrue(pressure.summary().contains("horizon_ms=2000"))
        assertTrue(RecorderProof.retainable(127,9,4,true,30,24907,9082632,0))
        assertFalse(RecorderProof.complete(127,9,4,true,30,24907,9082632))
        assertFalse(RecorderProof.retainable(127,1,4,true,30,24907,9082632,0))
        assertFalse(RecorderProof.retainable(111,9,4,true,30,24907,9082632,0))
        assertFalse(RecorderProof.retainable(127,9,4,true,30,24907,9082632,1))
        assertTrue(CaptureProfile.select(60,true,true).requiresPressure())
        assertThrows(IllegalArgumentException::class.java) { CaptureProfile.select(60,false,false) }
        RecorderProof.validateSink(60,33554432,24000000)
    }

    @get:Rule val temp = TemporaryFolder()

    @Test fun debugOnlyRecordingBoundariesAndStaleMonitor() {
        for (seconds in listOf(5,30)) {
            assertThrows(SecurityException::class.java) { CaptureProfile.select(seconds,true,false) }
            val reference = CaptureProfile.select(seconds,false,true)
            assertEquals(512L shl 20,reference.startBytes())
            assertEquals(384L shl 20,reference.stopBytes())
            val d = CaptureProfile.select(seconds,true,true)
            assertEquals(256L shl 20,d.startBytes())
            assertEquals(128L shl 20,d.stopBytes())
            for (available in listOf(354807808L,414027776L)) {
                assertNotEquals(0,ConsumerPortRecording.memoryStop(available,0,true,reference))
                assertEquals(0,ConsumerPortRecording.memoryStop(available,0,true,d))
            }
            assertEquals(5,ConsumerPortRecording.memoryStop(d.startBytes()-1,0,true,d))
            assertEquals(0,ConsumerPortRecording.memoryStop(d.startBytes(),0,true,d))
            assertEquals(2,ConsumerPortRecording.memoryStop(d.stopBytes(),0,false,d))
            assertEquals(0,ConsumerPortRecording.memoryStop(d.stopBytes()+1,0,false,d))
            assertEquals(3,ConsumerPortRecording.memoryStop(d.startBytes(),550,false,d))
        }
    }

    @Test fun sealedCapacityIsNotPayloadLength() {
        RecorderProof.validateSink(5,8388608,409021)
        RecorderProof.validateSink(30,16777216,8385574)
        assertFalse(RecorderProof.complete(127,0,1,true,30,29335,8385574))
        for (bad in listOf(0L,8388608L,8388609L))
            assertThrows(IllegalStateException::class.java) { RecorderProof.validateSink(5,8388608,bad) }
        assertThrows(IllegalStateException::class.java) { RecorderProof.validateSink(30,8388608,409021) }
    }

    @Test fun independentModesAndRetainedInputAfterRecreation() {
        assertFalse(ManagedAction.RECORD.analyzes)
        assertFalse(ManagedAction.ANALYZE_RETAINED.records)
        assertTrue(ManagedAction.RECORD_AND_ANALYZE.analyzes && ManagedAction.RECORD_AND_ANALYZE.records)
        val id = UUID.randomUUID().toString()
        val payload = byteArrayOf(4,3,2,1)
        val d = CaptureProfile.D_SUSTAINED
        val target = "com.example.unfamiliar"
        val receipt = mapOf("attempt" to id,"sha256" to Json.sha256(payload),"bytes" to "4",
            "duration_ms" to "30000","capture_ms" to "30004","requestedSeconds" to "30",
            "route" to "shizuku-shell-2000","binderExit" to true,"flags" to "127","session" to "3",
            "target" to target,"start_limit" to d.startBytes().toString(),"stop_limit" to d.stopBytes().toString(),
            "configuration" to "D","capacity" to "16777216","digest" to Json.sha256(d.config(id)))
        val file = temp.newFile("$id.pftrace")
        file.writeBytes(payload)
        val selector = temp.newFile("receipt.json")
        selector.writeBytes(Json.canonical(receipt))
        assertThrows(IllegalStateException::class.java) { ManagedRecorder.replaceable(temp.root,false) }
        assertArrayEquals(payload,file.readBytes())
        val (identity,app) = ManagedRecorder.readSaved(temp.root)
        assertEquals(identity,ManagedRecorder.replaceable(temp.root,true))
        assertEquals(target,app)
        assertEquals(id,identity.attempt)
        identity.verify(4,Json.sha256(file.readBytes()))
        assertTrue(ProcessingSafety.requiredPreflight(MemoryConfiguration.D)>400*1024)
        assertEquals(identity,ManagedRecorder.readSaved(temp.root).first)
        val diagnostic = receipt + mapOf("source_mask_v1" to "15","digest" to Json.sha256(com.rdevzph.fpsmeter.capability.SchedulingCaptureConfig.previous(UUID.fromString(id),30,15)),
            "stop" to "0","errno" to "0","incomplete" to false)
        selector.writeBytes(Json.canonical(diagnostic))
        assertEquals(id,ManagedRecorder.readSaved(temp.root).first.attempt)
        selector.writeBytes(Json.canonical(diagnostic + ("source_mask_v1" to "1")))
        assertThrows(IllegalArgumentException::class.java) { ManagedRecorder.readSaved(temp.root) }
        file.writeBytes(byteArrayOf(1,2,3,4))
        assertThrows(IllegalArgumentException::class.java) { identity.verify(4,Json.sha256(file.readBytes())) }
        selector.writeBytes(Json.canonical(receipt + ("binderExit" to false)))
        assertThrows(IllegalArgumentException::class.java) { ManagedRecorder.readSaved(temp.root) }
    }
}
