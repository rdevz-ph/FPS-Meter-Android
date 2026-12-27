package org.perfettolab.foundation

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.system.Os
import android.system.OsConstants
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import org.perfettolab.acquisitionresearch.ManagedRecorder
import perfettolab.Json
import java.io.File
import java.io.OutputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.UUID


internal enum class TraceExportFormat(val extension: String, val mimeType: String) {
    RAW("pftrace", "application/octet-stream"),
    BUNDLE("zip", "application/zip"),
    GZIP("pftrace.gz", "application/gzip")
}

internal data class TraceExportResult(val hasReport: Boolean, val originalSha256: String, val exportedSha256: String)

internal object ManagedTraceExport {
    fun picker(attempt: String, format: TraceExportFormat, token: UUID): Intent {
        require(UUID.fromString(attempt).toString() == attempt)
        return Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = format.mimeType
            putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            putExtra(Intent.EXTRA_TITLE, "perfetto-$attempt-$token.${format.extension}")
        }
    }

    fun write(
        directory: File, attempt: String, format: TraceExportFormat, resolver: ContentResolver,
        uri: Uri, report: SavedDiagnosticReport?, token: UUID, operation: ExportAttempt, progress: (String) -> Unit
    ): TraceExportResult {
        // Provider IDs may be opaque. Use the provider display name and the pinned
        // regular file to identify an empty destination created with this picker token.
        var held: ParcelFileDescriptor? = null
        var cleanupStatus = ExportCleanup.NOT_OPENED
        val expected = "perfetto-$attempt-$token.${format.extension}"
        fun name() = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull()
        fun cleanup(): ExportCleanup {
            val fd = held ?: return cleanupStatus
            if (!canRemoveExportDocument(uri.authority, name(), expected)) return ExportCleanup.CHANGED
            val first = Os.fstat(fd.fileDescriptor)
            val same = resolver.openFileDescriptor(uri, "r")?.use {
                val now = Os.fstat(it.fileDescriptor)
                now.st_dev == first.st_dev && now.st_ino == first.st_ino && now.st_nlink == 1L
            }
            if (same != true) return ExportCleanup.CHANGED
            return if (DocumentsContract.deleteDocument(resolver, uri)) ExportCleanup.REMOVED else ExportCleanup.REFUSED
        }
        return try {
            operation.run(::cleanup) {
                writeVerified(directory, attempt, format, resolver, uri, report, operation::checkpoint, { destination ->
                    cleanupStatus = when {
                        !isLocalExportProvider(uri.authority) -> ExportCleanup.PROVIDER
                        !canRemoveExportDocument(uri.authority, name(), expected) -> ExportCleanup.NAME
                        else -> {
                            held = runCatching {
                                val stat = Os.fstat(destination.fileDescriptor)
                                if (OsConstants.S_ISREG(stat.st_mode) && stat.st_size == 0L &&
                                    stat.st_ino > 0 && stat.st_nlink == 1L) {
                                    ParcelFileDescriptor.dup(destination.fileDescriptor)
                                } else null
                            }.getOrNull()
                            ExportCleanup.IDENTITY
                        }
                    }
                }, progress)
            }
        } finally {
            runCatching { held?.close() }
        }
    }

    private fun writeVerified(
        directory: File, attempt: String, format: TraceExportFormat, resolver: ContentResolver,
        uri: Uri, report: SavedDiagnosticReport?, cancelled: () -> Unit,
        pin: (ParcelFileDescriptor) -> Unit, progress: (String) -> Unit
    ): TraceExportResult {
        val complete = format == TraceExportFormat.BUNDLE
        val (identity, target) = ManagedRecorder.readSaved(directory)
        check(identity.attempt == attempt) { "The retained recording changed. Choose Export again." }
        val receiptFile = File(directory, "receipt.json")
        val length = receiptFile.length()
        check(length in 1..16384) { "Recording receipt exceeds its size limit." }
        val receipt = ByteArray(length.toInt())
        java.io.DataInputStream(receiptFile.inputStream()).use {
            it.readFully(receipt)
            check(it.read() == -1) { "Recording receipt changed." }
        }
        val proof = Json.parse(receipt) as Map<*, *>
        EvidencePublication.verifyRecorder(proof, identity)
        val matching = report?.takeIf {
            val parsed = Json.parse(it.report) as Map<*, *>
            val source = parsed["trace_input"] as? Map<*, *>
            parsed["application_package"] == target &&
                source?.get("capture_attempt") == identity.attempt &&
                source["sha256"] == identity.sha256 && source["bytes"].toString() == identity.bytes.toString() &&
                source["recorder"] == proof
        }
        val files = if (complete && matching != null) listOf(
            "report.json" to matching.report, "windows.json" to matching.windows, "evidence.json" to matching.evidence
        ) else emptyList()
        val buffer = ByteArray(64 * 1024)
        val outputHash = MessageDigest.getInstance("SHA-256")
        lateinit var outputDigest: ByteArray
        File(directory, "$attempt.pftrace").inputStream().use { source ->
            check(uri.scheme == ContentResolver.SCHEME_CONTENT) { "Choose a local document destination." }
            cancelled()
            // CREATE_DOCUMENT creates a unique document. Also refuse a nonempty result before opening for write.
            check(resolver.openInputStream(uri)?.use { it.read() == -1 } == true) {
                "Destination is unreadable or already contains data. Choose a new local document."
            }
            resolver.openFileDescriptor(uri, if (isLocalExportProvider(uri.authority)) "rw" else "w")?.use { destination ->
                check(destination.statSize <= 0) { "Destination is no longer empty." }
                pin(destination)
                cancelled()
                val outputBudget = when (format) {
                    TraceExportFormat.RAW -> identity.bytes
                    TraceExportFormat.BUNDLE -> identity.bytes + receipt.size + files.sumOf { it.second.size } + 65536L
                    TraceExportFormat.GZIP -> TraceGzip.outputLimit(identity.bytes)
                }
                val space = runCatching { Os.statvfs("/proc/self/fd/${destination.fd}") }.getOrNull()
                check(space == null || space.f_bavail.toDouble() * space.f_frsize >= outputBudget) {
                    "Insufficient space at the selected destination. Choose another local folder."
                }
                val output = DigestOutputStream(android.os.ParcelFileDescriptor.AutoCloseOutputStream(destination), outputHash)
                fun copyTrace(sink: OutputStream) {
                    val hash = MessageDigest.getInstance("SHA-256")
                    var copied = 0L
                    var nextUpdate = 0L
                    while (copied < identity.bytes) {
                        cancelled()
                        val count = source.read(buffer, 0, minOf(buffer.size.toLong(), identity.bytes - copied).toInt())
                        check(count > 0) { "Retained trace ended before its recorded size." }
                        hash.update(buffer, 0, count)
                        sink.write(buffer, 0, count)
                        copied += count
                        if (copied >= nextUpdate) {
                            progress("Exporting trace ${copied * 100 / identity.bytes}%")
                            nextUpdate = copied + 1024 * 1024
                        }
                    }
                    check(source.read() == -1 && hash.digest().hex() == identity.sha256) {
                        "Trace size or SHA-256 differs from the receipt."
                    }
                }
                if (complete) {
                    writeBundle(output, "$attempt.pftrace", listOf("receipt.json" to receipt) + files, cancelled, ::copyTrace)
                } else if (format == TraceExportFormat.GZIP) {
                    TraceGzip.encoder(output).use { copyTrace(it) }
                } else output.use { copyTrace(it) }
                cancelled()
                progress("Verifying exported document")
                val readback = MessageDigest.getInstance("SHA-256")
                var size = 0L
                resolver.openInputStream(uri)?.use { input ->
                    while (true) {
                        cancelled()
                        val count = input.read(buffer)
                        if (count < 0) break
                        check(count > 0) { "Destination read stalled" }
                        size += count
                        check(size <= outputBudget) { "Export exceeds its expected size." }
                        readback.update(buffer, 0, count)
                    }
                } ?: error("Could not read back the exported document.")
                outputDigest = outputHash.digest()
                check((format != TraceExportFormat.RAW || size == identity.bytes) && readback.digest().contentEquals(outputDigest)) {
                    "Destination failed checksum verification."
                }
                if (format == TraceExportFormat.GZIP) {
                    progress("Verifying decompressed trace")
                    resolver.openInputStream(uri)?.use {
                        TraceGzip.verify(it, identity.bytes, identity.sha256, cancelled)
                    } ?: error("Could not open compressed document for verification.")
                }
            } ?: error("Could not open destination for writing.")
        }
        return TraceExportResult(matching != null, identity.sha256, outputDigest.hex())
    }

    private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }
}
