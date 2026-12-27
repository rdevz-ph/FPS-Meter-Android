package org.perfettolab.foundation

internal object TraceSelectionPolicy {
    fun mayPersist(readGranted: Boolean, persistableGranted: Boolean): Boolean = readGranted && persistableGranted
}
