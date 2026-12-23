package com.folioscan.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Relation
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Room v2 entity representing a scanned document (single- or multi-page) and its live
 * background processing queue state.
 */
@Entity(tableName = "scan_documents")
data class ScanDocumentEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "plate_label")
    val plateLabel: String,
    val title: String,
    @ColumnInfo(name = "page_count")
    val pageCount: Int,
    @ColumnInfo(name = "meta_summary")
    val metaSummary: String,
    @ColumnInfo(name = "categories_csv")
    val categoriesCsv: String,
    @ColumnInfo(name = "thumb_kind")
    val thumbKind: String,
    @ColumnInfo(name = "is_verified_pass")
    val isVerifiedPass: Boolean,
    @ColumnInfo(name = "source_image_path")
    val sourceImagePath: String? = null,
    @ColumnInfo(name = "processed_image_path")
    val processedImagePath: String? = null,
    @ColumnInfo(name = "model_token")
    val modelToken: String,
    val dpi: Int = 300,
    @ColumnInfo(name = "raw_markdown")
    val rawMarkdown: String = "",
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long,
    @ColumnInfo(name = "processing_status", defaultValue = "'READY'")
    val processingStatus: String = STATUS_READY,
    @ColumnInfo(name = "progress_percent", defaultValue = "100")
    val progressPercent: Int = 100,
    @ColumnInfo(name = "progress_message", defaultValue = "''")
    val progressMessage: String = "",
    @ColumnInfo(name = "task_mode", defaultValue = "'AUTO'")
    val taskMode: String = "AUTO",
    @ColumnInfo(name = "page_image_paths_json", defaultValue = "'[]'")
    val pageImagePathsJson: String = "[]",
) {
    /** Parsed category set (`All`, `Tables`, `LaTeX`, `Charts`, `Seals`, `Verified`). */
    val categories: Set<String>
        get() = categoriesCsv
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()

    /** Ordered list of per-page processed image paths stored in [pageImagePathsJson]. */
    val pageImagePaths: List<String>
        get() = runCatching { Json.decodeFromString<List<String>>(pageImagePathsJson) }
            .getOrElse { emptyList() }
            .ifEmpty { listOfNotNull(processedImagePath ?: sourceImagePath) }

    val isInQueue: Boolean
        get() = processingStatus == STATUS_QUEUED || processingStatus == STATUS_PROCESSING

    companion object {
        const val STATUS_QUEUED = "QUEUED"
        const val STATUS_PROCESSING = "PROCESSING"
        const val STATUS_READY = "READY"
        const val STATUS_FAILED = "FAILED"

        fun encodeCategories(categories: Set<String>): String =
            categories
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString(",")

        fun encodePagePaths(paths: List<String>): String =
            Json.encodeToString(paths.filter { it.isNotBlank() })
    }
}

/**
 * Room projection combining a scanned document with all of its extracted regions.
 */
data class ScanDocumentWithRegions(
    @Embedded
    val document: ScanDocumentEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "document_id",
    )
    val regions: List<ScanRegionEntity>,
) {
    /** Regions sorted in reading order (`regionIndex`). */
    val sortedRegions: List<ScanRegionEntity>
        get() = regions.sortedBy { it.regionIndex }
}
