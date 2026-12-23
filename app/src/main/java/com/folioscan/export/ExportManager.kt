package com.folioscan.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets

/**
 * Android helper that writes offline `.md` or `.docx` exports into `Documents/FolioScan`
 * (via MediaStore on API 29+ or `getExternalFilesDir` fallback on older APIs) and creates
 * share [Intent]s backed by [FileProvider] or content URIs.
 */
object ExportManager {

    private const val EXPORT_FOLDER_NAME = "FolioScan"

    /**
     * Generates a deterministic, filesystem-safe filename for [document] and [format].
     */
    fun buildFileName(document: ExportDocument, format: ExportFormat): String {
        val base = sanitizeFileName(document.title.ifBlank { document.id })
        return "$base.${format.extension}"
    }

    /**
     * Serializes [document] according to [options] and persists it locally under
     * `Documents/FolioScan` with zero network access.
     */
    fun export(
        context: Context,
        document: ExportDocument,
        options: ExportOptions = ExportOptions(),
    ): ExportResult {
        val fileName = buildFileName(document, options.format)
        val payloadBytes = when (options.format) {
            ExportFormat.MD -> MarkdownAssembler.assemble(document, options).toByteArray(StandardCharsets.UTF_8)
            ExportFormat.DOCX -> DocxOoxmlWriter.writeToBytes(document, options)
            ExportFormat.JSON -> JsonDocumentExporter.export(document, options).toByteArray(StandardCharsets.UTF_8)
        }

        // Always keep a readable local file handle under app-specific storage for FileProvider fallback.
        val appExportDir = resolveFallbackDirectory(context)
        val localFile = File(appExportDir, fileName)
        writeBytesToFile(localFile, payloadBytes)

        val uriString = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveViaMediaStore(context, fileName, options.format.mimeType, payloadBytes)
                ?: fileUriForProvider(context, localFile)
        } else {
            fileUriForProvider(context, localFile)
        }

        val sizeBytes = payloadBytes.size.toLong()
        val summary = buildSummary(document, options, sizeBytes)

        return ExportResult(
            file = localFile,
            uriString = uriString,
            sizeBytes = sizeBytes,
            format = options.format,
            summary = summary,
        )
    }

    /**
     * Creates an `ACTION_SEND` share [Intent] granting temporary read access to [result].
     */
    fun createShareIntent(context: Context, result: ExportResult): Intent {
        val uri = when {
            result.uriString.startsWith("content://") -> Uri.parse(result.uriString)
            result.file.exists() -> FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                result.file,
            )
            else -> Uri.parse(result.uriString)
        }

        return Intent(Intent.ACTION_SEND).apply {
            type = result.format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, result.file.nameWithoutExtension)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun saveViaMediaStore(
        context: Context,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
    ): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null

        val resolver = context.contentResolver
        val relativePath = "${Environment.DIRECTORY_DOCUMENTS}/$EXPORT_FOLDER_NAME"
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val insertedUri = try {
            resolver.insert(collection, values)
        } catch (_: Exception) {
            null
        } ?: return null

        return try {
            resolver.openOutputStream(insertedUri)?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: throw IOException("Unable to open MediaStore output stream for $insertedUri")

            val publishValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(insertedUri, publishValues, null, null)
            insertedUri.toString()
        } catch (_: Exception) {
            runCatching { resolver.delete(insertedUri, null, null) }
            null
        }
    }

    private fun resolveFallbackDirectory(context: Context): File {
        val externalDocs = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
        val dir = if (externalDocs != null) {
            File(externalDocs, EXPORT_FOLDER_NAME)
        } else {
            File(File(context.filesDir, "exports"), EXPORT_FOLDER_NAME)
        }
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    private fun writeBytesToFile(target: File, bytes: ByteArray) {
        target.parentFile?.let { parent ->
            if (!parent.exists()) parent.mkdirs()
        }
        target.writeBytes(bytes)
    }

    private fun fileUriForProvider(context: Context, file: File): String {
        return try {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            ).toString()
        } catch (_: IllegalArgumentException) {
            Uri.fromFile(file).toString()
        }
    }

    private fun buildSummary(
        document: ExportDocument,
        options: ExportOptions,
        sizeBytes: Long,
    ): String {
        val sizeKb = ((sizeBytes + 1023L) / 1024L).coerceAtLeast(1L)
        val formatLabel = options.format.extension.uppercase()
        val tableCount = document.regions.count { it.type == ExportRegionType.TABLE }
        val eqCount = document.regions.count { it.type == ExportRegionType.EQUATION }
        val chartCount = document.regions.count { it.type == ExportRegionType.CHART }
        val sealCount = document.regions.count { it.type == ExportRegionType.SEAL }
        val parts = mutableListOf<String>()
        parts.add("Exported $formatLabel (${sizeKb} KB)")
        if (tableCount > 0) parts.add("$tableCount table${if (tableCount == 1) "" else "s"}")
        if (eqCount > 0) {
            val eqTag = if (options.format == ExportFormat.DOCX && options.includeOmmlEquations) "OMML" else "LaTeX"
            parts.add("$eqCount $eqTag eq")
        }
        if (chartCount > 0) parts.add("$chartCount chart${if (chartCount == 1) "" else "s"}")
        if (sealCount > 0) parts.add("$sealCount seal${if (sealCount == 1) "" else "s"}")
        parts.add("Documents/$EXPORT_FOLDER_NAME")
        return parts.joinToString(" · ")
    }
}
