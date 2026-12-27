package org.perfettolab.acquisitionresearch

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Display-only evidence. This directory is separate from the recorder admission journal. */
internal class QualificationResults(private val root: File) {
    enum class Test(val title: String) {
        PRE_DISPATCH("Pre-dispatch abort"),
        LIFECYCLE("Lifecycle"),
        RETAINED("B2 retained recording"),
        CANCELLED("B2 retention cancellation"),
        ACTIVE_EXIT("Active recording exit checkpoint"),
        PROCESS_DEATH("App-process exit checkpoint"),
        INSPECTION("Read-only inspection")
    }

    private val directory = File(root,"recorder-qualification")

    fun save(test: Test, result: String) {
        check(directory.mkdirs() || directory.isDirectory) { "Qualification results directory unavailable" }
        val bytes = result.take(MAX_CHARS).toByteArray(Charsets.UTF_8)
        val next = File.createTempFile("result-",".tmp",directory)
        try {
            next.outputStream().use { it.write(bytes); it.fd.sync() }
            Files.move(next.toPath(),file(test).toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            if (next.exists()) next.delete()
        }
    }

    fun read(test: Test): String? {
        val source = file(test)
        if (!source.exists()) return null
        check(source.length() in 1..MAX_CHARS*4L) { "Qualification result has invalid length" }
        return source.readText(Charsets.UTF_8)
    }

    private fun file(test: Test) = File(directory,"${test.name}.txt")

    private companion object {
        const val MAX_CHARS = 8192
    }
}
