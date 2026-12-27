package org.perfettolab.foundation

import org.perfettolab.acquisitionresearch.CaptureRoute

import android.os.Build
import android.os.Bundle
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rdevzph.fpsmeter.ui.theme.FpsMeterTheme
import com.rdevzph.fpsmeter.ui.theme.AppThemeMode
import com.rdevzph.fpsmeter.ui.theme.AppThemeSettings
import org.perfettolab.acquisitionresearch.QualificationResults
import org.perfettolab.foundation.contracts.DiagnosticFamilyStore
import org.perfettolab.foundation.contracts.DiagnosticEligibility
import org.perfettolab.foundation.contracts.SavedTraceFamilies

class DiagnosticsActivity : ComponentActivity() {
    private val queue = ActivityWorkQueue()
    private var status by mutableStateOf("Enter the target package for new captures or imported traces.")
    private var trace by mutableStateOf<Uri?>(null)
    private var report by mutableStateOf<ScreenReport?>(null)
    private var savedReportAttempt by mutableStateOf<String?>(null)
    private val reportAvailable get() = savedReportAttempt != null
    private var reportUnavailableReason by mutableStateOf<String?>(null)
    private var notice by mutableStateOf<String?>(null)
    private var traceExportNotice by mutableStateOf<String?>(null)
    private var traceExportProgress by mutableStateOf<String?>(null)
    private var currentExport: ExportAttempt? = null
    private val retainedDirectory get() = java.io.File(noBackupFilesDir, "managed")
    private var lifecycleRecorder: org.perfettolab.acquisitionresearch.ManagedRecorder? = null
    private lateinit var supervisor: ProcessingSupervisor
    private val families by lazy { DiagnosticFamilyStore.inApp(this, DiagnosticEligibility(SavedTraceFamilies.contracts)) }
    private var independentOperation by mutableStateOf<String?>(null)
    private var independentSummary by mutableStateOf<String?>(null)

    // Submission, lifecycle callbacks and shutdown are serialized on the main thread.
    private var closing = false
    private fun submitUiWork(work: () -> Unit) {
        if (!closing) queue.submit(work)
    }
    private fun newSupervisor() = ProcessingSupervisor(this, queue.executor) {
        status = it
        if (!closing) refreshReportAvailability()
    }
    private fun recoverInterrupted() {
        if (closing) return
        if (supervisor.state() == ProcessingState.TERMINATION_UNCONFIRMED) {
            // Retire callbacks from the previous binding. The durable gate still owns the attempt.
            supervisor.close()
            supervisor = newSupervisor()
        }
        supervisor.recover()
    }
    private fun refreshReportAvailability() {
        submitUiWork {
            val result = runCatching { completedReport() }
            val selected = runCatching { families.readSelected() }
            runOnUiThread { if (!isDestroyed) {
                independentOperation = selected.getOrNull()?.plan?.operation
                independentSummary = selected.fold({ saved -> saved?.outcomes?.joinToString("\n") {
                    "${it.family.name}: ${it.grade} (${it.reason}); rows ${it.table?.rows?.size ?: 0}"
                } }, { "Independent report unavailable: ${it.message}" })
                savedReportAttempt = result.getOrNull()?.attempt
                reportUnavailableReason = result.exceptionOrNull()?.message ?: if (result.isFailure) "Could not read the saved report." else null
            } }
        }
    }

    private fun completedReport(expectedAttempt: String? = null): SavedDiagnosticReport =
        SavedDiagnosticReports.load(noBackupFilesDir, expectedAttempt) { PublicationIndex.legacy(this) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supervisor = newSupervisor()
        refreshReportAvailability()
        setContent {
            val settings = remember { AppThemeSettings.load(this) }
            val dark = when (settings.themeMode) {
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
                AppThemeMode.DARK -> true
                AppThemeMode.LIGHT -> false
            }
            FpsMeterTheme(darkTheme = dark, dynamicColor = settings.dynamicColor, isAmoled = settings.amoledDark && dark) {
              Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                var target by remember { mutableStateOf(intent.getStringExtra("target_package") ?: "") }
                var memory by remember { mutableStateOf(if (memoryQualificationEnabled()) MemoryConfiguration.C else MemoryConfiguration.A) }
                var exportOperation by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
                var reportExportAttempt by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
                var exportAttempt by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
                var exportFormat by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(TraceExportFormat.RAW.name) }
                var token by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
                val traceDestination = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                    val attempt = exportAttempt
                    val format = TraceExportFormat.valueOf(exportFormat)
                    val uri = result.data?.data
                    val id = token?.let { java.util.UUID.fromString(it) }
                    token = null
                    exportAttempt = null
                    if (result.resultCode == RESULT_OK && uri != null && attempt != null && id != null) {
                        val operation = ExportAttempt()
                        currentExport = operation
                        traceExportNotice = null
                        traceExportProgress = "Preparing export"
                        submitUiWork {
                            val outcome = runCatching {
                                ManagedTraceExport.write(
                                    retainedDirectory, attempt, format, contentResolver, uri,
                                    if (format == TraceExportFormat.BUNDLE) runCatching { completedReport() }.getOrNull() else null,
                                    id, operation,
                                    { detail -> runOnUiThread { if (!isDestroyed) traceExportProgress = detail } }
                                )
                            }
                            runOnUiThread {
                                if (!isDestroyed) {
                                    currentExport = null
                                    traceExportProgress = null
                                    traceExportNotice = outcome.fold({ verified ->
                                        when {
                                            format == TraceExportFormat.GZIP -> "Compressed trace verified. Unpack locally before analysis.\nOriginal SHA-256 ${verified.originalSha256}\nGzip SHA-256 ${verified.exportedSha256}"
                                            format == TraceExportFormat.RAW -> "Raw trace exported and checksum verified."
                                            verified.hasReport -> "Recording, receipt and matching report exported and verified."
                                            else -> "Recording and receipt exported and verified. The selected report did not match or was unavailable."
                                        }
                                    }, { "Export stopped. ${it.message} The retained trace is safe." })
                                }
                            }
                        }
                    }
                }
                var extended by remember { mutableStateOf(true) }
                val runtimeFailure = remember { DiagnosticRuntime.unavailable() }
                val supported = runtimeFailure == null
                val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> trace = uri }
                val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
                    val familyOperation = exportOperation
                    val savedAttempt = reportExportAttempt
                    exportOperation = null
                    reportExportAttempt = null
                    if (uri != null) submitUiWork {
                        val result = runCatching {
                            val bytes = if (familyOperation != null) families.archiveSelected(familyOperation)
                            else SavedDiagnosticReports.archive(completedReport(requireNotNull(savedAttempt) { "Select a saved report again." }))
                            contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: error("Could not open destination")
                        }
                        runOnUiThread { if (!isDestroyed) notice = result.fold({ "Report and evidence exported" }, { "Export failed: ${it.message}. The destination may be incomplete." }) }
                    }
                }
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Advanced Diagnostics", style = MaterialTheme.typography.headlineSmall)
                    OutlinedButton(onClick = { submitUiWork {
                        val detail = runCatching {
                            val inventory = com.rdevzph.fpsmeter.capability.PerfettoDiscovery.inspect()
                            listOfNotNull(inventory.version, inventory.explanation).joinToString(" · ")
                        }.getOrElse { "Perfetto service discovery unavailable" }
                        runOnUiThread { if (!isDestroyed) notice = detail }
                    } }, enabled = supported) { Text("Check recording prerequisites") }
                    runtimeFailure?.let { Text(it) }
                    OutlinedTextField(target, { target = it }, label = { Text("Target application package") }, modifier = Modifier.fillMaxWidth())
                    val managed by ManagedCaptureService.progress.collectAsState()
                    var detailed by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                    var seconds by remember { mutableIntStateOf(5) }
                    var replaceLast by remember(managed.running) { mutableStateOf(false) }
                    LaunchedEffect(managed.running) { if (!managed.running) refreshReportAvailability() }
                    var reviewing by remember { mutableStateOf(false) }
                    var reviewText by remember { mutableStateOf<String?>(null) }
                    val ready = !reviewing && supported && !managed.running && !supervisor.busy() && traceExportProgress == null
                    if (memoryQualificationEnabled()) {
                        val results = remember { QualificationResults(noBackupFilesDir) }
                        fun saveResult(test: QualificationResults.Test, message: String): String =
                            runCatching { results.save(test,message) }.fold(
                                onSuccess = { message },
                                onFailure = { "$message\nLocal qualification result could not be saved." }
                            )
                        OutlinedButton(onClick = {
                            reviewing = true
                            reviewText = "Checking recorder capabilities without recording"
                            submitUiWork {
                                val message = runCatching {
                                    org.perfettolab.acquisitionresearch.ManagedRecorder(applicationContext).inspectCapabilities()
                                }.getOrElse { "Probe stopped. ${it.message}" }
                                val saved = saveResult(QualificationResults.Test.INSPECTION,message)
                                runOnUiThread { if (!isDestroyed) { reviewText = saved; reviewing = false } }
                            }
                        }, enabled = ready && exportAttempt == null) { Text("Inspect recorder (no recording)") }
                        reviewText?.let { Text(it) }
                        var savedResults by remember { mutableStateOf<String?>(null) }
                        OutlinedButton(onClick = { submitUiWork {
                            val summary = QualificationResults.Test.entries.mapNotNull { test ->
                                runCatching { results.read(test) }.fold(
                                    onSuccess = { it?.let { text -> "${test.title}\n$text" } },
                                    onFailure = { "${test.title} result unavailable" }
                                )
                            }.joinToString("\n\n").ifEmpty { "No saved qualification results" }
                            runOnUiThread { if (!isDestroyed) savedResults = summary }
                        } }, enabled = !reviewing) { Text("Show saved qualification results") }
                        savedResults?.let { Text(it) }
                        var armed by remember { mutableStateOf(false) }
                        var scripted by remember { mutableStateOf(false) }
                        var lifecycleResult by remember { mutableStateOf<String?>(null) }
                        fun startLifecycle(strategy: org.perfettolab.acquisitionresearch.LifecycleStrategy,
                                           cancelAfterStart: Boolean, abortBeforeInvocation: Boolean = false) {
                            armed = false
                            reviewing = true
                            lifecycleResult = if (abortBeforeInvocation) "Checking cleanup before dispatch"
                                else "Running ${strategy.label}. Keep this screen open."
                            val recorder = org.perfettolab.acquisitionresearch.ManagedRecorder(applicationContext)
                            lifecycleRecorder = recorder
                            submitUiWork {
                                val message = runCatching {
                                    recorder.runLifecycle(strategy,cancelAfterStart,abortBeforeInvocation)
                                }.getOrElse { "Lifecycle stopped. ${it.message}" }
                                val test = if (abortBeforeInvocation) QualificationResults.Test.PRE_DISPATCH
                                    else QualificationResults.Test.LIFECYCLE
                                val saved = saveResult(test,message)
                                runOnUiThread {
                                    if (!isDestroyed) {
                                        lifecycleResult = saved
                                        reviewing = false
                                        lifecycleRecorder = null
                                    }
                                }
                            }
                        }
                        Row {
                            Checkbox(checked = armed, onCheckedChange = { armed = it }, enabled = ready)
                            Text("Arm one recorder qualification test. Dispatched legacy tests require a restart.")
                        }
                        if (armed) {
                            Row {
                                Checkbox(checked = scripted, onCheckedChange = { scripted = it }, enabled = ready)
                                Text("Scripted cancellation after startup")
                            }
                            org.perfettolab.acquisitionresearch.LifecycleStrategy.entries.forEach { strategy ->
                                OutlinedButton(enabled = ready && exportAttempt == null, onClick = {
                                    startLifecycle(strategy,scripted)
                                }) { Text(strategy.label) }
                            }
                            OutlinedButton(enabled = ready && exportAttempt == null, onClick = {
                                startLifecycle(org.perfettolab.acquisitionresearch.LifecycleStrategy.CONNECTION,
                                    cancelAfterStart = false,abortBeforeInvocation = true)
                            }) { Text("Test pre-dispatch abort (no recording)") }
                            OutlinedButton(enabled = ready && exportAttempt == null &&
                                exportOperation == null && reportExportAttempt == null, onClick = {
                                armed = false
                                reviewing = true
                                lifecycleResult = "Saving a test journal before closing FPS Meter"
                                submitUiWork {
                                    val message = runCatching {
                                        org.perfettolab.acquisitionresearch.ManagedRecorder(applicationContext)
                                            .interruptBeforeBindingForQualification()
                                    }.exceptionOrNull()?.message
                                    runOnUiThread {
                                        if (!isDestroyed) {
                                            lifecycleResult = "Process exit test stopped. ${message ?: "No exit confirmed"}"
                                            reviewing = false
                                        }
                                    }
                                }
                            }) { Text("Save test journal and close FPS Meter (no recording)") }
                        }
                        if (lifecycleRecorder != null && reviewing) {
                            OutlinedButton(onClick = { lifecycleRecorder?.cancel() }) { Text("Cancel lifecycle test") }
                        }
                        lifecycleResult?.let { Text(it) }
                    }
                    val retainedAttempt = remember(managed.running) {
                        runCatching { org.perfettolab.acquisitionresearch.ManagedRecorder.readSaved(retainedDirectory).first.attempt }.getOrNull()
                    }
                    fun selectTraceDestination(format: TraceExportFormat) {
                        val attempt = retainedAttempt ?: return
                        exportAttempt = attempt
                        exportFormat = format.name
                        try {
                            val nonce = java.util.UUID.randomUUID()
                            token = nonce.toString()
                            traceDestination.launch(ManagedTraceExport.picker(attempt, format, nonce))
                        } catch (_: android.content.ActivityNotFoundException) {
                            exportAttempt = null
                            notice = "No local document picker is available."
                        }
                    }
                    OutlinedButton({ selectTraceDestination(TraceExportFormat.RAW) }, enabled = ready && retainedAttempt != null && exportAttempt == null) {
                        Text("Export raw trace")
                    }
                    OutlinedButton({ selectTraceDestination(TraceExportFormat.BUNDLE) }, enabled = ready && retainedAttempt != null && exportAttempt == null) {
                        Text("Export recording with receipt")
                    }
                    OutlinedButton({ selectTraceDestination(TraceExportFormat.GZIP) }, enabled = ready && retainedAttempt != null && exportAttempt == null) {
                        Text("Export compressed trace (gzip)")
                    }
                    traceExportNotice?.let { Text(it) }
                    traceExportProgress?.let {
                        Text(it)
                        OutlinedButton({ if (currentExport?.cancel() == true) traceExportProgress = "Cancelling export" }) { Text("Cancel export") }
                    }
                    if (memoryQualificationEnabled()) {
                        Text("Memory Configuration ${memory.name}",style = MaterialTheme.typography.titleMedium)
                        Row(Modifier.fillMaxWidth()) {
                            MemoryConfiguration.entries.forEach { choice ->
                                OutlinedButton(onClick = { memory = choice }, modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(2.dp), enabled = ready && memory != choice) { Text(choice.name) }
                            }
                        }
                        val profile = org.perfettolab.acquisitionresearch.CaptureProfile.select(seconds,memory == MemoryConfiguration.D,true)
                        Text("Recorder admission ${profile.startBytes() shr 20} MiB, floor ${profile.stopBytes() shr 20} MiB. " +
                            "Analysis admission ${memory.mib} MiB, floor ${memory.floorMiB} MiB, sampled RSS ceiling 1,024 MiB.")
                        if (memory == MemoryConfiguration.D) Text("Experimental low-memory recording. Stop if gameplay becomes unstable.")
                    }
                    Row { Checkbox(checked = extended, onCheckedChange = { extended = it }, enabled = ready); Text("Extended processing timeout (10 minutes)") }
                    Text("Managed trace - Shizuku shell")
                    if (memoryQualificationEnabled()) Text("Automatic route. Restricted peers use experimental B2 with C, 5 or 30 seconds. Unsupported profiles stop before dispatch.")
                    Row {
                        Checkbox(checked = detailed, onCheckedChange = { detailed = it }, enabled = ready)
                        Text("Diagnostic trial: thread refresh, process stats every 5 s, gfx and advertised frame/memory sources. Higher data rate.")
                    }
                    Row {
                        (if (memoryQualificationEnabled()) listOf(5,30,60) else listOf(5,30)).forEach { duration ->
                            OutlinedButton({ seconds = duration }, enabled = ready && duration != seconds) { Text(if (duration==60) "60 s trial" else "$duration s") }
                        }
                    }
                    Text("Selected $seconds seconds. File limit ${com.rdevzph.fpsmeter.capability.SchedulingCaptureConfig.capacity(seconds,detailed)} bytes.")
                    Row {
                        Checkbox(checked = replaceLast, onCheckedChange = { replaceLast = it }, enabled = ready)
                        Text("Allow replacing the last trace once, even with a verified partial capture")
                    }
                    fun launchManaged(mode: ManagedAction, route: CaptureRoute = CaptureRoute.AUTO) {
                        val replace = replaceLast
                        replaceLast = false
                        if (mode.records) trace = null
                        runCatching { ManagedCaptureService.launch(this@DiagnosticsActivity,target.trim(),seconds,memory,extended,mode,CaptureSelection.fromDiagnostics(detailed),replace,route) }
                            .onFailure { notice = it.message }
                    }
                    if (memoryQualificationEnabled()) {
                        var trial by remember(managed.running) { mutableStateOf(false) }
                        Row {
                            Checkbox(trial, { trial = it }, enabled = ready)
                            Text("Arm retained B2 qualification once. Requires restricted visibility, quiet service, C, Light, 5 seconds.")
                        }
                        if (trial) {
                            val eligible = ready && target.isNotBlank() && !detailed &&
                                seconds == 5 && memory == MemoryConfiguration.C
                            OutlinedButton({
                                trial = false
                                launchManaged(ManagedAction.RECORD,CaptureRoute.B2_KEEP)
                            }, enabled = eligible) { Text("B2 record and retain") }
                            OutlinedButton({
                                trial = false
                                launchManaged(ManagedAction.RECORD,CaptureRoute.B2_CANCEL)
                            }, enabled = eligible && !replaceLast) { Text("B2 cancel after startup and keep previous trace") }
                            OutlinedButton({
                                trial = false
                                launchManaged(ManagedAction.RECORD,CaptureRoute.B2_INTERRUPT)
                            }, enabled = eligible && !replaceLast) { Text("Test app exit during active B2 recording (restart required)") }
                        }
                    }
                    Button({ launchManaged(ManagedAction.RECORD) }, enabled = ready && target.isNotBlank()) { Text("Record trace") }
                    OutlinedButton({ launchManaged(ManagedAction.RECORD_AND_ANALYZE) }, enabled = ready && target.isNotBlank()) { Text("Record and analyze") }
                    if (managed.running) OutlinedButton({ ManagedCaptureService.cancelActive() }) { Text("Cancel managed operation") }
                    Text(managed.message)
                    Text("Saved trace analysis",style = MaterialTheme.typography.titleMedium)
                    Text(trace?.lastPathSegment ?: "Last managed recording - uses its original target")
                    OutlinedButton(onClick = { open.launch(arrayOf("*/*")) }, enabled = ready) { Text("Choose another saved trace") }
                    if (trace != null) OutlinedButton({ trace = null }, enabled = ready) { Text("Use last managed recording") }
                    Button(onClick = {
                        val input = trace
                        if (input == null) launchManaged(ManagedAction.ANALYZE_RETAINED)
                        else supervisor.start(input, target.trim(), full = true, configuration = memory, timeoutMs = if (extended) BuildConfig.EXTENDED_PROCESSING_TIMEOUT_MS else BuildConfig.PROCESSING_TIMEOUT_MS)
                    }, enabled = ready && (trace == null || target.isNotBlank())) { Text("Analyze saved trace") }
                    OutlinedButton(onClick = { supervisor.cancel() }) { Text("Cancel processing") }
                    OutlinedButton(onClick = { recoverInterrupted() }, enabled = !managed.running) { Text("Recover interrupted processing") }
                    Text("Analysis attempt status", style = MaterialTheme.typography.titleMedium)
                    Text(status, color = MaterialTheme.colorScheme.onBackground)
                    Text("Saved diagnostic report", style = MaterialTheme.typography.titleMedium)
                    savedReportAttempt?.let { Text("Published from attempt $it") }
                    if (!reportAvailable) reportUnavailableReason?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    notice?.let { Text(it, color = MaterialTheme.colorScheme.onBackground) }
                    OutlinedButton(onClick = { submitUiWork { val result = runCatching { completedReport().screen }; runOnUiThread { if (!isDestroyed) result.onSuccess { report = it; notice = null }.onFailure { notice = "Report unavailable: ${it.message}"; savedReportAttempt = null; reportUnavailableReason = it.message } } } }, enabled = supported && reportAvailable) { Text("View Diagnostic Report") }
                    OutlinedButton(onClick = {
                        reportExportAttempt = savedReportAttempt
                        exportOperation = null
                        export.launch("diagnostic-report.zip")
                    }, enabled = supported && reportAvailable) { Text("Export Diagnostic Report") }
                    independentSummary?.let { Text(it) }
                    independentOperation?.let { operation ->
                        OutlinedButton(onClick = { exportOperation = operation; export.launch("diagnostic-families.zip") }) {
                            Text("Export independent report and evidence")
                        }
                    }
                }
                report?.let { current ->
                    Dialog(onDismissRequest = { report = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Button(onClick = { report = null }) { Text("Close report") }
                                Text(reportHeading(current.status), style = MaterialTheme.typography.headlineSmall)
                                current.sections.forEach { section ->
                                    var expanded by remember(current, section.title) { mutableStateOf(section.initiallyExpanded) }
                                    Card(Modifier.fillMaxWidth()) {
                                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
                                                Text("${section.title}  ${if (expanded) "−" else "+"}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.fillMaxWidth())
                                            }
                                            if (expanded) Text(section.content, modifier = Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
              }
            }
        }
    }
    override fun onDestroy() { closing = true; currentExport?.cancel(); lifecycleRecorder?.cancel(); supervisor.close(); queue.close(); super.onDestroy() }
}
