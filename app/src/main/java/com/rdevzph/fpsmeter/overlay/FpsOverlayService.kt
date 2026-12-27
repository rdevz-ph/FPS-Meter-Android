package com.rdevzph.fpsmeter.overlay

import android.app.ActivityManager
import android.app.Notification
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
        const val EXTRA_USE_ROOT = "use_root"

        @Volatile
        var instance: FpsOverlayService? = null
        var isRunning = false
        var isAutoStarted = false

        fun requestStart(context: Context, intent: Intent): Boolean {
            try {
                if (android.provider.Settings.canDrawOverlays(context)) {
                    context.startForegroundService(intent)
                    return true
                }
            } catch (_: SecurityException) {
                // A grant may have been revoked between selection and dispatch.
            } catch (_: IllegalStateException) {
                // Background foreground-service launches can be denied.
            }
            Toast.makeText(context, "Overlay start blocked. Open FPS Meter and check overlay access.", Toast.LENGTH_LONG).show()
            return false
        }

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
    private lateinit var overlayView: TextView
    private lateinit var layoutParams: WindowManager.LayoutParams
    private var floatingToggleButton: FloatingToggleButton? = null
    private val homePackage by lazy {
        packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    }
    private var observedPackage: String? = null
    private var observedAt = 0L
    private fun observe(pkg: String?): String? {
        observedAt = android.os.SystemClock.elapsedRealtime()
        observedPackage = ForegroundTarget.eligible(pkg,homePackage)
        return observedPackage
    }
    private var lastUseNextLine: Boolean? = null
    private var lastRecordingState: Boolean? = null
    private var lastForegroundPkgForAssistive: String? = null

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var choreoDetectorJob: Job? = null
    @Volatile private var choreoAt = 0L
    @Volatile private var choreoForegroundPkg: String? = null

    // Choreographer for frame timing
    private val choreographer = Choreographer.getInstance()
    private var frameCount = 0
    private var lastSampleTime = 0L
    private var currentFps = 0
    private var isOverlayVisible = true
    private var isChoreographerMeasuring = false

    // SurfaceFlinger privileged monitor via Shizuku
    private var surfaceFlingerFpsMonitor: SurfaceFlingerFpsMonitor? = null
    private var detectedGraphicsApi = GraphicsApi.UNKNOWN

    // Settings (with defaults)
    private var textColor = OverlaySettings.AUTO_COLOR
    private var textSizeSp = 14f
    private var overlayAlpha = 1.0f
    private var backgroundAlpha = 0.8f
    private var posX = 0
    private var posY = 100
    private var showFps = true
    private var showMs = false
    private var showTemp = false
    private var showSocTemp = false
    private var showCpuTemp = false
    private var showGpuTemp = false
    private var overlayGravity = Gravity.TOP or Gravity.START
    private var floatingToggleEnabled = false
    private var autoHideFloatingBubble = false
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
    private var useRoot = false

    private var heavyMetricsPerCore = false // <-- ADD
    private var heavyMetricsGpuClock = false // <-- ADD
    private var perCoreLoads = IntArray(8) { 0 } // <-- ADD
    private var gpuClockMhz = 0 // <-- ADD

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
    private var socThermalMonitor: SocThermalMonitor? = null

    // --- VARIABLES FOR CPU/GPU LOAD ---
    private var cpuLoad = -1
    private fun cpuLoadText() = if (cpuLoad >= 0) "$cpuLoad%" else "N/A"
    private fun gpuLoadText() = when {
        gpuLoad < 0 -> "N/A"
        gpuLoadSample == com.rdevzph.fpsmeter.util.GpuMeasurement.WORK_ESTIMATE -> "UID work ~$gpuLoad%"
        else -> "$gpuLoad%"
    }
    private var gpuLoad = -1
    private var gpuLoadSample = -1
    private var hardwareLoadJob: Job? = null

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
                if (isOverlayVisible) {
                    updateOverlayText()
                }

                // In-memory FPS recording integration
                val samplePkg = observe(choreoForegroundPkg?.takeIf { android.os.SystemClock.elapsedRealtime() - choreoAt in 0..2500 })
                val appName = samplePkg?.let { getAppNameForPackage(it) }
                val batTemp = batteryMonitor?.getTemperature() ?: 0f
                val batWatts = batteryMonitor?.getPowerWatts() ?: 0f
                FpsRecordingManager.setSessionMeta(detectedGraphicsApi.name, surfaceFlingerFpsMonitor?.isApiAssumed() ?: false, DeviceHardwareHelper.getGpuSourceName(), DeviceHardwareHelper.getCoreClusters())
                FpsRecordingManager.onFpsSample(
                    this@FpsOverlayService,
                    samplePkg,
                    currentFps,
                    appName,
                    batTemp,
                    batWatts,
                    cpuTemp = cpuTemp,
                    gpuTemp = gpuTemp, cpuLoad = cpuLoad, gpuLoad = gpuLoadSample,
                    worstFrameMs = surfaceFlingerFpsMonitor?.getLastWorstFrameMs() ?: 0,
                    framesOver40 = surfaceFlingerFpsMonitor?.getLastFramesOver40() ?: 0,
                    coreLoads = perCoreLoads,
                    gpuClockMhz = gpuClockMhz
                )

                val recActive = FpsRecordingManager.isRecordingActive()
                if (recActive != lastRecordingState || samplePkg != lastForegroundPkgForAssistive) {
                    lastRecordingState = recActive
                    lastForegroundPkgForAssistive = samplePkg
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
        useRoot = saved.useRoot
        heavyMetricsPerCore = saved.heavyMetricsPerCore // <-- ADD
        heavyMetricsGpuClock = saved.heavyMetricsGpuClock // <-- ADD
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
        startHardwareLoadMonitoring()

        FpsTileService.updateTile(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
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

        try {
            if (!android.provider.Settings.canDrawOverlays(this)) throw SecurityException("Overlay access revoked")
            if (!::overlayView.isInitialized) {
                startForeground(NOTIF_ID, buildNotification())
                createOverlayView()
                startMeasuring()
            } else {
                updateOverlayAppearance()
            }

            syncFloatingToggleButton()
        } catch (failure: RuntimeException) {
            if (failure !is SecurityException && failure !is IllegalStateException &&
                failure !is WindowManager.BadTokenException && failure !is WindowManager.InvalidDisplayException) throw failure
            stop(this)
            Toast.makeText(this, "Overlay unavailable. Check display and overlay permission.", Toast.LENGTH_LONG).show()
            return START_NOT_STICKY
        }
        FpsTileService.updateTile(this)

        return START_STICKY
    }

    private fun getActiveGamePackage(): String? =
        observedPackage?.takeIf { android.os.SystemClock.elapsedRealtime() - observedAt in 0..2500 }

    private fun getActiveGameName(): String {
        val pkg = getActiveGamePackage() ?: return getString(R.string.no_active_game)
        return getAppNameForPackage(pkg)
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

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        floatingToggleButton?.resize()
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
                    verifyTarget = { expected, callback ->
                        serviceScope.launch {
                            val current = kotlinx.coroutines.withContext(Dispatchers.IO) { runCatching { getChoreoForegroundPackage() }.getOrNull() }
                            callback(expected == current && expected == getActiveGamePackage())
                        }
                    },
                    getActivePackage = { getActiveGamePackage() },
                    getActiveGameName = { getActiveGameName() },
                    isGameRecordingConfigured = { isGameRecordingConfigured() },
                    onReturnToApp = { returnToApp() },
                    initialAlpha = floatingBubbleAlpha
                )
            }
            floatingToggleButton?.setAlpha(floatingBubbleAlpha)
            floatingToggleButton?.updateState()
            if (autoHideFloatingBubble && isOverlayVisible) {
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
        if (::overlayView.isInitialized) {
            overlayView.visibility = if (isOverlayVisible) View.VISIBLE else View.GONE
        }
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
        if (intent.hasExtra(EXTRA_GRAVITY)) {
            overlayGravity = intent.getIntExtra(EXTRA_GRAVITY, overlayGravity)
        }
        if (intent.hasExtra(EXTRA_FLOATING_TOGGLE)) {
            floatingToggleEnabled = intent.getBooleanExtra(EXTRA_FLOATING_TOGGLE, floatingToggleEnabled)
        }
        if (intent.hasExtra(EXTRA_AUTO_HIDE_FLOATING_BUBBLE)) {
            autoHideFloatingBubble = intent.getBooleanExtra(EXTRA_AUTO_HIDE_FLOATING_BUBBLE, autoHideFloatingBubble)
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
        if (intent.hasExtra(EXTRA_USE_ROOT)) {
            val newUseRoot = intent.getBooleanExtra(EXTRA_USE_ROOT, useRoot)
            if (newUseRoot != useRoot) {
                useRoot = newUseRoot
                surfaceFlingerFpsMonitor?.setUseRoot(useRoot)
                socThermalMonitor?.setUseRoot(useRoot)
            }
        }
    }

    private fun createOverlayBackgroundDrawable(isMultiLine: Boolean): GradientDrawable {
        val bgAlphaInt = (backgroundAlpha.coerceIn(0f, 1f) * 255).toInt()
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = if (overlayStyle == OverlayStyle.MSI_AFTERBURNER) {
                16f
            } else if (isMultiLine) {
                32f
            } else {
                1000f
            }
            val bgColor = if (overlayStyle == OverlayStyle.MSI_AFTERBURNER) {
                Color.argb(bgAlphaInt, 20, 24, 32)
            } else {
                Color.argb(bgAlphaInt, 17, 17, 17)
            }
            setColor(bgColor)
        }
    }

    private fun updateOverlayAppearance() {
        if (::overlayView.isInitialized) {
            overlayView.post {
                overlayView.textSize = textSizeSp
                overlayView.typeface = Typeface.DEFAULT_BOLD
                overlayView.gravity = if (overlayStyle == OverlayStyle.MSI_AFTERBURNER && !singleLineOverlay) Gravity.START else Gravity.CENTER
                if (singleLineOverlay) {
                    overlayView.setSingleLine(true)
                    overlayView.maxLines = 1
                    isOverlaySingleLineApplied = true
                } else {
                    overlayView.setSingleLine(false)
                    overlayView.maxLines = Int.MAX_VALUE
                    isOverlaySingleLineApplied = false
                }
                val isMulti = if (overlayStyle == OverlayStyle.MSI_AFTERBURNER) !singleLineOverlay else (lastUseNextLine == true)
                overlayView.background = createOverlayBackgroundDrawable(isMulti)
                if (overlayStyle == OverlayStyle.MSI_AFTERBURNER) {
                    if (singleLineOverlay) {
                        overlayView.setPadding(24, 8, 24, 8)
                    } else {
                        overlayView.setPadding(24, 14, 24, 14)
                    }
                } else if (isMulti) {
                    overlayView.setPadding(28, 12, 28, 12)
                } else {
                    overlayView.setPadding(24, 8, 24, 8)
                }
                overlayView.alpha = 1.0f
                val shadowAlpha = (255 * overlayAlpha.coerceIn(0.1f, 1.0f)).roundToInt()
                overlayView.setShadowLayer(2f, 0f, 0f, Color.argb(shadowAlpha, 0, 0, 0))

                layoutParams.gravity = overlayGravity
                layoutParams.x = posX
                layoutParams.y = posY
                windowManager.updateViewLayout(overlayView, layoutParams)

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

        val isMulti = if (overlayStyle == OverlayStyle.MSI_AFTERBURNER) !singleLineOverlay else false
        overlayView = OverlayTextView(this).apply {
            background = createOverlayBackgroundDrawable(isMulti)
            textSize = textSizeSp
            typeface = Typeface.DEFAULT_BOLD
            alpha = 1.0f
            gravity = if (overlayStyle == OverlayStyle.MSI_AFTERBURNER && !singleLineOverlay) Gravity.START else Gravity.CENTER
            setLineSpacing(4f, 1f)
            if (singleLineOverlay) {
                setSingleLine(true)
                maxLines = 1
                isOverlaySingleLineApplied = true
            } else {
                setSingleLine(false)
                maxLines = Int.MAX_VALUE
                isOverlaySingleLineApplied = false
            }
            if (overlayStyle == OverlayStyle.MSI_AFTERBURNER) {
                if (singleLineOverlay) {
                    setPadding(24, 8, 24, 8)
                } else {
                    setPadding(24, 14, 24, 14)
                }
            } else {
                setPadding(24, 8, 24, 8)
            }
            val shadowAlpha = (255 * overlayAlpha.coerceIn(0.1f, 1.0f)).roundToInt()
            setShadowLayer(2f, 0f, 0f, Color.argb(shadowAlpha, 0, 0, 0))
            setOnTouchListener(DragTouchListener())
        }

        windowManager.addView(overlayView, layoutParams)
        updateOverlayText()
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
                (if (hasCpu) 1 else 0) +
                (if (hasGpu) 1 else 0) +
                (if (hasSoc) 1 else 0) +
                (if (hasBattBoth) 1 else ((if (hasBatt) 1 else 0) + (if (hasBattLevel) 1 else 0))) +
                (if (hasBattPower) 1 else 0) +
                (if (hasSwap) 1 else 0)

        val hasThermals = hasCpu || hasGpu || hasSoc || hasBatt || hasBattLevel || hasBattPower
        val useNextLine = !singleLineOverlay && ((extraOverlayCount > 3 && hasThermals) || (hasRam && hasThermals) || (hasSwap && hasThermals))
        val isMultiLine = !singleLineOverlay && (useNextLine || hasRam || hasSwap)

        val ssb = SpannableStringBuilder()

        if (overlayStyle == OverlayStyle.MSI_AFTERBURNER) {
            val socModel = DeviceHardwareHelper.getSocModel()
            val cpuFreq = DeviceHardwareHelper.getCpuFrequencyMhz()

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
                separator: String? = null
            ) {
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

            // 2. GPU row
            if (hasGpu) {
                newLine()
                val gpuTempStr = if (gpuTemp > 0f) {
                    if (singleLineOverlay) String.format(Locale.US, "%.1f°C", gpuTemp) else String.format(Locale.US, "%.1f °C", gpuTemp)
                } else {
                    if (singleLineOverlay) "--°C" else "-- °C"
                }
                val gpuCells = mutableListOf(gpuTempStr to colorVal)
                gpuCells.add((gpuLoadText()) to colorVal) // <--- UPDATED LOAD
                appendRow("GPU", colorGpu, gpuCells)
            }

            // 3. CPU row
            if (hasCpu) {
                newLine()
                val cpuTempStr = if (cpuTemp > 0f) {
                    if (singleLineOverlay) String.format(Locale.US, "%.1f°C", cpuTemp) else String.format(Locale.US, "%.1f °C", cpuTemp)
                } else {
                    if (singleLineOverlay) "--°C" else "-- °C"
                }
                val cpuCells = mutableListOf(cpuTempStr to colorVal)
                if (cpuFreq > 0) {
                    val freqStr = if (singleLineOverlay) "${cpuFreq}MHz" else "$cpuFreq MHz"
                    cpuCells.add(freqStr to colorVal)
                }
                cpuCells.add(cpuLoadText() to colorVal) // <--- ADDED LOAD
                appendRow("CPU", colorCpu, cpuCells)
            }

            // 4. SoC Temp row
            if (hasSoc) {
                newLine()
                val socTempStr = if (socTemp > 0f) {
                    if (singleLineOverlay) String.format(Locale.US, "%.1f°C", socTemp) else String.format(Locale.US, "%.1f °C", socTemp)
                } else {
                    if (singleLineOverlay) "--°C" else "-- °C"
                }
                appendRow("SOC", colorSocTag, listOf(socTempStr to colorVal))
            }

            // 5. BAT row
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
                appendRow("BAT", colorBat, batCells)
            }

            // 6. RAM row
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
                        appendRow("RAM", colorRam, listOf(availStr to colorVal, usedStr to colorVal), separator = " | ")
                    } else if (showAvailableRam) {
                        appendRow("RAM", colorRam, listOf(availStr to colorVal))
                    } else if (showUsedRam) {
                        appendRow("RAM", colorRam, listOf(usedStr to colorVal))
                    }
                } else {
                    if (showAvailableRam && showUsedRam) {
                        appendRow("RAM", colorRam, listOf(availStr to colorVal))
                        ssb.append("\n")
                        val indentStart = ssb.length
                        ssb.append(" ")
                        ssb.setSpan(SpaceSpan(standardHeaderWidth), indentStart, ssb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                        ssb.append(usedStr, colorVal, StyleSpan(Typeface.BOLD))
                    } else if (showAvailableRam) {
                        appendRow("RAM", colorRam, listOf(availStr to colorVal))
                    } else if (showUsedRam) {
                        appendRow("RAM", colorRam, listOf(usedStr to colorVal))
                    }
                }
            }

            // 7. SWP row
            if (hasSwap) {
                val swapStr = if (lastSwapSample.totalBytes > 0L) {
                    "${formatRamValue(lastSwapSample.usedBytes, ramUnit)} (${lastSwapSample.usedPercent}%)"
                } else {
                    if (ramUnit == RamUnit.MB) "0 MB (0%)" else "0.0 GB (0%)"
                }
                newLine()
                appendRow("SWP", colorSwap, listOf(swapStr to colorVal))
            }

            // 8. FPS row
            if (showFps) {
                newLine()
                val fpsStr = "$fps FPS"
                val fpsColor = if (textColor == OverlaySettings.AUTO_COLOR) colorVal else fpsValueColor
                val fpsCells = mutableListOf(fpsStr to fpsColor)
                if (hasApi && detectedGraphicsApi != GraphicsApi.UNKNOWN) {
                    fpsCells.add(detectedGraphicsApi.shortLabel to colorApi)
                }
                if (hasMs && fps > 0) {
                    val msStr = if (singleLineOverlay) "${(1000f / fps).roundToInt()}ms" else "${(1000f / fps).roundToInt()} ms"
                    fpsCells.add(msStr to colorVal)
                }
                appendRow("FPS", colorFps, fpsCells)
            }

            if (ssb.isEmpty()) {
                ssb.append("--", colorVal, StyleSpan(Typeface.BOLD))
            }

            val isMulti = !singleLineOverlay
            overlayView.post {
                if (lastUseNextLine != isMulti) {
                    lastUseNextLine = isMulti
                    overlayView.background = createOverlayBackgroundDrawable(isMulti)
                    if (isMulti) {
                        overlayView.setPadding(24, 14, 24, 14)
                    } else {
                        overlayView.setPadding(24, 8, 24, 8)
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
            }
            return
        }

        if (showFps) {
            ssb.append("FPS ", labelColor, StyleSpan(Typeface.BOLD))
            ssb.append("$fps", fpsValueColor, StyleSpan(Typeface.BOLD))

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
                ssb.append("MS ", labelColor, StyleSpan(Typeface.BOLD))
                ssb.append("${(1000f / fps).roundToInt()}", valueColor, StyleSpan(Typeface.BOLD))
            }
        }

        if (hasThermals) {
            if (showFps && useNextLine) {
                ssb.append("\n")
            }
            var isFirstThermalOnLine = if (showFps) useNextLine else true
            val tagSpace = if (singleLineOverlay) "\u00A0" else " "
            fun appendThermal(tag: String, value: String) {
                if (!isFirstThermalOnLine) {
                    ssb.append("  |  ", Color.GRAY)
                }
                ssb.append("$tag$tagSpace", labelColor, StyleSpan(Typeface.BOLD))
                ssb.append(value, valueColor, StyleSpan(Typeface.BOLD))
                isFirstThermalOnLine = false
            }

            if (hasCpu) {
                // --- ADDED CPU LOAD HERE ---
                val cpuDisplay = if (cpuTemp > 0f) "${cpuTemp}°C ${cpuLoadText()}" else "--°C"
                appendThermal("CPU", cpuDisplay)
            }
            if (hasGpu) {
                // --- UPDATED GPU LOAD HERE ---
                val loadText = gpuLoadText()
                val gpuDisplay = if (gpuTemp > 0f) "${gpuTemp}°C $loadText" else "--°C"
                appendThermal("GPU", gpuDisplay)
            }
            if (hasSoc) {
                val socDisplay = if (socTemp > 0f) "${socTemp}°C" else "--°C"
                appendThermal("SOC", socDisplay)
            }
            val powerSuffix = if (hasBattPower) {
                val p = batteryMonitor?.getPowerText(singleLineOverlay, showBatteryCurrent)
                if (p != null) (if (singleLineOverlay) "\u00A0$p" else " $p") else ""
            } else ""

            if (hasBattBoth) {
                val levelDisplay = if (batteryLevel >= 0) "${batteryLevel}%" else "--%"
                val tempDisplay = if (batteryTemp > 0f) "${batteryTemp}°C" else "--°C"
                val valueSep = if (singleLineOverlay) "\u00A0" else " "
                appendThermal("BAT", "$tempDisplay$valueSep($levelDisplay)$powerSuffix")
            } else if (hasBatt) {
                appendThermal("BATT", "${batteryTemp}°C$powerSuffix")
            } else if (hasBattLevel) {
                val levelDisplay = if (batteryLevel >= 0) "${batteryLevel}%" else "--%"
                appendThermal("BAT", "$levelDisplay$powerSuffix")
            } else if (hasBattPower) {
                val p = batteryMonitor?.getPowerText(singleLineOverlay, showBatteryCurrent) ?: "--W"
                appendThermal("BAT", p)
            }
        }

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
                    ssb.append("RAM:\u00A0", labelColor, StyleSpan(Typeface.BOLD))
                    ssb.append(availStr, valueColor, StyleSpan(Typeface.BOLD))
                    ssb.append(" | ", Color.GRAY)
                    ssb.append(usedStr, valueColor, StyleSpan(Typeface.BOLD))
                } else {
                    ssb.append("RAM: ", labelColor, StyleSpan(Typeface.BOLD))
                    ssb.append(availStr, valueColor, StyleSpan(Typeface.BOLD))
                    ssb.append("\n")
                    val indentStart = ssb.length
                    ssb.append(" ")
                    val prefixWidth = overlayView.paint.measureText("RAM: ").toInt()
                    ssb.setSpan(SpaceSpan(prefixWidth), indentStart, ssb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    ssb.append(usedStr, valueColor, StyleSpan(Typeface.BOLD))
                }
            } else if (showAvailableRam) {
                val ramTagSpace = if (singleLineOverlay) "\u00A0" else " "
                ssb.append("RAM:$ramTagSpace", labelColor, StyleSpan(Typeface.BOLD))
                ssb.append(availStr, valueColor, StyleSpan(Typeface.BOLD))
            } else if (showUsedRam) {
                val ramTagSpace = if (singleLineOverlay) "\u00A0" else " "
                ssb.append("RAM:$ramTagSpace", labelColor, StyleSpan(Typeface.BOLD))
                ssb.append(usedStr, valueColor, StyleSpan(Typeface.BOLD))
            }
        }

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

            val swapTagSpace = if (singleLineOverlay) "\u00A0" else " "
            ssb.append("SWP:$swapTagSpace", labelColor, StyleSpan(Typeface.BOLD))
            ssb.append(swapStr, valueColor, StyleSpan(Typeface.BOLD))
        }

        if (ssb.isEmpty()) {
            ssb.append("--", valueColor, StyleSpan(Typeface.BOLD))
        }

        overlayView.post {
            if (lastUseNextLine != isMultiLine) {
                lastUseNextLine = isMultiLine
                overlayView.background = createOverlayBackgroundDrawable(isMultiLine)
                if (isMultiLine) {
                    overlayView.setPadding(28, 12, 28, 12)
                } else {
                    overlayView.setPadding(24, 8, 24, 8)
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
                delay(200L)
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
                    if (isActive) { choreoForegroundPkg = pkg; choreoAt = android.os.SystemClock.elapsedRealtime() }
                } catch (e: CancellationException) {
                    break
                } catch (e: Exception) {
                    if (isActive) choreoForegroundPkg = null
                }
                delay(1000L)
            }
        }
    }

    private fun stopChoreoForegroundDetection() {
        choreoDetectorJob?.cancel()
        choreoDetectorJob = null
        choreoForegroundPkg = null
        observe(null)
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
        if (!isPrivilegedAvailable()) return FpsAccessibilityService.currentForegroundPackage
        return ForegroundTarget.eligible(ForegroundTarget.resolve(
            runPrivilegedShellCommand("dumpsys window | grep mCurrentFocus")) {
            runPrivilegedShellCommand("dumpsys activity activities | grep -E 'topResumedActivity|mResumedActivity|ResumedActivity'")
        }, homePackage)
    }

    private fun runPrivilegedShellCommand(command: String): String {
        return com.rdevzph.fpsmeter.util.ShellHelper.runShellCommand(command, useRoot)
    }

    private fun startSurfaceFlingerMeasuring() {
        if (surfaceFlingerFpsMonitor == null) {
            surfaceFlingerFpsMonitor = SurfaceFlingerFpsMonitor(
                homePackage = homePackage,
                method = surfaceFlingerMethod,
                useRoot = useRoot,
                onFpsUpdate = { fps, _, api, _, fgPkg ->
                    currentFps = fps
                    detectedGraphicsApi = api
                    if (isOverlayVisible) {
                        updateOverlayText()
                    }

                    val samplePkg = observe(fgPkg)
                    val appName = samplePkg?.let { getAppNameForPackage(it) }
                    val batTemp = batteryMonitor?.getTemperature() ?: 0f
                    val batWatts = batteryMonitor?.getPowerWatts() ?: 0f
                    FpsRecordingManager.setSessionMeta(detectedGraphicsApi.name, surfaceFlingerFpsMonitor?.isApiAssumed() ?: false, DeviceHardwareHelper.getGpuSourceName(), DeviceHardwareHelper.getCoreClusters())
                    FpsRecordingManager.onFpsSample(
                        this@FpsOverlayService,
                        samplePkg,
                        currentFps,
                        appName,
                        batTemp,
                        batWatts,
                        cpuTemp = cpuTemp,
                        gpuTemp = gpuTemp, cpuLoad = cpuLoad, gpuLoad = gpuLoadSample,
                    worstFrameMs = surfaceFlingerFpsMonitor?.getLastWorstFrameMs() ?: 0,
                    framesOver40 = surfaceFlingerFpsMonitor?.getLastFramesOver40() ?: 0,
                    coreLoads = perCoreLoads,
                    gpuClockMhz = gpuClockMhz
                    )

                    val recActive = FpsRecordingManager.isRecordingActive()
                    if (recActive != lastRecordingState || samplePkg != lastForegroundPkgForAssistive) {
                        lastRecordingState = recActive
                        lastForegroundPkgForAssistive = samplePkg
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
        observe(null)
        detectedGraphicsApi = GraphicsApi.UNKNOWN
    }

    private fun updateSocThermalMonitoring() {
        val anyShizukuTempNeeded = showSocTemp || showCpuTemp || showGpuTemp || FpsRecordingManager.isRecordingActive()
        if (anyShizukuTempNeeded) {
            if (socThermalMonitor == null) {
                socThermalMonitor = SocThermalMonitor(
                    useRoot = useRoot,
                    onSnapshotUpdate = { snapshot ->
                        socTemp = snapshot.soc ?: 0f
                        cpuTemp = snapshot.cpu ?: 0f
                        // We still take gpuTemp from here if available, but the hardware loop also updates it
                        gpuTemp = snapshot.gpu ?: gpuTemp
                        if (isOverlayVisible) {
                            updateOverlayText()
                        }
                    },
                    onUnavailable = {
                        var changed = false
                        if (socTemp != 0f) { socTemp = 0f; changed = true }
                        if (cpuTemp != 0f) { cpuTemp = 0f; changed = true }
                        if (gpuTemp != 0f) { gpuTemp = 0f; changed = true }
                        if (changed && isOverlayVisible) {
                            updateOverlayText()
                        }
                    }
                )
            }
            socThermalMonitor?.start()
        } else {
            socThermalMonitor?.stop()
            socThermalMonitor = null
            socTemp = 0f
            cpuTemp = 0f
            gpuTemp = 0f
            if (isOverlayVisible) {
                updateOverlayText()
            }
        }
    }

    // --- MONITORING FUNCTION FOR CPU/GPU LOAD ---
    // Only does any work while a CPU/GPU row is visible or a session is recording.
    private fun needHardwareLoad(): Boolean {
        return (isOverlayVisible && (showCpuTemp || showGpuTemp)) ||
                FpsRecordingManager.isRecordingActive()
    }

    private fun startHardwareLoadMonitoring() {
        hardwareLoadJob?.cancel()
        hardwareLoadJob = serviceScope.launch(Dispatchers.IO) {
            var wasActive = false
            while (isActive) {
                if (!needHardwareLoad()) {
                    wasActive = false
                    withContext(Dispatchers.Main) { cpuLoad = -1; perCoreLoads = IntArray(0); gpuLoad = -1; gpuLoadSample = -1 }
                    delay(1000L)
                    continue
                }
                if (!wasActive) {
                    DeviceHardwareHelper.resetLoadBaselines()
                    wasActive = true
                }
                val startedAt = android.os.SystemClock.elapsedRealtime()

                // Heavy metrics only while a session is recording. The switches are read fresh
                // each cycle, so flipping them takes effect without restarting the overlay.
                val heavy = OverlaySettings.load(this@FpsOverlayService)
                val recording = FpsRecordingManager.isRecordingActive()
                val wantCores = recording && heavy.heavyMetricsPerCore
                val wantClock = recording && heavy.heavyMetricsGpuClock

                val cpu = DeviceHardwareHelper.getCpuLoads(wantCores)
                val gLoad = DeviceHardwareHelper.getGpuLoadReading()
                val clock = if (wantClock) DeviceHardwareHelper.getGpuClockMhz() else -1

                withContext(Dispatchers.Main) {
                    cpuLoad = cpu.total
                    gpuLoad = gLoad.display
                    gpuLoadSample = gLoad.sample
                    perCoreLoads = cpu.cores
                    gpuClockMhz = clock
                    if (isOverlayVisible) {
                        updateOverlayText()
                    }
                }

                // Aim for one reading per second, however long the sampling took
                val spent = android.os.SystemClock.elapsedRealtime() - startedAt
                delay((1000L - spent).coerceAtLeast(100L))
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
        return try {
            val actManager = getSystemService(ACTIVITY_SERVICE) as? ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            actManager?.getMemoryInfo(memInfo)
            val totalBytes = memInfo.totalMem
            val availBytes = memInfo.availMem
            val usedBytes = (totalBytes - availBytes).coerceAtLeast(0L)
            val availPercent = if (totalBytes > 0L) {
                ((availBytes.toDouble() / totalBytes.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
            } else 0
            val usedPercent = if (totalBytes > 0L) {
                ((usedBytes.toDouble() / totalBytes.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
            } else 0
            RamSample(availBytes, usedBytes, totalBytes, availPercent, usedPercent)
        } catch (e: Exception) {
            RamSample()
        }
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
                        delay(1000L)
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
                        layoutParams.x = initX + dx
                        layoutParams.y = initY + dy
                        posX = layoutParams.x
                        posY = layoutParams.y
                        windowManager.updateViewLayout(overlayView, layoutParams)
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (isDragging) {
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

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) {
            instance = null
        }
        isRunning = false
        isAutoStarted = false
        serviceScope.cancel()
        stopNoFpsTicker()
        stopChoreographerMeasuring()
        stopSurfaceFlingerMeasuring()
        socThermalMonitor?.stop()
        socThermalMonitor = null
        ramMonitorJob?.cancel()
        ramMonitorJob = null

        // --- CLEANUP FOR LOAD MONITORING ---
        hardwareLoadJob?.cancel()
        hardwareLoadJob = null

        FpsRecordingManager.endCurrentSession(this)
        batteryMonitor?.stop()
        batteryMonitor = null
        if (::overlayView.isInitialized) {
            try {
                windowManager.removeView(overlayView)
            } catch (e: Exception) {
                // Ignore
            }
        }
        floatingToggleButton?.hide()
        floatingToggleButton = null

        FpsTileService.updateTile(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
