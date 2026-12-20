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
import com.folioscan.ui.screens.ExportBottomSheet
import com.folioscan.ui.screens.LibraryScreen
import com.folioscan.ui.screens.ModelsScreen
import com.folioscan.ui.screens.ProcessingScreen
import com.folioscan.ui.screens.ScanScreen
import com.folioscan.ui.theme.FolioScanTheme
import com.folioscan.ui.theme.FolioScanTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class FolioScanRoute {
    LIBRARY,
    SCAN,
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
    val rawMarkdown: String = FolioScanSampleData.rawMarkdown,
    val modelToken: String = "PADDLE-VL-1.6",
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
            rawPreview = "<table> rowspan=\"2\" · colspan=\"2\" (4×4 grid)</table>",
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

The **measured flux** across copper and aluminum plates showed *near-linear* decay, confirming ***strong correlation*** with Fourier's law (${'$'}R^2 = 0.994${'$'}).

**Table 1.** Comparative heat-transfer trial summary.

<table>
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
</table>

Integrating the Gaussian thermal kernel yields:

${'$'}${'$'}I = \int_{-\infty}^{\infty} e^{-x^2}\,dx = \sqrt{\pi}${'$'}${'$'}"""

    val docs: List<ScanDoc> = listOf(
        ScanDoc(
            id = "thermo",
            plate = "PL. 01",
            pages = 4,
            title = "Thermodynamics Lab Report",
            meta = "4×4 SPAN · 14 EQ · OMML",
            categories = setOf("All", "Tables", "LaTeX", "Verified"),
            isPass = true,
            thumb = ThumbKind.TABLE,
            rawMarkdown = rawMarkdown,
            regions = regions,
        ),
        ScanDoc(
            id = "linalg",
            plate = "PL. 02",
            pages = 12,
            title = "Linear Algebra Ch. 4",
            meta = "2-COL · 28 EQ · MD",
            categories = setOf("All", "LaTeX", "Verified"),
            isPass = true,
            thumb = ThumbKind.MATH,
            rawMarkdown = rawMarkdown,
            regions = regions,
        ),
        ScanDoc(
            id = "chem",
            plate = "PL. 03",
            pages = 7,
            title = "Organic Chem Kinetics",
            meta = "3×5 SPAN · B/I · DOCX",
            categories = setOf("All", "Tables"),
            isPass = false,
            thumb = ThumbKind.MIXED,
            rawMarkdown = rawMarkdown,
            regions = regions,
        ),
    )

    val models: List<ModelInfo> = listOf(
        ModelInfo(
            id = "paddle_ocr_vl",
            name = "PaddleOCR-VL-1.6",
            token = "PADDLE-VL-1.6",
            params = "0.9B",
            license = "Apache 2.0",
            sizeLabel = "920 MB",
            quant = "Q4_K_M + mmproj",
            ramLabel = "1.3 GB",
            speed12Gb = "~7 s/pg",
            speed8Gb = "~14 s/pg",
            note = "Flagship academic VLM: bold/italic, merged tables, LaTeX & multi-column order.",
            installed = true,
            downloadPercent = 100,
        ),
        ModelInfo(
            id = "pp_structure_v3",
            name = "PP-StructureV3",
            token = "PP-STRUCT-V3",
            params = "Modular",
            license = "Apache 2.0",
            sizeLabel = "140 MB",
            quant = "ONNX FP16/INT8",
            ramLabel = "0.5 GB",
            speed12Gb = "~2.5 s/pg",
            speed8Gb = "~4 s/pg",
            note = "Modular layout (PP-DocLayout) + SLANet-Plus HTML tables + PP-FormulaNet LaTeX.",
            installed = true,
            downloadPercent = 100,
        ),
        ModelInfo(
            id = "pp_ocr_v5",
            name = "PP-OCRv5 Mobile",
            token = "PP-OCR-V5",
            params = "Mobile",
            license = "Apache 2.0",
            sizeLabel = "35 MB",
            quant = "ONNX INT8",
            ramLabel = "0.2 GB",
            speed12Gb = "~0.8 s/pg",
            speed8Gb = "~1.4 s/pg",
            note = "Ultra-fast multilingual text OCR (det + cls + rec) via ONNX Runtime Mobile.",
            installed = false,
            downloadPercent = 0,
        ),
    )
}

/**
 * Live FolioScan shell wired to Room, DataStore, CameraX, TwoStageOcrPipeline,
 * ModelDownloadManager, DeviceMemoryMonitor, and ExportManager via [FolioScanViewModel].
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
    val reducedMotion = rememberReducedMotion()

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

    BackHandler(enabled = state.showExportSheet || state.currentRoute != FolioScanRoute.LIBRARY) {
        viewModel.handleBack()
    }

    val navDestination = when (state.currentRoute) {
        FolioScanRoute.LIBRARY -> ProofNavDestination.LIBRARY
        FolioScanRoute.SCAN, FolioScanRoute.PROCESSING -> ProofNavDestination.SCAN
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
                    FolioScanRoute.LIBRARY -> LibraryScreen(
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
                            val target = state.docs.firstOrNull { it.id == "thermo" }?.id
                                ?: state.docs.firstOrNull()?.id
                                ?: "thermo"
                            viewModel.openDoc(target)
                        },
                        onSealClick = { viewModel.navigateTo(FolioScanRoute.MODELS) },
                        onScanClick = { viewModel.navigateTo(FolioScanRoute.SCAN) },
                    )

                    FolioScanRoute.SCAN -> ScanScreen(
                        activeModel = state.activeModel,
                        softGrayscale = state.softGrayscale,
                        captureMode = state.captureMode,
                        hasCameraPermission = hasCameraPermission,
                        cameraModeEnabled = true,
                        onRequestCameraPermission = onRequestCameraPermission,
                        onImportImage = onImportImage,
                        onBitmapCaptured = { bitmap ->
                            viewModel.captureOrImportBitmap(bitmap, sourceLabel = "Camera Scan")
                        },
                        onSwapModel = viewModel::swapCameraModel,
                        onToggleGrayscale = viewModel::toggleGrayscale,
                        onSelectCaptureMode = viewModel::selectCaptureMode,
                        onBack = { viewModel.navigateTo(FolioScanRoute.LIBRARY) },
                        onCapture = {
                            viewModel.replayProcessing(reducedMotion = reducedMotion)
                            viewModel.navigateTo(FolioScanRoute.PROCESSING)
                        },
                        onOpenCompare = { viewModel.navigateTo(FolioScanRoute.COMPARE) },
                    )

                    FolioScanRoute.PROCESSING -> ProcessingScreen(
                        activeModel = state.activeModel,
                        regions = state.processingRegions.ifEmpty {
                            state.activeDoc.regions.ifEmpty { FolioScanSampleData.regions }
                        },
                        processingStep = state.processingStep,
                        vulkanEnabled = state.vulkanEnabled,
                        isolatedProcessEnabled = state.isolatedProcessEnabled,
                        progressFraction = state.processingFraction,
                        activeStageLabel = state.processingStageLabel,
                        offlineNotice = state.processingOfflineNotice,
                        elapsedLabel = state.processingElapsedLabel,
                        onReplay = { viewModel.replayProcessing(reducedMotion = reducedMotion) },
                        onOpenCompare = { viewModel.navigateTo(FolioScanRoute.COMPARE) },
                    )

                    FolioScanRoute.COMPARE -> CompareScreen(
                        doc = state.activeDoc,
                        regions = state.activeDoc.regions.ifEmpty { FolioScanSampleData.regions },
                        rawMarkdown = state.activeDoc.rawMarkdown.ifBlank { FolioScanSampleData.rawMarkdown },
                        selectedTab = state.compareTab,
                        selectedRegionId = state.selectedRegionId,
                        eqVerified = state.activeEqVerified,
                        showRawLatex = state.showRawLatex,
                        onBack = { viewModel.navigateTo(FolioScanRoute.LIBRARY) },
                        onSelectTab = viewModel::setCompareTab,
                        onSelectRegion = viewModel::selectRegion,
                        onVerifyEqFlag = {
                            val flagged = state.activeDoc.regions.firstOrNull { !it.verified }
                            if (flagged != null) {
                                viewModel.verifyRegion(flagged.id)
                            } else {
                                viewModel.verifyRegion(state.selectedRegionId)
                            }
                        },
                        onToggleRawLatex = viewModel::toggleRawLatex,
                        onCopyMarkdown = {
                            val content = state.activeDoc.rawMarkdown.ifBlank { FolioScanSampleData.rawMarkdown }
                            clipboard.setText(AnnotatedString(content))
                            viewModel.notifyMessage("Markdown + HTML + LaTeX copied")
                        },
                        onExportClick = viewModel::openExportSheet,
                    )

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
                        onSetActiveModel = viewModel::setActiveModel,
                        onDownloadModel = viewModel::startModelDownload,
                        onCancelDownload = viewModel::cancelModelDownload,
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

        if (state.showExportSheet) {
            ExportBottomSheet(
                doc = state.activeDoc,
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
    ramTierGb: Int = 12,
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val reducedMotion = rememberReducedMotion()

    var currentRoute by remember { mutableStateOf(initialRoute) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf("All") }
    var activeDocId by remember { mutableStateOf("thermo") }

    var activeModelId by remember { mutableStateOf("paddle_ocr_vl") }
    var models by remember { mutableStateOf(FolioScanSampleData.models) }
    var vulkanEnabled by remember { mutableStateOf(true) }
    var isolatedProcessEnabled by remember { mutableStateOf(true) }
    var maxCropResPx by remember { mutableIntStateOf(1600) }

    var captureMode by remember { mutableStateOf(CaptureMode.SINGLE) }
    var softGrayscale by remember { mutableStateOf(true) }

    var processingStep by remember { mutableIntStateOf(if (reducedMotion) 5 else 0) }
    var processingRunId by remember { mutableIntStateOf(0) }

    var compareTab by remember { mutableStateOf(CompareTab.SPLIT) }
    var selectedRegionId by remember { mutableIntStateOf(3) }
    var eqVerified by remember { mutableStateOf(false) }
    var showRawLatex by remember { mutableStateOf(false) }

    var showExportSheet by remember { mutableStateOf(false) }
    var exportFormat by remember { mutableStateOf(ExportFormat.DOCX) }
    var exportOptions by remember { mutableStateOf(ExportOptions()) }
    var isExporting by remember { mutableStateOf(false) }
    var exportConfirmation by remember { mutableStateOf<ExportConfirmation?>(null) }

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

    val activeModel = remember(models, activeModelId) {
        models.firstOrNull { it.id == activeModelId } ?: models.first()
    }
    val activeDoc = remember(activeDocId) {
        FolioScanSampleData.docs.firstOrNull { it.id == activeDocId } ?: FolioScanSampleData.docs.first()
    }

    LaunchedEffect(currentRoute, processingRunId, reducedMotion) {
        if (currentRoute == FolioScanRoute.PROCESSING) {
            if (reducedMotion) {
                processingStep = 5
            } else {
                processingStep = 0
                for (step in 1..5) {
                    delay(720L)
                    processingStep = step
                }
            }
        }
    }

    BackHandler(enabled = showExportSheet || currentRoute != FolioScanRoute.LIBRARY) {
        when {
            showExportSheet -> showExportSheet = false
            else -> currentRoute = FolioScanRoute.LIBRARY
        }
    }

    val navDestination = when (currentRoute) {
        FolioScanRoute.LIBRARY -> ProofNavDestination.LIBRARY
        FolioScanRoute.SCAN, FolioScanRoute.PROCESSING -> ProofNavDestination.SCAN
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
                        if (currentRoute == FolioScanRoute.SCAN) {
                            Modifier
                        } else {
                            Modifier.windowInsetsPadding(WindowInsets.statusBars)
                        },
                    ),
            ) {
                when (currentRoute) {
                    FolioScanRoute.LIBRARY -> LibraryScreen(
                        docs = FolioScanSampleData.docs,
                        activeModel = activeModel,
                        searchQuery = searchQuery,
                        selectedFilter = selectedFilter,
                        eqVerified = eqVerified,
                        onSearchChange = { searchQuery = it },
                        onFilterSelect = { selectedFilter = it },
                        onResetFilters = {
                            searchQuery = ""
                            selectedFilter = "All"
                        },
                        onDocClick = { docId ->
                            activeDocId = docId
                            currentRoute = FolioScanRoute.COMPARE
                        },
                        onActiveProofClick = {
                            activeDocId = "thermo"
                            currentRoute = FolioScanRoute.COMPARE
                        },
                        onSealClick = { currentRoute = FolioScanRoute.MODELS },
                        onScanClick = { currentRoute = FolioScanRoute.SCAN },
                    )

                    FolioScanRoute.SCAN -> ScanScreen(
                        activeModel = activeModel,
                        softGrayscale = softGrayscale,
                        captureMode = captureMode,
                        onSwapModel = {
                            activeModelId = when (activeModelId) {
                                "paddle_ocr_vl" -> "pp_structure_v3"
                                "pp_structure_v3" -> "pp_ocr_v5"
                                else -> "paddle_ocr_vl"
                            }
                            val next = models.first { it.id == activeModelId }
                            showToast("Active engine: ${next.token}")
                        },
                        onToggleGrayscale = { softGrayscale = !softGrayscale },
                        onSelectCaptureMode = { captureMode = it },
                        onBack = { currentRoute = FolioScanRoute.LIBRARY },
                        onCapture = {
                            processingRunId += 1
                            currentRoute = FolioScanRoute.PROCESSING
                        },
                        onOpenCompare = { currentRoute = FolioScanRoute.COMPARE },
                    )

                    FolioScanRoute.PROCESSING -> ProcessingScreen(
                        activeModel = activeModel,
                        regions = FolioScanSampleData.regions,
                        processingStep = processingStep,
                        vulkanEnabled = vulkanEnabled,
                        isolatedProcessEnabled = isolatedProcessEnabled,
                        onReplay = { processingRunId += 1 },
                        onOpenCompare = { currentRoute = FolioScanRoute.COMPARE },
                    )

                    FolioScanRoute.COMPARE -> CompareScreen(
                        doc = activeDoc,
                        regions = FolioScanSampleData.regions,
                        rawMarkdown = FolioScanSampleData.rawMarkdown,
                        selectedTab = compareTab,
                        selectedRegionId = selectedRegionId,
                        eqVerified = eqVerified,
                        showRawLatex = showRawLatex,
                        onBack = { currentRoute = FolioScanRoute.LIBRARY },
                        onSelectTab = { compareTab = it },
                        onSelectRegion = { selectedRegionId = it },
                        onVerifyEqFlag = {
                            eqVerified = true
                            showToast("Eq. 2 verified — plate marked PASS")
                        },
                        onToggleRawLatex = { showRawLatex = !showRawLatex },
                        onCopyMarkdown = {
                            clipboard.setText(AnnotatedString(FolioScanSampleData.rawMarkdown))
                            showToast("Markdown + HTML + LaTeX copied")
                        },
                        onExportClick = { fmt ->
                            exportFormat = fmt
                            exportConfirmation = null
                            showExportSheet = true
                        },
                    )

                    FolioScanRoute.MODELS -> ModelsScreen(
                        models = models,
                        activeModelId = activeModelId,
                        ramTierGb = ramTierGb,
                        vulkanEnabled = vulkanEnabled,
                        isolatedProcessEnabled = isolatedProcessEnabled,
                        maxCropResPx = maxCropResPx,
                        onSetActiveModel = { id ->
                            val target = models.firstOrNull { it.id == id }
                            if (target != null && target.installed) {
                                activeModelId = id
                                showToast("${target.token} set active")
                            }
                        },
                        onDownloadModel = { id ->
                            val target = models.firstOrNull { it.id == id }
                            if (target != null && !target.installed && !target.downloading) {
                                scope.launch {
                                    var pct = 12
                                    models = models.map {
                                        if (it.id == id) it.copy(downloading = true, downloadPercent = pct) else it
                                    }
                                    while (pct < 100) {
                                        delay(280L)
                                        pct = (pct + 22).coerceAtMost(100)
                                        models = models.map {
                                            if (it.id == id) {
                                                it.copy(
                                                    downloading = pct < 100,
                                                    installed = pct == 100,
                                                    downloadPercent = pct,
                                                )
                                            } else {
                                                it
                                            }
                                        }
                                    }
                                    showToast("${target.token} SHA-256 verified")
                                }
                            }
                        },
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

        if (showExportSheet) {
            ExportBottomSheet(
                doc = activeDoc,
                activeModelToken = activeModel.token,
                format = exportFormat,
                options = exportOptions,
                isExporting = isExporting,
                confirmation = exportConfirmation,
                onDismiss = { showExportSheet = false },
                onSelectFormat = {
                    exportFormat = it
                    exportConfirmation = null
                },
                onToggleOption = { next -> exportOptions = next },
                onRunExport = {
                    if (!isExporting) {
                        scope.launch {
                            isExporting = true
                            delay(380L)
                            val slug = activeDoc.title
                                .lowercase()
                                .replace(Regex("[^a-z0-9]+"), "_")
                                .trim('_')
                            val kb = when (exportFormat) {
                                ExportFormat.DOCX -> if (exportOptions.embedOmml) 184 else 142
                                ExportFormat.MD -> 12
                            }
                            exportConfirmation = ExportConfirmation(
                                fileSizeKb = kb,
                                filePath = "/Documents/FolioScan/$slug.${exportFormat.extension}",
                            )
                            isExporting = false
                            showToast("Exported $slug.${exportFormat.extension} offline")
                        }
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

@Preview(name = "FolioScan App — Light", showBackground = true, widthDp = 390, heightDp = 844)
@Preview(
    name = "FolioScan App — Dark",
    showBackground = true,
    widthDp = 390,
    heightDp = 844,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun FolioScanAppPreview() {
    FolioScanTheme {
        FolioScanApp()
    }
}

@Preview(
    name = "FolioScan App — Light Font 1.3×",
    showBackground = true,
    widthDp = 390,
    heightDp = 844,
    fontScale = 1.3f,
)
@Composable
private fun FolioScanAppFontScalePreview() {
    FolioScanTheme {
        FolioScanApp()
    }
}
