package com.folioscan.ui

import android.content.Intent
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.folioscan.AppContainer
import com.folioscan.BuildConfig
import com.folioscan.data.db.ScanDocumentEntity
import com.folioscan.data.db.ScanDocumentWithRegions
import com.folioscan.data.db.ScanRegionEntity
import com.folioscan.data.models.DeviceMemorySnapshot
import com.folioscan.data.models.DownloadStatus
import com.folioscan.data.models.ModelCatalog
import com.folioscan.data.prefs.DarkThemeMode
import com.folioscan.data.prefs.EnginePreferencesState
import com.folioscan.export.ExportDocument
import com.folioscan.export.ExportFormat as CoreExportFormat
import com.folioscan.export.ExportOptions as CoreExportOptions
import com.folioscan.export.ExportRegion
import com.folioscan.export.ExportRegionType
import com.folioscan.export.ExportResult
import com.folioscan.imaging.NormPoint
import com.folioscan.imaging.QuadGeometry
import com.folioscan.imaging.QuadPoints
import com.folioscan.ocr.LlamaJniBridge
import com.folioscan.ocr.OcrEngineStatus
import com.folioscan.ocr.OcrRegionType
import com.folioscan.ocr.OcrRunOptions
import com.folioscan.ocr.OcrStage
import com.folioscan.update.AppReleaseInfo
import com.folioscan.update.UpdateCheckState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface FolioScanUiEvent {
    data class ShowMessage(val message: String) : FolioScanUiEvent
    data class LaunchShare(val intent: Intent) : FolioScanUiEvent
    data class LaunchIntent(val intent: Intent) : FolioScanUiEvent
}

data class FolioScanUiState(
    val prefsLoaded: Boolean = false,
    val setupCompleted: Boolean = false,
    val currentRoute: FolioScanRoute = FolioScanRoute.LIBRARY,
    val docs: List<ScanDoc> = emptyList(),
    val activeDocId: String? = null,
    val searchQuery: String = "",
    val selectedFilter: String = "All",
    val models: List<ModelInfo> = emptyList(),
    val activeModelId: String = EnginePreferencesState.DEFAULT_MODEL_ID,
    val nativeLlamaLinked: Boolean = false,
    val ramTierGb: Int = 8,
    val ramDetailLabel: String? = null,
    val vulkanLabel: String = "VULKAN 1.3",
    val memoryCautionMessage: String? = null,
    val vulkanEnabled: Boolean = true,
    val isolatedProcessEnabled: Boolean = true,
    val maxCropResPx: Int = EnginePreferencesState.DEFAULT_MAX_CROP_RESOLUTION,
    val softGrayscale: Boolean = true,
    val darkThemeMode: DarkThemeMode = DarkThemeMode.SYSTEM,
    val githubToken: String = "",
    val appVersionName: String = BuildConfig.VERSION_NAME,
    val updateState: UpdateCheckState = UpdateCheckState.Idle,
    val canInstallPackages: Boolean = true,
    val captureMode: CaptureMode = CaptureMode.SINGLE,
    val cropRevision: Int = 0,
    val pendingCropQuad: QuadPoints = QuadPoints.defaultInset(),
    val isDetectingCropQuad: Boolean = false,
    val pendingCropReturnRoute: FolioScanRoute = FolioScanRoute.SCAN,
    val processingStep: Int = 0,
    val processingFraction: Float? = null,
    val processingStageLabel: String? = null,
    val processingOfflineNotice: String? = null,
    val processingImagePath: String? = null,
    val processingRegions: List<OcrRegion> = emptyList(),
    val processingElapsedLabel: String? = null,
    val isProcessingActive: Boolean = false,
    val compareTab: CompareTab = CompareTab.SPLIT,
    val selectedRegionId: Int = 1,
    val showRawLatex: Boolean = false,
    val showExportSheet: Boolean = false,
    val exportFormat: ExportFormat = ExportFormat.DOCX,
    val exportOptions: ExportOptions = ExportOptions(),
    val isExporting: Boolean = false,
    val exportConfirmation: ExportConfirmation? = null,
) {
    val activeModel: ModelInfo
        get() = models.firstOrNull { it.id == activeModelId }
            ?: models.firstOrNull()
            ?: FolioScanSampleData.models.first()

    val starterModel: ModelInfo
        get() = models.firstOrNull { it.id == ModelCatalog.MODEL_ID_PP_OCR_V5 }
            ?: models.firstOrNull()
            ?: FolioScanSampleData.models.first()

    val activeDoc: ScanDoc?
        get() = docs.firstOrNull { it.id == activeDocId } ?: docs.firstOrNull()

    val activeEqVerified: Boolean
        get() {
            val doc = activeDoc ?: return false
            return doc.isPass || (doc.regions.isNotEmpty() && doc.regions.all { it.verified })
        }
}

class FolioScanViewModel(
    private val container: AppContainer,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        FolioScanUiState(
            canInstallPackages = container.updateManager.canRequestPackageInstalls(container.applicationContext),
            nativeLlamaLinked = runCatching {
                LlamaJniBridge.isLibraryLoaded && LlamaJniBridge.isLlamaCppLinked()
            }.getOrDefault(false),
        ),
    )
    val uiState: StateFlow<FolioScanUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<FolioScanUiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<FolioScanUiEvent> = _events.asSharedFlow()

    private var cachedDocsWithRegions: List<ScanDocumentWithRegions> = emptyList()
    private var memorySnapshot: DeviceMemorySnapshot? = null
    private var lastExportResult: ExportResult? = null
    private var ocrJob: Job? = null
    private var updateJob: Job? = null
    private var cropDetectJob: Job? = null
    private var pendingCropSourceLabel: String = "Scanned Plate"

    @Volatile
    var pendingCropBitmap: Bitmap? = null
        private set

    init {
        refreshMemorySnapshot()

        viewModelScope.launch {
            container.scanRepository.observeDocumentsWithRegions().collect { records ->
                cachedDocsWithRegions = records
                val mappedDocs = records.map { it.toUiDoc() }
                _uiState.update { state ->
                    val nextActiveId = when {
                        state.activeDocId != null && mappedDocs.any { it.id == state.activeDocId } -> state.activeDocId
                        mappedDocs.isNotEmpty() -> mappedDocs.first().id
                        else -> null
                    }
                    val active = mappedDocs.firstOrNull { it.id == nextActiveId }
                    val nextSelectedRegionId = when {
                        active == null || active.regions.isEmpty() -> 1
                        active.regions.any { it.id == state.selectedRegionId } -> state.selectedRegionId
                        else -> active.regions.firstOrNull { !it.verified }?.id ?: active.regions.first().id
                    }
                    state.copy(
                        docs = mappedDocs,
                        activeDocId = nextActiveId,
                        selectedRegionId = nextSelectedRegionId,
                    )
                }
            }
        }

        viewModelScope.launch {
            container.enginePreferences.preferences.collect { prefs ->
                _uiState.update { state ->
                    val safeModelId = if (ModelCatalog.findById(prefs.activeModelId) != null) {
                        prefs.activeModelId
                    } else {
                        EnginePreferencesState.DEFAULT_MODEL_ID
                    }
                    val spec = ModelCatalog.findById(safeModelId)
                    val caution = if (spec != null) memorySnapshot?.cautionMessageFor(spec) else null
                    val vkLabel = buildVulkanLabel(prefs.vulkanEnabled, memorySnapshot)
                    val nextRoute = if (!state.prefsLoaded && !prefs.setupCompleted) {
                        FolioScanRoute.SETUP
                    } else {
                        state.currentRoute
                    }
                    state.copy(
                        prefsLoaded = true,
                        setupCompleted = prefs.setupCompleted,
                        currentRoute = nextRoute,
                        activeModelId = safeModelId,
                        vulkanEnabled = prefs.vulkanEnabled,
                        isolatedProcessEnabled = prefs.isolatedProcess,
                        maxCropResPx = prefs.maxCropResolution,
                        softGrayscale = prefs.softGrayscaleDefault,
                        darkThemeMode = prefs.darkThemeMode,
                        githubToken = prefs.githubToken,
                        vulkanLabel = vkLabel,
                        memoryCautionMessage = caution,
                    )
                }
            }
        }

        viewModelScope.launch {
            container.modelDownloadManager.progress.collect { progressMap ->
                val mappedModels = ModelCatalog.models.map { spec ->
                    val prog = progressMap[spec.id]
                    val installed = prog?.status == DownloadStatus.INSTALLED ||
                        container.modelDownloadManager.isModelInstalled(spec.id)
                    val downloading = prog?.status == DownloadStatus.DOWNLOADING ||
                        prog?.status == DownloadStatus.CHECKING ||
                        prog?.status == DownloadStatus.VERIFYING
                    ModelInfo(
                        id = spec.id,
                        name = spec.name,
                        token = spec.token,
                        params = spec.params,
                        license = spec.license,
                        sizeLabel = spec.sizeLabel,
                        quant = spec.quant,
                        ramLabel = spec.ramLabel,
                        speed12Gb = spec.speed12Gb,
                        speed8Gb = spec.speed8Gb,
                        note = spec.note,
                        installed = installed,
                        downloading = downloading,
                        downloadPercent = prog?.percent ?: if (installed) 100 else 0,
                        downloadStatus = prog?.status?.name ?: if (installed) "INSTALLED" else "IDLE",
                        errorMessage = prog?.errorMessage,
                        checksumVerified = prog?.checksumVerified ?: false,
                        bytesDownloaded = prog?.bytesDownloaded ?: 0L,
                        totalBytes = prog?.totalBytes ?: spec.totalBytes,
                        requiresNativeLlamaCpp = spec.requiresNativeLlamaCpp,
                    )
                }
                _uiState.update { it.copy(models = mappedModels) }
            }
        }

        viewModelScope.launch {
            container.updateManager.state.collect { state ->
                _uiState.update {
                    it.copy(
                        updateState = state,
                        canInstallPackages = container.updateManager.canRequestPackageInstalls(
                            container.applicationContext,
                        ),
                    )
                }
            }
        }
    }

    fun refreshMemorySnapshot() {
        val snap = runCatching { container.deviceMemoryMonitor.snapshot() }.getOrNull() ?: return
        memorySnapshot = snap
        _uiState.update { state ->
            val spec = ModelCatalog.findById(state.activeModelId)
            val availGb = "%.1f".format(snap.availableRamMb / 1024.0)
            state.copy(
                ramTierGb = snap.ramTierGb,
                ramDetailLabel = "$availGb GB FREE",
                vulkanLabel = buildVulkanLabel(state.vulkanEnabled, snap),
                memoryCautionMessage = if (spec != null) snap.cautionMessageFor(spec) else null,
            )
        }
    }

    fun refreshInstallPermission() {
        _uiState.update {
            it.copy(
                canInstallPackages = container.updateManager.canRequestPackageInstalls(
                    container.applicationContext,
                ),
            )
        }
    }

    private fun buildVulkanLabel(vulkanEnabled: Boolean, snap: DeviceMemorySnapshot?): String = when {
        !vulkanEnabled -> "CPU ONLY"
        snap == null -> "VULKAN 1.3"
        snap.supportsVulkan13 -> "VULKAN 1.3"
        snap.supportsVulkan -> "VULKAN GPU"
        else -> "CPU FALLBACK"
    }

    fun completeSetup(goToScan: Boolean) {
        viewModelScope.launch {
            container.enginePreferences.setSetupCompleted(true)
        }
        _uiState.update {
            it.copy(
                setupCompleted = true,
                currentRoute = if (goToScan) FolioScanRoute.SCAN else FolioScanRoute.LIBRARY,
            )
        }
    }

    fun openSetupWizard() {
        _uiState.update { it.copy(currentRoute = FolioScanRoute.SETUP) }
    }

    fun navigateTo(route: FolioScanRoute) {
        _uiState.update { it.copy(currentRoute = route) }
    }

    fun handleBack(): Boolean {
        val state = _uiState.value
        return when {
            state.showExportSheet -> {
                closeExportSheet()
                true
            }
            state.currentRoute == FolioScanRoute.CROP -> {
                cancelCrop()
                true
            }
            state.currentRoute == FolioScanRoute.SETUP && state.setupCompleted -> {
                navigateTo(FolioScanRoute.MODELS)
                true
            }
            state.currentRoute != FolioScanRoute.LIBRARY && state.currentRoute != FolioScanRoute.SETUP -> {
                navigateTo(FolioScanRoute.LIBRARY)
                true
            }
            else -> false
        }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun setFilter(filter: String) {
        _uiState.update { it.copy(selectedFilter = filter) }
    }

    fun resetFilters() {
        _uiState.update { it.copy(searchQuery = "", selectedFilter = "All") }
    }

    fun openDoc(docId: String) {
        val doc = _uiState.value.docs.firstOrNull { it.id == docId } ?: return
        val initialRegion = doc.regions.firstOrNull { !it.verified }?.id
            ?: doc.regions.firstOrNull()?.id
            ?: 1
        _uiState.update {
            it.copy(
                activeDocId = docId,
                selectedRegionId = initialRegion,
                compareTab = CompareTab.SPLIT,
                currentRoute = FolioScanRoute.COMPARE,
            )
        }
    }

    fun renameActiveDocument(newTitle: String) {
        val doc = _uiState.value.activeDoc ?: return
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            container.scanRepository.renameDocument(doc.id, trimmed)
            _events.tryEmit(FolioScanUiEvent.ShowMessage("Renamed to $trimmed"))
        }
    }

    fun deleteActiveDocument() {
        val doc = _uiState.value.activeDoc ?: return
        viewModelScope.launch {
            container.scanRepository.deleteDocument(doc.id)
            _uiState.update { it.copy(currentRoute = FolioScanRoute.LIBRARY) }
            _events.tryEmit(FolioScanUiEvent.ShowMessage("Deleted ${doc.plate}"))
        }
    }

    fun deleteDocument(docId: String) {
        viewModelScope.launch {
            container.scanRepository.deleteDocument(docId)
            _events.tryEmit(FolioScanUiEvent.ShowMessage("Scan deleted"))
        }
    }

    fun selectCaptureMode(mode: CaptureMode) {
        _uiState.update { it.copy(captureMode = mode) }
    }

    fun toggleGrayscale() {
        val next = !_uiState.value.softGrayscale
        _uiState.update { it.copy(softGrayscale = next) }
        viewModelScope.launch { container.enginePreferences.setSoftGrayscaleDefault(next) }
    }

    /**
     * Cycles across all 3 PaddleOCR pipeline tiers:
     * PP-OCRv5 Mobile -> PP-StructureV3 -> PaddleOCR-VL-1.6.
     */
    fun swapCameraModel() {
        val nextId = when (_uiState.value.activeModelId) {
            ModelCatalog.MODEL_ID_PP_OCR_V5 -> ModelCatalog.MODEL_ID_PP_STRUCTURE_V3
            ModelCatalog.MODEL_ID_PP_STRUCTURE_V3 -> ModelCatalog.MODEL_ID_PADDLE_VL
            else -> ModelCatalog.MODEL_ID_PP_OCR_V5
        }
        setActiveModel(nextId)
    }

    fun setCompareTab(tab: CompareTab) {
        _uiState.update { it.copy(compareTab = tab) }
    }

    fun selectRegion(regionId: Int) {
        _uiState.update { it.copy(selectedRegionId = regionId) }
    }

    fun toggleRawLatex() {
        _uiState.update { it.copy(showRawLatex = !it.showRawLatex) }
    }

    fun notifyMessage(message: String) {
        _events.tryEmit(FolioScanUiEvent.ShowMessage(message))
    }

    fun verifyRegion(regionId: Int) {
        val doc = _uiState.value.activeDoc ?: return
        val region = doc.regions.firstOrNull { it.id == regionId } ?: return
        viewModelScope.launch {
            container.scanRepository.setRegionVerified(
                documentId = doc.id,
                regionIndex = region.regionIndex,
                verified = true,
            )
            _events.tryEmit(
                FolioScanUiEvent.ShowMessage("${region.label} verified"),
            )
        }
    }

    fun updateRegionText(regionIndex: Int, newRawText: String) {
        val doc = _uiState.value.activeDoc ?: return
        viewModelScope.launch {
            container.scanRepository.updateRegionText(
                documentId = doc.id,
                regionIndex = regionIndex,
                newRawText = newRawText,
            )
            _events.tryEmit(FolioScanUiEvent.ShowMessage("Region text saved offline"))
        }
    }

    /**
     * Stages a captured or imported bitmap in the interactive 4-corner Crop & Adjust screen.
     * Uses [initialQuad] if valid, otherwise runs edge-based quad detection on `Dispatchers.Default`.
     */
    fun stageImageForCrop(
        bitmap: Bitmap,
        initialQuad: QuadPoints? = null,
        sourceLabel: String = "Scanned Plate",
    ) {
        cropDetectJob?.cancel()
        val returnRoute = if (_uiState.value.currentRoute == FolioScanRoute.CROP) {
            _uiState.value.pendingCropReturnRoute
        } else {
            _uiState.value.currentRoute
        }
        pendingCropBitmap = bitmap
        pendingCropSourceLabel = sourceLabel

        val hasValidInitial = initialQuad != null && initialQuad.isConvex() && initialQuad.area() >= 0.14f
        _uiState.update { cur ->
            cur.copy(
                pendingCropReturnRoute = returnRoute,
                pendingCropQuad = if (hasValidInitial) initialQuad!! else QuadPoints.defaultInset(0.03f),
                isDetectingCropQuad = !hasValidInitial,
                cropRevision = cur.cropRevision + 1,
                currentRoute = FolioScanRoute.CROP,
            )
        }

        if (!hasValidInitial) {
            autoDetectCropQuad()
        }
    }

    fun updateCropQuad(quad: QuadPoints) {
        if (quad.isConvex() && quad.area() >= 0.04f) {
            _uiState.update { it.copy(pendingCropQuad = quad) }
        }
    }

    fun autoDetectCropQuad() {
        val bitmap = pendingCropBitmap ?: return
        cropDetectJob?.cancel()
        _uiState.update { it.copy(isDetectingCropQuad = true) }
        cropDetectJob = viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching { container.documentPreprocessor.detectDocumentQuadWithConfidence(bitmap) }.getOrNull()
            }
            _uiState.update { cur ->
                if (result != null && result.quad.isConvex() && result.quad.area() >= 0.14f) {
                    cur.copy(
                        pendingCropQuad = result.quad,
                        isDetectingCropQuad = false,
                        cropRevision = cur.cropRevision + 1,
                    )
                } else {
                    cur.copy(isDetectingCropQuad = false)
                }
            }
        }
    }

    fun resetCropQuadFull() {
        _uiState.update { cur ->
            cur.copy(
                pendingCropQuad = QuadPoints.defaultInset(0f),
                cropRevision = cur.cropRevision + 1,
            )
        }
    }

    fun rotatePendingCropBitmap() {
        val currentBitmap = pendingCropBitmap ?: return
        cropDetectJob?.cancel()
        val oldQuad = _uiState.value.pendingCropQuad
        viewModelScope.launch {
            val rotated = withContext(Dispatchers.Default) {
                container.documentPreprocessor.rotateBitmap(currentBitmap, 90)
            }
            val rotatedCorners = oldQuad.asList().map { pt ->
                NormPoint(x = (1f - pt.y).coerceIn(0f, 1f), y = pt.x.coerceIn(0f, 1f))
            }
            val nextQuad = QuadGeometry.orderCorners(rotatedCorners)
            pendingCropBitmap = rotated
            _uiState.update { cur ->
                cur.copy(
                    pendingCropQuad = nextQuad,
                    cropRevision = cur.cropRevision + 1,
                )
            }
        }
    }

    fun cancelCrop() {
        cropDetectJob?.cancel()
        val backRoute = _uiState.value.pendingCropReturnRoute
        pendingCropBitmap = null
        _uiState.update { it.copy(currentRoute = backRoute, isDetectingCropQuad = false) }
    }

    fun confirmCropAndExtract() {
        val bitmap = pendingCropBitmap ?: return
        val quad = _uiState.value.pendingCropQuad
        val label = pendingCropSourceLabel
        cropDetectJob?.cancel()
        pendingCropBitmap = null
        captureOrImportBitmap(bitmap = bitmap, sourceLabel = label, overrideQuad = quad)
    }

    /**
     * Runs the real preprocessing + PaddleOCR pipeline on a captured or imported bitmap.
     * Uses `ocrResult.suggestedTitle` for the saved plate title and never fabricates mock text.
     */
    fun captureOrImportBitmap(
        bitmap: Bitmap,
        sourceLabel: String = "Scanned Plate",
        overrideQuad: QuadPoints? = null,
    ) {
        ocrJob?.cancel()

        val state = _uiState.value
        val docId = "scan_${System.currentTimeMillis()}"

        _uiState.update {
            it.copy(
                currentRoute = FolioScanRoute.PROCESSING,
                isProcessingActive = true,
                processingStep = 0,
                processingFraction = 0.05f,
                processingStageLabel = "STAGE 0 · PREPARING IMAGE",
                processingOfflineNotice = null,
                processingImagePath = null,
                processingElapsedLabel = null,
                processingRegions = emptyList(),
            )
        }

        ocrJob = viewModelScope.launch {
            val plateLabel = runCatching { container.scanRepository.nextPlateLabel() }.getOrDefault("PL. 01")
            val sourcePath = runCatching {
                container.scanRepository.saveBitmap(
                    documentId = docId,
                    fileName = "plate_source.jpg",
                    bitmap = bitmap,
                )
            }.getOrNull()

            _uiState.update { it.copy(processingImagePath = sourcePath) }

            val options = OcrRunOptions(
                documentId = docId,
                modelId = state.activeModelId,
                useVulkan = state.vulkanEnabled,
                maxCropResolutionPx = state.maxCropResPx,
                softGrayscale = state.softGrayscale,
                dpi = 300,
                saveRegionCrops = true,
                overrideQuad = overrideQuad,
            )

            val ocrResult = runCatching {
                container.ocrPipeline.run(
                    sourceBitmap = bitmap,
                    options = options,
                    onProgress = { progress ->
                        val step = when (progress.stage) {
                            OcrStage.PREPROCESSING -> 0
                            OcrStage.LAYOUT_DETECTION -> 1
                            OcrStage.REGION_OCR -> (1 + progress.currentRegionIndex).coerceAtMost(4)
                            OcrStage.ASSEMBLING -> 4
                            OcrStage.COMPLETE -> 5
                            OcrStage.FAILED -> 0
                        }
                        val offlineHint = if (progress.status != OcrEngineStatus.READY) {
                            progress.message
                        } else {
                            null
                        }
                        _uiState.update { cur ->
                            cur.copy(
                                processingStep = step,
                                processingFraction = progress.progressFraction,
                                processingStageLabel = progress.activeLabel.uppercase(),
                                processingOfflineNotice = offlineHint,
                            )
                        }
                    },
                )
            }.getOrElse { error ->
                _uiState.update { cur ->
                    cur.copy(
                        isProcessingActive = false,
                        processingStageLabel = "EXTRACTION INTERRUPTED",
                        processingOfflineNotice = error.message ?: "Unable to run offline PaddleOCR pipeline.",
                    )
                }
                _events.tryEmit(FolioScanUiEvent.ShowMessage("OCR interrupted: ${error.message ?: "error"}"))
                return@launch
            }

            val now = System.currentTimeMillis()
            val regionEntities = ocrResult.regions.map { reg ->
                ScanRegionEntity(
                    documentId = docId,
                    regionIndex = reg.index,
                    code = reg.code,
                    label = reg.label,
                    type = reg.type.name,
                    normLeft = reg.rect.left,
                    normTop = reg.rect.top,
                    normRight = reg.rect.right,
                    normBottom = reg.rect.bottom,
                    rawText = reg.rawText,
                    confidence = reg.confidence,
                    verified = reg.verified,
                    cropImagePath = reg.cropImagePath,
                )
            }
            val tableCount = ocrResult.regions.count { it.type == OcrRegionType.TABLE }
            val eqCount = ocrResult.regions.count { it.type == OcrRegionType.EQUATION }
            val isPass = ocrResult.usedNativeInference && ocrResult.regions.all { it.verified }
            val categories = buildSet {
                add("All")
                if (tableCount > 0) add("Tables")
                if (eqCount > 0) add("LaTeX")
                if (isPass) add("Verified")
            }
            val thumbKind = when {
                tableCount > 0 && eqCount > 0 -> "MIXED"
                tableCount > 0 -> "TABLE"
                eqCount > 0 -> "MATH"
                else -> "MIXED"
            }
            val metaParts = buildList {
                add("${ocrResult.regions.size} BLK")
                if (tableCount > 0) add("$tableCount TBL")
                if (eqCount > 0) add("$eqCount EQ")
                add(if (ocrResult.usedNativeInference) "MD" else "DRAFT")
            }
            val title = ocrResult.suggestedTitle
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: "$sourceLabel · $plateLabel"

            val docEntity = ScanDocumentEntity(
                id = docId,
                plateLabel = plateLabel,
                title = title,
                pageCount = 1,
                metaSummary = metaParts.joinToString(" · "),
                categoriesCsv = ScanDocumentEntity.encodeCategories(categories),
                thumbKind = thumbKind,
                isVerifiedPass = isPass,
                sourceImagePath = sourcePath,
                processedImagePath = ocrResult.processedImagePath ?: sourcePath,
                modelToken = ocrResult.modelToken,
                dpi = ocrResult.dpi,
                rawMarkdown = ocrResult.rawMarkdown,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            )

            runCatching { container.scanRepository.saveScannedPlate(docEntity, regionEntities) }

            val uiRegions = regionEntities.map { it.toUiRegion() }
            val notice = if (ocrResult.usedNativeInference) null else ocrResult.statusMessage
            _uiState.update { cur ->
                cur.copy(
                    activeDocId = docId,
                    isProcessingActive = false,
                    processingStep = 5,
                    processingFraction = 1f,
                    processingStageLabel = if (ocrResult.usedNativeInference) {
                        "EXTRACTION COMPLETE"
                    } else {
                        "MODEL NOT READY · LAYOUT SAVED"
                    },
                    processingOfflineNotice = notice,
                    processingImagePath = ocrResult.processedImagePath ?: sourcePath,
                    processingElapsedLabel = "${ocrResult.elapsedMs} ms",
                    processingRegions = uiRegions,
                )
            }
            _events.tryEmit(
                FolioScanUiEvent.ShowMessage(
                    if (ocrResult.usedNativeInference) {
                        "$plateLabel extracted with ${ocrResult.modelToken}"
                    } else {
                        "$plateLabel saved — download model in Models"
                    },
                ),
            )
        }
    }

    fun setActiveModel(modelId: String) {
        val spec = ModelCatalog.findById(modelId) ?: return
        val installed = container.modelDownloadManager.isModelInstalled(modelId)
        viewModelScope.launch {
            container.enginePreferences.setActiveModelId(modelId)
            val suffix = if (installed) "set active" else "selected (download weights to run OCR)"
            _events.tryEmit(FolioScanUiEvent.ShowMessage("${spec.token} $suffix"))
        }
    }

    fun startModelDownload(modelId: String) {
        val spec = ModelCatalog.findById(modelId) ?: return
        viewModelScope.launch {
            val result = container.modelDownloadManager.downloadModel(modelId)
            result.onSuccess {
                // Auto-select the starter engine once installed
                if (modelId == ModelCatalog.MODEL_ID_PP_OCR_V5 ||
                    !container.modelDownloadManager.isModelInstalled(_uiState.value.activeModelId)
                ) {
                    container.enginePreferences.setActiveModelId(modelId)
                }
                _events.tryEmit(FolioScanUiEvent.ShowMessage("${spec.token} installed locally"))
            }.onFailure { error ->
                if (error !is CancellationException) {
                    _events.tryEmit(
                        FolioScanUiEvent.ShowMessage(
                            "Download failed: ${error.message ?: "check network"}",
                        ),
                    )
                }
            }
        }
    }

    fun cancelModelDownload(modelId: String) {
        container.modelDownloadManager.pause(modelId)
        val token = ModelCatalog.findById(modelId)?.token ?: modelId
        _events.tryEmit(FolioScanUiEvent.ShowMessage("$token download paused (resumable)"))
    }

    fun deleteModel(modelId: String) {
        val token = ModelCatalog.findById(modelId)?.token ?: modelId
        viewModelScope.launch(Dispatchers.IO) {
            val deleted = container.modelDownloadManager.deleteModel(modelId)
            if (deleted) {
                _events.tryEmit(FolioScanUiEvent.ShowMessage("Deleted $token weights"))
            }
        }
    }

    fun toggleVulkan() {
        val next = !_uiState.value.vulkanEnabled
        viewModelScope.launch { container.enginePreferences.setVulkanEnabled(next) }
    }

    fun toggleIsolated() {
        val next = !_uiState.value.isolatedProcessEnabled
        viewModelScope.launch { container.enginePreferences.setIsolatedProcess(next) }
    }

    fun toggleMaxRes() {
        val next = if (_uiState.value.maxCropResPx == EnginePreferencesState.DEFAULT_MAX_CROP_RESOLUTION) {
            EnginePreferencesState.HIGH_MAX_CROP_RESOLUTION
        } else {
            EnginePreferencesState.DEFAULT_MAX_CROP_RESOLUTION
        }
        viewModelScope.launch { container.enginePreferences.setMaxCropResolution(next) }
    }

    /* ─── GitHub Releases In-App Auto-Updater ─── */

    fun setGithubToken(token: String) {
        val trimmed = token.trim()
        _uiState.update { it.copy(githubToken = trimmed) }
        viewModelScope.launch {
            container.enginePreferences.setGithubToken(trimmed)
            _events.tryEmit(
                FolioScanUiEvent.ShowMessage(
                    if (trimmed.isEmpty()) "GitHub token cleared" else "GitHub token saved locally",
                ),
            )
        }
    }

    fun checkForAppUpdate() {
        updateJob?.cancel()
        val state = _uiState.value
        updateJob = viewModelScope.launch {
            val result = container.updateManager.checkForUpdate(
                currentVersion = state.appVersionName,
                githubToken = state.githubToken,
            )
            when (result) {
                is UpdateCheckState.UpToDate ->
                    _events.tryEmit(FolioScanUiEvent.ShowMessage("FolioScan v${result.currentVersion} is up to date"))
                is UpdateCheckState.UpdateAvailable ->
                    _events.tryEmit(FolioScanUiEvent.ShowMessage("Update available: v${result.release.versionName}"))
                is UpdateCheckState.Error ->
                    _events.tryEmit(FolioScanUiEvent.ShowMessage(result.message))
                else -> Unit
            }
        }
    }

    fun downloadAndInstallAppUpdate(release: AppReleaseInfo) {
        updateJob?.cancel()
        val token = _uiState.value.githubToken
        updateJob = viewModelScope.launch {
            container.updateManager.downloadUpdate(
                context = container.applicationContext,
                release = release,
                githubToken = token,
            ).collect { step ->
                if (step is UpdateCheckState.ReadyToInstall) {
                    launchApkInstallerIfPermitted(step)
                } else if (step is UpdateCheckState.Error) {
                    _events.tryEmit(FolioScanUiEvent.ShowMessage(step.message))
                }
            }
        }
    }

    fun installReadyAppUpdate() {
        val ready = _uiState.value.updateState as? UpdateCheckState.ReadyToInstall ?: return
        launchApkInstallerIfPermitted(ready)
    }

    fun openUnknownSourcesSettings() {
        val intent = container.updateManager.createUnknownSourcesSettingsIntent(container.applicationContext)
        _events.tryEmit(FolioScanUiEvent.LaunchIntent(intent))
    }

    private fun launchApkInstallerIfPermitted(ready: UpdateCheckState.ReadyToInstall) {
        val ctx = container.applicationContext
        val allowed = container.updateManager.canRequestPackageInstalls(ctx)
        _uiState.update { it.copy(canInstallPackages = allowed) }
        if (!allowed) {
            _events.tryEmit(
                FolioScanUiEvent.ShowMessage("Allow 'Install unknown apps' to install v${ready.release.versionName}"),
            )
            openUnknownSourcesSettings()
            return
        }
        val intent = runCatching {
            container.updateManager.createInstallIntent(ctx, ready.apkFile)
        }.getOrNull()
        if (intent != null) {
            _events.tryEmit(FolioScanUiEvent.LaunchIntent(intent))
        } else {
            _events.tryEmit(FolioScanUiEvent.ShowMessage("Unable to launch APK installer"))
        }
    }

    /* ─── Export ─── */

    fun openExportSheet(format: ExportFormat) {
        if (_uiState.value.activeDoc == null) {
            _events.tryEmit(FolioScanUiEvent.ShowMessage("Scan or import a page before exporting"))
            return
        }
        lastExportResult = null
        _uiState.update {
            it.copy(
                exportFormat = format,
                exportConfirmation = null,
                showExportSheet = true,
            )
        }
    }

    fun closeExportSheet() {
        _uiState.update { it.copy(showExportSheet = false) }
    }

    fun setExportFormat(format: ExportFormat) {
        lastExportResult = null
        _uiState.update { it.copy(exportFormat = format, exportConfirmation = null) }
    }

    fun updateExportOptions(options: ExportOptions) {
        _uiState.update { it.copy(exportOptions = options) }
    }

    fun runExport() {
        val state = _uiState.value
        if (state.isExporting) return

        val docId = state.activeDoc?.id ?: return
        val record = cachedDocsWithRegions.firstOrNull { it.document.id == docId } ?: return
        val exportDoc = record.toExportDocument()

        val coreOptions = CoreExportOptions(
            format = when (state.exportFormat) {
                ExportFormat.DOCX -> CoreExportFormat.DOCX
                ExportFormat.MD -> CoreExportFormat.MD
            },
            includeOmmlEquations = state.exportOptions.embedOmml,
            preserveMergedSpans = state.exportOptions.preserveSpans,
            embedCroppedFigures = state.exportOptions.embedFigures,
            stripHeadersFooters = state.exportOptions.stripHeaders,
        )

        viewModelScope.launch {
            _uiState.update { it.copy(isExporting = true) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    container.exportManager.export(
                        context = container.applicationContext,
                        document = exportDoc,
                        options = coreOptions,
                    )
                }
            }
            result.onSuccess { exported ->
                lastExportResult = exported
                val kb = ((exported.sizeBytes + 1023L) / 1024L).toInt().coerceAtLeast(1)
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportConfirmation = ExportConfirmation(
                            fileSizeKb = kb,
                            filePath = "Documents/FolioScan/${exported.file.name}",
                            uriString = exported.uriString,
                        ),
                    )
                }
                _events.tryEmit(FolioScanUiEvent.ShowMessage("Exported ${exported.file.name} offline"))
            }.onFailure { error ->
                _uiState.update { it.copy(isExporting = false) }
                _events.tryEmit(
                    FolioScanUiEvent.ShowMessage("Export failed: ${error.message ?: "unknown error"}"),
                )
            }
        }
    }

    fun shareLastExport() {
        val result = lastExportResult ?: return
        val intent = runCatching {
            container.exportManager.createShareIntent(container.applicationContext, result)
        }.getOrNull() ?: return
        _events.tryEmit(FolioScanUiEvent.LaunchShare(intent))
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(FolioScanViewModel::class.java)) {
                "Unsupported ViewModel class: ${modelClass.name}"
            }
            return FolioScanViewModel(container) as T
        }
    }
}

private fun ScanDocumentWithRegions.toUiDoc(): ScanDoc {
    val thumb = when (document.thumbKind.uppercase()) {
        "MATH" -> ThumbKind.MATH
        "MIXED" -> ThumbKind.MIXED
        else -> ThumbKind.TABLE
    }
    return ScanDoc(
        id = document.id,
        plate = document.plateLabel,
        pages = document.pageCount,
        title = document.title,
        meta = document.metaSummary,
        categories = document.categories,
        isPass = document.isVerifiedPass,
        thumb = thumb,
        rawMarkdown = document.rawMarkdown,
        modelToken = document.modelToken,
        dpi = document.dpi,
        processedImagePath = document.processedImagePath ?: document.sourceImagePath,
        regions = sortedRegions.map { it.toUiRegion() },
    )
}

private fun ScanRegionEntity.toUiRegion(): OcrRegion {
    val role = when (type.uppercase()) {
        "HEADING" -> RegionRole.HEADING
        "TABLE" -> RegionRole.TABLE
        "EQUATION" -> RegionRole.EQUATION
        else -> RegionRole.EMPHASIS
    }
    return OcrRegion(
        id = regionIndex + 1,
        regionIndex = regionIndex,
        code = code,
        label = label,
        role = role,
        xFraction = normLeft.coerceIn(0f, 0.96f),
        yFraction = normTop.coerceIn(0f, 0.96f),
        wFraction = widthFraction.coerceIn(0.04f, 1f),
        hFraction = heightFraction.coerceIn(0.04f, 1f),
        rawPreview = rawText,
        verified = verified,
    )
}

private fun ScanDocumentWithRegions.toExportDocument(): ExportDocument {
    val exportRegions = sortedRegions.map { reg ->
        val exportType = when (reg.type.uppercase()) {
            "HEADING" -> ExportRegionType.HEADING
            "TABLE" -> ExportRegionType.TABLE
            "EQUATION" -> ExportRegionType.EQUATION
            "FIGURE" -> ExportRegionType.FIGURE
            else -> ExportRegionType.PARAGRAPH
        }
        val cleanContent = if (exportType == ExportRegionType.HEADING) {
            reg.rawText.removePrefix("#").trim()
        } else {
            reg.rawText
        }
        ExportRegion(
            index = reg.regionIndex,
            type = exportType,
            content = cleanContent,
            headingLevel = 1,
            imagePath = reg.cropImagePath,
            isDisplayEquation = exportType == ExportRegionType.EQUATION,
            verified = reg.verified,
        )
    }
    return ExportDocument(
        id = document.id,
        title = document.title,
        plateLabel = document.plateLabel,
        pageCount = document.pageCount,
        modelToken = document.modelToken,
        regions = exportRegions,
    )
}
