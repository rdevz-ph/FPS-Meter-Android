/*
 * FPS Meter Android
 * Copyright (c) 2026 Romel Brosas (https://github.com/rdevz-ph/FPS-Meter-Android)
 * SPDX-License-Identifier: MIT
 */

package com.rdevzph.fpsmeter.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.rdevzph.fpsmeter.overlay.FpsOverlayService
import com.rdevzph.fpsmeter.viewmodel.OverlaySettings

/**
 * Handles device boot broadcast to automatically launch the FPS overlay
 * if enabled in settings and overlay permission is granted.
 */
class BootReceiver : BroadcastReceiver() {
    companion object {
        private const val TAG = "BootReceiver"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == "android.intent.action.QUICKBOOT_POWERON" ||
            action == "com.htc.intent.action.QUICKBOOT_POWERON"
        ) {
            Log.i(TAG, "Boot event received: $action")
            val settings = OverlaySettings.load(context)
            if (!settings.startOnBoot) {
                Log.i(TAG, "Start on boot is disabled in settings")
                return
            }

            if (!Settings.canDrawOverlays(context)) {
                Log.w(TAG, "Cannot start overlay on boot: overlay permission not granted")
                return
            }

            try {
                val serviceIntent = Intent(context, FpsOverlayService::class.java).apply {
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
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(serviceIntent)
                } else {
                    context.startService(serviceIntent)
                }
                Log.i(TAG, "FpsOverlayService started on boot successfully")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start FpsOverlayService on boot", e)
            }
        }
    }
}

