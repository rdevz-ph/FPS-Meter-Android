/*
 * FPS Meter Android
 * Copyright (c) 2026 Romel Brosas (https://github.com/rdevz-ph/FPS-Meter-Android)
 * SPDX-License-Identifier: MIT
 */

package com.rdevzph.fpsmeter.ui.screen

import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.rdevzph.fpsmeter.R
import com.rdevzph.fpsmeter.model.FpsSessionRecord
import com.rdevzph.fpsmeter.ui.theme.glassCardBorder
import com.rdevzph.fpsmeter.ui.theme.glassCardContainerColor
import com.rdevzph.fpsmeter.util.BenchmarkCardGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

enum class HistorySortMode(val labelRes: Int) {
    AVG_FPS(R.string.leaderboard_sort_avg_fps),
    PEAK_FPS(R.string.leaderboard_sort_peak_fps),
    PLAYTIME(R.string.leaderboard_sort_playtime),
    RECENT(R.string.leaderboard_sort_recent)
}

/**
 * Consolidated performance record for a single game/app across all its recorded sessions.
 */
data class GroupedGameRecord(
    val packageName: String,
    val appName: String,
    val sessionCount: Int,
    val totalDurationSeconds: Long,
    val overallAvgFps: Int,
    val peakFps: Int,
    val lowestFps: Int,
    val lastPlayedTime: Long,
    val sessions: List<FpsSessionRecord>
)

fun groupSessionsByApp(sessions: List<FpsSessionRecord>): List<GroupedGameRecord> {
    return sessions.groupBy { it.packageName }
        .map { (pkg, appSessions) ->
            val sorted = appSessions.sortedByDescending { it.startTime }
            val first = sorted.first()
            val totalSeconds = sorted.sumOf { it.durationSeconds }
            val totalFrames = sorted.sumOf { it.avgFps * it.durationSeconds }
            val overallAvg = if (totalSeconds > 0) {
                (totalFrames / totalSeconds).toInt()
            } else {
                sorted.map { it.avgFps }.average().toInt()
            }
            val peak = sorted.maxOfOrNull { it.maxFps } ?: 0
            val low = sorted.minOfOrNull { it.minFps } ?: 0
            GroupedGameRecord(
                packageName = pkg,
                appName = first.appName,
                sessionCount = sorted.size,
                totalDurationSeconds = totalSeconds,
                overallAvgFps = overallAvg,
                peakFps = peak,
                lowestFps = low,
                lastPlayedTime = first.startTime,
                sessions = sorted
            )
        }
        .sortedByDescending { it.lastPlayedTime }
}

/**
 * Dedicated Material 3 full-page screen for reviewing FPS gameplay history.
 * Groups multiple sessions of the same game into a single consolidated card.
 * Clicking a card redirects to the detailed analytics and graphs screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    sessions: List<FpsSessionRecord>,
    onDeleteSession: (String) -> Unit,
    onClearAllSessions: () -> Unit,
    onNavigateToGames: () -> Unit,
    modifier: Modifier = Modifier,
    selectedGamePackage: String? = null,
    onSelectGamePackage: (String?) -> Unit = {}
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var searchQuery by remember { mutableStateOf("") }
    var sortMode by rememberSaveable { mutableStateOf(HistorySortMode.AVG_FPS) }
    var confirmClearAll by remember { mutableStateOf(false) }
    var gameToDelete by remember { mutableStateOf<GroupedGameRecord?>(null) }
    var sessionToPreview by remember { mutableStateOf<FpsSessionRecord?>(null) }
    var internalSelectedGamePackage by rememberSaveable { mutableStateOf<String?>(null) }

    val effectiveSelectedGamePackage = selectedGamePackage ?: internalSelectedGamePackage
    val updateSelectedGamePackage: (String?) -> Unit = { pkg ->
        internalSelectedGamePackage = pkg
        onSelectGamePackage(pkg)
    }

    val groupedGames = remember(sessions) { groupSessionsByApp(sessions) }

    // If a game is selected, show its full Analytics screen
    if (effectiveSelectedGamePackage != null) {
        val selectedGame = groupedGames.firstOrNull { it.packageName == effectiveSelectedGamePackage }
        if (selectedGame != null) {
            BackHandler {
                updateSelectedGamePackage(null)
            }
            GameAnalyticsScreen(
                game = selectedGame,
                onNavigateBack = { updateSelectedGamePackage(null) },
                onDeleteSession = onDeleteSession,
                modifier = modifier
            )
            return
        } else {
            // Selected game has no sessions left
            updateSelectedGamePackage(null)
        }
    }

    val rankedGames = remember(groupedGames, sortMode) {
        when (sortMode) {
            HistorySortMode.AVG_FPS -> groupedGames.sortedWith(
                compareByDescending<GroupedGameRecord> { it.overallAvgFps }
                    .thenByDescending { it.peakFps }
                    .thenByDescending { it.lowestFps }
            )
            HistorySortMode.PEAK_FPS -> groupedGames.sortedWith(
                compareByDescending<GroupedGameRecord> { it.peakFps }
                    .thenByDescending { it.overallAvgFps }
            )
            HistorySortMode.PLAYTIME -> groupedGames.sortedWith(
                compareByDescending<GroupedGameRecord> { it.totalDurationSeconds }
                    .thenByDescending { it.overallAvgFps }
            )
            HistorySortMode.RECENT -> groupedGames.sortedByDescending { it.lastPlayedTime }
        }
    }

    val rankByPackage = remember(rankedGames) {
        rankedGames.mapIndexed { idx, g -> g.packageName to (idx + 1) }.toMap()
    }

    val maxMetricValue = remember(rankedGames, sortMode) {
        when (sortMode) {
            HistorySortMode.AVG_FPS -> rankedGames.maxOfOrNull { it.overallAvgFps }?.coerceAtLeast(1) ?: 1
            HistorySortMode.PEAK_FPS -> rankedGames.maxOfOrNull { it.peakFps }?.coerceAtLeast(1) ?: 1
            HistorySortMode.PLAYTIME -> rankedGames.maxOfOrNull { it.totalDurationSeconds.toInt() }?.coerceAtLeast(1) ?: 1
            HistorySortMode.RECENT -> 1
        }
    }

    val filteredGames = remember(searchQuery, rankedGames) {
        if (searchQuery.isBlank()) {
            rankedGames
        } else {
            rankedGames.filter {
                it.appName.contains(searchQuery, ignoreCase = true) ||
                        it.packageName.contains(searchQuery, ignoreCase = true)
            }
        }
    }

    // Delete all sessions for a specific game confirmation
    gameToDelete?.let { game ->
        AlertDialog(
            onDismissRequest = { gameToDelete = null },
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
                        game.sessions.forEach { s -> onDeleteSession(s.id) }
                        gameToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(stringResource(R.string.common_delete))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { gameToDelete = null },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    // Benchmark scorecard preview dialog
    sessionToPreview?.let { session ->
        AlertDialog(
            onDismissRequest = { sessionToPreview = null },
            title = {
                Text(
                    text = stringResource(R.string.share_benchmark_scorecard),
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    var previewBitmap by remember(session.id) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
                    var isGenerating by remember(session.id) { mutableStateOf(true) }

                    LaunchedEffect(session.id) {
                        isGenerating = true
                        withContext(Dispatchers.IO) {
                            try {
                                val bmp = BenchmarkCardGenerator.generateCardBitmap(context, session)
                                previewBitmap = bmp.asImageBitmap()
                            } catch (_: Exception) {
                            } finally {
                                isGenerating = false
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1080f / 620f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF12151B)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (previewBitmap != null) {
                            Image(
                                bitmap = previewBitmap!!,
                                contentDescription = session.appName,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else if (isGenerating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(32.dp),
                                strokeWidth = 2.5.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val current = sessionToPreview
                        sessionToPreview = null
                        if (current != null) {
                            coroutineScope.launch {
                                BenchmarkCardGenerator.shareSessionCard(context, current)
                            }
                        }
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.common_share))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { sessionToPreview = null },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(28.dp)
                )
            },
            title = {
                Text(stringResource(R.string.clear_all_title), fontWeight = FontWeight.Bold)
            },
            text = {
                Text(stringResource(R.string.clear_all_msg))
            },
            confirmButton = {
                Button(
                    onClick = {
                        onClearAllSessions()
                        confirmClearAll = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(stringResource(R.string.clear_all))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { confirmClearAll = false },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    val dateFormat = remember { SimpleDateFormat("MMM dd, yyyy • h:mm a", Locale.getDefault()) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Summary Performance Banner
        if (sessions.isNotEmpty()) {
            val totalGames = groupedGames.size
            val totalSessions = sessions.size
            val overallAvgFps = (sessions.map { it.avgFps }.average()).toInt()
            val peakFpsOverall = sessions.maxOfOrNull { it.maxFps } ?: 0

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    ),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Insights,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    stringResource(R.string.performance_overview),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            TextButton(
                                onClick = { confirmClearAll = true },
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                )
                            ) {
                                Text(stringResource(R.string.clear_all), style = MaterialTheme.typography.labelMedium)
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            SummaryStatItem(label = "Games", value = "$totalGames")
                            SummaryStatItem(label = stringResource(R.string.summary_sessions), value = "$totalSessions")
                            SummaryStatItem(label = stringResource(R.string.summary_avg_fps), value = "$overallAvgFps")
                            SummaryStatItem(label = stringResource(R.string.summary_peak_fps), value = "$peakFpsOverall")
                        }
                    }
                }
            }

            // Search Bar
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(stringResource(R.string.search_recorded)) },
                    singleLine = true,
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null)
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = null)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                )
            }

            // Leaderboard Sort Bar
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.EmojiEvents,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    HistorySortMode.values().forEach { mode ->
                        val selected = sortMode == mode
                        FilterChip(
                            selected = selected,
                            onClick = { sortMode = mode },
                            label = {
                                Text(
                                    text = stringResource(mode.labelRes),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                )
                            },
                            leadingIcon = if (selected) {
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

        // List or Empty State
        if (groupedGames.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Surface(
                            modifier = Modifier.size(72.dp),
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.QueryStats,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                        }
                        Text(
                            stringResource(R.string.no_session_logs),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            stringResource(R.string.no_session_logs_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        Button(
                            onClick = onNavigateToGames,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                Icons.Default.SportsEsports,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.configure_games))
                        }
                    }
                }
            }
        } else if (filteredGames.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 40.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        stringResource(R.string.no_games_match, searchQuery),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            val showLeaderboardRank = sortMode != HistorySortMode.RECENT
            itemsIndexed(filteredGames, key = { _, g -> g.packageName }) { _, game ->
                val rank = rankByPackage[game.packageName]
                val barFraction = when (sortMode) {
                    HistorySortMode.AVG_FPS -> (game.overallAvgFps.toFloat() / maxMetricValue).coerceIn(0.05f, 1f)
                    HistorySortMode.PEAK_FPS -> (game.peakFps.toFloat() / maxMetricValue).coerceIn(0.05f, 1f)
                    HistorySortMode.PLAYTIME -> (game.totalDurationSeconds.toFloat() / maxMetricValue).coerceIn(0.05f, 1f)
                    HistorySortMode.RECENT -> null
                }
                GroupedGameCard(
                    game = game,
                    formattedLastPlayed = dateFormat.format(Date(game.lastPlayedTime)),
                    rank = if (showLeaderboardRank) rank else null,
                    performanceFraction = barFraction,
                    onClick = {
                        updateSelectedGamePackage(game.packageName)
                    },
                    onShareLatest = {
                        sessionToPreview = game.sessions.firstOrNull()
                    },
                    onDeleteAll = {
                        gameToDelete = game
                    }
                )
            }
        }
    }
}

@Composable
private fun SummaryStatItem(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

internal object AppIconCache {
    private val cache = LruCache<String, androidx.compose.ui.graphics.ImageBitmap>(100)

    fun get(pkg: String): androidx.compose.ui.graphics.ImageBitmap? = cache.get(pkg)
    fun put(pkg: String, bitmap: androidx.compose.ui.graphics.ImageBitmap) {
        cache.put(pkg, bitmap)
    }
}

@Composable
internal fun AppIconImage(
    packageName: String,
    appName: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var iconBitmap by remember(packageName) { mutableStateOf(AppIconCache.get(packageName)) }

    LaunchedEffect(packageName) {
        if (iconBitmap == null) {
            val bitmap = withContext(Dispatchers.IO) {
                try {
                    val drawable = context.packageManager.getApplicationIcon(packageName)
                    drawable.toBitmap(width = 120, height = 120).asImageBitmap()
                } catch (_: Exception) {
                    null
                }
            }
            if (bitmap != null) {
                AppIconCache.put(packageName, bitmap)
                iconBitmap = bitmap
            }
        }
    }

    if (iconBitmap != null) {
        Image(
            bitmap = iconBitmap!!,
            contentDescription = appName,
            modifier = modifier.clip(RoundedCornerShape(10.dp))
        )
    } else {
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.SportsEsports,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun GroupedGameCard(
    game: GroupedGameRecord,
    formattedLastPlayed: String,
    rank: Int? = null,
    performanceFraction: Float? = null,
    onClick: () -> Unit,
    onShareLatest: () -> Unit,
    onDeleteAll: () -> Unit
) {
    val rankAccentColor = when (rank) {
        1 -> Color(0xFF4CAF50) // Top performer green
        2 -> Color(0xFF94A3B8) // Silver
        3 -> Color(0xFF64748B) // Slate
        else -> null
    }
    val cardBorder = if (rank == 1) {
        BorderStroke(1.dp, Color(0xFF4CAF50).copy(alpha = 0.45f))
    } else {
        glassCardBorder()
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = glassCardContainerColor(),
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        border = cardBorder
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (rank != null) {
                    val badgeBg = rankAccentColor?.copy(alpha = 0.18f)
                        ?: MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    val badgeTextColor = rankAccentColor ?: MaterialTheme.colorScheme.onSurfaceVariant
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = badgeBg,
                        modifier = Modifier.defaultMinSize(minWidth = 32.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "#$rank",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = badgeTextColor
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                }

                AppIconImage(
                    packageName = game.packageName,
                    appName = game.appName,
                    modifier = Modifier.size(46.dp)
                )

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = game.appName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.last_played_label, formattedLastPlayed),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = onShareLatest,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = stringResource(R.string.share_benchmark_card),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(2.dp))
                IconButton(
                    onClick = onDeleteAll,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = stringResource(R.string.delete_session),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(2.dp))
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(Modifier.height(12.dp))

            // Metrics row: Duration, Session count, Avg FPS, Peak/Low
            val totalMin = game.totalDurationSeconds / 60
            val totalSec = game.totalDurationSeconds % 60
            val durationText = if (totalMin > 0) "${totalMin}m ${totalSec}s" else "${totalSec}s"

            val avgColor = when {
                game.overallAvgFps >= 60 -> Color(0xFF4CAF50)
                game.overallAvgFps >= 45 -> Color(0xFFFBC02D)
                game.overallAvgFps >= 30 -> Color(0xFFFF9800)
                else -> Color(0xFFF44336)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Session Count Pill
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Analytics,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            stringResource(R.string.session_count_label, game.sessionCount),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // Total Playtime Pill
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Timer,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            stringResource(R.string.total_play_time, durationText),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                // Avg FPS Pill
                Surface(
                    color = avgColor.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.avg_prefix),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "${game.overallAvgFps} FPS",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = avgColor
                        )
                    }
                }

                // Peak & Lowest Chip
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        stringResource(R.string.peak_low, game.peakFps, game.lowestFps),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (performanceFraction != null) {
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(performanceFraction)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (rank == 1) Color(0xFF4CAF50) else avgColor)
                    )
                }
            }
        }
    }
}
