package org.perfettolab.foundation

import android.app.Service
import android.content.Intent
import android.os.*
import android.system.ErrnoException
import android.system.Os
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import perfettolab.ExtractionAssembler
import perfettolab.Json
import perfettolab.WindowAssembler
import perfettolab.DiagnosticPipeline
import perfettolab.WindowEvidence

internal object WorkerProtocol { const val START=1; const val CANCEL=2; const val RESULT=3; const val STARTED=4; const val TEST_HANG=5; const val TEST_CRASH=6 }

/** One attempt per short-lived process. No trace bytes or SQL rows are sent through Binder. */
class ProcessingWorker : Service() {
    private val started=AtomicBoolean(false)
    private val finished=AtomicBoolean(false)
    private val processing=Executors.newSingleThreadExecutor()
    private val monitor=Executors.newSingleThreadScheduledExecutor()
    private val profileWriter=Executors.newSingleThreadExecutor()
    private val profilePending=AtomicBoolean(false)
    private var profile: StageProfile?=null
    private var client: Messenger?=null
    private var token: String=""
    private val minAvailable = AtomicLong(Long.MAX_VALUE)
    private val peakWorker = AtomicLong(-1)
    @Volatile private var snapshotDigest = "unavailable"
    @Volatile private var initialAvailable: Long? = null
    private val oomUnavailable=AtomicBoolean(false)
    private var ownershipFile: RandomAccessFile?=null
    private var ownershipLock: FileLock?=null
    private fun proc(path: String, key: String): Long? = ProcessingSafety.readProc({ File(path).readText() },key)
    private fun send(code: Int, reason: String = "") {
        runCatching { client?.send(Message.obtain(null, code).apply { data=Bundle().apply { putString("token",token); putString("reason",reason.take(500)); putString("memory_metrics", "Worker preflight ${initialAvailable ?: "unavailable"} KiB; minimum sampled available ${minAvailable.get().takeUnless { it == Long.MAX_VALUE } ?: "unavailable"} KiB; peak RSS ${peakWorker.get().takeIf { it >= 0 } ?: "unavailable"} KiB; input SHA-256 $snapshotDigest"); putString("warning",if (oomUnavailable.get()) "OOM counter unavailable during this attempt" else "") } }) }
    }
    private fun terminate(reason: String) {
        if (finished.compareAndSet(false,true)) { send(WorkerProtocol.RESULT,reason); Process.killProcess(Process.myPid()) }
    }
    private val handler=object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            when(msg.what) {
                WorkerProtocol.CANCEL -> terminate("cancelled")
                WorkerProtocol.TEST_HANG, WorkerProtocol.TEST_CRASH -> {
                    if (!BuildConfig.DEBUG || !started.compareAndSet(false,true)) return
                    token=msg.data.getString("token") ?: run { Process.killProcess(Process.myPid()); return }
                    if(!token.matches(Regex("[0-9a-f-]{36}"))) { Process.killProcess(Process.myPid()); return }
                    client=msg.replyTo
                    profile=runCatching { StageProfile(File(noBackupFilesDir,"processing-profiles/$token.txt"),token,{ SystemClock.elapsedRealtime() },{ proc("/proc/meminfo","MemAvailable") to proc("/proc/self/status","VmRSS") },buildMode=BuildConfig.BUILD_TYPE,timeoutMs=BuildConfig.PROCESSING_TIMEOUT_MS) }.getOrNull()
                    runCatching { profile?.enter(if(msg.what==WorkerProtocol.TEST_HANG) "debug_simulated_block" else "debug_simulated_worker_death") }
                    if (msg.what==WorkerProtocol.TEST_CRASH) Process.killProcess(Process.myPid())
                    else processing.execute { java.util.concurrent.CountDownLatch(1).await() }
                }
                WorkerProtocol.START -> {
                    if (!started.compareAndSet(false,true)) return
                    client=msg.replyTo ?: run { Process.killProcess(Process.myPid()); return }
                    token=msg.data.getString("token") ?: run { terminate("invalid attempt"); return }
                    if (!token.matches(Regex("[0-9a-f-]{36}"))) { terminate("invalid attempt"); return }
                    val timeoutMs=msg.data.getLong("timeout_ms",BuildConfig.PROCESSING_TIMEOUT_MS)
                    if (timeoutMs != BuildConfig.PROCESSING_TIMEOUT_MS && timeoutMs != BuildConfig.EXTENDED_PROCESSING_TIMEOUT_MS) { terminate("invalid timeout"); return }
                    profile=runCatching { StageProfile(File(noBackupFilesDir,"processing-profiles/$token.txt"),token,{ SystemClock.elapsedRealtime() },{ proc("/proc/meminfo","MemAvailable") to proc("/proc/self/status","VmRSS") },msg.data.getLong("preflight_kib",-1).takeIf { it>=0 },BuildConfig.BUILD_TYPE,timeoutMs) }.getOrNull()
                    val capture = if (msg.data.containsKey("capture_id")) {
                        try { CaptureIdentity(requireNotNull(msg.data.getString("capture_id")), msg.data.getLong("capture_bytes"), requireNotNull(msg.data.getString("capture_sha256"))) }
                        catch (_: IllegalArgumentException) { terminate("invalid capture identity"); return }
                    } else null
                    val extracting=msg.data.getBoolean("extract",false)
                    val full=msg.data.getBoolean("full",false)
                    val probes=msg.data.getBoolean("probes",false)
                    val packageName=msg.data.getString("package")
                    if(probes && (!BuildConfig.DEBUG || !extracting || full)) { terminate("invalid profiling request"); return }
                    if(full && !extracting) { terminate("invalid diagnostic request"); return }
                    if (extracting && (packageName==null || !token.matches(Regex("[0-9a-f-]{36}")))) { terminate("invalid extraction request"); return }
                    try { client!!.binder.linkToDeath({ Process.killProcess(Process.myPid()) },0) } catch (_: Exception) { Process.killProcess(Process.myPid()); return }
                    @Suppress("DEPRECATION") val fd=msg.data.getParcelable<ParcelFileDescriptor>("trace") ?: run { terminate("missing trace descriptor"); return }
                    val maxSize=ProcessingSafety.traceLimit(extracting, full && memoryQualificationEnabled())
                    val size=try { TraceInput.size(fd,maxSize,"Worker") } catch(e: Exception) { fd.close(); terminate(e.message ?: "Worker descriptor unavailable"); return }
                    try {
                        ownershipFile=RandomAccessFile(File(noBackupFilesDir,"processing-worker.lock"),"rw")
                        ownershipLock=ownershipFile!!.channel.tryLock()
                        if (ownershipLock==null) { fd.close(); terminate("another worker owns the processing lock"); return }
                    } catch (_: Exception) { fd.close(); terminate("worker ownership lock unavailable"); return }
                    val available=proc("/proc/meminfo","MemAvailable"); val oom=proc("/proc/vmstat","oom_kill")
                    if (oom==null) oomUnavailable.set(true)
                    if (available==null) { fd.close(); terminate("available memory measurement unavailable"); return }
                    initialAvailable = available
                    minAvailable.set(available)
                    val configuration = MemoryConfiguration.decode(msg.data.getString("memory_config"), memoryQualificationEnabled())
                    if (configuration == null) { fd.close(); terminate("invalid memory configuration"); return }
                    val qualification = memoryQualificationEnabled()
                    val required = ProcessingSafety.requiredPreflight(configuration)
                    if (available < required) { fd.close(); terminate("Worker preflight available memory $available KiB; required $required KiB"); return }
                    val baseline=AtomicLong(oom ?: -1L)
                    fun trackedOom(sample: Long?): Long? {
                        val previous=baseline.get()
                        if(sample==null) { oomUnavailable.set(true); return previous.takeIf { it>=0 } }
                        if(previous<0 || sample<previous) { if(previous>=0) oomUnavailable.set(true); baseline.set(sample); return sample }
                        return previous
                    }
                    val start=SystemClock.elapsedRealtime()
                    val first=SafetySample(available,proc("/proc/self/status","VmRSS"),proc("/proc/vmstat","oom_kill"),0)
                    val initial=ProcessingSafety.check(first,trackedOom(first.oomKills),timeoutMs,configuration,qualification)
                    if (initial!=SafetyDecision.CONTINUE) { fd.close(); terminate("initial monitoring: $initial"); return }
                    peakWorker.set(first.workerRssKiB!!)
                    val sampledPeakRss = peakWorker
                    val lastSample=AtomicLong(start)
                    val lastCheckpoint=AtomicLong(start)
                    // Monitor independently of the native thread. Missing telemetry fails closed.
                    monitor.scheduleAtFixedRate({
                        val now=SystemClock.elapsedRealtime()
                        if (now-lastSample.getAndSet(now)>4_000) { terminate("stopped: monitoring gap"); return@scheduleAtFixedRate }
                        val sample=SafetySample(proc("/proc/meminfo","MemAvailable"),proc("/proc/self/status","VmRSS"),proc("/proc/vmstat","oom_kill"),now-start)
                        sample.workerRssKiB?.let { value -> sampledPeakRss.updateAndGet { prior -> maxOf(prior,value) } }
                        sample.availableKiB?.let { value -> minAvailable.updateAndGet { minOf(it, value) } }
                        profile?.observe(sample.workerRssKiB)
                        if(now-lastCheckpoint.get()>=10_000 && profilePending.compareAndSet(false,true)) {
                            lastCheckpoint.set(now); profileWriter.execute { try { runCatching { profile?.checkpoint() } } finally { profilePending.set(false) } }
                        }
                        val decision=ProcessingSafety.check(sample,trackedOom(sample.oomKills),timeoutMs,configuration,qualification)
                        if (decision!=SafetyDecision.CONTINUE) terminate("stopped: $decision")
                    },0,1,TimeUnit.SECONDS)
                    send(WorkerProtocol.STARTED,if (oomUnavailable.get()) "OOM counter unavailable" else "OOM counter monitored")
                    processing.execute {
                        var analysisStatus: String?=null
                        var metadata: String? = null
                        lateinit var inputDigest: String
                        fun stage(name: String) { runCatching { profile?.enter(name) } }
                        val outcome=runCatching {
                            stage("descriptor_validation")
                            fd.use {
                                try { Os.fstat(it.fileDescriptor) } catch (e: ErrnoException) { error("Worker descriptor fstat failed (errno=${e.errno}: ${e.message})") }
                                stage("native_initialization")
                                NativeProcessor().use { processor ->
                                    stage("trace_ingestion_and_finalization")
                                    inputDigest = TraceInput.ingestSnapshot(it, cacheDir, size, maxSize) { snapshot, digest ->
                                        snapshotDigest = digest
                                        capture?.verify(size, digest)
                                        if (full && packageName != null) {
                                            stage("target_metadata_check")
                                            metadata = TraceMetadataProbe(size,packageName) { at,buffer,count ->
                                                Os.pread(snapshot.fileDescriptor,buffer,0,count,at)
                                            }.inspect()
                                        }
                                        stage("native_ingestion")
                                        processor.loadTraceDescriptor(snapshot.fd, size, maxSize)
                                    }
                                    stage("trace_bounds")
                                    check(TraceInput.size(it,maxSize,"Worker final") == size) { "Worker: trace size changed during ingestion (expected=$size bytes)" }
                                    val bounds=processor.queryOne("SELECT end_ts - start_ts FROM trace_bounds")?.singleOrNull() as? Long
                                    check(bounds != null && bounds > 0) { "Trace has no positive time range" }
                                    if(probes) {
                                        val template=assets.open("phase03d1_windows.sql").bufferedReader().use { it.readText() }
                                        val sql=WindowAssembler.render(template,packageName!!)
                                        val marker="records(candidate_id,section,entity_id,related_id,name,ts_ns,end_ns,n1,n2,n3,value,unit,detail) AS ("
                                        check(sql.indexOf(marker)>=0 && sql.indexOf(marker)==sql.lastIndexOf(marker)) { "Window probe template mismatch" }
                                        val prefix=sql.substringBefore(marker).trimEnd().removeSuffix(",")
                                        val probesToRun=listOf(
                                            "candidate_windows" to "SELECT count(*) FROM windows",
                                            "target_cpu" to "SELECT count(*),coalesce(sum(clipped_ns),0),coalesce(sum(event_count),0) FROM thread_cpu",
                                            "runnable" to "SELECT count(*),coalesce(sum(clipped_ns),0),coalesce(sum(event_count),0) FROM thread_runnable",
                                            "other_cpu" to "SELECT count(*),coalesce(sum(clipped_ns),0),coalesce(sum(event_count),0) FROM other_cpu",
                                            "memory" to "SELECT count(*),count(value) FROM memory_samples",
                                            "incomplete_sched" to "SELECT count(*) FROM windows w JOIN sched s ON s.dur<0 AND s.ts<w.window_end_ns JOIN thread t USING(utid) JOIN app a USING(upid)",
                                            "incomplete_runnable" to "SELECT count(*) FROM windows w JOIN thread_state s ON s.dur<0 AND s.ts<w.window_end_ns JOIN thread t USING(utid) JOIN app a USING(upid) WHERE s.state IN ('R','R+')"
                                        )
                                        for((name,query) in probesToRun) { stage("probe_$name"); check(processor.queryOne(prefix+"\n"+query)!=null) { "Window probe returned no result: $name" } }
                                    } else if (extracting) {
                                        val sql=ExtractionAssembler.render(assets.open("phase03a_extract.sql").bufferedReader().use { r -> r.readText() },packageName!!)
                                        val rows=ArrayList<List<String>>()
                                        var extractionSchemaChecked=false
                                        stage("phase03a_sql_and_jni")
                                        processor.queryRows(sql) { columns, row ->
                                            check(rows.size < 10_000) { "Extraction row limit exceeded" }
                                            rows.add(ExtractionRows.convert(columns,row,validateSchema=!extractionSchemaChecked)); extractionSchemaChecked=true
                                        }
                                        stage("phase03a_assembly")
                                        val evidence=ExtractionAssembler.assemble(packageName,rows.asSequence(),true)
                                        stage("phase03a_serialization")
                                        val bytes=Json.canonical(evidence)
                                        check(bytes.size <= 5_000_000) { "Evidence output limit exceeded" }
                                        val dir=File(noBackupFilesDir,"extraction-evidence"); check(dir.isDirectory || dir.mkdirs()) { "Evidence directory unavailable" }
                                        if(full) {
                                            val windowSql=WindowAssembler.render(assets.open("phase03d1_windows.sql").bufferedReader().use { r -> r.readText() },packageName)
                                            val windowRows=ArrayList<List<String>>()
                                            var windowSchemaChecked=false
                                            stage("phase03d1_query_start")
                                            processor.queryRows(windowSql, onStarted={ stage("phase03d1_cursor_iteration_and_conversion") }) { columns,row -> check(windowRows.size<10_000) { "Window row limit exceeded" }; windowRows.add(ExtractionRows.convert(columns,row,true,!windowSchemaChecked)); windowSchemaChecked=true }
                                            stage("phase03d1_assembly")
                                            val windowEvidence=WindowAssembler.assemble(packageName,windowRows.asSequence())
                                            stage("phase03d1_serialization")
                                            val windows=Json.canonical(windowEvidence)
                                            check(windows.size<=5_000_000) { "Window evidence limit exceeded" }
                                            stage("diagnostic_pipeline")
                                            val report=DiagnosticPipeline.analyze(bytes,windows)
                                            check(!report.hasFailure()) { "Diagnostic pipeline failed" }
                                            analysisStatus=report.status
                                            stage("phase04a_presentation_query")
                                            val selected = WindowEvidence.decode(windows)
                                            var validatedStages: List<Map<String,Any?>> = emptyList()
                                            val graphics = runCatching {
                                                if (selected.candidates.isEmpty()) mapOf("schema_version" to "phase04a-1", "availability" to "not_assessed", "reason" to "No selected presentation windows", "windows" to emptyList<Any>())
                                                else {
                                                    val template = assets.open("phase04a_presentation_stages.sql").bufferedReader().use { r -> r.readText() }
                                                    val query = PresentationStages.render(template, selected)
                                                    val rows = ArrayList<Map<String, Any?>>()
                                                    processor.queryRows(query) { columns, row ->
                                                        check(rows.size < 266) { "Presentation row limit exceeded" }
                                                        rows.add(PresentationStages.collect(columns, row))
                                                    }
                                                    PresentationStages.assemble(selected, rows).also { validatedStages = rows }
                                                }
                                            }.getOrElse { mapOf("schema_version" to "phase04a-1", "availability" to "unavailable", "reason" to "Presentation-stage extraction was unavailable or failed validation", "windows" to emptyList<Any>()) }
                                            stage("phase04b_rendering_query")
                                            val rendering = runCatching {
                                                val template = assets.open("phase04b_rendering_markers.sql").bufferedReader().use { it.readText() }
                                                val query = RenderingEvidence.render(template, packageName)
                                                val rows = ArrayList<Map<String, Any?>>()
                                                processor.queryRows(query) { columns, row ->
                                                    check(rows.size < 154) { "Rendering row limit exceeded" }
                                                    rows.add(RenderingEvidence.collect(columns, row))
                                                }
                                                RenderingEvidence.assemble(packageName, selected, rows)
                                            }.getOrElse { mapOf("schema_version" to "phase04b-1", "availability" to "unavailable", "reason" to "Rendering extraction was unavailable or failed validation") }
                                            stage("retained_system_scheduling")
                                            val systemScheduling = RetainedScheduling.extract(processor)
                                            stage("retained_blocking_inventory")
                                            val blocking = try { RetainedBlocking.extract(processor,
                                                assets.open("retained_blocking.sql").bufferedReader().use { it.readText() }, packageName) }
                                            catch (_: Exception) { RetainedBlocking.inventory(emptyList(),"query-failed") }
                                            stage("independent_projections")
                                            val families = try {
                                                WorkerFamilies.extract(processor,token,inputDigest,size,selected,evidence,
                                                    validatedStages,blocking,assets.open("retained_direct.sql").bufferedReader().use { it.readText() })
                                            } catch (_: Exception) { mapOf("attribution" to "unavailable") }
                                            stage("report_serialization")
                                            val recorderProof = capture?.let { origin ->
                                                val receipt = File(noBackupFilesDir,"managed/receipt.json")
                                                check(receipt.length() in 1..16384)
                                                val fields = Json.parse(receipt.readBytes()) as Map<*,*>
                                                EvidencePublication.verifyRecorder(fields,origin)
                                                check("target" !in fields || fields["target"] == packageName) { "Capture target changed" }
                                                fields
                                            }
                                            val snapshot = mapOf("schema" to "saved-snapshot@1", "worker_attempt" to token,
                                                "bytes" to size.toString(), "sha256" to inputDigest) +
                                                (capture?.let { mapOf("recorder" to recorderProof,"capture_attempt" to it.attempt, "capture_sha256" to it.sha256, "capture_bytes" to it.bytes.toString()) } ?: emptyMap())
                                            val finalFields = if (recorderProof?.get("incomplete") == true) {
                                                analysisStatus = "partial"
                                                report.fields + ("status" to "partial")
                                            } else report.fields
                                            val reportBytes=Json.canonical(finalFields + mapOf("trace_input" to snapshot, "raw_metadata_check" to metadata, "retained_families_v1" to families,
                                                "wp3_comparison_v1" to FrozenParity.assess(inputDigest,size,packageName,families),
                                                "blocking_inventory" to blocking, "system_scheduling" to systemScheduling,
                                                "presentation_stages" to graphics, "rendering_evidence" to rendering))
                                            check(reportBytes.size<=5_000_000) { "Report output limit exceeded" }
                                            val stage=File(dir,"$token.staging"); check(stage.mkdir()) { "Attempt staging already exists" }
                                            stage("temporary_output_write")
                                            try {
                                                for((name,data) in listOf("evidence.json" to bytes,"windows.json" to windows,"report.json" to reportBytes)) {
                                                    val file=File(stage,name); check(file.createNewFile()) { "Attempt output already exists" }
                                                    file.outputStream().use { out -> out.write(data); out.fd.sync() }
                                                }
                                            } catch(e: Exception) { stage.deleteRecursively(); throw e }
                                        } else {
                                            stage("temporary_output_write")
                                            val temp=File(dir,"$token.tmp"); check(temp.createNewFile()) { "Attempt output already exists" }
                                            try { temp.outputStream().use { out -> out.write(bytes); out.fd.sync() } } catch(e: Exception) { temp.delete(); throw e }
                                        }
                                    }
                                    stage("native_processor_cleanup")
                                }
                            }
                            // An input descriptor alone cannot prove that the recording was complete.
                            stage("worker_cleanup")
                            val metrics="input SHA-256 $inputDigest ($size bytes); elapsed ${SystemClock.elapsedRealtime()-start} ms; sampled peak worker RSS ${sampledPeakRss.get()} KiB"
                            if(probes) "partial: debug window probes finished; no diagnostic report generated; $metrics" else if(full) "complete: diagnostic prepared; analysis $analysisStatus; recording completeness is unverified; $metrics" else if (extracting) "complete: extraction prepared; recording completeness is unverified; $metrics" else "partial: ingestion returned; recording completeness is unverified; $metrics"
                        }.getOrElse { "failed: ${it.message ?: it.javaClass.simpleName}" }
                        terminate(outcome)
                    }
                }
                else -> super.handleMessage(msg)
            }
        }
    }
    private val messenger=Messenger(handler)
    override fun onBind(intent: Intent?): IBinder = messenger.binder
    override fun onUnbind(intent: Intent?): Boolean { Process.killProcess(Process.myPid()); return false }
    override fun onDestroy() { monitor.shutdownNow(); profileWriter.shutdownNow(); processing.shutdownNow(); if (started.get()) Process.killProcess(Process.myPid()); super.onDestroy() }
}
