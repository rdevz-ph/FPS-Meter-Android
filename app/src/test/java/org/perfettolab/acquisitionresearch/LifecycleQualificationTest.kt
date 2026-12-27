package org.perfettolab.acquisitionresearch

import org.junit.Assert.*
import org.junit.Test

class LifecycleQualificationTest {
    @Test fun observedTerminalFlagsDoNotPromoteLegacyRelease() {
        for ((flags,stop) in listOf(235L to 0L,239L to 11L,255L to 11L)) {
            val sample = LongArray(40).apply {
                this[0]=flags; this[1]=11; this[3]=stop; this[6]=3; this[7]=1; this[8]=1
            }
            for (strategy in LifecycleStrategy.values()) {
                val clear = strategy == LifecycleStrategy.CONTROL && flags == 255L
                assertEquals(clear,LifecycleQualification.canClear(strategy,sample,false,true,true,true))
                assertFalse(LifecycleQualification.canClear(strategy,sample,false,true,true,false))
                assertFalse(LifecycleQualification.canClear(strategy,sample,false,false,true,true))
            }
        }
    }

    private val complete = LongArray(40).apply { this[0]=123; this[1]=11; this[8]=1 }

    @Test fun aMatchingLegacyTranscriptNeverClearsAnEnableFence() {
        for (strategy in listOf(LifecycleStrategy.CONNECTION,LifecycleStrategy.GLOBAL_ZERO)) {
            assertFalse(LifecycleQualification.canClear(strategy,complete,false,true,true,true))
        }
    }

    @Test fun controlRequiresExactReleasePeerBootAndBinder() {
        val control=LifecycleStrategy.CONTROL
        assertTrue(LifecycleQualification.canClear(control,complete,false,true,true,true))
        assertFalse(LifecycleQualification.canClear(control,complete,false,false,true,true))
        assertFalse(LifecycleQualification.canClear(control,complete,false,true,false,true))
        assertFalse(LifecycleQualification.canClear(control,complete,false,true,true,false))
        for (bit in listOf(2L,8L,16L,32L,64L)) {
            val missing=complete.clone().apply { this[0]=this[0] xor bit }
            assertFalse(LifecycleQualification.canClear(control,missing,false,true,true,true))
        }
        val cancelled=complete.clone().apply { this[3]=11 }
        assertFalse(LifecycleQualification.canClear(control,cancelled,false,true,true,true))
        cancelled[0]=cancelled[0] or 4
        assertTrue(LifecycleQualification.canClear(control,cancelled,false,true,true,true))
    }

    @Test fun lostReceiptKeepsFenceAndKnownPreflightCanClear() {
        val strategy=LifecycleStrategy.GLOBAL_ZERO
        assertFalse(LifecycleQualification.canClear(strategy,null,false,true,true,true))
        assertTrue(LifecycleQualification.canClear(strategy,null,true,false,true,true))
        assertFalse(LifecycleQualification.canClear(strategy,null,true,false,true,false))
    }
}
