package org.perfettolab.foundation

/** Prototype only: call from a dedicated worker, never from the UI thread. */
internal class NativeProcessor : AutoCloseable {
    init {
        DiagnosticRuntime.requireCompatible()
        try {
            System.loadLibrary("perfettolab_tp")
        } catch (error: LinkageError) {
            throw IllegalStateException("Trace Processor could not load in the worker process", error)
        }
    }
    private external fun create(): Long
    private external fun load(handle: Long, path: String)
    private external fun loadDescriptor(handle: Long, fd: Int, expectedSize: Long, limit: Long)
    private external fun query(handle: Long, sql: String): Array<Any?>?
    private external fun destroy(handle: Long)
    private external fun startQuery(handle: Long, sql: String): Array<String>
    private external fun nextRow(handle: Long): Array<Any?>?
    private external fun endQuery(handle: Long)
    private var handle = create()
    private var loadAttempted = false
    @Synchronized fun loadTrace(path: String) { check(handle != 0L && !loadAttempted); loadAttempted = true; load(handle, path) }
    @Synchronized fun loadTraceDescriptor(fd: Int, expectedSize: Long, limit: Long = ProcessingSafety.MAX_TRACE_BYTES) { check(handle != 0L && !loadAttempted); loadAttempted = true; loadDescriptor(handle, fd, expectedSize, limit) }
    @Synchronized fun queryOne(sql: String): Array<Any?>? { check(handle != 0L); return query(handle, sql) }
    /** Delivers rows incrementally; any SQL or size error throws and invalidates the result. */
    @Synchronized fun queryRows(sql: String, onStarted: () -> Unit = {}, consume: (Array<String>, Array<Any?>) -> Unit) {
        check(handle != 0L)
        val columns = startQuery(handle, sql)
        try { onStarted(); while (true) { val row = nextRow(handle) ?: break; consume(columns, row) } }
        finally { endQuery(handle) }
    }
    @Synchronized override fun close() { if (handle != 0L) { destroy(handle); handle = 0L } }
}
