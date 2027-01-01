/*
 * FPS Meter Android
 * Copyright (c) 2026 Romel Brosas (https://github.com/rdevz-ph/FPS-Meter-Android)
 * SPDX-License-Identifier: MIT
 */

package com.rdevzph.fpsmeter.viewmodel

import com.rdevzph.fpsmeter.R

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.view.Gravity
import android.view.accessibility.AccessibilityManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.rdevzph.fpsmeter.accessibility.FpsAccessibilityService
import com.rdevzph.fpsmeter.overlay.FpsOverlayService
import com.rdevzph.fpsmeter.model.FpsProvider
import com.rdevzph.fpsmeter.model.FpsSessionRecord
import com.rdevzph.fpsmeter.model.OverlayStyle
import com.rdevzph.fpsmeter.model.RamUnit
import com.rdevzph.fpsmeter.model.SurfaceFlingerMethod
import com.rdevzph.fpsmeter.recording.FpsRecordingManager
import com.rdevzph.fpsmeter.shizuku.ShizukuHelper
import com.rdevzph.fpsmeter.ui.theme.AppThemeSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import com.rdevzph.fpsmeter.util.ShellHelper
import com.rdevzph.fpsmeter.util.UpdateChannel
import com.rdevzph.fpsmeter.util.UpdateCheckState
import com.rdevzph.fpsmeter.util.UpdateChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class OverlaySettings(
    val color: Int = AUTO_COLOR,
    val textSizeSp: Float = 14f,
    val alpha: Float = 1.0f,
    val backgroundAlpha: Float = 0.8f,
    val posX: Int = 0,
    val posY: Int = 100,
    val showFps: Boolean = true,
    val showMs: Boolean = false,
    val showTemp: Boolean = false,
    val showSocTemp: Boolean = false,
    val showCpuTemp: Boolean = false,
    val showGpuTemp: Boolean = false,
    val showNpuTemp: Boolean = false,
    val showCpuLoad: Boolean = false,
    val showGpuLoad: Boolean = false,
    val showCpuFreq: Boolean = false,
    val gravity: Int = Gravity.TOP or Gravity.START,
    val floatingToggleEnabled: Boolean = false,
    val autoHideFloatingBubble: Boolean = false,
    val floatingBubbleAlpha: Float = 0.8f,
    val autoStartEnabled: Boolean = false,
    val autoStartPackages: Set<String> = emptySet(),
    val recordingPackages: Set<String> = emptySet(),
    val autoRecordAll: Boolean = false,
    val fpsProvider: FpsProvider = FpsProvider.CHOREOGRAPHER,
    val surfaceFlingerMethod: SurfaceFlingerMethod = SurfaceFlingerMethod.LATENCY,
    val showGraphicsApi: Boolean = true,
    val showBatteryLevel: Boolean = false,
    val showBatteryPower: Boolean = false,
    val showBatteryCurrent: Boolean = true,
    val showRam: Boolean = false,
    val showAvailableRam: Boolean = true,
    val showUsedRam: Boolean = true,
    val showSwap: Boolean = false,
    val ramUnit: RamUnit = RamUnit.GB,
    val singleLineOverlay: Boolean = false,
    val overlayStyle: OverlayStyle = OverlayStyle.DEFAULT,
    val showSocName: Boolean = true,
    val showChartLoadRings: Boolean = false,
    val showFpsLabel: Boolean = true,
    val showMsLabel: Boolean = true,
    val showCpuLabel: Boolean = true,
    val showGpuLabel: Boolean = true,
    val showNpuLabel: Boolean = true,
    val showSocLabel: Boolean = true,
    val showBatLabel: Boolean = true,
    val showRamLabel: Boolean = true,
    val showSwapLabel: Boolean = true,
    val recordBatteryTemp: Boolean = true,
    val recordCpuTemp: Boolean = true,
    val recordGpuTemp: Boolean = true,
    val recordPower: Boolean = true,
    val recordCpuLoad: Boolean = true,
    val recordGpuLoad: Boolean = true,
    val chartShowFps: Boolean = true,
    val chartShowBatteryTemp: Boolean = true,
    val chartShowCpuTemp: Boolean = true,
    val chartShowGpuTemp: Boolean = true,
    val chartShowPower: Boolean = true,
    val chartShowCpuLoad: Boolean = true,
    val chartShowGpuLoad: Boolean = true,
    val chartShowFrameTime: Boolean = true,
    val startOnBoot: Boolean = false,
    val useRoot: Boolean = false,
    val updateChannel: UpdateChannel = UpdateChannel.STABLE,
    val autoCheckUpdates: Boolean = true
) {
    companion object {
        const val AUTO_COLOR = 0 // Sentinel value for automatic coloring

        private const val PREFS_NAME = "overlay_settings_prefs"
        private const val KEY_COLOR = "color"
        private const val KEY_TEXT_SIZE = "text_size"
        private const val KEY_ALPHA = "alpha"
        private const val KEY_BACKGROUND_ALPHA = "background_alpha"
        private const val KEY_POS_X = "pos_x"
        private const val KEY_POS_Y = "pos_y"
        private const val KEY_SHOW_FPS = "show_fps"
        private const val KEY_SHOW_MS = "show_ms"
        private const val KEY_SHOW_TEMP = "show_temp"
        private const val KEY_SHOW_SOC_TEMP = "show_soc_temp"
        private const val KEY_SHOW_CPU_TEMP = "show_cpu_temp"
        private const val KEY_SHOW_GPU_TEMP = "show_gpu_temp"
        private const val KEY_SHOW_NPU_TEMP = "show_npu_temp"
        private const val KEY_SHOW_CPU_LOAD = "show_cpu_load"
        private const val KEY_SHOW_GPU_LOAD = "show_gpu_load"
        private const val KEY_SHOW_CPU_FREQ = "show_cpu_freq"
        private const val KEY_GRAVITY = "gravity"
        private const val KEY_FLOATING_TOGGLE = "floating_toggle"
        private const val KEY_AUTO_HIDE_FLOATING_BUBBLE = "auto_hide_floating_bubble"
        private const val KEY_FLOATING_BUBBLE_ALPHA = "floating_bubble_alpha"
        private const val KEY_AUTO_START = "auto_start"
        private const val KEY_AUTO_PACKAGES = "auto_packages"
        private const val KEY_RECORDING_PACKAGES = "recording_packages"
        private const val KEY_AUTO_RECORD_ALL = "auto_record_all"
        private const val KEY_FPS_PROVIDER = "fps_provider"
        private const val KEY_SURFACE_FLINGER_METHOD = "surface_flinger_method"
        private const val KEY_SHOW_GRAPHICS_API = "show_graphics_api"
        private const val KEY_SHOW_BATTERY_LEVEL = "show_battery_level"
        private const val KEY_SHOW_BATTERY_POWER = "show_battery_power"
        private const val KEY_SHOW_BATTERY_CURRENT = "show_battery_current"
        private const val KEY_SHOW_RAM = "show_ram"
        private const val KEY_SHOW_AVAILABLE_RAM = "show_available_ram"
        private const val KEY_SHOW_USED_RAM = "show_used_ram"
        private const val KEY_SHOW_SWAP = "show_swap"
        private const val KEY_RAM_UNIT = "ram_unit"
        private const val KEY_SINGLE_LINE_OVERLAY = "single_line_overlay"
        private const val KEY_SHOW_FPS_LABEL = "show_fps_label"
        private const val KEY_SHOW_MS_LABEL = "show_ms_label"
        private const val KEY_SHOW_CPU_LABEL = "show_cpu_label"
        private const val KEY_SHOW_GPU_LABEL = "show_gpu_label"
        private const val KEY_SHOW_NPU_LABEL = "show_npu_label"
        private const val KEY_SHOW_SOC_LABEL = "show_soc_label"
        private const val KEY_SHOW_BAT_LABEL = "show_bat_label"
        private const val KEY_SHOW_RAM_LABEL = "show_ram_label"
        private const val KEY_SHOW_SWAP_LABEL = "show_swap_label"
        private const val KEY_RECORD_BAT_TEMP = "record_bat_temp"
        private const val KEY_RECORD_CPU_TEMP = "record_cpu_temp"
        private const val KEY_RECORD_GPU_TEMP = "record_gpu_temp"
        private const val KEY_RECORD_POWER = "record_power"
        private const val KEY_RECORD_CPU_LOAD = "record_cpu_load"
        private const val KEY_RECORD_GPU_LOAD = "record_gpu_load"
        private const val KEY_CHART_SHOW_FPS = "chart_show_fps"
        private const val KEY_CHART_SHOW_BAT_TEMP = "chart_show_bat_temp"
        private const val KEY_CHART_SHOW_CPU_TEMP = "chart_show_cpu_temp"
        private const val KEY_CHART_SHOW_GPU_TEMP = "chart_show_gpu_temp"
        private const val KEY_CHART_SHOW_POWER = "chart_show_power"
        private const val KEY_CHART_SHOW_CPU_LOAD = "chart_show_cpu_load"
        private const val KEY_CHART_SHOW_GPU_LOAD = "chart_show_gpu_load"
        private const val KEY_CHART_SHOW_FRAME_TIME = "chart_show_frame_time"
        private const val KEY_OVERLAY_STYLE = "overlay_style"
        private const val KEY_SHOW_SOC_NAME = "show_soc_name"
        private const val KEY_SHOW_CHART_LOAD_RINGS = "show_chart_load_rings"
        private const val KEY_START_ON_BOOT = "start_on_boot"
        private const val KEY_USE_ROOT = "use_root"
        private const val KEY_UPDATE_CHANNEL = "update_channel"
        private const val KEY_AUTO_CHECK_UPDATES = "auto_check_updates"

        fun load(context: Context): OverlaySettings {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val defaultSettings = OverlaySettings()
            return OverlaySettings(
                color = prefs.getInt(KEY_COLOR, defaultSettings.color),
                textSizeSp = prefs.getFloat(KEY_TEXT_SIZE, defaultSettings.textSizeSp),
                alpha = prefs.getFloat(KEY_ALPHA, defaultSettings.alpha),
                backgroundAlpha = prefs.getFloat(KEY_BACKGROUND_ALPHA, defaultSettings.backgroundAlpha),
                posX = prefs.getInt(KEY_POS_X, defaultSettings.posX),
                posY = prefs.getInt(KEY_POS_Y, defaultSettings.posY),
                showFps = prefs.getBoolean(KEY_SHOW_FPS, defaultSettings.showFps),
                showMs = prefs.getBoolean(KEY_SHOW_MS, defaultSettings.showMs),
                showTemp = prefs.getBoolean(KEY_SHOW_TEMP, defaultSettings.showTemp),
                showSocTemp = prefs.getBoolean(KEY_SHOW_SOC_TEMP, defaultSettings.showSocTemp),
                showCpuTemp = prefs.getBoolean(KEY_SHOW_CPU_TEMP, defaultSettings.showCpuTemp),
                showGpuTemp = prefs.getBoolean(KEY_SHOW_GPU_TEMP, defaultSettings.showGpuTemp),
                showNpuTemp = prefs.getBoolean(KEY_SHOW_NPU_TEMP, defaultSettings.showNpuTemp),
                showCpuLoad = prefs.getBoolean(KEY_SHOW_CPU_LOAD, defaultSettings.showCpuLoad),
                showGpuLoad = prefs.getBoolean(KEY_SHOW_GPU_LOAD, defaultSettings.showGpuLoad),
                showCpuFreq = prefs.getBoolean(KEY_SHOW_CPU_FREQ, defaultSettings.showCpuFreq),
                gravity = prefs.getInt(KEY_GRAVITY, defaultSettings.gravity),
                floatingToggleEnabled = prefs.getBoolean(KEY_FLOATING_TOGGLE, defaultSettings.floatingToggleEnabled),
                autoHideFloatingBubble = prefs.getBoolean(KEY_AUTO_HIDE_FLOATING_BUBBLE, defaultSettings.autoHideFloatingBubble),
                floatingBubbleAlpha = prefs.getFloat(KEY_FLOATING_BUBBLE_ALPHA, defaultSettings.floatingBubbleAlpha),
                autoStartEnabled = prefs.getBoolean(KEY_AUTO_START, defaultSettings.autoStartEnabled),
                autoStartPackages = prefs.getStringSet(KEY_AUTO_PACKAGES, defaultSettings.autoStartPackages) ?: emptySet(),
                recordingPackages = prefs.getStringSet(KEY_RECORDING_PACKAGES, defaultSettings.recordingPackages) ?: emptySet(),
                autoRecordAll = prefs.getBoolean(KEY_AUTO_RECORD_ALL, defaultSettings.autoRecordAll),
                fpsProvider = FpsProvider.fromString(prefs.getString(KEY_FPS_PROVIDER, defaultSettings.fpsProvider.name)),
                surfaceFlingerMethod = SurfaceFlingerMethod.fromString(prefs.getString(KEY_SURFACE_FLINGER_METHOD, defaultSettings.surfaceFlingerMethod.name)),
                showGraphicsApi = prefs.getBoolean(KEY_SHOW_GRAPHICS_API, defaultSettings.showGraphicsApi),
                showBatteryLevel = prefs.getBoolean(KEY_SHOW_BATTERY_LEVEL, defaultSettings.showBatteryLevel),
                showBatteryPower = prefs.getBoolean(KEY_SHOW_BATTERY_POWER, defaultSettings.showBatteryPower),
                showBatteryCurrent = prefs.getBoolean(KEY_SHOW_BATTERY_CURRENT, defaultSettings.showBatteryCurrent),
                showRam = prefs.getBoolean(KEY_SHOW_RAM, defaultSettings.showRam),
                showAvailableRam = prefs.getBoolean(KEY_SHOW_AVAILABLE_RAM, defaultSettings.showAvailableRam),
                showUsedRam = prefs.getBoolean(KEY_SHOW_USED_RAM, defaultSettings.showUsedRam),
                showSwap = prefs.getBoolean(KEY_SHOW_SWAP, defaultSettings.showSwap),
                ramUnit = RamUnit.fromString(prefs.getString(KEY_RAM_UNIT, defaultSettings.ramUnit.name)),
                singleLineOverlay = prefs.getBoolean(KEY_SINGLE_LINE_OVERLAY, defaultSettings.singleLineOverlay),
                overlayStyle = OverlayStyle.fromString(prefs.getString(KEY_OVERLAY_STYLE, defaultSettings.overlayStyle.name)),
                showSocName = prefs.getBoolean(KEY_SHOW_SOC_NAME, defaultSettings.showSocName),
                showChartLoadRings = prefs.getBoolean(KEY_SHOW_CHART_LOAD_RINGS, defaultSettings.showChartLoadRings),
                showFpsLabel = prefs.getBoolean(KEY_SHOW_FPS_LABEL, defaultSettings.showFpsLabel),
                showMsLabel = prefs.getBoolean(KEY_SHOW_MS_LABEL, defaultSettings.showMsLabel),
                showCpuLabel = prefs.getBoolean(KEY_SHOW_CPU_LABEL, defaultSettings.showCpuLabel),
                showGpuLabel = prefs.getBoolean(KEY_SHOW_GPU_LABEL, defaultSettings.showGpuLabel),
                showNpuLabel = prefs.getBoolean(KEY_SHOW_NPU_LABEL, defaultSettings.showNpuLabel),
                showSocLabel = prefs.getBoolean(KEY_SHOW_SOC_LABEL, defaultSettings.showSocLabel),
                showBatLabel = prefs.getBoolean(KEY_SHOW_BAT_LABEL, defaultSettings.showBatLabel),
                showRamLabel = prefs.getBoolean(KEY_SHOW_RAM_LABEL, defaultSettings.showRamLabel),
                showSwapLabel = prefs.getBoolean(KEY_SHOW_SWAP_LABEL, defaultSettings.showSwapLabel),
                recordBatteryTemp = prefs.getBoolean(KEY_RECORD_BAT_TEMP, defaultSettings.recordBatteryTemp),
                recordCpuTemp = prefs.getBoolean(KEY_RECORD_CPU_TEMP, defaultSettings.recordCpuTemp),
                recordGpuTemp = prefs.getBoolean(KEY_RECORD_GPU_TEMP, defaultSettings.recordGpuTemp),
                recordPower = prefs.getBoolean(KEY_RECORD_POWER, defaultSettings.recordPower),
                recordCpuLoad = prefs.getBoolean(KEY_RECORD_CPU_LOAD, defaultSettings.recordCpuLoad),
                recordGpuLoad = prefs.getBoolean(KEY_RECORD_GPU_LOAD, defaultSettings.recordGpuLoad),
                chartShowFps = prefs.getBoolean(KEY_CHART_SHOW_FPS, defaultSettings.chartShowFps),
                chartShowBatteryTemp = prefs.getBoolean(KEY_CHART_SHOW_BAT_TEMP, defaultSettings.chartShowBatteryTemp),
                chartShowCpuTemp = prefs.getBoolean(KEY_CHART_SHOW_CPU_TEMP, defaultSettings.chartShowCpuTemp),
                chartShowGpuTemp = prefs.getBoolean(KEY_CHART_SHOW_GPU_TEMP, defaultSettings.chartShowGpuTemp),
                chartShowPower = prefs.getBoolean(KEY_CHART_SHOW_POWER, defaultSettings.chartShowPower),
                chartShowCpuLoad = prefs.getBoolean(KEY_CHART_SHOW_CPU_LOAD, defaultSettings.chartShowCpuLoad),
                chartShowGpuLoad = prefs.getBoolean(KEY_CHART_SHOW_GPU_LOAD, defaultSettings.chartShowGpuLoad),
                chartShowFrameTime = prefs.getBoolean(KEY_CHART_SHOW_FRAME_TIME, defaultSettings.chartShowFrameTime),
                startOnBoot = prefs.getBoolean(KEY_START_ON_BOOT, defaultSettings.startOnBoot),
                useRoot = prefs.getBoolean(KEY_USE_ROOT, defaultSettings.useRoot),
                updateChannel = UpdateChannel.fromPrefValue(prefs.getString(KEY_UPDATE_CHANNEL, defaultSettings.updateChannel.prefValue)),
                autoCheckUpdates = prefs.getBoolean(KEY_AUTO_CHECK_UPDATES, defaultSettings.autoCheckUpdates)
            )
        }

        fun save(context: Context, settings: OverlaySettings) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().apply {
                putInt(KEY_COLOR, settings.color)
                putFloat(KEY_TEXT_SIZE, settings.textSizeSp)
                putFloat(KEY_ALPHA, settings.alpha)
                putFloat(KEY_BACKGROUND_ALPHA, settings.backgroundAlpha)
                putInt(KEY_POS_X, settings.posX)
                putInt(KEY_POS_Y, settings.posY)
                putBoolean(KEY_SHOW_FPS, settings.showFps)
                putBoolean(KEY_SHOW_MS, settings.showMs)
                putBoolean(KEY_SHOW_TEMP, settings.showTemp)
                putBoolean(KEY_SHOW_SOC_TEMP, settings.showSocTemp)
                putBoolean(KEY_SHOW_CPU_TEMP, settings.showCpuTemp)
                putBoolean(KEY_SHOW_GPU_TEMP, settings.showGpuTemp)
                putBoolean(KEY_SHOW_NPU_TEMP, settings.showNpuTemp)
                putBoolean(KEY_SHOW_CPU_LOAD, settings.showCpuLoad)
                putBoolean(KEY_SHOW_GPU_LOAD, settings.showGpuLoad)
                putBoolean(KEY_SHOW_CPU_FREQ, settings.showCpuFreq)
                putInt(KEY_GRAVITY, settings.gravity)
                putBoolean(KEY_FLOATING_TOGGLE, settings.floatingToggleEnabled)
                putBoolean(KEY_AUTO_HIDE_FLOATING_BUBBLE, settings.autoHideFloatingBubble)
                putFloat(KEY_FLOATING_BUBBLE_ALPHA, settings.floatingBubbleAlpha)
                putBoolean(KEY_AUTO_START, settings.autoStartEnabled)
                putStringSet(KEY_AUTO_PACKAGES, settings.autoStartPackages)
                putStringSet(KEY_RECORDING_PACKAGES, settings.recordingPackages)
                putBoolean(KEY_AUTO_RECORD_ALL, settings.autoRecordAll)
                putString(KEY_FPS_PROVIDER, settings.fpsProvider.name)
                putString(KEY_SURFACE_FLINGER_METHOD, settings.surfaceFlingerMethod.name)
                putBoolean(KEY_SHOW_GRAPHICS_API, settings.showGraphicsApi)
                putBoolean(KEY_SHOW_BATTERY_LEVEL, settings.showBatteryLevel)
                putBoolean(KEY_SHOW_BATTERY_POWER, settings.showBatteryPower)
                putBoolean(KEY_SHOW_BATTERY_CURRENT, settings.showBatteryCurrent)
                putBoolean(KEY_SHOW_RAM, settings.showRam)
                putBoolean(KEY_SHOW_AVAILABLE_RAM, settings.showAvailableRam)
                putBoolean(KEY_SHOW_USED_RAM, settings.showUsedRam)
                putBoolean(KEY_SHOW_SWAP, settings.showSwap)
                putString(KEY_RAM_UNIT, settings.ramUnit.name)
                putBoolean(KEY_SINGLE_LINE_OVERLAY, settings.singleLineOverlay)
                putString(KEY_OVERLAY_STYLE, settings.overlayStyle.name)
                putBoolean(KEY_SHOW_SOC_NAME, settings.showSocName)
                putBoolean(KEY_SHOW_CHART_LOAD_RINGS, settings.showChartLoadRings)
                putBoolean(KEY_SHOW_FPS_LABEL, settings.showFpsLabel)
                putBoolean(KEY_SHOW_MS_LABEL, settings.showMsLabel)
                putBoolean(KEY_SHOW_CPU_LABEL, settings.showCpuLabel)
                putBoolean(KEY_SHOW_GPU_LABEL, settings.showGpuLabel)
                putBoolean(KEY_SHOW_NPU_LABEL, settings.showNpuLabel)
                putBoolean(KEY_SHOW_SOC_LABEL, settings.showSocLabel)
                putBoolean(KEY_SHOW_BAT_LABEL, settings.showBatLabel)
                putBoolean(KEY_SHOW_RAM_LABEL, settings.showRamLabel)
                putBoolean(KEY_SHOW_SWAP_LABEL, settings.showSwapLabel)
                putBoolean(KEY_RECORD_BAT_TEMP, settings.recordBatteryTemp)
                putBoolean(KEY_RECORD_CPU_TEMP, settings.recordCpuTemp)
                putBoolean(KEY_RECORD_GPU_TEMP, settings.recordGpuTemp)
                putBoolean(KEY_RECORD_POWER, settings.recordPower)
                putBoolean(KEY_RECORD_CPU_LOAD, settings.recordCpuLoad)
                putBoolean(KEY_RECORD_GPU_LOAD, settings.recordGpuLoad)
                putBoolean(KEY_CHART_SHOW_FPS, settings.chartShowFps)
                putBoolean(KEY_CHART_SHOW_BAT_TEMP, settings.chartShowBatteryTemp)
                putBoolean(KEY_CHART_SHOW_CPU_TEMP, settings.chartShowCpuTemp)
                putBoolean(KEY_CHART_SHOW_GPU_TEMP, settings.chartShowGpuTemp)
                putBoolean(KEY_CHART_SHOW_POWER, settings.chartShowPower)
                putBoolean(KEY_CHART_SHOW_CPU_LOAD, settings.chartShowCpuLoad)
                putBoolean(KEY_CHART_SHOW_GPU_LOAD, settings.chartShowGpuLoad)
                putBoolean(KEY_CHART_SHOW_FRAME_TIME, settings.chartShowFrameTime)
                putBoolean(KEY_START_ON_BOOT, settings.startOnBoot)
                putBoolean(KEY_USE_ROOT, settings.useRoot)
                putString(KEY_UPDATE_CHANNEL, settings.updateChannel.prefValue)
                putBoolean(KEY_AUTO_CHECK_UPDATES, settings.autoCheckUpdates)
                apply()
            }
        }
    }
}

class FpsViewModel(
    private val packageManager: PackageManager,
    private val context: Context
) : ViewModel() {

    private val shizukuHelper = ShizukuHelper()

    val shizukuAvailable: StateFlow<Boolean> = shizukuHelper.shizukuAvailable
    val shizukuPermissionGranted: StateFlow<Boolean> = shizukuHelper.shizukuPermissionGranted

    val isRootAvailable: StateFlow<Boolean> = ShellHelper.isRootAvailable
    val isRootGranted: StateFlow<Boolean> = ShellHelper.isRootGranted

    private val _overlayPermissionGranted = MutableStateFlow(false)
    val overlayPermissionGranted: StateFlow<Boolean> = _overlayPermissionGranted.asStateFlow()

    private val _batteryOptimizationIgnored = MutableStateFlow(false)
    val batteryOptimizationIgnored: StateFlow<Boolean> = _batteryOptimizationIgnored.asStateFlow()

    private val _notificationPermissionGranted = MutableStateFlow(true)
    val notificationPermissionGranted: StateFlow<Boolean> = _notificationPermissionGranted.asStateFlow()

    private val _isOverlayRunning = MutableStateFlow(FpsOverlayService.isRunning)
    val isOverlayRunning: StateFlow<Boolean> = _isOverlayRunning.asStateFlow()

    private val _settings = MutableStateFlow(OverlaySettings.load(context))
    val settings: StateFlow<OverlaySettings> = _settings.asStateFlow()

    private val _themeSettings = MutableStateFlow(AppThemeSettings.load(context))
    val themeSettings: StateFlow<AppThemeSettings> = _themeSettings.asStateFlow()

    private val _statusMessage = MutableStateFlow("")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    private val _sessions = MutableStateFlow<List<FpsSessionRecord>>(emptyList())
    val sessions: StateFlow<List<FpsSessionRecord>> = _sessions.asStateFlow()

    private val _updateCheckState = MutableStateFlow<UpdateCheckState>(UpdateCheckState.Idle)
    val updateCheckState: StateFlow<UpdateCheckState> = _updateCheckState.asStateFlow()

    fun checkForUpdates(
        currentVersion: String,
        channel: UpdateChannel = _settings.value.updateChannel
    ) {
        if (!UpdateChecker.isUpdaterAvailable(context)) return
        if (_updateCheckState.value is UpdateCheckState.Checking) return
        _updateCheckState.value = UpdateCheckState.Checking
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                UpdateChecker.checkForUpdate(context, currentVersion, channel)
            }
            _updateCheckState.value = result
            if (result is UpdateCheckState.UpdateAvailable) {
                UpdateChecker.notifyUpdateAvailable(context, result.release)
            }
        }
    }

    fun setUpdateChannel(channel: UpdateChannel, currentVersion: String) {
        updateSettings(_settings.value.copy(updateChannel = channel))
        if (UpdateChecker.isUpdaterAvailable(context)) {
            _updateCheckState.value = UpdateCheckState.Idle
            checkForUpdates(currentVersion, channel)
        }
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        updateSettings(_settings.value.copy(autoCheckUpdates = enabled))
    }

    init {
        FpsAccessibilityService.onServiceStateChanged = { running ->
            if (running) {
                _accessibilityEnabled.value = true
                _accessibilityMalfunctioning.value = false
            } else {
                checkAccessibilityService(context)
            }
        }
        shizukuHelper.updateAvailability(packageManager)
        ShellHelper.checkSuBinaryAvailable()
        if (_settings.value.useRoot) {
            viewModelScope.launch {
                ShellHelper.checkOrRequestRootAccess(requestPrompt = false)
            }
        }
        refreshSessions()
    }

    fun refreshStatus() {
        _isOverlayRunning.value = FpsOverlayService.isRunning
        shizukuHelper.updateAvailability(packageManager)
        ShellHelper.checkSuBinaryAvailable()
        if (_settings.value.useRoot) {
            viewModelScope.launch {
                ShellHelper.checkOrRequestRootAccess(requestPrompt = false)
            }
        }
        _settings.value = OverlaySettings.load(context)
        _themeSettings.value = AppThemeSettings.load(context)
        checkOverlayPermission(context)
        checkBatteryOptimization(context)
        checkNotificationPermission(context)
        checkAccessibilityService(context)
        refreshSessions()
    }

    fun refreshSessions() {
        _sessions.value = FpsRecordingManager.getSessions(context)
    }

    fun checkOverlayPermission(context: Context): Boolean {
        val granted = Settings.canDrawOverlays(context)
        _overlayPermissionGranted.value = granted
        return granted
    }

    fun checkBatteryOptimization(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val ignored = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
        _batteryOptimizationIgnored.value = ignored
        return ignored
    }

    fun checkNotificationPermission(context: Context): Boolean {
        val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        _notificationPermissionGranted.value = granted
        return granted
    }

    fun toggleUseRoot(enabled: Boolean, onResult: ((Boolean) -> Unit)? = null) {
        viewModelScope.launch {
            if (enabled) {
                val granted = ShellHelper.checkOrRequestRootAccess(requestPrompt = true)
                if (granted) {
                    val updated = _settings.value.copy(useRoot = true)
                    updateSettings(updated)
                    onResult?.invoke(true)
                } else {
                    val updated = _settings.value.copy(useRoot = false)
                    updateSettings(updated)
                    _statusMessage.value = context.getString(R.string.root_unavailable_warning)
                    onResult?.invoke(false)
                }
            } else {
                val updated = _settings.value.copy(useRoot = false)
                updateSettings(updated)
                onResult?.invoke(true)
            }
        }
    }

    /**
     * Grant SYSTEM_ALERT_WINDOW via Shizuku or Root (appops set <pkg> SYSTEM_ALERT_WINDOW allow)
     */
    fun grantOverlayViaShizuku(context: Context) {
        val useRoot = _settings.value.useRoot
        if (!useRoot && (!shizukuHelper.shizukuAvailable.value || !shizukuHelper.shizukuPermissionGranted.value)) {
            _statusMessage.value = context.getString(R.string.shizuku_not_ready)
            return
        }
        viewModelScope.launch {
            try {
                val pkg = context.packageName
                val exit = if (useRoot) {
                    val process = Runtime.getRuntime().exec(arrayOf("su", "-c", "appops set $pkg SYSTEM_ALERT_WINDOW allow"))
                    process.waitFor()
                } else {
                    val process = rikka.shizuku.Shizuku.newProcess(
                        arrayOf("appops", "set", pkg, "SYSTEM_ALERT_WINDOW", "allow"),
                        null, null
                    )
                    process.waitFor()
                }
                if (exit == 0) {
                    _overlayPermissionGranted.value = Settings.canDrawOverlays(context)
                    _statusMessage.value = if (_overlayPermissionGranted.value)
                        context.getString(R.string.overlay_permission_granted) else context.getString(R.string.overlay_granted_recheck_failed)
                } else {
                    _statusMessage.value = context.getString(R.string.shell_command_failed, exit)
                }
            } catch (e: Exception) {
                _statusMessage.value = context.getString(
                    if (useRoot) R.string.root_error else R.string.shizuku_error,
                    e.message
                )
            }
        }
    }

    data class AppInfo(
        val packageName: String,
        val appName: String,
        val isSystemApp: Boolean = false
    )

    private val _installedApps = MutableStateFlow<List<AppInfo>>(emptyList())
    val installedApps: StateFlow<List<AppInfo>> = _installedApps.asStateFlow()

    private val _isLoadingApps = MutableStateFlow(false)
    val isLoadingApps: StateFlow<Boolean> = _isLoadingApps.asStateFlow()

    private val _accessibilityEnabled = MutableStateFlow(false)
    val accessibilityEnabled: StateFlow<Boolean> = _accessibilityEnabled.asStateFlow()

    private val _accessibilityMalfunctioning = MutableStateFlow(false)
    val accessibilityMalfunctioning: StateFlow<Boolean> = _accessibilityMalfunctioning.asStateFlow()

    fun dismissAccessibilityMalfunction() {
        _accessibilityMalfunctioning.value = false
    }

    fun forceStopAndResetViaShizuku(context: Context) {
        val current = _settings.value
        updateSettings(current.copy(autoStartEnabled = false))

        val useRoot = current.useRoot
        if (!useRoot && (!shizukuHelper.shizukuAvailable.value || !shizukuHelper.shizukuPermissionGranted.value)) {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            )
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return
        }

        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val svc = "${context.packageName}/${FpsAccessibilityService::class.java.name}"
            val script = """
                SVC="$svc"
                CUR=${'$'}(settings get secure enabled_accessibility_services)
                TMP=${'$'}(echo "${'$'}CUR" | tr ':' '\n' | grep -v "${'$'}SVC" | paste -sd:)
                settings put secure enabled_accessibility_services "${'$'}TMP"
                am force-stop ${context.packageName}
            """.trimIndent()

            try {
                if (useRoot) {
                    val p = Runtime.getRuntime().exec(arrayOf("su", "-c", script))
                    p.waitFor()
                } else {
                    rikka.shizuku.Shizuku.newProcess(
                        arrayOf("sh", "-c", script),
                        null, null
                    )
                }
            } catch (e: Exception) {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}")
                )
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }
        }
    }

    fun enableAccessibilityViaShizuku(context: Context, onComplete: ((Boolean) -> Unit)? = null) =
        restartAccessibilityViaShizuku(context, isEnabling = true, onComplete = onComplete)

    fun disableAccessibilityViaShizuku(context: Context, onComplete: ((Boolean) -> Unit)? = null) {
        val useRoot = _settings.value.useRoot
        if (!useRoot && (!shizukuHelper.shizukuAvailable.value || !shizukuHelper.shizukuPermissionGranted.value)) {
            onComplete?.invoke(false)
            return
        }

        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val svc = "${context.packageName}/${FpsAccessibilityService::class.java.name}"
            val script = """
                SVC="$svc"
                CUR=${'$'}(settings get secure enabled_accessibility_services)
                TMP=${'$'}(echo "${'$'}CUR" | tr ':' '\n' | grep -v "${'$'}SVC" | grep -v '^${'$'}' | paste -sd:)
                if [ -z "${'$'}TMP" ] || [ "${'$'}TMP" = "null" ]; then
                    settings put secure enabled_accessibility_services ""
                    settings put secure accessibility_enabled 0
                else
                    settings put secure enabled_accessibility_services "${'$'}TMP"
                fi
            """.trimIndent()

            try {
                val exitCode = if (useRoot) {
                    val process = Runtime.getRuntime().exec(arrayOf("su", "-c", script))
                    process.waitFor()
                } else {
                    val process = rikka.shizuku.Shizuku.newProcess(
                        arrayOf("sh", "-c", script),
                        null, null
                    )
                    process.waitFor()
                }
                kotlinx.coroutines.delay(400)
                FpsAccessibilityService.isServiceRunning = false
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    checkAccessibilityService(context)
                    if (exitCode == 0) {
                        _statusMessage.value = context.getString(R.string.accessibility_disable_success)
                    }
                    onComplete?.invoke(exitCode == 0)
                }
            } catch (e: Exception) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    checkAccessibilityService(context)
                    onComplete?.invoke(false)
                }
            }
        }
    }

    fun restartAccessibilityViaShizuku(
        context: Context,
        isEnabling: Boolean = false,
        onComplete: ((Boolean) -> Unit)? = null
    ) {
        val useRoot = _settings.value.useRoot
        if (!useRoot && (!shizukuHelper.shizukuAvailable.value || !shizukuHelper.shizukuPermissionGranted.value)) {
            _statusMessage.value = context.getString(R.string.shizuku_not_ready)
            onComplete?.invoke(false)
            return
        }

        val isRestart = !isEnabling
        _statusMessage.value = if (isRestart) {
            context.getString(R.string.accessibility_restarting)
        } else {
            context.getString(R.string.accessibility_starting)
        }

        // 1. Immediately toggle auto-start setting off
        val current = _settings.value
        updateSettings(current.copy(autoStartEnabled = false))

        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val svc = "${context.packageName}/${FpsAccessibilityService::class.java.name}"
            val script = """
                SVC="$svc"
                CUR=${'$'}(settings get secure enabled_accessibility_services)
                TMP=${'$'}(echo "${'$'}CUR" | tr ':' '\n' | grep -v "${'$'}SVC" | paste -sd:)
                settings put secure enabled_accessibility_services "${'$'}TMP"
                settings put secure accessibility_enabled 0
                sleep 1
                if [ -z "${'$'}TMP" ] || [ "${'$'}TMP" = "null" ]; then
                    settings put secure enabled_accessibility_services "${'$'}SVC"
                else
                    settings put secure enabled_accessibility_services "${'$'}TMP:${'$'}SVC"
                fi
                settings put secure accessibility_enabled 1
            """.trimIndent()

            try {
                val exitCode = if (useRoot) {
                    val process = Runtime.getRuntime().exec(arrayOf("su", "-c", script))
                    process.waitFor()
                } else {
                    val process = rikka.shizuku.Shizuku.newProcess(
                        arrayOf("sh", "-c", script),
                        null, null
                    )
                    process.waitFor()
                }
                kotlinx.coroutines.delay(800)
                val alive = FpsAccessibilityService.isServiceRunning
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    val healthy = checkAccessibilityService(context)
                    // 2. Toggle auto-start setting back on
                    val latest = _settings.value
                    updateSettings(latest.copy(autoStartEnabled = true))

                    if (exitCode == 0 || healthy || alive) {
                        _statusMessage.value = if (isRestart) {
                            context.getString(R.string.accessibility_restart_success)
                        } else {
                            context.getString(R.string.accessibility_enable_success)
                        }
                        onComplete?.invoke(true)
                    } else {
                        _statusMessage.value = if (isRestart) {
                            context.getString(
                                if (useRoot) R.string.accessibility_restart_failed_root
                                else R.string.accessibility_restart_failed
                            )
                        } else {
                            context.getString(
                                if (useRoot) R.string.accessibility_enable_failed_root
                                else R.string.accessibility_enable_failed
                            )
                        }
                        onComplete?.invoke(false)
                    }
                }
            } catch (e: Exception) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    val latest = _settings.value
                    updateSettings(latest.copy(autoStartEnabled = true))
                    _statusMessage.value = context.getString(
                        if (useRoot) R.string.root_error else R.string.shizuku_error,
                        e.message
                    )
                    onComplete?.invoke(false)
                }
            }
        }
    }

    fun loadInstalledApps() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            _isLoadingApps.value = true
            try {
                // Ensure a smooth, noticeable skeleton shimmer transition
                kotlinx.coroutines.delay(450)
                val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                }
                val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    packageManager.queryIntentActivities(
                        mainIntent,
                        PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
                    )
                } else {
                    packageManager.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
                }

                val apps = resolveInfos
                    .filter { it.activityInfo.packageName != context.packageName }
                    .map {
                        val isSys = (it.activityInfo.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
                        AppInfo(
                            packageName = it.activityInfo.packageName,
                            appName = it.loadLabel(packageManager).toString(),
                            isSystemApp = isSys
                        )
                    }
                    .distinctBy { it.packageName }
                    .sortedWith(compareBy({ it.isSystemApp }, { it.appName.lowercase() }))
                _installedApps.value = apps
            } catch (e: Exception) {
                // Ignore failure querying launcher activities
            } finally {
                _isLoadingApps.value = false
            }
        }
    }

    fun checkAccessibilityService(context: Context): Boolean {
        // 1. AccessibilityManager enabled services list from system server (only returns actively bound services)
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val isBoundInSystem = am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            ?.any { 
                it.resolveInfo?.serviceInfo?.packageName == context.packageName &&
                it.resolveInfo?.serviceInfo?.name?.contains("FpsAccessibilityService") == true
            } == true

        // 2. Direct static runtime check if service instance is running in-process
        // If the system server does not have our service bound, it cannot deliver any accessibility events.
        // Reset any lingering in-process flag to prevent false positive healthy checks when service died.
        if (!isBoundInSystem) {
            FpsAccessibilityService.isServiceRunning = false
        }

        // Healthy ONLY if the system server actively has our service bound
        if (isBoundInSystem) {
            _accessibilityEnabled.value = true
            _accessibilityMalfunctioning.value = false
            return true
        }

        // 3. Check Settings.Secure to see if user had turned it on in system settings
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: ""
        val isConfiguredInSettings = enabledServices.split(":").any {
            val comp = ComponentName.unflattenFromString(it.trim())
            comp?.packageName == context.packageName && comp.className.contains("FpsAccessibilityService")
        }

        // If it is configured in Settings.Secure, but neither AccessibilityManager nor runtime service is active,
        // it has been stopped or crashed by the system ("Not working" state).
        if (isConfiguredInSettings) {
            _accessibilityEnabled.value = false
            _accessibilityMalfunctioning.value = true
            return false
        }

        // Neither running nor configured in settings
        _accessibilityEnabled.value = false
        _accessibilityMalfunctioning.value = false
        return false
    }

    fun toggleAutoStartPackage(pkg: String) {
        val current = _settings.value
        val updatedSet = current.autoStartPackages.toMutableSet()
        if (updatedSet.contains(pkg)) {
            updatedSet.remove(pkg)
        } else {
            updatedSet.add(pkg)
        }
        updateSettings(current.copy(autoStartPackages = updatedSet))
    }

    fun setRecordingPackage(pkg: String, enable: Boolean) {
        val current = _settings.value
        val updatedSet = current.recordingPackages.toMutableSet()
        if (enable) {
            updatedSet.add(pkg)
        } else {
            updatedSet.remove(pkg)
        }
        updateSettings(current.copy(recordingPackages = updatedSet))
        if (!enable && !current.autoRecordAll && FpsRecordingManager.getActivePackage() == pkg) {
            FpsRecordingManager.endCurrentSession(context)
            refreshSessions()
        }
    }

    fun setAutoRecordAll(enabled: Boolean) {
        val current = _settings.value
        updateSettings(current.copy(autoRecordAll = enabled))
        if (!enabled) {
            val activePkg = FpsRecordingManager.getActivePackage()
            if (activePkg != null && !current.recordingPackages.contains(activePkg)) {
                FpsRecordingManager.endCurrentSession(context)
                refreshSessions()
            }
        }
    }

    fun deleteSession(sessionId: String) {
        FpsRecordingManager.deleteSession(context, sessionId)
        refreshSessions()
    }

    fun clearSessionsForPackage(packageName: String) {
        FpsRecordingManager.clearSessionsForPackage(context, packageName)
        refreshSessions()
    }

    fun clearAllSessions() {
        FpsRecordingManager.clearAllSessions(context)
        refreshSessions()
    }

    fun requestShizukuPermission() = shizukuHelper.requestPermission()
    fun checkShizukuStatus() = shizukuHelper.updateAvailability(packageManager)

    fun updateSettings(new: OverlaySettings) {
        _settings.value = new
        OverlaySettings.save(context, new)
    }

    fun updateThemeSettings(newSettings: AppThemeSettings) {
        val glassChanged = _themeSettings.value.glassUi != newSettings.glassUi
        _themeSettings.value = newSettings
        AppThemeSettings.save(context, newSettings)
        if (glassChanged) {
            AppThemeSettings.applyLauncherIcon(context, newSettings.glassUi)
        }
        if (glassChanged && com.rdevzph.fpsmeter.overlay.FpsOverlayService.isRunning) {
            try {
                val intent = android.content.Intent(context, com.rdevzph.fpsmeter.overlay.FpsOverlayService::class.java)
                context.startService(intent)
            } catch (_: Exception) {
                // Ignore if service cannot be updated
            }
        }
    }

    fun setOverlayRunning(running: Boolean) {
        _isOverlayRunning.value = running
    }

    fun clearStatus() { _statusMessage.value = "" }

    override fun onCleared() {
        super.onCleared()
        FpsAccessibilityService.onServiceStateChanged = null
        shizukuHelper.onDestroy()
    }

    class Factory(
        private val pm: PackageManager,
        private val context: Context
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            FpsViewModel(pm, context.applicationContext) as T
    }
}
