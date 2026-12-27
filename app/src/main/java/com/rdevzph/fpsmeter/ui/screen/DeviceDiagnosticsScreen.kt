/*
 * FPS Meter Android
 * Copyright (c) 2026 Romel Brosas (https://github.com/rdevz-ph/FPS-Meter-Android)
 * SPDX-License-Identifier: MIT
 */

package com.rdevzph.fpsmeter.ui.screen

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.rdevzph.fpsmeter.overlay.BatteryMonitor
import android.view.Display
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rdevzph.fpsmeter.R
import com.rdevzph.fpsmeter.accessibility.FpsAccessibilityService
import com.rdevzph.fpsmeter.overlay.CpuGpuLoadMonitor
import com.rdevzph.fpsmeter.overlay.FpsOverlayService
import com.rdevzph.fpsmeter.overlay.SocThermalMonitor
import com.rdevzph.fpsmeter.util.ShellHelper
import com.rdevzph.fpsmeter.viewmodel.OverlaySettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import kotlin.math.roundToInt

data class DiagnosticItem(
    val label: String,
    val value: String
)

data class DeviceDiagnosticData(
    val appVersion: String = "",
    val deviceModel: String = "",
    val manufacturer: String = "",
    val brand: String = "",
    val deviceCode: String = "",
    val product: String = "",
    val board: String = "",
    val hardware: String = "",
    val fingerprint: String = "",
    val androidVersion: String = "",
    val sdkInt: Int = 0,
    val securityPatch: String = "",
    val buildDisplay: String = "",
    val supportedAbis: String = "",
    val resolution: String = "",
    val refreshRate: String = "",
    val supportedModes: String = "",
    val densityDpi: Int = 0,
    val cpuCores: Int = 0,
    val cpuArch: String = "",
    val glEsVersion: String = "",
    val vulkanSupport: String = "",
    val batteryLevel: String = "",
    val batteryTemp: String = "",
    val batteryWattage: String = "",
    val batteryVoltage: String = "",
    val batteryCurrentRaw: String = "",
    val batteryStatus: String = "",
    val batteryHealth: String = "",
    val powerSaveMode: Boolean = false,
    val systemThermalStatus: String = "",
    val thermalHeadroom: String = "",
    val overlayPermission: Boolean = false,
    val accessibilityRunning: Boolean = false,
    val overlayServiceRunning: Boolean = false,
    val operatingMode: String = "",
    val rootGranted: Boolean = false,
    val rootAvailable: Boolean = false,
    val rootManager: String = "None",
    val suBinaryPath: String = "",
    val suVersion: String = "",
    val privilegedProvider: String = "None",
    val shizukuRunning: Boolean = false,
    val shizukuPermission: Boolean = false,
    val shizukuVersion: Int = 0,
    val socModelShizuku: String = "",
    val socPlatformShizuku: String = "",
    val surfaceFlingerGles: String = "",
    val surfaceFlingerRefreshRate: String = "",
    val shizukuCpuTemp: String = "",
    val shizukuGpuTemp: String = "",
    val shizukuNpuTemp: String = "",
    val shizukuSocTemp: String = "",
    val shizukuCpuLoad: String = "",
    val shizukuGpuLoad: String = "",
    val rawCpuStat: String = "",
    val rawGedGpuLoad: String = "",
    val rawGpuWork: List<String> = emptyList(),
    val rawHalThermals: List<String> = emptyList()
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceDiagnosticsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var diagnosticData by remember { mutableStateOf(DeviceDiagnosticData()) }
    var isLoading by remember { mutableStateOf(true) }
    var showLogsScreen by remember { mutableStateOf(false) }

    if (showLogsScreen) {
        SystemLogsScreen(onBack = { showLogsScreen = false })
        return
    }

    fun loadDiagnostics() {
        coroutineScope.launch {
            isLoading = true
            diagnosticData = fetchDiagnostics(context)
            isLoading = false
        }
    }

    fun getShellRunner(): (String) -> String {
        return if (diagnosticData.privilegedProvider == "Root") {
            { cmd -> ShellHelper.runShellCommand(cmd, useRoot = true).trim() }
        } else {
            ::runShizukuShell
        }
    }

    val saveDumpLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        if (uri != null) {
            coroutineScope.launch(Dispatchers.IO) {
                try {
                    val dump = generateThermalZoneDump(diagnosticData, getShellRunner())
                    context.contentResolver.openOutputStream(uri)?.use { os ->
                        os.write(dump.toByteArray(Charsets.UTF_8))
                    }
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, context.getString(R.string.diag_dump_saved_toast), Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, context.getString(R.string.diag_dump_failed_toast, e.message ?: ""), Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    fun triggerSaveDump() {
        val cleanModel = diagnosticData.deviceModel.replace("[^a-zA-Z0-9_-]".toRegex(), "_")
        saveDumpLauncher.launch("thermal_zones_${cleanModel}.txt")
    }

    fun triggerShareDump() {
        coroutineScope.launch(Dispatchers.IO) {
            val dump = generateThermalZoneDump(diagnosticData, getShellRunner())
            withContext(Dispatchers.Main) {
                shareThermalDumpFile(context, diagnosticData, dump)
            }
        }
    }

    fun copyDumpToClipboard() {
        coroutineScope.launch(Dispatchers.IO) {
            val dump = generateThermalZoneDump(diagnosticData, getShellRunner())
            withContext(Dispatchers.Main) {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("Thermal Zones Dump", dump))
                Toast.makeText(context, context.getString(R.string.diag_dump_copied_toast), Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(Unit) {
        loadDiagnostics()
    }

    BackHandler(onBack = onBack)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            stringResource(R.string.device_diagnostics),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "${diagnosticData.manufacturer} ${diagnosticData.deviceModel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back)
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            val report = formatMarkdownReport(diagnosticData)
                            shareViaIntent(context, diagnosticData, report)
                        },
                        enabled = !isLoading
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = stringResource(R.string.diag_share)
                        )
                    }
                    IconButton(
                        onClick = { loadDiagnostics() },
                        enabled = !isLoading
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.diag_refresh)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // Action buttons row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        val report = formatMarkdownReport(diagnosticData)
                        shareToGitHub(context, diagnosticData, report)
                    },
                    modifier = Modifier
                        .weight(1.3f)
                        .height(40.dp),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(R.string.diag_share_github),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = {
                        val report = formatMarkdownReport(diagnosticData)
                        copyToClipboard(context, report)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(R.string.diag_copy_all),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    onClick = { showLogsScreen = true },
                    modifier = Modifier.size(40.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Description,
                            contentDescription = stringResource(R.string.diag_check_logs),
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(36.dp))
                }
            } else {
                // Section 1: Device & OS
                DiagnosticsCard(
                    title = stringResource(R.string.diag_section_device),
                    icon = Icons.Default.PhoneAndroid,
                    items = listOf(
                        DiagnosticItem("App Version", diagnosticData.appVersion),
                        DiagnosticItem("Device", "${diagnosticData.manufacturer} ${diagnosticData.deviceModel}"),
                        DiagnosticItem("Brand / Product", "${diagnosticData.brand} / ${diagnosticData.product}"),
                        DiagnosticItem("Device Code / Board", "${diagnosticData.deviceCode} / ${diagnosticData.board}"),
                        DiagnosticItem("Hardware", diagnosticData.hardware),
                        DiagnosticItem("Android Version", "Android ${diagnosticData.androidVersion} (API ${diagnosticData.sdkInt})"),
                        DiagnosticItem("Security Patch", diagnosticData.securityPatch),
                        DiagnosticItem("Build Display", diagnosticData.buildDisplay),
                        DiagnosticItem("Supported ABIs", diagnosticData.supportedAbis)
                    )
                )

                Spacer(Modifier.height(16.dp))

                // Section 2: Display & Refresh Rate
                DiagnosticsCard(
                    title = stringResource(R.string.diag_section_display),
                    icon = Icons.Default.Speed,
                    items = listOf(
                        DiagnosticItem("Screen Resolution", diagnosticData.resolution),
                        DiagnosticItem("Current Refresh Rate", diagnosticData.refreshRate),
                        DiagnosticItem("Display Density", "${diagnosticData.densityDpi} DPI"),
                        DiagnosticItem("Supported Modes", diagnosticData.supportedModes.ifEmpty { "Default mode only" })
                    )
                )

                Spacer(Modifier.height(16.dp))

                // Section 3: Processor & GPU
                val socItems = mutableListOf(
                    DiagnosticItem("CPU Cores", "${diagnosticData.cpuCores} cores (${diagnosticData.cpuArch})"),
                    DiagnosticItem("OpenGL ES Version", diagnosticData.glEsVersion),
                    DiagnosticItem("Vulkan Hardware Support", diagnosticData.vulkanSupport)
                )
                val providerTag = if (diagnosticData.privilegedProvider != "None") " (${diagnosticData.privilegedProvider})" else ""
                if (diagnosticData.socModelShizuku.isNotEmpty()) {
                    socItems.add(DiagnosticItem("SoC Model$providerTag", diagnosticData.socModelShizuku))
                }
                if (diagnosticData.socPlatformShizuku.isNotEmpty()) {
                    socItems.add(DiagnosticItem("Platform$providerTag", diagnosticData.socPlatformShizuku))
                }
                if (diagnosticData.surfaceFlingerGles.isNotEmpty()) {
                    socItems.add(DiagnosticItem("GPU Driver (SurfaceFlinger)", diagnosticData.surfaceFlingerGles))
                }
                if (diagnosticData.shizukuCpuLoad.isNotEmpty()) {
                    socItems.add(DiagnosticItem("CPU Load$providerTag", diagnosticData.shizukuCpuLoad))
                }
                if (diagnosticData.shizukuGpuLoad.isNotEmpty()) {
                    socItems.add(DiagnosticItem("GPU Load$providerTag", diagnosticData.shizukuGpuLoad))
                }
                DiagnosticsCard(
                    title = stringResource(R.string.diag_section_soc),
                    icon = Icons.Default.Memory,
                    items = socItems
                )

                Spacer(Modifier.height(16.dp))

                // Section 4: Thermals & Battery
                val thermalItems = mutableListOf(
                    DiagnosticItem("Battery Temperature", diagnosticData.batteryTemp),
                    DiagnosticItem("Battery Level", diagnosticData.batteryLevel),
                    DiagnosticItem("Battery Wattage", diagnosticData.batteryWattage),
                    DiagnosticItem("Battery Voltage", diagnosticData.batteryVoltage),
                    DiagnosticItem("Battery Current (Raw)", diagnosticData.batteryCurrentRaw),
                    DiagnosticItem("Battery Status", diagnosticData.batteryStatus),
                    DiagnosticItem("Battery Health", diagnosticData.batteryHealth),
                    DiagnosticItem("System Thermal Status", diagnosticData.systemThermalStatus),
                    DiagnosticItem("Thermal Headroom", diagnosticData.thermalHeadroom),
                    DiagnosticItem("Power Save Mode", if (diagnosticData.powerSaveMode) "Active" else "Inactive")
                )
                if (diagnosticData.shizukuCpuTemp.isNotEmpty()) {
                    thermalItems.add(DiagnosticItem("CPU Sensor$providerTag", diagnosticData.shizukuCpuTemp))
                }
                if (diagnosticData.shizukuGpuTemp.isNotEmpty()) {
                    thermalItems.add(DiagnosticItem("GPU Sensor$providerTag", diagnosticData.shizukuGpuTemp))
                }
                if (diagnosticData.shizukuNpuTemp.isNotEmpty()) {
                    thermalItems.add(DiagnosticItem("NPU Sensor$providerTag", diagnosticData.shizukuNpuTemp))
                }
                if (diagnosticData.shizukuSocTemp.isNotEmpty()) {
                    thermalItems.add(DiagnosticItem("SoC Unified$providerTag", diagnosticData.shizukuSocTemp))
                }
                DiagnosticsCard(
                    title = stringResource(R.string.diag_section_thermals),
                    icon = Icons.Default.DeviceThermostat,
                    items = thermalItems
                )

                Spacer(Modifier.height(16.dp))

                // Section 5: Privileged Access (Root / Shizuku)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (diagnosticData.privilegedProvider == "Root") Icons.Default.Security else Icons.Default.AdminPanelSettings,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                stringResource(R.string.diag_section_privileged),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Spacer(Modifier.height(12.dp))

                        DiagnosticRow("Operating Mode", diagnosticData.operatingMode)
                        DiagnosticRow("Root Access", if (diagnosticData.rootGranted) "Granted" else if (diagnosticData.rootAvailable) "Available (Not Granted)" else "Not Available")
                        if (diagnosticData.rootAvailable || diagnosticData.rootGranted) {
                            DiagnosticRow("Root Manager", diagnosticData.rootManager)
                            DiagnosticRow("SU Location", diagnosticData.suBinaryPath)
                            if (diagnosticData.suVersion != "N/A") {
                                DiagnosticRow("SU Version", diagnosticData.suVersion)
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                        Spacer(Modifier.height(8.dp))

                        DiagnosticRow("Shizuku Service", if (diagnosticData.shizukuRunning) "Running" else "Not Running")
                        DiagnosticRow("Shizuku Permission", if (diagnosticData.shizukuPermission) "Granted" else "Denied")
                        if (diagnosticData.shizukuRunning) {
                            DiagnosticRow("Shizuku API Version", "v${diagnosticData.shizukuVersion}")
                        }

                        val isPrivilegedConnected = diagnosticData.rootGranted || (diagnosticData.shizukuRunning && diagnosticData.shizukuPermission)
                        if (!isPrivilegedConnected) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(R.string.diag_privileged_not_connected),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            if (diagnosticData.rawCpuStat.isNotEmpty() || diagnosticData.rawGedGpuLoad.isNotEmpty() || diagnosticData.rawGpuWork.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    "Raw Load Readings (${diagnosticData.privilegedProvider}):",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.height(6.dp))
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f))
                                        .padding(8.dp)
                                ) {
                                    if (diagnosticData.rawCpuStat.isNotEmpty()) {
                                        Text(
                                            "CPU Stat: ${diagnosticData.rawCpuStat}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    if (diagnosticData.rawGedGpuLoad.isNotEmpty()) {
                                        if (diagnosticData.rawCpuStat.isNotEmpty()) {
                                            Spacer(Modifier.height(4.dp))
                                        }
                                        Text(
                                            "Sysfs GPU Load: ${diagnosticData.rawGedGpuLoad}%",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    if (diagnosticData.rawGpuWork.isNotEmpty()) {
                                        if (diagnosticData.rawCpuStat.isNotEmpty() || diagnosticData.rawGedGpuLoad.isNotEmpty()) {
                                            Spacer(Modifier.height(4.dp))
                                        }
                                        Text(
                                            "GPU Work:",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        diagnosticData.rawGpuWork.forEach { line ->
                                            Text(
                                                line,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = FontFamily.Monospace,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }
                            }

                            if (diagnosticData.rawHalThermals.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    "Raw Thermal HAL Readings (${diagnosticData.privilegedProvider}):",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.height(6.dp))
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f))
                                        .padding(8.dp)
                                ) {
                                    diagnosticData.rawHalThermals.forEach { reading ->
                                        Text(
                                            reading,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(12.dp))
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            Spacer(Modifier.height(12.dp))
                            Text(
                                stringResource(R.string.diag_thermal_dump_title),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                stringResource(R.string.diag_thermal_dump_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Button(
                                    onClick = { triggerSaveDump() },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.SaveAlt,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        stringResource(R.string.diag_save_dump_txt),
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                OutlinedButton(
                                    onClick = { triggerShareDump() },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Share,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        stringResource(R.string.diag_share_dump_txt),
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                IconButton(
                                    onClick = { copyDumpToClipboard() },
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surface)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = stringResource(R.string.diag_copy_dump),
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                // Section 6: Permissions & Services
                DiagnosticsCard(
                    title = stringResource(R.string.diag_section_permissions),
                    icon = Icons.Default.CheckCircle,
                    items = listOf(
                        DiagnosticItem("Overlay Window Permission", if (diagnosticData.overlayPermission) "Granted" else "Denied"),
                        DiagnosticItem("Accessibility Service Running", if (diagnosticData.accessibilityRunning) "Active (Game Auto-Detect Enabled)" else "Inactive"),
                        DiagnosticItem("FPS Meter Overlay Service", if (diagnosticData.overlayServiceRunning) "Running" else "Stopped")
                    )
                )

                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun DiagnosticsCard(
    title: String,
    icon: ImageVector,
    items: List<DiagnosticItem>
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(Modifier.height(12.dp))

            items.forEachIndexed { index, item ->
                if (index > 0) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }
                DiagnosticRow(item.label, item.value)
            }
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1.3f)
        )
    }
}

private suspend fun fetchDiagnostics(context: Context): DeviceDiagnosticData = withContext(Dispatchers.IO) {
    val pm = context.packageManager
    val appVersion = try {
        val pInfo = pm.getPackageInfo(context.packageName, 0)
        val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pInfo.longVersionCode else @Suppress("DEPRECATION") pInfo.versionCode
        "${pInfo.versionName} ($vCode)"
    } catch (_: Exception) {
        "Unknown"
    }
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager

    // Display info
    val displayMetrics = context.resources.displayMetrics
    val resolution = "${displayMetrics.widthPixels} x ${displayMetrics.heightPixels}"
    val densityDpi = displayMetrics.densityDpi

    val defaultDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        try { context.display } catch (_: Exception) { wm?.defaultDisplay }
    } else {
        wm?.defaultDisplay
    }

    val refreshRateStr = defaultDisplay?.let {
        "${(it.refreshRate * 10f).roundToInt() / 10f} Hz"
    } ?: "Unknown"

    val supportedModesStr = defaultDisplay?.supportedModes?.map {
        "${(it.refreshRate).roundToInt()}Hz (${it.physicalWidth}x${it.physicalHeight})"
    }?.distinct()?.joinToString(", ") ?: ""

    // Battery info
    val ifilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
    val batteryStatusIntent = context.registerReceiver(null, ifilter)
    val rawTemp = batteryStatusIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
    val batteryTemp = if (rawTemp > 0) "${rawTemp / 10f}°C" else "Unknown"

    val level = batteryStatusIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = batteryStatusIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    val batteryLevel = if (level >= 0 && scale > 0) "${(level * 100) / scale}%" else "Unknown"

    val voltMv = batteryStatusIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1) ?: -1
    val batteryVoltage = if (voltMv > 0) "$voltMv mV" else "Unknown"

    val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
    val rawCurrentNow = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: Int.MIN_VALUE
    val rawCurrentAvg = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE) ?: Int.MIN_VALUE
    val currentNowStr = if (rawCurrentNow != Int.MIN_VALUE) "$rawCurrentNow" else "N/A"
    val currentAvgStr = if (rawCurrentAvg != Int.MIN_VALUE) "$rawCurrentAvg" else "N/A"
    val batteryCurrentRaw = "Now: $currentNowStr, Avg: $currentAvgStr"

    val batteryMonitor = BatteryMonitor(context).apply { start() }
    val batteryWattage = batteryMonitor.getPowerText(singleLine = false) ?: "0 W (0 mA)"
    batteryMonitor.stop()

    val status = batteryStatusIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val batteryStatus = when (status) {
        BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
        BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
        BatteryManager.BATTERY_STATUS_FULL -> "Full"
        BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not Charging"
        else -> "Unknown"
    }

    val health = batteryStatusIntent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) ?: -1
    val batteryHealth = when (health) {
        BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
        BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
        BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
        BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over Voltage"
        BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Failure"
        BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
        else -> "Unknown"
    }

    // Power and thermal
    val isPowerSave = powerManager?.isPowerSaveMode ?: false
    val thermalStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        when (powerManager?.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> "Normal (None)"
            PowerManager.THERMAL_STATUS_LIGHT -> "Light Throttling"
            PowerManager.THERMAL_STATUS_MODERATE -> "Moderate Throttling"
            PowerManager.THERMAL_STATUS_SEVERE -> "Severe Throttling"
            PowerManager.THERMAL_STATUS_CRITICAL -> "Critical Throttling"
            PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergency"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "Shutdown"
            else -> "Unknown"
        }
    } else {
        "N/A (< Android 10)"
    }

    val thermalHeadroom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        try {
            val headroom = powerManager?.getThermalHeadroom(30)
            if (headroom != null && !headroom.isNaN()) String.format("%.2f", headroom) else "N/A"
        } catch (_: Exception) {
            "N/A"
        }
    } else {
        "N/A (< Android 11)"
    }

    // Graphics info
    val glEsVersion = am?.deviceConfigurationInfo?.glEsVersion ?: "Unknown"
    val hasVulkan = pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION)
    val vulkanSupport = if (hasVulkan) {
        val levelFeature = pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL)
        "Supported (Hardware level: ${if (levelFeature) "High" else "Base"})"
    } else {
        "Not Supported"
    }

    // Permissions
    val overlayPermission = Settings.canDrawOverlays(context)
    val accessibilityRunning = FpsAccessibilityService.isServiceRunning
    val overlayServiceRunning = FpsOverlayService.isRunning

    val settings = OverlaySettings.load(context)

    // Root diagnostics
    val rootInfo = ShellHelper.detectRootDiagnostics()

    // Shizuku diagnostics
    val isShizukuRunning = try { Shizuku.pingBinder() } catch (_: Exception) { false }
    val isShizukuPermission = try {
        isShizukuRunning && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Exception) { false }
    val shizukuVersion = try { if (isShizukuRunning) Shizuku.getVersion() else 0 } catch (_: Exception) { 0 }

    val isUsingRoot = settings.useRoot && rootInfo.isGranted
    val isUsingShizuku = !isUsingRoot && isShizukuPermission

    val operatingMode = when {
        isUsingRoot -> "Root Mode (Active)"
        isUsingShizuku -> "Shizuku Mode (Active)"
        rootInfo.isGranted -> "Unprivileged (Root granted, disabled in settings)"
        rootInfo.isAvailable -> "Unprivileged (Root binary detected, not granted)"
        isShizukuRunning -> "Unprivileged (Shizuku running, permission denied)"
        else -> "Unprivileged (Standard)"
    }

    val privilegedProvider = if (isUsingRoot) "Root" else if (isUsingShizuku) "Shizuku" else "None"
    val isPrivilegedActive = isUsingRoot || isUsingShizuku

    fun runPrivilegedShell(command: String): String {
        return if (isUsingRoot) {
            ShellHelper.runShellCommand(command, useRoot = true).trim()
        } else if (isUsingShizuku) {
            runShizukuShell(command)
        } else {
            ""
        }
    }

    var socModelShizuku = ""
    var socPlatformShizuku = ""
    var surfaceFlingerGles = ""
    var surfaceFlingerRefreshRate = ""
    var shizukuCpuTemp = ""
    var shizukuGpuTemp = ""
    var shizukuNpuTemp = ""
    var shizukuSocTemp = ""
    var shizukuCpuLoad = ""
    var shizukuGpuLoad = ""
    var rawCpuStat = ""
    var rawGedGpuLoad = ""
    val rawGpuWork = mutableListOf<String>()
    val rawHalThermals = mutableListOf<String>()

    if (isPrivilegedActive) {
        socModelShizuku = runPrivilegedShell("getprop ro.soc.model").trim()
        socPlatformShizuku = runPrivilegedShell("getprop ro.board.platform").trim()

        // CPU / GPU raw load readings: Check sysfs (MediaTek GED or Qualcomm KGSL) first, fallback to dumpsys gpu
        rawCpuStat = runPrivilegedShell("grep -E '^cpu ' /proc/stat")
        val sysfsOutput = runPrivilegedShell("cat /sys/module/ged/parameters/gpu_loading /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage /sys/class/kgsl/kgsl-3d0/devfreq/gpu_load /sys/class/kgsl/kgsl-3d0/gpubusy 2>/dev/null")
        val parsedSysfs = CpuGpuLoadMonitor.parseSysfsGpuLoading(sysfsOutput)
        if (parsedSysfs != null) {
            rawGedGpuLoad = if (parsedSysfs % 1.0f == 0.0f) "${parsedSysfs.toInt()}" else "$parsedSysfs"
        } else {
            val gpuSection = runPrivilegedShell("dumpsys gpu")
            var inGpuWork = false
            for (line in gpuSection.lines()) {
                val trimmed = line.trim()
                if (trimmed.contains("GPU work information", ignoreCase = true) || trimmed.startsWith("gpu_id uid") || trimmed.startsWith("gpu_id\tuid")) {
                    inGpuWork = true
                }
                if (inGpuWork && trimmed.isNotEmpty()) {
                    rawGpuWork.add(trimmed)
                    if (rawGpuWork.size >= 8) break
                }
            }
            if (rawGpuWork.isEmpty() && gpuSection.contains("GPU work information is not available.", ignoreCase = true)) {
                rawGpuWork.add("GPU work information is not available.")
            }
        }

        val sfOutput = runPrivilegedShell("dumpsys SurfaceFlinger")
        if (sfOutput.isNotEmpty()) {
            val glesLine = sfOutput.lines().firstOrNull { it.contains("GLES:") }?.trim() ?: ""
            surfaceFlingerGles = glesLine.removePrefix("GLES:").trim()
            val refreshLine = sfOutput.lines().firstOrNull { it.contains("peak-refresh-rate") || it.contains("vsyncRate") }?.trim() ?: ""
            surfaceFlingerRefreshRate = refreshLine
        }

        val thermalOutput = runPrivilegedShell("dumpsys thermalservice")
        if (thermalOutput.isNotEmpty()) {
            thermalOutput.lines().forEach { line ->
                if (line.contains("Temperature{mValue=")) {
                    rawHalThermals.add(line.trim())
                }
            }
        }

        val monitor = SocThermalMonitor({}, {})
        var snapshot = if (thermalOutput.isNotEmpty()) {
            monitor.parseThermalServiceSnapshot(thermalOutput)
        } else {
            null
        }

        if (snapshot == null || snapshot.gpu == null || snapshot.cpu == null || snapshot.npu == null) {
            val sysfsOutput = runPrivilegedShell(
                "for f in /sys/class/thermal/thermal_zone*; do echo \"$(cat \$f/type 2>/dev/null):$(cat \$f/temp 2>/dev/null)\"; done"
            )
            if (sysfsOutput.isNotEmpty()) {
                val sysfsSnapshot = monitor.parseSysfsThermalSnapshot(sysfsOutput)
                snapshot = monitor.combineSnapshots(snapshot, sysfsSnapshot)
            }
        }

        if (snapshot != null) {
            snapshot.cpu?.let { shizukuCpuTemp = "${it}°C" }
            snapshot.gpu?.let { shizukuGpuTemp = "${it}°C" }
            shizukuNpuTemp = snapshot.npu?.let { "${it}°C" } ?: "Not detected"
            snapshot.soc?.let { shizukuSocTemp = "${it}°C" }
        } else {
            shizukuNpuTemp = "Not detected"
        }
    }

    DeviceDiagnosticData(
        deviceModel = Build.MODEL,
        manufacturer = Build.MANUFACTURER,
        brand = Build.BRAND,
        deviceCode = Build.DEVICE,
        product = Build.PRODUCT,
        board = Build.BOARD,
        hardware = Build.HARDWARE,
        fingerprint = Build.FINGERPRINT,
        androidVersion = Build.VERSION.RELEASE,
        sdkInt = Build.VERSION.SDK_INT,
        securityPatch = Build.VERSION.SECURITY_PATCH,
        buildDisplay = Build.DISPLAY,
        supportedAbis = Build.SUPPORTED_ABIS.joinToString(", "),
        resolution = resolution,
        refreshRate = refreshRateStr,
        supportedModes = supportedModesStr,
        densityDpi = densityDpi,
        appVersion = appVersion,
        cpuCores = Runtime.getRuntime().availableProcessors(),
        cpuArch = System.getProperty("os.arch") ?: "Unknown",
        glEsVersion = glEsVersion,
        vulkanSupport = vulkanSupport,
        batteryLevel = batteryLevel,
        batteryTemp = batteryTemp,
        batteryWattage = batteryWattage,
        batteryVoltage = batteryVoltage,
        batteryCurrentRaw = batteryCurrentRaw,
        batteryStatus = batteryStatus,
        batteryHealth = batteryHealth,
        powerSaveMode = isPowerSave,
        systemThermalStatus = thermalStatus,
        thermalHeadroom = thermalHeadroom,
        overlayPermission = overlayPermission,
        accessibilityRunning = accessibilityRunning,
        overlayServiceRunning = overlayServiceRunning,
        operatingMode = operatingMode,
        rootGranted = rootInfo.isGranted,
        rootAvailable = rootInfo.isAvailable,
        rootManager = rootInfo.rootManager,
        suBinaryPath = rootInfo.suPath,
        suVersion = rootInfo.suVersion,
        privilegedProvider = privilegedProvider,
        shizukuRunning = isShizukuRunning,
        shizukuPermission = isShizukuPermission,
        shizukuVersion = shizukuVersion,
        socModelShizuku = socModelShizuku,
        socPlatformShizuku = socPlatformShizuku,
        surfaceFlingerGles = surfaceFlingerGles,
        surfaceFlingerRefreshRate = surfaceFlingerRefreshRate,
        shizukuCpuTemp = shizukuCpuTemp,
        shizukuGpuTemp = shizukuGpuTemp,
        shizukuNpuTemp = shizukuNpuTemp,
        shizukuSocTemp = shizukuSocTemp,
        shizukuCpuLoad = shizukuCpuLoad,
        shizukuGpuLoad = shizukuGpuLoad,
        rawCpuStat = rawCpuStat,
        rawGedGpuLoad = rawGedGpuLoad,
        rawGpuWork = rawGpuWork,
        rawHalThermals = rawHalThermals.take(15)
    )
}

@Suppress("DEPRECATION")
private fun runShizukuShell(command: String): String {
    var process: Process? = null
    return try {
        process = Shizuku.newProcess(arrayOf("sh", "-c", command), null, null)
        val sb = StringBuilder()
        BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                sb.append(line).append("\n")
            }
        }
        process.waitFor()
        sb.toString().trim()
    } catch (_: Exception) {
        ""
    } finally {
        try { process?.destroy() } catch (_: Exception) {}
    }
}

private fun formatMarkdownReport(d: DeviceDiagnosticData): String {
    val sb = StringBuilder()
    sb.appendLine("## FPS Meter - Device Diagnostic Report")
    sb.appendLine()
    sb.appendLine("### Device & OS")
    sb.appendLine("- **App Version:** ${d.appVersion}")
    sb.appendLine("- **Manufacturer / Model:** ${d.manufacturer} ${d.deviceModel}")
    sb.appendLine("- **Brand / Product:** ${d.brand} / ${d.product}")
    sb.appendLine("- **Device / Board:** ${d.deviceCode} / ${d.board}")
    sb.appendLine("- **Hardware:** ${d.hardware}")
    sb.appendLine("- **Android Version:** ${d.androidVersion} (API ${d.sdkInt})")
    sb.appendLine("- **Security Patch:** ${d.securityPatch}")
    sb.appendLine("- **Build Display:** ${d.buildDisplay}")
    sb.appendLine("- **Fingerprint:** `${d.fingerprint}`")
    sb.appendLine("- **Supported ABIs:** ${d.supportedAbis}")
    sb.appendLine()
    sb.appendLine("### Display & Screen")
    sb.appendLine("- **Resolution:** ${d.resolution} (${d.densityDpi} DPI)")
    sb.appendLine("- **Active Refresh Rate:** ${d.refreshRate}")
    sb.appendLine("- **Supported Modes:** ${d.supportedModes}")
    sb.appendLine()
    sb.appendLine("### CPU & Graphics")
    sb.appendLine("- **CPU Cores & Arch:** ${d.cpuCores} cores (${d.cpuArch})")
    sb.appendLine("- **OpenGL ES Version:** ${d.glEsVersion}")
    sb.appendLine("- **Vulkan Hardware:** ${d.vulkanSupport}")
    val providerTag = if (d.privilegedProvider != "None") " (${d.privilegedProvider})" else ""
    if (d.socModelShizuku.isNotEmpty()) {
        sb.appendLine("- **SoC Model$providerTag:** ${d.socModelShizuku}")
    }
    if (d.socPlatformShizuku.isNotEmpty()) {
        sb.appendLine("- **Platform$providerTag:** ${d.socPlatformShizuku}")
    }
    if (d.surfaceFlingerGles.isNotEmpty()) {
        sb.appendLine("- **GPU Driver (SurfaceFlinger):** ${d.surfaceFlingerGles}")
    }
    if (d.shizukuCpuLoad.isNotEmpty()) {
        sb.appendLine("- **CPU Load$providerTag:** ${d.shizukuCpuLoad}")
    }
    if (d.shizukuGpuLoad.isNotEmpty()) {
        sb.appendLine("- **GPU Load$providerTag:** ${d.shizukuGpuLoad}")
    }
    sb.appendLine()
    sb.appendLine("### Thermals & Battery")
    sb.appendLine("- **Battery Temp:** ${d.batteryTemp}")
    sb.appendLine("- **Battery Level:** ${d.batteryLevel} (${d.batteryStatus}, ${d.batteryHealth})")
    sb.appendLine("- **Battery Wattage:** ${d.batteryWattage}")
    sb.appendLine("- **Battery Voltage:** ${d.batteryVoltage}")
    sb.appendLine("- **Battery Current (Raw):** ${d.batteryCurrentRaw}")
    sb.appendLine("- **System Thermal Status:** ${d.systemThermalStatus}")
    sb.appendLine("- **Thermal Headroom:** ${d.thermalHeadroom}")
    sb.appendLine("- **Power Save Mode:** ${if (d.powerSaveMode) "Active" else "Inactive"}")
    if (d.shizukuCpuTemp.isNotEmpty()) sb.appendLine("- **CPU Temp$providerTag:** ${d.shizukuCpuTemp}")
    if (d.shizukuGpuTemp.isNotEmpty()) sb.appendLine("- **GPU Temp$providerTag:** ${d.shizukuGpuTemp}")
    if (d.shizukuNpuTemp.isNotEmpty()) sb.appendLine("- **NPU Temp$providerTag:** ${d.shizukuNpuTemp}")
    if (d.shizukuSocTemp.isNotEmpty()) sb.appendLine("- **SoC Temp$providerTag:** ${d.shizukuSocTemp}")
    sb.appendLine()
    sb.appendLine("### Privileged Access & Operating Mode")
    sb.appendLine("- **Operating Mode:** ${d.operatingMode}")
    sb.appendLine("- **Active Privileged Provider:** ${d.privilegedProvider}")
    sb.appendLine("- **Root Access:** ${if (d.rootGranted) "Granted" else if (d.rootAvailable) "Available (Not Granted)" else "Not Available"}")
    if (d.rootAvailable || d.rootGranted) {
        sb.appendLine("- **Root Manager:** ${d.rootManager}")
        sb.appendLine("- **SU Location:** ${d.suBinaryPath}")
        sb.appendLine("- **SU Version:** ${d.suVersion}")
    }
    sb.appendLine("- **Shizuku Service:** ${if (d.shizukuRunning) "Running (Permission: ${if (d.shizukuPermission) "Granted" else "Denied"})" else "Not Running"}")
    if (d.shizukuRunning) {
        sb.appendLine("- **Shizuku API Version:** v${d.shizukuVersion}")
    }
    sb.appendLine()
    sb.appendLine("### Permissions & Services")
    sb.appendLine("- **Overlay Permission:** ${if (d.overlayPermission) "Granted" else "Denied"}")
    sb.appendLine("- **Accessibility Service:** ${if (d.accessibilityRunning) "Active" else "Inactive"}")
    sb.appendLine("- **Overlay Service Running:** ${if (d.overlayServiceRunning) "Running" else "Stopped"}")
    if (d.rawCpuStat.isNotEmpty() || d.rawGedGpuLoad.isNotEmpty() || d.rawGpuWork.isNotEmpty()) {
        sb.appendLine()
        sb.appendLine("### Raw Load Readings$providerTag")
        sb.appendLine("```text")
        if (d.rawCpuStat.isNotEmpty()) {
            sb.appendLine("CPU Stat: ${d.rawCpuStat}")
        }
        if (d.rawGedGpuLoad.isNotEmpty()) {
            sb.appendLine("Sysfs GPU Load: ${d.rawGedGpuLoad}%")
        }
        if (d.rawGpuWork.isNotEmpty()) {
            sb.appendLine("GPU Work:")
            d.rawGpuWork.forEach { sb.appendLine(it) }
        }
        sb.appendLine("```")
    }
    if (d.rawHalThermals.isNotEmpty()) {
        sb.appendLine()
        sb.appendLine("### Raw Thermal HAL Dump$providerTag")
        sb.appendLine("```text")
        d.rawHalThermals.forEach { sb.appendLine(it) }
        sb.appendLine("```")
    }
    return sb.toString().trim()
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText("Device Diagnostics", text))
    Toast.makeText(context, context.getString(R.string.diag_copied_toast), Toast.LENGTH_SHORT).show()
}

private fun shareToGitHub(context: Context, d: DeviceDiagnosticData, report: String) {
    copyToClipboard(context, report)

    val issueTitle = "[Device Diagnostics] ${d.manufacturer} ${d.deviceModel} (Android ${d.androidVersion})"
    val shortBody = "### Problem / Diagnostic Context\n\n<!-- Full diagnostics copied to clipboard. Paste here if needed -->\n\n```markdown\n${report.take(2000)}\n```"
    val encodedTitle = Uri.encode(issueTitle)
    val encodedBody = Uri.encode(shortBody)
    val url = "https://github.com/rdevz-ph/FPS-Meter-Android/issues/new?title=$encodedTitle&body=$encodedBody"

    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        Toast.makeText(context, context.getString(R.string.unable_to_open_browser), Toast.LENGTH_SHORT).show()
    }
}

private fun shareViaIntent(context: Context, d: DeviceDiagnosticData, report: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "[Device Diagnostics] ${d.manufacturer} ${d.deviceModel}")
        putExtra(Intent.EXTRA_TEXT, report)
    }
    context.startActivity(Intent.createChooser(intent, context.getString(R.string.diag_share)))
}

internal fun generateThermalZoneDump(
    d: DeviceDiagnosticData,
    shellRunner: (String) -> String = ::runShizukuShell
): String {
    val sb = StringBuilder()
    sb.appendLine("# Device: ${d.manufacturer} ${d.deviceModel} (${d.deviceCode})")
    sb.appendLine("# Android: ${d.androidVersion} (API ${d.sdkInt})")
    if (d.socModelShizuku.isNotEmpty()) {
        sb.appendLine("# SoC Model: ${d.socModelShizuku}")
    }
    if (d.socPlatformShizuku.isNotEmpty()) {
        sb.appendLine("# Platform: ${d.socPlatformShizuku}")
    }
    val shellId = shellRunner("id 2>&1").lines().firstOrNull()?.trim() ?: ""
    if (shellId.isNotEmpty()) {
        sb.appendLine("# Shell Identity: $shellId")
    }
    sb.appendLine("# Generated by FPS Meter Device Diagnostics")
    sb.appendLine()
    sb.appendLine("$ dumpsys thermalservice")
    val halOutput = shellRunner("dumpsys thermalservice 2>&1")
    sb.appendLine(halOutput.ifEmpty { "(No output or permission denied)" })
    sb.appendLine()
    sb.appendLine("$ cat /sys/class/thermal/thermal_zone*/temp")
    val tempsOutput = shellRunner("cat /sys/class/thermal/thermal_zone*/temp 2>&1")
    sb.appendLine(tempsOutput.ifEmpty { "(No output or permission denied)" })
    sb.appendLine()
    sb.appendLine("$ grep '^cpu ' /proc/stat")
    val cpuStatDump = shellRunner("grep -E '^cpu ' /proc/stat 2>&1")
    sb.appendLine(cpuStatDump.ifEmpty { "(No output or permission denied)" })
    sb.appendLine()
    sb.appendLine("$ dumpsys gpu (GPU work information)")
    val gpuDump = shellRunner("dumpsys gpu 2>&1 | grep -A 8 'GPU work information'")
    sb.appendLine(gpuDump.ifEmpty { "(No output or permission denied)" })
    sb.appendLine()
    sb.appendLine("$ for d in /sys/class/thermal/thermal_zone*; do")
    sb.appendLine("  echo \"\$(cat \$d/type): \$(cat \$d/temp)\"")
    sb.appendLine("done")
    val zonesOutput = shellRunner(
        "for d in /sys/class/thermal/thermal_zone*; do echo \"$(cat \$d/type 2>&1): $(cat \$d/temp 2>&1)\"; done"
    )
    sb.appendLine(zonesOutput.ifEmpty { "(No output or permission denied)" })
    return sb.toString().trim()
}

private fun shareThermalDumpFile(context: Context, d: DeviceDiagnosticData, dumpContent: String) {
    try {
        val dir = File(context.cacheDir, "shared_diagnostics").apply { mkdirs() }
        val cleanModel = d.deviceModel.replace("[^a-zA-Z0-9_-]".toRegex(), "_")
        val dumpFile = File(dir, "thermal_zones_${cleanModel}.txt")
        dumpFile.writeText(dumpContent, Charsets.UTF_8)

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            dumpFile
        )

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "[Thermal Zones Dump] ${d.manufacturer} ${d.deviceModel}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, context.getString(R.string.diag_share_dump_txt)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    } catch (e: Exception) {
        Toast.makeText(context, context.getString(R.string.diag_dump_failed_toast, e.message ?: ""), Toast.LENGTH_SHORT).show()
    }
}
