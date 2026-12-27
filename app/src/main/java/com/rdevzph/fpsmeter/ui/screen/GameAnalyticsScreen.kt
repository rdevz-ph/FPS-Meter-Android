package com.rdevzph.fpsmeter.ui.screen

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.rdevzph.fpsmeter.R
import com.rdevzph.fpsmeter.model.FpsSessionRecord
import com.rdevzph.fpsmeter.util.BenchmarkCardGenerator
import com.rdevzph.fpsmeter.util.FactualSessionReport
import com.rdevzph.fpsmeter.util.SessionReportEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.roundToInt

@Composable
fun GameAnalyticsScreen(
    game: GroupedGameRecord,
    onNavigateBack: () -> Unit,
    onDeleteSession: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()) }
    val shortDateFormat = remember { SimpleDateFormat("MMM dd, yyyy • h:mm a", Locale.getDefault()) }

    // Pre-resolve strings using stringResource Compose API to avoid querying via LocalContext inside callbacks
    val csvSavedToast = stringResource(R.string.csv_saved_toast)
    val csvFailedToastFormat = stringResource(R.string.csv_failed_toast)
    val shareCsvTitle = stringResource(R.string.share_csv)

    // Session filter: null = All sessions combined, or a specific FpsSessionRecord
    var selectedSessionId by remember { mutableStateOf<String?>(null) }
    var showFilterMenu by remember { mutableStateOf(false) }
    var sessionToDelete by remember { mutableStateOf<FpsSessionRecord?>(null) }
    var sessionToShare by remember { mutableStateOf<FpsSessionRecord?>(null) }
    var chartZoom by remember { mutableStateOf(ChartZoom()) }
    LaunchedEffect(selectedSessionId) { chartZoom = ChartZoom() }

    val activeSession = remember(selectedSessionId, game.sessions) {
        if (selectedSessionId == null) null else game.sessions.firstOrNull { it.id == selectedSessionId }
    }

    // Single declaration of coreReportSessions at top level of GameAnalyticsScreen
    val coreReportSessions = remember(selectedSessionId, game.sessions) {
        if (selectedSessionId == null) {
            game.sessions
        } else {
            game.sessions.filter { it.id == selectedSessionId }
        }
    }

    // Combined or single session statistics
    val analyticsStats = remember(activeSession, game) {
        if (activeSession != null) {
            val samples = activeSession.fpsSamples.ifEmpty {
                synthesizeSamples(activeSession.durationSeconds, activeSession.avgFps)
            }
            val tempSamples = activeSession.tempSamples
            val cpuSamples = activeSession.cpuTempSamples
            val gpuSamples = activeSession.gpuTempSamples
            val variance = if (samples.isNotEmpty()) {
                calculateVariance(samples)
            } else if (activeSession.fpsVariance > 0f) {
                if (activeSession.fpsVariance > 100f) kotlin.math.sqrt(activeSession.fpsVariance) else activeSession.fpsVariance
            } else 0f
            val smoothness = if (activeSession.smoothnessPercent > 0f) activeSession.smoothnessPercent else calculateSmoothness(samples, activeSession.maxFps)
            val low5 = if (activeSession.low5PercentFps > 0f) activeSession.low5PercentFps else calculateLow5(samples, activeSession.minFps)
            val maxT = if (activeSession.maxTemperature > 0f) activeSession.maxTemperature else (tempSamples.maxOrNull() ?: 0f)
            val maxCpu = if (activeSession.maxCpuTemperature > 0f) activeSession.maxCpuTemperature else (cpuSamples.maxOrNull() ?: 0f)
            val maxGpu = if (activeSession.maxGpuTemperature > 0f) activeSession.maxGpuTemperature else (gpuSamples.maxOrNull() ?: 0f)
            val avgP = activeSession.avgPowerWatts

            AnalyticsData(
                label = dateFormat.format(Date(activeSession.startTime)),
                durationSeconds = activeSession.durationSeconds,
                maxFps = activeSession.maxFps,
                minFps = activeSession.minFps,
                avgFps = activeSession.avgFps,
                variance = variance,
                smoothness = smoothness,
                low5Fps = low5,
                maxTemp = maxT,
                maxCpuTemp = maxCpu,
                maxGpuTemp = maxGpu,
                avgPower = avgP,
                fpsSamples = samples,
                tempSamples = tempSamples,
                cpuTempSamples = cpuSamples,
                gpuTempSamples = gpuSamples,
                cpuLoadSamples = activeSession.cpuLoadSamples,
                gpuLoadSamples = activeSession.gpuLoadSamples
            )
        } else {
            // Aggregate all sessions for this game
            val allFpsSamples = mutableListOf<Int>()
            val allTempSamples = mutableListOf<Float>()
            val allCpuSamples = mutableListOf<Float>()
            val allGpuSamples = mutableListOf<Float>()
            val allCpuLoadSamples = mutableListOf<Int>()
            val allGpuLoadSamples = mutableListOf<Int>()
            var totalPowerSum = 0f
            var powerCount = 0

            game.sessions.forEach { s ->
                val samples = s.fpsSamples.ifEmpty {
                    synthesizeSamples(s.durationSeconds, s.avgFps)
                }
                allFpsSamples.addAll(samples)
                allTempSamples.addAll(s.tempSamples)
                allCpuSamples.addAll(s.cpuTempSamples)
                allGpuSamples.addAll(s.gpuTempSamples)
                val hasLoad = s.fpsSamples.isNotEmpty() &&
                        s.cpuLoadSamples.size == s.fpsSamples.size &&
                        s.gpuLoadSamples.size == s.fpsSamples.size
                allCpuLoadSamples.addAll(if (hasLoad) s.cpuLoadSamples else List(samples.size) { -1 })
                allGpuLoadSamples.addAll(if (hasLoad) s.gpuLoadSamples else List(samples.size) { -1 })
                if (s.avgPowerWatts > 0f) {
                    totalPowerSum += s.avgPowerWatts
                    powerCount++
                }
            }

            val maxFps = game.peakFps
            val minFps = game.lowestFps
            val avgFps = game.overallAvgFps
            val variance = calculateVariance(allFpsSamples)
            val smoothness = calculateSmoothness(allFpsSamples, maxFps)
            val low5 = calculateLow5(allFpsSamples, minFps)
            val maxT = allTempSamples.maxOrNull() ?: 0f
            val maxCpu = allCpuSamples.maxOrNull() ?: 0f
            val maxGpu = allGpuSamples.maxOrNull() ?: 0f
            val avgP = if (powerCount > 0) totalPowerSum / powerCount else 0f

            AnalyticsData(
                label = "${game.sessionCount} sessions • Total: ${formatDuration(game.totalDurationSeconds)}",
                durationSeconds = game.totalDurationSeconds,
                maxFps = maxFps,
                minFps = minFps,
                avgFps = avgFps,
                variance = variance,
                smoothness = smoothness,
                low5Fps = low5,
                maxTemp = maxT,
                maxCpuTemp = maxCpu,
                maxGpuTemp = maxGpu,
                avgPower = avgP,
                fpsSamples = allFpsSamples,
                tempSamples = allTempSamples,
                cpuTempSamples = allCpuSamples,
                gpuTempSamples = allGpuSamples,
                cpuLoadSamples = allCpuLoadSamples,
                gpuLoadSamples = allGpuLoadSamples
            )
        }
    }

    // CSV Document Export Launcher with explicit "text/csv" MIME type
    val saveCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        if (uri != null) {
            coroutineScope.launch(Dispatchers.IO) {
                try {
                    val csvContent = generateCsvContent(game, activeSession, analyticsStats)
                    context.contentResolver.openOutputStream(uri)?.use { os ->
                        os.write(csvContent.toByteArray(Charsets.UTF_8))
                    }
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, csvSavedToast, Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        val msg = String.format(csvFailedToastFormat, e.message ?: "")
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    fun triggerSaveCsv() {
        val cleanName = game.appName.replace("[^a-zA-Z0-9_-]".toRegex(), "_")
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        saveCsvLauncher.launch("fps_record_${cleanName}_$timestamp.csv")
    }

    fun triggerShareCsv() {
        coroutineScope.launch(Dispatchers.IO) {
            try {
                val csvContent = generateCsvContent(game, activeSession, analyticsStats)
                val cacheDir = File(context.cacheDir, "csv_exports").apply { mkdirs() }
                val cleanName = game.appName.replace("[^a-zA-Z0-9_-]".toRegex(), "_")
                val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val file = File(cacheDir, "fps_record_${cleanName}_$timestamp.csv")
                file.writeText(csvContent, Charsets.UTF_8)

                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/csv"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "${game.appName} FPS Performance Recording")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                withContext(Dispatchers.Main) {
                    val chooser = Intent.createChooser(shareIntent, shareCsvTitle).apply {
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(chooser)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    val msg = String.format(csvFailedToastFormat, e.message ?: "")
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // Delete single session confirmation dialog
    sessionToDelete?.let { session ->
        AlertDialog(
            onDismissRequest = { sessionToDelete = null },
            icon = {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(28.dp)
                )
            },
            title = {
                Text(stringResource(R.string.delete_session_title), fontWeight = FontWeight.Bold)
            },
            text = {
                Text(stringResource(R.string.delete_session_msg, game.appName))
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteSession(session.id)
                        if (selectedSessionId == session.id) {
                            selectedSessionId = null
                        }
                        sessionToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(stringResource(R.string.common_delete))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { sessionToDelete = null },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    // Share benchmark scorecard dialog
    sessionToShare?.let { session ->
        AlertDialog(
            onDismissRequest = { sessionToShare = null },
            title = { Text(stringResource(R.string.share_benchmark_scorecard), fontWeight = FontWeight.Bold) },
            text = {
                Text("Generate and share a verified benchmark scorecard image for this session?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        val target = sessionToShare
                        sessionToShare = null
                        if (target != null) {
                            coroutineScope.launch {
                                BenchmarkCardGenerator.shareSessionCard(context, target)
                            }
                        }
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.common_share))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { sessionToShare = null },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    Column(
        modifier = modifier.fillMaxSize()
    ) {
        // Compact Top Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onNavigateBack,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }

            Spacer(Modifier.width(6.dp))

            Text(
                text = game.appName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            // Session selector filter
            Box {
                IconButton(
                    onClick = { showFilterMenu = true },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.FilterList,
                        contentDescription = stringResource(R.string.analytics_session_selector),
                        tint = if (selectedSessionId != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(
                    expanded = showFilterMenu,
                    onDismissRequest = { showFilterMenu = false }
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(R.string.analytics_all_sessions),
                                fontWeight = if (selectedSessionId == null) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        leadingIcon = {
                            if (selectedSessionId == null) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            }
                        },
                        onClick = {
                            selectedSessionId = null
                            showFilterMenu = false
                        }
                    )
                    HorizontalDivider()
                    game.sessions.forEachIndexed { idx, s ->
                        val dateStr = shortDateFormat.format(Date(s.startTime))
                        val durStr = formatDuration(s.durationSeconds)
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        "Session ${game.sessions.size - idx}: $durStr",
                                        fontWeight = if (selectedSessionId == s.id) FontWeight.Bold else FontWeight.Normal
                                    )
                                    Text(
                                        "$dateStr • ${s.avgFps} FPS",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            leadingIcon = {
                                if (selectedSessionId == s.id) {
                                    Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                }
                            },
                            onClick = {
                                selectedSessionId = s.id
                                showFilterMenu = false
                            }
                        )
                    }
                }
            }

            // CSV Export options
            var showExportMenu by remember { mutableStateOf(false) }
            Box {
                IconButton(
                    onClick = { showExportMenu = true },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.FileDownload,
                        contentDescription = stringResource(R.string.analytics_export_csv),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(
                    expanded = showExportMenu,
                    onDismissRequest = { showExportMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.save_csv)) },
                        leadingIcon = { Icon(Icons.Default.Save, contentDescription = null) },
                        onClick = {
                            showExportMenu = false
                            triggerSaveCsv()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.share_csv)) },
                        leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                        onClick = {
                            showExportMenu = false
                            triggerShareCsv()
                        }
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .weight(1f),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { OutlinedButton(onClick = { context.startActivity(Intent(context, org.perfettolab.foundation.DiagnosticsActivity::class.java).putExtra("target_package", game.packageName)) }) { Text("Advanced Diagnostics") } }
            // 1. TOP: Recorded Sessions breakdown list
            if (game.sessions.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.analytics_recorded_sessions, game.sessions.size),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                    )
                }

                items(game.sessions.size) { index ->
                    val s = game.sessions[index]
                    val isSelected = selectedSessionId == s.id
                    SessionRowCard(
                        session = s,
                        index = game.sessions.size - index,
                        formattedDate = shortDateFormat.format(Date(s.startTime)),
                        isSelected = isSelected,
                        onSelect = {
                            selectedSessionId = if (isSelected) null else s.id
                        },
                        onShare = { sessionToShare = s },
                        onDelete = { sessionToDelete = s }
                    )
                }
            }

            // 2. MIDDLE: Performance Summary & Charts
            item {
                PerformanceSummaryCard(
                    stats = analyticsStats,
                    appName = game.appName,
                    packageName = game.packageName
                )
            }

            item {
                FpsTemperatureZoomCard(
                    zoom = chartZoom,
                    onZoomChange = { chartZoom = it },
                    stats = analyticsStats
                )
            }

            item {
                FrameTimeZoomCard(
                    zoom = chartZoom,
                    onZoomChange = { chartZoom = it },
                    stats = analyticsStats
                )
            }

            item { CpuLoadCard(stats = analyticsStats, zoom = chartZoom, onZoomChange = { chartZoom = it }) }
            item { GpuLoadCard(stats = analyticsStats, zoom = chartZoom, onZoomChange = { chartZoom = it }) }
            item { CombinedPerformanceCard(stats = analyticsStats, zoom = chartZoom, onZoomChange = { chartZoom = it }) }

            // 3. Per-Core CPU Report Card (Claude's CoreReportCard architecture)
            item {
                CoreReportCard(sessions = coreReportSessions)
            }

            // 4. BOTTOM: Factual Telemetry Report Card (SessionReportEngine)
            item {
                val factualReport = remember(analyticsStats, game.appName, coreReportSessions) {
                    SessionReportEngine.generateFactualReport(analyticsStats, game.appName, coreReportSessions)
                }
                FactualSummaryCard(report = factualReport)
            }
        }
    }
}

data class AnalyticsData(
    val label: String,
    val durationSeconds: Long,
    val maxFps: Int,
    val minFps: Int,
    val avgFps: Int,
    val variance: Float,
    val smoothness: Float,
    val low5Fps: Float,
    val maxTemp: Float,
    val maxCpuTemp: Float = 0f,
    val maxGpuTemp: Float = 0f,
    val avgPower: Float = 0f,
    val fpsSamples: List<Int> = emptyList(),
    val tempSamples: List<Float> = emptyList(),
    val cpuTempSamples: List<Float> = emptyList(),
    val gpuTempSamples: List<Float> = emptyList(),
    val cpuLoadSamples: List<Int> = emptyList(),
    val gpuLoadSamples: List<Int> = emptyList()
)

@Composable
private fun FactualSummaryCard(report: FactualSessionReport) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = report.summaryTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(text = report.fpsVerdict, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(4.dp))
            Text(text = report.cpuVerdict, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(4.dp))
            Text(text = report.gpuVerdict, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(4.dp))
            Text(text = report.systemVerdict, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// Exactly ONE @Composable annotation on PerformanceSummaryCard
@Composable
private fun PerformanceSummaryCard(
    stats: AnalyticsData,
    appName: String,
    packageName: String
) {
    val hasSocTemps = stats.maxCpuTemp > 0f || stats.maxGpuTemp > 0f

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppIconImage(packageName = packageName, appName = appName, modifier = Modifier.size(32.dp))
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stats.label,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            if (hasSocTemps) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MetricTile(
                        topLabel = stringResource(R.string.analytics_max_fps),
                        value = String.format(Locale.US, "%.1f", stats.maxFps.toFloat()),
                        bottomLabel = "FPS",
                        valueColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        topLabel = stringResource(R.string.analytics_min_fps),
                        value = String.format(Locale.US, "%.1f", stats.minFps.toFloat()),
                        bottomLabel = "FPS",
                        valueColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        topLabel = stringResource(R.string.analytics_avg_fps),
                        value = String.format(Locale.US, "%.1f", stats.avgFps.toFloat()),
                        bottomLabel = "FPS",
                        valueColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        topLabel = stringResource(R.string.analytics_variance),
                        value = String.format(Locale.US, "%.1f", stats.variance),
                        bottomLabel = "FPS",
                        valueColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        topLabel = stringResource(R.string.smoothness_score_label),
                        value = String.format(Locale.US, "%.1f%%", stats.smoothness),
                        bottomLabel = stringResource(R.string.analytics_smoothness),
                        valueColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MetricTile(
                        topLabel = stringResource(R.string.analytics_low_5),
                        value = String.format(Locale.US, "%.1f", stats.low5Fps),
                        bottomLabel = "FPS",
                        valueColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        topLabel = stringResource(R.string.analytics_max_fps),
                        value = if (stats.maxTemp > 0f) String.format(Locale.US, "%.1f°C", stats.maxTemp) else "N/A",
                        bottomLabel = stringResource(R.string.analytics_temp_label),
                        valueColor = if (stats.maxTemp > 0f) Color(0xFFFFA000) else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        topLabel = stringResource(R.string.analytics_max_fps),
                        value = if (stats.maxCpuTemp > 0f) String.format(Locale.US, "%.1f°C", stats.maxCpuTemp) else "N/A",
                        bottomLabel = stringResource(R.string.analytics_cpu_temp_label),
                        valueColor = if (stats.maxCpuTemp > 0f) Color(0xFFFF5722) else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        topLabel = stringResource(R.string.analytics_max_fps),
                        value = if (stats.maxGpuTemp > 0f) String.format(Locale.US, "%.1f°C", stats.maxGpuTemp) else "N/A",
                        bottomLabel = stringResource(R.string.analytics_gpu_temp_label),
                        valueColor = if (stats.maxGpuTemp > 0f) Color(0xFFAB47BC) else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        topLabel = stringResource(R.string.analytics_avg_fps),
                        value = if (stats.avgPower > 0f) String.format(Locale.US, "%.2f", stats.avgPower) else formatDuration(stats.durationSeconds),
                        bottomLabel = if (stats.avgPower > 0f) stringResource(R.string.analytics_power_label) else stringResource(R.string.bench_duration),
                        valueColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MetricTile(
                        topLabel = stringResource(R.string.analytics_max_fps),
                        value = String.format(Locale.US, "%.1f", stats.maxFps.toFloat()),
                        bottomLabel = "FPS",
                        valueColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        topLabel = stringResource(R.string.analytics_min_fps),
                        value = String.format(Locale.US, "%.1f", stats.minFps.toFloat()),
                        bottomLabel = "FPS",
                        valueColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        topLabel = stringResource(R.string.analytics_avg_fps),
                        value = String.format(Locale.US, "%.1f", stats.avgFps.toFloat()),
                        bottomLabel = "FPS",
                        valueColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        topLabel = stringResource(R.string.analytics_variance),
                        value = String.format(Locale.US, "%.1f", stats.variance),
                        bottomLabel = "FPS",
                        valueColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MetricTile(
                        topLabel = stringResource(R.string.smoothness_score_label),
                        value = String.format(Locale.US, "%.1f%%", stats.smoothness),
                        bottomLabel = stringResource(R.string.analytics_smoothness),
                        valueColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        topLabel = stringResource(R.string.analytics_low_5),
                        value = String.format(Locale.US, "%.1f", stats.low5Fps),
                        bottomLabel = "FPS",
                        valueColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        topLabel = stringResource(R.string.analytics_max_fps),
                        value = if (stats.maxTemp > 0f) String.format(Locale.US, "%.1f°C", stats.maxTemp) else "N/A",
                        bottomLabel = stringResource(R.string.analytics_temp_label),
                        valueColor = if (stats.maxTemp > 0f) Color(0xFFFFA000) else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        topLabel = stringResource(R.string.analytics_avg_fps),
                        value = if (stats.avgPower > 0f) String.format(Locale.US, "%.2f", stats.avgPower) else formatDuration(stats.durationSeconds),
                        bottomLabel = if (stats.avgPower > 0f) stringResource(R.string.analytics_power_label) else stringResource(R.string.bench_duration),
                        valueColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    topLabel: String,
    value: String,
    bottomLabel: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = topLabel,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(1.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
            fontWeight = FontWeight.Bold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(1.dp))
        Text(
            text = bottomLabel,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SessionRowCard(
    session: FpsSessionRecord,
    index: Int,
    formattedDate: String,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelect() },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        ),
        border = androidx.compose.foundation.BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "#$index",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${session.avgFps} FPS avg",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "• ${formatDuration(session.durationSeconds)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = formattedDate,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            IconButton(onClick = onShare, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Default.Share,
                    contentDescription = "Share",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }

            IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = "Delete",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

private fun formatDuration(durationSeconds: Long): String {
    val m = durationSeconds / 60
    val s = durationSeconds % 60
    return if (m > 0) "${m}m ${s}s" else "${s}s"
}

private fun calculateVariance(samples: List<Int>): Float {
    if (samples.isEmpty()) return 0f
    val mean = samples.average()
    val sumSq = samples.sumOf { (it - mean) * (it - mean) }
    return kotlin.math.sqrt(sumSq / samples.size).toFloat()
}

private fun calculateSmoothness(samples: List<Int>, high: Int): Float {
    if (samples.isEmpty()) return 100f
    val target = if (high >= 90) 60 else 45
    val smooth = samples.count { it >= target }
    return (smooth.toFloat() / samples.size) * 100f
}

private fun calculateLow5(samples: List<Int>, minFps: Int): Float {
    if (samples.isEmpty()) return minFps.toFloat()
    val sorted = samples.sorted()
    val idx = (sorted.size * 0.05).toInt().coerceIn(0, sorted.lastIndex)
    return sorted[idx].toFloat()
}

private fun synthesizeSamples(durationSec: Long, avg: Int): List<Int> {
    val count = durationSec.toInt().coerceIn(1, 3600)
    return List(count) { avg }
}

private fun generateCsvContent(
    game: GroupedGameRecord,
    selectedSession: FpsSessionRecord?,
    stats: AnalyticsData
): String {
    val sb = StringBuilder()
    sb.appendLine("# FPS Meter Performance Telemetry Export")
    sb.appendLine("# Application: ${game.appName} (${game.packageName})")
    sb.appendLine("# Export Date: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")

    if (selectedSession != null) {
        sb.appendLine("# Mode: Single Session (ID: ${selectedSession.id})")
        sb.appendLine("# Session Date: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(selectedSession.startTime))}")
        if (selectedSession.graphicsApi.isNotEmpty()) {
            sb.appendLine("# Graphics API: ${selectedSession.graphicsApi}${if (selectedSession.apiAssumed) " (Assumed)" else ""}")
        }
        if (selectedSession.gpuSource.isNotEmpty()) {
            sb.appendLine("# GPU Source: ${selectedSession.gpuSource}")
        }
        if (selectedSession.maxFrameMs > 0) {
            sb.appendLine("# Max Frame Time: ${selectedSession.maxFrameMs} ms, Frames > 40ms: ${selectedSession.framesOver40Ms}")
        }
        if (selectedSession.coreClusters.isNotEmpty()) {
            sb.appendLine("# CPU Core Clusters: ${selectedSession.coreClusters}")
        }
    } else {
        sb.appendLine("# Mode: All Sessions Combined (${game.sessionCount} sessions)")
    }

    sb.appendLine("# Duration: ${formatDuration(stats.durationSeconds)}")
    sb.appendLine("# Max FPS: ${stats.maxFps}, Min FPS: ${stats.minFps}, Avg FPS: ${stats.avgFps}")
    sb.appendLine("# Variance: ${stats.variance}, Smoothness: ${stats.smoothness}%, 5% Low FPS: ${stats.low5Fps}")
    if (stats.maxTemp > 0f) sb.appendLine("# Max Battery Temperature: ${stats.maxTemp} °C")
    if (stats.maxCpuTemp > 0f) sb.appendLine("# Max CPU Temperature: ${stats.maxCpuTemp} °C")
    if (stats.maxGpuTemp > 0f) sb.appendLine("# Max GPU Temperature: ${stats.maxGpuTemp} °C")
    if (stats.avgPower > 0f) sb.appendLine("# Avg Power: ${stats.avgPower} W")
    sb.appendLine("#")
    sb.appendLine("Second,FPS,FrameTime_ms,Battery_Temp_C,CPU_Temp_C,GPU_Temp_C,CPU_Load_Pct,GPU_Load_Pct")

    val samples = stats.fpsSamples
    val temps = stats.tempSamples
    val cpuTemps = stats.cpuTempSamples
    val gpuTemps = stats.gpuTempSamples
    val cpuLoads = stats.cpuLoadSamples
    val gpuLoads = stats.gpuLoadSamples

    val maxLen = samples.size
    for (i in 0 until maxLen) {
        val fpsVal = samples[i]
        val frameTimeMs = if (fpsVal > 0) String.format(Locale.US, "%.2f", 1000f / fpsVal) else "0.00"
        val batTemp = if (i < temps.size && temps[i] > 0f) String.format(Locale.US, "%.1f", temps[i]) else ""
        val cpuTemp = if (i < cpuTemps.size && cpuTemps[i] > 0f) String.format(Locale.US, "%.1f", cpuTemps[i]) else ""
        val gpuTemp = if (i < gpuTemps.size && gpuTemps[i] > 0f) String.format(Locale.US, "%.1f", gpuTemps[i]) else ""
        val cpuLoad = if (i < cpuLoads.size && cpuLoads[i] >= 0) cpuLoads[i].toString() else ""
        val gpuLoad = if (i < gpuLoads.size && gpuLoads[i] >= 0) gpuLoads[i].toString() else ""
        sb.appendLine("${i + 1},$fpsVal,$frameTimeMs,$batTemp,$cpuTemp,$gpuTemp,$cpuLoad,$gpuLoad")
    }

    return sb.toString()
}
