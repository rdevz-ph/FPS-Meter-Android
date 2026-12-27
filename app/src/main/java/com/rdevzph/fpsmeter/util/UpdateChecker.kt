/*
 * FPS Meter Android
 * Copyright (c) 2026 Romel Brosas (https://github.com/rdevz-ph/FPS-Meter-Android)
 * SPDX-License-Identifier: MIT
 */

package com.rdevzph.fpsmeter.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.rdevzph.fpsmeter.BuildConfig
import com.rdevzph.fpsmeter.R
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

enum class UpdateChannel(val prefValue: String) {
    STABLE("stable"),
    DEV("dev");

    companion object {
        fun fromPrefValue(value: String?): UpdateChannel =
            entries.firstOrNull { it.prefValue == value } ?: STABLE
    }
}

data class GitHubReleaseInfo(
    val tagName: String,
    val name: String,
    val htmlUrl: String,
    val isPrerelease: Boolean,
    val commitSha: String? = null,
    val publishedAt: String? = null,
    val whatsChanged: List<String> = emptyList(),
    val knownIssues: List<String> = emptyList()
) {
    val directApkUrl: String
        get() = "https://github.com/rdevz-ph/FPS-Meter-Android/releases/download/$tagName/FPS-Meter-$tagName-release.apk"
}

sealed class UpdateCheckState {
    data object Idle : UpdateCheckState()
    data object Checking : UpdateCheckState()
    data class UpToDate(val currentVersion: String, val latestTag: String) : UpdateCheckState()
    data class UpdateAvailable(val release: GitHubReleaseInfo) : UpdateCheckState()
    data class Error(val message: String) : UpdateCheckState()
}

object UpdateChecker {
    private const val REPO = "rdevz-ph/FPS-Meter-Android"
    private const val STABLE_LATEST_URL = "https://github.com/$REPO/releases/latest"
    private const val RELEASES_ATOM_URL = "https://github.com/$REPO/releases.atom"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 10_000
    private const val UPDATE_CHANNEL_ID = "fps_meter_updates"
    private const val UPDATE_NOTIFICATION_ID = 4601
    private const val UPDATE_PREFS = "fps_updater_prefs"
    private const val KEY_LAST_NOTIFIED_RELEASE = "last_notified_release"

    /**
     * Posts a system notification when a new release is detected (once per unique tag+commit
     * to avoid spamming on every launch). Safe no-op if POST_NOTIFICATIONS is not granted.
     */
    fun notifyUpdateAvailable(context: Context, release: GitHubReleaseInfo, force: Boolean = false) {
        if (!isUpdaterAvailable(context)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val releaseKey = "${release.tagName}:${release.commitSha.orEmpty()}"
        val prefs = context.getSharedPreferences(UPDATE_PREFS, Context.MODE_PRIVATE)
        if (!force && prefs.getString(KEY_LAST_NOTIFIED_RELEASE, null) == releaseKey) {
            return
        }

        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(UPDATE_CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                UPDATE_CHANNEL_ID,
                context.getString(R.string.updater_notif_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.updater_notif_channel_desc)
            }
            nm.createNotificationChannel(channel)
        }

        val openIntent = Intent(Intent.ACTION_VIEW, Uri.parse(release.htmlUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            UPDATE_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = context.getString(R.string.updater_notif_title, release.tagName)
        val body = context.getString(R.string.updater_notif_body)

        val notification = NotificationCompat.Builder(context, UPDATE_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            nm.notify(UPDATE_NOTIFICATION_ID, notification)
            prefs.edit().putString(KEY_LAST_NOTIFIED_RELEASE, releaseKey).apply()
        }
    }

    /**
     * Returns true only when this build was compiled with -PenableUpdater=true
     * AND the installed APK declares the INTERNET permission.
     * Default F-Droid builds return false and remain completely offline.
     */
    fun isUpdaterAvailable(context: Context): Boolean {
        if (!BuildConfig.ENABLE_UPDATER) return false
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.INTERNET
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Returns the display label for the currently installed build (e.g. "v4.6-dev" or "v4.6").
     */
    fun installedVersionLabel(versionName: String): String {
        val tag = BuildConfig.BUILD_TAG.trim()
        return if (tag.isNotEmpty()) tag else "v$versionName"
    }

    /**
     * Performs a synchronous GitHub Releases check without using api.github.com
     * (avoids the 60 req/hr unauthenticated API rate limit with zero tokens).
     * Must be called off the main thread.
     */
    fun checkForUpdate(
        context: Context,
        currentVersion: String,
        channel: UpdateChannel
    ): UpdateCheckState {
        if (!isUpdaterAvailable(context)) {
            return UpdateCheckState.Idle
        }

        return try {
            val release = when (channel) {
                UpdateChannel.STABLE -> fetchLatestStableRelease(currentVersion)
                UpdateChannel.DEV -> fetchLatestDevRelease(currentVersion)
            } ?: return UpdateCheckState.Error("No release found for this channel.")

            val isNewer = isUpdateAvailableForChannel(
                currentVersion = currentVersion,
                currentTag = BuildConfig.BUILD_TAG,
                currentCommit = BuildConfig.BUILD_COMMIT,
                latest = release,
                channel = channel
            )

            if (isNewer) {
                UpdateCheckState.UpdateAvailable(release)
            } else {
                UpdateCheckState.UpToDate(currentVersion, release.tagName)
            }
        } catch (_: SecurityException) {
            UpdateCheckState.Idle
        } catch (_: IOException) {
            UpdateCheckState.Error("Unable to reach GitHub. Check your connection.")
        } catch (e: Exception) {
            UpdateCheckState.Error(e.message ?: "Failed to check for updates.")
        }
    }

    /**
     * Checks the latest non-prerelease tag via HTTP 302 redirect on /releases/latest.
     * Location header points directly to .../releases/tag/<tagName>.
     */
    private fun fetchLatestStableRelease(currentVersion: String): GitHubReleaseInfo? {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(STABLE_LATEST_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", "FPS-Meter-Android/$currentVersion")
            }

            val code = connection.responseCode
            val resolvedUrl = when (code) {
                HttpURLConnection.HTTP_MOVED_TEMP,
                HttpURLConnection.HTTP_MOVED_PERM,
                307, 308 -> connection.getHeaderField("Location")
                HttpURLConnection.HTTP_OK -> connection.url.toString()
                else -> null
            } ?: return null

            val release = parseReleaseFromTagUrl(resolvedUrl, isPrereleaseOverride = false) ?: return null
            val atomXml = runCatching { fetchAtomFeedXml(currentVersion) }.getOrNull()
            val atomMeta = atomXml?.let { findEntryMetadataInAtom(it, release.tagName) }
            return release.copy(
                publishedAt = atomMeta?.publishedAt,
                whatsChanged = atomMeta?.whatsChanged.orEmpty(),
                knownIssues = atomMeta?.knownIssues.orEmpty()
            )
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Checks the latest release (including pre-releases / dev builds) via GitHub's
     * public Atom feed (/releases.atom), which is not subject to api.github.com rate limits.
     */
    private fun fetchLatestDevRelease(currentVersion: String): GitHubReleaseInfo? {
        val xml = fetchAtomFeedXml(currentVersion) ?: return null
        return parseLatestEntryFromAtom(xml)
    }

    private fun fetchAtomFeedXml(currentVersion: String): String? {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(RELEASES_ATOM_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/atom+xml, application/xml, text/xml")
                setRequestProperty("User-Agent", "FPS-Meter-Android/$currentVersion")
            }

            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection?.disconnect()
        }
    }

    internal fun parseReleaseFromTagUrl(
        url: String,
        title: String? = null,
        isPrereleaseOverride: Boolean? = null,
        commitSha: String? = null,
        publishedAt: String? = null,
        whatsChanged: List<String> = emptyList(),
        knownIssues: List<String> = emptyList()
    ): GitHubReleaseInfo? {
        val marker = "/releases/tag/"
        val idx = url.indexOf(marker)
        if (idx < 0) return null
        val rawTag = url.substring(idx + marker.length).substringBefore('?').substringBefore('#').trim()
        if (rawTag.isEmpty()) return null
        val tagName = runCatching { URLDecoder.decode(rawTag, "UTF-8") }.getOrDefault(rawTag)
        val fullUrl = if (url.startsWith("http")) url else "https://github.com$url"
        val isPrerelease = isPrereleaseOverride ?: isPrereleaseTag(tagName)
        return GitHubReleaseInfo(
            tagName = tagName,
            name = title?.trim()?.ifEmpty { tagName } ?: tagName,
            htmlUrl = fullUrl,
            isPrerelease = isPrerelease,
            commitSha = commitSha,
            publishedAt = publishedAt,
            whatsChanged = whatsChanged,
            knownIssues = knownIssues
        )
    }

    internal data class AtomEntryMetadata(
        val publishedAt: String?,
        val whatsChanged: List<String>,
        val knownIssues: List<String>
    )

    internal fun parseLatestEntryFromAtom(xml: String): GitHubReleaseInfo? {
        val entryRegex = Regex("<entry\\b[^>]*>([\\s\\S]*?)</entry>")
        val linkRegex = Regex("<link\\b[^>]*href=[\"']([^\"']+/releases/tag/[^\"']+)[\"'][^>]*/?>")
        val titleRegex = Regex("<title[^>]*>([\\s\\S]*?)</title>")
        val commitRegex = Regex("/commit/([0-9a-fA-F]{7,40})")
        val updatedRegex = Regex("<updated[^>]*>([^<]+)</updated>")

        var bestRelease: GitHubReleaseInfo? = null
        var bestUpdatedIso: String? = null

        for (match in entryRegex.findAll(xml)) {
            val entryBody = match.groupValues[1]
            val href = linkRegex.find(entryBody)?.groupValues?.getOrNull(1)?.trim() ?: continue
            val title = titleRegex.find(entryBody)?.groupValues?.getOrNull(1)?.trim()
            val commitSha = commitRegex.find(entryBody)?.groupValues?.getOrNull(1)?.lowercase()
            val updatedIso = updatedRegex.find(entryBody)?.groupValues?.getOrNull(1)?.trim()
            val meta = parseEntryMetadata(entryBody)

            val candidate = parseReleaseFromTagUrl(
                href,
                title = title,
                commitSha = commitSha,
                publishedAt = meta.publishedAt,
                whatsChanged = meta.whatsChanged,
                knownIssues = meta.knownIssues
            ) ?: continue

            val isNewer = when {
                bestRelease == null -> true
                !updatedIso.isNullOrEmpty() && !bestUpdatedIso.isNullOrEmpty() -> updatedIso > bestUpdatedIso
                !updatedIso.isNullOrEmpty() && bestUpdatedIso.isNullOrEmpty() -> true
                else -> false
            }

            if (isNewer) {
                bestRelease = candidate
                bestUpdatedIso = updatedIso
            }
        }

        return bestRelease
    }

    internal fun findEntryMetadataInAtom(xml: String, tagName: String): AtomEntryMetadata? {
        val normalizedTarget = normalizeTag(tagName)
        val entryRegex = Regex("<entry\\b[^>]*>([\\s\\S]*?)</entry>")
        val linkRegex = Regex("<link\\b[^>]*href=[\"']([^\"']+/releases/tag/[^\"']+)[\"'][^>]*/?>")
        for (match in entryRegex.findAll(xml)) {
            val body = match.groupValues[1]
            val href = linkRegex.find(body)?.groupValues?.getOrNull(1) ?: continue
            val parsed = parseReleaseFromTagUrl(href) ?: continue
            if (normalizeTag(parsed.tagName) == normalizedTarget) {
                return parseEntryMetadata(body)
            }
        }
        return null
    }

    internal fun findEntryDateInAtom(xml: String, tagName: String): String? =
        findEntryMetadataInAtom(xml, tagName)?.publishedAt

    private fun parseEntryMetadata(entryBody: String): AtomEntryMetadata {
        val updatedMatch = Regex("<updated[^>]*>([^<]+)</updated>").find(entryBody)
        val publishedAt = updatedMatch?.groupValues?.getOrNull(1)?.trim()?.let(::formatReleaseDate)

        val contentMatch = Regex("<content\\b[^>]*>([\\s\\S]*?)</content>").find(entryBody)
        val rawContent = contentMatch?.groupValues?.getOrNull(1).orEmpty()
        val (whatsChanged, knownIssues) = extractReleaseSections(rawContent)

        return AtomEntryMetadata(
            publishedAt = publishedAt,
            whatsChanged = whatsChanged,
            knownIssues = knownIssues
        )
    }

    /**
     * Parses GitHub Atom HTML content and extracts ONLY "What's Changed" (or "Release Notes")
     * and "Known Issues" sections, filtering out Features, Requirements, Installation guides, etc.
     */
    internal fun extractReleaseSections(escapedHtml: String): Pair<List<String>, List<String>> {
        if (escapedHtml.isBlank()) return emptyList<String>() to emptyList()
        val html = unescapeHtml(escapedHtml)

        val headingRegex = Regex("<h[2-4][^>]*>([\\s\\S]*?)</h[2-4]>", RegexOption.IGNORE_CASE)
        val matches = headingRegex.findAll(html).toList()
        if (matches.isEmpty()) return emptyList<String>() to emptyList()

        val whatsChanged = mutableListOf<String>()
        val knownIssues = mutableListOf<String>()

        for (i in matches.indices) {
            val headingText = stripHtmlTags(matches[i].groupValues[1]).trim()
            val sectionStart = matches[i].range.last + 1
            val sectionEnd = if (i + 1 < matches.size) matches[i + 1].range.first else html.length
            val sectionHtml = html.substring(sectionStart, sectionEnd)

            val lowerHeading = headingText.lowercase()
            val targetList = when {
                lowerHeading.contains("what's changed") ||
                    lowerHeading.contains("whats changed") ||
                    lowerHeading.contains("release notes") -> whatsChanged
                lowerHeading.contains("known issues") -> knownIssues
                else -> null
            } ?: continue

            val liMatches = Regex("<li[^>]*>([\\s\\S]*?)</li>", RegexOption.IGNORE_CASE)
                .findAll(sectionHtml)
                .map { stripHtmlTags(it.groupValues[1]).trim() }
                .filter { it.isNotEmpty() }
                .toList()

            if (liMatches.isNotEmpty()) {
                targetList.addAll(liMatches)
            } else {
                // Fallback to paragraph text if a section has plain lines without <li>
                val pMatches = Regex("<p[^>]*>([\\s\\S]*?)</p>", RegexOption.IGNORE_CASE)
                    .findAll(sectionHtml)
                    .map { stripHtmlTags(it.groupValues[1]).trim() }
                    .filter { it.isNotEmpty() && !it.startsWith("For the complete release history", ignoreCase = true) }
                    .toList()
                targetList.addAll(pMatches)
            }
        }

        return whatsChanged to knownIssues
    }

    private fun unescapeHtml(text: String): String {
        return text
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
    }

    private fun stripHtmlTags(html: String): String {
        return html
            .replace(Regex("<[^>]+>"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    internal fun formatReleaseDate(isoDate: String): String? {
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"
        )
        for (pattern in patterns) {
            try {
                val parser = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val date = parser.parse(isoDate) ?: continue
                val formatter = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
                return formatter.format(date)
            } catch (_: Exception) {
                // Try next pattern
            }
        }
        return isoDate.take(10).takeIf { it.length == 10 }
    }

    internal fun isPrereleaseTag(tagName: String): Boolean {
        val lower = tagName.lowercase()
        return lower.contains("-dev") ||
            lower.contains("-beta") ||
            lower.contains("-alpha") ||
            lower.contains("-rc") ||
            lower.contains("-pre")
    }

    /**
     * Determines whether [latest] should be offered as an update for the given [channel].
     *
     * Supports dev builds that keep the same versionName (so F-Droid does not pick them up)
     * by comparing [currentTag] (BuildConfig.BUILD_TAG) and [currentCommit] (BuildConfig.BUILD_COMMIT)
     * against the Atom feed's latest release tag and commit SHA.
     */
    internal fun isUpdateAvailableForChannel(
        currentVersion: String,
        currentTag: String,
        currentCommit: String,
        latest: GitHubReleaseInfo,
        channel: UpdateChannel
    ): Boolean {
        val effectiveCurrent = currentTag.trim().ifEmpty { currentVersion.trim() }

        if (channel == UpdateChannel.STABLE) {
            return compareVersions(latest.tagName, effectiveCurrent) > 0
        }

        // Dev channel:
        // 1. Strictly newer version or hotfix tag (e.g. v4.7-dev > v4.6, v4.6-hotfix > v4.6)
        if (compareVersions(latest.tagName, effectiveCurrent) > 0) {
            return true
        }

        val sameTag = normalizeTag(latest.tagName) == normalizeTag(effectiveCurrent)

        // 2. Same tag rebuilt from a newer commit (e.g. updated v4.6-dev with a new commit)
        if (sameTag) {
            val latestSha = latest.commitSha?.trim()?.lowercase().orEmpty()
            val installedSha = currentCommit.trim().lowercase()
            if (latestSha.isNotEmpty() && installedSha.isNotEmpty()) {
                return !latestSha.startsWith(installedSha) && !installedSha.startsWith(latestSha)
            }
            return false
        }

        // 3. Newest Atom entry is a dev/pre-release tag on the same or newer numeric base
        //    (e.g. user is on stable v4.6 and v4.6-dev was published after v4.6 without bumping versionName)
        if (latest.isPrerelease && compareNumericBase(latest.tagName, currentVersion) >= 0) {
            return true
        }

        return false
    }

    internal fun isNewerVersion(currentVersion: String, latestTag: String): Boolean {
        return compareVersions(latestTag, currentVersion) > 0
    }

    private fun normalizeTag(tag: String): String =
        tag.trim().removePrefix("v").removePrefix("V").lowercase()

    private fun compareNumericBase(a: String, b: String): Int {
        val pa = parseVersion(a)
        val pb = parseVersion(b)
        val maxLen = maxOf(pa.numbers.size, pb.numbers.size)
        for (i in 0 until maxLen) {
            val na = pa.numbers.getOrElse(i) { 0 }
            val nb = pb.numbers.getOrElse(i) { 0 }
            if (na != nb) return na.compareTo(nb)
        }
        return 0
    }

    /**
     * Compares two version strings (e.g. "v4.6", "4.6", "v4.5-hotfix1", "v4.7-dev").
     * Returns > 0 if [a] is newer than [b], < 0 if older, 0 if equal.
     *
     * Suffix precedence for the same numeric base:
     * alpha < beta/dev < rc < (stable) < hotfix
     */
    internal fun compareVersions(a: String, b: String): Int {
        val baseCmp = compareNumericBase(a, b)
        if (baseCmp != 0) return baseCmp

        val pa = parseVersion(a)
        val pb = parseVersion(b)
        if (pa.stageRank != pb.stageRank) return pa.stageRank.compareTo(pb.stageRank)
        return pa.stageNumber.compareTo(pb.stageNumber)
    }

    private data class ParsedVersion(
        val numbers: List<Int>,
        val stageRank: Int,
        val stageNumber: Int
    )

    private fun parseVersion(raw: String): ParsedVersion {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
        val hyphenIdx = cleaned.indexOf('-')
        val numericPart = if (hyphenIdx >= 0) cleaned.substring(0, hyphenIdx) else cleaned
        val suffix = if (hyphenIdx >= 0) cleaned.substring(hyphenIdx + 1).lowercase() else ""

        val numbers = numericPart.split('.').map { part ->
            part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }

        val stageRank = when {
            suffix.isEmpty() -> 3 // stable release
            suffix.startsWith("hotfix") || suffix.startsWith("patch") -> 4 // post-release hotfix
            suffix.startsWith("rc") -> 2
            suffix.startsWith("beta") || suffix.startsWith("dev") -> 1
            suffix.startsWith("alpha") -> 0
            else -> 1 // unknown pre-release qualifier
        }

        val stageNumber = Regex("(\\d+)").find(suffix)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        return ParsedVersion(numbers, stageRank, stageNumber)
    }
}
