package com.folioscan.export

import java.io.File

/**
 * Supported offline document export formats.
 */
enum class ExportFormat(
    val extension: String,
    val mimeType: String,
) {
    DOCX(
        extension = "docx",
        mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    ),
    MD(
        extension = "md",
        mimeType = "text/markdown",
    ),
    JSON(
        extension = "json",
        mimeType = "application/json",
    ),
}

/**
 * Semantic block type for an extracted document region.
 */
enum class ExportRegionType {
    HEADING,
    PARAGRAPH,
    TABLE,
    EQUATION,
    CHART,
    SEAL,
    FIGURE,
}

/**
 * Standalone extracted region passed to offline Markdown / DOCX exporters.
 */
data class ExportRegion(
    val index: Int,
    val type: ExportRegionType,
    val content: String,
    val headingLevel: Int = 1,
    val caption: String? = null,
    val imagePath: String? = null,
    val imageBytes: ByteArray? = null,
    val imageMimeType: String = "image/png",
    val isHeaderOrFooter: Boolean = false,
    val isDisplayEquation: Boolean = true,
    val verified: Boolean = true,
    val pageIndex: Int = 0,
    val bbox: List<Float>? = null,
    val confidence: Float = 1f,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ExportRegion) return false
        return index == other.index &&
            type == other.type &&
            content == other.content &&
            headingLevel == other.headingLevel &&
            caption == other.caption &&
            imagePath == other.imagePath &&
            imageBytes.contentEquals(other.imageBytes) &&
            imageMimeType == other.imageMimeType &&
            isHeaderOrFooter == other.isHeaderOrFooter &&
            isDisplayEquation == other.isDisplayEquation &&
            verified == other.verified &&
            pageIndex == other.pageIndex &&
            bbox == other.bbox &&
            confidence == other.confidence
    }

    override fun hashCode(): Int {
        var result = index
        result = 31 * result + type.hashCode()
        result = 31 * result + content.hashCode()
        result = 31 * result + headingLevel
        result = 31 * result + (caption?.hashCode() ?: 0)
        result = 31 * result + (imagePath?.hashCode() ?: 0)
        result = 31 * result + (imageBytes?.contentHashCode() ?: 0)
        result = 31 * result + imageMimeType.hashCode()
        result = 31 * result + isHeaderOrFooter.hashCode()
        result = 31 * result + isDisplayEquation.hashCode()
        result = 31 * result + verified.hashCode()
        result = 31 * result + pageIndex
        result = 31 * result + (bbox?.hashCode() ?: 0)
        result = 31 * result + confidence.hashCode()
        return result
    }
}

/**
 * Standalone document model consumed by [MarkdownAssembler], [DocxOoxmlWriter], and [ExportManager].
 */
data class ExportDocument(
    val id: String,
    val title: String,
    val plateLabel: String = "",
    val pageCount: Int = 1,
    val modelToken: String = "OFFLINE",
    val regions: List<ExportRegion>,
)

/**
 * Export configuration matching the FolioScan Export Bottom Sheet options.
 */
data class ExportOptions(
    val format: ExportFormat = ExportFormat.DOCX,
    val includeOmmlEquations: Boolean = true,
    val preserveMergedSpans: Boolean = true,
    val embedCroppedFigures: Boolean = true,
    val stripHeadersFooters: Boolean = false,
)

/**
 * Result returned after writing an offline `.md` or `.docx` file.
 */
data class ExportResult(
    val file: File,
    val uriString: String,
    val sizeBytes: Long,
    val format: ExportFormat,
    val summary: String,
)

/**
 * Escapes text for safe inclusion inside XML elements and double-quoted attributes.
 */
internal fun xmlEscape(value: String): String {
    val sb = StringBuilder(value.length + 16)
    for (ch in value) {
        when (ch) {
            '&' -> sb.append("&amp;")
            '<' -> sb.append("&lt;")
            '>' -> sb.append("&gt;")
            '"' -> sb.append("&quot;")
            '\'' -> sb.append("&apos;")
            else -> {
                val code = ch.code
                if (code == 0x9 || code == 0xA || code == 0xD || code >= 0x20) {
                    sb.append(ch)
                }
            }
        }
    }
    return sb.toString()
}

/**
 * Produces a filesystem-safe base filename from a document title.
 */
internal fun sanitizeFileName(raw: String, fallback: String = "folioscan_export"): String {
    val cleaned = raw
        .trim()
        .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
        .replace(Regex("_+"), "_")
        .trim('_', '.')
    return if (cleaned.isEmpty()) fallback else cleaned.take(80)
}
