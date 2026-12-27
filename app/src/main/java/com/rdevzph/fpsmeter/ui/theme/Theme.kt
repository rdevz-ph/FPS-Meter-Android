/*
 * FPS Meter Android
 * Copyright (c) 2026 Romel Brosas (https://github.com/rdevz-ph/FPS-Meter-Android)
 * SPDX-License-Identifier: MIT
 */

package com.rdevzph.fpsmeter.ui.theme

import com.rdevzph.fpsmeter.R

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider

val LocalGlassUi = staticCompositionLocalOf { false }
val LocalIsDarkTheme = staticCompositionLocalOf { true }

@Composable
fun glassBorder(alphaMultiplier: Float = 1f): BorderStroke? {
    if (!LocalGlassUi.current) return null
    val isDark = LocalIsDarkTheme.current
    val color = if (isDark) {
        Color.White.copy(alpha = (0.14f * alphaMultiplier).coerceIn(0f, 1f))
    } else {
        Color.Black.copy(alpha = (0.11f * alphaMultiplier).coerceIn(0f, 1f))
    }
    return BorderStroke(0.5.dp, color)
}

@Composable
fun glassCardContainerColor(): Color {
    if (!LocalGlassUi.current) return MaterialTheme.colorScheme.surface
    return if (LocalIsDarkTheme.current) {
        Color(0xFF161C26).copy(alpha = 0.52f)
    } else {
        Color.White.copy(alpha = 0.76f)
    }
}

@Composable
fun glassCardBorder(): BorderStroke {
    return if (LocalGlassUi.current) {
        val color = if (LocalIsDarkTheme.current) {
            Color.White.copy(alpha = 0.11f)
        } else {
            Color.Black.copy(alpha = 0.09f)
        }
        BorderStroke(0.5.dp, color)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    }
}

@Composable
fun glassDialogContainerColor(): Color {
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    if (!LocalGlassUi.current) return base
    return if (LocalIsDarkTheme.current) {
        base.copy(alpha = 0.86f)
    } else {
        base.copy(alpha = 0.90f)
    }
}

@Composable
fun ApplyDialogGlassBlur(blurRadiusPx: Int = 36) {
    val glassEnabled = LocalGlassUi.current
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        try {
            if (glassEnabled) {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.setBackgroundBlurRadius(blurRadiusPx)
                window.attributes = window.attributes.apply {
                    blurBehindRadius = blurRadiusPx
                }
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.setBackgroundBlurRadius(0)
                window.attributes = window.attributes.apply {
                    blurBehindRadius = 0
                }
            }
        } catch (_: Exception) {
            // Gracefully ignore if device OEM disables window blur
        }
    }
}

enum class AppThemeMode(val titleRes: Int) {
    SYSTEM(R.string.theme_follow_system),
    DARK(R.string.theme_dark),
    LIGHT(R.string.theme_light)
}

data class AppThemeSettings(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val amoledDark: Boolean = false,
    val dynamicColor: Boolean = true,
    val glassUi: Boolean = false
) {
    companion object {
        private const val PREFS_NAME = "app_theme_prefs"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_AMOLED_DARK = "amoled_dark"
        private const val KEY_DYNAMIC_COLOR = "dynamic_color"
        private const val KEY_GLASS_UI = "glass_ui"

        fun load(context: Context): AppThemeSettings {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val modeName = prefs.getString(KEY_THEME_MODE, AppThemeMode.SYSTEM.name) ?: AppThemeMode.SYSTEM.name
            val mode = try { AppThemeMode.valueOf(modeName) } catch (e: Exception) { AppThemeMode.SYSTEM }
            val amoled = prefs.getBoolean(KEY_AMOLED_DARK, false)
            val dynamic = prefs.getBoolean(KEY_DYNAMIC_COLOR, true)
            val glass = prefs.getBoolean(KEY_GLASS_UI, false)
            return AppThemeSettings(mode, amoled, dynamic, glass)
        }

        fun save(context: Context, settings: AppThemeSettings) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().apply {
                putString(KEY_THEME_MODE, settings.themeMode.name)
                putBoolean(KEY_AMOLED_DARK, settings.amoledDark)
                putBoolean(KEY_DYNAMIC_COLOR, settings.dynamicColor)
                putBoolean(KEY_GLASS_UI, settings.glassUi)
                apply()
            }
        }

        fun applyLauncherIcon(context: Context, useGlassIcon: Boolean) {
            try {
                val pm = context.packageManager
                val defaultAlias = ComponentName(context.packageName, "${context.packageName}.MainActivityDefault")
                val glassAlias = ComponentName(context.packageName, "${context.packageName}.MainActivityGlass")
                val toEnable = if (useGlassIcon) glassAlias else defaultAlias
                val toDisable = if (useGlassIcon) defaultAlias else glassAlias

                if (pm.getComponentEnabledSetting(toEnable) != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                    pm.setComponentEnabledSetting(
                        toEnable,
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                        PackageManager.DONT_KILL_APP
                    )
                }
                if (pm.getComponentEnabledSetting(toDisable) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                    pm.setComponentEnabledSetting(
                        toDisable,
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP
                    )
                }
            } catch (_: Exception) {
                // Ignore if component toggling is unavailable
            }
        }
    }
}

private val DarkColors = darkColorScheme(
    primary = Color(0xFF80FF72),
    onPrimary = Color(0xFF003A00),
    primaryContainer = Color(0xFF005200),
    onPrimaryContainer = Color(0xFF9BFF8A),
    secondary = Color(0xFFB5CCAB),
    onSecondary = Color(0xFF213420),
    secondaryContainer = Color(0xFF374B35),
    onSecondaryContainer = Color(0xFFD1E8C6),
    background = Color(0xFF0E1410),
    onBackground = Color(0xFFDDE5D8),
    surface = Color(0xFF141A14),
    onSurface = Color(0xFFDDE5D8),
    surfaceVariant = Color(0xFF3D4B3C),
    onSurfaceVariant = Color(0xFFBDCAB9),
    error = Color(0xFFFFB4AB),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val AmoledDarkColors = darkColorScheme(
    primary = Color(0xFF80FF72),
    onPrimary = Color(0xFF003A00),
    primaryContainer = Color(0xFF004400),
    onPrimaryContainer = Color(0xFF9BFF8A),
    secondary = Color(0xFFB5CCAB),
    onSecondary = Color(0xFF213420),
    secondaryContainer = Color(0xFF202620),
    onSecondaryContainer = Color(0xFFD1E8C6),
    background = Color(0xFF000000),
    onBackground = Color(0xFFEEEEEE),
    surface = Color(0xFF000000),
    onSurface = Color(0xFFEEEEEE),
    surfaceVariant = Color(0xFF141414),
    onSurfaceVariant = Color(0xFFC0C8BF),
    surfaceContainer = Color(0xFF0A0A0A),
    surfaceContainerHigh = Color(0xFF121212),
    surfaceContainerHighest = Color(0xFF1A1A1A),
    error = Color(0xFFFFB4AB),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF1B6E17),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF9BFF8A),
    onPrimaryContainer = Color(0xFF002200),
    secondary = Color(0xFF4E6B4C),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD1E8C6),
    onSecondaryContainer = Color(0xFF0B210D),
    background = Color(0xFFF6FBF1),
    onBackground = Color(0xFF181D17),
    surface = Color(0xFFF6FBF1),
    onSurface = Color(0xFF181D17),
    error = Color(0xFFBA1A1A),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

@Composable
fun FpsMeterTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    isAmoled: Boolean = false,
    glassUi: Boolean = false,
    content: @Composable () -> Unit
) {
    val baseColorScheme = when {
        isAmoled -> {
            if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val context = LocalContext.current
                dynamicDarkColorScheme(context).copy(
                    background = Color.Black,
                    surface = Color.Black,
                    surfaceVariant = Color(0xFF141414),
                    surfaceContainer = Color(0xFF0A0A0A),
                    surfaceContainerHigh = Color(0xFF121212),
                    surfaceContainerHighest = Color(0xFF1A1A1A)
                )
            } else {
                AmoledDarkColors
            }
        }
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    val colorScheme = if (glassUi) {
        if (darkTheme) {
            baseColorScheme.copy(
                surfaceContainerLowest = baseColorScheme.surfaceContainerLowest.copy(alpha = 0.82f),
                surfaceContainerLow = baseColorScheme.surfaceContainerLow.copy(alpha = 0.82f),
                surfaceContainer = baseColorScheme.surfaceContainer.copy(alpha = 0.84f),
                surfaceContainerHigh = baseColorScheme.surfaceContainerHigh.copy(alpha = 0.86f),
                surfaceContainerHighest = baseColorScheme.surfaceContainerHighest.copy(alpha = 0.88f)
            )
        } else {
            baseColorScheme.copy(
                surfaceContainerLowest = Color.White.copy(alpha = 0.78f),
                surfaceContainerLow = Color.White.copy(alpha = 0.80f),
                surfaceContainer = Color.White.copy(alpha = 0.84f),
                surfaceContainerHigh = Color.White.copy(alpha = 0.88f),
                surfaceContainerHighest = Color.White.copy(alpha = 0.92f)
            )
        }
    } else {
        baseColorScheme
    }

    CompositionLocalProvider(
        LocalGlassUi provides glassUi,
        LocalIsDarkTheme provides darkTheme
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
