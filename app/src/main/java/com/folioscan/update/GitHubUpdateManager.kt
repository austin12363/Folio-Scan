package com.folioscan.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Checks, downloads, and prepares in-app APK updates from GitHub Releases.
 */
class GitHubUpdateManager(
    private val owner: String = DEFAULT_OWNER,
    private val repo: String = DEFAULT_REPO,
) {
    private val _state = MutableStateFlow<UpdateCheckState>(UpdateCheckState.Idle)
    val state: StateFlow<UpdateCheckState> = _state.asStateFlow()

    fun reset() {
        _state.value = UpdateCheckState.Idle
    }

    /**
     * Queries GitHub's latest release endpoint for `$owner/$repo` and compares against [currentVersion].
     */
    suspend fun checkForUpdate(
        currentVersion: String,
        githubToken: String = "",
    ): UpdateCheckState = withContext(Dispatchers.IO) {
        _state.value = UpdateCheckState.Checking
        val apiUrl = "https://api.github.com/repos/$owner/$repo/releases/latest"
        var connection: HttpURLConnection? = null
        val result: UpdateCheckState = try {
            connection = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("X-GitHub-Api-Version", GITHUB_API_VERSION)
                if (githubToken.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer ${githubToken.trim()}")
                }
            }

            val code = connection.responseCode
            when (code) {
                HttpURLConnection.HTTP_OK -> {
                    val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val release = parseLatestReleaseJson(body)
                    when {
                        release == null -> UpdateCheckState.Error(
                            message = "Latest GitHub release has no installable .apk asset.",
                            isPrivateRepoHint = false,
                        )
                        SemVerComparator.isNewer(release.versionName, currentVersion) -> {
                            UpdateCheckState.UpdateAvailable(release)
                        }
                        else -> UpdateCheckState.UpToDate(currentVersion)
                    }
                }
                HttpURLConnection.HTTP_NOT_FOUND -> UpdateCheckState.Error(
                    message = "No published release found for $owner/$repo yet, or the repository is private.",
                    isPrivateRepoHint = true,
                )
                HttpURLConnection.HTTP_UNAUTHORIZED, HttpURLConnection.HTTP_FORBIDDEN -> UpdateCheckState.Error(
                    message = "GitHub access denied (HTTP $code). Add a personal access token or make the repo public.",
                    isPrivateRepoHint = true,
                )
                else -> UpdateCheckState.Error(
                    message = "Update check failed (HTTP $code).",
                    isPrivateRepoHint = false,
                )
            }
        } catch (e: IOException) {
            UpdateCheckState.Error(
                message = "Unable to reach GitHub Releases: ${e.message ?: "network error"}",
                isPrivateRepoHint = false,
            )
        } catch (e: Exception) {
            UpdateCheckState.Error(
                message = "Update check failed: ${e.message ?: e::class.java.simpleName}",
                isPrivateRepoHint = false,
            )
        } finally {
            connection?.disconnect()
        }

        _state.value = result
        result
    }

    /**
     * Downloads [release]'s APK into `cacheDir/updates/<assetName>`, emitting progress updates.
     * Supports private repositories when [githubToken] is non-blank and strips `Authorization`
     * on cross-host redirects to CDN storage.
     */
    fun downloadUpdate(
        context: Context,
        release: AppReleaseInfo,
        githubToken: String = "",
    ): Flow<UpdateCheckState> = flow {
        val updatesDir = File(context.cacheDir, UPDATES_SUBDIR).apply { mkdirs() }
        val safeName = sanitizeApkFileName(release.apkAssetName.ifBlank { "FolioScan-${release.versionName}.apk" })
        val targetFile = File(updatesDir, safeName)
        val partFile = File(updatesDir, "$safeName.part")

        var connection: HttpURLConnection? = null
        try {
            val initial = UpdateCheckState.Downloading(
                release = release,
                progressPct = 0,
                downloadedBytes = 0L,
                totalBytes = release.apkSizeBytes,
            )
            _state.value = initial
            emit(initial)

            connection = openFollowingRedirects(release.apkDownloadUrl, githubToken)
            val code = connection.responseCode
            if (code !in 200..299) {
                val hint = code == HttpURLConnection.HTTP_UNAUTHORIZED ||
                    code == HttpURLConnection.HTTP_FORBIDDEN ||
                    code == HttpURLConnection.HTTP_NOT_FOUND
                val err = UpdateCheckState.Error(
                    message = "APK download failed (HTTP $code).",
                    isPrivateRepoHint = hint,
                )
                _state.value = err
                emit(err)
                return@flow
            }

            val totalBytes = if (connection.contentLengthLong > 0L) {
                connection.contentLengthLong
            } else {
                release.apkSizeBytes
            }

            var downloaded = 0L
            var lastReportedPct = -1
            connection.inputStream.use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val pct = if (totalBytes > 0L) {
                            ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                        } else {
                            0
                        }
                        if (pct != lastReportedPct) {
                            lastReportedPct = pct
                            val progress = UpdateCheckState.Downloading(
                                release = release,
                                progressPct = pct,
                                downloadedBytes = downloaded,
                                totalBytes = totalBytes,
                            )
                            _state.value = progress
                            emit(progress)
                        }
                    }
                    output.flush()
                }
            }

            if (downloaded <= 0L) {
                partFile.delete()
                val err = UpdateCheckState.Error("Downloaded APK file was empty.")
                _state.value = err
                emit(err)
                return@flow
            }

            if (targetFile.exists()) targetFile.delete()
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }

            val ready = UpdateCheckState.ReadyToInstall(apkFile = targetFile, release = release)
            _state.value = ready
            emit(ready)
        } catch (e: Exception) {
            runCatching { partFile.delete() }
            val err = UpdateCheckState.Error(
                message = "APK download failed: ${e.message ?: "unknown error"}",
                isPrivateRepoHint = false,
            )
            _state.value = err
            emit(err)
        } finally {
            connection?.disconnect()
        }
    }.flowOn(Dispatchers.IO)

    private fun openFollowingRedirects(startUrl: String, githubToken: String): HttpURLConnection {
        var currentUrl = startUrl
        var redirects = 0
        val initialHost = URL(startUrl).host

        while (true) {
            val url = URL(currentUrl)
            val sameHost = url.host.equals(initialHost, ignoreCase = true)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = DOWNLOAD_READ_TIMEOUT_MS
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/octet-stream")
                if (sameHost && githubToken.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer ${githubToken.trim()}")
                }
            }

            val status = conn.responseCode
            val isRedirect = status == HttpURLConnection.HTTP_MOVED_TEMP ||
                status == HttpURLConnection.HTTP_MOVED_PERM ||
                status == HttpURLConnection.HTTP_SEE_OTHER ||
                status == 307 || status == 308

            if (!isRedirect || redirects >= MAX_REDIRECTS) {
                return conn
            }

            val location = conn.getHeaderField("Location") ?: return conn
            conn.disconnect()
            currentUrl = URL(url, location).toString()
            redirects++
        }
    }

    /**
     * Checks whether the app is allowed to request package installation (Android 8.0+).
     */
    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    /**
     * Returns an intent opening the system "Install unknown apps" toggle for FolioScan.
     */
    fun createUnknownSourcesSettingsIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    /**
     * Creates an `ACTION_VIEW` package installer intent backed by `FileProvider`.
     */
    fun createInstallIntent(context: Context, apkFile: File): Intent {
        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, APK_MIME_TYPE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    companion object {
        const val DEFAULT_OWNER = "austin12363"
        const val DEFAULT_REPO = "Folio-Scan"
        const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private const val UPDATES_SUBDIR = "updates"
        private const val USER_AGENT = "FolioScan-Android"
        private const val GITHUB_API_VERSION = "2022-11-28"
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 15_000
        private const val DOWNLOAD_READ_TIMEOUT_MS = 30_000
        private const val DOWNLOAD_BUFFER_SIZE = 16 * 1024
        private const val MAX_REDIRECTS = 6

        private val jsonParser = Json { ignoreUnknownKeys = true }

        /**
         * Pure JSON parser extracting an [AppReleaseInfo] with an `.apk` asset from a
         * GitHub `/releases/latest` response payload. Returns `null` if invalid or no `.apk` asset exists.
         */
        fun parseLatestReleaseJson(json: String): AppReleaseInfo? {
            if (json.isBlank()) return null
            val root = try {
                jsonParser.parseToJsonElement(json).jsonObject
            } catch (_: Exception) {
                return null
            }

            val tagName = root["tag_name"]?.jsonPrimitive?.content?.trim().orEmpty()
            if (tagName.isEmpty()) return null

            val assets = try {
                root["assets"]?.jsonArray
            } catch (_: Exception) {
                null
            } ?: return null

            val apkAsset = assets
                .mapNotNull { element -> runCatching { element.jsonObject }.getOrNull() }
                .firstOrNull { asset ->
                    val name = asset["name"]?.jsonPrimitive?.content.orEmpty()
                    name.endsWith(".apk", ignoreCase = true)
                } ?: return null

            val assetName = apkAsset["name"]?.jsonPrimitive?.content?.trim().orEmpty()
            val downloadUrl = apkAsset["browser_download_url"]?.jsonPrimitive?.content?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: apkAsset["url"]?.jsonPrimitive?.content?.trim().orEmpty()
            if (assetName.isEmpty() || downloadUrl.isEmpty()) return null

            val sizeBytes = apkAsset["size"]?.jsonPrimitive?.longOrNull ?: 0L
            val title = root["name"]?.jsonPrimitive?.content?.trim()
                ?.takeIf { it.isNotEmpty() } ?: tagName
            val releaseNotes = root["body"]?.jsonPrimitive?.content.orEmpty()
            val publishedAt = root["published_at"]?.jsonPrimitive?.content.orEmpty()
            val htmlUrl = root["html_url"]?.jsonPrimitive?.content.orEmpty()

            return AppReleaseInfo(
                tagName = tagName,
                versionName = SemVerComparator.normalizeVersion(tagName),
                title = title,
                releaseNotes = releaseNotes,
                publishedAt = publishedAt,
                htmlUrl = htmlUrl,
                apkAssetName = assetName,
                apkDownloadUrl = downloadUrl,
                apkSizeBytes = sizeBytes,
            )
        }

        internal fun sanitizeApkFileName(raw: String): String {
            val baseName = raw.trim().replace('\\', '/').substringAfterLast('/')
            val cleaned = baseName.replace(Regex("[^a-zA-Z0-9._-]"), "_").trimStart('.')
            return when {
                cleaned.isEmpty() -> "folioscan-update.apk"
                cleaned.endsWith(".apk", ignoreCase = true) -> cleaned
                else -> "$cleaned.apk"
            }
        }
    }
}
