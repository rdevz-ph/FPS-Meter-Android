package perfettolab

enum class StageStatus { complete, partial, unavailable, failed }
data class DiagnosticStage(val status: StageStatus, val reason: String? = null) {
    fun json(): Map<String,Any?> = mapOf("status" to status.name,"reason" to reason)
}
/** Versioned report envelope; nested phase contracts retain their own schema versions. */
data class DiagnosticReport(val fields: Map<String,Any?>) {
    val schemaVersion: String get() = fields.getValue("schema_version") as String
    val status: String get() = fields.getValue("status") as String
    fun json(): Map<String,Any?> = fields
    fun canonicalBytes(): ByteArray = Json.canonical(fields)
    fun hasFailure(): Boolean = status=="failed" || fields.getValue("stages").obj().values.any { it.obj()["status"]=="failed" }
}
object DiagnosticPipeline {
    fun analyze(extractionBytes: ByteArray, windowBytes: ByteArray? = null, association: String = "unverified", findingsConfig: FindingsConfig = FindingsConfig(), stutterConfig: StutterConfig = StutterConfig()): DiagnosticReport {
        require(association in setOf("unverified","historically_associated")) { "Unsupported provenance association" }
        findingsConfig.fraction(); stutterConfig.fraction()
        val hashes=mapOf("extraction" to Json.sha256(extractionBytes),"windows" to windowBytes?.let { Json.sha256(it) })
        val configs=mapOf("findings" to findingsConfig.json(),"stutter" to stutterConfig.json())
        val configHash=Json.sha256(Json.canonical(configs))
        val provenance=linkedMapOf<String,Any?>("input_sha256" to hashes,"input_bytes" to mapOf("extraction" to extractionBytes.size,"windows" to windowBytes?.size),"association" to association,"trace_provenance" to "not_cryptographically_verified","association_note" to if(association=="historically_associated") "Caller-supplied historical association is not cryptographic trace provenance." else "Input hashes identify evidence bytes only; trace provenance is unverified.","config_sha256" to configHash,"quality_sha256" to null)
        val stages=linkedMapOf<String,Any?>(); for(n in listOf("extraction","quality","findings","windows","stutter")) stages[n]=DiagnosticStage(StageStatus.unavailable,"Not attempted").json()
        fun stage(name: String,status: StageStatus,reason: String?=null) { stages[name]=DiagnosticStage(status,reason).json() }
        val sources=linkedMapOf<String,Any?>("extraction" to null,"windows" to null)
        val report=linkedMapOf<String,Any?>("schema_version" to "phase03e-1","status" to "failed","application_package" to null,
            "analysis_id" to Json.sha256(Json.canonical(mapOf("input_sha256" to hashes,"config_sha256" to configHash,"association" to association,"pipeline_version" to "phase03e-1"))),
            "provenance" to provenance,"parameters" to configs,"stages" to stages,"quality" to null,"metric_display_status" to null,"findings" to null,"stutter" to null,
            "source_refs" to mapOf("extraction" to "/provenance/input_sha256/extraction","windows" to "/provenance/input_sha256/windows","quality" to "/quality"),"source_limitations" to sources,
            "limitations" to listOf("Input hashes identify saved evidence, not the originating trace or processor.","Presentation intervals are not game-engine frame times; temporal co-occurrence does not establish cause.","Overlapping windows are not independent episodes; missing measurements are not zero."))
        val extraction: Extraction; val quality: QualityReport
        try {
            val tree=Json.parse(extractionBytes); ContractValidator.validate(tree,InputSchemas.extraction)
            extraction=EvidenceDecoder.decode(tree); quality=QualityAssessor.assess(extraction,hashes.getValue("extraction")!!)
            require(quality.extractionStatus=="valid") { quality.extractionError ?: "Invalid extraction" }
        } catch(e: Exception) {
            stage("extraction",StageStatus.failed,(e.message ?: "Invalid extraction").take(500)); stage("quality",StageStatus.unavailable,"Extraction failed validation")
            if(windowBytes==null) stage("windows",StageStatus.unavailable,"Optional window evidence not supplied")
            return DiagnosticReport(report)
        }
        stage("extraction",StageStatus.complete); stage("quality",StageStatus.complete)
        report["application_package"]=extraction.applicationPackage; sources["extraction"]=extraction.limitations; report["quality"]=quality.json()
        report["metric_display_status"]=quality.categories.mapValues { it.value.displayStatus() }
        val qhash=Json.sha256(quality.canonicalBytes()); provenance["quality_sha256"]=qhash
        try { report["findings"]=Findings.create(extraction,quality.json(),hashes.getValue("extraction")!!,qhash,findingsConfig); stage("findings",StageStatus.complete) }
        catch(e: Exception) { stage("findings",StageStatus.failed,(e.message ?: "Findings failed").take(500)) }
        if(windowBytes==null) {
            stage("windows",StageStatus.unavailable,"Optional window evidence not supplied"); stage("stutter",StageStatus.unavailable,"Optional window evidence not supplied")
        } else {
            try {
                val tree=Json.parse(windowBytes); ContractValidator.validate(tree,InputSchemas.windows)
                stage("windows",StageStatus.complete); sources["windows"]=tree.obj().getValue("limitations")
                val p=quality.categories.getValue("presentation")
                if(quality.overall==Classification.unusable || p.availability!=Availability.observed || p.classification==Classification.unusable) {
                    stage("windows",StageStatus.partial,"Contract valid; cross-input semantic checks were blocked by quality"); stage("stutter",StageStatus.unavailable,"Quality does not support presentation interpretation")
                } else {
                    val stutter=Stutter.build(WindowEvidence(tree.obj()),quality.json(),extraction,mapOf("windows" to hashes.getValue("windows")!!,"quality" to qhash,"extraction" to hashes.getValue("extraction")!!),stutterConfig).toMutableMap()
                    stutter.remove("global_integrity_warnings"); stutter["global_integrity_warnings_ref"]=mapOf("source" to "quality","pointer" to "/integrity_warnings")
                    report["stutter"]=stutter; stage("stutter",StageStatus.complete)
                }
            } catch(e: Exception) {
                sources["windows"]=null; stage("windows",StageStatus.failed,(e.message ?: "Invalid windows").take(500)); stage("stutter",StageStatus.unavailable,"Window evidence failed validation or consistency checks")
            }
        }
        report["status"]=if(stages.values.all { it.obj()["status"]=="complete" }) "complete" else "partial"
        return DiagnosticReport(report)
    }
}
