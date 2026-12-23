package com.folioscan.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.folioscan.data.db.FolioScanDatabase
import com.folioscan.data.db.ScanDocumentDao
import com.folioscan.data.db.ScanDocumentEntity
import com.folioscan.data.db.ScanDocumentWithRegions
import com.folioscan.data.db.ScanRegionEntity
import com.folioscan.data.models.ModelCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Unified local repository over Room persistence and app-private scan bitmap storage
 * (`filesDir/scans/`). Zero network calls are ever made for scan storage or queries.
 */
class ScanRepository(
    context: Context,
    private val dao: ScanDocumentDao = FolioScanDatabase.getInstance(context).scanDocumentDao(),
    private val scansRootDir: File = File(context.applicationContext.filesDir, "scans"),
) {

    fun observeDocuments(): Flow<List<ScanDocumentEntity>> = dao.observeAllDocuments()

    fun observeDocumentsWithRegions(): Flow<List<ScanDocumentWithRegions>> =
        dao.observeAllWithRegions()

    fun observeDocumentWithRegions(documentId: String): Flow<ScanDocumentWithRegions?> =
        dao.observeWithRegions(documentId)

    suspend fun getDocumentById(documentId: String): ScanDocumentEntity? =
        dao.getDocumentById(documentId)

    suspend fun getDocumentWithRegions(documentId: String): ScanDocumentWithRegions? =
        dao.getWithRegions(documentId)

    fun observeRegions(documentId: String): Flow<List<ScanRegionEntity>> =
        dao.observeRegions(documentId)

    suspend fun getRegions(documentId: String): List<ScanRegionEntity> =
        dao.getRegions(documentId)

    /**
     * Filters plates by free-text search query (via SQLite LIKE across title, plate label,
     * meta summary, raw Markdown, and region text) and optional Library category tab.
     */
    fun searchDocuments(query: String, category: String = "All"): Flow<List<ScanDocumentEntity>> {
        val trimmed = query.trim()
        return dao.searchDocuments(trimmed).map { docs ->
            if (category == "All" || category.isBlank()) {
                docs
            } else {
                docs.filter { category in it.categories }
            }
        }
    }

    /**
     * Returns the directory storing source/processed/crop bitmaps for [documentId].
     */
    fun documentDir(documentId: String): File {
        val dir = File(scansRootDir, documentId)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    /**
     * Persists a [Bitmap] inside `filesDir/scans/<documentId>/<fileName>` and returns the
     * absolute file path.
     */
    suspend fun saveBitmap(
        documentId: String,
        fileName: String,
        bitmap: Bitmap,
        format: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG,
        quality: Int = 92,
    ): String = withContext(Dispatchers.IO) {
        val outFile = File(documentDir(documentId), fileName)
        FileOutputStream(outFile).use { stream ->
            bitmap.compress(format, quality.coerceIn(1, 100), stream)
            stream.flush()
        }
        outFile.absolutePath
    }

    /**
     * Decodes a stored scan bitmap safely with optional downsampling via [inSampleSize].
     */
    suspend fun loadBitmap(path: String, inSampleSize: Int = 1): Bitmap? = withContext(Dispatchers.IO) {
        val file = File(path)
        if (!file.isFile) return@withContext null
        val options = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize.coerceAtLeast(1)
        }
        BitmapFactory.decodeFile(file.absolutePath, options)
    }

    suspend fun saveScannedPlate(
        document: ScanDocumentEntity,
        regions: List<ScanRegionEntity>,
    ) {
        dao.replaceDocumentAndRegions(document, regions)
    }

    suspend fun updateExtractedRegions(
        documentId: String,
        regions: List<ScanRegionEntity>,
        rawMarkdown: String,
        modelToken: String,
        dpi: Int,
        isVerifiedPass: Boolean,
    ) {
        val existing = dao.getDocumentById(documentId) ?: return
        val nextCategories = existing.categories.toMutableSet().apply {
            if (isVerifiedPass) add("Verified") else remove("Verified")
        }
        val updated = existing.copy(
            rawMarkdown = rawMarkdown,
            modelToken = modelToken,
            dpi = dpi,
            isVerifiedPass = isVerifiedPass,
            categoriesCsv = ScanDocumentEntity.encodeCategories(nextCategories),
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        dao.replaceDocumentAndRegions(updated, regions)
    }

    /**
     * Updates a region's verification state and recalculates the parent plate's PASS/CHECK flag.
     */
    suspend fun setRegionVerified(
        documentId: String,
        regionIndex: Int,
        verified: Boolean,
    ) {
        dao.updateRegionVerified(documentId, regionIndex, verified)
        val existing = dao.getDocumentById(documentId) ?: return
        val unverifiedCount = dao.countUnverifiedRegions(documentId)
        val allVerified = unverifiedCount == 0
        val nextCategories = existing.categories.toMutableSet().apply {
            if (allVerified) add("Verified") else remove("Verified")
        }
        dao.updateDocumentVerification(
            documentId = documentId,
            isPass = allVerified,
            categoriesCsv = ScanDocumentEntity.encodeCategories(nextCategories),
            updatedAtEpochMs = System.currentTimeMillis(),
        )
    }

    /**
     * Persists inline user edits to a single region's text and immediately recomputes the
     * parent document's assembled `rawMarkdown` in Room.
     */
    suspend fun updateRegionText(
        documentId: String,
        regionIndex: Int,
        newRawText: String,
    ) {
        dao.updateRegionRawText(documentId, regionIndex, newRawText)
        val updatedRegions = dao.getRegions(documentId)
        val recomputed = updatedRegions.joinToString("\n\n") { it.rawText }
        dao.updateDocumentMarkdown(
            documentId = documentId,
            rawMarkdown = recomputed,
            updatedAtEpochMs = System.currentTimeMillis(),
        )
    }

    /**
     * Renames a scanned document plate in Room.
     */
    suspend fun renameDocument(
        documentId: String,
        newTitle: String,
    ) {
        val cleaned = newTitle.trim()
        if (cleaned.isEmpty()) return
        dao.updateDocumentTitle(
            documentId = documentId,
            title = cleaned,
            updatedAtEpochMs = System.currentTimeMillis(),
        )
    }

    /**
     * Inserts a new queued placeholder document into Room so the Library queue card appears
     * immediately while `:ocr` processes the page in the background.
     */
    suspend fun insertPendingDocument(
        documentId: String,
        title: String,
        sourceImagePath: String,
        taskMode: String,
        modelToken: String = ModelCatalog.defaultModel.token,
        dpi: Int = 300,
    ): ScanDocumentEntity {
        val now = System.currentTimeMillis()
        val plateLabel = nextPlateLabel()
        val entity = ScanDocumentEntity(
            id = documentId,
            plateLabel = plateLabel,
            title = title.ifBlank { "New Scan" },
            pageCount = 1,
            metaSummary = "Queued · $taskMode",
            categoriesCsv = "All",
            thumbKind = "MIXED",
            isVerifiedPass = false,
            sourceImagePath = sourceImagePath,
            processedImagePath = sourceImagePath,
            modelToken = modelToken,
            dpi = dpi,
            rawMarkdown = "",
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            processingStatus = ScanDocumentEntity.STATUS_QUEUED,
            progressPercent = 0,
            progressMessage = "Waiting in queue…",
            taskMode = taskMode,
            pageImagePathsJson = ScanDocumentEntity.encodePagePaths(listOf(sourceImagePath)),
        )
        dao.upsertDocument(entity)
        return entity
    }

    suspend fun updateProcessingProgress(
        documentId: String,
        status: String,
        progressPercent: Int,
        progressMessage: String,
    ) {
        dao.updateProcessingProgress(
            documentId = documentId,
            status = status,
            progressPercent = progressPercent.coerceIn(0, 100),
            progressMessage = progressMessage,
            updatedAtEpochMs = System.currentTimeMillis(),
        )
    }

    suspend fun completeDocumentWithRegions(
        documentId: String,
        regions: List<ScanRegionEntity>,
        rawMarkdown: String,
        modelToken: String,
        dpi: Int,
        processedImagePath: String? = null,
        suggestedTitle: String? = null,
        statusMessage: String = "Complete",
    ) {
        val existing = dao.getDocumentById(documentId) ?: return
        val hasTable = regions.any { it.type == "TABLE" }
        val hasEq = regions.any { it.type == "EQUATION" }
        val hasChart = regions.any { it.type == "CHART" }
        val hasSeal = regions.any { it.type == "SEAL" }
        val allVerified = regions.isNotEmpty() && regions.all { it.verified }
        val categories = buildSet {
            add("All")
            if (hasTable) add("Tables")
            if (hasEq) add("LaTeX")
            if (hasChart) add("Charts")
            if (hasSeal) add("Seals")
            if (allVerified) add("Verified")
        }
        val nextPaths = buildList {
            if (!processedImagePath.isNullOrBlank()) add(processedImagePath)
            else existing.pageImagePaths.forEach { add(it) }
        }
        val resolvedTitle = if (!suggestedTitle.isNullOrBlank() &&
            (existing.title.startsWith("Scan ") || existing.title == "New Scan" || existing.title == "Scanned Plate" || existing.title == "Imported Scan")
        ) {
            suggestedTitle
        } else {
            existing.title
        }
        val summaryParts = buildList {
            add("1 pg")
            if (hasTable) add("Table")
            if (hasEq) add("Math")
            if (hasChart) add("Chart")
            if (hasSeal) add("Seal")
        }
        val updated = existing.copy(
            title = resolvedTitle,
            pageCount = nextPaths.size.coerceAtLeast(1),
            metaSummary = summaryParts.joinToString(" · "),
            categoriesCsv = ScanDocumentEntity.encodeCategories(categories),
            thumbKind = when {
                hasTable -> "TABLE"
                hasEq -> "MATH"
                else -> "MIXED"
            },
            isVerifiedPass = allVerified,
            processedImagePath = processedImagePath ?: existing.processedImagePath,
            modelToken = modelToken,
            dpi = dpi,
            rawMarkdown = rawMarkdown,
            processingStatus = ScanDocumentEntity.STATUS_READY,
            progressPercent = 100,
            progressMessage = statusMessage,
            pageImagePathsJson = ScanDocumentEntity.encodePagePaths(nextPaths),
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        dao.replaceDocumentAndRegions(updated, regions)
    }

    /**
     * Appends a newly scanned page's regions to an existing document, optionally running
     * multi-page table/paragraph reconstruction across pages.
     */
    suspend fun appendPageRegionsAndReconstruct(
        documentId: String,
        newPageRegions: List<com.folioscan.ocr.ExtractedRegion>,
        newPageImagePath: String?,
        modelToken: String,
        dpi: Int,
        mergeMultiPage: Boolean = true,
        statusMessage: String = "Page added",
    ) {
        val existing = dao.getDocumentById(documentId) ?: return
        val existingEntities = dao.getRegions(documentId)
        val existingPages = existingEntities
            .groupBy { it.pageIndex }
            .toSortedMap()
            .values
            .map { pageList ->
                pageList.map { r ->
                    com.folioscan.ocr.ExtractedRegion(
                        index = r.regionIndex,
                        code = r.code,
                        label = r.label,
                        type = runCatching { com.folioscan.ocr.OcrRegionType.valueOf(r.type) }
                            .getOrDefault(com.folioscan.ocr.OcrRegionType.TEXT),
                        rect = com.folioscan.ocr.NormalizedRect(r.normLeft, r.normTop, r.normRight, r.normBottom),
                        rawText = r.rawText,
                        confidence = r.confidence,
                        verified = r.verified,
                        cropImagePath = r.cropImagePath,
                        taskMode = com.folioscan.ocr.PaddleVlTaskMode.fromName(r.taskMode),
                        pageIndex = r.pageIndex,
                    )
                }
            }

        val nextPageIdx = (existingEntities.maxOfOrNull { it.pageIndex } ?: -1) + 1
        val indexedNewPage = newPageRegions.map { it.copy(pageIndex = nextPageIdx) }
        val reconstructed = com.folioscan.ocr.MultiPageReconstructor.reconstruct(
            pages = existingPages + listOf(indexedNewPage),
            mergeTables = mergeMultiPage,
            mergeParagraphs = mergeMultiPage,
        )

        val entities = reconstructed.map { r ->
            ScanRegionEntity(
                documentId = documentId,
                regionIndex = r.index,
                code = r.code,
                label = r.label,
                type = r.type.name,
                normLeft = r.rect.left,
                normTop = r.rect.top,
                normRight = r.rect.right,
                normBottom = r.rect.bottom,
                rawText = r.rawText,
                confidence = r.confidence,
                verified = r.verified,
                cropImagePath = r.cropImagePath,
                pageIndex = r.pageIndex,
                taskMode = r.taskMode.name,
            )
        }

        val paths = existing.pageImagePaths.toMutableList()
        if (!newPageImagePath.isNullOrBlank()) {
            paths.add(newPageImagePath)
        }
        val hasTable = entities.any { it.type == "TABLE" }
        val hasEq = entities.any { it.type == "EQUATION" }
        val hasChart = entities.any { it.type == "CHART" }
        val hasSeal = entities.any { it.type == "SEAL" }
        val categories = buildSet {
            add("All")
            if (hasTable) add("Tables")
            if (hasEq) add("LaTeX")
            if (hasChart) add("Charts")
            if (hasSeal) add("Seals")
            if (entities.isNotEmpty() && entities.all { it.verified }) add("Verified")
        }
        val updated = existing.copy(
            pageCount = paths.size.coerceAtLeast(nextPageIdx + 1),
            metaSummary = "${paths.size.coerceAtLeast(nextPageIdx + 1)} pg" +
                (if (hasTable) " · Table" else "") +
                (if (hasEq) " · Math" else "") +
                (if (hasChart) " · Chart" else "") +
                (if (hasSeal) " · Seal" else ""),
            categoriesCsv = ScanDocumentEntity.encodeCategories(categories),
            modelToken = modelToken,
            dpi = dpi,
            rawMarkdown = entities.joinToString("\n\n") { it.rawText },
            processingStatus = ScanDocumentEntity.STATUS_READY,
            progressPercent = 100,
            progressMessage = statusMessage,
            pageImagePathsJson = ScanDocumentEntity.encodePagePaths(paths),
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        dao.replaceDocumentAndRegions(updated, entities)
    }

    suspend fun updateSingleRegionResult(
        documentId: String,
        regionIndex: Int,
        newRawText: String,
        taskMode: String,
        verified: Boolean,
    ) {
        dao.updateSingleRegionResult(documentId, regionIndex, newRawText, taskMode, verified)
        val updatedRegions = dao.getRegions(documentId)
        val recomputed = updatedRegions.joinToString("\n\n") { it.rawText }
        dao.updateDocumentMarkdown(
            documentId = documentId,
            rawMarkdown = recomputed,
            updatedAtEpochMs = System.currentTimeMillis(),
        )
    }

    suspend fun markDocumentFailed(
        documentId: String,
        errorMessage: String,
    ) {
        dao.updateProcessingProgress(
            documentId = documentId,
            status = ScanDocumentEntity.STATUS_FAILED,
            progressPercent = 0,
            progressMessage = errorMessage.ifBlank { "Scan failed" },
            updatedAtEpochMs = System.currentTimeMillis(),
        )
    }

    suspend fun deleteDocument(documentId: String) {
        dao.deleteDocumentById(documentId)
        withContext(Dispatchers.IO) {
            val dir = File(scansRootDir, documentId)
            if (dir.exists()) {
                dir.deleteRecursively()
            }
        }
    }

    suspend fun computeStorageUsageBytes(): Long = withContext(Dispatchers.IO) {
        if (!scansRootDir.exists()) return@withContext 0L
        scansRootDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /**
     * Allocates the next sequential plate label (e.g. `"PL. 04"`) based on current DB count.
     */
    suspend fun nextPlateLabel(): String {
        val nextNum = dao.countDocuments() + 1
        return "PL. %02d".format(nextNum)
    }

    /**
     * Seeds the 3 illustrative academic sample plates matching the Proof Plate UI on first launch.
     * No-op if the database already contains at least one plate.
     */
    suspend fun seedSamplePlatesIfEmpty(): Boolean {
        if (dao.countDocuments() > 0) return false

        val now = System.currentTimeMillis()
        val paddleVlToken = ModelCatalog.defaultModel.token
        val ppStructToken = ModelCatalog.defaultModel.token

        val thermoDoc = ScanDocumentEntity(
            id = "thermo",
            plateLabel = "PL. 01",
            title = "Thermodynamics Lab Report",
            pageCount = 4,
            metaSummary = "4×4 SPAN · 14 EQ · OMML",
            categoriesCsv = "All,Tables,LaTeX,Verified",
            thumbKind = "TABLE",
            isVerifiedPass = true,
            modelToken = paddleVlToken,
            dpi = 300,
            rawMarkdown = SAMPLE_THERMO_MARKDOWN,
            createdAtEpochMs = now - 30_000L,
            updatedAtEpochMs = now,
        )
        val thermoRegions = listOf(
            ScanRegionEntity(
                documentId = "thermo",
                regionIndex = 0,
                code = "01",
                label = "Heading (H1)",
                type = "HEADING",
                normLeft = 0.06f,
                normTop = 0.066f,
                normRight = 0.94f,
                normBottom = 0.165f,
                rawText = "# 1. Thermal Conductivity Results",
                confidence = 0.99f,
                verified = true,
            ),
            ScanRegionEntity(
                documentId = "thermo",
                regionIndex = 1,
                code = "02",
                label = "Bold / Italic",
                type = "EMPHASIS",
                normLeft = 0.06f,
                normTop = 0.198f,
                normRight = 0.94f,
                normBottom = 0.355f,
                rawText = "The **measured flux** showed *near-linear* decay (R² = 0.994).",
                confidence = 0.97f,
                verified = true,
            ),
            ScanRegionEntity(
                documentId = "thermo",
                regionIndex = 2,
                code = "03",
                label = "Merged Table",
                type = "TABLE",
                normLeft = 0.06f,
                normTop = 0.388f,
                normRight = 0.94f,
                normBottom = 0.743f,
                rawText = SAMPLE_THERMO_TABLE_HTML,
                confidence = 0.95f,
                verified = true,
            ),
            ScanRegionEntity(
                documentId = "thermo",
                regionIndex = 3,
                code = "04",
                label = "LaTeX Eq. 2",
                type = "EQUATION",
                normLeft = 0.06f,
                normTop = 0.777f,
                normRight = 0.94f,
                normBottom = 0.959f,
                rawText = "\$\$I = \\int_{-\\infty}^{\\infty} e^{-x^2}\\,dx = \\sqrt{\\pi}\$\$",
                confidence = 0.92f,
                verified = true,
            ),
        )

        val linalgDoc = ScanDocumentEntity(
            id = "linalg",
            plateLabel = "PL. 02",
            title = "Linear Algebra Ch. 4",
            pageCount = 12,
            metaSummary = "2-COL · 28 EQ · MD",
            categoriesCsv = "All,LaTeX,Verified",
            thumbKind = "MATH",
            isVerifiedPass = true,
            modelToken = paddleVlToken,
            dpi = 300,
            rawMarkdown = SAMPLE_LINALG_MARKDOWN,
            createdAtEpochMs = now - 60_000L,
            updatedAtEpochMs = now - 10_000L,
        )
        val linalgRegions = listOf(
            ScanRegionEntity(
                documentId = "linalg",
                regionIndex = 0,
                code = "01",
                label = "Heading (H1)",
                type = "HEADING",
                normLeft = 0.06f,
                normTop = 0.06f,
                normRight = 0.94f,
                normBottom = 0.14f,
                rawText = "# 4.2 Orthogonal Projections",
                confidence = 0.99f,
                verified = true,
            ),
            ScanRegionEntity(
                documentId = "linalg",
                regionIndex = 1,
                code = "02",
                label = "Theorem Text",
                type = "EMPHASIS",
                normLeft = 0.06f,
                normTop = 0.18f,
                normRight = 0.94f,
                normBottom = 0.42f,
                rawText = "**Theorem 4.7.** For any subspace *W* of ℝⁿ, the projection matrix *P* satisfies **P² = P** and **Pᵀ = P**.",
                confidence = 0.96f,
                verified = true,
            ),
            ScanRegionEntity(
                documentId = "linalg",
                regionIndex = 2,
                code = "03",
                label = "LaTeX Eq. 1",
                type = "EQUATION",
                normLeft = 0.06f,
                normTop = 0.46f,
                normRight = 0.94f,
                normBottom = 0.66f,
                rawText = "\$\$P = A(A^{T}A)^{-1}A^{T}\$\$",
                confidence = 0.98f,
                verified = true,
            ),
        )

        val chemDoc = ScanDocumentEntity(
            id = "chem",
            plateLabel = "PL. 03",
            title = "Organic Chem Kinetics",
            pageCount = 7,
            metaSummary = "3×5 SPAN · B/I · DOCX",
            categoriesCsv = "All,Tables",
            thumbKind = "MIXED",
            isVerifiedPass = false,
            modelToken = ppStructToken,
            dpi = 300,
            rawMarkdown = SAMPLE_CHEM_MARKDOWN,
            createdAtEpochMs = now - 90_000L,
            updatedAtEpochMs = now - 20_000L,
        )
        val chemRegions = listOf(
            ScanRegionEntity(
                documentId = "chem",
                regionIndex = 0,
                code = "01",
                label = "Heading (H1)",
                type = "HEADING",
                normLeft = 0.06f,
                normTop = 0.07f,
                normRight = 0.94f,
                normBottom = 0.16f,
                rawText = "# 3. First-Order Rate Law",
                confidence = 0.98f,
                verified = true,
            ),
            ScanRegionEntity(
                documentId = "chem",
                regionIndex = 1,
                code = "02",
                label = "Merged Table",
                type = "TABLE",
                normLeft = 0.06f,
                normTop = 0.21f,
                normRight = 0.94f,
                normBottom = 0.56f,
                rawText = "<table><tr><th rowspan=\"2\">Temp (K)</th><th colspan=\"2\">Rate Constant k (s⁻¹)</th></tr><tr><th>Solvent A</th><th>Solvent B</th></tr><tr><td><b>298</b></td><td>1.42e-3</td><td>9.81e-4</td></tr><tr><td><b>318</b></td><td>4.19e-3</td><td>3.04e-3</td></tr></table>",
                confidence = 0.94f,
                verified = true,
            ),
            ScanRegionEntity(
                documentId = "chem",
                regionIndex = 2,
                code = "03",
                label = "LaTeX Eq. 2",
                type = "EQUATION",
                normLeft = 0.06f,
                normTop = 0.62f,
                normRight = 0.94f,
                normBottom = 0.80f,
                rawText = "\$\$k = A \\cdot e^{-E_a / RT}\$\$",
                confidence = 0.83f,
                verified = false,
            ),
        )

        dao.replaceDocumentAndRegions(thermoDoc, thermoRegions)
        dao.replaceDocumentAndRegions(linalgDoc, linalgRegions)
        dao.replaceDocumentAndRegions(chemDoc, chemRegions)
        return true
    }

    companion object {
        private const val SAMPLE_THERMO_TABLE_HTML = """<table>
  <thead>
    <tr>
      <th rowspan="2">Sample</th>
      <th colspan="2">Conductivity (W/m·K)</th>
      <th rowspan="2">Status</th>
    </tr>
    <tr>
      <th>Trial A</th>
      <th>Trial B</th>
    </tr>
  </thead>
  <tbody>
    <tr>
      <td><b>Cu-101</b></td>
      <td>398.4</td>
      <td>401.2</td>
      <td><i>Pass</i></td>
    </tr>
    <tr>
      <td><b>Al-6061</b></td>
      <td>167.0</td>
      <td>165.8</td>
      <td><i>Pass</i></td>
    </tr>
  </tbody>
</table>"""

        private const val SAMPLE_THERMO_MARKDOWN = """# 1. Thermal Conductivity Results

The **measured flux** across copper and aluminum plates showed *near-linear* decay, confirming ***strong correlation*** with Fourier's law (${'$'}R^2 = 0.994${'$'}).

**Table 1.** Comparative heat-transfer trial summary.

$SAMPLE_THERMO_TABLE_HTML

Integrating the Gaussian thermal kernel yields:

${'$'}${'$'}I = \int_{-\infty}^{\infty} e^{-x^2}\,dx = \sqrt{\pi}${'$'}${'$'}"""

        private const val SAMPLE_LINALG_MARKDOWN = """# 4.2 Orthogonal Projections

**Theorem 4.7.** For any subspace *W* of ℝⁿ, the projection matrix *P* onto *W* satisfies **P² = P** and **Pᵀ = P**.

${'$'}${'$'}P = A(A^{T}A)^{-1}A^{T}${'$'}${'$'}"""

        private const val SAMPLE_CHEM_MARKDOWN = """# 3. First-Order Rate Law

Arrhenius activation analysis across *two polar solvents* produced the following rate table:

<table><tr><th rowspan="2">Temp (K)</th><th colspan="2">Rate Constant k (s⁻¹)</th></tr><tr><th>Solvent A</th><th>Solvent B</th></tr><tr><td><b>298</b></td><td>1.42e-3</td><td>9.81e-4</td></tr><tr><td><b>318</b></td><td>4.19e-3</td><td>3.04e-3</td></tr></table>

${'$'}${'$'}k = A \cdot e^{-E_a / RT}${'$'}${'$'}"""
    }
}
