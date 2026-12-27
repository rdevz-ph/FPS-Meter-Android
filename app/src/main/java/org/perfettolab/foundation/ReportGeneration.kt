package org.perfettolab.foundation

import perfettolab.DiagnosticPipeline
import java.io.File
import java.util.UUID

internal object ReportGeneration {
    data class Output(val file: File, val display: ScreenReport, val status: String)
    fun generate(input: ByteArray, windows: ByteArray?, directory: File): Output {
        val report=DiagnosticPipeline.analyze(input,windows)
        check(!report.hasFailure()) { "Diagnostic input or stage failed validation" }
        val bytes=report.canonicalBytes(); check(bytes.size<=5_000_000) { "Report exceeds 5 MB" }
        val display=decode(bytes)
        check(directory.isDirectory || directory.mkdirs()) { "Report storage unavailable" }
        val id=UUID.randomUUID().toString(); val temp=File(directory,"$id.tmp")
        check(temp.createNewFile()) { "Report attempt already exists" }
        val destination=File(directory,"$id/report.json")
        try {
            temp.outputStream().use { out -> out.write(bytes); out.fd.sync() }
            EvidencePublication.finish(temp,destination,true)
        } catch(e: Exception) { temp.delete(); throw e }
        return Output(destination,display,report.status)
    }
}
