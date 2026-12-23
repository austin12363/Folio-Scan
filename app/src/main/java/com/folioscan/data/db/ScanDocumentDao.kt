package com.folioscan.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * DAO for FolioScan v2 documents, multi-page regions, and live FIFO background queue updates.
 */
@Dao
interface ScanDocumentDao {

    @Query("SELECT * FROM scan_documents ORDER BY updated_at_epoch_ms DESC")
    fun observeAllDocuments(): Flow<List<ScanDocumentEntity>>

    @Transaction
    @Query("SELECT * FROM scan_documents ORDER BY updated_at_epoch_ms DESC")
    fun observeAllWithRegions(): Flow<List<ScanDocumentWithRegions>>

    @Query("SELECT * FROM scan_documents WHERE id = :documentId LIMIT 1")
    fun observeDocumentById(documentId: String): Flow<ScanDocumentEntity?>

    @Transaction
    @Query("SELECT * FROM scan_documents WHERE id = :documentId LIMIT 1")
    fun observeWithRegions(documentId: String): Flow<ScanDocumentWithRegions?>

    @Query("SELECT * FROM scan_documents WHERE id = :documentId LIMIT 1")
    suspend fun getDocumentById(documentId: String): ScanDocumentEntity?

    @Transaction
    @Query("SELECT * FROM scan_documents WHERE id = :documentId LIMIT 1")
    suspend fun getWithRegions(documentId: String): ScanDocumentWithRegions?

    @Query("SELECT * FROM scan_regions WHERE document_id = :documentId ORDER BY region_index ASC")
    fun observeRegions(documentId: String): Flow<List<ScanRegionEntity>>

    @Query("SELECT * FROM scan_regions WHERE document_id = :documentId ORDER BY region_index ASC")
    suspend fun getRegions(documentId: String): List<ScanRegionEntity>

    @Query(
        """
        SELECT DISTINCT d.* FROM scan_documents d
        LEFT JOIN scan_regions r ON r.document_id = d.id
        WHERE :query = ''
           OR d.title LIKE '%' || :query || '%'
           OR d.plate_label LIKE '%' || :query || '%'
           OR d.meta_summary LIKE '%' || :query || '%'
           OR d.model_token LIKE '%' || :query || '%'
           OR d.raw_markdown LIKE '%' || :query || '%'
           OR r.raw_text LIKE '%' || :query || '%'
           OR r.label LIKE '%' || :query || '%'
        ORDER BY d.updated_at_epoch_ms DESC
        """,
    )
    fun searchDocuments(query: String): Flow<List<ScanDocumentEntity>>

    @Transaction
    @Query(
        """
        SELECT DISTINCT d.* FROM scan_documents d
        LEFT JOIN scan_regions r ON r.document_id = d.id
        WHERE :query = ''
           OR d.title LIKE '%' || :query || '%'
           OR d.plate_label LIKE '%' || :query || '%'
           OR d.meta_summary LIKE '%' || :query || '%'
           OR d.model_token LIKE '%' || :query || '%'
           OR d.raw_markdown LIKE '%' || :query || '%'
           OR r.raw_text LIKE '%' || :query || '%'
           OR r.label LIKE '%' || :query || '%'
        ORDER BY d.updated_at_epoch_ms DESC
        """,
    )
    fun searchDocumentsWithRegions(query: String): Flow<List<ScanDocumentWithRegions>>

    @Query("SELECT COUNT(*) FROM scan_documents")
    suspend fun countDocuments(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDocument(document: ScanDocumentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDocuments(documents: List<ScanDocumentEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRegions(regions: List<ScanRegionEntity>)

    @Query("DELETE FROM scan_regions WHERE document_id = :documentId")
    suspend fun deleteRegionsForDocument(documentId: String)

    @Transaction
    suspend fun replaceDocumentAndRegions(
        document: ScanDocumentEntity,
        regions: List<ScanRegionEntity>,
    ) {
        upsertDocument(document)
        deleteRegionsForDocument(document.id)
        if (regions.isNotEmpty()) {
            upsertRegions(regions)
        }
    }

    @Transaction
    suspend fun replaceRegionsForDocument(
        documentId: String,
        regions: List<ScanRegionEntity>,
    ) {
        deleteRegionsForDocument(documentId)
        if (regions.isNotEmpty()) {
            upsertRegions(regions)
        }
    }

    @Query(
        """
        UPDATE scan_documents
        SET processing_status = :status,
            progress_percent = :progressPercent,
            progress_message = :progressMessage,
            updated_at_epoch_ms = :updatedAtEpochMs
        WHERE id = :documentId
        """,
    )
    suspend fun updateProcessingProgress(
        documentId: String,
        status: String,
        progressPercent: Int,
        progressMessage: String,
        updatedAtEpochMs: Long,
    )

    @Query(
        """
        UPDATE scan_regions
        SET verified = :verified
        WHERE document_id = :documentId AND region_index = :regionIndex
        """,
    )
    suspend fun updateRegionVerified(
        documentId: String,
        regionIndex: Int,
        verified: Boolean,
    )

    @Query(
        """
        UPDATE scan_regions
        SET raw_text = :rawText
        WHERE document_id = :documentId AND region_index = :regionIndex
        """,
    )
    suspend fun updateRegionRawText(
        documentId: String,
        regionIndex: Int,
        rawText: String,
    )

    @Query(
        """
        UPDATE scan_regions
        SET raw_text = :rawText,
            task_mode = :taskMode,
            verified = :verified
        WHERE document_id = :documentId AND region_index = :regionIndex
        """,
    )
    suspend fun updateSingleRegionResult(
        documentId: String,
        regionIndex: Int,
        rawText: String,
        taskMode: String,
        verified: Boolean,
    )

    @Query(
        """
        UPDATE scan_documents
        SET raw_markdown = :rawMarkdown,
            updated_at_epoch_ms = :updatedAtEpochMs
        WHERE id = :documentId
        """,
    )
    suspend fun updateDocumentMarkdown(
        documentId: String,
        rawMarkdown: String,
        updatedAtEpochMs: Long,
    )

    @Query(
        """
        UPDATE scan_documents
        SET title = :title,
            updated_at_epoch_ms = :updatedAtEpochMs
        WHERE id = :documentId
        """,
    )
    suspend fun updateDocumentTitle(
        documentId: String,
        title: String,
        updatedAtEpochMs: Long,
    )

    @Query("SELECT COUNT(*) FROM scan_regions WHERE document_id = :documentId AND verified = 0")
    suspend fun countUnverifiedRegions(documentId: String): Int

    @Query(
        """
        UPDATE scan_documents
        SET is_verified_pass = :isPass,
            categories_csv = :categoriesCsv,
            updated_at_epoch_ms = :updatedAtEpochMs
        WHERE id = :documentId
        """,
    )
    suspend fun updateDocumentVerification(
        documentId: String,
        isPass: Boolean,
        categoriesCsv: String,
        updatedAtEpochMs: Long,
    )

    @Query("DELETE FROM scan_documents WHERE id = :documentId")
    suspend fun deleteDocumentById(documentId: String)
}
