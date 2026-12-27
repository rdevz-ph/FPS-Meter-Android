package org.perfettolab.foundation

import android.content.*
import android.net.Uri
import android.os.*
import java.io.File
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicLong
import perfettolab.ExtractionAssembler

internal object PersistentAttemptGate {
    @Synchronized fun claim(prefs: SharedPreferences, id: String): Boolean {
        if (prefs.contains("pending")) return false
        return prefs.edit().putString("pending",id).commit()
    }
    @Synchronized fun release(prefs: SharedPreferences, id: String): Boolean {
        if (prefs.getString("pending",null)!=id) return false
        return prefs.edit().remove("pending").commit()
    }
}

/** Bound, attempt-scoped supervisor. An unconfirmed old worker permanently closes the gate. */
internal class ProcessingSupervisor(private val context: Context, private val io: ExecutorService, private val notifyOwner: (String) -> Unit) {
    private val main=Handler(Looper.getMainLooper())
    private val prefs=context.getSharedPreferences("processing_gate",Context.MODE_PRIVATE)
    private var connection: ServiceConnection?=null
    private var remote: Messenger?=null
    private var descriptor: ParcelFileDescriptor?=null
    private var attempt: String?=null
    private var terminal: String?=null
    private var warning: String?=null
    private var cancelReason: String?=null
    private var stopped=false
    private var lifecycle=AttemptLifecycle()
    private var recovering=false
    private var selfTestPhase=0
    private var attemptStarted=0L
    private var configuration = MemoryConfiguration.A
    private var workerMetrics = "Worker measurements unavailable"
    private var admission = "Admission unavailable"
    private fun retain(id: String, message: String) {
        val prefs = context.getSharedPreferences("processing_profile", Context.MODE_PRIVATE)
        val editor = prefs.edit().putString("last", message.take(12000))
        if (context.memoryQualificationEnabled()) {
            val recent = (prefs.getString("recent", "").orEmpty().split(",").filter { it.isNotEmpty() && it != id } + id)
            recent.dropLast(24).forEach { editor.remove("attempt_$it") }
            editor.putString("recent", recent.takeLast(24).joinToString(","))
            editor.putString("attempt_$id", message.take(12000))
        }
        editor.apply()
    }
    private var preflightFinished=0L
    private var resultReceived=0L
    private var stopRequested=0L
    private var attemptTimeoutMs=BuildConfig.PROCESSING_TIMEOUT_MS
    private fun update(message: String) { if (!stopped) notifyOwner(message) }
    fun lastProfile(): String? = context.getSharedPreferences("processing_profile",Context.MODE_PRIVATE).getString("last",null)
    fun state(): ProcessingState = lifecycle.state
    fun busy(): Boolean = attempt!=null || prefs.contains("pending")
    private val replies=Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (stopped || msg.data.getString("token") != attempt || attempt == null) return
            when(msg.what) {
                WorkerProtocol.STARTED -> if (cancelReason==null) { lifecycle.running(); val reason=msg.data.getString("reason") ?: "OOM counter status unavailable"; if(reason.contains("unavailable")) warning="OOM counter unavailable during this attempt"; update("Worker running; $reason") }
                WorkerProtocol.RESULT -> {
                    workerMetrics = msg.data.getString("memory_metrics") ?: "Worker measurements unavailable"
                    val reason=msg.data.getString("reason") ?: "failed: missing result"
                    val result=when { reason.startsWith("complete:") -> ProcessingState.COMPLETE; reason.startsWith("partial:") -> ProcessingState.PARTIAL; reason.contains("TIMEOUT") -> ProcessingState.TIMED_OUT; else -> ProcessingState.FAILED }
                    if (lifecycle.result(result)) { resultReceived=SystemClock.elapsedRealtime(); terminal=reason; warning=msg.data.getString("warning")?.takeIf { it.isNotBlank() } ?: warning; update("Waiting for worker exit") }
                }
            }
        }
    })
    fun start(uri: Uri, packageName: String? = null, full: Boolean = false, probes: Boolean = false, configuration: MemoryConfiguration = MemoryConfiguration.A, timeoutMs: Long = BuildConfig.PROCESSING_TIMEOUT_MS, capture: CaptureIdentity? = null) {
        if (capture == null && ManagedCaptureService.progress.value.running) { update("Managed operation active"); return }
        require(timeoutMs == BuildConfig.PROCESSING_TIMEOUT_MS || timeoutMs == BuildConfig.EXTENDED_PROCESSING_TIMEOUT_MS); if (stopped || attempt!=null) { update("Blocked: an attempt is already active"); return }
        require(context.memoryQualificationEnabled() || configuration == MemoryConfiguration.A)
        val id=UUID.randomUUID().toString()
        if (!PersistentAttemptGate.claim(prefs,id)) { update("Blocked: a prior worker exit is unconfirmed"); return }
        this.configuration = configuration
        workerMetrics = "Worker measurements unavailable"
        admission = "Admission unavailable"
        lifecycle=AttemptLifecycle(); lifecycle.begin(); recovering=false
        attempt=id; attemptTimeoutMs=timeoutMs; terminal=null; warning=null; cancelReason=null; attemptStarted=SystemClock.elapsedRealtime(); preflightFinished=0L; resultReceived=0L; stopRequested=0L; update("Checking resources")
        val preflightAvailable=AtomicLong(-1)
        io.execute {
            val prepared=runCatching {
                if(packageName!=null) ExtractionAssembler.render("{{PACKAGE_LITERAL}}",packageName)
                val avail=ProcessingSafety.readProc({ File("/proc/meminfo").readText() },"MemAvailable")
                check(avail != null) { "Available memory measurement unavailable" }
                preflightAvailable.set(avail)

                val fd=try { context.contentResolver.openFileDescriptor(uri,"r") } catch (_: SecurityException) { error("Document access expired or was revoked; choose Change Trace") } catch (_: java.io.FileNotFoundException) { error("Document unavailable; choose Change Trace") }
                    ?: error("Document unavailable; choose Change Trace")
                val max=ProcessingSafety.traceLimit(packageName!=null, full && context.memoryQualificationEnabled())
                try {
                    val size = TraceInput.size(fd,max,"Supervisor")
                    check(capture == null || capture.bytes == size) { "Finalized capture size mismatch" }
                    val required = ProcessingSafety.requiredPreflight(configuration)
                    admission = "Config ${configuration.name}; trace $size bytes; supervisor available $avail KiB; effective preflight $required KiB; floor ${configuration.floorMiB * 1024} KiB; RSS limit ${ProcessingSafety.rssCeilingKiB(context.memoryQualificationEnabled())} KiB"
                    check(avail >= required) { "Processing $size bytes requires $required KiB available for admission; observed $avail KiB" }
                } catch(e: Exception) { fd.close(); throw e }
                fd
            }
            main.post {
                if (stopped || attempt!=id) { prepared.getOrNull()?.close(); return@post }
                preflightFinished=SystemClock.elapsedRealtime()
                if (cancelReason!=null) {
                    prepared.getOrNull()?.close(); attempt=null
                    if (!PersistentAttemptGate.release(prefs,id)) { lifecycle.uncertain(); update("Worker termination unconfirmed: gate could not be cleared") }
                    else { lifecycle.died(); update(cancelReason ?: "cancelled"); cancelReason=null }
                    return@post
                }
                prepared.fold(onSuccess={ fd -> bind(id,fd,packageName,full,probes,preflightAvailable.get(),timeoutMs,capture) },onFailure={ attempt=null; lifecycle.result(ProcessingState.FAILED); lifecycle.died(); PersistentAttemptGate.release(prefs,id); val failure="Attempt $id, config ${configuration.name}; $admission; publication withheld\nBuild: ${BuildConfig.BUILD_TYPE}; timeout: $timeoutMs ms\nFailed: ${it.message ?: "preflight failed"}\nLast active stage: supervisor preflight; elapsed ${SystemClock.elapsedRealtime()-attemptStarted} ms"; retain(id,failure); update(failure) })
            }
        }
    }
    private fun bind(id: String, fd: ParcelFileDescriptor, packageName: String?, full: Boolean, probes: Boolean, preflightKib: Long, timeoutMs: Long, capture: CaptureIdentity?) {
        lifecycle.starting()
        descriptor=fd
        val c=object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                if (stopped || attempt!=id || binder==null) return
                val m=Messenger(binder); remote=m
                try {
                    binder.linkToDeath({ main.post { died(id) } },0)
                    if (cancelReason!=null) { m.send(Message.obtain(null,WorkerProtocol.CANCEL)); return }
                    m.send(Message.obtain(null,WorkerProtocol.START).apply { replyTo=replies; data=Bundle().apply { putString("token",id); putParcelable("trace",fd); capture?.let { putString("capture_id", it.attempt); putLong("capture_bytes", it.bytes); putString("capture_sha256", it.sha256) }; putBoolean("extract",packageName!=null); putBoolean("full",full); putBoolean("probes",probes); putString("package",packageName); putString("memory_config",configuration.name); putLong("preflight_kib",preflightKib); putLong("timeout_ms",timeoutMs) } })
                    descriptor?.close(); descriptor=null; update("Starting worker")
                } catch (_: Exception) { uncertain(id,"Worker connection failed") }
            }
            override fun onServiceDisconnected(name: ComponentName?) { if (attempt==id) update("Worker disconnected; awaiting exit confirmation") }
            override fun onBindingDied(name: ComponentName?) { uncertain(id,"Worker binding died") }
            override fun onNullBinding(name: ComponentName?) { uncertain(id,"Worker binding unavailable") }
        }
        connection=c
        try {
            if (!context.bindService(Intent(context,ProcessingWorker::class.java),c,Context.BIND_AUTO_CREATE)) { connection=null; fd.close(); descriptor=null; attempt=null; lifecycle.result(ProcessingState.FAILED); lifecycle.died(); PersistentAttemptGate.release(prefs,id); update("Worker could not start"); return }
        } catch (_: Exception) { uncertain(id,"Could not bind worker"); return }
        main.postDelayed({ if (attempt==id && cancelReason==null) cancel("timed out") },timeoutMs)
    }
    fun cancel(reason: String = "cancelled") {
        val id=attempt ?: return
        if (cancelReason!=null || !lifecycle.stop(reason=="timed out")) return
        cancelReason=reason; stopRequested=SystemClock.elapsedRealtime(); terminal=null; update("Stopping worker: $reason")
        runCatching { remote?.send(Message.obtain(null,WorkerProtocol.CANCEL)) }
        main.postDelayed({ if (attempt==id) uncertain(id,"Worker exit not confirmed") },5_000)
    }
    private fun died(id: String) {
        // An obsolete supervisor must never publish on behalf of a newer owner.
        if (!PublicationIndex.ownsAttempt(id,attempt,prefs.getString("pending",null),stopped)) return
        val deathObserved=SystemClock.elapsedRealtime()
        val lock = File(context.noBackupFilesDir, "processing-worker.lock")
        if (!WorkerRelease.observed(lock, requireExisting = terminal?.startsWith("complete:") == true)) {
            uncertain(id, "Worker ownership lock release unconfirmed")
            return
        }
        val previousCancel=cancelReason; val previousTerminal=terminal; val phase=selfTestPhase
        var result=if (recovering) "Previous worker termination confirmed; retry is available" else cancelReason ?: terminal ?: "failed: worker terminated unexpectedly"
        val evidenceDir=File(context.noBackupFilesDir,"extraction-evidence")
        val temp=File(evidenceDir,"$id.tmp")
        val staging=File(evidenceDir,"$id.staging")
        if (PublicationIndex.mayPublishDiagnostic(recovering,cancelReason,terminal)) {
            result=try {
                val dest=File(evidenceDir,id); EvidencePublication.bundle(staging,dest)
                PublicationIndex.update(context.noBackupFilesDir,{ PublicationIndex.legacy(context) },{ PublicationSelection(bundle=id) })
                "Processing: $terminal\nPublication: complete diagnostic report saved ($id)"
            } catch(e: Exception) { staging.deleteRecursively(); lifecycle.publicationFailed(); "Processing: $terminal\nPublication failed: ${e.message ?: e.javaClass.simpleName}" }
        } else if (!recovering && cancelReason==null && terminal?.startsWith("complete:")==true) {
            result=try {
                val dest=File(evidenceDir,"$id/evidence.json")
                EvidencePublication.finish(temp,dest,true)
                PublicationIndex.update(context.noBackupFilesDir,{ PublicationIndex.legacy(context) },{ old -> PublicationSelection(evidence="$id/evidence.json",report=PublicationIndex.report(old)) })
                "Processing: $terminal\nPublication: evidence saved ($id)"
            } catch (e: Exception) { temp.delete(); lifecycle.publicationFailed(); "Processing: $terminal\nPublication failed: ${e.message ?: e.javaClass.simpleName}" }
        } else {
            EvidencePublication.finish(temp,File(evidenceDir,"$id/evidence.json"),false)
            staging.deleteRecursively()
            result += "\nNo diagnostic report published for this attempt. Saved report selection unchanged."
        }
        val publicationMs=SystemClock.elapsedRealtime()-deathObserved
        val shutdownStart=if(stopRequested>0) stopRequested else resultReceived
        val shutdown=if(shutdownStart>0) "${(deathObserved-shutdownStart).coerceAtLeast(0)} ms" else "unavailable (no stop or terminal callback)"
        val profile=runCatching { StageProfile.summary(File(context.noBackupFilesDir,"processing-profiles/$id.txt"),id,deathObserved) }.getOrDefault("Profiling checkpoint unavailable")
        val preflight=if(preflightFinished>0 && attemptStarted>0) "${preflightFinished-attemptStarted} ms" else "unavailable"
        val total=if(attemptStarted>0) "${SystemClock.elapsedRealtime()-attemptStarted} ms" else "unavailable"
        val message="Attempt $id; $admission\n$workerMetrics\nBuild: ${BuildConfig.BUILD_TYPE}; timeout: $attemptTimeoutMs ms\n"+ProcessingMessage.format(result,warning)+"\nSupervisor preflight: $preflight; worker shutdown: $shutdown; publication: $publicationMs ms; total: $total\n$profile"
        retain(id,message)
        runCatching { connection?.let { context.unbindService(it) } }; connection=null; remote=null; descriptor?.close(); descriptor=null
        // An obsolete Activity must never release the gate owned by a new supervisor.
        if (stopped) { attempt=null; return }
        attempt=null; terminal=null; warning=null; cancelReason=null
        if (!PersistentAttemptGate.release(prefs,id)) { update("Worker exited but persistent gate could not be cleared"); return }
        if (recovering) { lifecycle=AttemptLifecycle(); recovering=false } else lifecycle.died()
        if (phase==1 && previousCancel=="cancelled") { selfTestPhase=2; main.post { startSelfTestPhase() }; return }
        if (phase==2 && previousCancel=="timed out") { selfTestPhase=3; main.post { startSelfTestPhase() }; return }
        if (phase==3 && previousCancel==null && previousTerminal==null) { selfTestPhase=0; update("Debug worker cancellation, timeout and unexpected-death self-test passed\n$message") ; return }
        if (phase!=0) selfTestPhase=0
        update(message)
    }
    private fun uncertain(id: String, reason: String) {
        if (attempt!=id) return
        // Do not clear the durable gate: the old process might still exist.
        terminal=null; cancelReason=reason; lifecycle.uncertain(); update("State unconfirmed: $reason; further processing is blocked")
    }
    /** Rebind to the sole service process, request its termination and wait for Binder death. */
    fun recover() {
        if (ManagedCaptureService.progress.value.running) return
        if (attempt!=null || stopped) return
        val id=prefs.getString("pending",null) ?: run { update("No prior worker requires recovery"); return }
        recovering=true; attempt=id; cancelReason="recovery"; lifecycle=AttemptLifecycle(); lifecycle.begin(); lifecycle.starting(); lifecycle.stop(false)
        update("Confirming previous worker termination")
        val c=object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                if (stopped || attempt!=id || binder==null) return
                try { binder.linkToDeath({ main.post { died(id) } },0); remote=Messenger(binder); remote!!.send(Message.obtain(null,WorkerProtocol.CANCEL)) }
                catch (_: Exception) { uncertain(id,"Recovery connection failed") }
            }
            override fun onServiceDisconnected(name: ComponentName?) { if (attempt==id) update("Waiting for worker exit confirmation") }
            override fun onBindingDied(name: ComponentName?) { uncertain(id,"Recovery binding died") }
            override fun onNullBinding(name: ComponentName?) { uncertain(id,"Recovery binding unavailable") }
        }
        connection=c
        try { if (!context.bindService(Intent(context,ProcessingWorker::class.java),c,Context.BIND_AUTO_CREATE)) { uncertain(id,"Recovery worker could not bind"); return } }
        catch (_: Exception) { uncertain(id,"Recovery binding failed"); return }
        main.postDelayed({ if (attempt==id) uncertain(id,"Worker exit not confirmed") },5_000)
    }
    fun selfTest() {
        if (!BuildConfig.DEBUG || busy() || stopped) return
        selfTestPhase=1; startSelfTestPhase()
    }
    private fun startSelfTestPhase() {
        if (!BuildConfig.DEBUG || stopped || attempt!=null) { selfTestPhase=0; return }
        val id=UUID.randomUUID().toString()
        if (!PersistentAttemptGate.claim(prefs,id)) { selfTestPhase=0; update("Self-test blocked: previous worker exit is unconfirmed"); return }
        lifecycle=AttemptLifecycle(); lifecycle.begin(); lifecycle.starting(); recovering=false
        attempt=id; terminal=null; warning=null; cancelReason=null; attemptStarted=SystemClock.elapsedRealtime(); preflightFinished=0L; resultReceived=0L; stopRequested=0L
        update(when(selfTestPhase) { 1 -> "Debug self-test: cancellation"; 2 -> "Debug self-test: timeout"; else -> "Debug self-test: worker death" })
        val c=object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                if (stopped || attempt!=id || binder==null) return
                try {
                    binder.linkToDeath({ main.post { died(id) } },0); remote=Messenger(binder); lifecycle.running()
                    remote!!.send(Message.obtain(null,if(selfTestPhase<3) WorkerProtocol.TEST_HANG else WorkerProtocol.TEST_CRASH).apply { replyTo=replies; data=Bundle().apply { putString("token",id) } })
                    when(selfTestPhase) {
                        1 -> main.postDelayed({ if(attempt==id) cancel("cancelled") },250)
                        2 -> main.postDelayed({ if(attempt==id) cancel("timed out") },3_000)
                        else -> main.postDelayed({ if(attempt==id) uncertain(id,"Test worker death not confirmed") },5_000)
                    }
                } catch (_: Exception) { uncertain(id,"Self-test connection failed") }
            }
            override fun onServiceDisconnected(name: ComponentName?) { if(attempt==id) update("Self-test: waiting for worker death") }
            override fun onBindingDied(name: ComponentName?) { uncertain(id,"Self-test binding died") }
            override fun onNullBinding(name: ComponentName?) { uncertain(id,"Self-test binding unavailable") }
        }
        connection=c
        try { if(!context.bindService(Intent(context,ProcessingWorker::class.java),c,Context.BIND_AUTO_CREATE)) uncertain(id,"Self-test binding failed") }
        catch (_: Exception) { uncertain(id,"Self-test binding failed") }
        main.postDelayed({ if(attempt==id && remote==null) uncertain(id,"Self-test connection timed out") },5_000)
    }
    fun close() { if (stopped) return; stopped=true; if (attempt!=null) cancel("cancelled"); runCatching { connection?.let { context.unbindService(it) } }; descriptor?.close(); descriptor=null }
}
