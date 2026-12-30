/*
 * FPS Meter Android
 * Copyright (c) 2026 Romel Brosas (https://github.com/rdevz-ph/FPS-Meter-Android)
 * SPDX-License-Identifier: MIT
 */

package com.rdevzph.fpsmeter.ui.screen

import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.rdevzph.fpsmeter.R

import android.content.Context
import android.content.Intent
import android.graphics.Color as AColor
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rdevzph.fpsmeter.model.FpsProvider
import com.rdevzph.fpsmeter.model.OverlayStyle
import com.rdevzph.fpsmeter.model.RamUnit
import com.rdevzph.fpsmeter.model.SurfaceFlingerMethod
import com.rdevzph.fpsmeter.overlay.FpsOverlayService
import com.rdevzph.fpsmeter.util.UpdateChannel
import com.rdevzph.fpsmeter.util.UpdateCheckState
import com.rdevzph.fpsmeter.util.UpdateChecker
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import com.rdevzph.fpsmeter.ui.theme.ApplyDialogGlassBlur
import com.rdevzph.fpsmeter.ui.theme.LocalGlassUi
import com.rdevzph.fpsmeter.ui.theme.LocalIsDarkTheme
import com.rdevzph.fpsmeter.ui.theme.glassBorder
import com.rdevzph.fpsmeter.ui.theme.glassCardBorder
import com.rdevzph.fpsmeter.ui.theme.glassCardContainerColor
import com.rdevzph.fpsmeter.ui.theme.glassDialogContainerColor
import com.rdevzph.fpsmeter.util.DeviceHardwareHelper
import com.rdevzph.fpsmeter.viewmodel.FpsViewModel
import com.rdevzph.fpsmeter.viewmodel.OverlaySettings

enum class MainNavTab(val titleRes: Int, val icon: ImageVector) {
    METER(R.string.tab_meter, Icons.Default.Speed),
    GAMES(R.string.tab_games, Icons.Default.SportsEsports),
    HISTORY(R.string.tab_history, Icons.Default.QueryStats)
}

private fun openExternalUrl(context: Context, url: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        Toast.makeText(context, context.getString(R.string.unable_to_open_browser), Toast.LENGTH_SHORT).show()
    }
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class
)
@Composable
fun MainScreen(
    viewModel: FpsViewModel,
    showSplash: Boolean,
    currentLanguage: String,
    onLanguageChange: (String) -> Unit,
    onStartOverlay: () -> Unit,
    onStopOverlay: () -> Unit
) {
    val context = LocalContext.current
    val (versionName, buildNumber) = remember(context) {
        try {
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            val vName = packageInfo.versionName ?: "Unknown"
            val vCode = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                packageInfo.longVersionCode.toString()
            } else {
                @Suppress("DEPRECATION")
                packageInfo.versionCode.toString()
            }
            Pair(vName, vCode)
        } catch (_: Exception) {
            Pair("Unknown", "0")
        }
    }

    val shizukuAvailable by viewModel.shizukuAvailable.collectAsState()
    val shizukuGranted by viewModel.shizukuPermissionGranted.collectAsState()
    val isRootAvailable by viewModel.isRootAvailable.collectAsState()
    val isRootGranted by viewModel.isRootGranted.collectAsState()
    val overlayGranted by viewModel.overlayPermissionGranted.collectAsState()
    val batteryOptimizationIgnored by viewModel.batteryOptimizationIgnored.collectAsState()
    val notificationGranted by viewModel.notificationPermissionGranted.collectAsState()
    val overlayRunning by viewModel.isOverlayRunning.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val statusMsg by viewModel.statusMessage.collectAsState()

    val accessibilityEnabled by viewModel.accessibilityEnabled.collectAsState()
    val accessibilityMalfunctioning by viewModel.accessibilityMalfunctioning.collectAsState()
    val installedApps by viewModel.installedApps.collectAsState()
    val isLoadingApps by viewModel.isLoadingApps.collectAsState()

    var dismissedMalfunctionDialog by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(accessibilityMalfunctioning) {
        if (!accessibilityMalfunctioning) {
            dismissedMalfunctionDialog = false
        }
    }

    val sessions by viewModel.sessions.collectAsState()
    var currentTab by rememberSaveable { mutableStateOf(MainNavTab.METER) }
    var selectedAnalyticsGamePackage by rememberSaveable { mutableStateOf<String?>(null) }
    val isViewingAnalytics = currentTab == MainNavTab.HISTORY && selectedAnalyticsGamePackage != null

    // Check overlay, battery, notification & accessibility permissions on composition
    LaunchedEffect(Unit) {
        viewModel.checkOverlayPermission(context)
        viewModel.checkBatteryOptimization(context)
        viewModel.checkNotificationPermission(context)
        viewModel.checkAccessibilityService(context)
    }

    // Lazy load installed apps on Games tab and keep settings synced when returning to Meter tab
    LaunchedEffect(currentTab) {
        if (currentTab == MainNavTab.GAMES && installedApps.isEmpty()) {
            viewModel.loadInstalledApps()
        } else if (currentTab == MainNavTab.METER) {
            viewModel.refreshStatus()
        }
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                viewModel.refreshStatus()
                viewModel.checkOverlayPermission(context)
                viewModel.checkBatteryOptimization(context)
                viewModel.checkNotificationPermission(context)
                viewModel.checkAccessibilityService(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Show status snackbar
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(statusMsg) {
        if (statusMsg.isNotEmpty()) {
            snackbarHostState.showSnackbar(statusMsg)
            viewModel.clearStatus()
        }
    }

    val themeSettings by viewModel.themeSettings.collectAsState()
    var showAboutDialog by remember { mutableStateOf(false) }
    var showCheckUpdatesDialog by remember { mutableStateOf(false) }
    var isSettingsOpen by rememberSaveable { mutableStateOf(false) }
    var showDonationDialog by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    val prefs = remember(context) {
        context.getSharedPreferences("fps_meter_app_prefs", Context.MODE_PRIVATE)
    }
    val requiresNotificationPermission = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU
    val corePermissionsTotal = if (requiresNotificationPermission) 3 else 2
    val corePermissionsGrantedCount = (if (overlayGranted) 1 else 0) +
        (if (batteryOptimizationIgnored) 1 else 0) +
        (if (requiresNotificationPermission && notificationGranted) 1 else 0)
    val allCorePermissionsGranted = corePermissionsGrantedCount >= corePermissionsTotal

    var isSetupWizardOpen by rememberSaveable {
        val wizardCompleted = prefs.getBoolean("setup_wizard_completed", false)
        val hasOverlay = Settings.canDrawOverlays(context)
        val pm = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        val hasBattery = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
        val hasNotif = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        mutableStateOf(!wizardCompleted && (!hasOverlay || !hasBattery || !hasNotif))
    }
    var isFirstLaunchWizard by rememberSaveable { mutableStateOf(isSetupWizardOpen) }
    val closeSetupWizard: () -> Unit = {
        isSetupWizardOpen = false
        isFirstLaunchWizard = false
        prefs.edit().putBoolean("setup_wizard_completed", true).apply()
    }
    val changelogKey = remember(versionName, buildNumber) {
        "changelog_seen_v${versionName}_b$buildNumber"
    }
    var showChangelogSheet by rememberSaveable {
        val isCurrentVersionSeen = prefs.getBoolean(changelogKey, false)
        if (!isCurrentVersionSeen) {
            val editor = prefs.edit()
            prefs.all.keys
                .filter { it.startsWith("changelog_seen_") || it.startsWith("last_seen_changelog_") }
                .forEach { oldKey -> editor.remove(oldKey) }
            editor.apply()
            mutableStateOf(true)
        } else {
            mutableStateOf(false)
        }
    }

    val dismissChangelog: () -> Unit = {
        showChangelogSheet = false
        prefs.edit().putBoolean(changelogKey, true).apply()
    }

    val isDebugBuild = remember(context) {
        (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }
    var showDebugWarningDialog by rememberSaveable { mutableStateOf(isDebugBuild) }

    val isUpdaterAvailable = remember(context) { UpdateChecker.isUpdaterAvailable(context) }
    val updateCheckState by viewModel.updateCheckState.collectAsState()
    val hasUpdateAvailable = isUpdaterAvailable && updateCheckState is UpdateCheckState.UpdateAvailable

    LaunchedEffect(isUpdaterAvailable) {
        if (isUpdaterAvailable && settings.autoCheckUpdates && updateCheckState is UpdateCheckState.Idle) {
            viewModel.checkForUpdates(versionName, settings.updateChannel)
        }
    }

    val toggleOverlay: () -> Unit = {
        if (overlayRunning) {
            onStopOverlay()
            viewModel.setOverlayRunning(false)
        } else if (overlayGranted) {
            val intent = Intent(context, FpsOverlayService::class.java).apply {
                putExtra(FpsOverlayService.EXTRA_COLOR, settings.color)
                putExtra(FpsOverlayService.EXTRA_SIZE, settings.textSizeSp)
                putExtra(FpsOverlayService.EXTRA_ALPHA, settings.alpha)
                putExtra(FpsOverlayService.EXTRA_BACKGROUND_ALPHA, settings.backgroundAlpha)
                putExtra(FpsOverlayService.EXTRA_POSITION_X, settings.posX)
                putExtra(FpsOverlayService.EXTRA_POSITION_Y, settings.posY)
                putExtra(FpsOverlayService.EXTRA_SHOW_FPS, settings.showFps)
                putExtra(FpsOverlayService.EXTRA_SHOW_MS, settings.showMs)
                putExtra(FpsOverlayService.EXTRA_SHOW_TEMP, settings.showTemp)
                putExtra(FpsOverlayService.EXTRA_SHOW_SOC_TEMP, settings.showSocTemp)
                putExtra(FpsOverlayService.EXTRA_SHOW_CPU_TEMP, settings.showCpuTemp)
                putExtra(FpsOverlayService.EXTRA_SHOW_GPU_TEMP, settings.showGpuTemp)
                putExtra(FpsOverlayService.EXTRA_SHOW_NPU_TEMP, settings.showNpuTemp)
                putExtra(FpsOverlayService.EXTRA_SHOW_CPU_LOAD, settings.showCpuLoad)
                putExtra(FpsOverlayService.EXTRA_SHOW_GPU_LOAD, settings.showGpuLoad)
                putExtra(FpsOverlayService.EXTRA_SHOW_CPU_FREQ, settings.showCpuFreq)
                putExtra(FpsOverlayService.EXTRA_GRAVITY, settings.gravity)
                putExtra(FpsOverlayService.EXTRA_FLOATING_TOGGLE, settings.floatingToggleEnabled)
                putExtra(FpsOverlayService.EXTRA_AUTO_HIDE_FLOATING_BUBBLE, settings.autoHideFloatingBubble)
                putExtra(FpsOverlayService.EXTRA_FLOATING_BUBBLE_ALPHA, settings.floatingBubbleAlpha)
                putExtra(FpsOverlayService.EXTRA_FPS_PROVIDER, settings.fpsProvider.name)
                putExtra(FpsOverlayService.EXTRA_SURFACE_FLINGER_METHOD, settings.surfaceFlingerMethod.name)
                putExtra(FpsOverlayService.EXTRA_SHOW_API, settings.showGraphicsApi)
                putExtra(FpsOverlayService.EXTRA_SHOW_BATTERY_LEVEL, settings.showBatteryLevel)
                putExtra(FpsOverlayService.EXTRA_SHOW_BATTERY_POWER, settings.showBatteryPower)
                putExtra(FpsOverlayService.EXTRA_SHOW_BATTERY_CURRENT, settings.showBatteryCurrent)
                putExtra(FpsOverlayService.EXTRA_SHOW_RAM, settings.showRam)
                putExtra(FpsOverlayService.EXTRA_SHOW_AVAILABLE_RAM, settings.showAvailableRam)
                putExtra(FpsOverlayService.EXTRA_SHOW_USED_RAM, settings.showUsedRam)
                putExtra(FpsOverlayService.EXTRA_SHOW_SWAP, settings.showSwap)
                putExtra(FpsOverlayService.EXTRA_RAM_UNIT, settings.ramUnit.name)
                putExtra(FpsOverlayService.EXTRA_SINGLE_LINE_OVERLAY, settings.singleLineOverlay)
                putExtra(FpsOverlayService.EXTRA_OVERLAY_STYLE, settings.overlayStyle.name)
                putExtra(FpsOverlayService.EXTRA_SHOW_SOC_NAME, settings.showSocName)
                putExtra(FpsOverlayService.EXTRA_SHOW_CHART_LOAD_RINGS, settings.showChartLoadRings)
                putExtra(FpsOverlayService.EXTRA_SHOW_FPS_LABEL, settings.showFpsLabel)
                putExtra(FpsOverlayService.EXTRA_SHOW_MS_LABEL, settings.showMsLabel)
                putExtra(FpsOverlayService.EXTRA_SHOW_CPU_LABEL, settings.showCpuLabel)
                putExtra(FpsOverlayService.EXTRA_SHOW_GPU_LABEL, settings.showGpuLabel)
                putExtra(FpsOverlayService.EXTRA_SHOW_NPU_LABEL, settings.showNpuLabel)
                putExtra(FpsOverlayService.EXTRA_SHOW_SOC_LABEL, settings.showSocLabel)
                putExtra(FpsOverlayService.EXTRA_SHOW_BAT_LABEL, settings.showBatLabel)
                putExtra(FpsOverlayService.EXTRA_SHOW_RAM_LABEL, settings.showRamLabel)
                putExtra(FpsOverlayService.EXTRA_SHOW_SWAP_LABEL, settings.showSwapLabel)
                putExtra(FpsOverlayService.EXTRA_USE_ROOT, settings.useRoot)
            }
            context.startForegroundService(intent)
            viewModel.setOverlayRunning(true)
        } else {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (isSetupWizardOpen) {
            SetupWizardScreen(
                overlayGranted = overlayGranted,
                batteryOptimizationIgnored = batteryOptimizationIgnored,
                notificationGranted = notificationGranted,
                accessibilityEnabled = accessibilityEnabled,
                shizukuAvailable = shizukuAvailable,
                shizukuGranted = shizukuGranted,
                isRootAvailable = isRootAvailable,
                isRootActive = settings.useRoot && isRootGranted,
                showBackButton = !isFirstLaunchWizard,
                onGrantOverlayViaShizuku = { viewModel.grantOverlayViaShizuku(context) },
                onEnableAccessibilityViaShizuku = { viewModel.enableAccessibilityViaShizuku(context) },
                onRequestShizukuPermission = { viewModel.requestShizukuPermission() },
                onEnableRootMode = { viewModel.toggleUseRoot(true) },
                onRefreshPermissions = {
                    viewModel.refreshStatus()
                    viewModel.checkOverlayPermission(context)
                    viewModel.checkBatteryOptimization(context)
                    viewModel.checkNotificationPermission(context)
                    viewModel.checkAccessibilityService(context)
                },
                onDone = closeSetupWizard
            )
        } else if (isSettingsOpen) {
            SettingsScreen(
                themeSettings = themeSettings,
                currentLanguage = currentLanguage,
                startOnBoot = settings.startOnBoot,
                useRoot = settings.useRoot,
                isRootAvailable = isRootAvailable,
                snackbarHostState = snackbarHostState,
                onThemeChange = { viewModel.updateThemeSettings(it) },
                onLanguageChange = onLanguageChange,
                onStartOnBootChange = { enabled ->
                    viewModel.updateSettings(settings.copy(startOnBoot = enabled))
                },
                onToggleUseRoot = { enabled ->
                    viewModel.toggleUseRoot(enabled)
                },
                onOpenQuickSetup = {
                    isSettingsOpen = false
                    isFirstLaunchWizard = false
                    isSetupWizardOpen = true
                },
                onOpenDonation = { showDonationDialog = true },
                onBack = { isSettingsOpen = false }
            )
        } else {
            val isGlassUi = LocalGlassUi.current
            val isDark = LocalIsDarkTheme.current
            val baseBg = MaterialTheme.colorScheme.background
            val primaryTint = MaterialTheme.colorScheme.primary
            val secondaryTint = MaterialTheme.colorScheme.secondary
            val hazeState = rememberHazeState()
            val glassHazeStyle = remember(isDark, baseBg) {
                HazeStyle(
                    backgroundColor = baseBg,
                    tint = HazeTint(
                        if (isDark) Color(0xFF161C26).copy(alpha = 0.52f)
                        else Color.White.copy(alpha = 0.48f)
                    ),
                    blurRadius = 24.dp,
                    noiseFactor = 0.03f
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(baseBg)
                    .then(
                        if (isGlassUi) {
                            Modifier.background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        primaryTint.copy(alpha = if (isDark) 0.11f else 0.12f),
                                        if (isDark) Color.Transparent else primaryTint.copy(alpha = 0.04f),
                                        secondaryTint.copy(alpha = if (isDark) 0.08f else 0.10f)
                                    )
                                )
                            )
                        } else {
                            Modifier
                        }
                    )
            ) {
            Scaffold(
                containerColor = if (isGlassUi) Color.Transparent else MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    if (!isViewingAnalytics) {
                        TopAppBar(
                            title = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = currentTab.icon,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(28.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            stringResource(R.string.app_name),
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            when (currentTab) {
                                                MainNavTab.METER -> stringResource(R.string.subtitle_meter)
                                                MainNavTab.GAMES -> stringResource(R.string.subtitle_games)
                                                MainNavTab.HISTORY -> stringResource(R.string.subtitle_history)
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            },
                            actions = {
                                Box {
                                    IconButton(onClick = { showOverflowMenu = true }) {
                                        Box {
                                            Icon(
                                                imageVector = Icons.Default.MoreVert,
                                                contentDescription = stringResource(R.string.common_more_options)
                                            )
                                            if (hasUpdateAvailable) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(8.dp)
                                                        .align(Alignment.TopEnd)
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.primary)
                                                )
                                            }
                                        }
                                    }
                                    DropdownMenu(
                                        expanded = showOverflowMenu,
                                        onDismissRequest = { showOverflowMenu = false },
                                        shape = RoundedCornerShape(16.dp),
                                        containerColor = if (isGlassUi) glassDialogContainerColor() else MenuDefaults.containerColor,
                                        border = glassBorder()
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.quick_setup_menu_item)) },
                                            leadingIcon = {
                                                Icon(Icons.Default.Checklist, contentDescription = null)
                                            },
                                            onClick = {
                                                showOverflowMenu = false
                                                isFirstLaunchWizard = false
                                                isSetupWizardOpen = true
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.changelog_title)) },
                                            leadingIcon = {
                                                Icon(Icons.Default.AutoAwesome, contentDescription = null)
                                            },
                                            onClick = {
                                                showOverflowMenu = false
                                                showChangelogSheet = true
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text(stringResource(R.string.check_for_updates))
                                                    if (hasUpdateAvailable) {
                                                        Spacer(Modifier.width(8.dp))
                                                        Box(
                                                            modifier = Modifier
                                                                .size(8.dp)
                                                                .clip(CircleShape)
                                                                .background(MaterialTheme.colorScheme.primary)
                                                        )
                                                    }
                                                }
                                            },
                                            leadingIcon = {
                                                Icon(Icons.Default.SystemUpdate, contentDescription = null)
                                            },
                                            onClick = {
                                                showOverflowMenu = false
                                                showCheckUpdatesDialog = true
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.common_about)) },
                                            leadingIcon = {
                                                Icon(Icons.Default.Info, contentDescription = null)
                                            },
                                            onClick = {
                                                showOverflowMenu = false
                                                showAboutDialog = true
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.common_settings)) },
                                            leadingIcon = {
                                                Icon(Icons.Default.Settings, contentDescription = null)
                                            },
                                            onClick = {
                                                showOverflowMenu = false
                                                isSettingsOpen = true
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.common_donate)) },
                                            leadingIcon = {
                                                Icon(Icons.Default.Favorite, contentDescription = null, tint = Color(0xFFE91E63))
                                            },
                                            onClick = {
                                                showOverflowMenu = false
                                                showDonationDialog = true
                                            }
                                        )
                                    }
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = if (isGlassUi) {
                                    MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.62f else 0.72f)
                                } else {
                                    MaterialTheme.colorScheme.surface
                                }
                            )
                        )
                    }
                }
            ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = padding.calculateTopPadding())
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (isGlassUi) Modifier.hazeSource(state = hazeState) else Modifier)
                ) {
                when (currentTab) {
                    MainNavTab.METER -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                // === Quick Setup Banner (shown only when a core permission is missing) ===
                if (!allCorePermissionsGranted) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                isFirstLaunchWizard = false
                                isSetupWizardOpen = true
                            }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Checklist,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.quick_setup_banner_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(
                                        R.string.quick_setup_banner_desc,
                                        corePermissionsGrantedCount,
                                        corePermissionsTotal
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // === Privileged Access Status (Root / Shizuku) ===
                val isOperatingWithRoot = settings.useRoot && isRootGranted
                if (isOperatingWithRoot) {
                    RootAccessCard()
                } else {
                    ShizukuCard(
                        available = shizukuAvailable,
                        granted = shizukuGranted,
                        onRequestPermission = { viewModel.requestShizukuPermission() },
                        onRefresh = { viewModel.checkShizukuStatus() }
                    )
                }

                val privilegedReady = isOperatingWithRoot || (shizukuAvailable && shizukuGranted)

                // === Overlay Permission ===
                OverlayPermissionCard(
                    granted = overlayGranted,
                    shizukuReady = privilegedReady,
                    onGrantViaShizuku = { viewModel.grantOverlayViaShizuku(context) },
                    onOpenSettings = {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                        )
                    }
                )

                // === FPS Overlay Controls ===
                OverlayControlCard(
                    running = overlayRunning,
                    permissionReady = overlayGranted,
                    shizukuReady = privilegedReady,
                    settings = settings,
                    onStart = {
                        val intent = Intent(context, FpsOverlayService::class.java).apply {
                            putExtra(FpsOverlayService.EXTRA_COLOR, settings.color)
                            putExtra(FpsOverlayService.EXTRA_SIZE, settings.textSizeSp)
                            putExtra(FpsOverlayService.EXTRA_ALPHA, settings.alpha)
                            putExtra(FpsOverlayService.EXTRA_BACKGROUND_ALPHA, settings.backgroundAlpha)
                            putExtra(FpsOverlayService.EXTRA_POSITION_X, settings.posX)
                            putExtra(FpsOverlayService.EXTRA_POSITION_Y, settings.posY)
                            putExtra(FpsOverlayService.EXTRA_SHOW_FPS, settings.showFps)
                            putExtra(FpsOverlayService.EXTRA_SHOW_MS, settings.showMs)
                            putExtra(FpsOverlayService.EXTRA_SHOW_TEMP, settings.showTemp)
                            putExtra(FpsOverlayService.EXTRA_SHOW_SOC_TEMP, settings.showSocTemp)
                            putExtra(FpsOverlayService.EXTRA_SHOW_CPU_TEMP, settings.showCpuTemp)
                            putExtra(FpsOverlayService.EXTRA_SHOW_GPU_TEMP, settings.showGpuTemp)
                            putExtra(FpsOverlayService.EXTRA_SHOW_NPU_TEMP, settings.showNpuTemp)
                            putExtra(FpsOverlayService.EXTRA_SHOW_CPU_LOAD, settings.showCpuLoad)
                            putExtra(FpsOverlayService.EXTRA_SHOW_GPU_LOAD, settings.showGpuLoad)
                            putExtra(FpsOverlayService.EXTRA_SHOW_CPU_FREQ, settings.showCpuFreq)
                            putExtra(FpsOverlayService.EXTRA_GRAVITY, settings.gravity)
                            putExtra(FpsOverlayService.EXTRA_FLOATING_TOGGLE, settings.floatingToggleEnabled)
                            putExtra(FpsOverlayService.EXTRA_AUTO_HIDE_FLOATING_BUBBLE, settings.autoHideFloatingBubble)
                            putExtra(FpsOverlayService.EXTRA_FLOATING_BUBBLE_ALPHA, settings.floatingBubbleAlpha)
                            putExtra(FpsOverlayService.EXTRA_FPS_PROVIDER, settings.fpsProvider.name)
                            putExtra(FpsOverlayService.EXTRA_SURFACE_FLINGER_METHOD, settings.surfaceFlingerMethod.name)
                            putExtra(FpsOverlayService.EXTRA_SHOW_API, settings.showGraphicsApi)
                            putExtra(FpsOverlayService.EXTRA_SHOW_BATTERY_LEVEL, settings.showBatteryLevel)
                            putExtra(FpsOverlayService.EXTRA_SHOW_BATTERY_POWER, settings.showBatteryPower)
                            putExtra(FpsOverlayService.EXTRA_SHOW_BATTERY_CURRENT, settings.showBatteryCurrent)
                            putExtra(FpsOverlayService.EXTRA_SHOW_RAM, settings.showRam)
                            putExtra(FpsOverlayService.EXTRA_SHOW_AVAILABLE_RAM, settings.showAvailableRam)
                            putExtra(FpsOverlayService.EXTRA_SHOW_USED_RAM, settings.showUsedRam)
                            putExtra(FpsOverlayService.EXTRA_SHOW_SWAP, settings.showSwap)
                            putExtra(FpsOverlayService.EXTRA_RAM_UNIT, settings.ramUnit.name)
                            putExtra(FpsOverlayService.EXTRA_SINGLE_LINE_OVERLAY, settings.singleLineOverlay)
                            putExtra(FpsOverlayService.EXTRA_OVERLAY_STYLE, settings.overlayStyle.name)
                            putExtra(FpsOverlayService.EXTRA_SHOW_SOC_NAME, settings.showSocName)
                putExtra(FpsOverlayService.EXTRA_SHOW_CHART_LOAD_RINGS, settings.showChartLoadRings)
                            putExtra(FpsOverlayService.EXTRA_SHOW_FPS_LABEL, settings.showFpsLabel)
                            putExtra(FpsOverlayService.EXTRA_SHOW_MS_LABEL, settings.showMsLabel)
                            putExtra(FpsOverlayService.EXTRA_SHOW_CPU_LABEL, settings.showCpuLabel)
                            putExtra(FpsOverlayService.EXTRA_SHOW_GPU_LABEL, settings.showGpuLabel)
                            putExtra(FpsOverlayService.EXTRA_SHOW_NPU_LABEL, settings.showNpuLabel)
                            putExtra(FpsOverlayService.EXTRA_SHOW_SOC_LABEL, settings.showSocLabel)
                            putExtra(FpsOverlayService.EXTRA_SHOW_BAT_LABEL, settings.showBatLabel)
                            putExtra(FpsOverlayService.EXTRA_SHOW_RAM_LABEL, settings.showRamLabel)
                            putExtra(FpsOverlayService.EXTRA_SHOW_SWAP_LABEL, settings.showSwapLabel)
                            putExtra(FpsOverlayService.EXTRA_USE_ROOT, settings.useRoot)
                        }
                        context.startForegroundService(intent)
                        viewModel.setOverlayRunning(true)
                    },
                    onStop = {
                        onStopOverlay()
                        viewModel.setOverlayRunning(false)
                    },
                    onSettingsChange = { newSettings ->
                        viewModel.updateSettings(newSettings)
                        if (overlayRunning) {
                            val intent = Intent(context, FpsOverlayService::class.java).apply {
                                putExtra(FpsOverlayService.EXTRA_COLOR, newSettings.color)
                                putExtra(FpsOverlayService.EXTRA_SIZE, newSettings.textSizeSp)
                                putExtra(FpsOverlayService.EXTRA_ALPHA, newSettings.alpha)
                                putExtra(FpsOverlayService.EXTRA_BACKGROUND_ALPHA, newSettings.backgroundAlpha)
                                putExtra(FpsOverlayService.EXTRA_POSITION_X, newSettings.posX)
                                putExtra(FpsOverlayService.EXTRA_POSITION_Y, newSettings.posY)
                                putExtra(FpsOverlayService.EXTRA_SHOW_FPS, newSettings.showFps)
                                putExtra(FpsOverlayService.EXTRA_SHOW_MS, newSettings.showMs)
                                putExtra(FpsOverlayService.EXTRA_SHOW_TEMP, newSettings.showTemp)
                                putExtra(FpsOverlayService.EXTRA_SHOW_SOC_TEMP, newSettings.showSocTemp)
                                putExtra(FpsOverlayService.EXTRA_SHOW_CPU_TEMP, newSettings.showCpuTemp)
                                putExtra(FpsOverlayService.EXTRA_SHOW_GPU_TEMP, newSettings.showGpuTemp)
                                putExtra(FpsOverlayService.EXTRA_SHOW_NPU_TEMP, newSettings.showNpuTemp)
                                putExtra(FpsOverlayService.EXTRA_SHOW_CPU_LOAD, newSettings.showCpuLoad)
                                putExtra(FpsOverlayService.EXTRA_SHOW_GPU_LOAD, newSettings.showGpuLoad)
                                putExtra(FpsOverlayService.EXTRA_SHOW_CPU_FREQ, newSettings.showCpuFreq)
                                putExtra(FpsOverlayService.EXTRA_GRAVITY, newSettings.gravity)
                                putExtra(FpsOverlayService.EXTRA_FLOATING_TOGGLE, newSettings.floatingToggleEnabled)
                                putExtra(FpsOverlayService.EXTRA_AUTO_HIDE_FLOATING_BUBBLE, newSettings.autoHideFloatingBubble)
                                putExtra(FpsOverlayService.EXTRA_FLOATING_BUBBLE_ALPHA, newSettings.floatingBubbleAlpha)
                                putExtra(FpsOverlayService.EXTRA_FPS_PROVIDER, newSettings.fpsProvider.name)
                                putExtra(FpsOverlayService.EXTRA_SURFACE_FLINGER_METHOD, newSettings.surfaceFlingerMethod.name)
                                putExtra(FpsOverlayService.EXTRA_SHOW_API, newSettings.showGraphicsApi)
                                putExtra(FpsOverlayService.EXTRA_SHOW_BATTERY_LEVEL, newSettings.showBatteryLevel)
                                putExtra(FpsOverlayService.EXTRA_SHOW_BATTERY_POWER, newSettings.showBatteryPower)
                                putExtra(FpsOverlayService.EXTRA_SHOW_BATTERY_CURRENT, newSettings.showBatteryCurrent)
                                putExtra(FpsOverlayService.EXTRA_SHOW_RAM, newSettings.showRam)
                                putExtra(FpsOverlayService.EXTRA_SHOW_AVAILABLE_RAM, newSettings.showAvailableRam)
                                putExtra(FpsOverlayService.EXTRA_SHOW_USED_RAM, newSettings.showUsedRam)
                                putExtra(FpsOverlayService.EXTRA_SHOW_SWAP, newSettings.showSwap)
                                putExtra(FpsOverlayService.EXTRA_RAM_UNIT, newSettings.ramUnit.name)
                                putExtra(FpsOverlayService.EXTRA_SINGLE_LINE_OVERLAY, newSettings.singleLineOverlay)
                                putExtra(FpsOverlayService.EXTRA_OVERLAY_STYLE, newSettings.overlayStyle.name)
                                putExtra(FpsOverlayService.EXTRA_SHOW_SOC_NAME, newSettings.showSocName)
                                putExtra(FpsOverlayService.EXTRA_SHOW_CHART_LOAD_RINGS, newSettings.showChartLoadRings)
                                putExtra(FpsOverlayService.EXTRA_SHOW_FPS_LABEL, newSettings.showFpsLabel)
                                putExtra(FpsOverlayService.EXTRA_SHOW_MS_LABEL, newSettings.showMsLabel)
                                putExtra(FpsOverlayService.EXTRA_SHOW_CPU_LABEL, newSettings.showCpuLabel)
                                putExtra(FpsOverlayService.EXTRA_SHOW_GPU_LABEL, newSettings.showGpuLabel)
                                putExtra(FpsOverlayService.EXTRA_SHOW_NPU_LABEL, newSettings.showNpuLabel)
                                putExtra(FpsOverlayService.EXTRA_SHOW_SOC_LABEL, newSettings.showSocLabel)
                                putExtra(FpsOverlayService.EXTRA_SHOW_BAT_LABEL, newSettings.showBatLabel)
                                putExtra(FpsOverlayService.EXTRA_SHOW_RAM_LABEL, newSettings.showRamLabel)
                                putExtra(FpsOverlayService.EXTRA_SHOW_SWAP_LABEL, newSettings.showSwapLabel)
                                putExtra(FpsOverlayService.EXTRA_USE_ROOT, newSettings.useRoot)
                            }
                            context.startService(intent)
                        }
                    }
                )

                // === Quick Access & Floating Controls ===
                QuickAccessCard(
                    settings = settings,
                    onToggleFloatingButton = { enabled ->
                        val newSettings = settings.copy(
                            floatingToggleEnabled = enabled,
                            autoHideFloatingBubble = if (!enabled) false else settings.autoHideFloatingBubble
                        )
                        viewModel.updateSettings(newSettings)
                        if (overlayRunning) {
                            val intent = Intent(context, FpsOverlayService::class.java).apply {
                                putExtra(FpsOverlayService.EXTRA_FLOATING_TOGGLE, newSettings.floatingToggleEnabled)
                                putExtra(FpsOverlayService.EXTRA_AUTO_HIDE_FLOATING_BUBBLE, newSettings.autoHideFloatingBubble)
                                putExtra(FpsOverlayService.EXTRA_FLOATING_BUBBLE_ALPHA, newSettings.floatingBubbleAlpha)
                            }
                            context.startService(intent)
                        }
                    },
                    onToggleAutoHideBubble = { enabled ->
                        val newSettings = settings.copy(
                            autoHideFloatingBubble = enabled,
                            floatingToggleEnabled = if (enabled) true else settings.floatingToggleEnabled
                        )
                        viewModel.updateSettings(newSettings)
                        if (overlayRunning) {
                            val intent = Intent(context, FpsOverlayService::class.java).apply {
                                putExtra(FpsOverlayService.EXTRA_FLOATING_TOGGLE, newSettings.floatingToggleEnabled)
                                putExtra(FpsOverlayService.EXTRA_AUTO_HIDE_FLOATING_BUBBLE, newSettings.autoHideFloatingBubble)
                                putExtra(FpsOverlayService.EXTRA_FLOATING_BUBBLE_ALPHA, newSettings.floatingBubbleAlpha)
                            }
                            context.startService(intent)
                        }
                    },
                    onBubbleAlphaChange = { alpha ->
                        val newSettings = settings.copy(floatingBubbleAlpha = alpha)
                        viewModel.updateSettings(newSettings)
                        if (overlayRunning) {
                            val intent = Intent(context, FpsOverlayService::class.java).apply {
                                putExtra(FpsOverlayService.EXTRA_FLOATING_BUBBLE_ALPHA, newSettings.floatingBubbleAlpha)
                            }
                            context.startService(intent)
                        }
                    }
                )


                Spacer(Modifier.navigationBarsPadding().height(100.dp))
            }
        }
        MainNavTab.GAMES -> {
            GamesScreen(
                settings = settings,
                installedApps = installedApps,
                isLoading = isLoadingApps,
                accessibilityEnabled = accessibilityEnabled,
                accessibilityMalfunctioning = accessibilityMalfunctioning,
                shizukuGranted = shizukuGranted,
                onEnableAccessibilityViaShizuku = {
                    viewModel.enableAccessibilityViaShizuku(context)
                },
                onRestartAccessibilityViaShizuku = {
                    viewModel.restartAccessibilityViaShizuku(context)
                },
                onForceStopAndReset = {
                    viewModel.forceStopAndResetViaShizuku(context)
                },
                onOpenAppInfo = {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:${context.packageName}")
                    ).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                },
                onOpenAccessibilitySettings = {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                },
                onToggleAutoStart = { enabled ->
                    viewModel.updateSettings(settings.copy(autoStartEnabled = enabled))
                    if (!enabled) {
                        if (shizukuGranted) {
                            viewModel.disableAccessibilityViaShizuku(context)
                        }
                    } else {
                        if (!accessibilityEnabled && shizukuGranted) {
                            viewModel.enableAccessibilityViaShizuku(context)
                        }
                    }
                },
                onToggleAutoRecordAll = { enabled ->
                    viewModel.setAutoRecordAll(enabled)
                },
                onTogglePackage = { pkg ->
                    viewModel.toggleAutoStartPackage(pkg)
                },
                onSetRecordingPackage = { pkg, enabled ->
                    viewModel.setRecordingPackage(pkg, enabled)
                },
                modifier = Modifier.fillMaxSize()
            )
        }
        MainNavTab.HISTORY -> {
            HistoryScreen(
                sessions = sessions,
                selectedGamePackage = selectedAnalyticsGamePackage,
                onSelectGamePackage = { selectedAnalyticsGamePackage = it },
                onDeleteSession = { sessionId ->
                    viewModel.deleteSession(sessionId)
                },
                onClearAllSessions = {
                    viewModel.clearAllSessions()
                },
                onNavigateToGames = {
                    currentTab = MainNavTab.GAMES
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
                }

    // Floating Toolbar anchored over screen content
    val isImeVisible = WindowInsets.isImeVisible
    BoxWithConstraints(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(bottom = 16.dp)
    ) {
        if (!isImeVisible && maxHeight >= 80.dp && !isViewingAnalytics) {
            if (isGlassUi) {
                val pillBorderBrush = Brush.verticalGradient(
                    colors = if (isDark) {
                        listOf(
                            Color.White.copy(alpha = 0.18f),
                            Color.White.copy(alpha = 0.05f)
                        )
                    } else {
                        listOf(
                            Color.White.copy(alpha = 0.90f),
                            Color.Black.copy(alpha = 0.14f)
                        )
                    }
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Frosted glass navigation pill with real-time backdrop blur
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .then(
                                if (!isDark) {
                                    Modifier.shadow(
                                        elevation = 10.dp,
                                        shape = RoundedCornerShape(32.dp),
                                        ambientColor = Color.Black.copy(alpha = 0.10f),
                                        spotColor = Color.Black.copy(alpha = 0.14f)
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .clip(RoundedCornerShape(32.dp))
                            .hazeEffect(state = hazeState, style = glassHazeStyle)
                            .border(0.75.dp, pillBorderBrush, RoundedCornerShape(32.dp))
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        MainNavTab.values().forEach { tab ->
                            val selected = currentTab == tab
                            Surface(
                                selected = selected,
                                onClick = { currentTab = tab },
                                shape = RoundedCornerShape(24.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.22f else 0.18f)
                                } else {
                                    Color.Transparent
                                },
                                contentColor = if (selected) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 2.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(
                                        horizontal = if (selected) 14.dp else 10.dp,
                                        vertical = 8.dp
                                    ),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = tab.icon,
                                        contentDescription = stringResource(tab.titleRes),
                                        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    AnimatedVisibility(visible = selected) {
                                        Row {
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = stringResource(tab.titleRes),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Separate Play/Stop FAB with subtle glass highlight
                    FloatingActionButton(
                        onClick = toggleOverlay,
                        shape = RoundedCornerShape(20.dp),
                        containerColor = if (overlayRunning) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        contentColor = if (overlayRunning) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                        modifier = Modifier
                            .size(56.dp)
                            .border(0.75.dp, pillBorderBrush, RoundedCornerShape(20.dp))
                    ) {
                        Icon(
                            imageVector = if (overlayRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                            contentDescription = stringResource(if (overlayRunning) R.string.stop_overlay else R.string.start_overlay)
                        )
                    }
                }
            } else {
                HorizontalFloatingToolbar(
                    expanded = true,
                    floatingActionButton = {
                        FloatingToolbarDefaults.VibrantFloatingActionButton(
                            onClick = toggleOverlay,
                            containerColor = if (overlayRunning) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                            contentColor = if (overlayRunning) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer
                        ) {
                            Icon(
                                imageVector = if (overlayRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                                contentDescription = stringResource(if (overlayRunning) R.string.stop_overlay else R.string.start_overlay)
                            )
                        }
                    },
                    colors = FloatingToolbarDefaults.standardFloatingToolbarColors(),
                ) {
                    MainNavTab.values().forEach { tab ->
                        val selected = currentTab == tab
                        Surface(
                            selected = selected,
                            onClick = { currentTab = tab },
                            shape = RoundedCornerShape(24.dp),
                            color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                            contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 2.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(
                                    horizontal = if (selected) 14.dp else 10.dp,
                                    vertical = 8.dp
                                ),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = stringResource(tab.titleRes),
                                    modifier = Modifier.size(20.dp)
                                )
                                AnimatedVisibility(visible = selected) {
                                    Row {
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(tab.titleRes),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1
                                        )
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
        }
    }

        // Splash overlay
        AnimatedVisibility(
            visible = showSplash,
            exit = fadeOut(animationSpec = tween(500))
        ) {
            SplashOverlay(
                versionName = versionName,
                buildNumber = buildNumber,
                useGlassIcon = themeSettings.glassUi
            )
        }

        if (showChangelogSheet && !showSplash && !isSetupWizardOpen) {
            ChangelogBottomSheet(
                versionName = versionName,
                onDismiss = dismissChangelog
            )
        }

        if (showAboutDialog) {
            AboutDialog(
                onDismiss = { showAboutDialog = false },
                onShowDebugWarning = { showDebugWarningDialog = true }
            )
        }

        if (showCheckUpdatesDialog) {
            CheckForUpdatesDialog(
                versionName = versionName,
                isUpdaterAvailable = isUpdaterAvailable,
                updateChannel = settings.updateChannel,
                autoCheckUpdates = settings.autoCheckUpdates,
                updateCheckState = updateCheckState,
                onSelectChannel = { channel -> viewModel.setUpdateChannel(channel, versionName) },
                onToggleAutoCheck = { enabled -> viewModel.setAutoCheckUpdates(enabled) },
                onCheckNow = { viewModel.checkForUpdates(versionName, settings.updateChannel) },
                onDismiss = { showCheckUpdatesDialog = false }
            )
        }

        if (showDonationDialog) {
            DonationChooserDialog(onDismiss = { showDonationDialog = false })
        }

        if (showDebugWarningDialog && !showSplash && !showChangelogSheet) {
            DebugBuildWarningDialog(onDismiss = { showDebugWarningDialog = false })
        }

        if (accessibilityMalfunctioning && !dismissedMalfunctionDialog && !showSplash && !showChangelogSheet && (currentTab == MainNavTab.GAMES || settings.autoStartEnabled)) {
            AlertDialog(
                onDismissRequest = {
                    dismissedMalfunctionDialog = true
                    viewModel.dismissAccessibilityMalfunction()
                },
                icon = {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(28.dp)
                    )
                },
                title = {
                    Text(
                        text = stringResource(R.string.accessibility_malfunctioning_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Text(
                        text = stringResource(R.string.accessibility_malfunctioning_dialog_msg),
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                confirmButton = {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (shizukuGranted) {
                            Button(
                                onClick = {
                                    dismissedMalfunctionDialog = true
                                    viewModel.forceStopAndResetViaShizuku(context)
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(stringResource(R.string.accessibility_force_stop_shizuku))
                            }
                            OutlinedButton(
                                onClick = {
                                    dismissedMalfunctionDialog = true
                                    val intent = Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.parse("package:${context.packageName}")
                                    ).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(intent)
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(stringResource(R.string.accessibility_app_info))
                            }
                        } else {
                            Button(
                                onClick = {
                                    dismissedMalfunctionDialog = true
                                    val intent = Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.parse("package:${context.packageName}")
                                    ).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(intent)
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(stringResource(R.string.accessibility_app_info))
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = {
                                    dismissedMalfunctionDialog = true
                                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    stringResource(R.string.open_accessibility_settings),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(
                                onClick = {
                                    dismissedMalfunctionDialog = true
                                    viewModel.dismissAccessibilityMalfunction()
                                },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(stringResource(R.string.common_dismiss))
                            }
                        }
                    }
                },
                dismissButton = null
            )
        }
    }
}

@Composable
fun SplashOverlay(
    versionName: String = "",
    buildNumber: String = "",
    useGlassIcon: Boolean = false
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Surface(
                    modifier = Modifier.size(96.dp),
                    shape = RoundedCornerShape(22.dp),
                    color = Color(0xFF0F141C),
                    border = BorderStroke(
                        if (useGlassIcon) 1.dp else 0.75.dp,
                        if (useGlassIcon) {
                            Color.White.copy(alpha = 0.24f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                        }
                    ),
                    shadowElevation = 4.dp
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (useGlassIcon) {
                            Image(
                                painter = painterResource(R.mipmap.ic_launcher_glass_background),
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize()
                            )
                            Image(
                                painter = painterResource(R.mipmap.ic_launcher_glass_foreground),
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Image(
                                painter = painterResource(R.mipmap.ic_launcher_foreground),
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    stringResource(R.string.app_by_author),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            val versionDisplay = remember(versionName, buildNumber) {
                when {
                    versionName.isNotBlank() && buildNumber.isNotBlank() -> "v$versionName ($buildNumber)"
                    versionName.isNotBlank() -> "v$versionName"
                    else -> ""
                }
            }

            if (versionDisplay.isNotBlank()) {
                Text(
                    text = versionDisplay,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 28.dp)
                )
            }
        }
    }
}

@Composable
fun RootAccessCard() {
    var expanded by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { expanded = !expanded }
            ) {
                Icon(
                    imageVector = Icons.Default.Security,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.root_operating_mode),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.weight(1f))
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (expanded) {
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.root_operating_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatusChip(stringResource(R.string.root_superuser), true, Modifier.weight(1f))
                    StatusChip(stringResource(R.string.root_granted), true, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
fun ShizukuCard(
    available: Boolean,
    granted: Boolean,
    onRequestPermission: () -> Unit,
    onRefresh: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val isReady = available && granted

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isReady)
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
            else
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.15f)
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { expanded = !expanded }
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_shizuku),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.shizuku_optional),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.weight(1f))
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (expanded) {
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.shizuku_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatusChip(stringResource(R.string.shizuku_service), available, Modifier.weight(1f))
                    StatusChip(stringResource(R.string.shizuku_permission), granted, Modifier.weight(1f))
                }
                if (!isReady) {
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (available && !granted) {
                            Button(
                                onClick = onRequestPermission,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) { Text(stringResource(R.string.common_grant)) }
                        }
                        OutlinedButton(
                            onClick = onRefresh,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text(stringResource(R.string.common_refresh)) }
                    }
                }
            }
        }
    }
}

@Composable
fun StatusChip(label: String, active: Boolean, modifier: Modifier = Modifier) {
    val bgColor = if (active)
        Color(0xFF4CAF50).copy(alpha = 0.12f) else Color(0xFFB3261E).copy(alpha = 0.12f)
    val borderColor = if (active)
        Color(0xFF4CAF50).copy(alpha = 0.4f) else Color(0xFFB3261E).copy(alpha = 0.4f)
    val icon = if (active) Icons.Default.CheckCircle else Icons.Default.Cancel
    val iconColor = if (active) Color(0xFF4CAF50) else Color(0xFFB3261E)

    Surface(
        modifier = modifier.border(1.dp, borderColor, RoundedCornerShape(10.dp)),
        color = bgColor,
        shape = RoundedCornerShape(10.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, null, modifier = Modifier.size(15.dp), tint = iconColor)
            Spacer(Modifier.width(6.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun OverlayPermissionCard(
    granted: Boolean,
    shizukuReady: Boolean,
    onGrantViaShizuku: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (granted)
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
            else
                MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.25f)
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Layers,
                    null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.overlay_permission),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.weight(1f))
                if (granted) {
                    Icon(
                        Icons.Default.CheckCircle,
                        null,
                        tint = Color(0xFF4CAF50),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (granted) stringResource(R.string.overlay_granted_desc)
                else stringResource(R.string.overlay_required_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!granted) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (shizukuReady) {
                        Button(
                            onClick = onGrantViaShizuku,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text(stringResource(R.string.overlay_via_shizuku)) }
                    }
                    OutlinedButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) { Text(stringResource(R.string.common_settings)) }
                }
            }
        }
    }
}

@Composable
fun OverlayControlCard(
    running: Boolean,
    permissionReady: Boolean,
    shizukuReady: Boolean = false,
    settings: OverlaySettings,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onSettingsChange: (OverlaySettings) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = glassCardContainerColor(),
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        border = glassCardBorder()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Speed,
                    null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.fps_overlay),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.weight(1f))
                // Running indicator dot
                if (running) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF4CAF50))
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // Big toggle button
            Button(
                onClick = if (running) onStop else onStart,
                enabled = permissionReady || running,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (running)
                        MaterialTheme.colorScheme.error
                    else
                        MaterialTheme.colorScheme.primary
                )
            ) {
                Icon(
                    if (running) Icons.Default.Stop else Icons.Default.PlayArrow,
                    null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (running) stringResource(R.string.stop_overlay) else stringResource(R.string.start_overlay),
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!permissionReady && !running) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.grant_overlay_first),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider()
            Spacer(Modifier.height(8.dp))

            // Collapsible settings
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.Tune,
                    null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.overlay_settings),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (expanded) {
                Spacer(Modifier.height(12.dp))
                OverlaySettingsPanel(
                    settings = settings,
                    shizukuReady = shizukuReady,
                    onChange = onSettingsChange
                )
            }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider()
            Spacer(Modifier.height(8.dp))

            // Collapsible chart & recording settings
            var chartExpanded by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { chartExpanded = !chartExpanded }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ShowChart,
                    null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.chart_settings),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                Icon(
                    if (chartExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (chartExpanded) {
                Spacer(Modifier.height(12.dp))
                ChartSettingsPanel(
                    settings = settings,
                    onChange = onSettingsChange
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChartSettingsPanel(
    settings: OverlaySettings,
    onChange: (OverlaySettings) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.chart_record_metrics_title),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.chart_record_metrics_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        val recordOptions = listOf(
            Triple(R.string.chart_metric_bat_temp, settings.recordBatteryTemp) { v: Boolean -> settings.copy(recordBatteryTemp = v) },
            Triple(R.string.chart_metric_cpu_temp, settings.recordCpuTemp) { v: Boolean -> settings.copy(recordCpuTemp = v) },
            Triple(R.string.chart_metric_gpu_temp, settings.recordGpuTemp) { v: Boolean -> settings.copy(recordGpuTemp = v) },
            Triple(R.string.chart_metric_power, settings.recordPower) { v: Boolean -> settings.copy(recordPower = v) },
            Triple(R.string.chart_metric_cpu_load, settings.recordCpuLoad) { v: Boolean -> settings.copy(recordCpuLoad = v) },
            Triple(R.string.chart_metric_gpu_load, settings.recordGpuLoad) { v: Boolean -> settings.copy(recordGpuLoad = v) }
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            recordOptions.forEach { (labelRes, checked, updater) ->
                FilterChip(
                    selected = checked,
                    onClick = { onChange(updater(!checked)) },
                    label = {
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    leadingIcon = if (checked) {
                        {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    } else null
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Text(
            text = stringResource(R.string.chart_display_metrics_title),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.chart_display_metrics_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        val displayOptions = listOf(
            Triple(R.string.chart_metric_fps, settings.chartShowFps) { v: Boolean -> settings.copy(chartShowFps = v) },
            Triple(R.string.chart_metric_bat_temp, settings.chartShowBatteryTemp) { v: Boolean -> settings.copy(chartShowBatteryTemp = v) },
            Triple(R.string.chart_metric_cpu_temp, settings.chartShowCpuTemp) { v: Boolean -> settings.copy(chartShowCpuTemp = v) },
            Triple(R.string.chart_metric_gpu_temp, settings.chartShowGpuTemp) { v: Boolean -> settings.copy(chartShowGpuTemp = v) },
            Triple(R.string.chart_metric_power, settings.chartShowPower) { v: Boolean -> settings.copy(chartShowPower = v) },
            Triple(R.string.chart_metric_cpu_load, settings.chartShowCpuLoad) { v: Boolean -> settings.copy(chartShowCpuLoad = v) },
            Triple(R.string.chart_metric_gpu_load, settings.chartShowGpuLoad) { v: Boolean -> settings.copy(chartShowGpuLoad = v) },
            Triple(R.string.chart_metric_frametime, settings.chartShowFrameTime) { v: Boolean -> settings.copy(chartShowFrameTime = v) }
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            displayOptions.forEach { (labelRes, checked, updater) ->
                FilterChip(
                    selected = checked,
                    onClick = { onChange(updater(!checked)) },
                    label = {
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    leadingIcon = if (checked) {
                        {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    } else null
                )
            }
        }
    }
}

private enum class OverlaySettingsTab(
    val titleRes: Int,
    val icon: ImageVector
) {
    FPS(R.string.overlay_tab_fps, Icons.Default.Speed),
    METRICS(R.string.overlay_tab_metrics, Icons.Default.Memory),
    STYLE(R.string.overlay_tab_style, Icons.Default.Palette)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OverlaySettingsPanel(
    settings: OverlaySettings,
    shizukuReady: Boolean = false,
    onChange: (OverlaySettings) -> Unit
) {
    var showResetConfirm by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableStateOf(OverlaySettingsTab.FPS) }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text(stringResource(R.string.reset_settings_title)) },
            text = { Text(stringResource(R.string.reset_settings_msg)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onChange(OverlaySettings())
                        showResetConfirm = false
                    }
                ) {
                    Text(stringResource(R.string.common_reset), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    // Material 3 Expressive Pill Button Group (FPS | Metrics | Style)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val tabs = OverlaySettingsTab.entries
        tabs.forEach { tab ->
            val isSelected = selectedTab == tab
            ToggleButton(
                checked = isSelected,
                onCheckedChange = { selectedTab = tab },
                modifier = Modifier.weight(1f),
                shapes = ToggleButtonDefaults.shapes(
                    shape = CircleShape,
                    pressedShape = CircleShape,
                    checkedShape = CircleShape
                ),
                colors = ToggleButtonDefaults.tonalToggleButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    checkedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    checkedContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = tab.icon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(tab.titleRes),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    Spacer(Modifier.height(14.dp))

    AnimatedContent(
        targetState = selectedTab,
        transitionSpec = {
            fadeIn(animationSpec = tween(180)) togetherWith fadeOut(animationSpec = tween(120))
        },
        label = "OverlaySettingsTabContent"
    ) { activeTab ->
        Column(modifier = Modifier.fillMaxWidth()) {
            when (activeTab) {
        OverlaySettingsTab.FPS -> {
            // Show FPS Toggle
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.show_fps), style = MaterialTheme.typography.labelMedium)
                    Text(
                        stringResource(R.string.show_fps_desc),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.showFps,
                    onCheckedChange = { onChange(settings.copy(showFps = it)) },
                    modifier = Modifier.scale(0.8f)
                )
            }

            // FPS Provider Selection Section (auto-hides when Show FPS is disabled)
            AnimatedVisibility(visible = settings.showFps) {
                Column {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        stringResource(R.string.fps_measurement_provider),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Choreographer Card
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onChange(settings.copy(fpsProvider = FpsProvider.CHOREOGRAPHER))
                                }
                                .border(
                                    width = if (settings.fpsProvider == FpsProvider.CHOREOGRAPHER) 2.dp else 1.dp,
                                    color = if (settings.fpsProvider == FpsProvider.CHOREOGRAPHER)
                                        MaterialTheme.colorScheme.primary
                                    else
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    shape = RoundedCornerShape(12.dp)
                                ),
                            color = if (settings.fpsProvider == FpsProvider.CHOREOGRAPHER)
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                            else
                                MaterialTheme.colorScheme.surfaceColorAtElevation(1.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(
                                        selected = settings.fpsProvider == FpsProvider.CHOREOGRAPHER,
                                        onClick = { onChange(settings.copy(fpsProvider = FpsProvider.CHOREOGRAPHER)) },
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        stringResource(R.string.provider_choreographer),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    stringResource(R.string.provider_choreographer_desc),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // SurfaceFlinger Card
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = shizukuReady) {
                                    onChange(settings.copy(fpsProvider = FpsProvider.SURFACE_FLINGER))
                                }
                                .border(
                                    width = if (settings.fpsProvider == FpsProvider.SURFACE_FLINGER) 2.dp else 1.dp,
                                    color = if (settings.fpsProvider == FpsProvider.SURFACE_FLINGER)
                                        MaterialTheme.colorScheme.primary
                                    else if (shizukuReady)
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                    else
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f),
                                    shape = RoundedCornerShape(12.dp)
                                ),
                            color = if (settings.fpsProvider == FpsProvider.SURFACE_FLINGER)
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                            else if (shizukuReady)
                                MaterialTheme.colorScheme.surfaceColorAtElevation(1.dp)
                            else
                                MaterialTheme.colorScheme.surfaceColorAtElevation(0.dp).copy(alpha = 0.4f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(
                                        selected = settings.fpsProvider == FpsProvider.SURFACE_FLINGER,
                                        onClick = {
                                            if (shizukuReady) {
                                                onChange(settings.copy(fpsProvider = FpsProvider.SURFACE_FLINGER))
                                            }
                                        },
                                        enabled = shizukuReady,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        stringResource(R.string.provider_surfaceflinger),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (shizukuReady) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    if (shizukuReady) stringResource(R.string.provider_surfaceflinger_real) else stringResource(R.string.common_requires_shizuku),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (shizukuReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error.copy(alpha = 0.7f),
                                    fontWeight = if (!shizukuReady) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    }

                    if (settings.fpsProvider == FpsProvider.SURFACE_FLINGER) {
                        Spacer(Modifier.height(10.dp))
                        val isTimeStats = settings.surfaceFlingerMethod == SurfaceFlingerMethod.TIMESTATS
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    if (isTimeStats) stringResource(R.string.sf_method_timestats_label)
                                    else stringResource(R.string.sf_method_latency_label),
                                    style = MaterialTheme.typography.labelMedium
                                )
                                Text(
                                    if (isTimeStats) stringResource(R.string.sf_timestats_enabled_desc)
                                    else stringResource(R.string.sf_timestats_disabled_desc),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = isTimeStats,
                                onCheckedChange = { checked ->
                                    onChange(settings.copy(surfaceFlingerMethod = if (checked) SurfaceFlingerMethod.TIMESTATS else SurfaceFlingerMethod.LATENCY))
                                },
                                modifier = Modifier.scale(0.8f)
                            )
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.show_api_badge), style = MaterialTheme.typography.labelMedium)
                                Text(
                                    stringResource(R.string.show_api_badge_desc),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = settings.showGraphicsApi,
                                onCheckedChange = { onChange(settings.copy(showGraphicsApi = it)) },
                                modifier = Modifier.scale(0.8f)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            Spacer(Modifier.height(12.dp))

            // Position presets
            Text(stringResource(R.string.position_presets), style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(8.dp))

            val presets = listOf(
                stringResource(R.string.pos_top_left) to (Gravity.TOP or Gravity.START),
                stringResource(R.string.pos_top_center) to (Gravity.TOP or Gravity.CENTER_HORIZONTAL),
                stringResource(R.string.pos_top_right) to (Gravity.TOP or Gravity.END),
                stringResource(R.string.pos_bottom_left) to (Gravity.BOTTOM or Gravity.START),
                stringResource(R.string.pos_bottom_center) to (Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL),
                stringResource(R.string.pos_bottom_right) to (Gravity.BOTTOM or Gravity.END)
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.chunked(3).forEach { rowPresets ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowPresets.forEach { (label, gravity) ->
                            OutlinedButton(
                                onClick = {
                                    onChange(settings.copy(gravity = gravity, posX = 0, posY = 100))
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (settings.gravity == gravity)
                                        MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                                )
                            ) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }

        OverlaySettingsTab.METRICS -> {
            // 3x3 grid of metric toggles
            val metricToggleRows = listOf(
                listOf(
                    Triple(stringResource(R.string.show_ms), settings.showMs, true) to { v: Boolean -> onChange(settings.copy(showMs = v)) },
                    Triple(stringResource(R.string.battery_temp), settings.showTemp, true) to { v: Boolean -> onChange(settings.copy(showTemp = v)) },
                    Triple(stringResource(R.string.battery_level), settings.showBatteryLevel, true) to { v: Boolean -> onChange(settings.copy(showBatteryLevel = v)) }
                ),
                listOf(
                    Triple(stringResource(R.string.cpu_temp), settings.showCpuTemp, shizukuReady) to { v: Boolean -> onChange(settings.copy(showCpuTemp = v)) },
                    Triple(stringResource(R.string.gpu_temp), settings.showGpuTemp, shizukuReady) to { v: Boolean -> onChange(settings.copy(showGpuTemp = v)) },
                    Triple(stringResource(R.string.npu_temp), settings.showNpuTemp, shizukuReady) to { v: Boolean -> onChange(settings.copy(showNpuTemp = v)) }
                ),
                listOf(
                    Triple(stringResource(R.string.cpu_load), settings.showCpuLoad, shizukuReady) to { v: Boolean -> onChange(settings.copy(showCpuLoad = v)) },
                    Triple(stringResource(R.string.gpu_load), settings.showGpuLoad, shizukuReady) to { v: Boolean -> onChange(settings.copy(showGpuLoad = v)) },
                    Triple(stringResource(R.string.soc_temp), settings.showSocTemp, shizukuReady) to { v: Boolean -> onChange(settings.copy(showSocTemp = v)) }
                )
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                metricToggleRows.forEach { rowItems ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        rowItems.forEach { (meta, onToggle) ->
                            val (label, checked, enabled) = meta
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = when {
                                    !enabled -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.18f)
                                    checked -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                                },
                                border = BorderStroke(
                                    width = if (checked && enabled) 1.dp else 0.5.dp,
                                    color = when {
                                        !enabled -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                                        checked -> MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                                    }
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(enabled = enabled) { onToggle(!checked) }
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        if (checked && enabled) {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Spacer(Modifier.width(3.dp))
                                        }
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (checked && enabled) FontWeight.SemiBold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center,
                                            color = when {
                                                !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                                                checked -> MaterialTheme.colorScheme.onPrimaryContainer
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        )
                                    }
                                    if (!enabled) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = stringResource(R.string.common_requires_shizuku),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontSize = 9.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // CPU Clock (MHz) toggle
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                ) {
                    Text(stringResource(R.string.cpu_freq), style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.cpu_freq_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.showCpuFreq,
                    onCheckedChange = { onChange(settings.copy(showCpuFreq = it)) },
                    modifier = Modifier.scale(0.8f)
                )
            }

            Spacer(Modifier.height(8.dp))

            // Battery wattage / power toggle
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                ) {
                    Text(stringResource(R.string.battery_power), style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.battery_power_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.showBatteryPower,
                    onCheckedChange = { onChange(settings.copy(showBatteryPower = it)) },
                    modifier = Modifier.scale(0.8f)
                )
            }

            AnimatedVisibility(visible = settings.showBatteryPower) {
                Column {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        ) {
                            Text(stringResource(R.string.battery_current), style = MaterialTheme.typography.labelMedium)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                stringResource(R.string.battery_current_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.showBatteryCurrent,
                            onCheckedChange = { onChange(settings.copy(showBatteryCurrent = it)) },
                            modifier = Modifier.scale(0.8f)
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // RAM Overlays Section
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                ) {
                    Text(stringResource(R.string.ram_overlays), style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.ram_overlays_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.showRam,
                    onCheckedChange = { onChange(settings.copy(showRam = it)) },
                    modifier = Modifier.scale(0.8f)
                )
            }

            AnimatedVisibility(visible = settings.showRam) {
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    // Available RAM & Used RAM toggles in a row
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        // Available RAM toggle
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.available_ram), style = MaterialTheme.typography.labelMedium)
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        stringResource(R.string.available_ram_desc),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = settings.showAvailableRam,
                                    onCheckedChange = { onChange(settings.copy(showAvailableRam = it)) },
                                    modifier = Modifier.scale(0.8f)
                                )
                            }
                        }

                        Spacer(Modifier.width(16.dp))

                        // Used RAM toggle
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.used_ram), style = MaterialTheme.typography.labelMedium)
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        stringResource(R.string.used_ram_desc),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = settings.showUsedRam,
                                    onCheckedChange = { onChange(settings.copy(showUsedRam = it)) },
                                    modifier = Modifier.scale(0.8f)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // Swap (Virtual RAM) toggle
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.show_swap), style = MaterialTheme.typography.labelMedium)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                stringResource(R.string.show_swap_desc),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.showSwap,
                            onCheckedChange = { onChange(settings.copy(showSwap = it)) },
                            modifier = Modifier.scale(0.8f)
                        )
                    }

                    Spacer(Modifier.height(8.dp))

                    // RAM Value Format (Unit) selection: GB vs MB (Original Raw)
                    Text(stringResource(R.string.ram_format), style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.ram_format_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        RamUnit.entries.forEach { unit ->
                            val isSelected = settings.ramUnit == unit
                            val label = when (unit) {
                                RamUnit.GB -> stringResource(R.string.ram_unit_gb)
                                RamUnit.MB -> stringResource(R.string.ram_unit_mb)
                            }
                            OutlinedButton(
                                onClick = { onChange(settings.copy(ramUnit = unit)) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(38.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (isSelected)
                                        MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                                )
                            ) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        OverlaySettingsTab.STYLE -> {
            // Overlay Style selection
            Text(stringResource(R.string.overlay_style), style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(2.dp))
            Text(
                stringResource(R.string.overlay_style_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OverlayStyle.entries.forEach { style ->
                    val isSelected = settings.overlayStyle == style
                    val label = when (style) {
                        OverlayStyle.DEFAULT -> stringResource(R.string.overlay_style_default)
                        OverlayStyle.MSI_AFTERBURNER -> stringResource(R.string.overlay_style_afterburner)
                        OverlayStyle.CHART -> stringResource(R.string.overlay_style_chart)
                    }
                    OutlinedButton(
                        onClick = { onChange(settings.copy(overlayStyle = style)) },
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (isSelected)
                                MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                        )
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            AnimatedVisibility(visible = settings.overlayStyle == OverlayStyle.MSI_AFTERBURNER) {
                Column {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        ) {
                            Text(stringResource(R.string.show_chip_name), style = MaterialTheme.typography.labelMedium)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                stringResource(R.string.show_chip_name_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.showSocName,
                            onCheckedChange = { onChange(settings.copy(showSocName = it)) },
                            modifier = Modifier.scale(0.8f)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = settings.overlayStyle == OverlayStyle.CHART) {
                Column {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        ) {
                            Text(stringResource(R.string.show_chart_load_rings), style = MaterialTheme.typography.labelMedium)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                stringResource(R.string.show_chart_load_rings_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.showChartLoadRings,
                            onCheckedChange = { onChange(settings.copy(showChartLoadRings = it)) },
                            modifier = Modifier.scale(0.8f)
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Single-line overlay toggle
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                ) {
                    Text(stringResource(R.string.single_line_overlay), style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.single_line_overlay_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.singleLineOverlay,
                    onCheckedChange = { onChange(settings.copy(singleLineOverlay = it)) },
                    modifier = Modifier.scale(0.8f)
                )
            }

            Spacer(Modifier.height(10.dp))

            // Text size
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.text_size), style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(95.dp))
                Slider(
                    value = settings.textSizeSp,
                    onValueChange = { onChange(settings.copy(textSizeSp = it)) },
                    valueRange = 10f..28f,
                    steps = 5,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "${settings.textSizeSp.toInt()}sp",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.width(36.dp),
                    fontFamily = FontFamily.Monospace
                )
            }

            // Text Opacity
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.opacity), style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(95.dp))
                Slider(
                    value = settings.alpha,
                    onValueChange = { onChange(settings.copy(alpha = it)) },
                    valueRange = 0.2f..1.0f,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "${(settings.alpha * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.width(36.dp),
                    fontFamily = FontFamily.Monospace
                )
            }

            // Background Opacity
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.bg_opacity), style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(95.dp))
                Slider(
                    value = settings.backgroundAlpha,
                    onValueChange = { onChange(settings.copy(backgroundAlpha = it)) },
                    valueRange = 0.0f..1.0f,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "${(settings.backgroundAlpha * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.width(36.dp),
                    fontFamily = FontFamily.Monospace
                )
            }

            // Color picker row
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.color_label), style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(95.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Auto option first
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.sweepGradient(
                                    listOf(Color.Red, Color.Yellow, Color.Green, Color.Red)
                                )
                            )
                            .border(
                                width = if (settings.color == OverlaySettings.AUTO_COLOR) 2.dp else 0.dp,
                                color = MaterialTheme.colorScheme.onSurface,
                                shape = CircleShape
                            )
                            .clickable { onChange(settings.copy(color = OverlaySettings.AUTO_COLOR)) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("A", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }

                    val colors = listOf(
                        AColor.GREEN to "Green",
                        AColor.WHITE to "White",
                        AColor.YELLOW to "Yellow",
                        AColor.CYAN to "Cyan",
                        AColor.rgb(255, 100, 100) to "Red"
                    )
                    colors.forEach { (color, _) ->
                        val composeColor = Color(color)
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(composeColor)
                                .border(
                                    width = if (settings.color == color) 2.dp else 0.dp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    shape = CircleShape
                                )
                                .clickable { onChange(settings.copy(color = color)) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Metric Labels (global switch + per-metric chips)
            val allLabelsShown = settings.showFpsLabel &&
                settings.showMsLabel &&
                settings.showCpuLabel &&
                settings.showGpuLabel &&
                settings.showNpuLabel &&
                settings.showSocLabel &&
                settings.showBatLabel &&
                settings.showRamLabel &&
                settings.showSwapLabel

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                ) {
                    Text(stringResource(R.string.metric_labels_title), style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.metric_labels_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = allLabelsShown,
                    onCheckedChange = { showAll ->
                        onChange(
                            settings.copy(
                                showFpsLabel = showAll,
                                showMsLabel = showAll,
                                showCpuLabel = showAll,
                                showGpuLabel = showAll,
                                showNpuLabel = showAll,
                                showSocLabel = showAll,
                                showBatLabel = showAll,
                                showRamLabel = showAll,
                                showSwapLabel = showAll
                            )
                        )
                    },
                    modifier = Modifier.scale(0.8f)
                )
            }
            Spacer(Modifier.height(6.dp))
            val labelOptions = listOf(
                Triple("FPS", settings.showFpsLabel) { v: Boolean -> settings.copy(showFpsLabel = v) },
                Triple("MS", settings.showMsLabel) { v: Boolean -> settings.copy(showMsLabel = v) },
                Triple("CPU", settings.showCpuLabel) { v: Boolean -> settings.copy(showCpuLabel = v) },
                Triple("GPU", settings.showGpuLabel) { v: Boolean -> settings.copy(showGpuLabel = v) },
                Triple("NPU", settings.showNpuLabel) { v: Boolean -> settings.copy(showNpuLabel = v) },
                Triple("SOC", settings.showSocLabel) { v: Boolean -> settings.copy(showSocLabel = v) },
                Triple("BAT", settings.showBatLabel) { v: Boolean -> settings.copy(showBatLabel = v) },
                Triple("RAM", settings.showRamLabel) { v: Boolean -> settings.copy(showRamLabel = v) },
                Triple("SWP", settings.showSwapLabel) { v: Boolean -> settings.copy(showSwapLabel = v) }
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                labelOptions.forEach { (label, checked, updater) ->
                    FilterChip(
                        selected = checked,
                        onClick = { onChange(updater(!checked)) },
                        label = {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        leadingIcon = if (checked) {
                            {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        } else null
                    )
                }
            }
        }
            }
        }
    }

    Spacer(Modifier.height(14.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
    Spacer(Modifier.height(12.dp))

    Column {

        val hasApi = settings.showFps && settings.fpsProvider == FpsProvider.SURFACE_FLINGER && settings.showGraphicsApi
        val hasMs = settings.showFps && settings.showMs
        val hasCpu = settings.showCpuTemp
        val hasGpu = settings.showGpuTemp
        val hasNpu = settings.showNpuTemp
        val hasCpuLoad = settings.showCpuLoad
        val hasGpuLoad = settings.showGpuLoad
        val hasCpuFreq = settings.showCpuFreq
        val hasSoc = settings.showSocTemp
        val hasBatt = settings.showTemp
        val hasBattLevel = settings.showBatteryLevel
        val hasBattPower = settings.showBatteryPower
        val hasBattBoth = hasBatt && hasBattLevel
        val hasRam = settings.showRam && (settings.showAvailableRam || settings.showUsedRam)
        val hasSwap = settings.showRam && settings.showSwap

        val extraOverlayCount = (if (settings.showFps) 1 else 0) +
                (if (hasApi) 1 else 0) +
                (if (hasMs) 1 else 0) +
                (if (hasCpu || hasCpuLoad || hasCpuFreq) 1 else 0) +
                (if (hasGpu || hasGpuLoad) 1 else 0) +
                (if (hasNpu) 1 else 0) +
                (if (hasSoc) 1 else 0) +
                (if (hasBattBoth) 1 else ((if (hasBatt) 1 else 0) + (if (hasBattLevel) 1 else 0))) +
                (if (hasBattPower) 1 else 0) +
                (if (hasSwap) 1 else 0)

        val hasThermals = hasCpu || hasGpu || hasNpu || hasCpuLoad || hasGpuLoad || hasCpuFreq || hasSoc || hasBatt || hasBattLevel || hasBattPower
        val useNextLine = !settings.singleLineOverlay && ((extraOverlayCount > 3 && hasThermals) || (hasRam && hasThermals) || (hasSwap && hasThermals))
        val isMultiLine = !settings.singleLineOverlay && (useNextLine || hasRam || hasSwap)
        val isAfterburner = settings.overlayStyle == OverlayStyle.MSI_AFTERBURNER
        val isChart = settings.overlayStyle == OverlayStyle.CHART
        val previewIsMultiLine = if (isAfterburner) !settings.singleLineOverlay else isMultiLine

        if (isChart) {
            val fpsValueColor = if (settings.color == OverlaySettings.AUTO_COLOR) Color(0xFF4CAF50) else Color(settings.color)
            val labelColor = Color(0xFF00E5FF)

            val chartExtraParts = mutableListOf<Pair<String, String>>()
            val showInlineCpuLoad = hasCpuLoad && !settings.showChartLoadRings
            val showInlineGpuLoad = hasGpuLoad && !settings.showChartLoadRings
            if (hasCpu || showInlineCpuLoad || hasCpuFreq) {
                val parts = mutableListOf<String>()
                if (hasCpu) parts.add("42.1°C")
                if (showInlineCpuLoad) parts.add("52%")
                if (hasCpuFreq) parts.add("1800MHz")
                chartExtraParts.add((if (settings.showCpuLabel) "CPU " else "") to parts.joinToString(" "))
            }
            if (hasGpu || showInlineGpuLoad) {
                val gpuParts = mutableListOf<String>()
                if (hasGpu) gpuParts.add("38.5°C")
                if (showInlineGpuLoad) gpuParts.add("45%")
                chartExtraParts.add((if (settings.showGpuLabel) "GPU " else "") to gpuParts.joinToString(" "))
            }
            if (hasNpu) {
                chartExtraParts.add((if (settings.showNpuLabel) "NPU " else "") to "44.0°C")
            }
            if (hasSoc) {
                chartExtraParts.add((if (settings.showSocLabel) "SOC " else "") to "45.2°C")
            }
            if (hasBatt || hasBattLevel || hasBattPower) {
                val batParts = mutableListOf<String>()
                if (hasBatt) batParts.add("34.9°C")
                if (hasBattLevel) batParts.add("85%")
                if (hasBattPower) {
                    batParts.add(if (settings.showBatteryCurrent) "-2.4W (-600mA)" else "-2.4W")
                }
                chartExtraParts.add((if (settings.showBatLabel) "BAT " else "") to batParts.joinToString(" "))
            }
            if (hasRam) {
                val ramParts = mutableListOf<String>()
                val availPreview = if (settings.ramUnit == RamUnit.MB) "1843 MB (45%)" else "1.8 GB (45%)"
                val usedPreview = if (settings.ramUnit == RamUnit.MB) "2252 MB (55%)" else "2.2 GB (55%)"
                if (settings.showAvailableRam) ramParts.add(availPreview)
                if (settings.showUsedRam) ramParts.add(usedPreview)
                chartExtraParts.add((if (settings.showRamLabel) "RAM " else "") to ramParts.joinToString(" / "))
            }
            if (hasSwap) {
                val swapPreview = if (settings.ramUnit == RamUnit.MB) "1024 MB (25%)" else "1.0 GB (25%)"
                chartExtraParts.add((if (settings.showSwapLabel) "SWP " else "") to swapPreview)
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                // FPS Chart overlay preview card
                Surface(
                    color = Color(0xFF141820).copy(alpha = settings.backgroundAlpha),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (settings.showFps) {
                            Text(
                                text = buildAnnotatedString {
                                    if (settings.showFpsLabel) {
                                        withStyle(SpanStyle(color = labelColor, fontWeight = FontWeight.Bold)) {
                                            append("FPS ")
                                        }
                                    }
                                    withStyle(SpanStyle(color = fpsValueColor, fontWeight = FontWeight.Bold)) {
                                        append("60")
                                    }
                                    if (hasApi) {
                                        withStyle(SpanStyle(color = Color.Gray)) { append("  |  ") }
                                        withStyle(SpanStyle(color = Color(0xFFFF5722), fontWeight = FontWeight.Bold)) {
                                            append("VK")
                                        }
                                    }
                                    if (hasMs) {
                                        withStyle(SpanStyle(color = Color.Gray)) { append("  |  ") }
                                        if (settings.showMsLabel) {
                                            withStyle(SpanStyle(color = labelColor, fontWeight = FontWeight.Bold)) {
                                                append("MS ")
                                            }
                                        }
                                        withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.Bold)) {
                                            append("16")
                                        }
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = (settings.textSizeSp * 0.72f).sp
                                )
                            )

                            val samplePoints = listOf(56f, 59f, 60f, 58f, 60f, 54f, 59f, 60f, 60f, 57f, 60f, 60f)
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(38.dp)
                            ) {
                                val w = size.width
                                val h = size.height
                                val yMax = 65f
                                drawLine(
                                    color = Color.White.copy(alpha = 0.16f),
                                    start = Offset(0f, h * 0.5f),
                                    end = Offset(w, h * 0.5f),
                                    strokeWidth = 1.dp.toPx()
                                )
                                val stepX = w / (samplePoints.size - 1)
                                val linePath = Path()
                                val fillPath = Path()
                                var lastX = 0f
                                var lastY = h
                                samplePoints.forEachIndexed { idx, v ->
                                    val x = idx * stepX
                                    val y = h * (1f - (v / yMax))
                                    if (idx == 0) {
                                        linePath.moveTo(x, y)
                                        fillPath.moveTo(x, h)
                                        fillPath.lineTo(x, y)
                                    } else {
                                        linePath.lineTo(x, y)
                                        fillPath.lineTo(x, y)
                                    }
                                    lastX = x
                                    lastY = y
                                }
                                fillPath.lineTo(lastX, h)
                                fillPath.close()
                                drawPath(
                                    path = fillPath,
                                    brush = Brush.verticalGradient(
                                        colors = listOf(
                                            fpsValueColor.copy(alpha = 0.34f),
                                            fpsValueColor.copy(alpha = 0.02f)
                                        )
                                    )
                                )
                                drawPath(
                                    path = linePath,
                                    color = fpsValueColor,
                                    style = Stroke(
                                        width = 1.8.dp.toPx(),
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round
                                    )
                                )
                                drawCircle(
                                    color = fpsValueColor,
                                    radius = 2.6.dp.toPx(),
                                    center = Offset(lastX, lastY)
                                )
                            }
                        }

                        if (chartExtraParts.isNotEmpty()) {
                            Text(
                                text = buildAnnotatedString {
                                    chartExtraParts.chunked(2).forEachIndexed { rowIdx, rowItems ->
                                        if (rowIdx > 0) append("\n")
                                        rowItems.forEachIndexed { colIdx, (lbl, value) ->
                                            if (colIdx > 0) {
                                                withStyle(SpanStyle(color = Color.Gray)) { append("  |  ") }
                                            }
                                            if (lbl.isNotEmpty()) {
                                                withStyle(SpanStyle(color = labelColor, fontWeight = FontWeight.Bold)) {
                                                    append(lbl)
                                                }
                                            }
                                            withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.Bold)) {
                                                append(value)
                                            }
                                        }
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = (settings.textSizeSp * 0.62f).sp,
                                    lineHeight = (settings.textSizeSp * 0.85f).sp
                                )
                            )
                        } else if (!settings.showFps) {
                            Text(
                                text = "--",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Separate CPU/GPU Circular Progress Bar Overlay Preview
                if (settings.showChartLoadRings && (hasCpuLoad || hasGpuLoad)) {
                    Surface(
                        color = Color(0xFF141820).copy(alpha = settings.backgroundAlpha),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (hasCpuLoad) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.size(38.dp)
                                    ) {
                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                            val stroke = 3.5.dp.toPx()
                                            val inset = stroke / 2f
                                            val arcSize = Size(size.width - stroke, size.height - stroke)
                                            drawArc(
                                                color = Color.White.copy(alpha = 0.22f),
                                                startAngle = 0f,
                                                sweepAngle = 360f,
                                                useCenter = false,
                                                topLeft = Offset(inset, inset),
                                                size = arcSize,
                                                style = Stroke(width = stroke, cap = StrokeCap.Round)
                                            )
                                            drawArc(
                                                color = Color(0xFF00B0FF),
                                                startAngle = -90f,
                                                sweepAngle = 360f * 0.52f,
                                                useCenter = false,
                                                topLeft = Offset(inset, inset),
                                                size = arcSize,
                                                style = Stroke(width = stroke, cap = StrokeCap.Round)
                                            )
                                        }
                                        Text(
                                            text = "52%",
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                    }
                                    if (settings.showCpuLabel) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = "CPU",
                                            fontSize = 8.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF00B0FF)
                                        )
                                    }
                                }
                            }
                            if (hasGpuLoad) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.size(38.dp)
                                    ) {
                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                            val stroke = 3.5.dp.toPx()
                                            val inset = stroke / 2f
                                            val arcSize = Size(size.width - stroke, size.height - stroke)
                                            drawArc(
                                                color = Color.White.copy(alpha = 0.22f),
                                                startAngle = 0f,
                                                sweepAngle = 360f,
                                                useCenter = false,
                                                topLeft = Offset(inset, inset),
                                                size = arcSize,
                                                style = Stroke(width = stroke, cap = StrokeCap.Round)
                                            )
                                            drawArc(
                                                color = Color(0xFF00E676),
                                                startAngle = -90f,
                                                sweepAngle = 360f * 0.45f,
                                                useCenter = false,
                                                topLeft = Offset(inset, inset),
                                                size = arcSize,
                                                style = Stroke(width = stroke, cap = StrokeCap.Round)
                                            )
                                        }
                                        Text(
                                            text = "45%",
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                    }
                                    if (settings.showGpuLabel) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = "GPU",
                                            fontSize = 8.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF00E676)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
        // FPS preview chip
        Surface(
            color = Color(0xFF141820).copy(alpha = settings.backgroundAlpha),
            shape = RoundedCornerShape(if (isAfterburner) 12.dp else if (previewIsMultiLine) 12.dp else 100.dp)
        ) {
            Row(
                modifier = Modifier.padding(
                    horizontal = if (isAfterburner) 14.dp else 16.dp,
                    vertical = if (isAfterburner) (if (settings.singleLineOverlay) 6.dp else 10.dp) else if (previewIsMultiLine) 8.dp else 6.dp
                ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Visibility, null, modifier = Modifier.size(14.dp), tint = Color(0xAAFFFFFF))
                Spacer(Modifier.width(8.dp))
                Text(
                    buildAnnotatedString {
                        val fpsValueColor = if (settings.color == OverlaySettings.AUTO_COLOR) Color(0xFF4CAF50) else Color(settings.color)

                        if (isAfterburner) {
                            val socModel = DeviceHardwareHelper.getSocModel()
                            val colorGpu = Color(0xFF00E676)
                            val colorCpu = Color(0xFF00B0FF)
                            val colorSocTag = Color(0xFF00E5FF)
                            val colorBat = Color(0xFFFFA000)
                            val colorRam = Color(0xFFBA68C8)
                            val colorSwap = Color(0xFFE040FB)
                            val colorFps = Color(0xFFFF8A80)
                            val colorVal = Color(0xFFFF7A00)
                            val colorNa = Color(0xFF808080)
                            val colorSoc = Color(0xFFB0BEC5)
                            val colorApi = Color(0xFFFF5722) // Distinct orange for Vulkan

                            fun appendPreviewRow(
                                tag: String,
                                tagColor: Color,
                                cells: List<Pair<String, Color>>,
                                separator: String? = null,
                                customSpaceAfterTag: String? = null,
                                showTag: Boolean = true
                            ) {
                                if (showTag) {
                                    withStyle(SpanStyle(color = tagColor, fontWeight = FontWeight.Bold)) {
                                        append(tag)
                                    }
                                    val spaceAfterTag = customSpaceAfterTag ?: (if (settings.singleLineOverlay) "\u00A0" else "    ")
                                    append(spaceAfterTag)
                                }
                                val spaceBetweenCells = separator ?: (if (settings.singleLineOverlay) " " else "    ")
                                cells.forEachIndexed { index, (value, vColor) ->
                                    if (index > 0) {
                                        append(spaceBetweenCells)
                                    }
                                    withStyle(SpanStyle(color = vColor, fontWeight = FontWeight.Bold)) {
                                        append(value)
                                    }
                                }
                            }

                            var isFirstLine = true
                            fun newPreviewLine() {
                                if (!isFirstLine) {
                                    if (settings.singleLineOverlay) {
                                        withStyle(SpanStyle(color = Color.Gray)) { append("\u00A0 | ") }
                                    } else {
                                        append("\n")
                                    }
                                }
                                isFirstLine = false
                            }

                            // 1. SoC header on top
                            if (settings.showSocName && socModel.isNotEmpty()) {
                                newPreviewLine()
                                withStyle(SpanStyle(color = colorSoc, fontWeight = FontWeight.Bold)) {
                                    append(socModel)
                                }
                            }

                            // 2. GPU row (only if GPU temp or load enabled)
                            if (hasGpu || hasGpuLoad) {
                                newPreviewLine()
                                val gpuCells = mutableListOf<Pair<String, Color>>()
                                if (hasGpu) {
                                    val gpuTempStr = if (settings.singleLineOverlay) "38.5°C" else "38.5 °C"
                                    gpuCells.add(gpuTempStr to colorVal)
                                }
                                if (hasGpuLoad) {
                                    gpuCells.add("45%" to colorVal)
                                }
                                appendPreviewRow("GPU", colorGpu, gpuCells, showTag = settings.showGpuLabel)
                            }

                            // 2b. NPU row (only if NPU temp enabled)
                            if (hasNpu) {
                                newPreviewLine()
                                val npuTempStr = if (settings.singleLineOverlay) "44.0°C" else "44.0 °C"
                                appendPreviewRow("NPU", Color(0xFFC084FC), listOf(npuTempStr to colorVal), showTag = settings.showNpuLabel)
                            }

                            // 3. CPU row (only if CPU temp, load, or frequency enabled)
                            if (hasCpu || hasCpuLoad || hasCpuFreq) {
                                newPreviewLine()
                                val cpuCells = mutableListOf<Pair<String, Color>>()
                                if (hasCpu) {
                                    val cpuTempStr = if (settings.singleLineOverlay) "42.1°C" else "42.1 °C"
                                    cpuCells.add(cpuTempStr to colorVal)
                                }
                                if (hasCpuLoad) {
                                    cpuCells.add("52%" to colorVal)
                                }
                                if (hasCpuFreq) {
                                    val freqStr = if (settings.singleLineOverlay) "1800MHz" else "1800 MHz"
                                    cpuCells.add(freqStr to colorVal)
                                }
                                appendPreviewRow("CPU", colorCpu, cpuCells, showTag = settings.showCpuLabel)
                            }

                            // 4. SoC row (only if SoC temp enabled)
                            if (hasSoc) {
                                newPreviewLine()
                                val socTempStr = if (settings.singleLineOverlay) "45.2°C" else "45.2 °C"
                                appendPreviewRow("SOC", colorSocTag, listOf(socTempStr to colorVal), showTag = settings.showSocLabel)
                            }

                            // 5. BAT row (only if battery temp, level, or power enabled)
                            if (hasBatt || hasBattLevel || hasBattPower) {
                                newPreviewLine()
                                val batCells = mutableListOf<Pair<String, Color>>()
                                if (hasBatt) batCells.add((if (settings.singleLineOverlay) "34.9°C" else "34.9 °C") to colorVal)
                                if (hasBattLevel) batCells.add((if (settings.singleLineOverlay) "85%" else "85 %") to colorVal)
                                if (hasBattPower) {
                                    val powerStr = if (settings.showBatteryCurrent) {
                                        if (settings.singleLineOverlay) "-2.4W (-600mA)" else "-2.4 W (-600 mA)"
                                    } else {
                                        if (settings.singleLineOverlay) "-2.4W" else "-2.4 W"
                                    }
                                    batCells.add(powerStr to colorVal)
                                }
                                appendPreviewRow("BAT", colorBat, batCells, customSpaceAfterTag = if (settings.singleLineOverlay) "\u00A0" else "     ", showTag = settings.showBatLabel)
                            }

                            // 6. RAM row (only if RAM overlay enabled)
                            if (hasRam) {
                                val availPreview = if (settings.ramUnit == RamUnit.MB) "1843 MB (45%)" else "1.8 GB (45%)"
                                val usedPreview = if (settings.ramUnit == RamUnit.MB) "2252 MB (55%)" else "2.2 GB (55%)"
                                val ramSpace = if (settings.singleLineOverlay) "\u00A0" else "   "
                                newPreviewLine()
                                if (settings.showAvailableRam && settings.showUsedRam) {
                                    if (settings.singleLineOverlay) {
                                        appendPreviewRow("RAM", colorRam, listOf(availPreview to colorVal, usedPreview to colorVal), separator = " | ", showTag = settings.showRamLabel)
                                    } else {
                                        appendPreviewRow("RAM", colorRam, listOf(availPreview to colorVal), customSpaceAfterTag = ramSpace, showTag = settings.showRamLabel)
                                        append(if (settings.showRamLabel) "\n          " else "\n")
                                        withStyle(SpanStyle(color = colorVal, fontWeight = FontWeight.Bold)) {
                                            append(usedPreview)
                                        }
                                    }
                                } else if (settings.showAvailableRam) {
                                    appendPreviewRow("RAM", colorRam, listOf(availPreview to colorVal), customSpaceAfterTag = ramSpace, showTag = settings.showRamLabel)
                                } else if (settings.showUsedRam) {
                                    appendPreviewRow("RAM", colorRam, listOf(usedPreview to colorVal), customSpaceAfterTag = ramSpace, showTag = settings.showRamLabel)
                                }
                            }

                            // 7. SWP row (only if swap enabled)
                            if (hasSwap) {
                                val swapPreview = if (settings.ramUnit == RamUnit.MB) "1024 MB (25%)" else "1.0 GB (25%)"
                                val swapSpace = if (settings.singleLineOverlay) "\u00A0" else "   "
                                newPreviewLine()
                                appendPreviewRow("SWP", colorSwap, listOf(swapPreview to colorVal), customSpaceAfterTag = swapSpace, showTag = settings.showSwapLabel)
                            }

                            // 8. FPS row (only shown if showFps)
                            if (settings.showFps) {
                                newPreviewLine()
                                val fpsCells = mutableListOf((if (settings.showFpsLabel) "60 FPS" else "60") to colorVal)
                                if (hasApi) {
                                    fpsCells.add("VK" to colorApi)
                                }
                                if (hasMs) {
                                    val msText = if (settings.showMsLabel) {
                                        if (settings.singleLineOverlay) "16.6ms" else "16.6 ms"
                                    } else {
                                        "16.6"
                                    }
                                    fpsCells.add(msText to colorVal)
                                }
                                appendPreviewRow("FPS", colorFps, fpsCells, showTag = settings.showFpsLabel)
                            }

                            if (length == 0) {
                                withStyle(SpanStyle(color = colorVal, fontWeight = FontWeight.Bold)) {
                                    append("--")
                                }
                            }
                        } else {
                            val labelColor = Color(0xFF00E5FF)
                            val valueColor = Color.White

                            if (settings.showFps) {
                                // === Line 1: Performance Group (FPS, Graphics API, Frame Time) ===
                                if (settings.showFpsLabel) {
                                    withStyle(SpanStyle(color = labelColor, fontWeight = FontWeight.Bold)) {
                                        append("FPS ")
                                    }
                                }
                                withStyle(SpanStyle(color = fpsValueColor, fontWeight = FontWeight.Bold)) {
                                    append("60")
                                }

                                if (hasApi) {
                                    withStyle(SpanStyle(color = Color.Gray)) { append("  |  ") }
                                    withStyle(SpanStyle(color = Color(0xFFFF5722), fontWeight = FontWeight.Bold)) {
                                        append("VK")
                                    }
                                }

                                if (hasMs) {
                                    withStyle(SpanStyle(color = Color.Gray)) { append("  |  ") }
                                    if (settings.showMsLabel) {
                                        withStyle(SpanStyle(color = labelColor, fontWeight = FontWeight.Bold)) {
                                            append("MS ")
                                        }
                                    }
                                    withStyle(SpanStyle(color = valueColor, fontWeight = FontWeight.Bold)) {
                                        append("16")
                                    }
                                }
                            }

                            // === Hardware / Thermals Group (CPU, GPU, SoC, Battery) ===
                            if (hasThermals) {
                                if (settings.showFps && useNextLine) {
                                    append("\n")
                                }
                                var isFirstThermalOnLine = if (settings.showFps) useNextLine else true
                                fun appendThermal(tag: String, value: String, showTag: Boolean = true) {
                                    if (!isFirstThermalOnLine) {
                                        withStyle(SpanStyle(color = Color.Gray)) { append("  |  ") }
                                    }
                                    if (showTag) {
                                        withStyle(SpanStyle(color = labelColor, fontWeight = FontWeight.Bold)) {
                                            append("$tag ")
                                        }
                                    }
                                    withStyle(SpanStyle(color = valueColor, fontWeight = FontWeight.Bold)) {
                                        append(value)
                                    }
                                    isFirstThermalOnLine = false
                                }

                                val tagSpace = if (settings.singleLineOverlay) "\u00A0" else " "
                                if (hasCpu || hasCpuLoad || hasCpuFreq) {
                                    val cpuParts = mutableListOf<String>()
                                    if (hasCpu) cpuParts.add("42.1°C")
                                    if (hasCpuLoad) cpuParts.add("52%")
                                    if (hasCpuFreq) cpuParts.add("1800MHz")
                                    val cpuDisplay = cpuParts.joinToString(tagSpace)
                                    appendThermal("CPU", cpuDisplay, settings.showCpuLabel)
                                }
                                if (hasGpu || hasGpuLoad) {
                                    val gpuDisplay = when {
                                        hasGpu && hasGpuLoad -> "38.5°C${tagSpace}45%"
                                        hasGpuLoad -> "45%"
                                        else -> "38.5°C"
                                    }
                                    appendThermal("GPU", gpuDisplay, settings.showGpuLabel)
                                }
                                if (hasNpu) appendThermal("NPU", "44.0°C", settings.showNpuLabel)
                                if (hasSoc) appendThermal("SOC", "45.2°C", settings.showSocLabel)
                                val powerPreview = if (settings.showBatteryCurrent) "-2.4W (-600mA)" else "-2.4W"
                                val powerSuffix = if (hasBattPower) " $powerPreview" else ""
                                if (hasBattBoth) {
                                    appendThermal("BAT", "38.5°C (85%)$powerSuffix", settings.showBatLabel)
                                } else if (hasBatt) {
                                    appendThermal("BATT", "38.5°C$powerSuffix", settings.showBatLabel)
                                } else if (hasBattLevel) {
                                    appendThermal("BAT", "85%$powerSuffix", settings.showBatLabel)
                                } else if (hasBattPower) {
                                    appendThermal("BAT", powerPreview, settings.showBatLabel)
                                }
                            }

                            // === Memory Group (RAM) ===
                            if (hasRam) {
                                if (length > 0) {
                                    if (settings.singleLineOverlay) {
                                        withStyle(SpanStyle(color = Color.Gray)) { append("  |  ") }
                                    } else {
                                        append("\n")
                                    }
                                }
                                val availPreview = if (settings.ramUnit == RamUnit.MB) "1843 MB (45%)" else "1.8 GB (45%)"
                                val usedPreview = if (settings.ramUnit == RamUnit.MB) "2252 MB (55%)" else "2.2 GB (55%)"

                                if (settings.showAvailableRam && settings.showUsedRam) {
                                    if (settings.singleLineOverlay) {
                                        if (settings.showRamLabel) {
                                            withStyle(SpanStyle(color = labelColor, fontWeight = FontWeight.Bold)) {
                                                append("RAM: ")
                                            }
                                        }
                                        withStyle(SpanStyle(color = valueColor, fontWeight = FontWeight.Bold)) {
                                            append(availPreview)
                                        }
                                        withStyle(SpanStyle(color = Color.Gray)) { append(" | ") }
                                        withStyle(SpanStyle(color = valueColor, fontWeight = FontWeight.Bold)) {
                                            append(usedPreview)
                                        }
                                    } else {
                                        if (settings.showRamLabel) {
                                            withStyle(SpanStyle(color = labelColor, fontWeight = FontWeight.Bold)) {
                                                append("RAM: ")
                                            }
                                        }
                                        withStyle(SpanStyle(color = valueColor, fontWeight = FontWeight.Bold)) {
                                            append(availPreview)
                                        }
                                        append(if (settings.showRamLabel) "\n           " else "\n")
                                        withStyle(SpanStyle(color = valueColor, fontWeight = FontWeight.Bold)) {
                                            append(usedPreview)
                                        }
                                    }
                                } else if (settings.showAvailableRam) {
                                    if (settings.showRamLabel) {
                                        withStyle(SpanStyle(color = labelColor, fontWeight = FontWeight.Bold)) {
                                            append("RAM: ")
                                        }
                                    }
                                    withStyle(SpanStyle(color = valueColor, fontWeight = FontWeight.Bold)) {
                                        append(availPreview)
                                    }
                                } else if (settings.showUsedRam) {
                                    if (settings.showRamLabel) {
                                        withStyle(SpanStyle(color = labelColor, fontWeight = FontWeight.Bold)) {
                                            append("RAM: ")
                                        }
                                    }
                                    withStyle(SpanStyle(color = valueColor, fontWeight = FontWeight.Bold)) {
                                        append(usedPreview)
                                    }
                                }
                            }

                            // === Swap Group (SWP) ===
                            if (hasSwap) {
                                if (length > 0) {
                                    if (settings.singleLineOverlay) {
                                        withStyle(SpanStyle(color = Color.Gray)) { append("  |  ") }
                                    } else {
                                        append("\n")
                                    }
                                }
                                val swapPreview = if (settings.ramUnit == RamUnit.MB) "1024 MB (25%)" else "1.0 GB (25%)"
                                val swapTagSpace = if (settings.singleLineOverlay) "\u00A0" else " "
                                if (settings.showSwapLabel) {
                                    withStyle(SpanStyle(color = labelColor, fontWeight = FontWeight.Bold)) {
                                        append("SWP:$swapTagSpace")
                                    }
                                }
                                withStyle(SpanStyle(color = valueColor, fontWeight = FontWeight.Bold)) {
                                    append(swapPreview)
                                }
                            }

                            if (length == 0) {
                                withStyle(SpanStyle(color = valueColor, fontWeight = FontWeight.Bold)) {
                                    append("--")
                                }
                            }
                        }
                    },
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Default,
                        fontSize = settings.textSizeSp.sp * 0.65f,
                        textAlign = if (isAfterburner && !settings.singleLineOverlay) TextAlign.Start else TextAlign.Center
                    )
                )
            }
        }
        }

        Spacer(Modifier.height(16.dp))

        // Reset Settings Button
        OutlinedButton(
            onClick = { showResetConfirm = true },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = MaterialTheme.colorScheme.error
            ),
            border = androidx.compose.foundation.BorderStroke(
                1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
            ),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(
                Icons.Default.Refresh,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.reset_settings_btn),
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Composable
fun InfoCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.25f)
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Info,
                    null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.how_it_works),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.how_it_works_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 18.sp
            )
        }
    }
}

@Composable
fun DeveloperCard() {
    val context = LocalContext.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(1.dp)
        ),
        border = androidx.compose.foundation.BorderStroke(
            1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    openExternalUrl(context, "https://romel-portfolio.vercel.app/")
                }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.about_dev),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.developer_role),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = stringResource(R.string.content_desc_portfolio),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun QuickAccessCard(
    settings: OverlaySettings,
    onToggleFloatingButton: (Boolean) -> Unit,
    onToggleAutoHideBubble: (Boolean) -> Unit,
    onBubbleAlphaChange: (Float) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = glassCardContainerColor(),
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        border = glassCardBorder()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Widgets,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.quick_access),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(Modifier.height(12.dp))

            // Floating Toggle Assistive Bubble Switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.floating_bubble),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        stringResource(R.string.floating_bubble_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = settings.floatingToggleEnabled,
                    onCheckedChange = onToggleFloatingButton
                )
            }

            AnimatedVisibility(visible = settings.floatingToggleEnabled) {
                Column {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.auto_hide_floating_bubble),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                stringResource(R.string.auto_hide_floating_bubble_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(
                            checked = settings.autoHideFloatingBubble,
                            onCheckedChange = onToggleAutoHideBubble
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.bubble_opacity),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.width(95.dp)
                        )
                        Slider(
                            value = settings.floatingBubbleAlpha,
                            onValueChange = onBubbleAlphaChange,
                            valueRange = 0.1f..1.0f,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "${(settings.floatingBubbleAlpha * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.width(36.dp),
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))

            // Quick Settings Panel Tile Guide
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Speed,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.quick_settings_tile),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.quick_settings_tile_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun CheckForUpdatesDialog(
    versionName: String,
    isUpdaterAvailable: Boolean,
    updateChannel: UpdateChannel,
    autoCheckUpdates: Boolean,
    updateCheckState: UpdateCheckState,
    onSelectChannel: (UpdateChannel) -> Unit,
    onToggleAutoCheck: (Boolean) -> Unit,
    onCheckNow: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var previewRelease by remember { mutableStateOf<com.rdevzph.fpsmeter.util.GitHubReleaseInfo?>(null) }

    previewRelease?.let { release ->
        ReleaseNotesDownloadDialog(
            release = release,
            onDownloadApk = { openExternalUrl(context, release.directApkUrl) },
            onViewOnGitHub = { openExternalUrl(context, release.htmlUrl) },
            onDismiss = { previewRelease = null }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = glassDialogContainerColor(),
        title = {
            ApplyDialogGlassBlur()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.SystemUpdate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.check_for_updates),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Live Update Checker Card (hidden on offline/F-Droid builds without INTERNET permission)
                if (isUpdaterAvailable) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(1.dp)
                        ),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = stringResource(R.string.updater_channel_title),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = UpdateChecker.installedVersionLabel(versionName),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = updateChannel == UpdateChannel.STABLE,
                                    onClick = { onSelectChannel(UpdateChannel.STABLE) },
                                    label = {
                                        Text(
                                            text = stringResource(R.string.updater_channel_stable),
                                            modifier = Modifier.fillMaxWidth(),
                                            textAlign = TextAlign.Center
                                        )
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                FilterChip(
                                    selected = updateChannel == UpdateChannel.DEV,
                                    onClick = { onSelectChannel(UpdateChannel.DEV) },
                                    label = {
                                        Text(
                                            text = stringResource(R.string.updater_channel_dev),
                                            modifier = Modifier.fillMaxWidth(),
                                            textAlign = TextAlign.Center
                                        )
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            when (updateCheckState) {
                                is UpdateCheckState.Idle -> {
                                    Text(
                                        text = stringResource(R.string.updater_idle_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                is UpdateCheckState.Checking -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp
                                        )
                                        Text(
                                            text = stringResource(R.string.updater_checking),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                is UpdateCheckState.UpToDate -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            tint = Color(0xFF4CAF50),
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.updater_up_to_date, updateCheckState.latestTag),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                                is UpdateCheckState.UpdateAvailable -> {
                                    val release = updateCheckState.release
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.NewReleases,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = stringResource(R.string.updater_available, release.tagName),
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        Column(
                                            modifier = Modifier.padding(start = 24.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            val typeLabel = if (release.isPrerelease) {
                                                stringResource(R.string.updater_prerelease_badge)
                                            } else {
                                                stringResource(R.string.updater_channel_stable)
                                            }
                                            Text(
                                                text = stringResource(R.string.updater_release_type, typeLabel),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            if (!release.publishedAt.isNullOrBlank()) {
                                                Text(
                                                    text = stringResource(R.string.updater_release_date, release.publishedAt),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        FilledTonalButton(
                                            onClick = { previewRelease = release },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Download,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(stringResource(R.string.updater_download_release, release.tagName))
                                        }
                                    }
                                }
                                is UpdateCheckState.Error -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ErrorOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = updateCheckState.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = stringResource(R.string.updater_auto_check),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Switch(
                                    checked = autoCheckUpdates,
                                    onCheckedChange = onToggleAutoCheck,
                                    modifier = Modifier.scale(0.8f)
                                )
                            }

                            OutlinedButton(
                                onClick = onCheckNow,
                                enabled = updateCheckState !is UpdateCheckState.Checking,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.updater_check_now))
                            }
                        }
                    }
                }

                // 1. GitHub Releases Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(1.dp)
                    ),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                openExternalUrl(context, "https://github.com/rdevz-ph/FPS-Meter-Android")
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_github),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = stringResource(R.string.check_for_updates),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = UpdateChecker.installedVersionLabel(versionName),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "github.com/rdevz-ph/FPS-Meter-Android",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // 2. Official Website Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(1.dp)
                    ),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                openExternalUrl(context, "https://rdevz-ph.github.io/FPS-Meter-Android/")
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Language,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.official_website),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.official_website_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // 3. Developer Card
                DeveloperCard()
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_dismiss))
            }
        }
    )
}

@Composable
private fun ReleaseNotesDownloadDialog(
    release: com.rdevzph.fpsmeter.util.GitHubReleaseInfo,
    onDownloadApk: () -> Unit,
    onViewOnGitHub: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = glassDialogContainerColor(),
        title = {
            ApplyDialogGlassBlur()
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.NewReleases,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "FPS Meter ${release.tagName}",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    IconButton(
                        onClick = onViewOnGitHub,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = stringResource(R.string.updater_view_on_github),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                val typeLabel = if (release.isPrerelease) {
                    stringResource(R.string.updater_prerelease_badge)
                } else {
                    stringResource(R.string.updater_channel_stable)
                }
                val metaLine = if (!release.publishedAt.isNullOrBlank()) {
                    "${stringResource(R.string.updater_release_type, typeLabel)}  •  ${stringResource(R.string.updater_release_date, release.publishedAt)}"
                } else {
                    stringResource(R.string.updater_release_type, typeLabel)
                }
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (release.whatsChanged.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.updater_whats_changed),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        release.whatsChanged.forEach { item ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "•",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = item,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                                    lineHeight = 18.sp
                                )
                            }
                        }
                    }
                }

                if (release.knownIssues.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.updater_known_issues),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        release.knownIssues.forEach { item ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "•",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = item,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                                    lineHeight = 18.sp
                                )
                            }
                        }
                    }
                }

                if (release.whatsChanged.isEmpty() && release.knownIssues.isEmpty()) {
                    Text(
                        text = stringResource(R.string.updater_no_notes_fallback),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_dismiss))
            }
        },
        confirmButton = {
            Button(
                onClick = onDownloadApk,
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.updater_direct_download_apk),
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    )
}


