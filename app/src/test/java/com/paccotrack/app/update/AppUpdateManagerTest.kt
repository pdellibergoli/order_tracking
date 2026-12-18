package com.paccotrack.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateManagerTest {

    @Test
    fun extractsAndComparesSemanticVersionsCorrectly() {
        assertEquals(listOf(1, 3, 0), AppUpdateManager.extractSemVer("v1.3.0-debug"))
        assertEquals(listOf(2, 0, 1), AppUpdateManager.extractSemVer("2.0.1"))
        assertEquals(listOf(1, 4, 0), AppUpdateManager.extractSemVer("v1.4"))

        assertTrue(AppUpdateManager.compareVersions(listOf(1, 4, 0), listOf(1, 3, 0)) > 0)
        assertEquals(0, AppUpdateManager.compareVersions(listOf(1, 3, 0), listOf(1, 3, 0)))
        assertTrue(AppUpdateManager.compareVersions(listOf(1, 2, 9), listOf(1, 3, 0)) < 0)
    }

    @Test
    fun detectsNewerReleaseWithApkAssetAndIgnoresDrafts() {
        val releasesJson = """
            [
              {
                "tag_name": "v2.0.0-debug",
                "draft": true,
                "body": "Draft",
                "assets": [
                  { "name": "PaccoTrack-v2.0.0-debug.apk", "browser_download_url": "https://example.com/2.0.0.apk", "size": 1000 }
                ]
              },
              {
                "tag_name": "v1.4.0-debug",
                "draft": false,
                "body": "Nuove funzioni!",
                "html_url": "https://github.com/pdellibergoli/order_tracking/releases/tag/v1.4.0-debug",
                "assets": [
                  { "name": "PaccoTrack-v1.4.0-debug.apk", "browser_download_url": "https://example.com/1.4.0.apk", "size": 42000000 }
                ]
              },
              {
                "tag_name": "v1.3.0-debug",
                "draft": false,
                "body": "Vecchia",
                "assets": [
                  { "name": "PaccoTrack-v1.3.0-debug.apk", "browser_download_url": "https://example.com/1.3.0.apk", "size": 41000000 }
                ]
              }
            ]
        """.trimIndent()

        val newer = AppUpdateManager.parseLatestUpdate(releasesJson, currentVersionName = "1.3.0")
        assertTrue(newer is UpdateCheckResult.UpdateAvailable)
        val info = (newer as UpdateCheckResult.UpdateAvailable).info
        assertEquals("1.4.0", info.versionName)
        assertEquals("v1.4.0-debug", info.tagName)
        assertEquals("https://example.com/1.4.0.apk", info.apkDownloadUrl)

        val upToDate = AppUpdateManager.parseLatestUpdate(releasesJson, currentVersionName = "1.4.0")
        assertTrue(upToDate is UpdateCheckResult.UpToDate)
    }
}
