/*
 * FPS Meter Android
 * Copyright (c) 2026 Romel Brosas (https://github.com/rdevz-ph/FPS-Meter-Android)
 * SPDX-License-Identifier: MIT
 */

package com.rdevzph.fpsmeter

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalView
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelProvider
import com.rdevzph.fpsmeter.overlay.FpsOverlayService
import com.rdevzph.fpsmeter.ui.screen.MainScreen
import com.rdevzph.fpsmeter.ui.theme.AppThemeMode
import com.rdevzph.fpsmeter.ui.theme.FpsMeterTheme
import com.rdevzph.fpsmeter.util.LocaleHelper
import com.rdevzph.fpsmeter.viewmodel.FpsViewModel
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    private lateinit var viewModel: FpsViewModel

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        if (::viewModel.isInitialized) {
            viewModel.checkNotificationPermission(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        var keepSplash = true
        val splashScreen = installSplashScreen()
        splashScreen.setKeepOnScreenCondition { keepSplash }

        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        createNotificationChannel()

        viewModel = ViewModelProvider(
            this,
            FpsViewModel.Factory(packageManager, this)
        ).get(FpsViewModel::class.java)

        // Request POST_NOTIFICATIONS on Android 13+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setContent {
            val themeSettings by viewModel.themeSettings.collectAsState()
            val isDark = when (themeSettings.themeMode) {
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
                AppThemeMode.DARK -> true
                AppThemeMode.LIGHT -> false
            }
            val isAmoled = themeSettings.amoledDark && isDark
            val view = LocalView.current
            SideEffect {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !isDark
                controller.isAppearanceLightNavigationBars = !isDark
            }

            FpsMeterTheme(
                darkTheme = isDark,
                dynamicColor = themeSettings.dynamicColor,
                isAmoled = isAmoled,
                glassUi = themeSettings.glassUi
            ) {
                var showSplash by remember { mutableStateOf(true) }

                LaunchedEffect(Unit) {
                    keepSplash = false
                    delay(1200)
                    showSplash = false
                }

                MainScreen(
                    viewModel = viewModel,
                    showSplash = showSplash,
                    currentLanguage = remember { LocaleHelper.getLanguage(this@MainActivity) },
                    onLanguageChange = { language ->
                        LocaleHelper.setLanguage(this@MainActivity, language)
                        recreate()
                    },
                    onStartOverlay = { startOverlayService() },
                    onStopOverlay = { stopOverlayService() }
                )
            }
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            FpsOverlayService.CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(channel)
    }

    private fun startOverlayService() {
        val intent = Intent(this, FpsOverlayService::class.java)
        startForegroundService(intent)
    }

    private fun stopOverlayService() {
        stopService(Intent(this, FpsOverlayService::class.java))
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshStatus()
        viewModel.checkOverlayPermission(this)
        viewModel.checkBatteryOptimization(this)
        viewModel.checkNotificationPermission(this)
        viewModel.checkAccessibilityService(this)
    }
}
