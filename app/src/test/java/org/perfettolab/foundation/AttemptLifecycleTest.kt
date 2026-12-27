package org.perfettolab.foundation

import org.junit.Assert.*
import org.junit.Test

class AttemptLifecycleTest {
    @Test fun cancelBeforeStartAndRepeatedCancel() {
        val a=AttemptLifecycle(); assertTrue(a.begin()); assertFalse(a.begin()); assertTrue(a.stop(false)); assertFalse(a.stop(false)); a.starting(); assertEquals(ProcessingState.CANCELLED,a.died())
    }
    @Test fun cancellationDuringWorkRejectsLateSuccess() {
        val a=AttemptLifecycle(); a.begin(); a.starting(); a.running(); assertTrue(a.stop(false)); assertFalse(a.result(ProcessingState.COMPLETE)); assertEquals(ProcessingState.CANCELLED,a.died())
    }
    @Test fun cancellationWinsAgainstProvisionalCompletion() {
        val a=AttemptLifecycle(); a.begin(); a.starting(); a.running(); assertTrue(a.result(ProcessingState.PARTIAL)); assertTrue(a.stop(false)); assertEquals(ProcessingState.CANCELLED,a.died())
    }
    @Test fun timeoutAndUnexpectedDeath() {
        val a=AttemptLifecycle(); a.begin(); a.starting(); a.running(); assertTrue(a.stop(true)); assertFalse(a.result(ProcessingState.COMPLETE)); assertEquals(ProcessingState.TIMED_OUT,a.died())
        val b=AttemptLifecycle(); b.begin(); b.starting(); b.running(); assertEquals(ProcessingState.FAILED,b.died())
    }
    @Test fun partialRequiresDeathAndUnconfirmedRejectsLateCallback() {
        val a=AttemptLifecycle(); a.begin(); a.starting(); a.running(); assertTrue(a.result(ProcessingState.PARTIAL)); assertFalse(a.result(ProcessingState.COMPLETE)); assertEquals(ProcessingState.PROCESSING,a.state); assertEquals(ProcessingState.PARTIAL,a.died())
        val b=AttemptLifecycle(); b.begin(); b.starting(); b.uncertain(); assertFalse(b.result(ProcessingState.COMPLETE)); assertEquals(ProcessingState.TERMINATION_UNCONFIRMED,b.state)
    }
}
