package org.perfettolab.foundation

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import perfettolab.Json

/** Each attempt atomically reserves a private directory before publishing within it. */
internal object EvidencePublication {
    /** Older bundles predate private-snapshot provenance. Validate it whenever supplied. */
    fun verifyRecorder(fields: Map<*,*>, origin: CaptureIdentity) {
        require(fields["attempt"] == origin.attempt && fields["binderExit"] == true &&
            fields["route"] == "shizuku-shell-2000" &&
            fields["bytes"] == origin.bytes.toString() && fields["sha256"] == origin.sha256)
        val b2 = fields["ownership"] == org.perfettolab.acquisitionresearch.RetainedB2.STRATEGY
        if (b2) org.perfettolab.acquisitionresearch.RetainedB2.verifySaved(fields,origin.bytes)
        else require(("ownership" !in fields || fields["ownership"] == "exact-v1") &&
            fields["flags"] == "127" && fields["session"].toString().toLong() > 0)
        val seconds = fields["requestedSeconds"].toString().toInt()
        require(seconds in setOf(5,30,60) && fields["duration_ms"] == (seconds*1000).toString())
        val revision = if ("wire_revision" in fields) fields["wire_revision"].toString().toInt() else 1
        require(revision in 1..2)
        val expanded = revision == 2 && fields["requested_profile"] == "DIAGNOSTIC"
        if (revision == 2) require("requested_profile" in fields && "incomplete" in fields && "capacity" in fields)
        val elapsed = fields["capture_ms"].toString().toLong()
        if ("incomplete" in fields || "stop" in fields) {
            val stop = fields["stop"].toString().toInt()
            require(fields["incomplete"] == (stop != 0 || elapsed < seconds*1000L))
            if (!b2) require(org.perfettolab.acquisitionresearch.RecorderProof.retainable(127,stop,
                fields["session"].toString().toLong(),true,seconds,elapsed,origin.bytes,fields["errno"].toString().toInt(),expanded))
            if (revision == 2) require(fields["termination"] == org.perfettolab.acquisitionresearch.RecorderProof.endReason(
                stop,elapsed,seconds*1000L,origin.bytes,fields["capacity"].toString().toLong()))
        } else require(elapsed >= seconds*1000L)
        val mask = if ("source_mask_v1" in fields) fields["source_mask_v1"].toString().toInt() else 0
        if ("requested_profile" in fields) {
            require("source_mask_v1" in fields)
            CaptureSelection.valueOf(fields["requested_profile"].toString()).validate(mask)
        }
        require(mask == 0 || "capacity" in fields && "incomplete" in fields)
        val config = com.rdevzph.fpsmeter.capability.SchedulingCaptureConfig
        val attempt = java.util.UUID.fromString(origin.attempt)
        val wire = if (revision == 2) config.configured(attempt,seconds,mask) else config.previous(attempt,seconds,mask)
        val capacity = config.capacity(seconds,expanded)
        if ("capacity" in fields) {
            val configuration = MemoryConfiguration.valueOf(fields["configuration"].toString())
            val profile = org.perfettolab.acquisitionresearch.CaptureProfile.select(seconds, configuration == MemoryConfiguration.D, true)
            require(fields["start_limit"] == profile.startBytes().toString() && fields["stop_limit"] == profile.stopBytes().toString()) { "Invalid recorder limits" }
            perfettolab.ExtractionAssembler.render("{{PACKAGE_LITERAL}}",fields["target"] as String)
            require(fields["capacity"] == capacity.toString() && origin.bytes < capacity &&
                fields["digest"] == Json.sha256(wire)) { "Capture profile or capacity mismatch" }
        } else {
            require(origin.bytes < (8L shl 20) && (fields["digest"] == Json.sha256(wire) ||
                fields["digest"] == com.rdevzph.fpsmeter.capability.SchedulingCaptureConfig.legacyDigest(
                    java.util.UUID.fromString(origin.attempt),seconds))) { "Unknown legacy recording profile" }
        }
    }
    fun verifySnapshot(report: Map<*, *>, attempt: String) {
        if ("wp3_comparison_v1" in report) require("trace_input" in report && "retained_families_v1" in report)
        if ("trace_input" !in report) return
        val receipt = report["trace_input"] as? Map<*, *> ?: error("Invalid trace receipt")
        require(receipt["schema"] == "saved-snapshot@1" && receipt["worker_attempt"] == attempt)
        val size = (receipt["bytes"] as? String)?.toLongOrNull() ?: error("Invalid trace size")
        require(size in 1L..ProcessingSafety.EXPANDED_TRACE_BYTES)
        require((receipt["sha256"] as? String)?.matches(Regex("[a-f0-9]{64}")) == true)
        if ("retained_families_v1" in report) {
            val entries = report["retained_families_v1"] as? Map<*,*> ?: error("Invalid family envelope")
            require(entries.size in 1..11)
            entries.values.forEach {
                if (it is String) require(it in setOf("unavailable","unique-target-unconfirmed","result-budget-exceeded","insufficient-or-inconsistent-evidence"))
                else WorkerFamilies.verify(it,attempt,receipt["sha256"] as String,size,report["application_package"] as String)
            }
            if ("wp3_comparison_v1" in report) require(report["wp3_comparison_v1"] ==
                FrozenParity.assess(receipt["sha256"] as String,size,report["application_package"] as String,entries))
        }
        if (listOf("capture_attempt", "capture_sha256", "capture_bytes").any(receipt::containsKey)) {
            val origin = CaptureIdentity(receipt["capture_attempt"] as? String ?: error("Missing capture attempt"),
                (receipt["capture_bytes"] as? String)?.toLongOrNull() ?: error("Missing capture size"),
                receipt["capture_sha256"] as? String ?: error("Missing capture digest"))
            origin.verify(size, receipt["sha256"] as String)
            if ("recorder" in receipt) {
                val recording = receipt["recorder"] as Map<*,*>
                verifyRecorder(recording,origin)
                if ("target" in recording) require(recording["target"] == report["application_package"])
            }
        }
    }

    fun bundle(stage: File, destination: File) {
        require(stage.isDirectory) { "Completed staging directory missing" }
        require(stage.parentFile?.canonicalFile==destination.parentFile?.canonicalFile) { "Bundle must remain in private storage" }
        for (name in listOf("evidence.json", "windows.json", "report.json")) {
            val file = File(stage, name)
            require(file.isFile && file.length() > 0) { "Completed bundle missing or empty: $name" }
        }
        fun document(name: String): Pair<ByteArray, Map<*, *>> {
            val file=File(stage,name)
            require(file.length()<=5_000_000) { "Bundle file too large: $name" }
            val bytes=file.readBytes()
            return bytes to (Json.parse(bytes) as? Map<*,*> ?: error("Invalid object: $name"))
        }
        val (evidence,e)=document("evidence.json")
        val (windows,w)=document("windows.json")
        val (_,r)=document("report.json")
        verifySnapshot(r, destination.name)
        require(e["schema_version"]=="phase03a-1" && w["schema_version"]=="phase03d1-1" && r["schema_version"]=="phase03e-1") { "Incompatible bundle schema" }
        require(e["application_package"] is String && e["application_package"]==w["application_package"] && e["application_package"]==r["application_package"]) { "Bundle application mismatch" }
        require(r["status"] in setOf("complete","partial")) { "Invalid diagnostic report status" }
        require(r["analysis_id"] is String && r["quality"] is Map<*,*> && r["findings"] is Map<*,*>) { "Diagnostic report is incomplete" }
        val stages=r["stages"] as? Map<*,*> ?: error("Diagnostic stages missing")
        for (name in listOf("extraction","quality","findings","windows","stutter")) {
            val status=(stages[name] as? Map<*,*>)?.get("status")
            require(status in setOf("complete","partial","unavailable")) { "Invalid diagnostic stage: $name" }
        }
        val hashes=((r["provenance"] as? Map<*,*>)?.get("input_sha256") as? Map<*,*>) ?: error("Report input hashes missing")
        require(hashes["extraction"]==Json.sha256(evidence) && hashes["windows"]==Json.sha256(windows)) { "Bundle evidence does not match report" }
        Files.createDirectory(destination.toPath())
        try { Files.move(stage.toPath(),File(destination,"bundle").toPath(),StandardCopyOption.ATOMIC_MOVE) }
        catch(e: Exception) { destination.delete(); throw e }
    }
    fun finish(temp: File, destination: File, completed: Boolean) {
        if (!completed) { temp.delete(); return }
        require(temp.isFile) { "Completed temporary evidence missing" }
        val directory=destination.parentFile ?: error("Evidence directory missing")
        require(directory.parentFile?.canonicalFile == temp.parentFile?.canonicalFile) { "Evidence must stay in its private staging directory" }
        Files.createDirectory(directory.toPath()) // exclusive reservation; never reuse an existing attempt
        try {
            Files.move(temp.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (e: Exception) {
            directory.delete() // only removes the empty directory created above
            throw e
        }
    }
}
