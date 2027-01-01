/*
 * FPS Meter Android
 * Copyright (c) 2026 Romel Brosas (https://github.com/rdevz-ph/FPS-Meter-Android)
 * SPDX-License-Identifier: MIT
 */

package com.rdevzph.fpsmeter.ui.screen

/**
 * This code is the property of Romel Brosas (https://github.com/rdevz-ph/FPS-Meter-Android).
 * If you modify or reuse this code, please give appropriate credit to the author.
 */

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rdevzph.fpsmeter.R

@SuppressLint("BatteryLife")
fun requestUnrestrictedBatteryUsage(context: Context) {
    try {
        val intent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        openAppBatterySettings(context)
    }
}

fun openAppBatterySettings(context: Context) {
    try {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        try {
            val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
        } catch (_: Exception) {
            // Ignore if no settings handler exists
        }
    }
}

private fun openOverlayPermissionSettings(context: Context) {
    try {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        openAppBatterySettings(context)
    }
}

private fun openNotificationSettings(context: Context) {
    try {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        openAppBatterySettings(context)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupWizardScreen(
    overlayGranted: Boolean,
    batteryOptimizationIgnored: Boolean,
    notificationGranted: Boolean,
    accessibilityEnabled: Boolean,
    shizukuAvailable: Boolean,
    shizukuGranted: Boolean,
    isRootAvailable: Boolean,
    isRootActive: Boolean,
    showBackButton: Boolean = true,
    onGrantOverlayViaShizuku: () -> Unit,
    onEnableAccessibilityViaShizuku: () -> Unit,
    onRequestShizukuPermission: () -> Unit,
    onEnableRootMode: () -> Unit,
    onRefreshPermissions: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val requiresNotificationPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val privilegedReady = isRootActive || (shizukuAvailable && shizukuGranted)

    var notifRequestedOnce by remember { mutableStateOf(false) }
    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        notifRequestedOnce = true
        onRefreshPermissions()
    }

    val coreTotal = if (requiresNotificationPermission) 3 else 2
    val coreGrantedCount = (if (overlayGranted) 1 else 0) +
        (if (batteryOptimizationIgnored) 1 else 0) +
        (if (requiresNotificationPermission && notificationGranted) 1 else 0)
    val allCoreGranted = coreGrantedCount >= coreTotal
    val progress = coreGrantedCount.toFloat() / coreTotal.toFloat()

    val requestNotification: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (!notifRequestedOnce) {
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                openNotificationSettings(context)
            }
        }
    }

    val triggerNextMissingCore: () -> Unit = {
        when {
            !overlayGranted -> openOverlayPermissionSettings(context)
            !batteryOptimizationIgnored -> requestUnrestrictedBatteryUsage(context)
            requiresNotificationPermission && !notificationGranted -> requestNotification()
            else -> onDone()
        }
    }

    BackHandler(enabled = showBackButton, onBack = onDone)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.quick_setup_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.quick_setup_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(onClick = onDone) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.common_back)
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = {
                            if (allCoreGranted) onDone() else triggerNextMissingCore()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = if (allCoreGranted) Icons.Default.Check else Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(
                                if (allCoreGranted) R.string.quick_setup_done
                                else R.string.quick_setup_grant_next
                            ),
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    if (!allCoreGranted) {
                        TextButton(
                            onClick = onDone,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(R.string.quick_setup_skip),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Progress summary card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (allCoreGranted) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.quick_setup_progress, coreGrantedCount, coreTotal),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Icon(
                            imageVector = if (allCoreGranted) Icons.Default.CheckCircle else Icons.Default.Checklist,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp),
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(
                            if (allCoreGranted) R.string.quick_setup_all_ready
                            else R.string.quick_setup_missing_hint
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Core Permissions Section
            SetupSectionHeader(
                title = stringResource(R.string.quick_setup_section_core),
                icon = Icons.Default.VerifiedUser
            )

            // 1. Display Over Other Apps
            SetupPermissionCard(
                icon = Icons.Default.Layers,
                title = stringResource(R.string.quick_setup_overlay_title),
                description = stringResource(R.string.quick_setup_overlay_desc),
                granted = overlayGranted,
                required = true,
                primaryActionLabel = stringResource(R.string.open_accessibility_settings),
                onPrimaryAction = { openOverlayPermissionSettings(context) },
                secondaryActionLabel = if (privilegedReady && !overlayGranted) {
                    stringResource(if (isRootActive) R.string.enable_via_root else R.string.enable_via_shizuku)
                } else null,
                onSecondaryAction = if (privilegedReady && !overlayGranted) {
                    onGrantOverlayViaShizuku
                } else null
            )

            // 2. Unrestricted Background Usage
            SetupPermissionCard(
                icon = Icons.Default.BatteryChargingFull,
                title = stringResource(R.string.quick_setup_battery_title),
                description = stringResource(R.string.quick_setup_battery_desc),
                granted = batteryOptimizationIgnored,
                required = true,
                primaryActionLabel = stringResource(R.string.quick_setup_battery_action),
                onPrimaryAction = { requestUnrestrictedBatteryUsage(context) },
                secondaryActionLabel = if (!batteryOptimizationIgnored) {
                    stringResource(R.string.quick_setup_battery_app_info)
                } else null,
                onSecondaryAction = if (!batteryOptimizationIgnored) {
                    { openAppBatterySettings(context) }
                } else null
            )

            // 3. Notifications (Android 13+)
            if (requiresNotificationPermission) {
                SetupPermissionCard(
                    icon = Icons.Default.Notifications,
                    title = stringResource(R.string.quick_setup_notif_title),
                    description = stringResource(R.string.quick_setup_notif_desc),
                    granted = notificationGranted,
                    required = true,
                    primaryActionLabel = stringResource(R.string.quick_setup_notif_action),
                    onPrimaryAction = requestNotification
                )
            }

            Spacer(Modifier.height(4.dp))

            // Optional Features Section
            SetupSectionHeader(
                title = stringResource(R.string.quick_setup_section_optional),
                icon = Icons.Default.Tune
            )

            // 4. Accessibility Service
            SetupPermissionCard(
                icon = Icons.Default.AccessibilityNew,
                title = stringResource(R.string.quick_setup_accessibility_title),
                description = stringResource(R.string.quick_setup_accessibility_desc),
                granted = accessibilityEnabled,
                required = false,
                primaryActionLabel = stringResource(R.string.open_accessibility_settings),
                onPrimaryAction = {
                    try {
                        context.startActivity(
                            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                        )
                    } catch (_: Exception) {
                        openAppBatterySettings(context)
                    }
                },
                secondaryActionLabel = if (privilegedReady && !accessibilityEnabled) {
                    stringResource(if (isRootActive) R.string.enable_via_root else R.string.enable_via_shizuku)
                } else null,
                onSecondaryAction = if (privilegedReady && !accessibilityEnabled) {
                    onEnableAccessibilityViaShizuku
                } else null
            )

            // 5. Shizuku / Root Access
            val privilegedStatusLabel = when {
                isRootActive -> stringResource(R.string.quick_setup_privileged_root_active)
                shizukuAvailable && shizukuGranted -> stringResource(R.string.quick_setup_privileged_shizuku_active)
                else -> null
            }
            val privilegedPrimaryLabel = when {
                privilegedReady -> null
                shizukuAvailable -> stringResource(R.string.quick_setup_privileged_request_shizuku)
                isRootAvailable -> stringResource(R.string.quick_setup_privileged_enable_root)
                else -> stringResource(R.string.common_refresh)
            }
            val privilegedPrimaryAction: (() -> Unit)? = when {
                privilegedReady -> null
                shizukuAvailable -> onRequestShizukuPermission
                isRootAvailable -> onEnableRootMode
                else -> onRefreshPermissions
            }
            val privilegedSecondaryLabel = if (!privilegedReady && shizukuAvailable && isRootAvailable) {
                stringResource(R.string.quick_setup_privileged_enable_root)
            } else null

            SetupPermissionCard(
                icon = Icons.Default.AdminPanelSettings,
                title = stringResource(R.string.quick_setup_privileged_title),
                description = stringResource(R.string.quick_setup_privileged_desc),
                granted = privilegedReady,
                grantedLabelOverride = privilegedStatusLabel,
                required = false,
                primaryActionLabel = privilegedPrimaryLabel,
                onPrimaryAction = privilegedPrimaryAction,
                secondaryActionLabel = privilegedSecondaryLabel,
                onSecondaryAction = if (privilegedSecondaryLabel != null) onEnableRootMode else null
            )

            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SetupSectionHeader(
    title: String,
    icon: ImageVector
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
private fun SetupPermissionCard(
    icon: ImageVector,
    title: String,
    description: String,
    granted: Boolean,
    required: Boolean,
    grantedLabelOverride: String? = null,
    primaryActionLabel: String? = null,
    onPrimaryAction: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null
) {
    val badgeContainerColor: Color
    val badgeContentColor: Color
    val badgeText: String

    if (granted) {
        badgeContainerColor = MaterialTheme.colorScheme.primaryContainer
        badgeContentColor = MaterialTheme.colorScheme.onPrimaryContainer
        badgeText = grantedLabelOverride ?: stringResource(R.string.quick_setup_badge_granted)
    } else if (required) {
        badgeContainerColor = MaterialTheme.colorScheme.errorContainer
        badgeContentColor = MaterialTheme.colorScheme.onErrorContainer
        badgeText = stringResource(R.string.quick_setup_badge_required)
    } else {
        badgeContainerColor = MaterialTheme.colorScheme.secondaryContainer
        badgeContentColor = MaterialTheme.colorScheme.onSecondaryContainer
        badgeText = stringResource(R.string.quick_setup_badge_optional)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.Top,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (granted) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (granted) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = badgeContainerColor
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                if (granted) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = badgeContentColor,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                }
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = badgeContentColor
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(4.dp))

                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (!granted && primaryActionLabel != null && onPrimaryAction != null) {
                Spacer(Modifier.height(12.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = onPrimaryAction,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = primaryActionLabel,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (secondaryActionLabel != null && onSecondaryAction != null) {
                        OutlinedButton(
                            onClick = onSecondaryAction,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = secondaryActionLabel,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
