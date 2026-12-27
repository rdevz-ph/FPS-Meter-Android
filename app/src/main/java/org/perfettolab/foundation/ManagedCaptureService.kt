package org.perfettolab.foundation

import android.app.*
import android.content.*
import android.net.Uri
import android.os.*
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import org.perfettolab.acquisitionresearch.ManagedRecorder
import org.perfettolab.acquisitionresearch.CaptureRoute

/** Application-process owner. Rotation and gameplay do not revoke the recorder or worker binding. */
internal enum class ManagedAction(val records: Boolean, val analyzes: Boolean) {
    RECORD(true,false), RECORD_AND_ANALYZE(true,true), ANALYZE_RETAINED(false,true)
}

class ManagedCaptureService : Service() {
    internal data class Progress(val running: Boolean, val message: String, val target: String = "", val since: Long = SystemClock.elapsedRealtime())
    companion object {
        internal val progress = MutableStateFlow(Progress(false,"Ready for route qualification"))
        private var owner: ManagedCaptureService? = null
        internal fun launch(context: Context,target: String,seconds: Int,memory: MemoryConfiguration,extended: Boolean, mode: ManagedAction,profile: CaptureSelection,replaceLast: Boolean,route: CaptureRoute = CaptureRoute.AUTO) {
            DiagnosticRuntime.requireCompatible()
            check(!progress.value.running) { "Another managed operation is active" }
            if (mode.records) perfettolab.ExtractionAssembler.render("{{PACKAGE_LITERAL}}",target)
            progress.value = Progress(true,if (mode.records) "Checking capture prerequisites" else "Loading retained trace",target)
            try {
                context.startForegroundService(Intent(context,ManagedCaptureService::class.java)
                    .apply { profile.write { key,value -> putExtra(key,value) } }
                    .putExtra("capture_route",route.name)
                    .putExtra("operation",mode.name).putExtra("target",target).putExtra("seconds",seconds)
                    .putExtra("replace_last",mode.records && replaceLast)
                    .putExtra("memory",memory.name).putExtra("extended",extended))
            } catch (e: Exception) {
                progress.value = Progress(false,"Foreground recording unavailable")
                throw e
            }
        }
        internal fun cancelActive() { owner?.cancel() }
    }

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val recorder by lazy { ManagedRecorder(this) }
    private var worker: ProcessingSupervisor? = null
    private var finished = false
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?,flags: Int,startId: Int): Int {
        if (intent?.action == "cancel") {
            if (owner === this) cancel() else stopSelf()
            return START_NOT_STICKY
        }
        if (owner != null) {
            if (finished) {
                progress.value = Progress(false,"Previous service is stopping. Retry shortly.")
                stopSelf()
            }
            return START_NOT_STICKY
        }
        owner = this
        runCatching {
            val channel = "managed-recording"
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(channel,"Managed diagnostics",NotificationManager.IMPORTANCE_LOW))
            val action = PendingIntent.getService(this,0,Intent(this,javaClass).setAction("cancel"),PendingIntent.FLAG_IMMUTABLE)
            startForeground(8094,Notification.Builder(this,channel).setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("PerfettoLab recording and analysis").setOngoing(true)
                .addAction(Notification.Action.Builder(null,"Cancel",action).build()).build())
            val mode = ManagedAction.valueOf(requireNotNull(intent?.getStringExtra("operation")))
            val target = requireNotNull(intent!!.getStringExtra("target"))
            val selected = MemoryConfiguration.valueOf(requireNotNull(intent?.getStringExtra("memory")))
            require(memoryQualificationEnabled() || selected == MemoryConfiguration.A) { "Experimental configuration requires a debug installation" }
            check(!getSharedPreferences("processing_gate",MODE_PRIVATE).contains("pending")) { "Resolve previous worker first" }
            val timeout = if (intent.getBooleanExtra("extended",false)) BuildConfig.EXTENDED_PROCESSING_TIMEOUT_MS else BuildConfig.PROCESSING_TIMEOUT_MS
            val seconds = intent.getIntExtra("seconds",0)
            val profile = CaptureSelection.read(intent::getStringExtra)
            val route = CaptureRoute.valueOf(requireNotNull(intent.getStringExtra("capture_route")))
            require(route == CaptureRoute.AUTO || route == CaptureRoute.EXACT || (mode == ManagedAction.RECORD && memoryQualificationEnabled()))
            io.execute {
                val capture = runCatching {
                    if (mode.records) recorder.acquire(seconds,target,selected,profile,intent.getBooleanExtra("replace_last",false),route) { progress.value = Progress(true,it,target) } to target
                    else recorder.retained()
                }
                main.post {
                    if (finished) return@post
                    capture.onFailure {
                        val reason = it.message?.takeUnless { msg -> msg == "Check failed." } ?: it.javaClass.simpleName
                        finish("${progress.value.message} - $reason")
                    }.onSuccess { (identity, application) ->
                        if (identity == null) {
                            finish(recorder.outcome)
                            return@post
                        }
                        val summary = "${recorder.outcome}\nSaved trace for $application, ${identity.attempt}, ${identity.bytes} bytes, SHA-256 ${identity.sha256}"
                        if (!mode.analyzes || recorder.cancelled || (mode.records && recorder.partial)) {
                            finish("$summary\nAnalysis not started. Use Analyze saved trace later.")
                            return@onSuccess
                        }
                        worker = ProcessingSupervisor(this,io) { message ->
                            val detail = "$summary\n$message"
                            if (worker?.busy() == false || message.startsWith("Blocked:") || message.contains("gate could not be cleared") || worker?.state() == ProcessingState.TERMINATION_UNCONFIRMED)
                                finish(detail) else progress.value = Progress(true,detail,application)
                        }
                        worker!!.start(Uri.fromFile(recorder.file(identity)),application,full=true,configuration=selected,timeoutMs=timeout,capture=identity)
                    }
                }
            }
        }.onFailure { finish("Managed operation unavailable: ${it.message}") }
        return START_NOT_STICKY
    }
    private fun cancel() {
        recorder.cancel()
        worker?.cancel()
    }
    private fun finish(message: String) {
        finished = true
        progress.value = Progress(false,message)
        stopSelf()
    }
    override fun onDestroy() {
        if (!finished) {
            cancel()
            finished = true
            progress.value = Progress(false,"Interrupted. Check recorder and worker release before retrying.")
        }
        owner = null
        worker?.close()
        io.shutdown()
        super.onDestroy()
    }
}
