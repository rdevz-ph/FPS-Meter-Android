package org.perfettolab.foundation

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import perfettolab.Json
import android.content.Context

/** One durable selection record. A bundle is represented by its attempt ID only. */
internal data class PublicationSelection(val bundle: String? = null, val evidence: String? = null, val report: String? = null)

internal object PublicationIndex {
    private val idPattern = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    fun ownsAttempt(id: String, active: String?, owner: String?, stopped: Boolean): Boolean = !stopped && id==active && id==owner
    fun mayPublishDiagnostic(recovering: Boolean, cancelReason: String?, terminal: String?): Boolean =
        !recovering && cancelReason == null && terminal?.startsWith("complete: diagnostic") == true
    fun legacy(context: Context): PublicationSelection = legacy(context.getSharedPreferences("extraction_output",Context.MODE_PRIVATE).getString("latest",null), context.getSharedPreferences("diagnostic_output",Context.MODE_PRIVATE).getString("latest",null))
    private fun valid(s: PublicationSelection): PublicationSelection {
        require(s.bundle == null || (idPattern.matches(s.bundle) && s.evidence == null && s.report == null)) { "Invalid bundle selection" }
        require(s.evidence == null || s.evidence.matches(Regex("[0-9a-f-]{36}(?:\\.json|/(?:bundle/)?evidence\\.json)"))) { "Invalid evidence selection" }
        require(s.report == null || s.report.matches(Regex("(?:bundle:)?[0-9a-f-]{36}"))) { "Invalid report selection" }
        return s
    }
    fun legacy(evidence: String?, report: String?): PublicationSelection {
        val id = report?.removePrefix("bundle:")
        return if (report?.startsWith("bundle:")==true && evidence=="$id/bundle/evidence.json") valid(PublicationSelection(bundle=id))
        else valid(PublicationSelection(evidence=evidence,report=report))
    }
    @Synchronized fun read(root: File, legacy: () -> PublicationSelection): PublicationSelection {
        val file=File(root,"publication-selection.json")
        if (!file.exists()) return valid(legacy())
        require(file.length() in 1..4096) { "Invalid publication selection size" }
        val v=Json.parse(file.readBytes()) as? Map<*,*> ?: error("Invalid publication selection")
        require(v.keys == setOf("version","bundle","evidence","report") && v["version"]=="1") { "Invalid publication selection" }
        fun str(k: String): String? { val x=v[k]; require(x==null || x is String); return x as String? }
        return valid(PublicationSelection(str("bundle"),str("evidence"),str("report")))
    }
    @Synchronized fun update(root: File, legacy: () -> PublicationSelection, transform: (PublicationSelection) -> PublicationSelection, beforeMove: () -> Unit = {}) {
        val selection=valid(transform(read(root,legacy)))
        val bytes=Json.canonical(mapOf("version" to "1","bundle" to selection.bundle,"evidence" to selection.evidence,"report" to selection.report))
        val temp=File(root,".publication-${UUID.randomUUID()}.tmp")
        check(temp.createNewFile()) { "Cannot create publication selection" }
        try {
            temp.outputStream().use { it.write(bytes); it.fd.sync() }
            beforeMove()
            Files.move(temp.toPath(),File(root,"publication-selection.json").toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
        } finally { temp.delete() }
    }
    fun evidence(s: PublicationSelection): String? = s.bundle?.let { "$it/bundle/evidence.json" } ?: s.evidence
    fun report(s: PublicationSelection): String? = s.bundle?.let { "bundle:$it" } ?: s.report
    fun windows(s: PublicationSelection): String? = s.bundle?.let { "$it/bundle/windows.json" }
}
