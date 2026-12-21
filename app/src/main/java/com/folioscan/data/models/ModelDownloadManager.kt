package com.folioscan.data.models

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

enum class DownloadStatus {
    IDLE,
    CHECKING,
    DOWNLOADING,
    VERIFYING,
    INSTALLED,
    PAUSED,
    FAILED,
}

data class ModelDownloadProgress(
    val modelId: String,
    val status: DownloadStatus = DownloadStatus.IDLE,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val currentFile: String? = null,
    val sha256Digests: Map<String, String> = emptyMap(),
    val checksumVerified: Boolean = false,
    val errorMessage: String? = null,
) {
    val percent: Int
        get() = if (totalBytes <= 0L) {
            if (status == DownloadStatus.INSTALLED) 100 else 0
        } else {
            ((bytesDownloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
        }
}

/**
 * Map of installed on-device files for a PaddleOCR model tier.
 * Works uniformly for both ONNX + YAML bundles and `llama.cpp` GGUF pairs.
 */
data class InstalledModelFiles(
    val modelId: String,
    val files: Map<String, File>,
) {
    operator fun get(fileName: String): File? = files[fileName]

    val ggufFile: File?
        get() = files.entries.firstOrNull { it.key.endsWith(".gguf") && !it.key.startsWith("mmproj") }?.value

    val mmprojFile: File?
        get() = files.entries.firstOrNull { it.key.startsWith("mmproj") }?.value

    val totalSizeBytes: Long
        get() = files.values.sumOf { if (it.isFile) it.length() else 0L }
}

class ChecksumMismatchException(
    fileName: String,
    expected: String,
    actual: String,
) : IOException("SHA-256 mismatch for $fileName (expected $expected, got $actual)")

/**
 * Hardened resumable on-demand downloader for FolioScan's offline PaddleOCR model artifacts.
 *
 * Features:
 * - HTTP `Range` resume with streaming SHA-256 verification across partial and new bytes
 * - Up to 10 cross-host redirects (required for HuggingFace xet-bridge CDN chains)
 * - Immediate first-chunk progress emission for snappy UI feedback
 * - Local reuse of shared artifacts across tiers (`pp_structure_v3` reuses `pp_ocr_v5` files)
 * - Actionable error messages for offline/timeout/HTTP failures
 */
class ModelDownloadManager(
    context: Context,
    private val modelsRootDir: File = File(context.applicationContext.filesDir, "models"),
) {
    private val _progress = MutableStateFlow<Map<String, ModelDownloadProgress>>(emptyMap())
    val progress: StateFlow<Map<String, ModelDownloadProgress>> = _progress.asStateFlow()

    private val pauseFlags = ConcurrentHashMap<String, AtomicBoolean>()
    private val activeJobs = ConcurrentHashMap<String, Job>()

    init {
        refreshInstalledStates()
    }

    fun modelDir(modelId: String): File = File(modelsRootDir, modelId)

    /**
     * Returns installed file map if ALL artifacts declared by [modelId] exist and are non-empty.
     */
    fun installedFiles(modelId: String): InstalledModelFiles? {
        val spec = ModelCatalog.findById(modelId) ?: return null
        val dir = modelDir(modelId)
        val resolved = linkedMapOf<String, File>()
        for (artifact in spec.artifacts) {
            val file = File(dir, artifact.fileName)
            if (file.isFile && file.length() > 0L) {
                resolved[artifact.fileName] = file
                continue
            }
            // Fall back to shared sibling file if already downloaded under another tier.
            val sharedFrom = artifact.sharedFromModelId
            val sharedFile = if (sharedFrom != null) findArtifactFile(sharedFrom, artifact.fileName) else null
            if (sharedFile != null) {
                resolved[artifact.fileName] = sharedFile
            } else {
                return null
            }
        }
        return InstalledModelFiles(modelId = modelId, files = resolved)
    }

    /**
     * Returns a specific artifact file if present on disk (e.g., reusing `pp_doclayout.onnx`
     * from `PP-StructureV3` during `PaddleOCR-VL-1.6` Stage 1 layout segmentation).
     */
    fun findArtifactFile(modelId: String, fileName: String): File? {
        val file = File(modelDir(modelId), fileName)
        return if (file.isFile && file.length() > 0L) file else null
    }

    fun isModelInstalled(modelId: String): Boolean = installedFiles(modelId) != null

    fun refreshInstalledStates() {
        val updated = ModelCatalog.models.associate { spec ->
            val installed = installedFiles(spec.id)
            val existing = _progress.value[spec.id]
            val state = when {
                installed != null -> ModelDownloadProgress(
                    modelId = spec.id,
                    status = DownloadStatus.INSTALLED,
                    bytesDownloaded = installed.totalSizeBytes,
                    totalBytes = installed.totalSizeBytes,
                    sha256Digests = existing?.sha256Digests ?: emptyMap(),
                    checksumVerified = existing?.checksumVerified ?: false,
                )
                existing?.status == DownloadStatus.DOWNLOADING || existing?.status == DownloadStatus.VERIFYING -> existing
                else -> {
                    val partialBytes = spec.artifacts.sumOf { artifact ->
                        val dir = modelDir(spec.id)
                        val finalFile = File(dir, artifact.fileName)
                        val partFile = File(dir, "${artifact.fileName}.part")
                        val sharedFile = artifact.sharedFromModelId?.let { findArtifactFile(it, artifact.fileName) }
                        when {
                            finalFile.isFile -> finalFile.length()
                            sharedFile != null -> sharedFile.length()
                            partFile.isFile -> partFile.length()
                            else -> 0L
                        }
                    }
                    ModelDownloadProgress(
                        modelId = spec.id,
                        status = if (partialBytes > 0L) DownloadStatus.PAUSED else DownloadStatus.IDLE,
                        bytesDownloaded = partialBytes,
                        totalBytes = spec.totalBytes,
                    )
                }
            }
            spec.id to state
        }
        _progress.value = updated
    }

    fun pause(modelId: String) {
        pauseFlags.computeIfAbsent(modelId) { AtomicBoolean(false) }.set(true)
        activeJobs[modelId]?.cancel()
    }

    fun cancelAndCleanupPartials(modelId: String) {
        pause(modelId)
        val dir = modelDir(modelId)
        if (dir.isDirectory) {
            dir.listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() }
        }
        refreshInstalledStates()
    }

    fun deleteModel(modelId: String): Boolean {
        pause(modelId)
        val dir = modelDir(modelId)
        val deleted = !dir.exists() || dir.deleteRecursively()
        refreshInstalledStates()
        return deleted
    }

    /**
     * Downloads and SHA-256 hashes all artifacts for [modelId], resuming any existing `.part`
     * files via HTTP `Range` requests and reusing shared artifacts from sibling model folders.
     */
    suspend fun downloadModel(
        modelId: String,
        urlOverrides: Map<String, String> = emptyMap(),
    ): Result<InstalledModelFiles> = withContext(Dispatchers.IO) {
        val spec = ModelCatalog.findById(modelId)
            ?: return@withContext Result.failure(IllegalArgumentException("Unknown model: $modelId"))

        val pauseFlag = pauseFlags.computeIfAbsent(modelId) { AtomicBoolean(false) }
        pauseFlag.set(false)

        val dir = modelDir(modelId)
        if (!dir.exists() && !dir.mkdirs()) {
            val error = IOException("Unable to create model directory: ${dir.absolutePath}")
            emitState(
                ModelDownloadProgress(
                    modelId = modelId,
                    status = DownloadStatus.FAILED,
                    totalBytes = spec.totalBytes,
                    errorMessage = error.message,
                ),
            )
            return@withContext Result.failure(error)
        }

        val alreadyOnDisk = spec.artifacts.sumOf { artifact ->
            val finalFile = File(dir, artifact.fileName)
            val partFile = File(dir, "${artifact.fileName}.part")
            val sharedFile = artifact.sharedFromModelId?.let { findArtifactFile(it, artifact.fileName) }
            when {
                finalFile.isFile -> finalFile.length()
                sharedFile != null -> sharedFile.length()
                partFile.isFile -> partFile.length()
                else -> 0L
            }
        }
        val remainingEstimate = (spec.totalBytes - alreadyOnDisk).coerceAtLeast(0L)
        if (dir.usableSpace < remainingEstimate + MIN_FREE_SPACE_BUFFER_BYTES) {
            val error = IOException("Insufficient storage for ${spec.token} (${spec.sizeLabel} required)")
            emitState(
                ModelDownloadProgress(
                    modelId = modelId,
                    status = DownloadStatus.FAILED,
                    bytesDownloaded = alreadyOnDisk,
                    totalBytes = spec.totalBytes,
                    errorMessage = error.message,
                ),
            )
            return@withContext Result.failure(error)
        }

        emitState(
            ModelDownloadProgress(
                modelId = modelId,
                status = DownloadStatus.CHECKING,
                bytesDownloaded = alreadyOnDisk,
                totalBytes = spec.totalBytes,
            ),
        )

        val digests = linkedMapOf<String, String>()
        var allPinnedVerified = true
        var completedBytes = 0L

        try {
            coroutineScope {
                activeJobs[modelId] = coroutineContext[Job]!!
                for (artifact in spec.artifacts) {
                    val finalFile = File(dir, artifact.fileName)
                    // 1. Reuse already-downloaded file in this model dir.
                    if (finalFile.isFile && finalFile.length() > 0L) {
                        val existingDigest = computeFileSha256(finalFile)
                        if (artifact.expectedSha256.isNullOrBlank() ||
                            existingDigest.equals(artifact.expectedSha256, ignoreCase = true)
                        ) {
                            digests[artifact.fileName] = existingDigest
                            if (artifact.expectedSha256.isNullOrBlank()) allPinnedVerified = false
                            completedBytes += finalFile.length()
                            continue
                        } else {
                            finalFile.delete()
                        }
                    }

                    // 2. Copy shared artifact from sibling model directory if already present (saves re-download).
                    val sharedFrom = artifact.sharedFromModelId
                    val sharedFile = if (sharedFrom != null) findArtifactFile(sharedFrom, artifact.fileName) else null
                    if (sharedFile != null) {
                        sharedFile.copyTo(finalFile, overwrite = true)
                        val sharedDigest = computeFileSha256(finalFile)
                        digests[artifact.fileName] = sharedDigest
                        if (artifact.expectedSha256.isNullOrBlank()) allPinnedVerified = false
                        completedBytes += finalFile.length()
                        emitState(
                            ModelDownloadProgress(
                                modelId = modelId,
                                status = DownloadStatus.DOWNLOADING,
                                bytesDownloaded = completedBytes,
                                totalBytes = spec.totalBytes,
                                currentFile = "${artifact.fileName} (reused)",
                            ),
                        )
                        continue
                    }

                    // 3. Download resumable from HuggingFace CDN.
                    val targetUrl = urlOverrides[artifact.fileName] ?: artifact.url
                    val result = downloadArtifactResumable(
                        modelId = modelId,
                        artifact = artifact,
                        urlString = targetUrl,
                        destinationDir = dir,
                        bytesBeforeArtifact = completedBytes,
                        totalExpectedBytes = spec.totalBytes,
                        pauseFlag = pauseFlag,
                    )
                    digests[artifact.fileName] = result.sha256
                    if (!result.pinnedChecksumMatched) {
                        allPinnedVerified = false
                    }
                    completedBytes += result.file.length()
                }
            }

            val installed = installedFiles(modelId)
                ?: throw IOException("Model files missing after download completion for $modelId")

            emitState(
                ModelDownloadProgress(
                    modelId = modelId,
                    status = DownloadStatus.INSTALLED,
                    bytesDownloaded = completedBytes,
                    totalBytes = completedBytes,
                    sha256Digests = digests,
                    checksumVerified = allPinnedVerified,
                ),
            )
            Result.success(installed)
        } catch (cancel: CancellationException) {
            val currentBytes = _progress.value[modelId]?.bytesDownloaded ?: completedBytes
            emitState(
                ModelDownloadProgress(
                    modelId = modelId,
                    status = DownloadStatus.PAUSED,
                    bytesDownloaded = currentBytes,
                    totalBytes = spec.totalBytes,
                ),
            )
            throw cancel
        } catch (error: Exception) {
            val status = if (pauseFlag.get()) DownloadStatus.PAUSED else DownloadStatus.FAILED
            val currentBytes = _progress.value[modelId]?.bytesDownloaded ?: completedBytes
            emitState(
                ModelDownloadProgress(
                    modelId = modelId,
                    status = status,
                    bytesDownloaded = currentBytes,
                    totalBytes = spec.totalBytes,
                    errorMessage = if (status == DownloadStatus.PAUSED) null else formatDownloadError(error),
                ),
            )
            Result.failure(error)
        } finally {
            activeJobs.remove(modelId)
        }
    }

    private fun formatDownloadError(error: Exception): String = when (error) {
        is UnknownHostException -> "No internet connection"
        is SocketTimeoutException -> "Connection timed out — tap Download to resume"
        is ChecksumMismatchException -> error.message ?: "Checksum verification failed"
        else -> error.message ?: "Download failed"
    }

    private data class ArtifactDownloadResult(
        val file: File,
        val sha256: String,
        val pinnedChecksumMatched: Boolean,
    )

    private fun downloadArtifactResumable(
        modelId: String,
        artifact: ModelArtifact,
        urlString: String,
        destinationDir: File,
        bytesBeforeArtifact: Long,
        totalExpectedBytes: Long,
        pauseFlag: AtomicBoolean,
    ): ArtifactDownloadResult {
        val partFile = File(destinationDir, "${artifact.fileName}.part")
        val finalFile = File(destinationDir, artifact.fileName)

        var existingBytes = if (partFile.isFile) partFile.length() else 0L
        val connection = openConnectionWithRedirects(urlString, existingBytes)

        try {
            val responseCode = connection.responseCode
            val resumeAccepted = when (responseCode) {
                HttpURLConnection.HTTP_PARTIAL -> true
                HttpURLConnection.HTTP_OK -> {
                    existingBytes = 0L
                    false
                }
                HTTP_RANGE_NOT_SATISFIABLE -> {
                    if (existingBytes > 0L) {
                        return finalizeAndVerify(
                            modelId = modelId,
                            artifact = artifact,
                            partFile = partFile,
                            finalFile = finalFile,
                            digest = computeDigestObject(partFile),
                            bytesTotal = bytesBeforeArtifact + existingBytes,
                            totalExpectedBytes = totalExpectedBytes,
                        )
                    }
                    throw IOException("HTTP 416 Range Not Satisfiable for ${artifact.fileName}")
                }
                HttpURLConnection.HTTP_NOT_FOUND ->
                    throw IOException("HTTP 404 — ${artifact.fileName} not found on HuggingFace")
                else ->
                    throw IOException("HTTP $responseCode while downloading ${artifact.fileName}")
            }

            val digest = MessageDigest.getInstance("SHA-256")
            if (resumeAccepted && existingBytes > 0L) {
                feedFileIntoDigest(partFile, digest)
            }

            val contentLength = connection.contentLengthLong
            val artifactTotal = when {
                resumeAccepted && contentLength > 0L -> existingBytes + contentLength
                contentLength > 0L -> contentLength
                else -> artifact.expectedSizeBytes
            }
            val effectiveTotal = maxOf(totalExpectedBytes, bytesBeforeArtifact + artifactTotal)

            var bytesForArtifact = existingBytes
            var lastEmitMs = -PROGRESS_THROTTLE_MS

            BufferedInputStream(connection.inputStream, BUFFER_SIZE).use { input ->
                FileOutputStream(partFile, resumeAccepted).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        if (pauseFlag.get()) {
                            throw CancellationException("Download paused by user")
                        }
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        bytesForArtifact += read

                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= PROGRESS_THROTTLE_MS) {
                            lastEmitMs = now
                            emitState(
                                ModelDownloadProgress(
                                    modelId = modelId,
                                    status = DownloadStatus.DOWNLOADING,
                                    bytesDownloaded = bytesBeforeArtifact + bytesForArtifact,
                                    totalBytes = effectiveTotal,
                                    currentFile = artifact.fileName,
                                ),
                            )
                        }
                    }
                    output.flush()
                }
            }

            return finalizeAndVerify(
                modelId = modelId,
                artifact = artifact,
                partFile = partFile,
                finalFile = finalFile,
                digest = digest,
                bytesTotal = bytesBeforeArtifact + bytesForArtifact,
                totalExpectedBytes = effectiveTotal,
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun finalizeAndVerify(
        modelId: String,
        artifact: ModelArtifact,
        partFile: File,
        finalFile: File,
        digest: MessageDigest,
        bytesTotal: Long,
        totalExpectedBytes: Long,
    ): ArtifactDownloadResult {
        emitState(
            ModelDownloadProgress(
                modelId = modelId,
                status = DownloadStatus.VERIFYING,
                bytesDownloaded = bytesTotal,
                totalBytes = totalExpectedBytes,
                currentFile = artifact.fileName,
            ),
        )

        val actualSha = digest.digest().toHexString()
        val expectedSha = artifact.expectedSha256?.trim()?.lowercase()
        val pinnedMatched = if (!expectedSha.isNullOrEmpty()) {
            if (actualSha != expectedSha) {
                partFile.delete()
                throw ChecksumMismatchException(artifact.fileName, expectedSha, actualSha)
            }
            true
        } else {
            false
        }

        if (finalFile.exists()) {
            finalFile.delete()
        }
        if (!partFile.renameTo(finalFile)) {
            partFile.copyTo(finalFile, overwrite = true)
            partFile.delete()
        }

        return ArtifactDownloadResult(
            file = finalFile,
            sha256 = actualSha,
            pinnedChecksumMatched = pinnedMatched,
        )
    }

    private fun openConnectionWithRedirects(
        initialUrl: String,
        rangeStartBytes: Long,
    ): HttpURLConnection {
        var currentUrl = initialUrl
        repeat(MAX_REDIRECTS) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("User-Agent", "FolioScan-Android/1.1")
                if (rangeStartBytes > 0L) {
                    setRequestProperty("Range", "bytes=$rangeStartBytes-")
                }
            }
            conn.connect()
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == HTTP_TEMP_REDIRECT ||
                code == HTTP_PERM_REDIRECT
            ) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IOException("Redirect ($code) missing Location header for $currentUrl")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
            } else {
                return conn
            }
        }
        throw IOException("Exceeded $MAX_REDIRECTS redirects downloading $initialUrl")
    }

    private fun computeDigestObject(file: File): MessageDigest {
        val digest = MessageDigest.getInstance("SHA-256")
        feedFileIntoDigest(file, digest)
        return digest
    }

    private fun computeFileSha256(file: File): String =
        computeDigestObject(file).digest().toHexString()

    private fun feedFileIntoDigest(file: File, digest: MessageDigest) {
        FileInputStream(file).use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
    }

    private fun emitState(state: ModelDownloadProgress) {
        _progress.update { current -> current + (state.modelId to state) }
    }

    private fun ByteArray.toHexString(): String = buildString(size * 2) {
        for (byte in this@toHexString) {
            val v = byte.toInt() and 0xFF
            append(HEX_CHARS[v ushr 4])
            append(HEX_CHARS[v and 0x0F])
        }
    }

    companion object {
        private const val BUFFER_SIZE = 32 * 1024
        private const val CONNECT_TIMEOUT_MS = 20_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val MAX_REDIRECTS = 10
        private const val PROGRESS_THROTTLE_MS = 120L
        private const val MIN_FREE_SPACE_BUFFER_BYTES = 32L * 1024L * 1024L
        private const val HTTP_TEMP_REDIRECT = 307
        private const val HTTP_PERM_REDIRECT = 308
        private const val HTTP_RANGE_NOT_SATISFIABLE = 416
        private val HEX_CHARS = "0123456789abcdef".toCharArray()
    }
}
