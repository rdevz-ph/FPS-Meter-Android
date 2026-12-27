package org.perfettolab.acquisitionresearch

import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RecorderFenceTest {
    @get:Rule val temp = TemporaryFolder()
    private val active get() = File(temp.root,"active")
    private val id = "lifecycle-1-00000000-0000-4000-8000-000000000003"
    private var boot = 62
    private fun fresh() = RecorderFence(temp.root,{boot},{})
    private fun reserve() = fresh().claim(boot,id,"light")
    private fun refused(action: () -> Unit) { assertTrue(runCatching(action).isFailure) }

    @Test fun abandonedClaimBlocksEveryRouteAcrossRecreation() {
        reserve()
        val original = active.readText()
        for (prefix in listOf("","review-","lifecycle-0-","lifecycle-1-","lifecycle-2-")) {
            refused { fresh().claim(boot,prefix+UUID.randomUUID(),"new") }
            assertEquals(original,active.readText())
        }
        for (value in listOf(-1,0,61,62)) {
            boot=value
            refused { reserve() }
            assertEquals(original,active.readText())
        }
        boot=63
        assertTrue(reserve().retire(true))
    }

    @Test fun tornCorruptAndOversizeNeverAuthorizeReplacement() {
        reserve()
        val text=active.readText()
        boot++
        for (bad in text.indices.map { text.take(it) } + listOf(text+"0","x".repeat(257),
            text.replace("62:","42:"),text.replace("lifecycle-1","lifecycle-0"))) {
            active.writeText(bad)
            refused { reserve() }
            assertEquals(bad,active.readText())
        }
    }

    @Test fun oldMarkersRemainFencedUntilLaterBoot() {
        active.writeText("62:$id")
        refused { reserve() }
        boot++
        assertTrue(reserve().matches())
    }

    @Test fun staleCallbackOrConfigurationCannotRetireAnotherClaim() {
        val old=reserve()
        active.writeText(RecorderJournal.encode(boot,id,"different policy"))
        assertFalse(old.matches())
        assertFalse(old.retire(true) { fail() })
        boot++
        val next=reserve()
        assertFalse(old.retire(true) { fail() })
        assertTrue(next.matches())
    }

    @Test fun bootReversalDuringAdmissionPreservesPreviousFence() {
        reserve()
        val before=active.readText()
        var count=0
        refused { RecorderFence(temp.root,{ if (++count==1) 63 else 62 },{}).claim(63,id,"light") }
        assertEquals(before,active.readText())
    }

    @Test fun failedDeleteAndFailedSyncBlockPublication() {
        val owner=RecorderFence(temp.root,{boot},{},{false}).claim(boot,id,"light")
        assertFalse(owner.retire(true) { fail() })
        refused { reserve() }
        boot++
        refused { RecorderFence(temp.root,{boot},{throw IOException("sync")}).claim(boot,id,"light") }
        refused { reserve() }
    }

    @Test fun lostCleanupOrInterruptedReceiptCannotReplaceLastGood() {
        val receipt=File(temp.root,"receipt.json").apply { writeText("previous") }
        val claim=reserve()
        assertFalse(claim.retire(false) { receipt.writeText("invalid") })
        refused { reserve() }
        refused { claim.retire(true) { throw IOException("storage full during receipt staging") } }
        assertEquals("previous",receipt.readText())
        assertTrue(reserve().matches())
    }

    @Test fun simultaneousRequestsAndPublicationAreSerialized() {
        val pool=Executors.newFixedThreadPool(8)
        val start=CountDownLatch(1)
        try {
            val claims=(1..8).map { pool.submit(Callable {
                start.await()
                runCatching { fresh().claim(boot,UUID.randomUUID().toString(),"capture") }.getOrNull()
            }) }
            start.countDown()
            val winner=claims.mapNotNull { it.get(5,TimeUnit.SECONDS) }.single()
            val started=CountDownLatch(1)
            lateinit var next: Future<Boolean>
            assertTrue(winner.retire(true) {
                next=pool.submit(Callable { started.countDown(); reserve().matches() })
                assertTrue(started.await(2,TimeUnit.SECONDS))
                assertFalse(next.isDone)
            })
            assertTrue(next.get(5,TimeUnit.SECONDS))
        } finally { pool.shutdownNow() }
    }

    @Test fun nativeUncertaintyPersistsAcrossNewRecorderInstances() {
        val good=longArrayOf(235,11,0,0,5012,2552729,3,1,1,1,1048576,0,
            0,0,0,-1,-4,-1,0, 0,1,1,-1,0,1,1, 0,1,0,-1,0,1,1, 0,0,0,-1,-4,-1,0)
        for (bit in listOf(0L,1L,2L,8L,32L,64L,128L)) for (fault in 0..4) {
            val value=good.clone().apply { this[0]=this[0] xor bit }
            val release=LifecycleQualification.canClear(LifecycleStrategy.CONNECTION,
                if (fault==4) null else value,false,fault!=1,fault!=2,fault!=3)
            assertFalse(reserve().retire(release) { fail() })
            refused { reserve() }
            boot++
        }
    }

    private val b2Request get() = LifecycleQualification.Request(id,"epoch",LifecycleStrategy.CONNECTION,true,"light")
    private fun reply(): Map<String,Any?> = mapOf(
        "attempt" to id, "epoch" to "epoch", "strategy" to 1, "scripted" to true,
        "preDispatch" to false, "configuration" to "light", "peerStable" to true,
        "phases" to LongArray(40).apply { this[0]=239; this[1]=11; this[3]=11 },
        "observer" to longArrayOf(0,96,0,1,0,-1,-4,0,0,0,0,-1,-4,0))

    @Test fun staleOrMisattributedReleaseReceiptIsRejected() {
        val fields=reply()
        assertNotNull(b2Request.review(fields,true,false).accepted)
        for ((key,value) in mapOf("attempt" to "other","epoch" to "rebound","strategy" to 0,
            "scripted" to false,"preDispatch" to "unknown","configuration" to "other",
            "phases" to LongArray(39),"observer" to LongArray(13),"peerStable" to "yes")) {
            for (bad in listOf(fields+(key to value),fields-key)) {
                val checked=b2Request.review(bad,true,false)
                assertNull(checked.accepted)
                assertTrue(checked.problems.any { it.contains(key) ||
                    (key=="phases" && it.contains("owner")) ||
                    (key=="peerStable" && it.contains("peer continuity")) })
            }
        }
        val early=(fields-"phases"-"observer"-"peerStable")+("preDispatch" to true)
        assertNotNull(b2Request.review(early+("failure" to "preflight stopped"),true,false).accepted)
        assertNull(b2Request.review(early+("failure" to null),true,false).accepted)
        assertNull(b2Request.review(early+("failure" to "stopped")+("observer" to null),true,false).accepted)
    }

    @Test fun validReplyWithEarlyBinderDeathReproducesTheFormerMismatch() {
        val fields=reply()
        val alive=false
        var previousAssignment: Map<String,Any?>?=null
        val oldError=runCatching {
            previousAssignment=fields.also {
                check(alive && b2Request.review(it,true,false).accepted!=null) { "Lifecycle receipt mismatch" }
            }
        }.exceptionOrNull()
        assertEquals("Lifecycle receipt mismatch",oldError?.message)
        assertNull(previousAssignment)
        val result=b2Request.review(fields,alive,true)
        assertNull(result.accepted)
        assertEquals(listOf("reply Binder unavailable","reply Binder death observed"),result.problems)
        assertTrue(result.rejectionDetail().contains("observer field 14 values"))
        assertTrue(result.rejectionDetail().contains("Unverified observer evidence"))
        assertFalse(reserve().retire(LifecycleQualification.mayRetire(true,true,true) {
            result.accepted != null
        }))
    }

    @Test fun rejectedRecheckKeepsNativeRowsAndDistinguishesAbsentObserver() {
        val fields=reply()
        val failure=b2Request.review((fields-"peerStable")+("failure" to "Post-native peer identity. Process unavailable"),true,false)
        assertNull(failure.accepted)
        assertTrue(failure.rejectionDetail().contains("Unverified owner evidence"))
        assertTrue(failure.rejectionDetail().contains("Unverified observer evidence"))
        val absent=b2Request.review(fields-"observer",true,false)
        assertNull(absent.accepted)
        assertTrue(absent.rejectionDetail().contains("observer field absent in reply"))
        assertFalse(absent.rejectionDetail().contains("Unverified observer evidence"))
    }

    @Test fun qualificationResultsSurviveRecreationWithoutChangingTheJournal() {
        reserve()
        val before=active.readText()
        val first=QualificationResults(temp.root)
        first.save(QualificationResults.Test.PRE_DISPATCH,"Abort on boot 64")
        first.save(QualificationResults.Test.PROCESS_DEATH,"Claim written before app exit")
        val reopened=QualificationResults(temp.root)
        assertEquals("Abort on boot 64",reopened.read(QualificationResults.Test.PRE_DISPATCH))
        assertEquals("Claim written before app exit",reopened.read(QualificationResults.Test.PROCESS_DEATH))
        reopened.save(QualificationResults.Test.LIFECYCLE,"Rejected reply")
        val again=QualificationResults(temp.root)
        assertEquals("Rejected reply",again.read(QualificationResults.Test.LIFECYCLE))
        assertEquals("Abort on boot 64",again.read(QualificationResults.Test.PRE_DISPATCH))
        assertEquals(before,active.readText())
        refused { reserve() }
    }

    @Test fun fixedLifecycleConfigurationHashesMatchForASyntheticAttempt() {
        val attempt="00000000-0000-4000-8000-000000000004"
        val configuration=CaptureProfile.C_MINIMAL.config(attempt)
        assertArrayEquals(configuration,CaptureProfile.C_MINIMAL.config(attempt,0))
        assertEquals(perfettolab.Json.sha256(configuration),ConsumerPortRecording.digest(configuration))
    }

    @Test fun liveReplySurvivesUntilUnbindAfterTheLatchPolarityCorrection() {
        val oldDeath = CountDownLatch(1)
        val alive = true
        val linked = true
        val fields = reply()
        assertNotNull(b2Request.review(fields,alive,false).accepted)
        assertFalse(alive && oldDeath.count == 0L)
        assertFalse(linked && oldDeath.count == 0L)

        val exit = RecorderExit()
        val claim = reserve()
        claim.requireDispatchReady({ alive },exit::observed)
        val record = requireNotNull(b2Request.review(fields,alive,exit.observed()).accepted)
        val orderly = exit.continuous(linked)
        assertTrue(orderly)
        exit.signal()
        assertTrue(exit.awaitExit())
        assertFalse(LifecycleQualification.canClear(LifecycleStrategy.CONNECTION,record.phases,
            record.preDispatch,record.peerStable,orderly,true))
    }

    @Test fun modernContinuityRequiresLiveReplyAndNoEarlyDeath() {
        val exit = RecorderExit()
        assertFalse(exit.continuous(false))
        val returnedAlive = exit.continuous(true)
        assertTrue(returnedAlive)
        assertTrue(exit.continuous(returnedAlive))
        exit.signal()
        assertFalse(exit.continuous(returnedAlive))
        assertFalse(exit.continuous(true))
        assertTrue(exit.awaitExit())
        assertNull(b2Request.review(reply(),true,exit.observed()).accepted)
    }

    @Test fun identifiesEachPreInvocationRefusal() {
        val claim=reserve()
        claim.requireDispatchReady({ true },{ false })
        fun failure(alive: Boolean=true, died: Boolean=false) =
            assertThrows(IllegalStateException::class.java) {
                claim.requireDispatchReady({ alive },{ died })
            }.message
        assertEquals("Recorder Binder reported unavailable before invocation",failure(alive=false))
        assertEquals("Recorder Binder death observed before invocation",failure(died=true))
        assertEquals("Recorder Binder death observed before invocation",failure(alive=false,died=true))
        boot++
        assertEquals("Boot identity changed before recorder invocation",failure())
        boot--
        active.writeText(RecorderJournal.encode(boot,id,"different configuration"))
        assertEquals("Journal claim changed before recorder invocation",failure())
    }

    @Test fun confirmedExitAfterPreInvocationDeathAllowsSameBootRetirement() {
        val claim=reserve()
        var invoked=false
        refused {
            claim.requireDispatchReady({ false },{ true })
            invoked=true
        }
        assertFalse(invoked)
        val unbound=true
        val binderExited=true
        val orderly=false
        assertFalse(binderExited && orderly && unbound) // Recovery's former gate
        assertTrue(claim.retire(LifecycleQualification.mayRetire(invoked,unbound,binderExited) {
            error("No remote receipt is available for a call that was withheld")
        }))
        assertTrue(reserve().matches())
    }

    @Test fun preInvocationObservationsDistinguishFailedAndUnevaluatedChecks() {
        val claim=reserve()
        val observations=linkedMapOf<String,Boolean>()
        val observe: (String,Boolean) -> Unit = { check, passed -> observations[check] = passed }
        claim.requireDispatchReady({ true },{ false },observe)
        assertEquals(listOf(true,true,true,true),observations.values.toList())

        observations.clear()
        refused { claim.requireDispatchReady({ false },{ true },observe) }
        assertEquals(mapOf("boot" to true,"journal claim" to true,
            "Binder alive" to false,"Binder death absent" to false),observations)

        observations.clear()
        boot++
        refused { claim.requireDispatchReady({ fail("Binder check must be skipped"); true },{ false },observe) }
        assertEquals(mapOf("boot" to false),observations)
    }

    @Test fun noInvocationStillRequiresCleanupAndMatchingClaim() {
        val claim=reserve()
        fun safe(unbound: Boolean,binderExited: Boolean) =
            LifecycleQualification.mayRetire(false,unbound,binderExited) { false }
        assertFalse(claim.retire(safe(unbound=false,binderExited=true)))
        assertFalse(claim.retire(safe(unbound=true,binderExited=false)))
        assertFalse(claim.retire(LifecycleQualification.mayRetire(true,true,true) { false }))
        assertTrue(claim.matches())
        boot++
        assertFalse(claim.retire(safe(unbound=true,binderExited=true)))
        val next=reserve()
        assertFalse(claim.retire(safe(unbound=true,binderExited=true)))
        assertTrue(next.matches())
    }
}
