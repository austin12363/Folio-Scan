package com.folioscan.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class GitHubReleaseParserTest {

    @Test
    fun parsesReleaseJsonAndSelectsApkAsset() {
        val sampleJson = """
            {
              "tag_name": "v1.3.0",
              "name": "FolioScan 1.3.0",
              "body": "- Added PP-StructureV3 ONNX support\n- Faster table export",
              "published_at": "2026-12-20T08:00:00Z",
              "html_url": "https://github.com/austin12363/Folio-Scan/releases/tag/v1.3.0",
              "assets": [
                {
                  "name": "FolioScan-1.3.0-release.apk.sha256",
                  "size": 98,
                  "browser_download_url": "https://github.com/austin12363/Folio-Scan/releases/download/v1.3.0/FolioScan-1.3.0-release.apk.sha256"
                },
                {
                  "name": "FolioScan-1.3.0-release.apk",
                  "size": 18456789,
                  "browser_download_url": "https://github.com/austin12363/Folio-Scan/releases/download/v1.3.0/FolioScan-1.3.0-release.apk"
                }
              ]
            }
        """.trimIndent()

        val release = GitHubUpdateManager.parseLatestReleaseJson(sampleJson)
        assertNotNull(release)
        release!!
        assertEquals("v1.3.0", release.tagName)
        assertEquals("1.3.0", release.versionName)
        assertEquals("FolioScan 1.3.0", release.title)
        assertEquals("FolioScan-1.3.0-release.apk", release.apkAssetName)
        assertEquals(18456789L, release.apkSizeBytes)
        assertEquals(
            "https://github.com/austin12363/Folio-Scan/releases/download/v1.3.0/FolioScan-1.3.0-release.apk",
            release.apkDownloadUrl,
        )
    }

    @Test
    fun returnsNullWhenNoApkAssetOrMalformedJson() {
        val noApkJson = """
            {
              "tag_name": "v1.0.0",
              "assets": [
                {
                  "name": "source.zip",
                  "size": 1234,
                  "browser_download_url": "https://example.com/source.zip"
                }
              ]
            }
        """.trimIndent()

        assertNull(GitHubUpdateManager.parseLatestReleaseJson(noApkJson))
        assertNull(GitHubUpdateManager.parseLatestReleaseJson("{not valid json"))
        assertNull(GitHubUpdateManager.parseLatestReleaseJson(""))
    }

    @Test
    fun sanitizesApkFileNameSafely() {
        assertEquals("FolioScan-1.3.0.apk", GitHubUpdateManager.sanitizeApkFileName("FolioScan-1.3.0.apk"))
        assertEquals("evil_app.apk", GitHubUpdateManager.sanitizeApkFileName("../evil app.apk"))
        assertEquals("release.apk", GitHubUpdateManager.sanitizeApkFileName("release"))
    }
}
