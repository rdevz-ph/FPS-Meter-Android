package com.rdevzph.fpsmeter.capability

import android.util.AtomicFile
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

internal data class ProfileHint(val id: String, val adapterRevision: Int, val semanticRevision: Int, val method: String)
internal data class ProfileData(
    val soc: SocIdentity? = null,
    val cpu: CpuMaxima? = null,
    val hints: List<ProfileHint> = emptyList()
)

internal class NewerProfile : IOException()

/**
 * Version 1 contains bounded identity, CPU-ID and source-ID records. Limits describe the
 * current codec's working set. Further domains can use independently read profile records.
 */
internal object CapabilityProfileCodec {
    const val MAX_CPU_INDEX = 1023
    private const val VERSION = 1
    private const val SOC_REVISION = 1
    private const val CPU_REVISION = 1
    private const val MAX_HINTS = 128
    private const val MAX_TEXT_BYTES = 4096

    fun read(stream: InputStream, environment: String, sources: List<SourceDefinition>): ProfileData {
        val input = DataInputStream(stream)
        require(input.readInt() == 0x46504350)
        val version = input.readInt()
        if (version > VERSION) throw NewerProfile()
        require(version == VERSION)
        if (input.text() != environment) return ProfileData()
        val soc = if (input.readBoolean()) {
            val revision = input.readInt()
            val fact = SocIdentity(input.text(), input.text())
            fact.takeIf { revision == SOC_REVISION && it.value.isNotBlank() }
        } else null
        val cpu = if (input.readBoolean()) {
            val revision = input.readInt()
            val method = input.text()
            val count = input.readInt()
            require(count in 1..MAX_CPU_INDEX + 1)
            val values = linkedMapOf<Int, Long?>()
            repeat(count) {
                val index = input.readInt()
                val khz = input.readLong()
                require(index in 0..MAX_CPU_INDEX && index !in values && (khz == -1L || khz > 0))
                values[index] = khz.takeIf { it > 0 }
            }
            CpuMaxima(values, method).takeIf { revision == CPU_REVISION && it.complete }
        } else null
        val count = input.readInt()
        require(count in 0..MAX_HINTS)
        val ids = hashSetOf<String>()
        val hints = List(count) {
            ProfileHint(input.text(), input.readInt(), input.readInt(), input.text()).also {
                require(ids.add(it.id))
            }
        }.filter { hint ->
            sources.any { it.id == hint.id && it.adapterRevision == hint.adapterRevision &&
                it.semanticRevision == hint.semanticRevision }
        }
        require(input.read() == -1)
        return ProfileData(soc, cpu, hints)
    }

    fun write(stream: OutputStream, environment: String, data: ProfileData) {
        val output = DataOutputStream(stream)
        output.writeInt(0x46504350)
        output.writeInt(VERSION)
        output.text(environment)
        output.writeBoolean(data.soc != null)
        data.soc?.let {
            output.writeInt(SOC_REVISION)
            output.text(it.value)
            output.text(it.method)
        }
        output.writeBoolean(data.cpu != null)
        data.cpu?.let {
            require(it.complete && it.khz.size <= MAX_CPU_INDEX + 1)
            output.writeInt(CPU_REVISION)
            output.text(it.method)
            output.writeInt(it.khz.size)
            it.khz.toSortedMap().forEach { (index, khz) ->
                require(index in 0..MAX_CPU_INDEX)
                output.writeInt(index)
                output.writeLong(requireNotNull(khz))
            }
        }
        require(data.hints.size <= MAX_HINTS && data.hints.distinctBy { it.id }.size == data.hints.size)
        output.writeInt(data.hints.size)
        data.hints.forEach {
            output.text(it.id)
            output.writeInt(it.adapterRevision)
            output.writeInt(it.semanticRevision)
            output.text(it.method)
        }
        output.flush()
    }

    private fun DataInputStream.text(): String {
        val length = readUnsignedShort()
        require(length <= MAX_TEXT_BYTES)
        val bytes = ByteArray(length).also(::readFully)
        return Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
    }

    private fun DataOutputStream.text(value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_TEXT_BYTES)
        writeShort(bytes.size)
        write(bytes)
    }
}

internal interface ProfileStorage {
    fun <T> read(decode: (InputStream) -> T): T
    fun write(encode: (OutputStream) -> Unit)
}

internal class AtomicProfileStorage(path: File) : ProfileStorage {
    private val file = AtomicFile(path)
    override fun <T> read(decode: (InputStream) -> T): T = file.openRead().use(decode)
    override fun write(encode: (OutputStream) -> Unit) {
        val stream = file.startWrite()
        try {
            encode(stream)
            // Detect synchronization failures before AtomicFile replaces the prior record.
            stream.fd.sync()
            file.finishWrite(stream)
        } catch (failure: Exception) {
            file.failWrite(stream)
            throw failure
        }
    }
}

/** Accessed under the store's stable-observation lock. */
internal class CapabilityProfile(
    private val storage: ProfileStorage,
    private val environment: String,
    private val sources: List<SourceDefinition>
) {
    private var writeEnabled = true
    val initial: ProfileData by lazy {
        try {
            storage.read { CapabilityProfileCodec.read(it, environment, sources) }
        } catch (_: NewerProfile) {
            writeEnabled = false
            ProfileData()
        } catch (_: Exception) {
            ProfileData()
        }
    }

    fun write(data: ProfileData) {
        initial // Check schema before attempting to replace a file.
        if (writeEnabled) runCatching {
            storage.write { CapabilityProfileCodec.write(it, environment, data) }
        }
    }
}
