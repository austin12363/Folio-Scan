package com.folioscan.ui

import android.content.Intent
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.folioscan.AppContainer
import com.folioscan.BuildConfig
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
import com.folioscan.ocr.OcrForegroundService
import com.folioscan.ocr.PaddleVlTaskMode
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
    val models: List<ModelInfo> = emptyList(),
    val ramTierGb: Int = 8,
    val ramDetailLabel: String? = null,
    val maxCropResPx: Int = EnginePreferencesState.DEFAULT_MAX_CROP_RESOLUTION,
    val cpuThreads: Int = 0,
    val recognizeCharts: Boolean = true,
    val recognizeSeals: Boolean = true,
    val autoMergeMultiPage: Boolean = true,
    val softGrayscale: Boolean = true,
    val darkThemeMode: DarkThemeMode = DarkThemeMode.SYSTEM,
    val githubToken: String = "",
    val appVersionName: String = BuildConfig.VERSION_NAME,
    val updateState: UpdateCheckState = UpdateCheckState.Idle,
    val canInstallPackages: Boolean = true,
    val selectedTaskMode: PaddleVlTaskMode = PaddleVlTaskMode.AUTO,
    val pendingAppendDocId: String? = null,
    val cropRevision: Int = 0,
    val pendingCropQuad: QuadPoints = QuadPoints.defaultInset(),
    val isDetectingCropQuad: Boolean = false,
    val pendingCropReturnRoute: FolioScanRoute = FolioScanRoute.SCAN,
    val documentTab: DocumentTab = DocumentTab.DOCUMENT,
    val selectedRegionId: Int = 1,
    val showExportSheet: Boolean = false,
    val exportFormat: ExportFormat = ExportFormat.DOCX,
    val exportOptions: ExportOptions = ExportOptions(),
    val isExporting: Boolean = false,
    val exportConfirmation: ExportConfirmation? = null,
) {
    val activeModel: ModelInfo
        get() = models.firstOrNull { it.id == ModelCatalog.MODEL_ID_PADDLE_VL_1_8 }
            ?: models.firstOrNull()
            ?: FolioSampleData.model

    val activeDoc: ScanDoc?
        get() = docs.firstOrNull { it.id == activeDocId }
}

class FolioScanViewModel(
    private val container: AppContainer,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        FolioScanUiState(
            canInstallPackages = container.updateManager.canRequestPackageInstalls(container.applicationContext),
        ),
    )
    val uiState: StateFlow<FolioScanUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<FolioScanUiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<FolioScanUiEvent> = _events.asSharedFlow()

    private var cachedDocsWithRegions: List<ScanDocumentWithRegions> = emptyList()
    private var memorySnapshot: DeviceMemorySnapshot? = null
    private var lastExportResult: ExportResult? = null
    private var updateJob: Job? = null
    private var cropDetectJob: Job? = null
    private var pendingCropSourceLabel: String = "Scan"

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
                        else -> state.activeDocId
                    }
                    val active = mappedDocs.firstOrNull { it.id == nextActiveId }
                    val nextSelectedRegionId = when {
                        active == null || active.regions.isEmpty() -> 1
                        active.regions.any { it.id == state.selectedRegionId } -> state.selectedRegionId
                        else -> active.regions.first().id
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
                    val nextRoute = if (!state.prefsLoaded && !prefs.setupCompleted) {
                        FolioScanRoute.SETUP
                    } else {
                        state.currentRoute
                    }
                    state.copy(
                        prefsLoaded = true,
                        setupCompleted = prefs.setupCompleted,
                        currentRoute = nextRoute,
                        maxCropResPx = prefs.maxCropResolution,
                        cpuThreads = prefs.cpuThreads,
                        recognizeCharts = prefs.recognizeCharts,
                        recognizeSeals = prefs.recognizeSeals,
                        autoMergeMultiPage = prefs.autoMergeMultiPage,
                        softGrayscale = prefs.softGrayscaleDefault,
                        darkThemeMode = prefs.darkThemeMode,
                        githubToken = prefs.githubToken,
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
                        sizeLabel = spec.sizeLabel,
                        quant = spec.quant,
                        note = spec.note,
                        installed = installed,
                        downloading = downloading,
                        downloadPercent = prog?.percent ?: if (installed) 100 else 0,
                        downloadStatus = prog?.status?.name ?: if (installed) "INSTALLED" else "IDLE",
                        errorMessage = prog?.errorMessage,
                        checksumVerified = prog?.checksumVerified ?: false,
                        bytesDownloaded = prog?.bytesDownloaded ?: 0L,
                        totalBytes = prog?.totalBytes ?: spec.totalBytes,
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
        val availGb = "%.1f".format(snap.availableRamMb / 1024.0)
        _uiState.update {
            it.copy(
                ramTierGb = snap.ramTierGb,
                ramDetailLabel = "$availGb GB free",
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

    fun completeSetup() {
        viewModelScope.launch {
            container.enginePreferences.setSetupCompleted(true)
        }
        _uiState.update {
            it.copy(
                setupCompleted = true,
                currentRoute = FolioScanRoute.LIBRARY,
            )
        }
    }

    fun navigateTo(route: FolioScanRoute) {
        _uiState.update { it.copy(currentRoute = route) }
    }

    fun startNewScan() {
        _uiState.update {
            it.copy(
                pendingAppendDocId = null,
                selectedTaskMode = PaddleVlTaskMode.AUTO,
                currentRoute = FolioScanRoute.SCAN,
            )
        }
    }

    fun prepareImport(appendToDocId: String?) {
        _uiState.update {
            it.copy(
                pendingAppendDocId = appendToDocId,
                selectedTaskMode = PaddleVlTaskMode.AUTO,
            )
        }
    }

    fun startAddPage(docId: String) {
        _uiState.update {
            it.copy(
                pendingAppendDocId = docId,
                activeDocId = docId,
                selectedTaskMode = PaddleVlTaskMode.AUTO,
                currentRoute = FolioScanRoute.SCAN,
            )
        }
    }

    fun openDocument(docId: String) {
        val doc = _uiState.value.docs.firstOrNull { it.id == docId }
        _uiState.update {
            it.copy(
                activeDocId = docId,
                documentTab = DocumentTab.DOCUMENT,
                selectedRegionId = doc?.regions?.firstOrNull()?.id ?: 1,
                currentRoute = FolioScanRoute.DOCUMENT,
            )
        }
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
            state.currentRoute == FolioScanRoute.SCAN && state.pendingAppendDocId != null -> {
                _uiState.update {
                    it.copy(
                        pendingAppendDocId = null,
                        currentRoute = FolioScanRoute.DOCUMENT,
                    )
                }
                true
            }
            state.currentRoute == FolioScanRoute.SETTINGS && !state.setupCompleted -> {
                navigateTo(FolioScanRoute.SETUP)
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

    fun setDocumentTab(tab: DocumentTab) {
        _uiState.update { it.copy(documentTab = tab) }
    }

    fun selectRegion(regionId: Int) {
        _uiState.update { it.copy(selectedRegionId = regionId) }
    }

    fun setSelectedTaskMode(mode: PaddleVlTaskMode) {
        _uiState.update { it.copy(selectedTaskMode = mode) }
    }

    fun notifyMessage(message: String) {
        _events.tryEmit(FolioScanUiEvent.ShowMessage(message))
    }

    /* ─── Crop & Stage ─── */

    fun stageImageForCrop(
        bitmap: Bitmap,
        initialQuad: QuadPoints? = null,
        sourceLabel: String = "Scan",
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
            pendingCropBitmap = rotated
            _uiState.update { cur ->
                cur.copy(
                    pendingCropQuad = QuadGeometry.orderCorners(rotatedCorners),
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

    /**
     * Immediately saves the dewarped JPEG, inserts a `QUEUED` Room document (or prepares an append),
     * dispatches to `OcrForegroundService` (`:ocr` FIFO queue), and returns straight to `LIBRARY`
     * (or `DOCUMENT` when appending a page).
     */
    fun enqueueScanInBackground() {
        val bitmap = pendingCropBitmap ?: return
        val state = _uiState.value
        val quad = state.pendingCropQuad
        val appendToDocId = state.pendingAppendDocId
        val taskMode = state.selectedTaskMode
        val label = pendingCropSourceLabel

        cropDetectJob?.cancel()
        pendingCropBitmap = null

        val targetDocId = appendToDocId ?: "scan_${System.currentTimeMillis()}"
        val nextPageIndex = if (appendToDocId != null) {
            (cachedDocsWithRegions.firstOrNull { it.document.id == appendToDocId }?.document?.pageCount ?: 1)
        } else {
            0
        }

        // Navigate immediately for zero-wait UX
        _uiState.update { cur ->
            cur.copy(
                activeDocId = targetDocId,
                pendingAppendDocId = null,
                currentRoute = if (appendToDocId != null) FolioScanRoute.DOCUMENT else FolioScanRoute.LIBRARY,
            )
        }
        _events.tryEmit(
            FolioScanUiEvent.ShowMessage(
                if (appendToDocId != null) {
                    "Adding page ${nextPageIndex + 1} in background"
                } else {
                    "Scanning in background — safe to minimize"
                },
            ),
        )

        viewModelScope.launch {
            val savedPath = withContext(Dispatchers.Default) {
                val dewarped = runCatching {
                    container.documentPreprocessor.dewarpPerspective(
                        source = bitmap,
                        quad = quad,
                        maxEdgePx = state.maxCropResPx,
                    )
                }.getOrDefault(bitmap)
                val fileName = if (appendToDocId != null) {
                    "page_${nextPageIndex + 1}_${System.currentTimeMillis()}.jpg"
                } else {
                    "plate_source.jpg"
                }
                container.scanRepository.saveBitmap(
                    documentId = targetDocId,
                    fileName = fileName,
                    bitmap = dewarped,
                )
            }

            if (appendToDocId == null) {
                container.scanRepository.insertPendingDocument(
                    documentId = targetDocId,
                    title = label,
                    sourceImagePath = savedPath,
                    taskMode = taskMode.name,
                    modelToken = ModelCatalog.defaultModel.token,
                    dpi = 300,
                )
            } else {
                container.scanRepository.updateProcessingProgress(
                    documentId = targetDocId,
                    status = com.folioscan.data.db.ScanDocumentEntity.STATUS_QUEUED,
                    progressPercent = 0,
                    progressMessage = "Queued page ${nextPageIndex + 1}…",
                )
            }

            OcrForegroundService.enqueueScan(
                context = container.applicationContext,
                documentId = targetDocId,
                imagePath = savedPath,
                taskMode = taskMode,
                maxCropResolutionPx = state.maxCropResPx,
                softGrayscale = state.softGrayscale,
                recognizeCharts = state.recognizeCharts,
                recognizeSeals = state.recognizeSeals,
                mergeMultiPage = state.autoMergeMultiPage,
                cpuThreads = state.cpuThreads,
                pageIndex = nextPageIndex,
                appendToDocumentId = appendToDocId,
                dpi = 300,
            )
        }
    }

    fun reRunRegionInBackground(regionIndex: Int, taskMode: PaddleVlTaskMode) {
        val doc = _uiState.value.activeDoc ?: return
        val region = doc.regions.firstOrNull { it.regionIndex == regionIndex } ?: return
        val cropPath = region.cropImagePath ?: doc.processedImagePath ?: return
        val state = _uiState.value

        viewModelScope.launch {
            container.scanRepository.updateProcessingProgress(
                documentId = doc.id,
                status = com.folioscan.data.db.ScanDocumentEntity.STATUS_QUEUED,
                progressPercent = 0,
                progressMessage = "Re-running region ${region.code} as ${taskMode.label}…",
            )
            OcrForegroundService.enqueueRegionRerun(
                context = container.applicationContext,
                documentId = doc.id,
                regionIndex = regionIndex,
                cropImagePath = cropPath,
                taskMode = taskMode,
                maxCropResolutionPx = state.maxCropResPx,
                cpuThreads = state.cpuThreads,
            )
            _events.tryEmit(
                FolioScanUiEvent.ShowMessage("Re-running region ${region.code} in background"),
            )
        }
    }

    fun cancelProcessingDoc(docId: String) {
        OcrForegroundService.cancelDocument(container.applicationContext, docId)
        _events.tryEmit(FolioScanUiEvent.ShowMessage("Scan cancelled"))
    }

    /* ─── Document CRUD ─── */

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
        deleteDocument(doc.id)
        _uiState.update { it.copy(currentRoute = FolioScanRoute.LIBRARY) }
    }

    fun deleteDocument(docId: String) {
        viewModelScope.launch {
            container.scanRepository.deleteDocument(docId)
            _events.tryEmit(FolioScanUiEvent.ShowMessage("Document deleted"))
        }
    }

    fun verifyRegion(regionId: Int) {
        val doc = _uiState.value.activeDoc ?: return
        val region = doc.regions.firstOrNull { it.id == regionId } ?: return
        viewModelScope.launch {
            container.scanRepository.setRegionVerified(doc.id, region.regionIndex, true)
            _events.tryEmit(FolioScanUiEvent.ShowMessage("${region.label} verified"))
        }
    }

    fun updateRegionText(regionIndex: Int, newRawText: String) {
        val doc = _uiState.value.activeDoc ?: return
        viewModelScope.launch {
            container.scanRepository.updateRegionText(doc.id, regionIndex, newRawText)
            _events.tryEmit(FolioScanUiEvent.ShowMessage("Saved"))
        }
    }

    /* ─── Model & Preferences ─── */

    fun startModelDownload() {
        val spec = ModelCatalog.defaultModel
        viewModelScope.launch {
            val result = container.modelDownloadManager.downloadModel(spec.id)
            result.onSuccess {
                _events.tryEmit(FolioScanUiEvent.ShowMessage("${spec.name} ready offline"))
            }.onFailure { error ->
                if (error !is CancellationException) {
                    _events.tryEmit(
                        FolioScanUiEvent.ShowMessage("Download failed: ${error.message ?: "check network"}"),
                    )
                }
            }
        }
    }

    fun pauseModelDownload() {
        container.modelDownloadManager.pause(ModelCatalog.MODEL_ID_PADDLE_VL_1_8)
        _events.tryEmit(FolioScanUiEvent.ShowMessage("Download paused — resumable anytime"))
    }

    fun deleteModel() {
        viewModelScope.launch(Dispatchers.IO) {
            if (container.modelDownloadManager.deleteModel(ModelCatalog.MODEL_ID_PADDLE_VL_1_8)) {
                _events.tryEmit(FolioScanUiEvent.ShowMessage("Deleted model weights"))
            }
        }
    }

    fun setCpuThreads(threads: Int) {
        _uiState.update { it.copy(cpuThreads = threads) }
        viewModelScope.launch { container.enginePreferences.setCpuThreads(threads) }
    }

    fun setMaxCropRes(px: Int) {
        _uiState.update { it.copy(maxCropResPx = px) }
        viewModelScope.launch { container.enginePreferences.setMaxCropResolution(px) }
    }

    fun setRecognizeCharts(enabled: Boolean) {
        _uiState.update { it.copy(recognizeCharts = enabled) }
        viewModelScope.launch { container.enginePreferences.setRecognizeCharts(enabled) }
    }

    fun setRecognizeSeals(enabled: Boolean) {
        _uiState.update { it.copy(recognizeSeals = enabled) }
        viewModelScope.launch { container.enginePreferences.setRecognizeSeals(enabled) }
    }

    fun setAutoMergeMultiPage(enabled: Boolean) {
        _uiState.update { it.copy(autoMergeMultiPage = enabled) }
        viewModelScope.launch { container.enginePreferences.setAutoMergeMultiPage(enabled) }
    }

    fun setSoftGrayscale(enabled: Boolean) {
        _uiState.update { it.copy(softGrayscale = enabled) }
        viewModelScope.launch { container.enginePreferences.setSoftGrayscaleDefault(enabled) }
    }

    fun setDarkThemeMode(mode: DarkThemeMode) {
        _uiState.update { it.copy(darkThemeMode = mode) }
        viewModelScope.launch { container.enginePreferences.setDarkThemeMode(mode) }
    }

    /* ─── GitHub Releases In-App Auto-Updater ─── */

    fun setGithubToken(token: String) {
        val trimmed = token.trim()
        _uiState.update { it.copy(githubToken = trimmed) }
        viewModelScope.launch {
            container.enginePreferences.setGithubToken(trimmed)
            _events.tryEmit(
                FolioScanUiEvent.ShowMessage(
                    if (trimmed.isEmpty()) "Token cleared" else "Token saved locally",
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
                    _events.tryEmit(FolioScanUiEvent.ShowMessage("Up to date (v${result.currentVersion})"))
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

    /* ─── Export (.DOCX / .MD / .JSON) ─── */

    fun openExportSheet(format: ExportFormat) {
        if (_uiState.value.activeDoc == null) return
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

        val coreOptions = CoreExportOptions(
            format = when (state.exportFormat) {
                ExportFormat.DOCX -> CoreExportFormat.DOCX
                ExportFormat.MD -> CoreExportFormat.MD
                ExportFormat.JSON -> CoreExportFormat.JSON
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
                        document = record.toExportDocument(),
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
                _events.tryEmit(FolioScanUiEvent.ShowMessage("Exported ${exported.file.name}"))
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

private fun ScanDocumentWithRegions.toUiDoc(): ScanDoc = ScanDoc(
    id = document.id,
    title = document.title,
    pages = document.pageCount,
    rawMarkdown = document.rawMarkdown,
    modelToken = document.modelToken,
    dpi = document.dpi,
    processedImagePath = document.processedImagePath ?: document.sourceImagePath,
    regions = sortedRegions.map { it.toUiRegion() },
    processingStatus = document.processingStatus,
    progressPercent = document.progressPercent,
    progressMessage = document.progressMessage,
    taskMode = document.taskMode,
    updatedAtEpochMs = document.updatedAtEpochMs,
)

private fun ScanRegionEntity.toUiRegion(): OcrRegion {
    val role = when (type.uppercase()) {
        "HEADING" -> RegionRole.HEADING
        "TABLE" -> RegionRole.TABLE
        "EQUATION" -> RegionRole.EQUATION
        "CHART" -> RegionRole.CHART
        "SEAL" -> RegionRole.SEAL
        "FIGURE" -> RegionRole.FIGURE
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
        pageIndex = pageIndex,
        taskMode = taskMode,
        cropImagePath = cropImagePath,
        confidence = confidence,
    )
}

private fun ScanDocumentWithRegions.toExportDocument(): ExportDocument {
    val exportRegions = sortedRegions.map { reg ->
        val exportType = when (reg.type.uppercase()) {
            "HEADING" -> ExportRegionType.HEADING
            "TABLE" -> ExportRegionType.TABLE
            "EQUATION" -> ExportRegionType.EQUATION
            "CHART" -> ExportRegionType.CHART
            "SEAL" -> ExportRegionType.SEAL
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
            pageIndex = reg.pageIndex,
            bbox = listOf(reg.normLeft, reg.normTop, reg.normRight, reg.normBottom),
            confidence = reg.confidence,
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
