package org.perfettolab.foundation.contracts

import android.content.Context
import android.system.Os
import android.system.OsConstants
import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.READ
import java.util.UUID
import com.rdevzph.fpsmeter.crash.CrashHandler
import org.perfettolab.foundation.PublicationSelection
import org.perfettolab.foundation.SavedDiagnosticReport
import org.perfettolab.foundation.SavedDiagnosticReports
import perfettolab.Json
import perfettolab.obj
import perfettolab.str

internal sealed interface CompatibleDiagnosticReport {
    data class Independent(val report: DiagnosticReport) : CompatibleDiagnosticReport
    data class Legacy(val report: SavedDiagnosticReport) : CompatibleDiagnosticReport
}

internal class PublicationDurabilityUnconfirmed(val operation: String, cause: Exception) :
    java.io.IOException("Selector replaced but directory sync could not be confirmed", cause)

/**
 * Default-process publication owner. A durable dispatch records the expected predecessor before
 * worker execution. The only visibility boundary is an atomic replacement of selected.json.
 * Stage and ready directories without a matching selector remain invisible.
 */
internal class DiagnosticFamilyStore(
    private val noBackupRoot: File,
    private val eligibility: DiagnosticEligibility,
    private val syncDirectory: (File) -> Unit,
    private val usableBytes: (File) -> Long = File::getUsableSpace,
    private val afterStage: (File) -> Unit = {}
) {
    companion object {
        private val owner = Any()
        private const val STAGE_LIMIT = 2_500_000L
        private const val STORE_LIMIT = 64_000_000L
        private const val FREE_RESERVE = 32L * 1024 * 1024
        private const val INDEX_LIMIT = 65_536

        fun inApp(context: Context, eligibility: DiagnosticEligibility): DiagnosticFamilyStore {
            val app = context.applicationContext
            require(CrashHandler.getProcessName(app) == app.packageName)
            return DiagnosticFamilyStore(app.noBackupFilesDir, eligibility, ::syncAndroidDirectory)
        }

        private fun syncAndroidDirectory(directory: File) {
            val fd = Os.open(directory.path, OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW, 0)
            try {
                require(OsConstants.S_ISDIR(Os.fstat(fd).st_mode))
                Os.fsync(fd)
            } finally {
                Os.close(fd)
            }
        }
    }

    private val root = File(noBackupRoot, "diagnostic-families-v1")
    private val selector = File(root, "selected.json")
    private fun attempt(plan: OperationPlan) = File(root, plan.operation)
    private fun canonical(value: Any?) = Json.canonical(value)

    fun begin(plan: OperationPlan) = synchronized(owner) {
        if (!exists(root)) {
            require(root.mkdir())
            syncDirectory(noBackupRoot)
        }
        requireDirectory(root)
        budget(STAGE_LIMIT)
        readSelected()
        val previous = selection()?.let(Json::sha256)
        val attempt = attempt(plan)
        require(attempt.mkdir()) { "Operation ID already exists" }
        writeNew(File(attempt, "dispatch.json"), canonical(mapOf(
            "schema" to "dispatch@1", "plan" to DiagnosticReportCodec.plan(plan), "previous" to previous
        )).also { require(it.size <= INDEX_LIMIT) })
        syncDirectory(attempt)
        syncDirectory(root)
    }

    /** False means this operation is already selected. */
    fun cancel(plan: OperationPlan): Boolean = synchronized(owner) {
        val folder = dispatch(plan).first
        if (selectedOperation() == plan.operation) return@synchronized false
        val flag = File(folder, "cancelled")
        if (!exists(flag)) {
            writeNew(flag, byteArrayOf(1))
            syncDirectory(folder)
        }
        true
    }

    fun commit(
        report: DiagnosticReport,
        inputs: Map<String, RetainedEvidence>,
        release: PublicationReceipt
    ): DiagnosticReport = synchronized(owner) {
        val plan = report.plan
        require(release.operation == plan.operation && release.releasedWorker == plan.worker && release.monitorSound) {
            "Worker release or monitoring could not be confirmed"
        }
        val (folder, previous) = dispatch(plan)
        require(!exists(File(folder, "cancelled"))) { "Operation cancelled" }
        require(previous == selection()?.let(Json::sha256)) { "Selection changed after dispatch" }
        eligibility.validate(report, inputs)
        val manifest = DiagnosticReportCodec.encode(report)
        val size = manifest.size + inputs.values.sumOf { it.bytes.size.toLong() }
        require(size <= STAGE_LIMIT)
        budget(size)
        val staging = File(folder, "staging")
        val ready = File(folder, "ready")
        require(!exists(ready) && staging.mkdir()) { "Operation staging already exists" }
        writeNew(File(staging, "report.json"), manifest)
        for ((id, evidence) in inputs.toSortedMap()) {
            writeNew(File(staging, "$id.evidence"), evidence.bytes)
        }
        afterStage(staging)
        val digest = Json.sha256(manifest)
        val validated = verify(staging, digest)
        require(validated.plan == plan)
        syncDirectory(staging)
        Files.move(staging.toPath(), ready.toPath(), ATOMIC_MOVE)
        syncDirectory(folder)

        require(!exists(File(folder, "cancelled")) && previous == selection()?.let(Json::sha256)) {
            "Operation cancelled or predecessor changed"
        }
        readSelected()
        val next = canonical(mapOf(
            "schema" to "selection@1", "operation" to plan.operation, "worker" to plan.worker,
            "sha256" to digest, "release" to "confirmed", "monitor" to "sound"
        ))
        val candidate = File(root, "${UUID.randomUUID()}.incoming")
        try {
            writeNew(candidate, next)
            Files.move(candidate.toPath(), selector.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            // If fsync reports failure here, re-open the selector to reconcile visibility.
            // Blind retry could overwrite an already visible commit.
            try {
                syncDirectory(root)
            } catch (e: Exception) {
                throw PublicationDurabilityUnconfirmed(plan.operation, e)
            }
        } finally {
            Files.deleteIfExists(candidate.toPath())
        }
        validated
    }

    fun readSelected(): DiagnosticReport? = selected(null)

    fun archiveSelected(expectedOperation: String? = null): ByteArray {
        val buffer = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(buffer).use { zip ->
            requireNotNull(selected { name, bytes ->
                zip.putNextEntry(java.util.zip.ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }) { "No selected independent report" }.also {
                require(expectedOperation == null || it.plan.operation == expectedOperation) { "Report selection changed" }
            }
        }
        return buffer.toByteArray()
    }

    private fun selected(collect: ((String, ByteArray) -> Unit)?): DiagnosticReport? = synchronized(owner) {
        val data = selection() ?: return@synchronized null
        val doc = decodeSelection(data)
        val folder = File(root, doc.getValue("operation").str())
        requireDirectory(folder)
        val report = verify(File(folder, "ready"), doc.getValue("sha256").str(), collect)
        require(report.plan.operation == doc["operation"] && report.plan.worker == doc["worker"])
        report
    }

    fun readCompatible(legacy: () -> PublicationSelection): CompatibleDiagnosticReport =
        readSelected()?.let { CompatibleDiagnosticReport.Independent(it) }
            ?: CompatibleDiagnosticReport.Legacy(SavedDiagnosticReports.load(noBackupRoot, legacy))

    private fun dispatch(plan: OperationPlan): Pair<File, String?> {
        requireDirectory(root)
        val folder = attempt(plan)
        requireDirectory(folder)
        val data = read(File(folder, "dispatch.json"), INDEX_LIMIT)
        val doc = Json.parse(data).obj()
        val prior = doc.getValue("previous")?.str()
        prior?.let(::digestId)
        require(doc == mapOf("schema" to "dispatch@1", "plan" to DiagnosticReportCodec.plan(plan), "previous" to prior)) {
            "Operation does not match durable dispatch"
        }
        return folder to prior
    }

    private fun selectedOperation() = selection()?.let { decodeSelection(it)["operation"].str() }

    private fun selection(): ByteArray? {
        if (!exists(root)) return null
        requireDirectory(root)
        if (!exists(selector)) return null
        return read(selector, INDEX_LIMIT).also { decodeSelection(it) }
    }

    private fun decodeSelection(bytes: ByteArray): Map<String, Any?> = Json.parse(bytes).obj().also {
        require(it.keys == setOf("schema", "operation", "worker", "sha256", "release", "monitor") &&
            it["schema"] == "selection@1" && it["release"] == "confirmed" && it["monitor"] == "sound")
        attemptId(it["operation"].str())
        attemptId(it["worker"].str())
        digestId(it["sha256"].str())
        require(canonical(it).contentEquals(bytes))
    }

    private fun verify(folder: File, sha256: String, collect: ((String, ByteArray) -> Unit)? = null): DiagnosticReport {
        requireDirectory(folder)
        val manifest = read(File(folder, "report.json"), DiagnosticReportCodec.MAX_DOCUMENT)
        require(Json.sha256(manifest) == sha256)
        val report = DiagnosticReportCodec.decode(manifest)
        require(manifest.size + report.receipts.values.sumOf { it.byteCount.toLong() } <= STAGE_LIMIT)
        val expected = report.receipts.keys.map { "$it.evidence" }.toSet() + "report.json"
        require(folder.list()?.toSet() == expected) { "Unexpected staged files" }
        val inputs = report.receipts.mapValues { (id, receipt) ->
            RetainedEvidence(receipt, read(File(folder, "$id.evidence"), receipt.byteCount))
        }
        eligibility.validate(report, inputs)
        collect?.let { emit ->
            emit("report.json", manifest)
            inputs.forEach { (id, input) -> emit("$id.evidence", input.bytes) }
        }
        return report
    }

    private fun budget(additional: Long) {
        var files = 0
        var bytes = 0L
        root.walkTopDown().maxDepth(4).forEach { entry ->
            require(++files <= 2048 && !Files.isSymbolicLink(entry.toPath()))
            if (entry.isFile) {
                bytes += entry.length()
                require(bytes <= STORE_LIMIT)
            }
        }
        require(bytes + additional <= STORE_LIMIT && usableBytes(root) >= FREE_RESERVE + additional) {
            "Insufficient diagnostic report storage"
        }
    }

    private fun exists(file: File) = Files.exists(file.toPath(), NOFOLLOW_LINKS)

    private fun requireDirectory(file: File) {
        require(Files.isDirectory(file.toPath(), NOFOLLOW_LINKS)) { "Invalid diagnostic store directory" }
    }

    private fun read(file: File, max: Int): ByteArray {
        val path = file.toPath()
        require(Files.isRegularFile(path, NOFOLLOW_LINKS))
        val size = Files.size(path)
        require(size in 1..max.toLong())
        return DataInputStream(Files.newInputStream(path, READ, NOFOLLOW_LINKS)).use { input ->
            ByteArray(size.toInt()).also { input.readFully(it); require(input.read() == -1) }
        }
    }

    private fun writeNew(file: File, bytes: ByteArray) {
        require(file.createNewFile())
        FileOutputStream(file).use {
            it.write(bytes)
            it.fd.sync()
        }
    }
}
