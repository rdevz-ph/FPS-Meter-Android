package org.perfettolab.foundation

import java.io.OutputStream
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Only one of cancellation and verified publication can win. Never retry cleanup. */
internal class ExportAttempt {
    private enum class State { WRITING, CANCELLED, VERIFIED, FAILED }
    private val state = AtomicReference(State.WRITING)
    fun cancel() = state.compareAndSet(State.WRITING, State.CANCELLED)
    fun checkpoint() = check(state.get() == State.WRITING) { "Export cancelled" }

    fun <T> run(cleanup: () -> ExportCleanup, writeAndVerify: () -> T): T {
        try {
            checkpoint()
            val result = writeAndVerify()
            check(state.compareAndSet(State.WRITING, State.VERIFIED)) { "Export cancelled" }
            return result
        } catch (e: Exception) {
            val prior = state.getAndSet(State.FAILED)
            if (prior == State.VERIFIED || prior == State.FAILED) throw e
            val reason = if (prior == State.CANCELLED) "Export cancelled" else e.message ?: "Export failed"
            val disposition = runCatching(cleanup).getOrDefault(ExportCleanup.REFUSED).detail
            throw IllegalStateException("$reason. $disposition", e)
        }
    }
}

internal fun writeBundle(output: OutputStream, name: String, attachments: List<Pair<String, ByteArray>>,
                         checkpoint: () -> Unit, copyTrace: (OutputStream) -> Unit) {
    ZipOutputStream(output).use { zip ->
        zip.setLevel(0)
        zip.putNextEntry(ZipEntry(name))
        copyTrace(zip)
        checkpoint()
        zip.closeEntry()
        for ((path, bytes) in attachments) {
            checkpoint()
            zip.putNextEntry(ZipEntry(path))
            for (offset in bytes.indices step 65536) {
                checkpoint()
                zip.write(bytes, offset, minOf(65536, bytes.size - offset))
            }
            zip.closeEntry()
        }
        checkpoint()
        zip.finish()
        checkpoint()
    }
}
