package com.folioscan.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Relation

/**
 * Room entity representing a single scanned academic document plate in FolioScan.
 *
 * Categories are stored as a comma-separated list (e.g. `"All,Tables,LaTeX,Verified"`)
 * for compact indexing without extra join tables.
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
) {
    /** Parsed category set compatible with Library filter tabs (`All`, `Tables`, `LaTeX`, `Verified`). */
    val categories: Set<String>
        get() = categoriesCsv
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()

    companion object {
        fun encodeCategories(categories: Set<String>): String =
            categories
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString(",")
    }
}

/**
 * Room projection combining a scanned plate with all of its extracted regions.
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
