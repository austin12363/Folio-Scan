package com.folioscan.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room entity representing a single extracted layout region on a scanned plate.
 *
 * Bounding boxes use normalized coordinates in `[0f, 1f]` relative to the dewarped plate image.
 */
@Entity(
    tableName = "scan_regions",
    foreignKeys = [
        ForeignKey(
            entity = ScanDocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["document_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["document_id"]),
        Index(value = ["document_id", "region_index"], unique = true),
    ],
)
data class ScanRegionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "document_id")
    val documentId: String,
    @ColumnInfo(name = "region_index")
    val regionIndex: Int,
    val code: String,
    val label: String,
    val type: String,
    @ColumnInfo(name = "norm_left")
    val normLeft: Float,
    @ColumnInfo(name = "norm_top")
    val normTop: Float,
    @ColumnInfo(name = "norm_right")
    val normRight: Float,
    @ColumnInfo(name = "norm_bottom")
    val normBottom: Float,
    @ColumnInfo(name = "raw_text")
    val rawText: String,
    val confidence: Float = 1.0f,
    val verified: Boolean = true,
    @ColumnInfo(name = "crop_image_path")
    val cropImagePath: String? = null,
) {
    /** Height of this region as a fraction of the plate height (`0f..1f`). */
    val heightFraction: Float
        get() = (normBottom - normTop).coerceIn(0f, 1f)

    /** Width of this region as a fraction of the plate width (`0f..1f`). */
    val widthFraction: Float
        get() = (normRight - normLeft).coerceIn(0f, 1f)
}
