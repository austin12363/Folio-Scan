package com.folioscan.update

import java.io.File

/**
 * Metadata for the latest GitHub Release containing an Android APK asset.
 */
data class AppReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val releaseNotes: String,
    val publishedAt: String,
    val htmlUrl: String,
    val apkAssetName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
)

/**
 * State machine for checking, downloading, and installing app updates from GitHub Releases.
 */
sealed interface UpdateCheckState {
    data object Idle : UpdateCheckState

    data object Checking : UpdateCheckState

    data class UpToDate(val currentVersion: String) : UpdateCheckState

    data class UpdateAvailable(val release: AppReleaseInfo) : UpdateCheckState

    data class Downloading(
        val release: AppReleaseInfo,
        val progressPct: Int,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : UpdateCheckState

    data class ReadyToInstall(
        val apkFile: File,
        val release: AppReleaseInfo,
    ) : UpdateCheckState

    data class Error(
        val message: String,
        val isPrivateRepoHint: Boolean = false,
    ) : UpdateCheckState
}
