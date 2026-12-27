package org.perfettolab.acquisitionresearch

import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE

/** All three historical marker forms must be complete. New records also bind the operation
 * and its configuration. The checksum detects corruption, it does not authenticate callers. */
internal object RecorderJournal {
    private val marker = Regex("""(0|[1-9][0-9]{0,9}):(?:review-|lifecycle-[012]-)?[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}""")
    private fun hash(value: String) = perfettolab.Json.sha256(value.toByteArray())
    fun encode(boot: Int, id: String, binding: String): String {
        require(boot >= 0 && marker.matches("$boot:$id") && binding.isNotBlank())
        val body = "v2|$boot:$id|${hash(binding)}"
        return "$body|${hash(body)}"
    }

    fun laterBoot(text: String, current: Int): Boolean {
        val key = if (text.startsWith("v2|")) {
            val parts = text.split('|')
            if (parts.size != 4 || parts[2].length != 64 || hash(text.substringBeforeLast('|')) != parts[3]) return false
            parts[1]
        } else text
        val old = marker.matchEntire(key)?.groupValues?.get(1)?.toIntOrNull() ?: return false
        return current > old
    }
}

/** The file lock spans only claim or retirement, never a Binder call. The durable marker
 * excludes all other starts while the lock is released, including after process death. */
internal class RecorderFence(
    private val directory: File,
    private val boot: () -> Int,
    private val syncDirectory: () -> Unit,
    private val remove: (File) -> Boolean = { it.delete() }
) {
    private val file = File(directory,"active")
    private fun <T> exclusive(action: () -> T): T = synchronized(RecorderJournal) {
        RandomAccessFile(File(directory,"journal.lock"),"rw").use { handle ->
            val lock = handle.channel.tryLock() ?: error("Recording journal busy")
            try { action() } finally { lock.release() }
        }
    }

    private fun read(): String {
        check(file.length() in 1..256) { "Recording journal incomplete. Recovery withheld." }
        return file.readText()
    }

    fun claim(initial: Int, id: String, binding: String): Claim = exclusive {
        val expected = RecorderJournal.encode(initial,id,binding)
        check(boot() == initial) { "Boot changed before recording admission" }
        check(Files.notExists(file.toPath()) || RecorderJournal.laterBoot(read(),initial)) {
            "Prior recorder exit unconfirmed. Recording withheld until a verified device restart."
        }
        // A crash before rename leaves the old fence intact. No dispatch can precede fsync.
        val pending = File(directory,"active.pending")
        pending.outputStream().use { it.write(expected.toByteArray()); it.fd.sync() }
        check(boot() == initial) { "Boot unstable during recovery" }
        Files.move(pending.toPath(),file.toPath(),ATOMIC_MOVE)
        syncDirectory()
        check(read() == expected && boot() == initial) { "Recording journal not confirmed" }
        Claim(initial,expected)
    }

    inner class Claim internal constructor(private val initial: Int, private val expected: String) {
        fun bindStrategy(id: String, binding: String): Claim = exclusive {
            check(read() == expected && boot() == initial)
            val body = RecorderJournal.encode(initial,id,binding)
            check(body.substringBeforeLast('|').substringBeforeLast('|') ==
                expected.substringBeforeLast('|').substringBeforeLast('|'))
            val pending = File(directory,"active.pending")
            pending.outputStream().use { it.write(body.toByteArray()); it.fd.sync() }
            Files.move(pending.toPath(),file.toPath(),ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            syncDirectory()
            check(read() == body && boot() == initial)
            Claim(initial,body)
        }

        fun matches() = exclusive { boot() == initial && read() == expected }

        fun requireDispatchReady(binderAlive: () -> Boolean, deathObserved: () -> Boolean,
                                 observe: (String, Boolean) -> Unit = { _, _ -> }) {
            exclusive {
                val sameBoot = boot() == initial
                observe("boot",sameBoot)
                check(sameBoot) { "Boot identity changed before recorder invocation" }
                val sameClaim = read() == expected
                observe("journal claim",sameClaim)
                check(sameClaim) { "Journal claim changed before recorder invocation" }
            }
            val alive = binderAlive()
            val died = deathObserved()
            observe("Binder alive",alive)
            observe("Binder death absent",!died)
            check(!died) { "Recorder Binder death observed before invocation" }
            check(alive) { "Recorder Binder reported unavailable before invocation" }
        }

        // Keep the new-start lock through publication. A failed delete cannot publish.
        fun retire(authorized: Boolean, publish: () -> Unit = {}): Boolean {
            if (!authorized) return false
            return exclusive {
                if (boot() != initial || read() != expected || !remove(file)) return@exclusive false
                syncDirectory()
                publish()
                true
            }
        }
    }
}
