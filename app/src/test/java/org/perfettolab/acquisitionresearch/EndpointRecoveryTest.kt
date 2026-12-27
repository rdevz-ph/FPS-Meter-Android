package org.perfettolab.acquisitionresearch

import org.junit.Assert.*
import org.junit.Test
import org.perfettolab.acquisitionresearch.LifecycleQualification.EndpointReview.*

class EndpointRecoveryTest {
    private val q = LifecycleQualification
    private val b = LifecycleStrategy.CONNECTION
    // Reconstructed from owner summary and the Witness predicates, not a captured wire transcript.
    private val owner = longArrayOf(235,11,0,0,5012,2552729,3,1,1,1,1048576,0,
        0,0,0,-1,-4,-1,0, 0,1,1,-1,0,1,1, 0,1,0,-1,0,1,1, 0,0,0,-1,-4,-1,0)
    private val other = longArrayOf(0,96,0,1,0,-1,-4,0,0,0,0,-1,-4,0)
    private fun review(v: LongArray? = owner, w: LongArray? = other) =
        q.reviewEndpoints(b,false,v,w,true,true,true)
    private fun clears(v: LongArray?) = q.canClear(b,v,false,true,true,true)

    @Test fun capabilitySelectionRequiresOmittedVisibilityAndAllMethods() {
        val probe = longArrayOf(0,0,140,1000,0,127,0,10,0,1,-1)
        assertTrue(ExperimentGQualification.supportsTrial(probe))
        for (bit in 0..6) assertFalse(ExperimentGQualification.supportsTrial(
            probe.clone().apply { this[5] = 127L xor (1L shl bit) }))
        probe[9] = 3
        probe[10] = 0
        assertFalse(ExperimentGQualification.supportsTrial(probe))
        assertTrue(ExperimentGQualification.qualifies(probe))
    }

    @Test fun retainedEnvelopeRejectsMissingOrContradictoryEvidence() {
        for (cancel in listOf(false,true)) {
            val rows = owner.clone()
            if (cancel) {
                rows[0]=239
                rows[3]=11
                rows[4]=224
                rows[5]=56885
            }
            val request = LifecycleQualification.Request("attempt","epoch",b,cancel,"wire")
            val fields = mapOf<String,Any>("attempt" to "attempt","epoch" to "epoch","scripted" to cancel,
                "strategy" to 1,"configuration" to "wire","digest" to "wire","ownership" to RetainedB2.STRATEGY,
                "version" to 2,"preDispatch" to false,"phase" to "NATIVE_RETURNED","ambiguous" to true,
                "profile" to 0,"encoded_mask" to 0,"duration_ms" to 5000,"peerStable" to true,"peer" to "shell",
                "start_limit" to 536870912L,"stop_limit" to 402653184L,"start_available_bytes" to 536870912L,
                "flags" to rows[0].toInt(),"errno" to 0,"stop" to rows[3].toInt(),"capture_ms" to rows[4],
                "bytes" to rows[5],"phases" to rows,"observer" to other)
            fun accepts(data: Map<String,Any>,live: Boolean = true,dead: Boolean = false) =
                runCatching { RetainedB2.verifyResponse(data,request,live,dead) }.isSuccess
            assertTrue(accepts(fields))
            assertFalse(accepts(fields,false))
            assertFalse(accepts(fields,true,true))
            for (key in fields.keys) assertFalse(key,accepts(fields-key))
            for (key in listOf("phases","observer")) {
                val array = fields[key] as LongArray
                for (i in array.indices) assertFalse("$key $i",accepts(fields+(key to array.clone().apply { this[i]++ })))
            }
            assertFalse(accepts(fields+("failure" to "interrupted")))
            assertFalse(accepts(fields+("ownership" to "exact-v1")))
        }
    }

    @Test fun retainedReceiptRoundTripAndSameBootReadmission() {
        val uuid = java.util.UUID.randomUUID()
        val id = uuid.toString()
        val digest = ConsumerPortRecording.digest(CaptureProfile.C_MINIMAL.config(id))
        val origin = org.perfettolab.foundation.CaptureIdentity(id,owner[5],"a".repeat(64))
        val fields = mapOf("attempt" to id,"epoch" to "test","digest" to digest,"peer" to "peer",
            "peerStable" to true,"binderExit" to true,"route" to "shizuku-shell-2000","boot" to "71",
            "owner_rows" to owner.joinToString(","),"observer_rows" to other.joinToString(","),
            "ownership" to RetainedB2.STRATEGY,"bytes" to origin.bytes.toString(),"sha256" to origin.sha256,
            "requestedSeconds" to "5","capture_ms" to "5012","duration_ms" to "5000","configuration" to "C",
            "capacity" to "8388608","requested_profile" to "LIGHT","source_mask_v1" to "0",
            "target" to "com.example.target","wire_revision" to "2","flags" to "235","stop" to "0",
            "errno" to "0","journal_retired" to true,"incomplete" to false,"start_limit" to "536870912",
            "stop_limit" to "402653184","termination" to RecorderProof.endReason(0,5012,5000,owner[5],8388608))
        val dir = java.nio.file.Files.createTempDirectory("retained").toFile()
        try {
            val fence = RecorderFence(dir,{71},{})
            val claim = fence.claim(71,id,digest)
            assertTrue(claim.retire(true) {
                java.io.RandomAccessFile(java.io.File(dir,"$id.pftrace"),"rw").use { it.setLength(origin.bytes) }
                java.io.File(dir,"receipt.json").writeBytes(perfettolab.Json.canonical(fields))
            })
            assertEquals(origin,ManagedRecorder.readSaved(dir).first)
            val next = fence.claim(71,java.util.UUID.randomUUID().toString(),"cancel")
            assertTrue(next.retire(true))
            assertEquals(origin,ManagedRecorder.readSaved(dir).first)
            for (key in fields.keys) assertTrue(key,runCatching {
                org.perfettolab.foundation.EvidencePublication.verifyRecorder(fields-key,origin)
            }.isFailure)
        } finally { dir.deleteRecursively() }
    }

    @Test fun stagedPacketStreamRejectsTruncationSubstitutionAndCancellation() {
        val file = java.io.File.createTempFile("framing",".pftrace")
        val packet = byteArrayOf(10,6,10,4,1,2,3,4)
        val blob = ByteArray(92000) { packet[it % packet.size] }
        fun validate(bytes: ByteArray, hash: String = perfettolab.Json.sha256(bytes), cancel: Boolean = false) {
            file.writeBytes(bytes)
            val id = org.perfettolab.foundation.CaptureIdentity(java.util.UUID.randomUUID().toString(),bytes.size.toLong(),hash)
            RetainedB2.verifyStaged(file,id) { cancel }
        }
        try {
            validate(blob)
            validate(byteArrayOf(10,0x82.toByte(),0,8,1))
            assertTrue(runCatching { validate(blob.copyOf(blob.size-1)) }.isFailure)
            assertTrue(runCatching { validate(blob,"0".repeat(64)) }.isFailure)
            assertTrue(runCatching { validate(blob,cancel=true) }.isFailure)
            assertTrue(runCatching { validate(byteArrayOf(10,0)) }.isFailure)
            assertTrue(runCatching { validate(byteArrayOf(10,2,10,5)) }.isFailure)
        } finally { file.delete() }
    }

    @Test fun diagnosticContractBindsEveryRequestedProducerAndBothBuffers() {
        for (mask in 1..15 step 2) {
            val rows=owner.clone().apply {
                this[4]=30018
                this[6]=3L or ((mask and 14).toLong() shl 1)
                this[9]=2
                this[11]=262144
                this[25]=2
                this[32]=2
            }
            RetainedB2.verifyRows(rows,other,false,30,mask)
            for (i in listOf(6,9,10,11,25,32)) {
                assertFalse(q.matchingLegacyRows(false,rows.clone().apply { this[i]-- },30,mask))
            }
            assertFalse(q.matchingLegacyRows(false,rows,60,mask))
            assertFalse(q.matchingLegacyRows(false,rows,30,0))
            assertFalse(q.matchingLegacyRows(false,rows.clone().apply { this[5]=83886080 },30,mask))
            assertFalse(q.matchingLegacyRows(false,rows.clone().apply { this[4]=29999 },30,mask))
        }
    }

    @Test fun manualRequiresLocalRequestDisableAndTerminal() {
        val rows=owner.clone().apply { this[0]=239; this[3]=1 }
        RetainedB2.verifyRows(rows,other,false,30,0,true)
        assertFalse(q.matchingLegacyRows(false,rows,30,0,false))
        assertFalse(q.matchingLegacyRows(true,rows,5,0))
        for (bit in listOf(2L,4L,8L,32L,64L,128L)) {
            assertFalse(q.matchingLegacyRows(false,rows.clone().apply { this[0]=239L xor bit },30,0,true))
        }
    }

    @Test fun selectedClaimSupersedesInitialAndSurvivesProcessRecreation() {
        val dir=java.nio.file.Files.createTempDirectory("adaptive").toFile()
        var boot=71
        fun create()=RecorderFence(dir,{boot},{})
        val id=java.util.UUID.randomUUID().toString()
        try {
            val first=create().claim(boot,id,"auto")
            assertTrue(runCatching { first.bindStrategy(java.util.UUID.randomUUID().toString(),"other") }.isFailure)
            val current=first.bindStrategy(id,"auto/b2")
            assertFalse(first.retire(true))
            assertTrue(current.matches())
            assertTrue(runCatching { create().claim(boot,id,"exact") }.isFailure)
            boot++
            assertFalse(current.retire(true))
            assertTrue(create().claim(boot,id,"next").matches())
        } finally { dir.deleteRecursively() }
    }


    @Test fun naturalIsEvidenceOnly() {
        assertEquals(NATURAL_CONTRAST,review())
        assertFalse(clears(owner))
        for (mode in listOf(LifecycleStrategy.CONTROL,LifecycleStrategy.GLOBAL_ZERO))
            assertEquals(INCONCLUSIVE,q.reviewEndpoints(mode,false,owner,other,true,true,true))
    }
    @Test fun syntheticCancellationNeedsBothTerminalAndDisable() {
        val cancel = owner.clone().apply { this[0]=239; this[3]=11; this[4]=194; this[5]=50366 }
        assertEquals(CANCEL_CONTRAST,q.reviewEndpoints(b,true,cancel,other,true,true,true))
        assertFalse(clears(cancel))
        assertEquals(INCONCLUSIVE,review(cancel))
        for (bit in listOf(1L,2L,4L,8L,32L,64L,128L)) {
            val lost = cancel.clone().apply { this[0]=this[0] xor bit }
            assertEquals(INCONCLUSIVE,q.reviewEndpoints(b,true,lost,other,true,true,true))
            assertFalse(clears(lost))
        }
    }
    @Test fun missingReceiptOrContinuity() {
        for (i in 0..2) {
            assertEquals(INCONCLUSIVE,q.reviewEndpoints(b,false,owner,other,i!=0,i!=1,i!=2))
            assertFalse(q.canClear(b,owner,false,i!=0,i!=1,i!=2))
        }
        assertEquals(INCONCLUSIVE,review(null))
        assertFalse(clears(null))
        assertEquals(INCONCLUSIVE,review(owner,null))
    }
    @Test fun zerosAndTruncationAreNotPreDispatchProof() {
        for (size in 0..40) assertFalse(clears(LongArray(size)))
        assertFalse(clears(LongArray(40).apply { this[0]=32 }))
        for (size in owner.indices) assertFalse(clears(owner.copyOf(size)))
        for (size in other.indices) assertEquals(INCONCLUSIVE,review(owner,other.copyOf(size)))
    }
    @Test fun coherentEarlyErrorCanRetireNativeNoSend() {
        val early = LongArray(40).apply {
            this[0]=32; this[1]=3; this[2]=16; this[4]=-1; this[5]=-1
            for (i in 1..3) for (k in 0..5) this[12+7*i+k]=-1
        }
        assertTrue(clears(early))
        for ((i,v) in listOf(0 to 0L,1 to 6L,2 to 0L,4 to 1L,5 to 1L,6 to 3L,7 to 1L,
                8 to 1L,19 to 0L,26 to 0L,33 to 0L))
            assertFalse(clears(early.clone().apply { this[i]=v }))
    }
    @Test fun failedOrContradictoryObservationsNeverQualify() {
        for (i in listOf(16,23,30,37)) for (code in listOf(-1L,-2L,-3L,71L,90L,104L,110L))
            assertEquals(INCONCLUSIVE,review(owner.clone().apply { this[i]=code }))
        for (i in listOf(13,20,27,34,35)) for (value in listOf(-1L,2L))
            assertEquals(INCONCLUSIVE,review(owner.clone().apply { this[i]=value }))
        for (i in other.indices) assertEquals(INCONCLUSIVE,review(owner,other.clone().apply { this[i]++ }))
    }
    @Test fun unresolvedAttemptSurvivesSameBootRestart() {
        val marker="62:lifecycle-1-00000000-0000-4000-8000-000000000001"
        for (boot in listOf(-1,0,61,62)) assertFalse(RecorderJournal.laterBoot(marker,boot))
        assertTrue(RecorderJournal.laterBoot(marker,63))
        assertFalse(RecorderJournal.laterBoot(marker.take(1),62))
    }

    @Test fun sustainedInputsAreMandatoryAndIndependentOfDiagnosticMask() {
        for (bad in listOf("PSI_READ","PSI_FORMAT","MEMINFO_READ","unavailable","timeout",
                "available_bytes=123", "available_bytes=123 full_pressure_us=9999999999999999999")) {
            assertNotEquals("SAMPLE_OK",SyntheticResourceObservation.sustainedStatus(bad))
        }
        assertEquals("SAMPLE_OK",SyntheticResourceObservation.sustainedStatus("available_bytes=987654321 full_pressure_us=0"))
        for (seconds in listOf(5,30)) assertEquals(seconds==30,CaptureProfile.select(seconds,false,true).requiresPressure())
    }

    @Test fun preflightRejectionIsNotAnUnidentifiedReceiptFailure() {
        val request=LifecycleQualification.Request("id","epoch",b,false,"wire")
        val fields=mapOf("attempt" to "id","epoch" to "epoch","strategy" to 1,"configuration" to "wire",
            "preDispatch" to true,"scripted" to false,"phase" to "PREFLIGHT",
            "failure" to "java.io.IOException: Start resource observation unavailable, stale or invalid")
        assertTrue(request.review(fields,true,false).accepted!!.preDispatch)
        val failure=runCatching { RetainedB2.verifyResponse(fields,request,true,false,30,15) }.exceptionOrNull()
        assertEquals("B2_SERVICE_PREFLIGHT SAMPLE_INVALID",failure?.message)
        assertTrue(RetainedB2.inspect(fields,false,15).contains("Owner absent"))
        assertFalse(RetainedB2.inspect(fields+("failure" to "private/path"),false,15).contains("private"))
    }

    @Test fun wireAndServiceEnvelopeAcrossOptionalCombinations() {
        val id="00000000-0000-4000-8000-000000000002"
        for (seconds in listOf(5,30)) for (mask in listOf(0)+(1..15 step 2)) {
            val profile=CaptureProfile.select(seconds,false,true)
            val wire=profile.config(id,mask)
            assertTrue(wire.size in 173..384)
            val digest=perfettolab.Json.sha256(wire)
            val request=LifecycleQualification.Request(id,"epoch",b,false,digest)
            val rows=owner.clone().apply {
                this[4]=seconds*1000L
                this[6]=3L or ((mask and 14).toLong() shl 1)
                if (mask!=0) { this[9]=2; this[11]=262144; this[25]=2; this[32]=2 }
            }
            val fields=mapOf<String,Any>("attempt" to id,"epoch" to "epoch","strategy" to 1,
                "configuration" to digest,"digest" to digest,"scripted" to false,"ownership" to RetainedB2.STRATEGY,
                "version" to 2,"preDispatch" to false,"phase" to "NATIVE_RETURNED","ambiguous" to true,
                "profile" to profile.code,"encoded_mask" to mask,"duration_ms" to seconds*1000,
                "peerStable" to true,"peer" to "shell","start_limit" to 536870912L,"stop_limit" to 402653184L,
                "start_available_bytes" to 536870912L,"flags" to 235,"errno" to 0,"stop" to 0,
                "capture_ms" to rows[4],"bytes" to rows[5],"phases" to rows,"observer" to other)
            fun checkReply(change:Pair<String,Any>)=runCatching {
                RetainedB2.verifyResponse(fields+change,request,true,false,seconds,mask)
            }.exceptionOrNull()?.message
            RetainedB2.verifyResponse(fields,request,true,false,seconds,mask)
            for ((key,value) in mapOf("duration_ms" to 1,"encoded_mask" to -1,"profile" to -1,
                    "ambiguous" to false,"peerStable" to false,"bytes" to 0L)) {
                assertEquals("B2_FIELD_$key missing or mismatched",checkReply(key to value))
            }
            assertEquals("B2_OWNER active geometry",checkReply("phases" to rows.clone().apply { this[24]=0 }))
            assertEquals("B2_OWNER startup incomplete",checkReply("phases" to rows.clone().apply { this[3]=12 }))
            assertTrue(RetainedB2.inspect(fields,true,mask).contains("free ack true"))
        }
    }

    private val counters="allocstall_normal 3\nallocstall_movable 7\npgscan_direct 86\npgscan_direct_throttle 0\noom_kill 0\n"
    private fun sample(bytes:Long, text:String=counters)=RecordingResources.Sample(bytes,
        RecordingResources.parse(java.io.StringReader(text)))

    @Test fun pressureSelectionCannotMaskDamagedOrTransientReadings() {
        assertEquals("PSI_V1",RecordingResources.select("SAMPLE_OK"){error("must not consult VM")})
        for (bad in listOf("PSI_FORMAT","MEMINFO_READ","reader_busy","timeout","invalid"))
            assertEquals(bad,RecordingResources.select(bad){error("unsafe downgrade")})
        assertEquals("VM_QUIET_V1",RecordingResources.select("PSI_READ"){sample(1)})
        assertEquals("PSI_READ_VM_READ",RecordingResources.select("PSI_READ"){RecordingResources.Sample("VM_READ")})
    }

    @Test fun strictVmSchemaRejectsPartialMalformedAndOverlappingFamilies() {
        for (bad in listOf("",counters.trim(),counters.repeat(2),counters+"allocstall 9\n",
                "allocstall 2\n",counters.replace("normal","unknown"),counters.replace("86","-1"),
                counters.replace("86","9223372036854775808"),"x".repeat(32769)+"\n"+counters))
            assertTrue(runCatching { sample(1,bad) }.isFailure)
        sample(1,"allocstall 0\npgscan_direct_normal 123\n")
    }

    @Test fun sustainedProfilesChargeEntireSinkAndBuffersThroughout() {
        for (seconds in listOf(30,60)) for (mask in listOf(0)+(1..15 step 2)) {
            val guard=RecordingResources("id",seconds,mask)
            val capacity=com.rdevzph.fpsmeter.capability.SchedulingCaptureConfig.capacity(seconds,mask!=0)
            assertEquals((529L shl 20)+capacity+(if(mask==0)0 else 262144),guard.floor)
            assertEquals(128L shl 20,guard.admission-guard.floor)
            for (tick in 0..(seconds*5+6)) {
                val bytes=guard.admission+capacity-capacity.toLong()*tick/(seconds*5+6)
                assertEquals(0,guard.observe(1+tick*200L,sample(bytes)))
                assertEquals(tick>=5,guard.ready())
            }
        }
        assertTrue(runCatching {RecordingResources("id",180,1)}.isFailure)
    }

    @Test fun counterLossOrReclaimStopsEvenAtHighHeadroom() {
        val g=RecordingResources("id",30,15)
        fun after(next:RecordingResources.Sample,t:Long=201):Int {
            val fresh=RecordingResources("id",30,15)
            assertEquals(0,fresh.observe(1,sample(g.admission)))
            return fresh.observe(t,next)
        }
        for (field in listOf("normal 3","movable 7","direct 86","throttle 0","kill 0"))
            assertEquals(13,after(sample(g.admission,counters.replace(field,field+"1"))))
        assertEquals(3,after(sample(g.admission,counters.replace("86","85"))))
        assertEquals(3,after(sample(g.admission,counters.substringBefore("oom_kill"))))
        assertEquals(3,after(RecordingResources.Sample("VM_TIMEOUT_OR_FAILURE")))
        assertEquals(3,after(sample(g.admission),551))
        assertEquals(3,after(sample(g.admission),1))
        assertEquals(2,after(sample(g.floor)))
        assertEquals(8,after(sample(g.admission-(16L shl 20))))
    }

    @Test fun trendAndMissingWindowsStopWithoutPsi() {
        for (step in listOf(1L,4L)) {
            val g=RecordingResources("id",30,15)
            val base=if(step==1L)g.floor+(12L shl 20) else g.admission
            for (tick in 0..5)assertEquals(if(tick==5)9 else 0,
                g.observe(tick*200L,sample(base-((tick*step) shl 20))))
        }
        val g=RecordingResources("id",60,15)
        for(i in 0..3)assertEquals(0,g.observe(i*400L,sample(g.admission)))
        assertEquals(3,g.observe(1600,sample(g.admission)))
    }

    @Test fun minuteRequiresRecentMatchingQualifiedProfileAndStorageMargin() {
        val fields=mapOf("requestedSeconds" to "30","ownership" to RetainedB2.STRATEGY,"protection" to RecordingResources.VM,
            "configuration" to "C","boot" to "74","target" to "app","source_mask_v1" to "15",
            "journal_retired" to true,"incomplete" to false,"bytes" to "51611392")
        fun ok(p:Map<String,Any>)=RetainedB2.minuteEligible(p,74,"app",15,RecordingResources.VM,120000000)
        assertTrue(ok(fields))
        for(key in fields.keys)assertFalse(ok(fields-key))
        for(change in listOf("bytes" to "51611393","boot" to "73","protection" to RecordingResources.PSI,
            "source_mask_v1" to "7","target" to "other","requestedSeconds" to "5"))assertFalse(ok(fields+change))
    }

    @Test fun minuteLifecycleKeepsAllEndpointAndCapacityChecks() {
        for (mask in listOf(0,15)) {
            val rows=owner.clone()
            rows[4]=60000
            if(mask!=0){rows[6]=31;rows[9]=2;rows[11]=262144;rows[25]=2;rows[32]=2}
            rows[5]=if(mask==0)33554431 else 119999999
            RetainedB2.verifyRows(rows,other,false,60,mask)
            for(i in listOf(0,4,5,6,7,9,10,11,25,32,34))
                assertFalse(q.matchingLegacyRows(false,rows.clone().apply { this[i]+=if(i==5)1L else -1L },60,mask))
            for(code in listOf(2L,3L,8L,9L,13L))
                assertFalse(q.matchingLegacyRows(false,rows.clone().apply {this[3]=code;this[0]=239},60,mask))
        }
    }

    private fun inspectVm(text:String):String = RecordingResources.inspect("PSI_READ"){
        RecordingResources.acquire(1L shl 30){java.io.StringReader(text)}
    }

    @Test fun supplementalDimensionsCannotAuthorizeOrDoubleCountReclaim() {
        val extras="allocstall_bg 4\nallocstall_fg 5\nallocstall_nosplit 9\nallocstall_nomerge 100\n"
        val base="allocstall_normal 1\nallocstall_movable 2\npgscan_direct 3\n"
        assertEquals(sample(1,base).counters,sample(1,base+extras).counters)
        assertEquals("VM_QUIET_V1",inspectVm(base+extras).substringBefore('\n'))
        assertTrue(inspectVm(extras+"pgscan_direct 0\n").contains("VM_MISSING_allocstall"))
        assertTrue(inspectVm(base+extras+extras).contains("VM_DUPLICATE_allocstall_bg"))
        assertTrue(inspectVm(base+extras.replace("bg 4","bg -1")).contains("VM_VALUE_allocstall_bg"))
        val g=RecordingResources("id",30,15)
        assertEquals(0,g.observe(1,sample(g.admission,base+extras)))
        assertEquals(0,g.observe(201,sample(g.admission,base+extras.replace("bg 4","bg 10"))))
        assertEquals(13,g.observe(401,sample(g.admission,base.replace("normal 1","normal 2")+extras)))
    }

    @Test fun aggregateAndHistoricalZoneVariantsRetainSeparateIdentities() {
        val text="allocstall 0\r\npgscan_direct_normal 3\r\npgscan_direct_movable 7\r\n"
        val inspection=inspectVm(text)
        for(label in listOf("allocstall aggregate","pgscan_direct zones","oom_kill absent","VMStat readable","validation passed"))
            assertTrue(label,inspection.contains(label))
        assertEquals(3,sample(1,text).counters.size)
        assertTrue(inspectVm(text+"pgscan_direct 10\n").contains("VM_OVERLAP_pgscan_direct"))
        assertTrue(inspectVm(text+"allocstall_dma32 0\n").contains("VM_OVERLAP_allocstall"))
        assertTrue(inspectVm("allocstall 5\npgscan_direct_throttle 3\n").contains("VM_MISSING_pgscan_direct"))
        assertTrue(inspectVm("allocstall_movable 0\npgscan_direct 1\n").contains("VM_INCOMPLETE_allocstall"))
        val g=RecordingResources("id",30,0)
        assertEquals(0,g.observe(10,sample(g.admission,text)))
        assertEquals(3,g.observe(210,sample(g.admission,text.replace("normal 3","normal 2").replace("movable 7","movable 8"))))
    }

    @Test fun boundedReasonsPreservePrivacyAndDisambiguateFailures() {
        val valid="allocstall 0\npgscan_direct 0\n"
        for((input,code) in listOf("" to "VM_EMPTY",valid.trim() to "VM_TRUNCATED",
            "x".repeat(32769) to "VM_BOUND",valid+"oom_kill 1 2\n" to "VM_FIELDS_oom_kill",
            valid+"oom_kill 9223372036854775808\n" to "VM_RANGE_oom_kill",
            valid+"allocstall_private 123456789\n" to "VM_UNKNOWN_VARIANT_allocstall")){
            val result=inspectVm(input)
            assertTrue(result,result.startsWith("PSI_READ_"+code))
            assertFalse(result.contains("private") || result.contains("123456789"))
            assertTrue(result.contains("Withheld"))
        }
        assertEquals("VM_PERMISSION",RecordingResources.acquire(1){throw SecurityException()}.error)
        assertEquals("VM_OPEN_IO",RecordingResources.acquire(1){throw java.io.FileNotFoundException()}.error)
        assertEquals("VM_READ_OR_CLOSE_IO",RecordingResources.acquire(1){java.io.StringReader(valid).apply{close()}}.error)
        assertTrue(RecordingResources.inspect("SAMPLE_OK"){error("unnecessary fallback")}.startsWith("PSI_V1"))
    }

    @Test fun inspectionSurvivesRecreationAndCannotAuthorizeAnotherSample() {
        val root=java.nio.file.Files.createTempDirectory("vm-evidence").toFile()
        try {
            val message=inspectVm(counters+"allocstall_fg 2\n")
            QualificationResults(root).save(QualificationResults.Test.INSPECTION,message)
            assertEquals(message,QualificationResults(root).read(QualificationResults.Test.INSPECTION))
            val refused=RecordingResources.select("PSI_READ"){RecordingResources.Sample("VM_PERMISSION")}
            assertEquals("PSI_READ_VM_PERMISSION",refused)
        } finally {root.deleteRecursively()}
    }
}
