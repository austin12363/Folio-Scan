package com.folioscan.ui

import android.content.Intent
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.folioscan.ui.components.ProofNavDestination
import com.folioscan.ui.components.ProofPlateCanvas
import com.folioscan.ui.components.ProofPlateNavBar
import com.folioscan.ui.components.rememberReducedMotion
import com.folioscan.ui.screens.CompareScreen
import com.folioscan.ui.screens.CropScreen
import com.folioscan.ui.screens.ExportBottomSheet
import com.folioscan.ui.screens.LibraryScreen
import com.folioscan.ui.screens.ModelsScreen
import com.folioscan.ui.screens.ProcessingScreen
import com.folioscan.ui.screens.ScanScreen
import com.folioscan.ui.screens.SetupScreen
import com.folioscan.ui.theme.FolioScanTheme
import com.folioscan.ui.theme.FolioScanTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class FolioScanRoute {
    SETUP,
    LIBRARY,
    SCAN,
    CROP,
    PROCESSING,
    COMPARE,
    MODELS,
}

enum class ThumbKind {
    TABLE,
    MATH,
    MIXED,
}

enum class CaptureMode(val label: String) {
    SINGLE("Single"),
    BATCH("Batch"),
    BOOK_SPLIT("Book Split"),
}

enum class CompareTab(val label: String) {
    SPLIT("Split Compare"),
    RENDERED("Rendered"),
    RAW_MD("Raw MD"),
}

enum class ExportFormat(
    val extension: String,
    val label: String,
    val description: String,
) {
    DOCX("docx", ".DOCX", "Native OMML + spans"),
    MD("md", ".MD", "Markdown + HTML + TeX"),
}

enum class RegionRole {
    HEADING,
    EMPHASIS,
    TABLE,
    EQUATION,
}

@Immutable
data class ScanDoc(
    val id: String,
    val plate: String,
    val pages: Int,
    val title: String,
    val meta: String,
    val categories: Set<String>,
    val isPass: Boolean,
    val thumb: ThumbKind,
    val rawMarkdown: String = "",
    val modelToken: String = "PP-OCR-V5",
    val dpi: Int = 300,
    val processedImagePath: String? = null,
    val regions: List<OcrRegion> = emptyList(),
)

@Immutable
data class OcrRegion(
    val id: Int,
    val code: String,
    val label: String,
    val role: RegionRole,
    val yFraction: Float,
    val hFraction: Float,
    val rawPreview: String,
    val verified: Boolean = true,
    val regionIndex: Int = id - 1,
    val xFraction: Float = 0.06f,
    val wFraction: Float = 0.88f,
)

@Immutable
data class ModelInfo(
    val id: String,
    val name: String,
    val token: String,
    val params: String,
    val license: String,
    val sizeLabel: String,
    val quant: String,
    val ramLabel: String,
    val speed12Gb: String,
    val speed8Gb: String,
    val note: String,
    val installed: Boolean,
    val downloading: Boolean = false,
    val downloadPercent: Int = 0,
    val downloadStatus: String = if (installed) "INSTALLED" else "IDLE",
    val errorMessage: String? = null,
    val checksumVerified: Boolean = installed,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val requiresNativeLlamaCpp: Boolean = false,
)

@Immutable
data class ExportOptions(
    val embedOmml: Boolean = true,
    val preserveSpans: Boolean = true,
    val embedFigures: Boolean = true,
    val stripHeaders: Boolean = false,
)

@Immutable
data class ExportConfirmation(
    val fileSizeKb: Int,
    val filePath: String,
    val uriString: String? = null,
)

/**
 * Sample fixtures used exclusively by Compose `@Preview` composables.
 * Never seeded or displayed in the live production app.
 */
object FolioScanSampleData {
    val filterTabs: List<String> = listOf("All", "Tables", "LaTeX", "Verified")

    val regions: List<OcrRegion> = listOf(
        OcrRegion(
            id = 1,
            code = "01",
            label = "Heading (H1)",
            role = RegionRole.HEADING,
            yFraction = 0.066f,
            hFraction = 0.099f,
            rawPreview = "# 1. Thermal Conductivity Results",
            verified = true,
        ),
        OcrRegion(
            id = 2,
            code = "02",
            label = "Bold / Italic",
            role = RegionRole.EMPHASIS,
            yFraction = 0.198f,
            hFraction = 0.157f,
            rawPreview = "The **measured flux** showed *near-linear* decay (R² = 0.994).",
            verified = true,
        ),
        OcrRegion(
            id = 3,
            code = "03",
            label = "Merged Table",
            role = RegionRole.TABLE,
            yFraction = 0.388f,
            hFraction = 0.355f,
            rawPreview = "<table><tr><th rowspan=\"2\">Sample</th><th colspan=\"2\">W/m·K</th></tr><tr><th>A</th><th>B</th></tr><tr><td><b>Cu</b></td><td>398.4</td><td>401.2</td></tr></table>",
            verified = true,
        ),
        OcrRegion(
            id = 4,
            code = "04",
            label = "LaTeX Eq. 2",
            role = RegionRole.EQUATION,
            yFraction = 0.777f,
            hFraction = 0.182f,
            rawPreview = "\$\$I = \\int_{-\\infty}^{\\infty} e^{-x^2}\\,dx = \\sqrt{\\pi}\$\$",
            verified = false,
        ),
    )

    const val rawMarkdown: String = """# 1. Thermal Conductivity Results

The **measured flux** across copper plates showed *near-linear* decay.

<table><tr><th rowspan="2">Sample</th><th colspan="2">W/m·K</th></tr><tr><th>A</th><th>B</th></tr><tr><td><b>Cu</b></td><td>398.4</td><td>401.2</td></tr></table>"""

    val docs: List<ScanDoc> = listOf(
        ScanDoc(
            id = "preview_1",
            plate = "PL. 01",
            pages = 1,
            title = "Lab Notes Preview",
            meta = "4 BLK · 1 TBL · 1 EQ · MD",
            categories = setOf("All", "Tables", "LaTeX", "Verified"),
            isPass = true,
            thumb = ThumbKind.TABLE,
            rawMarkdown = rawMarkdown,
            regions = regions,
        ),
    )

    val models: List<ModelInfo> = listOf(
        ModelInfo(
            id = "pp_ocr_v5",
            name = "PP-OCRv5 Mobile",
            token = "PP-OCR-V5",
            params = "Mobile",
            license = "Apache 2.0",
            sizeLabel = "22.5 MB",
            quant = "ONNX FP32/INT8",
            ramLabel = "0.2 GB",
            speed12Gb = "~0.8 s/pg",
            speed8Gb = "~1.4 s/pg",
            note = "Fast multilingual text OCR (det + cls + rec) via ONNX Runtime Mobile.",
            installed = true,
            downloadPercent = 100,
            totalBytes = 22_529_099L,
        ),
        ModelInfo(
            id = "pp_structure_v3",
            name = "PP-StructureV3",
            token = "PP-STRUCT-V3",
            params = "Modular",
            license = "Apache 2.0",
            sizeLabel = "160 MB",
            quant = "ONNX + Shared OCR",
            ramLabel = "0.5 GB",
            speed12Gb = "~2.5 s/pg",
            speed8Gb = "~4 s/pg",
            note = "Layout blocks (PP-DocLayout) + SLANet-Plus HTML tables. Reuses PP-OCRv5 files.",
            installed = false,
            downloadPercent = 0,
            totalBytes = 160_049_591L,
        ),
        ModelInfo(
            id = "paddle_ocr_vl",
            name = "PaddleOCR-VL-1.6",
            token = "PADDLE-VL-1.6",
            params = "0.9B",
            license = "Apache 2.0",
            sizeLabel = "856 MB",
            quant = "Q4_K_M + mmproj",
            ramLabel = "1.3 GB",
            speed12Gb = "~7 s/pg",
            speed8Gb = "~14 s/pg",
            note = "Optional multimodal VLM requiring a native llama.cpp APK build.",
            installed = false,
            downloadPercent = 0,
            totalBytes = 897_784_960L,
            requiresNativeLlamaCpp = true,
        ),
    )
}

/**
 * Live FolioScan shell wired to Setup Wizard, Room, DataStore, CameraX,
 * real PaddleOCR ONNX decoders, ModelDownloadManager, ExportManager,
 * and GitHub Releases in-app updates via [FolioScanViewModel].
 */
@Composable
fun FolioScanApp(
    viewModel: FolioScanViewModel,
    hasCameraPermission: Boolean,
    onRequestCameraPermission: () -> Unit,
    onImportImage: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onLaunchShare: (Intent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            if (event is FolioScanUiEvent.ShowMessage) {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(
                    message = event.message,
                    actionLabel = "OK",
                    duration = SnackbarDuration.Short,
                )
            }
        }
    }

    BackHandler(
        enabled = state.showExportSheet ||
            (state.currentRoute != FolioScanRoute.LIBRARY && state.currentRoute != FolioScanRoute.SETUP) ||
            (state.currentRoute == FolioScanRoute.SETUP && state.setupCompleted),
    ) {
        viewModel.handleBack()
    }

    // First-run Setup Wizard (full-screen without bottom nav bar)
    if (state.prefsLoaded && state.currentRoute == FolioScanRoute.SETUP) {
        ProofPlateCanvas(modifier = modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxSize()) {
                SetupScreen(
                    starterModel = state.starterModel,
                    hasCameraPermission = hasCameraPermission,
                    onRequestCameraPermission = onRequestCameraPermission,
                    onDownloadStarterModel = { viewModel.startModelDownload(state.starterModel.id) },
                    onPauseStarterDownload = { viewModel.cancelModelDownload(state.starterModel.id) },
                    onFinishSetup = viewModel::completeSetup,
                )
                ProofPlateSnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 14.dp, vertical = 18.dp),
                )
            }
        }
        return
    }

    // Interactive full-screen 4-corner Crop & Adjust screen (no bottom nav bar)
    if (state.currentRoute == FolioScanRoute.CROP) {
        ProofPlateCanvas(modifier = modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxSize()) {
                CropScreen(
                    sourceBitmap = viewModel.pendingCropBitmap,
                    quad = state.pendingCropQuad,
                    isDetecting = state.isDetectingCropQuad,
                    softGrayscale = state.softGrayscale,
                    activeModelToken = state.activeModel.token,
                    cropRevision = state.cropRevision,
                    onQuadChange = viewModel::updateCropQuad,
                    onAutoDetect = viewModel::autoDetectCropQuad,
                    onResetFull = viewModel::resetCropQuadFull,
                    onRotate90 = viewModel::rotatePendingCropBitmap,
                    onToggleGrayscale = viewModel::toggleGrayscale,
                    onRetake = viewModel::cancelCrop,
                    onConfirmCrop = viewModel::confirmCropAndExtract,
                )
                ProofPlateSnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 14.dp, vertical = 18.dp),
                )
            }
        }
        return
    }

    val navDestination = when (state.currentRoute) {
        FolioScanRoute.LIBRARY, FolioScanRoute.SETUP -> ProofNavDestination.LIBRARY
        FolioScanRoute.SCAN, FolioScanRoute.CROP, FolioScanRoute.PROCESSING -> ProofNavDestination.SCAN
        FolioScanRoute.COMPARE -> ProofNavDestination.COMPARE
        FolioScanRoute.MODELS -> ProofNavDestination.MODELS
    }

    ProofPlateCanvas(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .then(
                        if (state.currentRoute == FolioScanRoute.SCAN) {
                            Modifier
                        } else {
                            Modifier.windowInsetsPadding(WindowInsets.statusBars)
                        },
                    ),
            ) {
                when (state.currentRoute) {
                    FolioScanRoute.SETUP, FolioScanRoute.CROP, FolioScanRoute.LIBRARY -> LibraryScreen(
                        docs = state.docs,
                        activeModel = state.activeModel,
                        searchQuery = state.searchQuery,
                        selectedFilter = state.selectedFilter,
                        eqVerified = state.activeEqVerified,
                        onSearchChange = viewModel::setSearchQuery,
                        onFilterSelect = viewModel::setFilter,
                        onResetFilters = viewModel::resetFilters,
                        onDocClick = viewModel::openDoc,
                        onActiveProofClick = {
                            state.docs.firstOrNull()?.let { viewModel.openDoc(it.id) }
                        },
                        onSealClick = { viewModel.navigateTo(FolioScanRoute.MODELS) },
                        onScanClick = { viewModel.navigateTo(FolioScanRoute.SCAN) },
                        onImportImage = onImportImage,
                        onOpenSetup = viewModel::openSetupWizard,
                    )

                    FolioScanRoute.SCAN -> ScanScreen(
                        activeModel = state.activeModel,
                        softGrayscale = state.softGrayscale,
                        captureMode = state.captureMode,
                        hasCameraPermission = hasCameraPermission,
                        cameraModeEnabled = true,
                        onRequestCameraPermission = onRequestCameraPermission,
                        onImportImage = onImportImage,
                        onBitmapCaptured = { bitmap, lockedQuad ->
                            viewModel.stageImageForCrop(
                                bitmap = bitmap,
                                initialQuad = lockedQuad,
                                sourceLabel = "Camera Scan",
                            )
                        },
                        onOpenModels = { viewModel.navigateTo(FolioScanRoute.MODELS) },
                        onSwapModel = viewModel::swapCameraModel,
                        onToggleGrayscale = viewModel::toggleGrayscale,
                        onSelectCaptureMode = viewModel::selectCaptureMode,
                        onBack = { viewModel.navigateTo(FolioScanRoute.LIBRARY) },
                        onCapture = {
                            if (!hasCameraPermission) {
                                onRequestCameraPermission()
                            } else {
                                onImportImage()
                            }
                        },
                        onOpenCompare = { viewModel.navigateTo(FolioScanRoute.COMPARE) },
                    )

                    FolioScanRoute.PROCESSING -> ProcessingScreen(
                        activeModel = state.activeModel,
                        regions = state.processingRegions,
                        processingStep = state.processingStep,
                        vulkanEnabled = state.vulkanEnabled,
                        isolatedProcessEnabled = state.isolatedProcessEnabled,
                        progressFraction = state.processingFraction,
                        activeStageLabel = state.processingStageLabel,
                        offlineNotice = state.processingOfflineNotice,
                        elapsedLabel = state.processingElapsedLabel,
                        processedImagePath = state.processingImagePath,
                        onOpenModels = { viewModel.navigateTo(FolioScanRoute.MODELS) },
                        onReplay = { viewModel.navigateTo(FolioScanRoute.SCAN) },
                        onOpenCompare = { viewModel.navigateTo(FolioScanRoute.COMPARE) },
                    )

                    FolioScanRoute.COMPARE -> {
                        val doc = state.activeDoc
                        CompareScreen(
                            doc = doc,
                            regions = doc?.regions.orEmpty(),
                            rawMarkdown = doc?.rawMarkdown.orEmpty(),
                            selectedTab = state.compareTab,
                            selectedRegionId = state.selectedRegionId,
                            eqVerified = state.activeEqVerified,
                            showRawLatex = state.showRawLatex,
                            onBack = { viewModel.navigateTo(FolioScanRoute.LIBRARY) },
                            onSelectTab = viewModel::setCompareTab,
                            onSelectRegion = viewModel::selectRegion,
                            onVerifyEqFlag = {
                                val flagged = doc?.regions?.firstOrNull { !it.verified }
                                if (flagged != null) {
                                    viewModel.verifyRegion(flagged.id)
                                } else {
                                    viewModel.verifyRegion(state.selectedRegionId)
                                }
                            },
                            onToggleRawLatex = viewModel::toggleRawLatex,
                            onCopyMarkdown = {
                                val content = doc?.rawMarkdown.orEmpty()
                                clipboard.setText(AnnotatedString(content))
                                viewModel.notifyMessage("Markdown copied")
                            },
                            onExportClick = viewModel::openExportSheet,
                            onUpdateRegionText = viewModel::updateRegionText,
                            onRenameDoc = viewModel::renameActiveDocument,
                            onDeleteDoc = viewModel::deleteActiveDocument,
                            onStartScan = { viewModel.navigateTo(FolioScanRoute.SCAN) },
                        )
                    }

                    FolioScanRoute.MODELS -> ModelsScreen(
                        models = state.models,
                        activeModelId = state.activeModelId,
                        ramTierGb = state.ramTierGb,
                        vulkanEnabled = state.vulkanEnabled,
                        isolatedProcessEnabled = state.isolatedProcessEnabled,
                        maxCropResPx = state.maxCropResPx,
                        memoryCautionMessage = state.memoryCautionMessage,
                        vulkanLabel = state.vulkanLabel,
                        ramDetailLabel = state.ramDetailLabel,
                        nativeLlamaLinked = state.nativeLlamaLinked,
                        onSetActiveModel = viewModel::setActiveModel,
                        onDownloadModel = viewModel::startModelDownload,
                        onCancelDownload = viewModel::cancelModelDownload,
                        onDeleteModel = viewModel::deleteModel,
                        onOpenSetup = viewModel::openSetupWizard,
                        onToggleVulkan = viewModel::toggleVulkan,
                        onToggleIsolated = viewModel::toggleIsolated,
                        onToggleMaxRes = viewModel::toggleMaxRes,
                        appVersionName = state.appVersionName,
                        updateState = state.updateState,
                        canInstallPackages = state.canInstallPackages,
                        githubToken = state.githubToken,
                        onSaveGithubToken = viewModel::setGithubToken,
                        onCheckForUpdate = viewModel::checkForAppUpdate,
                        onDownloadUpdate = viewModel::downloadAndInstallAppUpdate,
                        onInstallReadyUpdate = viewModel::installReadyAppUpdate,
                        onOpenUnknownSources = viewModel::openUnknownSourcesSettings,
                    )
                }

                ProofPlateSnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                )
            }

            ProofPlateNavBar(
                selectedDestination = navDestination,
                onSelect = { dest ->
                    viewModel.navigateTo(
                        when (dest) {
                            ProofNavDestination.LIBRARY -> FolioScanRoute.LIBRARY
                            ProofNavDestination.SCAN -> FolioScanRoute.SCAN
                            ProofNavDestination.COMPARE -> FolioScanRoute.COMPARE
                            ProofNavDestination.MODELS -> FolioScanRoute.MODELS
                        },
                    )
                },
            )
        }

        val exportDoc = state.activeDoc
        if (state.showExportSheet && exportDoc != null) {
            ExportBottomSheet(
                doc = exportDoc,
                activeModelToken = state.activeModel.token,
                format = state.exportFormat,
                options = state.exportOptions,
                isExporting = state.isExporting,
                confirmation = state.exportConfirmation,
                onDismiss = viewModel::closeExportSheet,
                onSelectFormat = viewModel::setExportFormat,
                onToggleOption = viewModel::updateExportOptions,
                onRunExport = viewModel::runExport,
                onShare = viewModel::shareLastExport,
            )
        }
    }
}

/**
 * Pure-state FolioScan preview shell (zero Android Context, Room, or CameraX dependencies).
 */
@Composable
fun FolioScanApp(
    initialRoute: FolioScanRoute = FolioScanRoute.LIBRARY,
    ramTierGb: Int = 8,
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val reducedMotion = rememberReducedMotion()

    var currentRoute by remember { mutableStateOf(initialRoute) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf("All") }
    var activeModelId by remember { mutableStateOf("pp_ocr_v5") }
    var vulkanEnabled by remember { mutableStateOf(true) }
    var isolatedProcessEnabled by remember { mutableStateOf(true) }
    var maxCropResPx by remember { mutableIntStateOf(1600) }
    var captureMode by remember { mutableStateOf(CaptureMode.SINGLE) }
    var softGrayscale by remember { mutableStateOf(true) }
    var processingStep by remember { mutableIntStateOf(if (reducedMotion) 5 else 3) }
    var compareTab by remember { mutableStateOf(CompareTab.SPLIT) }
    var selectedRegionId by remember { mutableIntStateOf(3) }
    var eqVerified by remember { mutableStateOf(false) }
    var showRawLatex by remember { mutableStateOf(false) }

    val activeModel = FolioScanSampleData.models.firstOrNull { it.id == activeModelId }
        ?: FolioScanSampleData.models.first()

    fun showToast(message: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = message,
                actionLabel = "OK",
                duration = SnackbarDuration.Short,
            )
        }
    }

    ProofPlateCanvas(modifier = modifier.fillMaxSize()) {
        if (currentRoute == FolioScanRoute.SETUP) {
            SetupScreen(
                starterModel = FolioScanSampleData.models.first().copy(installed = false),
                hasCameraPermission = false,
                onRequestCameraPermission = {},
                onDownloadStarterModel = { showToast("Downloading PP-OCRv5 (22.5 MB)") },
                onPauseStarterDownload = {},
                onFinishSetup = { currentRoute = FolioScanRoute.LIBRARY },
            )
            return@ProofPlateCanvas
        }

        if (currentRoute == FolioScanRoute.CROP) {
            CropScreen(
                sourceBitmap = null,
                quad = com.folioscan.imaging.QuadPoints.defaultInset(),
                isDetecting = false,
                softGrayscale = softGrayscale,
                activeModelToken = activeModel.token,
                cropRevision = 0,
                onQuadChange = {},
                onAutoDetect = {},
                onResetFull = {},
                onRotate90 = {},
                onToggleGrayscale = { softGrayscale = !softGrayscale },
                onRetake = { currentRoute = FolioScanRoute.SCAN },
                onConfirmCrop = { currentRoute = FolioScanRoute.PROCESSING },
            )
            return@ProofPlateCanvas
        }

        val navDestination = when (currentRoute) {
            FolioScanRoute.LIBRARY, FolioScanRoute.SETUP -> ProofNavDestination.LIBRARY
            FolioScanRoute.SCAN, FolioScanRoute.CROP, FolioScanRoute.PROCESSING -> ProofNavDestination.SCAN
            FolioScanRoute.COMPARE -> ProofNavDestination.COMPARE
            FolioScanRoute.MODELS -> ProofNavDestination.MODELS
        }

        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars),
            ) {
                when (currentRoute) {
                    FolioScanRoute.SETUP, FolioScanRoute.CROP, FolioScanRoute.LIBRARY -> LibraryScreen(
                        docs = FolioScanSampleData.docs,
                        activeModel = activeModel,
                        searchQuery = searchQuery,
                        selectedFilter = selectedFilter,
                        eqVerified = eqVerified,
                        onSearchChange = { searchQuery = it },
                        onFilterSelect = { selectedFilter = it },
                        onResetFilters = { searchQuery = ""; selectedFilter = "All" },
                        onDocClick = { currentRoute = FolioScanRoute.COMPARE },
                        onActiveProofClick = { currentRoute = FolioScanRoute.COMPARE },
                        onSealClick = { currentRoute = FolioScanRoute.MODELS },
                        onScanClick = { currentRoute = FolioScanRoute.SCAN },
                        onImportImage = {},
                        onOpenSetup = { currentRoute = FolioScanRoute.SETUP },
                    )
                    FolioScanRoute.SCAN -> ScanScreen(
                        activeModel = activeModel,
                        softGrayscale = softGrayscale,
                        captureMode = captureMode,
                        onSwapModel = {
                            activeModelId = when (activeModelId) {
                                "pp_ocr_v5" -> "pp_structure_v3"
                                "pp_structure_v3" -> "paddle_ocr_vl"
                                else -> "pp_ocr_v5"
                            }
                        },
                        onToggleGrayscale = { softGrayscale = !softGrayscale },
                        onSelectCaptureMode = { captureMode = it },
                        onBack = { currentRoute = FolioScanRoute.LIBRARY },
                        onCapture = { currentRoute = FolioScanRoute.PROCESSING },
                        onOpenCompare = { currentRoute = FolioScanRoute.COMPARE },
                    )
                    FolioScanRoute.PROCESSING -> ProcessingScreen(
                        activeModel = activeModel,
                        regions = FolioScanSampleData.regions,
                        processingStep = processingStep,
                        vulkanEnabled = vulkanEnabled,
                        isolatedProcessEnabled = isolatedProcessEnabled,
                        onReplay = { processingStep = 1 },
                        onOpenCompare = { currentRoute = FolioScanRoute.COMPARE },
                    )
                    FolioScanRoute.COMPARE -> CompareScreen(
                        doc = FolioScanSampleData.docs.first(),
                        regions = FolioScanSampleData.regions,
                        rawMarkdown = FolioScanSampleData.rawMarkdown,
                        selectedTab = compareTab,
                        selectedRegionId = selectedRegionId,
                        eqVerified = eqVerified,
                        showRawLatex = showRawLatex,
                        onBack = { currentRoute = FolioScanRoute.LIBRARY },
                        onSelectTab = { compareTab = it },
                        onSelectRegion = { selectedRegionId = it },
                        onVerifyEqFlag = { eqVerified = true },
                        onToggleRawLatex = { showRawLatex = !showRawLatex },
                        onCopyMarkdown = {
                            clipboard.setText(AnnotatedString(FolioScanSampleData.rawMarkdown))
                            showToast("Copied")
                        },
                        onExportClick = { showToast("Export preview") },
                    )
                    FolioScanRoute.MODELS -> ModelsScreen(
                        models = FolioScanSampleData.models,
                        activeModelId = activeModelId,
                        ramTierGb = ramTierGb,
                        vulkanEnabled = vulkanEnabled,
                        isolatedProcessEnabled = isolatedProcessEnabled,
                        maxCropResPx = maxCropResPx,
                        onSetActiveModel = { activeModelId = it },
                        onDownloadModel = {},
                        onOpenSetup = { currentRoute = FolioScanRoute.SETUP },
                        onToggleVulkan = { vulkanEnabled = !vulkanEnabled },
                        onToggleIsolated = { isolatedProcessEnabled = !isolatedProcessEnabled },
                        onToggleMaxRes = { maxCropResPx = if (maxCropResPx == 1600) 2048 else 1600 },
                    )
                }
                ProofPlateSnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                )
            }
            ProofPlateNavBar(
                selectedDestination = navDestination,
                onSelect = { dest ->
                    currentRoute = when (dest) {
                        ProofNavDestination.LIBRARY -> FolioScanRoute.LIBRARY
                        ProofNavDestination.SCAN -> FolioScanRoute.SCAN
                        ProofNavDestination.COMPARE -> FolioScanRoute.COMPARE
                        ProofNavDestination.MODELS -> FolioScanRoute.MODELS
                    }
                },
            )
        }
    }
}

@Composable
private fun ProofPlateSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    SnackbarHost(
        hostState = hostState,
        modifier = modifier,
    ) { data ->
        Snackbar(
            shape = MaterialTheme.shapes.small,
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            action = data.visuals.actionLabel?.let { label ->
                {
                    TextButton(onClick = { data.performAction() }) {
                        Text(
                            text = label.uppercase(),
                            style = MaterialTheme.typography.labelMedium,
                            color = FolioScanTokens.colors.sealContainer,
                        )
                    }
                }
            },
        ) {
            Text(
                text = data.visuals.message,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Preview(name = "FolioScan Setup — Light", showBackground = true, widthDp = 390, heightDp = 844)
@Preview(
    name = "FolioScan Setup — Dark",
    showBackground = true,
    widthDp = 390,
    heightDp = 844,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun FolioScanAppSetupPreview() {
    FolioScanTheme {
        FolioScanApp(initialRoute = FolioScanRoute.SETUP)
    }
}

@Preview(name = "FolioScan App — Light", showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun FolioScanAppPreview() {
    FolioScanTheme {
        FolioScanApp()
    }
}
