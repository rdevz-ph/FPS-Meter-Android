/*
 * FPS Meter Android
 * Copyright (c) 2026 Romel Brosas (https://github.com/rdevz-ph/FPS-Meter-Android)
 * SPDX-License-Identifier: MIT
 */

package com.rdevzph.fpsmeter.overlay

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.IBinder
import android.text.Layout
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.text.style.ReplacementSpan
import android.text.style.StyleSpan
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import android.content.pm.PackageManager
import com.rdevzph.fpsmeter.MainActivity
import com.rdevzph.fpsmeter.R
import com.rdevzph.fpsmeter.accessibility.FpsAccessibilityService
import com.rdevzph.fpsmeter.model.FpsProvider
import com.rdevzph.fpsmeter.model.GraphicsApi
import com.rdevzph.fpsmeter.model.OverlayStyle
import com.rdevzph.fpsmeter.model.RamUnit
import com.rdevzph.fpsmeter.model.SurfaceFlingerMethod
import com.rdevzph.fpsmeter.recording.FpsRecordingManager
import com.rdevzph.fpsmeter.util.DeviceHardwareHelper
import com.rdevzph.fpsmeter.util.LocaleHelper
import com.rdevzph.fpsmeter.util.ShellHelper
import com.rdevzph.fpsmeter.viewmodel.OverlaySettings
import kotlinx.coroutines.*
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Lightweight foreground service that draws an FPS counter overlay mimicking Samsung Perf Z style,
 * with Quick Settings Tile integration, floating assistive button, and rich notification controls.
 */
class FpsOverlayService : Service() {

    companion object {
        const val CHANNEL_ID = "fps_overlay_channel"
        private const val NOTIF_ID = 1
        const val EXTRA_SETTINGS = "overlay_settings"

        const val ACTION_STOP = "STOP"
        const val ACTION_TOGGLE_VISIBILITY = "TOGGLE_VISIBILITY"

        // Intent extras for settings
        const val EXTRA_COLOR = "color"
        const val EXTRA_SIZE = "size"
        const val EXTRA_ALPHA = "alpha"
        const val EXTRA_BACKGROUND_ALPHA = "background_alpha"
        const val EXTRA_POSITION_X = "pos_x"
        const val EXTRA_POSITION_Y = "pos_y"
        const val EXTRA_SHOW_FPS = "show_fps"
        const val EXTRA_SHOW_MS = "show_ms"
        const val EXTRA_SHOW_TEMP = "show_temp"
        const val EXTRA_SHOW_SOC_TEMP = "show_soc_temp"
        const val EXTRA_SHOW_CPU_TEMP = "show_cpu_temp"
        const val EXTRA_SHOW_GPU_TEMP = "show_gpu_temp"
        const val EXTRA_SHOW_NPU_TEMP = "show_npu_temp"
        const val EXTRA_SHOW_CPU_LOAD = "show_cpu_load"
        const val EXTRA_SHOW_GPU_LOAD = "show_gpu_load"
        const val EXTRA_SHOW_CPU_FREQ = "show_cpu_freq"
        const val EXTRA_GRAVITY = "gravity"
        const val EXTRA_FLOATING_TOGGLE = "floating_toggle"
        const val EXTRA_AUTO_HIDE_FLOATING_BUBBLE = "auto_hide_floating_bubble"
        const val EXTRA_FLOATING_BUBBLE_ALPHA = "floating_bubble_alpha"
        const val EXTRA_FPS_PROVIDER = "fps_provider"
        const val EXTRA_SURFACE_FLINGER_METHOD = "surface_flinger_method"
        const val EXTRA_SHOW_API = "show_api"
        const val EXTRA_SHOW_BATTERY_LEVEL = "show_battery_level"
        const val EXTRA_SHOW_BATTERY_POWER = "show_battery_power"
        const val EXTRA_SHOW_BATTERY_CURRENT = "show_battery_current"
        const val EXTRA_SHOW_RAM = "show_ram"
        const val EXTRA_SHOW_AVAILABLE_RAM = "show_available_ram"
        const val EXTRA_SHOW_USED_RAM = "show_used_ram"
        const val EXTRA_SHOW_SWAP = "show_swap"
        const val EXTRA_RAM_UNIT = "ram_unit"
        const val EXTRA_SINGLE_LINE_OVERLAY = "single_line_overlay"
        const val EXTRA_OVERLAY_STYLE = "overlay_style"
        const val EXTRA_SHOW_SOC_NAME = "show_soc_name"
        const val EXTRA_SHOW_CHART_LOAD_RINGS = "show_chart_load_rings"
        const val EXTRA_SHOW_FPS_LABEL = "show_fps_label"
        const val EXTRA_SHOW_MS_LABEL = "show_ms_label"
        const val EXTRA_SHOW_CPU_LABEL = "show_cpu_label"
        const val EXTRA_SHOW_GPU_LABEL = "show_gpu_label"
        const val EXTRA_SHOW_NPU_LABEL = "show_npu_label"
        const val EXTRA_SHOW_SOC_LABEL = "show_soc_label"
        const val EXTRA_SHOW_BAT_LABEL = "show_bat_label"
        const val EXTRA_SHOW_RAM_LABEL = "show_ram_label"
        const val EXTRA_SHOW_SWAP_LABEL = "show_swap_label"
        const val EXTRA_USE_ROOT = "use_root"

        @Volatile
        var instance: FpsOverlayService? = null
        var isRunning = false
        var isAutoStarted = false

        fun stop(context: Context) {
            isRunning = false
            isAutoStarted = false
            val currentInstance = instance
            if (currentInstance != null) {
                currentInstance.stopSelf()
            } else {
                try {
                    context.stopService(Intent(context, FpsOverlayService::class.java))
                } catch (e: Exception) {
                    // Ignore
                }
            }
        }
    }

    private lateinit var windowManager: WindowManager
    private lateinit var overlayContainer: LinearLayout
    private lateinit var overlayView: TextView
    private lateinit var liveFpsChartView: LiveFpsChartView
    private lateinit var chartExtraMetricsView: TextView
    private lateinit var layoutParams: WindowManager.LayoutParams
    private var loadRingsView: LoadRingsOverlayView? = null
    private var loadRingsLayoutParams: WindowManager.LayoutParams? = null
    private var floatingToggleButton: FloatingToggleButton? = null
    private var lastDetectedPackage: String? = null
    private var lastUseNextLine: Boolean? = null
    private var lastRecordingState: Boolean? = null
    private var lastForegroundPkgForAssistive: String? = null

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var choreoDetectorJob: Job? = null
    @Volatile private var choreoForegroundPkg: String? = null

    // Choreographer for frame timing
    private val choreographer = Choreographer.getInstance()
    private var frameCount = 0
    private var lastSampleTime = 0L
    private var currentFps = 0
    private var isOverlayVisible = true
    @Volatile private var isDestroyed = false
    private var isChoreographerMeasuring = false

    // SurfaceFlinger privileged monitor via Shizuku
    private var surfaceFlingerFpsMonitor: SurfaceFlingerFpsMonitor? = null
    private var detectedGraphicsApi = GraphicsApi.UNKNOWN

    // Settings (with defaults)
    private var textColor = OverlaySettings.AUTO_COLOR
    private var textSizeSp = 14f
    private var overlayAlpha = 1.0f
    private var backgroundAlpha = 0.8f
    private var glassUiEnabled = false
    private var posX = 0
    private var posY = 100
    private var showFps = true
    private var showMs = false
    private var showTemp = false
    private var showSocTemp = false
    private var showCpuTemp = false
    private var showGpuTemp = false
    private var showNpuTemp = false
    private var showCpuLoad = false
    private var showGpuLoad = false
    private var showCpuFreq = false
    private var overlayGravity = Gravity.TOP or Gravity.START
    private var floatingToggleEnabled = false
    private var autoHideFloatingBubble = false
    private var isBubbleManuallyHidden = false
    private var floatingBubbleAlpha = 0.8f
    private var fpsProvider = FpsProvider.CHOREOGRAPHER
    private var surfaceFlingerMethod = SurfaceFlingerMethod.LATENCY
    private var showGraphicsApi = true
    private var showBatteryLevel = false
    private var showBatteryPower = false
    private var showBatteryCurrent = true
    private var showRam = false
    private var showAvailableRam = true
    private var showUsedRam = true
    private var showSwap = false
    private var ramUnit = RamUnit.GB
    private var singleLineOverlay = false
    private var isOverlaySingleLineApplied = false
    private var overlayStyle = OverlayStyle.DEFAULT
    private var showSocName = true
    private var showChartLoadRings = false
    private var showFpsLabel = true
    private var showMsLabel = true
    private var showCpuLabel = true
    private var showGpuLabel = true
    private var showNpuLabel = true
    private var showSocLabel = true
    private var showBatLabel = true
    private var showRamLabel = true
    private var showSwapLabel = true
    private var useRoot = false

    data class RamSample(
        val availBytes: Long = 0L,
        val usedBytes: Long = 0L,
        val totalBytes: Long = 0L,
        val availPercent: Int = 0,
        val usedPercent: Int = 0
    )
    private var lastRamSample = RamSample()

    data class SwapSample(
        val totalBytes: Long = 0L,
        val freeBytes: Long = 0L,
        val usedBytes: Long = 0L,
        val usedPercent: Int = 0
    )
    private var lastSwapSample = SwapSample()
    private var ramMonitorJob: Job? = null
    private var noFpsTickerJob: Job? = null

    private var batteryMonitor: BatteryMonitor? = null
    private var socTemp: Float = 0f
    private var cpuTemp: Float = 0f
    private var gpuTemp: Float = 0f
    private var npuTemp: Float = 0f
    private var cpuLoad: Float = -1f
    private var gpuLoad: Float = -1f
    private var socThermalMonitor: SocThermalMonitor? = null
    private var cpuGpuLoadMonitor: CpuGpuLoadMonitor? = null

    private fun getAppNameForPackage(pkg: String): String {
        return try {
            val appInfo = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(appInfo).toString()
        } catch (e: Exception) {
            pkg
        }
    }

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            frameCount++
            val now = System.currentTimeMillis()

            if (lastSampleTime == 0L) {
                lastSampleTime = now
            }

            val elapsed = now - lastSampleTime
            if (elapsed >= 1000L) {
                currentFps = (frameCount * 1000f / elapsed).roundToInt()
                frameCount = 0
                lastSampleTime = now
                if (::liveFpsChartView.isInitialized) {
                    val sample = currentFps
                    liveFpsChartView.post { liveFpsChartView.pushSample(sample) }
                }
                if (isOverlayVisible) {
                    updateOverlayText()
                }

                // In-memory FPS recording integration
                val fgPkg = choreoForegroundPkg ?: FpsAccessibilityService.currentForegroundPackage
                if (fgPkg != null && fgPkg != packageName) {
                    lastDetectedPackage = fgPkg
                }
                val samplePkg = fgPkg ?: lastDetectedPackage ?: FpsRecordingManager.getActivePackage()
                val appName = samplePkg?.let { getAppNameForPackage(it) }
                val batTemp = batteryMonitor?.getTemperature() ?: 0f
                val batWatts = batteryMonitor?.getPowerWatts() ?: 0f
                FpsRecordingManager.onFpsSample(
                    this@FpsOverlayService,
                    samplePkg,
                    currentFps,
                    appName,
                    batTemp,
                    batWatts,
                    cpuTemp = cpuTemp,
                    gpuTemp = gpuTemp,
                    cpuLoad = cpuLoad,
                    gpuLoad = gpuLoad
                )

                val recActive = FpsRecordingManager.isRecordingActive()
                if (recActive != lastRecordingState || fgPkg != lastForegroundPkgForAssistive) {
                    lastRecordingState = recActive
                    lastForegroundPkgForAssistive = fgPkg
                    floatingToggleButton?.updateState()
                }
            }

            choreographer.postFrameCallback(this)
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        isRunning = true
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        batteryMonitor = BatteryMonitor(this).apply { start() }

        // Load initial settings from SharedPreferences
        val saved = OverlaySettings.load(this)
        textColor = saved.color
        textSizeSp = saved.textSizeSp
        overlayAlpha = saved.alpha
        backgroundAlpha = saved.backgroundAlpha
        posX = saved.posX
        posY = saved.posY
        showFps = saved.showFps
        showMs = saved.showMs
        showTemp = saved.showTemp
        showSocTemp = saved.showSocTemp
        showCpuTemp = saved.showCpuTemp
        showGpuTemp = saved.showGpuTemp
        showNpuTemp = saved.showNpuTemp
        showCpuLoad = saved.showCpuLoad
        showGpuLoad = saved.showGpuLoad
        showCpuFreq = saved.showCpuFreq
        overlayGravity = saved.gravity
        floatingToggleEnabled = saved.floatingToggleEnabled
        autoHideFloatingBubble = saved.autoHideFloatingBubble
        floatingBubbleAlpha = saved.floatingBubbleAlpha
        fpsProvider = saved.fpsProvider
        surfaceFlingerMethod = saved.surfaceFlingerMethod
        showGraphicsApi = saved.showGraphicsApi
        showBatteryLevel = saved.showBatteryLevel
        showBatteryPower = saved.showBatteryPower
        showBatteryCurrent = saved.showBatteryCurrent
        showRam = saved.showRam
        showAvailableRam = saved.showAvailableRam
        showUsedRam = saved.showUsedRam
        showSwap = saved.showSwap
        ramUnit = saved.ramUnit
        singleLineOverlay = saved.singleLineOverlay
        overlayStyle = saved.overlayStyle
        showSocName = saved.showSocName
        showChartLoadRings = saved.showChartLoadRings
        showFpsLabel = saved.showFpsLabel
        showMsLabel = saved.showMsLabel
        showCpuLabel = saved.showCpuLabel
        showGpuLabel = saved.showGpuLabel
        showNpuLabel = saved.showNpuLabel
        showSocLabel = saved.showSocLabel
        showBatLabel = saved.showBatLabel
        showRamLabel = saved.showRamLabel
        showSwapLabel = saved.showSwapLabel
        useRoot = saved.useRoot
        if (useRoot && !com.rdevzph.fpsmeter.util.ShellHelper.isRootGranted.value) {
            serviceScope.launch(Dispatchers.IO) {
                com.rdevzph.fpsmeter.util.ShellHelper.checkOrRequestRootAccess(requestPrompt = false)
            }
        }

        if (showRam) {
            lastRamSample = sampleRamUsage()
            if (showSwap) {
                lastSwapSample = sampleSwapUsage()
            }
        }
        updateRamMonitoring()
        updateSocThermalMonitoring()
        updateDeviceLoadMonitoring()

        FpsTileService.updateTile(this)
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Always call startForeground() immediately to satisfy Android's startForegroundService() contract
        ensureNotificationChannel()
        startForeground(NOTIF_ID, buildNotification())

        when (intent?.action) {
            ACTION_STOP -> {
                stop(this)
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_VISIBILITY -> {
                toggleOverlayVisibility()
                return START_STICKY
            }
        }

        intent?.let { applySettings(it) }
        glassUiEnabled = com.rdevzph.fpsmeter.ui.theme.AppThemeSettings.load(this).glassUi

        if (!::overlayView.isInitialized) {
            createOverlayView()
            startMeasuring()
        } else {
            updateOverlayAppearance()
        }

        syncFloatingToggleButton()
        FpsTileService.updateTile(this)

        return START_STICKY
    }

    private fun getActiveGamePackage(): String? {
        val recorded = FpsRecordingManager.getActivePackage()
        if (recorded != null) return recorded
        val sfPkg = surfaceFlingerFpsMonitor?.getCurrentForegroundPackage()
        if (sfPkg != null && sfPkg != packageName) return sfPkg
        val choreoPkg = choreoForegroundPkg
        if (choreoPkg != null && choreoPkg != packageName) return choreoPkg
        val accPkg = FpsAccessibilityService.currentForegroundPackage
        if (accPkg != null && accPkg != packageName) return accPkg
        val lastDetected = lastDetectedPackage?.takeIf { it != packageName }
        if (lastDetected != null) return lastDetected
        val lastRec = FpsRecordingManager.getLastRecordedPackage()
        if (lastRec != null && lastRec != packageName) return lastRec
        return null
    }

    private fun getActiveGameName(): String {
        val recordedName = FpsRecordingManager.getActiveAppName()
        if (recordedName.isNotEmpty()) return recordedName
        val pkg = getActiveGamePackage()
        if (pkg != null) return getAppNameForPackage(pkg)
        val lastRecName = FpsRecordingManager.getLastRecordedAppName()
        if (lastRecName.isNotEmpty()) return lastRecName
        return getString(R.string.no_active_game)
    }

    private fun isGameRecordingConfigured(): Boolean {
        val settings = OverlaySettings.load(this)
        if (settings.autoRecordAll) return true
        val pkg = getActiveGamePackage() ?: return false
        return settings.recordingPackages.contains(pkg)
    }

    private fun startRecordingActiveGame(): Boolean {
        val pkg = getActiveGamePackage()
        if (pkg == null) {
            Toast.makeText(this, getString(R.string.no_active_game_to_record), Toast.LENGTH_SHORT).show()
            return false
        }
        val settings = OverlaySettings.load(this)
        val appName = getAppNameForPackage(pkg)
        if (!settings.autoRecordAll && !settings.recordingPackages.contains(pkg)) {
            Toast.makeText(this, getString(R.string.recording_not_enabled_for, appName), Toast.LENGTH_SHORT).show()
            return false
        }
        lastDetectedPackage = pkg
        val started = FpsRecordingManager.startRecording(this, pkg, appName)
        if (started) {
            Toast.makeText(this, getString(R.string.recording_fps_for, appName), Toast.LENGTH_SHORT).show()
            floatingToggleButton?.updateState()
            return true
        }
        return false
    }

    private fun stopRecordingActiveGame() {
        val record = FpsRecordingManager.stopRecording(this)
        if (record != null) {
            Toast.makeText(
                this,
                getString(R.string.saved_recording, record.appName, record.avgFps, record.maxFps),
                Toast.LENGTH_LONG
            ).show()
        } else {
            Toast.makeText(this, getString(R.string.recording_stopped), Toast.LENGTH_SHORT).show()
        }
        floatingToggleButton?.updateState()
    }

    private fun syncFloatingToggleButton() {
        if (floatingToggleEnabled) {
            if (floatingToggleButton == null) {
                floatingToggleButton = FloatingToggleButton(
                    context = this,
                    onToggleOverlay = { toggleOverlayVisibility() },
                    onStartRecording = { startRecordingActiveGame() },
                    onStopRecording = { stopRecordingActiveGame() },
                    isRecordingActive = { FpsRecordingManager.isRecordingActive() },
                    isOverlayVisible = { isOverlayVisible },
                    getActiveGameName = { getActiveGameName() },
                    isGameRecordingConfigured = { isGameRecordingConfigured() },
                    onReturnToApp = { returnToApp() },
                    onHideBubble = {
                        isBubbleManuallyHidden = true
                        floatingToggleButton?.hide()
                    },
                    initialAlpha = floatingBubbleAlpha,
                    initialGlassUi = glassUiEnabled
                )
            }
            floatingToggleButton?.setAlpha(floatingBubbleAlpha)
            floatingToggleButton?.setGlassUi(glassUiEnabled)
            floatingToggleButton?.updateState()
            if (isBubbleManuallyHidden || (autoHideFloatingBubble && isOverlayVisible)) {
                floatingToggleButton?.hide()
            } else {
                floatingToggleButton?.show()
            }
        } else {
            floatingToggleButton?.hide()
            floatingToggleButton = null
        }
    }

    private fun returnToApp() {
        try {
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            }
            startActivity(intent)
        } catch (e: Exception) {
            // Ignore
        }
    }

    private fun toggleOverlayVisibility() {
        isOverlayVisible = !isOverlayVisible
        if (isOverlayVisible && autoHideFloatingBubble) {
            isBubbleManuallyHidden = false
        }
        if (::overlayContainer.isInitialized) {
            overlayContainer.visibility = if (isOverlayVisible) View.VISIBLE else View.GONE
        }
        syncLoadRingsOverlay()
        syncFloatingToggleButton()

        val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(NOTIF_ID, buildNotification())
    }

    private fun applySettings(intent: Intent) {
        if (intent.hasExtra(EXTRA_COLOR)) {
            textColor = intent.getIntExtra(EXTRA_COLOR, textColor)
        }
        if (intent.hasExtra(EXTRA_SIZE)) {
            textSizeSp = intent.getFloatExtra(EXTRA_SIZE, textSizeSp)
        }
        if (intent.hasExtra(EXTRA_ALPHA)) {
            overlayAlpha = intent.getFloatExtra(EXTRA_ALPHA, overlayAlpha)
        }
        if (intent.hasExtra(EXTRA_BACKGROUND_ALPHA)) {
            backgroundAlpha = intent.getFloatExtra(EXTRA_BACKGROUND_ALPHA, backgroundAlpha)
        }
        if (intent.hasExtra(EXTRA_POSITION_X)) {
            posX = intent.getIntExtra(EXTRA_POSITION_X, posX)
        }
        if (intent.hasExtra(EXTRA_POSITION_Y)) {
            posY = intent.getIntExtra(EXTRA_POSITION_Y, posY)
        }
        if (intent.hasExtra(EXTRA_SHOW_FPS)) {
            val newShowFps = intent.getBooleanExtra(EXTRA_SHOW_FPS, showFps)
            if (newShowFps != showFps) {
                showFps = newShowFps
                if (isRunning) {
                    switchMeasuringProvider()
                }
            }
        }
        if (intent.hasExtra(EXTRA_SHOW_MS)) {
            showMs = intent.getBooleanExtra(EXTRA_SHOW_MS, showMs)
        }
        if (intent.hasExtra(EXTRA_SHOW_TEMP)) {
            showTemp = intent.getBooleanExtra(EXTRA_SHOW_TEMP, showTemp)
        }
        if (intent.hasExtra(EXTRA_SHOW_SOC_TEMP)) {
            val newShowSoc = intent.getBooleanExtra(EXTRA_SHOW_SOC_TEMP, showSocTemp)
            if (newShowSoc != showSocTemp) {
                showSocTemp = newShowSoc
                updateSocThermalMonitoring()
            }
        }
        if (intent.hasExtra(EXTRA_SHOW_CPU_TEMP)) {
            val newShowCpu = intent.getBooleanExtra(EXTRA_SHOW_CPU_TEMP, showCpuTemp)
            if (newShowCpu != showCpuTemp) {
                showCpuTemp = newShowCpu
                updateSocThermalMonitoring()
            }
        }
        if (intent.hasExtra(EXTRA_SHOW_GPU_TEMP)) {
            val newShowGpu = intent.getBooleanExtra(EXTRA_SHOW_GPU_TEMP, showGpuTemp)
            if (newShowGpu != showGpuTemp) {
                showGpuTemp = newShowGpu
                updateSocThermalMonitoring()
            }
        }
        if (intent.hasExtra(EXTRA_SHOW_NPU_TEMP)) {
            val newShowNpu = intent.getBooleanExtra(EXTRA_SHOW_NPU_TEMP, showNpuTemp)
            if (newShowNpu != showNpuTemp) {
                showNpuTemp = newShowNpu
                socThermalMonitor?.setWantNpu(showNpuTemp)
                updateSocThermalMonitoring()
            }
        }
        if (intent.hasExtra(EXTRA_SHOW_CPU_LOAD)) {
            val newShowCpuLoad = intent.getBooleanExtra(EXTRA_SHOW_CPU_LOAD, showCpuLoad)
            if (newShowCpuLoad != showCpuLoad) {
                showCpuLoad = newShowCpuLoad
                updateDeviceLoadMonitoring()
            }
        }
        if (intent.hasExtra(EXTRA_SHOW_GPU_LOAD)) {
            val newShowGpuLoad = intent.getBooleanExtra(EXTRA_SHOW_GPU_LOAD, showGpuLoad)
            if (newShowGpuLoad != showGpuLoad) {
                showGpuLoad = newShowGpuLoad
                updateDeviceLoadMonitoring()
            }
        }
        if (intent.hasExtra(EXTRA_SHOW_CPU_FREQ)) {
            showCpuFreq = intent.getBooleanExtra(EXTRA_SHOW_CPU_FREQ, showCpuFreq)
        }
        if (intent.hasExtra(EXTRA_GRAVITY)) {
            overlayGravity = intent.getIntExtra(EXTRA_GRAVITY, overlayGravity)
        }
        if (intent.hasExtra(EXTRA_FLOATING_TOGGLE)) {
            floatingToggleEnabled = intent.getBooleanExtra(EXTRA_FLOATING_TOGGLE, floatingToggleEnabled)
            isBubbleManuallyHidden = false
        }
        if (intent.hasExtra(EXTRA_AUTO_HIDE_FLOATING_BUBBLE)) {
            autoHideFloatingBubble = intent.getBooleanExtra(EXTRA_AUTO_HIDE_FLOATING_BUBBLE, autoHideFloatingBubble)
            if (autoHideFloatingBubble) {
                isBubbleManuallyHidden = false
            }
        }
        if (intent.hasExtra(EXTRA_FLOATING_BUBBLE_ALPHA)) {
            floatingBubbleAlpha = intent.getFloatExtra(EXTRA_FLOATING_BUBBLE_ALPHA, floatingBubbleAlpha)
            floatingToggleButton?.setAlpha(floatingBubbleAlpha)
        }
        if (intent.hasExtra(EXTRA_FPS_PROVIDER)) {
            val providerName = intent.getStringExtra(EXTRA_FPS_PROVIDER)
            val newProvider = FpsProvider.fromString(providerName)
            if (newProvider != fpsProvider) {
                fpsProvider = newProvider
                if (isRunning) {
                    switchMeasuringProvider()
                }
            }
        }
        if (intent.hasExtra(EXTRA_SURFACE_FLINGER_METHOD)) {
            val methodName = intent.getStringExtra(EXTRA_SURFACE_FLINGER_METHOD)
            val newMethod = SurfaceFlingerMethod.fromString(methodName)
            if (newMethod != surfaceFlingerMethod) {
                surfaceFlingerMethod = newMethod
                surfaceFlingerFpsMonitor?.setMethod(newMethod)
            }
        }
        if (intent.hasExtra(EXTRA_SHOW_API)) {
            showGraphicsApi = intent.getBooleanExtra(EXTRA_SHOW_API, showGraphicsApi)
        }
        if (intent.hasExtra(EXTRA_SHOW_BATTERY_LEVEL)) {
            showBatteryLevel = intent.getBooleanExtra(EXTRA_SHOW_BATTERY_LEVEL, showBatteryLevel)
        }
        if (intent.hasExtra(EXTRA_SHOW_BATTERY_POWER)) {
            showBatteryPower = intent.getBooleanExtra(EXTRA_SHOW_BATTERY_POWER, showBatteryPower)
        }
        if (intent.hasExtra(EXTRA_SHOW_BATTERY_CURRENT)) {
            showBatteryCurrent = intent.getBooleanExtra(EXTRA_SHOW_BATTERY_CURRENT, showBatteryCurrent)
        }
        if (intent.hasExtra(EXTRA_SHOW_RAM)) {
            val newShowRam = intent.getBooleanExtra(EXTRA_SHOW_RAM, showRam)
            if (newShowRam != showRam) {
                showRam = newShowRam
                if (showRam && lastRamSample.totalBytes == 0L) {
                    lastRamSample = sampleRamUsage()
                }
                updateRamMonitoring()
            }
        }
        if (intent.hasExtra(EXTRA_SHOW_AVAILABLE_RAM)) {
            showAvailableRam = intent.getBooleanExtra(EXTRA_SHOW_AVAILABLE_RAM, showAvailableRam)
        }
        if (intent.hasExtra(EXTRA_SHOW_USED_RAM)) {
            showUsedRam = intent.getBooleanExtra(EXTRA_SHOW_USED_RAM, showUsedRam)
        }
        if (intent.hasExtra(EXTRA_SHOW_SWAP)) {
            val newShowSwap = intent.getBooleanExtra(EXTRA_SHOW_SWAP, showSwap)
            if (newShowSwap != showSwap) {
                showSwap = newShowSwap
                if (showSwap && lastSwapSample.totalBytes == 0L) {
                    lastSwapSample = sampleSwapUsage()
                }
                updateRamMonitoring()
            }
        }
        if (intent.hasExtra(EXTRA_RAM_UNIT)) {
            val unitStr = intent.getStringExtra(EXTRA_RAM_UNIT)
            ramUnit = RamUnit.fromString(unitStr)
        }
        if (intent.hasExtra(EXTRA_SINGLE_LINE_OVERLAY)) {
            val newSingleLine = intent.getBooleanExtra(EXTRA_SINGLE_LINE_OVERLAY, singleLineOverlay)
            if (newSingleLine != singleLineOverlay) {
                singleLineOverlay = newSingleLine
                if (::overlayView.isInitialized) {
                    updateOverlayAppearance()
                }
            }
        }
        if (intent.hasExtra(EXTRA_OVERLAY_STYLE)) {
            val styleStr = intent.getStringExtra(EXTRA_OVERLAY_STYLE)
            val newStyle = OverlayStyle.fromString(styleStr)
            if (newStyle != overlayStyle) {
                overlayStyle = newStyle
                if (::overlayView.isInitialized) {
                    updateOverlayAppearance()
                }
            }
        }
        if (intent.hasExtra(EXTRA_SHOW_SOC_NAME)) {
            showSocName = intent.getBooleanExtra(EXTRA_SHOW_SOC_NAME, showSocName)
        }
        if (intent.hasExtra(EXTRA_SHOW_CHART_LOAD_RINGS)) {
            val newShowRings = intent.getBooleanExtra(EXTRA_SHOW_CHART_LOAD_RINGS, showChartLoadRings)
            if (newShowRings != showChartLoadRings) {
                showChartLoadRings = newShowRings
                syncLoadRingsOverlay()
            }
        }
        if (intent.hasExtra(EXTRA_SHOW_FPS_LABEL)) {
            showFpsLabel = intent.getBooleanExtra(EXTRA_SHOW_FPS_LABEL, showFpsLabel)
        }
        if (intent.hasExtra(EXTRA_SHOW_MS_LABEL)) {
            showMsLabel = intent.getBooleanExtra(EXTRA_SHOW_MS_LABEL, showMsLabel)
        }
        if (intent.hasExtra(EXTRA_SHOW_CPU_LABEL)) {
            showCpuLabel = intent.getBooleanExtra(EXTRA_SHOW_CPU_LABEL, showCpuLabel)
        }
        if (intent.hasExtra(EXTRA_SHOW_GPU_LABEL)) {
            showGpuLabel = intent.getBooleanExtra(EXTRA_SHOW_GPU_LABEL, showGpuLabel)
        }
        if (intent.hasExtra(EXTRA_SHOW_NPU_LABEL)) {
            showNpuLabel = intent.getBooleanExtra(EXTRA_SHOW_NPU_LABEL, showNpuLabel)
        }
        if (intent.hasExtra(EXTRA_SHOW_SOC_LABEL)) {
            showSocLabel = intent.getBooleanExtra(EXTRA_SHOW_SOC_LABEL, showSocLabel)
        }
        if (intent.hasExtra(EXTRA_SHOW_BAT_LABEL)) {
            showBatLabel = intent.getBooleanExtra(EXTRA_SHOW_BAT_LABEL, showBatLabel)
        }
        if (intent.hasExtra(EXTRA_SHOW_RAM_LABEL)) {
            showRamLabel = intent.getBooleanExtra(EXTRA_SHOW_RAM_LABEL, showRamLabel)
        }
        if (intent.hasExtra(EXTRA_SHOW_SWAP_LABEL)) {
            showSwapLabel = intent.getBooleanExtra(EXTRA_SHOW_SWAP_LABEL, showSwapLabel)
        }
        if (intent.hasExtra(EXTRA_USE_ROOT)) {
            val newUseRoot = intent.getBooleanExtra(EXTRA_USE_ROOT, useRoot)
            if (newUseRoot != useRoot) {
                useRoot = newUseRoot
                surfaceFlingerFpsMonitor?.setUseRoot(useRoot)
                socThermalMonitor?.setUseRoot(useRoot)
                cpuGpuLoadMonitor?.setUseRoot(useRoot)
            }
        }
    }

    private fun createOverlayBackgroundDrawable(isMultiLine: Boolean): GradientDrawable {
        val bgAlphaInt = (backgroundAlpha.coerceIn(0f, 1f) * 255).toInt()
        val isCardStyle = overlayStyle == OverlayStyle.MSI_AFTERBURNER || overlayStyle == OverlayStyle.CHART
        val radius = if (isCardStyle) {
            (14f * resources.displayMetrics.density)
        } else if (isMultiLine) {
            32f
        } else {
            1000f
        }
        if (glassUiEnabled) {
            val topAlpha = (bgAlphaInt * 0.72f).roundToInt().coerceIn(0, 255)
            val bottomAlpha = (bgAlphaInt * 0.56f).roundToInt().coerceIn(0, 255)
            val strokeAlpha = (backgroundAlpha.coerceIn(0f, 1f) * 76f).roundToInt().coerceIn(20, 88)
            val colors = if (isCardStyle) {
                intArrayOf(
                    Color.argb(topAlpha, 28, 36, 48),
                    Color.argb(bottomAlpha, 14, 18, 26)
                )
            } else {
                intArrayOf(
                    Color.argb(topAlpha, 34, 38, 46),
                    Color.argb(bottomAlpha, 16, 18, 22)
                )
            }
            val strokeWidthPx = (1f * resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
            return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radius
                setStroke(strokeWidthPx, Color.argb(strokeAlpha, 255, 255, 255))
            }
        }
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            val bgColor = if (isCardStyle) {
                Color.argb(bgAlphaInt, 20, 24, 32)
            } else {
                Color.argb(bgAlphaInt, 17, 17, 17)
            }
            setColor(bgColor)
        }
    }

    private fun updateOverlayAppearance() {
        if (::overlayContainer.isInitialized) {
            overlayContainer.post {
                val isChart = overlayStyle == OverlayStyle.CHART
                val isAfterburner = overlayStyle == OverlayStyle.MSI_AFTERBURNER
                overlayView.textSize = textSizeSp
                overlayView.typeface = Typeface.DEFAULT_BOLD
                overlayView.gravity = if ((isAfterburner && !singleLineOverlay) || isChart) Gravity.START else Gravity.CENTER
                if (singleLineOverlay && !isChart) {
                    overlayView.setSingleLine(true)
                    overlayView.maxLines = 1
                    isOverlaySingleLineApplied = true
                } else {
                    overlayView.setSingleLine(false)
                    overlayView.maxLines = Int.MAX_VALUE
                    isOverlaySingleLineApplied = false
                }
                val isMulti = when (overlayStyle) {
                    OverlayStyle.MSI_AFTERBURNER -> !singleLineOverlay
                    OverlayStyle.CHART -> true
                    OverlayStyle.DEFAULT -> lastUseNextLine == true
                }
                overlayContainer.background = createOverlayBackgroundDrawable(isMulti)
                when {
                    isChart -> overlayContainer.setPadding(24, 14, 24, 14)
                    isAfterburner && singleLineOverlay -> overlayContainer.setPadding(24, 8, 24, 8)
                    isAfterburner -> overlayContainer.setPadding(24, 14, 24, 14)
                    isMulti -> overlayContainer.setPadding(28, 12, 28, 12)
                    else -> overlayContainer.setPadding(24, 8, 24, 8)
                }
                overlayView.alpha = 1.0f
                val shadowAlpha = (255 * overlayAlpha.coerceIn(0.1f, 1.0f)).roundToInt()
                overlayView.setShadowLayer(2f, 0f, 0f, Color.argb(shadowAlpha, 0, 0, 0))
                chartExtraMetricsView.textSize = (textSizeSp * 0.82f).coerceAtLeast(9f)
                chartExtraMetricsView.setShadowLayer(2f, 0f, 0f, Color.argb(shadowAlpha, 0, 0, 0))

                liveFpsChartView.visibility = if (isChart && showFps) View.VISIBLE else View.GONE
                if (!isChart) {
                    chartExtraMetricsView.visibility = View.GONE
                }

                layoutParams.gravity = overlayGravity
                layoutParams.x = posX
                layoutParams.y = posY
                windowManager.updateViewLayout(overlayContainer, layoutParams)

                syncLoadRingsOverlay()
                updateOverlayText()
            }
        }
    }

    private fun createOverlayView() {
        layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = overlayGravity
            x = posX
            y = posY
        }

        val isChart = overlayStyle == OverlayStyle.CHART
        val isAfterburner = overlayStyle == OverlayStyle.MSI_AFTERBURNER
        val isMulti = when (overlayStyle) {
            OverlayStyle.MSI_AFTERBURNER -> !singleLineOverlay
            OverlayStyle.CHART -> true
            OverlayStyle.DEFAULT -> false
        }
        val density = resources.displayMetrics.density
        val shadowAlpha = (255 * overlayAlpha.coerceIn(0.1f, 1.0f)).roundToInt()

        overlayView = OverlayTextView(this).apply {
            textSize = textSizeSp
            typeface = Typeface.DEFAULT_BOLD
            alpha = 1.0f
            gravity = if ((isAfterburner && !singleLineOverlay) || isChart) Gravity.START else Gravity.CENTER
            setLineSpacing(4f, 1f)
            if (singleLineOverlay && !isChart) {
                setSingleLine(true)
                maxLines = 1
                isOverlaySingleLineApplied = true
            } else {
                setSingleLine(false)
                maxLines = Int.MAX_VALUE
                isOverlaySingleLineApplied = false
            }
            setShadowLayer(2f, 0f, 0f, Color.argb(shadowAlpha, 0, 0, 0))
        }

        liveFpsChartView = LiveFpsChartView(this).apply {
            visibility = if (isChart && showFps) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (6 * density).roundToInt()
            }
        }

        chartExtraMetricsView = OverlayTextView(this).apply {
            textSize = (textSizeSp * 0.82f).coerceAtLeast(9f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.START
            setLineSpacing(3f, 1f)
            setShadowLayer(2f, 0f, 0f, Color.argb(shadowAlpha, 0, 0, 0))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (5 * density).roundToInt()
            }
        }

        overlayContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = createOverlayBackgroundDrawable(isMulti)
            when {
                isChart -> setPadding(24, 14, 24, 14)
                isAfterburner && singleLineOverlay -> setPadding(24, 8, 24, 8)
                isAfterburner -> setPadding(24, 14, 24, 14)
                else -> setPadding(24, 8, 24, 8)
            }
            setOnTouchListener(DragTouchListener())
            addView(overlayView)
            addView(liveFpsChartView)
            addView(chartExtraMetricsView)
        }

        windowManager.addView(overlayContainer, layoutParams)
        syncLoadRingsOverlay()
        updateOverlayText()
    }

    private fun removeLoadRingsOverlay() {
        val rings = loadRingsView ?: return
        loadRingsView = null
        loadRingsLayoutParams = null
        try {
            windowManager.removeViewImmediate(rings)
        } catch (_: Exception) {
            try {
                windowManager.removeView(rings)
            } catch (_: Exception) {
                // Ignore
            }
        }
    }

    private fun syncLoadRingsOverlay() {
        if (isDestroyed || !isRunning) {
            removeLoadRingsOverlay()
            return
        }

        val shouldShow = isOverlayVisible &&
            showChartLoadRings &&
            (showCpuLoad || showGpuLoad)

        if (!shouldShow) {
            removeLoadRingsOverlay()
            return
        }

        val view = loadRingsView ?: LoadRingsOverlayView(this).also { created ->
            val prefs = getSharedPreferences("overlay_settings_prefs", Context.MODE_PRIVATE)
            val density = resources.displayMetrics.density
            val savedX = prefs.getInt("load_rings_pos_x", posX)
            val savedY = prefs.getInt("load_rings_pos_y", posY + (132 * density).roundToInt())
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = savedX
                y = savedY
            }
            created.setOnTouchListener(LoadRingsDragTouchListener())
            loadRingsLayoutParams = lp
            loadRingsView = created
            try {
                windowManager.addView(created, lp)
            } catch (_: Exception) {
                loadRingsView = null
                loadRingsLayoutParams = null
                return
            }
        }

        view.post {
            if (isDestroyed || !isRunning) {
                removeLoadRingsOverlay()
                return@post
            }
            view.visibility = View.VISIBLE
            view.background = createOverlayBackgroundDrawable(isMultiLine = true)
            view.updateData(
                showCpu = showCpuLoad,
                showGpu = showGpuLoad,
                showCpuLabel = showCpuLabel,
                showGpuLabel = showGpuLabel,
                cpuLoad = cpuLoad,
                gpuLoad = gpuLoad,
                textSizeSp = textSizeSp,
                alpha = overlayAlpha
            )
        }
    }

    private fun updateOverlayText() {
        if (!::overlayView.isInitialized) return
        val fps = currentFps
        val fpsValueColor = if (textColor == OverlaySettings.AUTO_COLOR) {
             when {
                fps >= 60 -> Color.GREEN
                fps >= 45 -> Color.YELLOW
                fps >= 30 -> Color.rgb(255, 165, 0)
                fps > 0 -> Color.RED
                else -> Color.GREEN
            }
        } else {
            textColor
        }

        val labelColor = Color.parseColor("#00E5FF") // Cyan accent
        val valueColor = Color.WHITE

        val batteryTemp = batteryMonitor?.getTemperature() ?: 0f
        val batteryLevel = batteryMonitor?.getLevel() ?: -1

        val hasApi = showFps && fpsProvider == FpsProvider.SURFACE_FLINGER && showGraphicsApi && detectedGraphicsApi != GraphicsApi.UNKNOWN
        val hasMs = showFps && showMs && fps > 0
        val hasCpu = showCpuTemp
        val hasGpu = showGpuTemp
        val hasNpu = showNpuTemp
        val hasCpuLoad = showCpuLoad
        val hasGpuLoad = showGpuLoad
        val showInlineCpuLoad = hasCpuLoad && !showChartLoadRings
        val showInlineGpuLoad = hasGpuLoad && !showChartLoadRings
        val hasCpuFreq = showCpuFreq
        val hasSoc = showSocTemp
        val hasBatt = showTemp
        val hasBattLevel = showBatteryLevel
        val hasBattPower = showBatteryPower
        val hasBattBoth = hasBatt && hasBattLevel
        val hasRam = showRam && (showAvailableRam || showUsedRam)
        val hasSwap = showRam && showSwap

        val extraOverlayCount = (if (showFps) 1 else 0) +
                (if (hasApi) 1 else 0) +
                (if (hasMs) 1 else 0) +
                (if (hasCpu || showInlineCpuLoad || hasCpuFreq) 1 else 0) +
                (if (hasGpu || showInlineGpuLoad) 1 else 0) +
                (if (hasNpu) 1 else 0) +
                (if (hasSoc) 1 else 0) +
                (if (hasBattBoth) 1 else ((if (hasBatt) 1 else 0) + (if (hasBattLevel) 1 else 0))) +
                (if (hasBattPower) 1 else 0) +
                (if (hasSwap) 1 else 0)

        val hasThermals = hasCpu || hasGpu || hasNpu || hasSoc || hasBatt || hasBattLevel || hasBattPower || showInlineCpuLoad || showInlineGpuLoad || hasCpuFreq
        // Wrap thermals to next line if more than 3 extra overlays are enabled (> 3) OR if RAM overlay is also enabled and thermals are present
        // If singleLineOverlay is enabled, keep all metrics on a single horizontal line.
        val useNextLine = !singleLineOverlay && ((extraOverlayCount > 3 && hasThermals) || (hasRam && hasThermals) || (hasSwap && hasThermals))
        val isMultiLine = !singleLineOverlay && (useNextLine || hasRam || hasSwap)

        val ssb = SpannableStringBuilder()

        if (overlayStyle == OverlayStyle.CHART) {
            // Top header: FPS + optional API badge + optional Frame Time (ms)
            if (showFps) {
                if (showFpsLabel) {
                    ssb.append("FPS ", labelColor, StyleSpan(Typeface.BOLD))
                }
                ssb.append(if (fps > 0) "$fps" else "--", fpsValueColor, StyleSpan(Typeface.BOLD))
                if (hasApi) {
                    val apiColor = if (detectedGraphicsApi == GraphicsApi.VULKAN) {
                        Color.parseColor("#FF5722")
                    } else {
                        Color.parseColor("#2196F3")
                    }
                    ssb.append("  |  ", Color.GRAY)
                    ssb.append(detectedGraphicsApi.shortLabel, apiColor, StyleSpan(Typeface.BOLD))
                }
                if (hasMs) {
                    ssb.append("  |  ", Color.GRAY)
                    val msVal = (1000.0 / fps).roundToInt()
                    if (showMsLabel) {
                        ssb.append("MS ", labelColor, StyleSpan(Typeface.BOLD))
                    }
                    ssb.append("$msVal", valueColor, StyleSpan(Typeface.BOLD))
                }
            }

            // Optional extra metrics below the chart (CPU/GPU load are shown inline when separate rings are off)
            val extraSsb = SpannableStringBuilder()
            val extraParts = mutableListOf<Pair<String, String>>()
            if (hasCpu || showInlineCpuLoad || hasCpuFreq) {
                val cpuFreq = if (hasCpuFreq) DeviceHardwareHelper.getCpuFrequencyMhz() else 0
                val parts = mutableListOf<String>()
                if (hasCpu) parts.add(if (cpuTemp > 0f) "${cpuTemp}°C" else "--°C")
                if (showInlineCpuLoad) parts.add(if (cpuLoad >= 0f) "${cpuLoad.roundToInt()}%" else "--%")
                if (hasCpuFreq) parts.add(if (cpuFreq > 0) "${cpuFreq}MHz" else "--MHz")
                extraParts.add((if (showCpuLabel) "CPU " else "") to parts.joinToString(" "))
            }
            if (hasGpu || showInlineGpuLoad) {
                val gpuParts = mutableListOf<String>()
                if (hasGpu) gpuParts.add(if (gpuTemp > 0f) "${gpuTemp}°C" else "--°C")
                if (showInlineGpuLoad) gpuParts.add(if (gpuLoad >= 0f) "${gpuLoad.roundToInt()}%" else "--%")
                extraParts.add((if (showGpuLabel) "GPU " else "") to gpuParts.joinToString(" "))
            }
            if (hasNpu) {
                extraParts.add((if (showNpuLabel) "NPU " else "") to (if (npuTemp > 0f) "${npuTemp}°C" else "--°C"))
            }
            if (hasSoc) {
                extraParts.add((if (showSocLabel) "SOC " else "") to (if (socTemp > 0f) "${socTemp}°C" else "--°C"))
            }
            if (hasBatt || hasBattLevel || hasBattPower) {
                val batParts = mutableListOf<String>()
                if (hasBatt) batParts.add(if (batteryTemp > 0f) "${batteryTemp}°C" else "--°C")
                if (hasBattLevel) batParts.add(if (batteryLevel >= 0) "${batteryLevel}%" else "--%")
                if (hasBattPower) {
                    val p = batteryMonitor?.getPowerText(true, showBatteryCurrent) ?: "--W"
                    batParts.add(p)
                }
                extraParts.add((if (showBatLabel) "BAT " else "") to batParts.joinToString(" "))
            }
            if (hasRam) {
                val ramParts = mutableListOf<String>()
                if (showAvailableRam) {
                    ramParts.add(
                        if (lastRamSample.totalBytes > 0L) {
                            "${formatRamValue(lastRamSample.availBytes, ramUnit)} (${lastRamSample.availPercent}%)"
                        } else "--"
                    )
                }
                if (showUsedRam) {
                    ramParts.add(
                        if (lastRamSample.totalBytes > 0L) {
                            "${formatRamValue(lastRamSample.usedBytes, ramUnit)} (${lastRamSample.usedPercent}%)"
                        } else "--"
                    )
                }
                extraParts.add((if (showRamLabel) "RAM " else "") to ramParts.joinToString(" / "))
            }
            if (hasSwap) {
                val swapStr = if (lastSwapSample.totalBytes > 0L) {
                    "${formatRamValue(lastSwapSample.usedBytes, ramUnit)} (${lastSwapSample.usedPercent}%)"
                } else {
                    if (ramUnit == RamUnit.MB) "0 MB (0%)" else "0.0 GB (0%)"
                }
                extraParts.add((if (showSwapLabel) "SWP " else "") to swapStr)
            }

            extraParts.chunked(2).forEachIndexed { rowIdx, rowItems ->
                if (rowIdx > 0) extraSsb.append("\n")
                rowItems.forEachIndexed { colIdx, (lbl, value) ->
                    if (colIdx > 0) extraSsb.append("  |  ", Color.GRAY)
                    if (lbl.isNotEmpty()) {
                        extraSsb.append(lbl, labelColor, StyleSpan(Typeface.BOLD))
                    }
                    extraSsb.append(value, valueColor, StyleSpan(Typeface.BOLD))
                }
            }

            if (ssb.isEmpty() && extraSsb.isEmpty()) {
                ssb.append("--", valueColor, StyleSpan(Typeface.BOLD))
            }

            overlayContainer.post {
                if (isDestroyed || !isRunning) return@post
                overlayView.visibility = if (ssb.isNotEmpty()) View.VISIBLE else View.GONE
                overlayView.text = ssb
                liveFpsChartView.visibility = if (showFps) View.VISIBLE else View.GONE
                liveFpsChartView.updateStyle(fpsValueColor, textSizeSp, overlayAlpha)
                if (extraSsb.isNotEmpty()) {
                    chartExtraMetricsView.visibility = View.VISIBLE
                    chartExtraMetricsView.text = extraSsb
                } else {
                    chartExtraMetricsView.visibility = View.GONE
                }
                syncLoadRingsOverlay()
            }
            return
        }

        if (overlayStyle == OverlayStyle.MSI_AFTERBURNER) {
            val socModel = DeviceHardwareHelper.getSocModel()
            val cpuFreq = if (hasCpuFreq) DeviceHardwareHelper.getCpuFrequencyMhz() else 0

            val colorGpu = Color.parseColor("#00E676")   // Bright Green
            val colorCpu = Color.parseColor("#00B0FF")   // Sky Blue
            val colorSocTag = Color.parseColor("#00E5FF") // Electric Cyan
            val colorBat = Color.parseColor("#FFA000")   // Amber Gold
            val colorRam = Color.parseColor("#BA68C8")   // Orchid / Violet
            val colorSwap = Color.parseColor("#E040FB")  // Neon Magenta for SWP
            val colorFps = Color.parseColor("#FF8A80")   // Salmon Coral
            val colorVal = Color.parseColor("#FF7A00")   // Bright Orange for active values
            val colorNa = Color.parseColor("#808080")    // Medium Gray for N/A
            val colorSoc = Color.parseColor("#B0BEC5")   // Soft Silver for SoC header
            val colorApi = if (detectedGraphicsApi == GraphicsApi.VULKAN) {
                Color.parseColor("#FF5722") // Distinct orange for Vulkan
            } else {
                Color.parseColor("#2196F3") // Blue for OpenGL ES
            }

            val standardHeaderWidth = overlayView.paint.measureText("GPU    ").toInt()

            fun appendRow(
                tag: String,
                tagColor: Int,
                cells: List<Pair<String, Int>>,
                separator: String? = null,
                showTag: Boolean = true
            ) {
                if (showTag) {
                    ssb.append(tag, tagColor, StyleSpan(Typeface.BOLD))
                    if (singleLineOverlay) {
                        ssb.append("\u00A0")
                    } else {
                        val tagWidth = overlayView.paint.measureText(tag).toInt()
                        val gapWidth = (standardHeaderWidth - tagWidth).coerceAtLeast(overlayView.paint.measureText(" ").toInt())
                        val gapStart = ssb.length
                        ssb.append(" ")
                        ssb.setSpan(SpaceSpan(gapWidth), gapStart, ssb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                }
                val spaceBetweenCells = separator ?: (if (singleLineOverlay) " " else "    ")
                cells.forEachIndexed { index, (value, vColor) ->
                    if (index > 0) {
                        ssb.append(spaceBetweenCells)
                    }
                    ssb.append(value, vColor, StyleSpan(Typeface.BOLD))
                }
            }

            var isFirstLine = true
            fun newLine() {
                if (!isFirstLine) {
                    if (singleLineOverlay) {
                        ssb.append("\u00A0 | ", Color.GRAY)
                    } else {
                        ssb.append("\n")
                    }
                }
                isFirstLine = false
            }

            // 1. SoC header on top
            if (showSocName && socModel.isNotEmpty()) {
                newLine()
                ssb.append(socModel, colorSoc, StyleSpan(Typeface.BOLD))
            }

            // 2. GPU row (if GPU temp or inline GPU load enabled)
            if (hasGpu || showInlineGpuLoad) {
                newLine()
                val gpuCells = mutableListOf<Pair<String, Int>>()
                if (hasGpu) {
                    val gpuTempStr = if (gpuTemp > 0f) {
                        if (singleLineOverlay) String.format(Locale.US, "%.1f°C", gpuTemp) else String.format(Locale.US, "%.1f °C", gpuTemp)
                    } else {
                        if (singleLineOverlay) "--°C" else "-- °C"
                    }
                    gpuCells.add(gpuTempStr to colorVal)
                }
                if (showInlineGpuLoad) {
                    val gpuLoadStr = if (gpuLoad >= 0f) "${gpuLoad.roundToInt()}%" else "--%"
                    gpuCells.add(gpuLoadStr to colorVal)
                }
                appendRow("GPU", colorGpu, gpuCells, showTag = showGpuLabel)
            }

            // 2b. NPU row (if NPU temp enabled)
            if (hasNpu) {
                newLine()
                val npuTempStr = if (npuTemp > 0f) {
                    if (singleLineOverlay) String.format(Locale.US, "%.1f°C", npuTemp) else String.format(Locale.US, "%.1f °C", npuTemp)
                } else {
                    if (singleLineOverlay) "--°C" else "-- °C"
                }
                appendRow("NPU", Color.parseColor("#C084FC"), listOf(npuTempStr to colorVal), showTag = showNpuLabel)
            }

            // 3. CPU row (if CPU temp, inline CPU load, or CPU frequency enabled)
            if (hasCpu || showInlineCpuLoad || hasCpuFreq) {
                newLine()
                val cpuCells = mutableListOf<Pair<String, Int>>()
                if (hasCpu) {
                    val cpuTempStr = if (cpuTemp > 0f) {
                        if (singleLineOverlay) String.format(Locale.US, "%.1f°C", cpuTemp) else String.format(Locale.US, "%.1f °C", cpuTemp)
                    } else {
                        if (singleLineOverlay) "--°C" else "-- °C"
                    }
                    cpuCells.add(cpuTempStr to colorVal)
                }
                if (showInlineCpuLoad) {
                    val cpuLoadStr = if (cpuLoad >= 0f) "${cpuLoad.roundToInt()}%" else "--%"
                    cpuCells.add(cpuLoadStr to colorVal)
                }
                if (hasCpuFreq) {
                    val freqStr = if (cpuFreq > 0) {
                        if (singleLineOverlay) "${cpuFreq}MHz" else "$cpuFreq MHz"
                    } else {
                        if (singleLineOverlay) "--MHz" else "-- MHz"
                    }
                    cpuCells.add(freqStr to colorVal)
                }
                appendRow("CPU", colorCpu, cpuCells, showTag = showCpuLabel)
            }

            // 4. SoC Temp row (only if SoC temp enabled)
            if (hasSoc) {
                newLine()
                val socTempStr = if (socTemp > 0f) {
                    if (singleLineOverlay) String.format(Locale.US, "%.1f°C", socTemp) else String.format(Locale.US, "%.1f °C", socTemp)
                } else {
                    if (singleLineOverlay) "--°C" else "-- °C"
                }
                appendRow("SOC", colorSocTag, listOf(socTempStr to colorVal), showTag = showSocLabel)
            }

            // 5. BAT row (only if battery temp, level, or power enabled)
            if (hasBatt || hasBattLevel || hasBattPower) {
                newLine()
                val batCells = mutableListOf<Pair<String, Int>>()
                if (hasBatt) {
                    val batTempStr = if (batteryTemp > 0f) {
                        if (singleLineOverlay) String.format(Locale.US, "%.1f°C", batteryTemp) else String.format(Locale.US, "%.1f °C", batteryTemp)
                    } else {
                        if (singleLineOverlay) "--°C" else "-- °C"
                    }
                    batCells.add(batTempStr to colorVal)
                }
                if (hasBattLevel && batteryLevel >= 0) {
                    val batLevelStr = if (singleLineOverlay) "$batteryLevel%" else "$batteryLevel %"
                    batCells.add(batLevelStr to colorVal)
                }
                if (hasBattPower) {
                    val powerStr = batteryMonitor?.getPowerText(singleLineOverlay, showBatteryCurrent)
                    if (powerStr != null) {
                        batCells.add(powerStr to colorVal)
                    }
                }
                appendRow("BAT", colorBat, batCells, showTag = showBatLabel)
            }

            // 6. RAM row (only if RAM overlay enabled)
            if (hasRam) {
                val availStr = if (lastRamSample.totalBytes > 0L) {
                    "${formatRamValue(lastRamSample.availBytes, ramUnit)} (${lastRamSample.availPercent}%)"
                } else {
                    if (ramUnit == RamUnit.MB) "-- MB (--%)" else "-- GB (--%)"
                }
                val usedStr = if (lastRamSample.totalBytes > 0L) {
                    "${formatRamValue(lastRamSample.usedBytes, ramUnit)} (${lastRamSample.usedPercent}%)"
                } else {
                    if (ramUnit == RamUnit.MB) "-- MB (--%)" else "-- GB (--%)"
                }

                newLine()
                if (singleLineOverlay) {
                    if (showAvailableRam && showUsedRam) {
                        appendRow("RAM", colorRam, listOf(availStr to colorVal, usedStr to colorVal), separator = " | ", showTag = showRamLabel)
                    } else if (showAvailableRam) {
                        appendRow("RAM", colorRam, listOf(availStr to colorVal), showTag = showRamLabel)
                    } else if (showUsedRam) {
                        appendRow("RAM", colorRam, listOf(usedStr to colorVal), showTag = showRamLabel)
                    }
                } else {
                    if (showAvailableRam && showUsedRam) {
                        // Line 1: appendRow handles exact alignment to standardHeaderWidth
                        appendRow("RAM", colorRam, listOf(availStr to colorVal), showTag = showRamLabel)

                        // Line 2: \n + optional SpaceSpan(standardHeaderWidth) + usedStr
                        ssb.append("\n")
                        if (showRamLabel) {
                            val indentStart = ssb.length
                            ssb.append(" ")
                            ssb.setSpan(SpaceSpan(standardHeaderWidth), indentStart, ssb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                        ssb.append(usedStr, colorVal, StyleSpan(Typeface.BOLD))
                    } else if (showAvailableRam) {
                        appendRow("RAM", colorRam, listOf(availStr to colorVal), showTag = showRamLabel)
                    } else if (showUsedRam) {
                        appendRow("RAM", colorRam, listOf(usedStr to colorVal), showTag = showRamLabel)
                    }
                }
            }

            // 7. SWP row (only if SWAP enabled)
            if (hasSwap) {
                val swapStr = if (lastSwapSample.totalBytes > 0L) {
                    "${formatRamValue(lastSwapSample.usedBytes, ramUnit)} (${lastSwapSample.usedPercent}%)"
                } else {
                    if (ramUnit == RamUnit.MB) "0 MB (0%)" else "0.0 GB (0%)"
                }
                newLine()
                appendRow("SWP", colorSwap, listOf(swapStr to colorVal), showTag = showSwapLabel)
            }

            // 8. FPS row (only shown if showFps)
            if (showFps) {
                newLine()
                val fpsStr = if (showFpsLabel) "$fps FPS" else "$fps"
                val fpsColor = if (textColor == OverlaySettings.AUTO_COLOR) colorVal else fpsValueColor
                val fpsCells = mutableListOf(fpsStr to fpsColor)
                if (hasApi && detectedGraphicsApi != GraphicsApi.UNKNOWN) {
                    fpsCells.add(detectedGraphicsApi.shortLabel to colorApi)
                }
                if (hasMs && fps > 0) {
                    val msVal = (1000f / fps).roundToInt()
                    val msStr = if (showMsLabel) {
                        if (singleLineOverlay) "${msVal}ms" else "$msVal ms"
                    } else {
                        "$msVal"
                    }
                    fpsCells.add(msStr to colorVal)
                }
                appendRow("FPS", colorFps, fpsCells, showTag = showFpsLabel)
            }

            if (ssb.isEmpty()) {
                ssb.append("--", colorVal, StyleSpan(Typeface.BOLD))
            }

            val isMulti = !singleLineOverlay
            overlayContainer.post {
                if (isDestroyed || !isRunning) return@post
                overlayView.visibility = View.VISIBLE
                liveFpsChartView.visibility = View.GONE
                chartExtraMetricsView.visibility = View.GONE
                if (lastUseNextLine != isMulti) {
                    lastUseNextLine = isMulti
                    overlayContainer.background = createOverlayBackgroundDrawable(isMulti)
                    if (isMulti) {
                        overlayContainer.setPadding(24, 14, 24, 14)
                    } else {
                        overlayContainer.setPadding(24, 8, 24, 8)
                    }
                }
                if (singleLineOverlay) {
                    if (!isOverlaySingleLineApplied) {
                        overlayView.setSingleLine(true)
                        overlayView.maxLines = 1
                        isOverlaySingleLineApplied = true
                    }
                } else {
                    if (isOverlaySingleLineApplied) {
                        overlayView.setSingleLine(false)
                        overlayView.maxLines = Int.MAX_VALUE
                        isOverlaySingleLineApplied = false
                    }
                }
                overlayView.text = ssb
                syncLoadRingsOverlay()
            }
            return
        }

        if (showFps) {
            // === Performance Group (FPS, Graphics API, Frame Time) ===
            if (showFpsLabel) {
                ssb.append("FPS ", labelColor, StyleSpan(Typeface.BOLD))
            }
            ssb.append("$fps", fpsValueColor, StyleSpan(Typeface.BOLD))

            // Graphics API tag (when using SurfaceFlinger provider and option enabled)
            if (hasApi) {
                val apiColor = if (detectedGraphicsApi == GraphicsApi.VULKAN) {
                    Color.parseColor("#FF5722") // Distinct orange for Vulkan
                } else {
                    Color.parseColor("#2196F3") // Blue for OpenGL ES
                }
                ssb.append("  |  ", Color.GRAY)
                ssb.append(detectedGraphicsApi.shortLabel, apiColor, StyleSpan(Typeface.BOLD))
            }

            // MS segment
            if (hasMs) {
                ssb.append("  |  ", Color.GRAY)
                if (showMsLabel) {
                    ssb.append("MS ", labelColor, StyleSpan(Typeface.BOLD))
                }
                ssb.append("${(1000f / fps).roundToInt()}", valueColor, StyleSpan(Typeface.BOLD))
            }
        }

        // === Hardware / Thermals Group (CPU, GPU, SoC, Battery) ===
        if (hasThermals) {
            if (showFps && useNextLine) {
                ssb.append("\n")
            }
            var isFirstThermalOnLine = if (showFps) useNextLine else true
            val tagSpace = if (singleLineOverlay) "\u00A0" else " "
            fun appendThermal(tag: String, value: String, showTag: Boolean = true) {
                if (!isFirstThermalOnLine) {
                    ssb.append("  |  ", Color.GRAY)
                }
                if (showTag) {
                    ssb.append("$tag$tagSpace", labelColor, StyleSpan(Typeface.BOLD))
                }
                ssb.append(value, valueColor, StyleSpan(Typeface.BOLD))
                isFirstThermalOnLine = false
            }

            if (hasCpu || showInlineCpuLoad || hasCpuFreq) {
                val cpuParts = mutableListOf<String>()
                if (hasCpu) {
                    cpuParts.add(if (cpuTemp > 0f) "${cpuTemp}°C" else "--°C")
                }
                if (showInlineCpuLoad) {
                    cpuParts.add(if (cpuLoad >= 0f) "${cpuLoad.roundToInt()}%" else "--%")
                }
                if (hasCpuFreq) {
                    val cpuFreq = DeviceHardwareHelper.getCpuFrequencyMhz()
                    cpuParts.add(if (cpuFreq > 0) "${cpuFreq}MHz" else "--MHz")
                }
                appendThermal("CPU", cpuParts.joinToString(tagSpace), showCpuLabel)
            }
            if (hasGpu || showInlineGpuLoad) {
                val gpuDisplay = when {
                    hasGpu && showInlineGpuLoad -> {
                        val tempStr = if (gpuTemp > 0f) "${gpuTemp}°C" else "--°C"
                        val loadStr = if (gpuLoad >= 0f) "${gpuLoad.roundToInt()}%" else "--%"
                        "$tempStr$tagSpace$loadStr"
                    }
                    showInlineGpuLoad -> if (gpuLoad >= 0f) "${gpuLoad.roundToInt()}%" else "--%"
                    else -> if (gpuTemp > 0f) "${gpuTemp}°C" else "--°C"
                }
                appendThermal("GPU", gpuDisplay, showGpuLabel)
            }
            if (hasNpu) {
                val npuDisplay = if (npuTemp > 0f) "${npuTemp}°C" else "--°C"
                appendThermal("NPU", npuDisplay, showNpuLabel)
            }
            if (hasSoc) {
                val socDisplay = if (socTemp > 0f) "${socTemp}°C" else "--°C"
                appendThermal("SOC", socDisplay, showSocLabel)
            }
            val powerSuffix = if (hasBattPower) {
                val p = batteryMonitor?.getPowerText(singleLineOverlay, showBatteryCurrent)
                if (p != null) (if (singleLineOverlay) "\u00A0$p" else " $p") else ""
            } else ""

            if (hasBattBoth) {
                val levelDisplay = if (batteryLevel >= 0) "${batteryLevel}%" else "--%"
                val tempDisplay = if (batteryTemp > 0f) "${batteryTemp}°C" else "--°C"
                val valueSep = if (singleLineOverlay) "\u00A0" else " "
                appendThermal("BAT", "$tempDisplay$valueSep($levelDisplay)$powerSuffix", showBatLabel)
            } else if (hasBatt) {
                appendThermal("BATT", "${batteryTemp}°C$powerSuffix", showBatLabel)
            } else if (hasBattLevel) {
                val levelDisplay = if (batteryLevel >= 0) "${batteryLevel}%" else "--%"
                appendThermal("BAT", "$levelDisplay$powerSuffix", showBatLabel)
            } else if (hasBattPower) {
                val p = batteryMonitor?.getPowerText(singleLineOverlay, showBatteryCurrent) ?: "--W"
                appendThermal("BAT", p, showBatLabel)
            }
        }

        // === Memory Group (RAM) ===
        if (hasRam) {
            if (ssb.isNotEmpty()) {
                if (singleLineOverlay) {
                    ssb.append("  |  ", Color.GRAY)
                } else {
                    ssb.append("\n")
                }
            }

            val availStr = if (lastRamSample.totalBytes > 0L) {
                "${formatRamValue(lastRamSample.availBytes, ramUnit)} (${lastRamSample.availPercent}%)"
            } else {
                if (ramUnit == RamUnit.MB) "-- MB (--%)" else "-- GB (--%)"
            }

            val usedStr = if (lastRamSample.totalBytes > 0L) {
                "${formatRamValue(lastRamSample.usedBytes, ramUnit)} (${lastRamSample.usedPercent}%)"
            } else {
                if (ramUnit == RamUnit.MB) "-- MB (--%)" else "-- GB (--%)"
            }

            if (showAvailableRam && showUsedRam) {
                if (singleLineOverlay) {
                    if (showRamLabel) {
                        ssb.append("RAM:\u00A0", labelColor, StyleSpan(Typeface.BOLD))
                    }
                    ssb.append(availStr, valueColor, StyleSpan(Typeface.BOLD))
                    ssb.append(" | ", Color.GRAY)
                    ssb.append(usedStr, valueColor, StyleSpan(Typeface.BOLD))
                } else {
                    if (showRamLabel) {
                        ssb.append("RAM: ", labelColor, StyleSpan(Typeface.BOLD))
                    }
                    ssb.append(availStr, valueColor, StyleSpan(Typeface.BOLD))
                    ssb.append("\n")
                    if (showRamLabel) {
                        val indentStart = ssb.length
                        ssb.append(" ")
                        val prefixWidth = overlayView.paint.measureText("RAM: ").toInt()
                        ssb.setSpan(SpaceSpan(prefixWidth), indentStart, ssb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    ssb.append(usedStr, valueColor, StyleSpan(Typeface.BOLD))
                }
            } else if (showAvailableRam) {
                if (showRamLabel) {
                    val ramTagSpace = if (singleLineOverlay) "\u00A0" else " "
                    ssb.append("RAM:$ramTagSpace", labelColor, StyleSpan(Typeface.BOLD))
                }
                ssb.append(availStr, valueColor, StyleSpan(Typeface.BOLD))
            } else if (showUsedRam) {
                if (showRamLabel) {
                    val ramTagSpace = if (singleLineOverlay) "\u00A0" else " "
                    ssb.append("RAM:$ramTagSpace", labelColor, StyleSpan(Typeface.BOLD))
                }
                ssb.append(usedStr, valueColor, StyleSpan(Typeface.BOLD))
            }
        }

        // === Swap Group (SWP) ===
        if (hasSwap) {
            if (ssb.isNotEmpty()) {
                if (singleLineOverlay) {
                    ssb.append("  |  ", Color.GRAY)
                } else {
                    ssb.append("\n")
                }
            }

            val swapStr = if (lastSwapSample.totalBytes > 0L) {
                "${formatRamValue(lastSwapSample.usedBytes, ramUnit)} (${lastSwapSample.usedPercent}%)"
            } else {
                if (ramUnit == RamUnit.MB) "0 MB (0%)" else "0.0 GB (0%)"
            }

            if (showSwapLabel) {
                val swapTagSpace = if (singleLineOverlay) "\u00A0" else " "
                ssb.append("SWP:$swapTagSpace", labelColor, StyleSpan(Typeface.BOLD))
            }
            ssb.append(swapStr, valueColor, StyleSpan(Typeface.BOLD))
        }

        if (ssb.isEmpty()) {
            ssb.append("--", valueColor, StyleSpan(Typeface.BOLD))
        }

        overlayContainer.post {
            if (isDestroyed || !isRunning) return@post
            overlayView.visibility = View.VISIBLE
            liveFpsChartView.visibility = View.GONE
            chartExtraMetricsView.visibility = View.GONE
            if (lastUseNextLine != isMultiLine) {
                lastUseNextLine = isMultiLine
                overlayContainer.background = createOverlayBackgroundDrawable(isMultiLine)
                if (isMultiLine) {
                    overlayContainer.setPadding(28, 12, 28, 12)
                } else {
                    overlayContainer.setPadding(24, 8, 24, 8)
                }
            }
            if (singleLineOverlay) {
                if (!isOverlaySingleLineApplied) {
                    overlayView.setSingleLine(true)
                    overlayView.maxLines = 1
                    isOverlaySingleLineApplied = true
                }
            } else {
                if (isOverlaySingleLineApplied) {
                    overlayView.setSingleLine(false)
                    overlayView.maxLines = Int.MAX_VALUE
                    isOverlaySingleLineApplied = false
                }
            }
            overlayView.text = ssb
            syncLoadRingsOverlay()
        }
    }

    private fun applyTextAlpha(color: Int): Int {
        val factor = overlayAlpha.coerceIn(0.1f, 1.0f)
        val origAlpha = Color.alpha(color)
        val newAlpha = (origAlpha * factor).roundToInt().coerceIn(0, 255)
        return Color.argb(newAlpha, Color.red(color), Color.green(color), Color.blue(color))
    }

    private fun SpannableStringBuilder.append(text: String, color: Int, style: Any? = null): SpannableStringBuilder {
        val start = length
        append(text)
        setSpan(ForegroundColorSpan(applyTextAlpha(color)), start, length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        style?.let { setSpan(it, start, length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE) }
        return this
    }

    private fun startMeasuring() {
        switchMeasuringProvider()
    }

    private fun startNoFpsTicker() {
        stopNoFpsTicker()
        noFpsTickerJob = serviceScope.launch(Dispatchers.Main) {
            while (isActive) {
                if (isOverlayVisible) {
                    updateOverlayText()
                }
                delay(1000L)
            }
        }
    }

    private fun stopNoFpsTicker() {
        noFpsTickerJob?.cancel()
        noFpsTickerJob = null
    }

    private fun switchMeasuringProvider() {
        if (!showFps) {
            stopSurfaceFlingerMeasuring()
            stopChoreographerMeasuring()
            startNoFpsTicker()
            if (isOverlayVisible) {
                updateOverlayText()
            }
            return
        }

        stopNoFpsTicker()

        if (fpsProvider == FpsProvider.SURFACE_FLINGER) {
            val isPrivileged = isPrivilegedAvailable()

            if (isPrivileged) {
                stopChoreographerMeasuring()
                startSurfaceFlingerMeasuring()
                return
            } else {
                android.util.Log.w("FpsOverlayService", "Privileged access (Shizuku/Root) not ready for SurfaceFlinger, falling back to Choreographer")
            }
        }

        // Default or fallback: Choreographer
        stopSurfaceFlingerMeasuring()
        startChoreographerMeasuring()
    }

    private fun startChoreographerMeasuring() {
        if (!isChoreographerMeasuring) {
            lastSampleTime = 0L
            frameCount = 0
            isChoreographerMeasuring = true
            choreographer.postFrameCallback(frameCallback)
            startChoreoForegroundDetection()
        }
    }

    private fun stopChoreographerMeasuring() {
        if (isChoreographerMeasuring) {
            choreographer.removeFrameCallback(frameCallback)
            isChoreographerMeasuring = false
            stopChoreoForegroundDetection()
        }
    }

    private fun startChoreoForegroundDetection() {
        stopChoreoForegroundDetection()
        choreoDetectorJob = serviceScope.launch(Dispatchers.IO) {
            while (isActive) {
                try {
                    val pkg = getChoreoForegroundPackage()
                    choreoForegroundPkg = pkg
                } catch (e: CancellationException) {
                    break
                } catch (e: Exception) {
                    // Ignore
                }
                delay(1000L)
            }
        }
    }

    private fun stopChoreoForegroundDetection() {
        choreoDetectorJob?.cancel()
        choreoDetectorJob = null
        choreoForegroundPkg = null
    }

    private fun isPrivilegedAvailable(): Boolean {
        if (useRoot && com.rdevzph.fpsmeter.util.ShellHelper.isRootGranted.value) return true
        return try {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) {
            false
        }
    }

    private fun getChoreoForegroundPackage(): String? {
        if (isPrivilegedAvailable()) {
            val windowOutput = runPrivilegedShellCommand("dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'")
            for (line in windowOutput.lines()) {
                val match = Regex("(?:mCurrentFocus|mFocusedApp)=.*?([a-zA-Z0-9._]+)/[a-zA-Z0-9._]+").find(line)
                if (match != null) {
                    val pkg = match.groupValues[1]
                    if (pkg != packageName) {
                        return pkg
                    }
                }
            }

            val actOutput = runPrivilegedShellCommand("dumpsys activity activities | grep -E 'mResumedActivity|ResumedActivity'")
            for (line in actOutput.lines()) {
                val match = Regex("([a-zA-Z0-9._]+)/[a-zA-Z0-9._]+").find(line)
                if (match != null) {
                    val pkg = match.groupValues[1]
                    if (pkg != packageName) {
                        return pkg
                    }
                }
            }
        }

        return FpsAccessibilityService.currentForegroundPackage
    }

    private fun runPrivilegedShellCommand(command: String): String {
        return com.rdevzph.fpsmeter.util.ShellHelper.runShellCommand(command, useRoot)
    }

    private fun startSurfaceFlingerMeasuring() {
        if (surfaceFlingerFpsMonitor == null) {
            surfaceFlingerFpsMonitor = SurfaceFlingerFpsMonitor(
                method = surfaceFlingerMethod,
                useRoot = useRoot,
                onFpsUpdate = { fps, _, api, _, fgPkg ->
                    currentFps = fps
                    detectedGraphicsApi = api
                    if (::liveFpsChartView.isInitialized) {
                        liveFpsChartView.post { liveFpsChartView.pushSample(fps) }
                    }
                    if (isOverlayVisible) {
                        updateOverlayText()
                    }

                    // In-memory FPS recording integration
                    val activePkg = fgPkg ?: FpsAccessibilityService.currentForegroundPackage
                    if (activePkg != null && activePkg != packageName) {
                        lastDetectedPackage = activePkg
                    }
                    val samplePkg = activePkg ?: lastDetectedPackage ?: FpsRecordingManager.getActivePackage()
                    val appName = samplePkg?.let { getAppNameForPackage(it) }
                    val batTemp = batteryMonitor?.getTemperature() ?: 0f
                    val batWatts = batteryMonitor?.getPowerWatts() ?: 0f
                    FpsRecordingManager.onFpsSample(
                        this@FpsOverlayService,
                        samplePkg,
                        currentFps,
                        appName,
                        batTemp,
                        batWatts,
                        cpuTemp = cpuTemp,
                        gpuTemp = gpuTemp,
                        cpuLoad = cpuLoad,
                        gpuLoad = gpuLoad
                    )

                    val recActive = FpsRecordingManager.isRecordingActive()
                    if (recActive != lastRecordingState || activePkg != lastForegroundPkgForAssistive) {
                        lastRecordingState = recActive
                        lastForegroundPkgForAssistive = activePkg
                        floatingToggleButton?.updateState()
                    }
                },
                onFallbackNeeded = {
                    android.util.Log.w("FpsOverlayService", "SurfaceFlinger collector failed, falling back to Choreographer")
                    stopSurfaceFlingerMeasuring()
                    startChoreographerMeasuring()
                }
            )
        } else {
            surfaceFlingerFpsMonitor?.setMethod(surfaceFlingerMethod)
        }
        surfaceFlingerFpsMonitor?.start()
    }

    private fun stopSurfaceFlingerMeasuring() {
        surfaceFlingerFpsMonitor?.stop()
        surfaceFlingerFpsMonitor = null
        detectedGraphicsApi = GraphicsApi.UNKNOWN
    }

    private fun updateSocThermalMonitoring() {
        val anyShizukuTempNeeded = showSocTemp || showCpuTemp || showGpuTemp || showNpuTemp || FpsRecordingManager.isRecordingActive()
        if (anyShizukuTempNeeded) {
            if (socThermalMonitor == null) {
                socThermalMonitor = SocThermalMonitor(
                    useRoot = useRoot,
                    wantNpu = showNpuTemp,
                    onSnapshotUpdate = { snapshot ->
                        socTemp = snapshot.soc ?: 0f
                        cpuTemp = snapshot.cpu ?: 0f
                        gpuTemp = snapshot.gpu ?: 0f
                        npuTemp = snapshot.npu ?: 0f
                        if (isOverlayVisible) {
                            updateOverlayText()
                        }
                    },
                    onUnavailable = {
                        var changed = false
                        if (socTemp != 0f) { socTemp = 0f; changed = true }
                        if (cpuTemp != 0f) { cpuTemp = 0f; changed = true }
                        if (gpuTemp != 0f) { gpuTemp = 0f; changed = true }
                        if (npuTemp != 0f) { npuTemp = 0f; changed = true }
                        if (changed && isOverlayVisible) {
                            updateOverlayText()
                        }
                    }
                )
            } else {
                socThermalMonitor?.setWantNpu(showNpuTemp)
            }
            socThermalMonitor?.start()
        } else {
            socThermalMonitor?.stop()
            socThermalMonitor = null
            socTemp = 0f
            cpuTemp = 0f
            gpuTemp = 0f
            npuTemp = 0f
            if (isOverlayVisible) {
                updateOverlayText()
            }
        }
    }

    /**
     * This code is the property of Romel Brosas (https://github.com/rdevz-ph/FPS-Meter-Android).
     * If you modify or reuse this code, please give appropriate credit to the author.
     */
    private fun updateDeviceLoadMonitoring() {
        val needed = showCpuLoad || showGpuLoad
        if (needed) {
            if (cpuGpuLoadMonitor == null) {
                cpuGpuLoadMonitor = CpuGpuLoadMonitor(
                    useRoot = useRoot,
                    needCpu = { showCpuLoad },
                    needGpu = { showGpuLoad },
                    onSnapshotUpdate = { snapshot ->
                        cpuLoad = snapshot.cpuLoad ?: -1f
                        gpuLoad = snapshot.gpuLoad ?: -1f
                        if (isOverlayVisible) {
                            updateOverlayText()
                        }
                    },
                    onUnavailable = {
                        var changed = false
                        if (cpuLoad != -1f) { cpuLoad = -1f; changed = true }
                        if (gpuLoad != -1f) { gpuLoad = -1f; changed = true }
                        if (changed && isOverlayVisible) {
                            updateOverlayText()
                        }
                    }
                )
            }
            cpuGpuLoadMonitor?.start()
        } else {
            cpuGpuLoadMonitor?.stop()
            cpuGpuLoadMonitor = null
            cpuLoad = -1f
            gpuLoad = -1f
            if (isOverlayVisible) {
                updateOverlayText()
            }
        }
    }

    private fun formatRamValue(bytes: Long, unit: RamUnit): String {
        return when (unit) {
            RamUnit.GB -> {
                val gb = bytes.toFloat() / (1024f * 1024f * 1024f)
                val formatted = String.format(Locale.US, "%.1f", gb)
                if (formatted.endsWith(".0")) {
                    "${formatted.substringBefore(".0")} GB"
                } else {
                    "$formatted GB"
                }
            }
            RamUnit.MB -> {
                val mb = bytes / (1024L * 1024L)
                "$mb MB"
            }
        }
    }

    private fun sampleRamUsage(): RamSample {
        var totalBytes = 0L
        var availBytes = 0L

        // Prefer reading /proc/meminfo directly for kernel-level accuracy and custom ROM compatibility
        try {
            val file = java.io.File("/proc/meminfo")
            if (file.exists() && file.canRead()) {
                var memTotalKb = 0L
                var memAvailKb = 0L
                var memFreeKb = 0L
                var buffersKb = 0L
                var cachedKb = 0L

                file.useLines { lines ->
                    for (line in lines) {
                        if (line.startsWith("MemTotal:")) {
                            memTotalKb = parseMeminfoKb(line)
                        } else if (line.startsWith("MemAvailable:")) {
                            memAvailKb = parseMeminfoKb(line)
                        } else if (line.startsWith("MemFree:")) {
                            memFreeKb = parseMeminfoKb(line)
                        } else if (line.startsWith("Buffers:")) {
                            buffersKb = parseMeminfoKb(line)
                        } else if (line.startsWith("Cached:")) {
                            cachedKb = parseMeminfoKb(line)
                        }
                    }
                }

                if (memTotalKb > 0L) {
                    totalBytes = memTotalKb * 1024L
                    availBytes = if (memAvailKb > 0L) {
                        memAvailKb * 1024L
                    } else {
                        (memFreeKb + buffersKb + cachedKb) * 1024L
                    }
                }
            }
        } catch (_: Exception) {
        }

        // Fallback to ActivityManager.MemoryInfo if /proc/meminfo was unreadable
        if (totalBytes <= 0L) {
            try {
                val actManager = getSystemService(ACTIVITY_SERVICE) as? ActivityManager
                val memInfo = ActivityManager.MemoryInfo()
                actManager?.getMemoryInfo(memInfo)
                totalBytes = memInfo.totalMem
                availBytes = memInfo.availMem
            } catch (_: Exception) {
            }
        }

        if (totalBytes <= 0L) return RamSample()

        // Clamp availBytes to totalBytes to protect against buggy ROM/kernel reports
        availBytes = availBytes.coerceIn(0L, totalBytes)
        val usedBytes = (totalBytes - availBytes).coerceAtLeast(0L)

        val availPercent = ((availBytes.toDouble() / totalBytes.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
        val usedPercent = ((usedBytes.toDouble() / totalBytes.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)

        return RamSample(availBytes, usedBytes, totalBytes, availPercent, usedPercent)
    }

    private fun sampleSwapUsage(): SwapSample {
        var totalKb = 0L
        var freeKb = 0L
        try {
            val file = java.io.File("/proc/meminfo")
            if (file.exists() && file.canRead()) {
                file.useLines { lines ->
                    for (line in lines) {
                        if (line.startsWith("SwapTotal:")) {
                            totalKb = parseMeminfoKb(line)
                        } else if (line.startsWith("SwapFree:")) {
                            freeKb = parseMeminfoKb(line)
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }

        val totalBytes = totalKb * 1024L
        val freeBytes = freeKb * 1024L
        val usedBytes = (totalBytes - freeBytes).coerceAtLeast(0L)
        val usedPercent = if (totalBytes > 0L) {
            ((usedBytes.toDouble() / totalBytes.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
        } else 0

        return SwapSample(totalBytes, freeBytes, usedBytes, usedPercent)
    }

    private fun parseMeminfoKb(line: String): Long {
        val colonIdx = line.indexOf(':')
        if (colonIdx == -1) return 0L
        val kbStr = line.substring(colonIdx + 1).trimStart().substringBefore(' ').trim()
        return kbStr.toLongOrNull() ?: 0L
    }

    private fun updateRamMonitoring() {
        val needsMonitoring = showRam && (showAvailableRam || showUsedRam || showSwap)
        if (needsMonitoring) {
            if (ramMonitorJob == null || ramMonitorJob?.isActive != true) {
                ramMonitorJob = serviceScope.launch(Dispatchers.IO) {
                    while (isActive) {
                        val ramSample = if (showAvailableRam || showUsedRam) sampleRamUsage() else RamSample()
                        val swapSample = if (showSwap) sampleSwapUsage() else SwapSample()
                        withContext(Dispatchers.Main) {
                            lastRamSample = ramSample
                            lastSwapSample = swapSample
                            if (isOverlayVisible) {
                                updateOverlayText()
                            }
                        }
                        delay(2000L)
                    }
                }
            }
        } else {
            ramMonitorJob?.cancel()
            ramMonitorJob = null
            lastRamSample = RamSample()
            lastSwapSample = SwapSample()
            if (isOverlayVisible) {
                updateOverlayText()
            }
        }
    }

    private fun buildNotification(): Notification {
        val tapIntent = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stopIntent = PendingIntent.getService(this, 1, Intent(this, FpsOverlayService::class.java).apply { action = ACTION_STOP }, PendingIntent.FLAG_IMMUTABLE)
        val toggleIntent = PendingIntent.getService(this, 2, Intent(this, FpsOverlayService::class.java).apply { action = ACTION_TOGGLE_VISIBILITY }, PendingIntent.FLAG_IMMUTABLE)

        val toggleLabel = if (isOverlayVisible) getString(R.string.notif_action_hide) else getString(R.string.notif_action_show)
        val statusText = if (isOverlayVisible) getString(R.string.notif_status_visible) else getString(R.string.notif_status_hidden)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(statusText)
            .setSmallIcon(R.mipmap.ic_launcher_foreground)
            .setContentIntent(tapIntent)
            .addAction(0, toggleLabel, toggleIntent)
            .addAction(0, getString(R.string.notif_action_stop), stopIntent)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    private class SpaceSpan(private val widthPx: Int) : ReplacementSpan() {
        override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
            return widthPx
        }

        override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
            // Transparent spacer
        }
    }

    private inner class OverlayTextView(context: Context) : TextView(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            val currentText = text
            if (!currentText.isNullOrEmpty()) {
                val desiredTextWidth = ceil(Layout.getDesiredWidth(currentText, paint)).toInt() +
                        compoundPaddingLeft + compoundPaddingRight
                if (desiredTextWidth > measuredWidth) {
                    val specSize = MeasureSpec.getSize(widthMeasureSpec)
                    val state = if (specSize in 1 until desiredTextWidth) {
                        MEASURED_STATE_TOO_SMALL
                    } else {
                        0
                    }
                    setMeasuredDimension(
                        resolveSizeAndState(desiredTextWidth, widthMeasureSpec, state),
                        measuredHeightAndState
                    )
                }
            }
        }
    }

    private inner class DragTouchListener : View.OnTouchListener {
        private var initX = 0
        private var initY = 0
        private var touchX = 0f
        private var touchY = 0f
        private var isDragging = false
        private var lastTapTime = 0L

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = layoutParams.x
                    initY = layoutParams.y
                    touchX = event.rawX
                    touchY = event.rawY
                    isDragging = false
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) {
                        isDragging = true
                    }
                    if (isDragging) {
                        // Update internal position so manual drag is remembered
                        layoutParams.x = initX + dx
                        layoutParams.y = initY + dy
                        posX = layoutParams.x
                        posY = layoutParams.y
                        windowManager.updateViewLayout(overlayContainer, layoutParams)
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (isDragging) {
                        // Save the updated position to SharedPreferences
                        val saved = OverlaySettings.load(this@FpsOverlayService)
                        val updated = saved.copy(posX = posX, posY = posY)
                        OverlaySettings.save(this@FpsOverlayService, updated)
                    } else if (floatingToggleEnabled && autoHideFloatingBubble) {
                        val now = System.currentTimeMillis()
                        if (now - lastTapTime < 300L) {
                            lastTapTime = 0L
                            toggleOverlayVisibility()
                        } else {
                            lastTapTime = now
                        }
                    }
                    return true
                }
            }
            return false
        }
    }

    private inner class LoadRingsDragTouchListener : View.OnTouchListener {
        private var initX = 0
        private var initY = 0
        private var touchX = 0f
        private var touchY = 0f
        private var isDragging = false

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            val lp = loadRingsLayoutParams ?: return false
            val ringsView = loadRingsView ?: return false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = lp.x
                    initY = lp.y
                    touchX = event.rawX
                    touchY = event.rawY
                    isDragging = false
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) {
                        isDragging = true
                    }
                    if (isDragging) {
                        lp.x = initX + dx
                        lp.y = initY + dy
                        windowManager.updateViewLayout(ringsView, lp)
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (isDragging) {
                        getSharedPreferences("overlay_settings_prefs", Context.MODE_PRIVATE)
                            .edit()
                            .putInt("load_rings_pos_x", lp.x)
                            .putInt("load_rings_pos_y", lp.y)
                            .apply()
                    }
                    return true
                }
            }
            return false
        }
    }

    override fun onDestroy() {
        isDestroyed = true
        isRunning = false
        isAutoStarted = false
        super.onDestroy()
        if (instance === this) {
            instance = null
        }
        serviceScope.cancel()
        stopNoFpsTicker()
        stopChoreographerMeasuring()
        stopSurfaceFlingerMeasuring()
        socThermalMonitor?.stop()
        socThermalMonitor = null
        cpuGpuLoadMonitor?.stop()
        cpuGpuLoadMonitor = null
        ramMonitorJob?.cancel()
        ramMonitorJob = null
        FpsRecordingManager.endCurrentSession(this)
        batteryMonitor?.stop()
        batteryMonitor = null
        if (::overlayContainer.isInitialized) {
            try {
                windowManager.removeViewImmediate(overlayContainer)
            } catch (e: Exception) {
                try {
                    windowManager.removeView(overlayContainer)
                } catch (_: Exception) {
                    // Ignore
                }
            }
        }
        removeLoadRingsOverlay()
        floatingToggleButton?.hide()
        floatingToggleButton = null
        ShellHelper.closePersistentShell()

        FpsTileService.updateTile(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
