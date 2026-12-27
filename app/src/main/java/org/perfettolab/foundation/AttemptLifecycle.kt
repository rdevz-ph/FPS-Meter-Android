package org.perfettolab.foundation

internal enum class ProcessingState { IDLE, CHECKING_RESOURCES, STARTING_WORKER, PROCESSING, CANCELLING, CANCELLED, PARTIAL, COMPLETE, FAILED, TIMED_OUT, TERMINATION_UNCONFIRMED }

/** Pure attempt-bound state rules. A result is provisional until worker death. */
internal class AttemptLifecycle {
    var state = ProcessingState.IDLE; private set
    private var result: ProcessingState? = null
    fun begin(): Boolean { if (state != ProcessingState.IDLE) return false; state=ProcessingState.CHECKING_RESOURCES; return true }
    fun starting() { if (state==ProcessingState.CHECKING_RESOURCES) state=ProcessingState.STARTING_WORKER }
    fun running() { if (state==ProcessingState.STARTING_WORKER) state=ProcessingState.PROCESSING }
    fun stop(timeout: Boolean): Boolean {
        if (state !in setOf(ProcessingState.CHECKING_RESOURCES,ProcessingState.STARTING_WORKER,ProcessingState.PROCESSING)) return false
        result=if(timeout) ProcessingState.TIMED_OUT else ProcessingState.CANCELLED; state=ProcessingState.CANCELLING; return true
    }
    fun result(value: ProcessingState): Boolean {
        if (result != null || state !in setOf(ProcessingState.STARTING_WORKER,ProcessingState.PROCESSING)) return false
        require(value in setOf(ProcessingState.PARTIAL,ProcessingState.COMPLETE,ProcessingState.FAILED,ProcessingState.TIMED_OUT))
        result=value; return true
    }
    fun died(): ProcessingState {
        state=result ?: ProcessingState.FAILED
        return state
    }
    fun publicationFailed() { if (result == ProcessingState.COMPLETE) result=ProcessingState.FAILED }
    fun uncertain() { state=ProcessingState.TERMINATION_UNCONFIRMED }
}
