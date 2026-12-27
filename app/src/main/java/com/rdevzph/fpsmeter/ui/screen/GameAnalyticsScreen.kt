/*
 * FPS Meter Android
 * Copyright (c) 2026 Romel Brosas (https://github.com/rdevz-ph/FPS-Meter-Android)
 * SPDX-License-Identifier: MIT
 */

package com.rdevzph.fpsmeter.ui.screen

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.rdevzph.fpsmeter.R
import com.rdevzph.fpsmeter.model.FpsSessionRecord
import com.rdevzph.fpsmeter.ui.theme.ApplyDialogGlassBlur
import com.rdevzph.fpsmeter.ui.theme.glassDialogContainerColor
import com.rdevzph.fpsmeter.util.BenchmarkCardGenerator
import com.rdevzph.fpsmeter.viewmodel.OverlaySettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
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

    // Session filter: emptySet = All sessions combined, or 1+ selected session IDs (supports long-press multi-select)
    var selectedSessionIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showFilterMenu by remember { mutableStateOf(false) }
    var sessionToDelete by remember { mutableStateOf<FpsSessionRecord?>(null) }
    var sessionToShare by remember { mutableStateOf<FpsSessionRecord?>(null) }

    // Screenshot / PDF capture state for the analytics report (Summary + Charts + Footer Watermark)
    val reportGraphicsLayer = rememberGraphicsLayer()
    var isCapturingReport by remember { mutableStateOf(false) }
    var pendingReportBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var previewReportBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var previewDefaultPdf by remember { mutableStateOf(false) }

    // Chart visibility & recording settings (synced with OverlaySettings)
    var chartSettings by remember { mutableStateOf(OverlaySettings.load(context)) }
    val updateChartSettings: (OverlaySettings) -> Unit = { updated ->
        chartSettings = updated
        OverlaySettings.save(context, updated)
    }

    val selectedSessions = remember(selectedSessionIds, game.sessions) {
        if (selectedSessionIds.isEmpty()) {
            // Sort oldest-first (left to right) for chronological timeline display
            game.sessions.sortedBy { it.startTime }
        } else {
            game.sessions.filter { it.id in selectedSessionIds }.sortedBy { it.startTime }
        }
    }
    val activeSingleSession = remember(selectedSessionIds, selectedSessions) {
        if (selectedSessionIds.size == 1) selectedSessions.firstOrNull() else null
    }

    // Combined or single session statistics
    val analyticsStats = remember(activeSingleSession, selectedSessions, game) {
        if (activeSingleSession != null) {
            val samples = activeSingleSession.fpsSamples.ifEmpty {
                synthesizeSamples(activeSingleSession.durationSeconds, activeSingleSession.avgFps, activeSingleSession.minFps, activeSingleSession.maxFps)
            }
            val tempSamples = activeSingleSession.tempSamples
            val cpuSamples = activeSingleSession.cpuTempSamples
            val gpuSamples = activeSingleSession.gpuTempSamples
            val powerSamples = activeSingleSession.powerSamples
            val cpuLoadSamples = activeSingleSession.cpuLoadSamples
            val gpuLoadSamples = activeSingleSession.gpuLoadSamples
            val variance = if (samples.isNotEmpty()) {
                calculateVariance(samples)
            } else if (activeSingleSession.fpsVariance > 0f) {
                if (activeSingleSession.fpsVariance > 100f) kotlin.math.sqrt(activeSingleSession.fpsVariance) else activeSingleSession.fpsVariance
            } else 0f
            val smoothness = if (activeSingleSession.smoothnessPercent > 0f) activeSingleSession.smoothnessPercent else calculateSmoothness(samples, activeSingleSession.maxFps)
            val low5 = if (activeSingleSession.low5PercentFps > 0f) activeSingleSession.low5PercentFps else calculateLow5(samples, activeSingleSession.minFps)
            val maxT = if (activeSingleSession.maxTemperature > 0f) activeSingleSession.maxTemperature else (tempSamples.maxOrNull() ?: 0f)
            val maxCpu = if (activeSingleSession.maxCpuTemperature > 0f) activeSingleSession.maxCpuTemperature else (cpuSamples.maxOrNull() ?: 0f)
            val maxGpu = if (activeSingleSession.maxGpuTemperature > 0f) activeSingleSession.maxGpuTemperature else (gpuSamples.maxOrNull() ?: 0f)
            val avgP = if (activeSingleSession.avgPowerWatts > 0f) activeSingleSession.avgPowerWatts else if (powerSamples.isNotEmpty()) powerSamples.average().toFloat() else 0f

            AnalyticsData(
                label = dateFormat.format(Date(activeSingleSession.startTime)),
                durationSeconds = activeSingleSession.durationSeconds,
                maxFps = activeSingleSession.maxFps,
                minFps = activeSingleSession.minFps,
                avgFps = activeSingleSession.avgFps,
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
                powerSamples = powerSamples,
                cpuLoadSamples = cpuLoadSamples,
                gpuLoadSamples = gpuLoadSamples
            )
        } else {
            // Aggregate selected sessions (or all sessions) in chronological order (oldest -> newest)
            val allFpsSamples = mutableListOf<Int>()
            val allTempSamples = mutableListOf<Float>()
            val allCpuSamples = mutableListOf<Float>()
            val allGpuSamples = mutableListOf<Float>()
            val allPowerSamples = mutableListOf<Float>()
            val allCpuLoadSamples = mutableListOf<Float>()
            val allGpuLoadSamples = mutableListOf<Float>()
            var totalPowerSum = 0f
            var powerCount = 0
            var totalDuration = 0L

            selectedSessions.forEach { s ->
                val samples = s.fpsSamples.ifEmpty {
                    synthesizeSamples(s.durationSeconds, s.avgFps, s.minFps, s.maxFps)
                }
                allFpsSamples.addAll(samples)
                allTempSamples.addAll(s.tempSamples)
                allCpuSamples.addAll(s.cpuTempSamples)
                allGpuSamples.addAll(s.gpuTempSamples)
                allPowerSamples.addAll(s.powerSamples)
                allCpuLoadSamples.addAll(s.cpuLoadSamples)
                allGpuLoadSamples.addAll(s.gpuLoadSamples)
                totalDuration += s.durationSeconds
                if (s.avgPowerWatts > 0f) {
                    totalPowerSum += s.avgPowerWatts
                    powerCount++
                }
            }

            val maxFps = selectedSessions.maxOfOrNull { it.maxFps } ?: game.peakFps
            val minFps = selectedSessions.minOfOrNull { it.minFps } ?: game.lowestFps
            val avgFps = if (allFpsSamples.isNotEmpty()) allFpsSamples.average().roundToInt() else game.overallAvgFps
            val variance = calculateVariance(allFpsSamples)
            val smoothness = calculateSmoothness(allFpsSamples, maxFps)
            val low5 = calculateLow5(allFpsSamples, minFps)
            val maxT = allTempSamples.maxOrNull() ?: selectedSessions.maxOfOrNull { it.maxTemperature } ?: 0f
            val maxCpu = allCpuSamples.maxOrNull() ?: selectedSessions.maxOfOrNull { it.maxCpuTemperature } ?: 0f
            val maxGpu = allGpuSamples.maxOrNull() ?: selectedSessions.maxOfOrNull { it.maxGpuTemperature } ?: 0f
            val avgP = if (powerCount > 0) totalPowerSum / powerCount else if (allPowerSamples.isNotEmpty()) allPowerSamples.average().toFloat() else 0f

            AnalyticsData(
                label = "${selectedSessions.size} sessions • Total: ${formatDuration(totalDuration)}",
                durationSeconds = totalDuration,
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
                powerSamples = allPowerSamples,
                cpuLoadSamples = allCpuLoadSamples,
                gpuLoadSamples = allGpuLoadSamples
            )
        }
    }

    // Image (PNG) Export Launcher
    val saveImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png")
    ) { uri: Uri? ->
        val bmp = pendingReportBitmap
        pendingReportBitmap = null
        if (uri != null && bmp != null) {
            coroutineScope.launch(Dispatchers.IO) {
                val exportBmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bmp.config == Bitmap.Config.HARDWARE) {
                    bmp.copy(Bitmap.Config.ARGB_8888, false)
                } else {
                    bmp
                }
                try {
                    context.contentResolver.openOutputStream(uri)?.use { os ->
                        exportBmp.compress(Bitmap.CompressFormat.PNG, 100, os)
                    }
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, context.getString(R.string.image_saved_toast), Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, context.getString(R.string.export_report_failed_toast, e.message ?: ""), Toast.LENGTH_SHORT).show()
                    }
                } finally {
                    if (exportBmp !== bmp) {
                        exportBmp.recycle()
                    }
                }
            }
        }
    }

    // PDF Export Launcher
    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri: Uri? ->
        val bmp = pendingReportBitmap
        pendingReportBitmap = null
        if (uri != null && bmp != null) {
            coroutineScope.launch(Dispatchers.IO) {
                val softwareBmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bmp.config == Bitmap.Config.HARDWARE) {
                    bmp.copy(Bitmap.Config.ARGB_8888, false)
                } else {
                    bmp
                }
                val pdfDocument = PdfDocument()
                try {
                    val pageWidth = 595
                    val pageHeight = max(1, (pageWidth.toFloat() * softwareBmp.height / max(1, softwareBmp.width)).roundToInt())
                    val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create()
                    val page = pdfDocument.startPage(pageInfo)
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    page.canvas.drawBitmap(softwareBmp, null, Rect(0, 0, pageWidth, pageHeight), paint)
                    pdfDocument.finishPage(page)
                    context.contentResolver.openOutputStream(uri)?.use { os ->
                        pdfDocument.writeTo(os)
                    }
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, context.getString(R.string.pdf_saved_toast), Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, context.getString(R.string.export_report_failed_toast, e.message ?: ""), Toast.LENGTH_SHORT).show()
                    }
                } finally {
                    pdfDocument.close()
                    if (softwareBmp !== bmp) {
                        softwareBmp.recycle()
                    }
                }
            }
        }
    }

    fun launchSaveReportFile(bmp: Bitmap, asPdf: Boolean) {
        pendingReportBitmap = bmp
        val cleanName = game.appName.replace("[^a-zA-Z0-9_-]".toRegex(), "_")
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        if (asPdf) {
            savePdfLauncher.launch("fps_report_${cleanName}_$timestamp.pdf")
        } else {
            saveImageLauncher.launch("fps_report_${cleanName}_$timestamp.png")
        }
    }

    fun triggerExportReport(asPdf: Boolean) {
        coroutineScope.launch {
            try {
                isCapturingReport = true
                // Wait two frames so Chart Settings hides and Game Title + Watermark render into GraphicsLayer
                withFrameNanos { }
                withFrameNanos { }
                val bmp = reportGraphicsLayer.toImageBitmap().asAndroidBitmap()
                isCapturingReport = false
                previewDefaultPdf = asPdf
                previewReportBitmap = bmp
            } catch (e: Exception) {
                isCapturingReport = false
                Toast.makeText(context, context.getString(R.string.export_report_failed_toast, e.message ?: ""), Toast.LENGTH_SHORT).show()
            }
        }
    }

    // CSV Document Export Launcher
    val saveCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        if (uri != null) {
            coroutineScope.launch(Dispatchers.IO) {
                try {
                    val csvContent = generateCsvContent(game, activeSingleSession, analyticsStats)
                    context.contentResolver.openOutputStream(uri)?.use { os ->
                        os.write(csvContent.toByteArray(Charsets.UTF_8))
                    }
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, context.getString(R.string.csv_saved_toast), Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, context.getString(R.string.csv_failed_toast, e.message ?: ""), Toast.LENGTH_SHORT).show()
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
                val csvContent = generateCsvContent(game, activeSingleSession, analyticsStats)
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
                    val chooser = Intent.createChooser(shareIntent, context.getString(R.string.share_csv)).apply {
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(chooser)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, context.getString(R.string.csv_failed_toast, e.message ?: ""), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // Report Image / PDF Preview Dialog before saving
    previewReportBitmap?.let { bmp ->
        AlertDialog(
            onDismissRequest = { previewReportBitmap = null },
            containerColor = glassDialogContainerColor(),
            title = {
                ApplyDialogGlassBlur()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (previewDefaultPdf) Icons.Default.PictureAsPdf else Icons.Default.Image,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.analytics_report_preview),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                            RoundedCornerShape(12.dp)
                        )
                        .verticalScroll(rememberScrollState())
                ) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            previewReportBitmap = null
                            launchSaveReportFile(bmp, asPdf = !previewDefaultPdf)
                        },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(if (previewDefaultPdf) "PNG" else "PDF")
                    }
                    Button(
                        onClick = {
                            previewReportBitmap = null
                            launchSaveReportFile(bmp, asPdf = previewDefaultPdf)
                        },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (previewDefaultPdf) "Save PDF" else "Save PNG")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { previewReportBitmap = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
            shape = RoundedCornerShape(20.dp)
        )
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
                        if (session.id in selectedSessionIds) {
                            selectedSessionIds = selectedSessionIds - session.id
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
        // Compact Top Toolbar matching Scene reference design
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
                        tint = if (selectedSessionIds.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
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
                                fontWeight = if (selectedSessionIds.isEmpty()) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        leadingIcon = {
                            if (selectedSessionIds.isEmpty()) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            }
                        },
                        onClick = {
                            selectedSessionIds = emptySet()
                            showFilterMenu = false
                        }
                    )
                    HorizontalDivider()
                    game.sessions.forEachIndexed { idx, s ->
                        val dateStr = shortDateFormat.format(Date(s.startTime))
                        val durStr = formatDuration(s.durationSeconds)
                        val isInSelection = s.id in selectedSessionIds
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        "Session ${game.sessions.size - idx}: $durStr",
                                        fontWeight = if (isInSelection) FontWeight.Bold else FontWeight.Normal
                                    )
                                    Text(
                                        "$dateStr • ${s.avgFps} FPS",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            leadingIcon = {
                                if (isInSelection) {
                                    Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                }
                            },
                            onClick = {
                                selectedSessionIds = if (isInSelection) selectedSessionIds - s.id else selectedSessionIds + s.id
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
                        text = { Text(stringResource(R.string.save_as_image)) },
                        leadingIcon = { Icon(Icons.Default.Image, contentDescription = null) },
                        onClick = {
                            showExportMenu = false
                            triggerExportReport(asPdf = false)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.save_as_pdf)) },
                        leadingIcon = { Icon(Icons.Default.PictureAsPdf, contentDescription = null) },
                        onClick = {
                            showExportMenu = false
                            triggerExportReport(asPdf = true)
                        }
                    )
                    HorizontalDivider()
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
            // Exportable report container (Summary + FPS/Temp Chart + Frame Time + Footer Watermark, excluding Recorded Sessions & Chart Settings)
            item {
                val captureBgColor = MaterialTheme.colorScheme.background
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawWithContent {
                            reportGraphicsLayer.record {
                                this@drawWithContent.drawContent()
                            }
                            drawLayer(reportGraphicsLayer)
                        }
                        .then(
                            if (isCapturingReport) {
                                Modifier
                                    .background(captureBgColor)
                                    .padding(14.dp)
                            } else {
                                Modifier
                            }
                        ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Card 1: Performance Summary Card
                    PerformanceSummaryCard(
                        stats = analyticsStats,
                        appName = game.appName,
                        packageName = game.packageName,
                        showGameTitle = isCapturingReport
                    )

                    // Card 2: FPS, Temperature, Power & Load Timeline Chart (Chart Settings hidden during capture)
                    FpsTemperatureChartCard(
                        stats = analyticsStats,
                        chartSettings = chartSettings,
                        onChartSettingsChange = updateChartSettings,
                        showChartSettings = !isCapturingReport
                    )

                    // Card 3: Frame Time (ms) Chart
                    if (chartSettings.chartShowFrameTime) {
                        FrameTimeChartCard(
                            stats = analyticsStats
                        )
                    }

                    // Small footer watermark shown only in exported Image / PDF
                    if (isCapturingReport) {
                        AnalyticsReportFooterWatermark()
                    }
                }
            }

            // Card 4: Recorded Sessions breakdown list
            if (game.sessions.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.analytics_recorded_sessions, game.sessions.size),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = stringResource(R.string.analytics_multiselect_hint),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (selectedSessionIds.isNotEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        text = stringResource(R.string.analytics_selected_sessions, selectedSessionIds.size),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                TextButton(
                                    onClick = { selectedSessionIds = emptySet() },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(stringResource(R.string.analytics_clear_selection), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }

                items(game.sessions.size) { index ->
                    val s = game.sessions[index]
                    val isSelected = s.id in selectedSessionIds
                    SessionRowCard(
                        session = s,
                        index = game.sessions.size - index,
                        formattedDate = shortDateFormat.format(Date(s.startTime)),
                        isSelected = isSelected,
                        onSelect = {
                            selectedSessionIds = if (selectedSessionIds.size > 1) {
                                if (isSelected) selectedSessionIds - s.id else selectedSessionIds + s.id
                            } else {
                                if (isSelected) emptySet() else setOf(s.id)
                            }
                        },
                        onLongSelect = {
                            selectedSessionIds = if (isSelected) selectedSessionIds - s.id else selectedSessionIds + s.id
                        },
                        onShare = { sessionToShare = s },
                        onDelete = { sessionToDelete = s }
                    )
                }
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
    val avgPower: Float,
    val fpsSamples: List<Int>,
    val tempSamples: List<Float>,
    val cpuTempSamples: List<Float> = emptyList(),
    val gpuTempSamples: List<Float> = emptyList(),
    val powerSamples: List<Float> = emptyList(),
    val cpuLoadSamples: List<Float> = emptyList(),
    val gpuLoadSamples: List<Float> = emptyList()
)

@Composable
private fun PerformanceSummaryCard(
    stats: AnalyticsData,
    appName: String,
    packageName: String,
    showGameTitle: Boolean = false
) {
    val hasSocTemps = stats.maxCpuTemp > 0f || stats.maxGpuTemp > 0f

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Header: App icon + Session label
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppIconImage(packageName = packageName, appName = appName, modifier = Modifier.size(32.dp))
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    if (showGameTitle) {
                        Text(
                            text = appName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = stats.label,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // 5-Column Grid Layout: Exactly 2 rows when CPU/GPU thermals exist (10 metrics total)
            if (hasSocTemps) {
                // Row 1 (5 items): MAX, MIN, AVG, VARIANCE, SMOOTHNESS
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

                // Row 2 (5 items): 5% LOW, BATTERY, CPU, GPU, POWER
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
                // Standard 4-Column Grid: 2 rows of 4 columns (8 metrics total)
                // Row 1: MAX, MIN, AVG, VARIANCE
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

                // Row 2: Smoothness, 5% Low, MAX Temp, AVG Power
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FpsTemperatureChartCard(
    stats: AnalyticsData,
    chartSettings: OverlaySettings,
    onChartSettingsChange: (OverlaySettings) -> Unit,
    showChartSettings: Boolean = true
) {
    var touchX by remember { mutableStateOf<Float?>(null) }
    var chartBoxWidthPx by remember { mutableStateOf(0f) }
    var chartSettingsExpanded by remember { mutableStateOf(false) }

    val samples = stats.fpsSamples
    val tempSamples = stats.tempSamples
    val cpuSamples = stats.cpuTempSamples
    val gpuSamples = stats.gpuTempSamples
    val powerSamples = stats.powerSamples
    val cpuLoadSamples = stats.cpuLoadSamples
    val gpuLoadSamples = stats.gpuLoadSamples

    val showFps = chartSettings.chartShowFps && samples.isNotEmpty()
    val hasBatTemp = chartSettings.chartShowBatteryTemp && tempSamples.isNotEmpty()
    val hasCpuTemp = chartSettings.chartShowCpuTemp && cpuSamples.isNotEmpty()
    val hasGpuTemp = chartSettings.chartShowGpuTemp && gpuSamples.isNotEmpty()
    val hasPower = chartSettings.chartShowPower && powerSamples.isNotEmpty()
    val hasCpuLoad = chartSettings.chartShowCpuLoad && cpuLoadSamples.isNotEmpty()
    val hasGpuLoad = chartSettings.chartShowGpuLoad && gpuLoadSamples.isNotEmpty()
    val hasAnyTemp = hasBatTemp || hasCpuTemp || hasGpuTemp

    val batColor = Color(0xFFFFA000)     // Amber/Orange for Battery
    val cpuColor = Color(0xFFFF5722)     // Deep Orange/Coral for CPU Temp
    val gpuColor = Color(0xFFAB47BC)     // Purple for GPU Temp
    val powerColor = Color(0xFF00BCD4)   // Cyan for Power (W)
    val cpuLoadColor = Color(0xFF42A5F5) // Blue for CPU Load (%)
    val gpuLoadColor = Color(0xFF66BB6A) // Green for GPU Load (%)

    val leftPaddingPx = 32f
    val rightPaddingPx = if (hasAnyTemp) 32f else 12f

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.analytics_fps_chart),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (hasAnyTemp) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.analytics_temp_chart),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Chart Canvas
            val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
            val fpsLineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
            val indicatorColor = MaterialTheme.colorScheme.primary

            val maxFpsVal = max(120, ((stats.maxFps + 9) / 10) * 10)

            val minTemp = 30f
            val peakObservedTemp = maxOf(
                tempSamples.maxOrNull() ?: 0f,
                cpuSamples.maxOrNull() ?: 0f,
                gpuSamples.maxOrNull() ?: 0f,
                45f
            )
            val maxTemp = max(50f, peakObservedTemp + 2f)
            val maxPower = max(10f, (powerSamples.maxOrNull() ?: 0f) + 1f)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(175.dp)
                    .onSizeChanged { chartBoxWidthPx = it.width.toFloat() }
                    .pointerInput(samples) {
                        detectTapGestures(
                            onTap = { offset -> touchX = offset.x },
                            onPress = { offset ->
                                touchX = offset.x
                                tryAwaitRelease()
                                touchX = null
                            }
                        )
                    }
                    .pointerInput(samples) {
                        detectDragGestures(
                            onDrag = { change, _ -> touchX = change.position.x },
                            onDragEnd = { touchX = null },
                            onDragCancel = { touchX = null }
                        )
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val leftPadding = leftPaddingPx
                    val rightPadding = rightPaddingPx
                    val topPadding = 12f
                    val bottomPadding = 20f

                    val chartWidth = w - leftPadding - rightPadding
                    val chartHeight = h - topPadding - bottomPadding

                    // 1. Draw horizontal grid lines (0, 30, 60, 90, 120...)
                    val gridSteps = 4
                    for (i in 0..gridSteps) {
                        val y = topPadding + chartHeight * (i.toFloat() / gridSteps)
                        drawLine(
                            color = gridColor,
                            start = Offset(leftPadding, y),
                            end = Offset(w - rightPadding, y),
                            strokeWidth = 1f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                        )
                    }

                    // Helper to draw any normalized float series
                    fun drawSeriesLine(data: List<Float>, minVal: Float, maxVal: Float, lineColor: Color, strokeDp: Float = 1.8f) {
                        if (data.isEmpty()) return
                        val range = max(0.01f, maxVal - minVal)
                        val path = Path()
                        val stepX = if (data.size > 1) chartWidth / (data.size - 1) else chartWidth
                        data.forEachIndexed { i, v ->
                            val x = leftPadding + i * stepX
                            val norm = ((v - minVal) / range).coerceIn(0f, 1f)
                            val y = topPadding + chartHeight * (1f - norm)
                            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(
                            path = path,
                            color = lineColor,
                            style = Stroke(width = strokeDp.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }

                    // 2. Draw FPS Path
                    if (showFps) {
                        val fpsPath = Path()
                        val stepX = if (samples.size > 1) chartWidth / (samples.size - 1) else chartWidth

                        samples.forEachIndexed { i, fpsVal ->
                            val x = leftPadding + i * stepX
                            val normalizedFps = (fpsVal.toFloat() / maxFpsVal).coerceIn(0f, 1f)
                            val y = topPadding + chartHeight * (1f - normalizedFps)
                            if (i == 0) {
                                fpsPath.moveTo(x, y)
                            } else {
                                fpsPath.lineTo(x, y)
                            }
                        }

                        drawPath(
                            path = fpsPath,
                            color = fpsLineColor,
                            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }

                    // 3. Draw Temperature Paths (Battery, CPU, GPU) on shared temperature axis
                    if (hasBatTemp) drawSeriesLine(tempSamples, minTemp, maxTemp, batColor)
                    if (hasCpuTemp) drawSeriesLine(cpuSamples, minTemp, maxTemp, cpuColor)
                    if (hasGpuTemp) drawSeriesLine(gpuSamples, minTemp, maxTemp, gpuColor)

                    // 4. Draw Power (W) and CPU/GPU Load (%) Paths
                    if (hasPower) drawSeriesLine(powerSamples, 0f, maxPower, powerColor)
                    if (hasCpuLoad) drawSeriesLine(cpuLoadSamples, 0f, 100f, cpuLoadColor)
                    if (hasGpuLoad) drawSeriesLine(gpuLoadSamples, 0f, 100f, gpuLoadColor)

                    // 5. Touch Indicator vertical line
                    touchX?.let { tx ->
                        val clampedX = tx.coerceIn(leftPadding, w - rightPadding)
                        drawLine(
                            color = indicatorColor,
                            start = Offset(clampedX, topPadding),
                            end = Offset(clampedX, topPadding + chartHeight),
                            strokeWidth = 1.5.dp.toPx()
                        )
                    }
                }

                // Left Y-Axis labels (FPS: 120, 90, 60, 30, 0)
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("$maxFpsVal", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${maxFpsVal * 3 / 4}", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${maxFpsVal / 2}", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${maxFpsVal / 4}", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("0", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                // Right Y-Axis labels (Temperature in °C when present)
                if (hasAnyTemp) {
                    val tempStep = (maxTemp - minTemp) / 4f
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .align(Alignment.TopEnd)
                            .padding(bottom = 24.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.End
                    ) {
                        Text("${maxTemp.toInt()}°", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${(minTemp + tempStep * 3).toInt()}°", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${(minTemp + tempStep * 2).toInt()}°", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${(minTemp + tempStep).toInt()}°", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${minTemp.toInt()}°", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                // Fixed Touch Scrubber Tooltip (maps pixel X accurately across chartWidth)
                touchX?.let { tx ->
                    if (samples.isNotEmpty() && chartBoxWidthPx > 0f) {
                        val effectiveWidth = (chartBoxWidthPx - leftPaddingPx - rightPaddingPx).coerceAtLeast(1f)
                        val fraction = ((tx - leftPaddingPx) / effectiveWidth).coerceIn(0f, 1f)
                        val sampleIdx = (fraction * samples.lastIndex).roundToInt().coerceIn(0, samples.lastIndex)
                        val fpsAtTouch = samples[sampleIdx]

                        fun <T> sampleAt(list: List<T>): T? {
                            if (list.isEmpty()) return null
                            val idx = (fraction * list.lastIndex).roundToInt().coerceIn(0, list.lastIndex)
                            return list[idx]
                        }

                        val batAtTouch = if (hasBatTemp) sampleAt(tempSamples) else null
                        val cpuAtTouch = if (hasCpuTemp) sampleAt(cpuSamples) else null
                        val gpuAtTouch = if (hasGpuTemp) sampleAt(gpuSamples) else null
                        val powerAtTouch = if (hasPower) sampleAt(powerSamples) else null
                        val cpuLoadAtTouch = if (hasCpuLoad) sampleAt(cpuLoadSamples) else null
                        val gpuLoadAtTouch = if (hasGpuLoad) sampleAt(gpuLoadSamples) else null
                        val elapsedSec = (fraction * stats.durationSeconds).roundToInt().toLong()

                        Surface(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 4.dp, start = 8.dp, end = 8.dp),
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(8.dp),
                            shadowElevation = 3.dp,
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        ) {
                            FlowRow(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(formatDuration(elapsedSec), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                if (showFps) {
                                    Text("$fpsAtTouch FPS", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                }
                                if (batAtTouch != null && batAtTouch > 0f) {
                                    Text(String.format(Locale.US, "BAT %.1f°C", batAtTouch), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = batColor)
                                }
                                if (cpuAtTouch != null && cpuAtTouch > 0f) {
                                    Text(String.format(Locale.US, "CPU %.1f°C", cpuAtTouch), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = cpuColor)
                                }
                                if (gpuAtTouch != null && gpuAtTouch > 0f) {
                                    Text(String.format(Locale.US, "GPU %.1f°C", gpuAtTouch), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = gpuColor)
                                }
                                if (powerAtTouch != null && powerAtTouch > 0f) {
                                    Text(String.format(Locale.US, "%.1fW", powerAtTouch), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = powerColor)
                                }
                                if (cpuLoadAtTouch != null && cpuLoadAtTouch >= 0f) {
                                    Text(String.format(Locale.US, "CPU %.0f%%", cpuLoadAtTouch), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = cpuLoadColor)
                                }
                                if (gpuLoadAtTouch != null && gpuLoadAtTouch >= 0f) {
                                    Text(String.format(Locale.US, "GPU %.0f%%", gpuLoadAtTouch), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = gpuLoadColor)
                                }
                            }
                        }
                    }
                }
            }

            // X-Axis Time Labels
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 28.dp, end = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val dur = stats.durationSeconds
                Text("0", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(formatDuration(dur / 4), style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(formatDuration(dur / 2), style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(formatDuration(dur * 3 / 4), style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(formatDuration(dur), style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Spacer(Modifier.height(6.dp))

            // Legend
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (showFps) {
                    LegendPill(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f), label = "FPS")
                }
                if (hasBatTemp) {
                    LegendPill(color = batColor, label = "BAT(°C)")
                }
                if (hasCpuTemp) {
                    LegendPill(color = cpuColor, label = "CPU(°C)")
                }
                if (hasGpuTemp) {
                    LegendPill(color = gpuColor, label = "GPU(°C)")
                }
                if (hasPower) {
                    LegendPill(color = powerColor, label = "Power(W)")
                }
                if (hasCpuLoad) {
                    LegendPill(color = cpuLoadColor, label = "CPU(%)")
                }
                if (hasGpuLoad) {
                    LegendPill(color = gpuLoadColor, label = "GPU(%)")
                }
            }

            if (showChartSettings) {
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Spacer(Modifier.height(6.dp))

                // Collapsible Chart Settings row (matching Overlay Settings style)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { chartSettingsExpanded = !chartSettingsExpanded }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Tune,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.chart_settings),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.weight(1f))
                    Icon(
                        if (chartSettingsExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (chartSettingsExpanded) {
                    Spacer(Modifier.height(8.dp))
                    ChartSettingsPanel(
                        settings = chartSettings,
                        onChange = onChartSettingsChange
                    )
                }
            }
        }
    }
}

@Composable
private fun AnalyticsReportFooterWatermark() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 2.dp, start = 4.dp, end = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Surface(
                modifier = Modifier.size(15.dp),
                shape = RoundedCornerShape(4.dp),
                color = Color(0xFF0F141C)
            ) {
                Image(
                    painter = painterResource(R.mipmap.ic_launcher_foreground),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = "${stringResource(R.string.app_name)} • ${Build.MODEL}",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                textAlign = TextAlign.Center
            )
        }
        Text(
            text = stringResource(R.string.report_watermark_source),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun FrameTimeChartCard(stats: AnalyticsData) {
    val samples = stats.fpsSamples
    val frameTimes = remember(samples) {
        samples.map { if (it > 0) 1000f / it else 0f }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = stringResource(R.string.analytics_frametime_chart),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(Modifier.height(8.dp))

            val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
            val barColor = Color(0xFF64B5F6) // Sky Blue matching Scene reference
            val targetLine60Fps = Color(0xFF4CAF50).copy(alpha = 0.6f)
            val maxFrameTime = 50f // 50ms cap (20 FPS)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(145.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val leftPadding = 32f
                    val rightPadding = 12f
                    val topPadding = 12f
                    val bottomPadding = 20f

                    val chartWidth = w - leftPadding - rightPadding
                    val chartHeight = h - topPadding - bottomPadding

                    // 1. Draw horizontal grid lines (0, 8, 16.6, 25, 33.3, 41, 50 ms)
                    val msMarkers = listOf(8f, 16.67f, 25f, 33.33f, 41f, 50f)
                    msMarkers.forEach { ms ->
                        val norm = (ms / maxFrameTime).coerceIn(0f, 1f)
                        val y = topPadding + chartHeight * (1f - norm)
                        drawLine(
                            color = if (ms == 16.67f) targetLine60Fps else gridColor,
                            start = Offset(leftPadding, y),
                            end = Offset(w - rightPadding, y),
                            strokeWidth = if (ms == 16.67f) 1.5f else 1f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                        )
                    }

                    // 2. Draw Frame Time Bars / Histogram
                    if (frameTimes.isNotEmpty()) {
                        val barWidth = max(1f, chartWidth / frameTimes.size)
                        frameTimes.forEachIndexed { i, msVal ->
                            val x = leftPadding + i * barWidth
                            val clampedMs = msVal.coerceIn(0f, maxFrameTime)
                            val barHeight = chartHeight * (clampedMs / maxFrameTime)
                            val y = topPadding + chartHeight - barHeight

                            drawRect(
                                color = barColor,
                                topLeft = Offset(x, y),
                                size = Size(max(1f, barWidth - 0.5f), barHeight)
                            )
                        }
                    }
                }

                // Y-Axis ms Labels
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(bottom = 20.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("50", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("41", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("33", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("25", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("16", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = Color(0xFF4CAF50))
                    Text("8", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // X-Axis Time Labels
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 28.dp, end = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val dur = stats.durationSeconds
                Text("0", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(formatDuration(dur / 4), style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(formatDuration(dur / 2), style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(formatDuration(dur * 3 / 4), style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(formatDuration(dur), style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionRowCard(
    session: FpsSessionRecord,
    index: Int,
    formattedDate: String,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onLongSelect: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onSelect,
                onLongClick = onLongSelect
            ),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surface
        ),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "$index",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = formattedDate,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${formatDuration(session.durationSeconds)} • Avg ${session.avgFps} FPS (Peak: ${session.maxFps} | Low: ${session.minFps})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            IconButton(onClick = onShare, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.Share, contentDescription = "Share", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
            }

            IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun LegendPill(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// Helpers for calculations and formatting
private fun formatDuration(durationSeconds: Long): String {
    val min = durationSeconds / 60
    val sec = durationSeconds % 60
    return if (min > 0) "${min}m ${sec}s" else "${sec}s"
}

private fun calculateVariance(samples: List<Int>): Float {
    if (samples.isEmpty()) return 0f
    val mean = samples.average()
    val sumSquared = samples.sumOf { (it - mean) * (it - mean) }
    return String.format(Locale.US, "%.1f", kotlin.math.sqrt(sumSquared / samples.size)).toFloatOrNull() ?: 0f
}

private fun calculateSmoothness(samples: List<Int>, high: Int): Float {
    if (samples.isEmpty()) return 100f
    val threshold = if (high >= 90) 60 else 45
    val smoothCount = samples.count { it >= threshold }
    return String.format(Locale.US, "%.1f", smoothCount.toFloat() / samples.size * 100f).toFloatOrNull() ?: 100f
}

private fun calculateLow5(samples: List<Int>, minFps: Int): Float {
    if (samples.isEmpty()) return minFps.toFloat()
    val sorted = samples.sorted()
    val idx = (sorted.size * 0.05).toInt().coerceIn(0, sorted.lastIndex)
    return sorted[idx].toFloat()
}

private fun synthesizeSamples(durationSec: Long, avg: Int, min: Int, max: Int): List<Int> {
    val count = durationSec.toInt().coerceIn(1, 3600)
    return List(count) { avg }
}

private fun generateCsvContent(
    game: GroupedGameRecord,
    selectedSession: FpsSessionRecord?,
    stats: AnalyticsData
): String {
    val sb = StringBuilder()
    sb.appendLine("# FPS Meter - Performance Recording Data")
    sb.appendLine("# Application: ${game.appName} (${game.packageName})")
    sb.appendLine("# Exported Date: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
    sb.appendLine("# Session Mode: ${if (selectedSession != null) "Single Session (${stats.label})" else "All Sessions Combined"}")
    sb.appendLine("# Duration: ${formatDuration(stats.durationSeconds)}")
    sb.appendLine("# Max FPS: ${stats.maxFps}, Min FPS: ${stats.minFps}, Avg FPS: ${stats.avgFps}")
    sb.appendLine("# Variance: ${stats.variance}, Smoothness (>=45FPS): ${stats.smoothness}%, 5% Low FPS: ${stats.low5Fps}")
    if (stats.maxTemp > 0f) sb.appendLine("# Max Battery Temperature: ${stats.maxTemp} C")
    if (stats.maxCpuTemp > 0f) sb.appendLine("# Max CPU Temperature: ${stats.maxCpuTemp} C")
    if (stats.maxGpuTemp > 0f) sb.appendLine("# Max GPU Temperature: ${stats.maxGpuTemp} C")
    if (stats.avgPower > 0f) sb.appendLine("# Avg Power: ${stats.avgPower} W")
    sb.appendLine("#")
    sb.appendLine("Elapsed_Seconds,FPS,FrameTime_ms,Battery_Temp_C,CPU_Temp_C,GPU_Temp_C,Power_W,CPU_Load_Pct,GPU_Load_Pct")

    val samples = stats.fpsSamples
    val temps = stats.tempSamples
    val cpuTemps = stats.cpuTempSamples
    val gpuTemps = stats.gpuTempSamples
    val powers = stats.powerSamples
    val cpuLoads = stats.cpuLoadSamples
    val gpuLoads = stats.gpuLoadSamples

    samples.forEachIndexed { sec, fps ->
        val frameTimeMs = if (fps > 0) String.format(Locale.US, "%.2f", 1000f / fps) else "0.00"
        val batTemp = if (sec < temps.size && temps[sec] > 0f) String.format(Locale.US, "%.1f", temps[sec]) else ""
        val cpuTemp = if (sec < cpuTemps.size && cpuTemps[sec] > 0f) String.format(Locale.US, "%.1f", cpuTemps[sec]) else ""
        val gpuTemp = if (sec < gpuTemps.size && gpuTemps[sec] > 0f) String.format(Locale.US, "%.1f", gpuTemps[sec]) else ""
        val powerW = if (sec < powers.size && powers[sec] > 0f) String.format(Locale.US, "%.2f", powers[sec]) else ""
        val cpuLoadPct = if (sec < cpuLoads.size && cpuLoads[sec] >= 0f) String.format(Locale.US, "%.1f", cpuLoads[sec]) else ""
        val gpuLoadPct = if (sec < gpuLoads.size && gpuLoads[sec] >= 0f) String.format(Locale.US, "%.1f", gpuLoads[sec]) else ""
        sb.appendLine("$sec,$fps,$frameTimeMs,$batTemp,$cpuTemp,$gpuTemp,$powerW,$cpuLoadPct,$gpuLoadPct")
    }

    return sb.toString()
}
