package org.perfettolab.foundation

import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** One owner closes the queue. Previously accepted work finishes on the executor. */
internal class ActivityWorkQueue(val executor: ExecutorService = Executors.newSingleThreadExecutor()) {
    private var closed = false

    @Synchronized fun submit(work: () -> Unit) {
        if (!closed) executor.execute(work)
    }

    @Synchronized fun close() {
        closed = true
        executor.shutdown()
    }
}
