package com.folioscan.ui

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.folioscan.data.prefs.DarkThemeMode
import com.folioscan.ocr.PaddleVlTaskMode
import com.folioscan.ui.screens.CropScreen
import com.folioscan.ui.screens.DocumentScreen
import com.folioscan.ui.screens.ExportBottomSheet
import com.folioscan.ui.screens.LibraryScreen
import com.folioscan.ui.screens.ScanScreen
import com.folioscan.ui.screens.SettingsScreen
import com.folioscan.ui.screens.SetupScreen
import com.folioscan.ui.theme.FolioScanTheme
import com.folioscan.update.UpdateCheckState

enum class FolioScanRoute {
    SETUP,
    LIBRARY,
    SCAN,
    CROP,
    DOCUMENT,
    SETTINGS,
}

enum class DocumentTab(val label: String) {
    DOCUMENT("Document"),
    SPLIT("Split"),
    MARKDOWN("Markdown"),
}

enum class ExportFormat(
    val extension: String,
    val label: String,
    val shortDesc: String,
) {
    DOCX("docx", ".DOCX", "Word + OMML"),
    MD("md", ".MD", "Markdown"),
    JSON("json", ".JSON", "Structured"),
}

enum class RegionRole {
    HEADING,
    EMPHASIS,
    TABLE,
    EQUATION,
    CHART,
    SEAL,
    FIGURE,
}

@Immutable
data class ScanDoc(
    val id: String,
    val title: String,
    val pages: Int,
    val rawMarkdown: String = "",
    val modelToken: String = "PADDLE-VL-1.8",
    val dpi: Int = 300,
    val processedImagePath: String? = null,
    val regions: List<OcrRegion> = emptyList(),
    val processingStatus: String = "READY",
    val progressPercent: Int = 100,
    val progressMessage: String = "",
    val taskMode: String = "AUTO",
    val updatedAtEpochMs: Long = 0L,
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
    val pageIndex: Int = 0,
    val taskMode: String = "OCR",
    val cropImagePath: String? = null,
    val confidence: Float = 1f,
)

@Immutable
data class ModelInfo(
    val id: String,
    val name: String,
    val token: String,
    val sizeLabel: String,
    val quant: String,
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

/**
 * Sample fixtures used exclusively by Compose `@Preview` composables.
 */
object FolioSampleData {
    val model = ModelInfo(
        id = "paddle_ocr_vl_1_8",
        name = "PaddleOCR-VL-1.8",
        token = "PADDLE-VL-1.8",
        sizeLabel = "987 MB",
        quant = "Q4_K_M + PP-DocLayoutV4",
        note = "Exclusive offline VLM for text, tables, formulas, charts, and seals.",
        installed = true,
        downloadPercent = 100,
        totalBytes = 1_034_619_637L,
    )

    val regions = listOf(
        OcrRegion(
            id = 1,
            code = "01",
            label = "Heading",
            role = RegionRole.HEADING,
            yFraction = 0.05f,
            hFraction = 0.09f,
            rawPreview = "# Quarterly Lab Report",
            verified = true,
        ),
        OcrRegion(
            id = 2,
            code = "02",
            label = "Table",
            role = RegionRole.TABLE,
            yFraction = 0.18f,
            hFraction = 0.30f,
            rawPreview = "<table><tr><th>Metric</th><th>Value</th></tr><tr><td>Accuracy</td><td>98.2%</td></tr></table>",
            verified = true,
        ),
        OcrRegion(
            id = 3,
            code = "03",
            label = "Formula",
            role = RegionRole.EQUATION,
            yFraction = 0.54f,
            hFraction = 0.16f,
            rawPreview = "\$\$E = mc^2\$\$",
            verified = false,
        ),
    )

    val docs = listOf(
        ScanDoc(
            id = "preview_1",
            title = "Quarterly Lab Report",
            pages = 2,
            rawMarkdown = "# Quarterly Lab Report\n\n\$\$E = mc^2\$\$",
            regions = regions,
            processingStatus = "READY",
        ),
        ScanDoc(
            id = "preview_2",
            title = "Physics Notes",
            pages = 1,
            processingStatus = "PROCESSING",
            progressPercent = 48,
            progressMessage = "Reading region 3 of 6...",
        ),
    )
}

/**
 * Clean native Android Material 3 shell for FolioScan v2.0.0.
 * Zero bottom navigation bar — Library is home, Scan/Crop/Document/Settings flow naturally.
 */
@Composable
fun FolioScanApp(
    viewModel: FolioScanViewModel,
    hasCameraPermission: Boolean,
    hasNotificationPermission: Boolean,
    onRequestCameraPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onImportImage: () -> Unit,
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

    Box(modifier = modifier.fillMaxSize()) {
        val route = if (!state.prefsLoaded) FolioScanRoute.LIBRARY else state.currentRoute

        when (route) {
            FolioScanRoute.SETUP -> SetupScreen(
                model = state.activeModel,
                hasCameraPermission = hasCameraPermission,
                hasNotificationPermission = hasNotificationPermission,
                onRequestCameraPermission = onRequestCameraPermission,
                onRequestNotificationPermission = onRequestNotificationPermission,
                onDownloadModel = viewModel::startModelDownload,
                onPauseDownload = viewModel::pauseModelDownload,
                onContinue = viewModel::completeSetup,
            )

            FolioScanRoute.LIBRARY -> LibraryScreen(
                docs = state.docs,
                activeModel = state.activeModel,
                hasUpdateAvailable = state.updateState is UpdateCheckState.UpdateAvailable,
                searchQuery = state.searchQuery,
                onSearchChange = viewModel::setSearchQuery,
                onDocClick = viewModel::openDocument,
                onCancelQueuedDoc = viewModel::cancelProcessingDoc,
                onDeleteFailedDoc = viewModel::deleteDocument,
                onScanClick = { viewModel.startNewScan() },
                onImportClick = { viewModel.prepareImport(appendToDocId = null); onImportImage() },
                onSettingsClick = { viewModel.navigateTo(FolioScanRoute.SETTINGS) },
            )

            FolioScanRoute.SCAN -> ScanScreen(
                softGrayscale = state.softGrayscale,
                hasCameraPermission = hasCameraPermission,
                isAddingPage = state.pendingAppendDocId != null,
                onToggleGrayscale = { viewModel.setSoftGrayscale(!state.softGrayscale) },
                onRequestCameraPermission = onRequestCameraPermission,
                onImportImage = onImportImage,
                onBitmapCaptured = { bitmap, lockedQuad ->
                    viewModel.stageImageForCrop(
                        bitmap = bitmap,
                        initialQuad = lockedQuad,
                        sourceLabel = "Scan",
                    )
                },
                onBack = { viewModel.handleBack() },
            )

            FolioScanRoute.CROP -> CropScreen(
                sourceBitmap = viewModel.pendingCropBitmap,
                quad = state.pendingCropQuad,
                isDetecting = state.isDetectingCropQuad,
                softGrayscale = state.softGrayscale,
                selectedTaskMode = state.selectedTaskMode,
                isAddingPage = state.pendingAppendDocId != null,
                cropRevision = state.cropRevision,
                onQuadChange = viewModel::updateCropQuad,
                onSelectTaskMode = viewModel::setSelectedTaskMode,
                onAutoDetect = viewModel::autoDetectCropQuad,
                onResetFull = viewModel::resetCropQuadFull,
                onRotate90 = viewModel::rotatePendingCropBitmap,
                onToggleGrayscale = { viewModel.setSoftGrayscale(!state.softGrayscale) },
                onRetake = viewModel::cancelCrop,
                onConfirmCrop = viewModel::enqueueScanInBackground,
            )

            FolioScanRoute.DOCUMENT -> {
                val doc = state.activeDoc
                DocumentScreen(
                    doc = doc,
                    selectedTab = state.documentTab,
                    selectedRegionId = state.selectedRegionId,
                    onBack = { viewModel.navigateTo(FolioScanRoute.LIBRARY) },
                    onSelectTab = viewModel::setDocumentTab,
                    onSelectRegion = viewModel::selectRegion,
                    onAddPage = {
                        if (doc != null) viewModel.startAddPage(doc.id)
                    },
                    onExportClick = viewModel::openExportSheet,
                    onCopyMarkdown = {
                        clipboard.setText(AnnotatedString(doc?.rawMarkdown.orEmpty()))
                        viewModel.notifyMessage("Markdown copied")
                    },
                    onRenameDoc = viewModel::renameActiveDocument,
                    onDeleteDoc = viewModel::deleteActiveDocument,
                    onSaveRegionText = viewModel::updateRegionText,
                    onVerifyRegion = viewModel::verifyRegion,
                    onRerunRegion = viewModel::reRunRegionInBackground,
                )
            }

            FolioScanRoute.SETTINGS -> SettingsScreen(
                model = state.activeModel,
                ramTierGb = state.ramTierGb,
                ramDetailLabel = state.ramDetailLabel,
                maxCropResPx = state.maxCropResPx,
                cpuThreads = state.cpuThreads,
                recognizeCharts = state.recognizeCharts,
                recognizeSeals = state.recognizeSeals,
                autoMergeMultiPage = state.autoMergeMultiPage,
                softGrayscale = state.softGrayscale,
                darkThemeMode = state.darkThemeMode,
                appVersionName = state.appVersionName,
                updateState = state.updateState,
                canInstallPackages = state.canInstallPackages,
                githubToken = state.githubToken,
                onBack = { viewModel.navigateTo(FolioScanRoute.LIBRARY) },
                onDownloadModel = viewModel::startModelDownload,
                onPauseDownload = viewModel::pauseModelDownload,
                onDeleteModel = viewModel::deleteModel,
                onSetCpuThreads = viewModel::setCpuThreads,
                onSetMaxCropRes = viewModel::setMaxCropRes,
                onToggleCharts = viewModel::setRecognizeCharts,
                onToggleSeals = viewModel::setRecognizeSeals,
                onToggleAutoMerge = viewModel::setAutoMergeMultiPage,
                onToggleSoftGrayscale = viewModel::setSoftGrayscale,
                onSetDarkThemeMode = viewModel::setDarkThemeMode,
                onSaveGithubToken = viewModel::setGithubToken,
                onCheckForUpdate = viewModel::checkForAppUpdate,
                onDownloadUpdate = viewModel::downloadAndInstallAppUpdate,
                onInstallReadyUpdate = viewModel::installReadyAppUpdate,
                onOpenUnknownSources = viewModel::openUnknownSourcesSettings,
                onOpenSetup = { viewModel.navigateTo(FolioScanRoute.SETUP) },
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 18.dp),
        ) { data ->
            Snackbar(
                shape = MaterialTheme.shapes.small,
                containerColor = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                action = data.visuals.actionLabel?.let { label ->
                    {
                        TextButton(onClick = { data.performAction() }) {
                            Text(
                                text = label,
                                color = MaterialTheme.colorScheme.inversePrimary,
                            )
                        }
                    }
                },
            ) {
                Text(data.visuals.message)
            }
        }

        val exportDoc = state.activeDoc
        if (state.showExportSheet && exportDoc != null) {
            ExportBottomSheet(
                doc = exportDoc,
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

@Preview(name = "Library — Light", showBackground = true, widthDp = 390, heightDp = 844)
@Preview(
    name = "Library — Dark",
    showBackground = true,
    widthDp = 390,
    heightDp = 844,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun FolioScanLibraryPreview() {
    FolioScanTheme {
        LibraryScreen(
            docs = FolioSampleData.docs,
            activeModel = FolioSampleData.model,
            hasUpdateAvailable = false,
            searchQuery = "",
            onSearchChange = {},
            onDocClick = {},
            onCancelQueuedDoc = {},
            onDeleteFailedDoc = {},
            onScanClick = {},
            onImportClick = {},
            onSettingsClick = {},
        )
    }
}
