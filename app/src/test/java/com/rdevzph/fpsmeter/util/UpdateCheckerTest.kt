/*
 * FPS Meter Android
 * Copyright (c) 2026 Romel Brosas (https://github.com/rdevz-ph/FPS-Meter-Android)
 * SPDX-License-Identifier: MIT
 */

package com.rdevzph.fpsmeter.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun isNewerVersion_standardReleases() {
        assertTrue(UpdateChecker.isNewerVersion("4.6", "v4.7"))
        assertTrue(UpdateChecker.isNewerVersion("4.6", "v5.0"))
        assertTrue(UpdateChecker.isNewerVersion("4.6", "v4.6.1"))
        assertFalse(UpdateChecker.isNewerVersion("4.6", "v4.6"))
        assertFalse(UpdateChecker.isNewerVersion("4.6", "4.6"))
        assertFalse(UpdateChecker.isNewerVersion("4.6", "v4.5"))
    }

    @Test
    fun isNewerVersion_hotfixAndDevTags() {
        // Hotfix tags on the same base version are newer than the base release
        assertTrue(UpdateChecker.isNewerVersion("4.5", "v4.5-hotfix"))
        assertTrue(UpdateChecker.isNewerVersion("4.5", "v4.5-hotfix1"))
        assertTrue(UpdateChecker.isNewerVersion("4.5-hotfix1", "v4.5-hotfix2"))
        assertFalse(UpdateChecker.isNewerVersion("4.6", "v4.5-hotfix"))

        // Dev/Beta tags for a future base version are newer than current stable
        assertTrue(UpdateChecker.isNewerVersion("4.6", "v4.7-dev"))
        assertTrue(UpdateChecker.isNewerVersion("4.7-dev1", "v4.7-dev2"))

        // Stable release supersedes dev/beta of the same version
        assertTrue(UpdateChecker.isNewerVersion("4.6-dev", "v4.6"))
        assertFalse(UpdateChecker.isNewerVersion("4.6", "v4.6-dev"))
    }

    @Test
    fun isUpdateAvailableForChannel_devChannelWithSameVersionName() {
        val devRelease = GitHubReleaseInfo(
            tagName = "v4.6-dev",
            name = "FPS Meter v4.6-dev",
            htmlUrl = "https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v4.6-dev",
            isPrerelease = true,
            commitSha = "def567890abcdef1234567890abcdef123456789"
        )

        // User on stable v4.6 switching to Dev channel sees v4.6-dev as an update
        assertTrue(
            UpdateChecker.isUpdateAvailableForChannel(
                currentVersion = "4.6",
                currentTag = "v4.6",
                currentCommit = "1111111",
                latest = devRelease,
                channel = UpdateChannel.DEV
            )
        )

        // User already on v4.6-dev with the same commit is up to date
        assertFalse(
            UpdateChecker.isUpdateAvailableForChannel(
                currentVersion = "4.6",
                currentTag = "v4.6-dev",
                currentCommit = "def567890abc",
                latest = devRelease,
                channel = UpdateChannel.DEV
            )
        )

        // User on older v4.6-dev commit sees rebuilt v4.6-dev as an update
        assertTrue(
            UpdateChecker.isUpdateAvailableForChannel(
                currentVersion = "4.6",
                currentTag = "v4.6-dev",
                currentCommit = "aaa000011111",
                latest = devRelease,
                channel = UpdateChannel.DEV
            )
        )

        // User on v4.6-dev switching to Stable channel sees stable v4.6 as an update
        val stableRelease = GitHubReleaseInfo(
            tagName = "v4.6",
            name = "FPS Meter v4.6",
            htmlUrl = "https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v4.6",
            isPrerelease = false
        )
        assertTrue(
            UpdateChecker.isUpdateAvailableForChannel(
                currentVersion = "4.6",
                currentTag = "v4.6-dev",
                currentCommit = "def567890abc",
                latest = stableRelease,
                channel = UpdateChannel.STABLE
            )
        )
    }

    @Test
    fun parseReleaseFromTagUrl_validRedirectUrl() {
        val info = UpdateChecker.parseReleaseFromTagUrl(
            "https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v4.6",
            isPrereleaseOverride = false
        )
        assertNotNull(info)
        assertEquals("v4.6", info!!.tagName)
        assertEquals("https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v4.6", info.htmlUrl)
        assertFalse(info.isPrerelease)
    }

    @Test
    fun parseLatestEntryFromAtom_picksNewestDevReleaseAndCommitSha() {
        val atom = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <entry>
                <id>tag:github.com,2008:Repository/123/v4.6-dev</id>
                <link rel="alternate" type="text/html" href="https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v4.6-dev"/>
                <title>FPS Meter v4.6-dev</title>
                <updated>2026-12-25T20:00:00Z</updated>
                <content type="html">&lt;a href="https://github.com/rdevz-ph/FPS-Meter-Android/commit/2ad7f451234567890abcdef1234567890abcdef1"&gt;commit&lt;/a&gt;</content>
              </entry>
              <entry>
                <id>tag:github.com,2008:Repository/123/v4.6</id>
                <link rel="alternate" type="text/html" href="https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v4.6"/>
                <title>FPS Meter v4.6</title>
                <updated>2026-12-24T08:26:32Z</updated>
              </entry>
            </feed>
        """.trimIndent()

        val info = UpdateChecker.parseLatestEntryFromAtom(atom)
        assertNotNull(info)
        assertEquals("v4.6-dev", info!!.tagName)
        assertEquals("FPS Meter v4.6-dev", info.name)
        assertTrue(info.isPrerelease)
        assertEquals("2ad7f451234567890abcdef1234567890abcdef1", info.commitSha)
        assertNotNull(info.publishedAt)
        assertNotNull(UpdateChecker.findEntryDateInAtom(atom, "v4.6"))
    }

    @Test
    fun parseLatestEntryFromAtom_picksNewestUpdatedEntryWhenPrereleaseIsListedAfterStable() {
        val atom = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <entry>
                <id>tag:github.com,2008:Repository/1214161423/v4.8</id>
                <updated>2026-12-27T17:30:52Z</updated>
                <link rel="alternate" type="text/html" href="https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v4.8"/>
                <title>FPS Meter v4.8</title>
              </entry>
              <entry>
                <id>tag:github.com,2008:Repository/1214161423/v4.8-dev</id>
                <updated>2026-12-27T19:58:53Z</updated>
                <link rel="alternate" type="text/html" href="https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v4.8-dev"/>
                <title>FPS Meter v4.8-dev</title>
                <content type="html">&lt;a href="https://github.com/rdevz-ph/FPS-Meter-Android/commit/7f5cf0c1234567890abcdef1234567890abcdef1"&gt;7f5cf0c&lt;/a&gt;</content>
              </entry>
            </feed>
        """.trimIndent()

        val info = UpdateChecker.parseLatestEntryFromAtom(atom)
        assertNotNull(info)
        assertEquals("v4.8-dev", info!!.tagName)
        assertTrue(info.isPrerelease)
        assertEquals("7f5cf0c1234567890abcdef1234567890abcdef1", info.commitSha)
        assertTrue(
            UpdateChecker.isUpdateAvailableForChannel(
                currentVersion = "4.8",
                currentTag = "v4.8",
                currentCommit = "",
                latest = info,
                channel = UpdateChannel.DEV
            )
        )
    }

    @Test
    fun parseLatestEntryFromAtom_invalidXml_returnsNull() {
        assertNull(UpdateChecker.parseLatestEntryFromAtom("not xml"))
        assertNull(UpdateChecker.parseReleaseFromTagUrl("https://github.com/rdevz-ph/FPS-Meter-Android/releases"))
    }

    @Test
    fun extractReleaseSections_filtersOnlyWhatsChangedAndKnownIssues() {
        val escapedHtml = """
            &lt;h1&gt;FPS Meter Android v4.6&lt;/h1&gt;
            &lt;h3&gt;What's Changed&lt;/h3&gt;
            &lt;ul&gt;
            &lt;li&gt;Added Qualcomm KGSL &lt;code&gt;gpubusy&lt;/code&gt; fallback support.&lt;/li&gt;
            &lt;li&gt;Fixed PDF export hardware bitmap error.&lt;/li&gt;
            &lt;/ul&gt;
            &lt;h3&gt;Known Issues&lt;/h3&gt;
            &lt;ul&gt;
            &lt;li&gt;None. You tell me :)&lt;/li&gt;
            &lt;/ul&gt;
            &lt;h3&gt;Features&lt;/h3&gt;
            &lt;ul&gt;
            &lt;li&gt;Should be filtered out&lt;/li&gt;
            &lt;/ul&gt;
            &lt;h3&gt;Requirements&lt;/h3&gt;
            &lt;ul&gt;
            &lt;li&gt;Android 8.0+&lt;/li&gt;
            &lt;/ul&gt;
        """.trimIndent()

        val (whatsChanged, knownIssues) = UpdateChecker.extractReleaseSections(escapedHtml)
        assertEquals(2, whatsChanged.size)
        assertEquals("Added Qualcomm KGSL gpubusy fallback support.", whatsChanged[0])
        assertEquals("Fixed PDF export hardware bitmap error.", whatsChanged[1])
        assertEquals(1, knownIssues.size)
        assertEquals("None. You tell me :)", knownIssues[0])

        val release = GitHubReleaseInfo(
            tagName = "v4.6-dev",
            name = "FPS Meter v4.6-dev",
            htmlUrl = "https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v4.6-dev",
            isPrerelease = true
        )
        assertEquals(
            "https://github.com/rdevz-ph/FPS-Meter-Android/releases/download/v4.6-dev/FPS-Meter-v4.6-dev-release.apk",
            release.directApkUrl
        )
    }
}
