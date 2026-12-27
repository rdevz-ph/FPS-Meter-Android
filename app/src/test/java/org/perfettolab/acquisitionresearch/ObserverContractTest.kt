package org.perfettolab.acquisitionresearch

import org.junit.Assert.*
import org.junit.Test

class ObserverContractTest {
    @Test fun fullJournalAndStrictAdvancement() {
        val id = "00000000-0000-4000-8000-000000000005"
        for (prefix in listOf("", "review-", "lifecycle-0-", "lifecycle-1-", "lifecycle-2-")) {
            val text = "60:$prefix$id"
            assertTrue(RecorderJournal.laterBoot(text,61))
            for (boot in listOf(-1,0,59,60)) assertFalse(RecorderJournal.laterBoot(text,boot))
            for (length in text.indices) assertFalse(RecorderJournal.laterBoot(text.take(length),61))
            for (bad in listOf(text+"x","06:$id","-1:$id","6:lifecycle-3-$id","4294967296:$id"))
                assertFalse(RecorderJournal.laterBoot(bad,61))
        }
    }

    @Test fun observerNeverSubstitutesForOwnerOrRecovery() {
        val v = longArrayOf(0,96,0,1,0,-1,-4,0,0,0,0,-1,-4,0)
        assertTrue(LifecycleQualification.observerAgrees(true,v))
        assertFalse(LifecycleQualification.observerAgrees(false,v))
        assertFalse(LifecycleQualification.observerAgrees(true,null))
        for (i in v.indices) {
            assertFalse(LifecycleQualification.observerAgrees(true,v.copyOf(i)))
            assertFalse(LifecycleQualification.observerAgrees(true,v.clone().apply { this[i]++ }))
        }
        for (mode in listOf(LifecycleStrategy.CONNECTION,LifecycleStrategy.GLOBAL_ZERO))
            assertFalse(LifecycleQualification.canClear(mode,LongArray(40).apply { this[0]=255 },false,true,true,true))
    }
}