package org.perfettolab.foundation

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import perfettolab.Json

/** Reads only the explicitly published bundle; never promotes orphan or staging directories. */
internal data class SavedDiagnosticReport(val attempt: String, val evidence: ByteArray, val windows: ByteArray, val report: ByteArray, val screen: ScreenReport)

internal object SavedDiagnosticReports {
    fun load(root: File, legacy: () -> PublicationSelection): SavedDiagnosticReport = load(root, null, legacy)

    fun load(root: File, expectedAttempt: String?, legacy: () -> PublicationSelection): SavedDiagnosticReport {
        val id = PublicationIndex.read(root, legacy).bundle ?: error("No completed diagnostic report has been saved.")
        require(expectedAttempt == null || id == expectedAttempt) { "The saved report changed. Choose the report again." }
        val directory = File(root, "extraction-evidence/$id/bundle")
        fun read(name: String): ByteArray {
            val file = File(directory, name)
            require(file.isFile && file.length() in 1..5_000_000) { "Saved report is incomplete or missing $name." }
            return file.readBytes()
        }
        val evidence = read("evidence.json")
        val windows = read("windows.json")
        val report = read("report.json")
        val e = Json.parse(evidence) as? Map<*, *> ?: error("Invalid evidence.")
        val w = Json.parse(windows) as? Map<*, *> ?: error("Invalid windows.")
        val r = Json.parse(report) as? Map<*, *> ?: error("Invalid report.")
        EvidencePublication.verifySnapshot(r, id)
        require(e["schema_version"] == "phase03a-1" && w["schema_version"] == "phase03d1-1" && r["schema_version"] == "phase03e-1") { "Saved report has an incompatible version." }
        require(e["application_package"] is String && e["application_package"] == w["application_package"] && e["application_package"] == r["application_package"]) { "Saved report application does not match its evidence." }
        require(r["status"] in setOf("complete", "partial") && r["analysis_id"] is String && r["quality"] is Map<*, *> && r["findings"] is Map<*, *>) { "Saved report is incomplete." }
        val stages = r["stages"] as? Map<*, *> ?: error("Saved report stages are missing.")
        for (name in listOf("extraction", "quality", "findings", "windows", "stutter"))
            require((stages[name] as? Map<*, *>)?.get("status") in setOf("complete", "partial", "unavailable")) { "Saved report has an incomplete stage." }
        val hashes = ((r["provenance"] as? Map<*, *>)?.get("input_sha256") as? Map<*, *>) ?: error("Saved report hashes are missing.")
        require(hashes["extraction"] == Json.sha256(evidence) && hashes["windows"] == Json.sha256(windows)) { "Saved report evidence failed its integrity check." }
        val screen = decode(report, evidence, windows)
        require(screen.status in setOf("complete", "partial")) { "Saved report is not complete." }
        return SavedDiagnosticReport(id, evidence, windows, report, screen)
    }

    /** Fully construct the archive before opening a user-selected output document. */
    fun archive(bundle: SavedDiagnosticReport): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            for ((name, content) in listOf("evidence.json" to bundle.evidence, "windows.json" to bundle.windows, "report.json" to bundle.report)) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content)
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }
}
