package org.perfettolab.foundation

import org.junit.Assert.*
import org.junit.Test

class TraceSelectionPolicyTest {
    @Test fun persistingRequiresReadAndPersistableGrant() {
        assertTrue(TraceSelectionPolicy.mayPersist(true,true))
        assertFalse(TraceSelectionPolicy.mayPersist(true,false))
        assertFalse(TraceSelectionPolicy.mayPersist(false,true))
        assertFalse(TraceSelectionPolicy.mayPersist(false,false))
    }
}
