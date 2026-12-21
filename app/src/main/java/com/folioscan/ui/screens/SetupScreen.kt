package com.folioscan.ui.screens

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.folioscan.ui.FolioScanSampleData
import com.folioscan.ui.ModelInfo
import com.folioscan.ui.components.HairlineDivider
import com.folioscan.ui.components.LocalProofSeal
import com.folioscan.ui.components.MonoTokenBar
import com.folioscan.ui.components.ProofCautionBanner
import com.folioscan.ui.components.ProofPlateCanvas
import com.folioscan.ui.components.ProofPlateOutlineButton
import com.folioscan.ui.components.ProofPlatePrimaryButton
import com.folioscan.ui.components.ProofProgressTrack
import com.folioscan.ui.components.ProofSealBadge
import com.folioscan.ui.components.ProofVerifiedBanner
import com.folioscan.ui.components.SealBadgeTone
import com.folioscan.ui.theme.FolioScanTheme
import com.folioscan.ui.theme.FolioScanTokens

/**
 * First-run Proof Plate Setup Wizard:
 * 1. Camera access (optional — gallery import always works)
 * 2. One-tap download of PP-OCRv5 Mobile (22.5 MB ONNX, HTTP-200 verified)
 * 3. Optional later upgrades note (PP-StructureV3 reuses the 22.5 MB files)
 */
@Composable
fun SetupScreen(
    starterModel: ModelInfo,
    hasCameraPermission: Boolean,
    onRequestCameraPermission: () -> Unit,
    onDownloadStarterModel: () -> Unit,
    onPauseStarterDownload: () -> Unit,
    onFinishSetup: (goToScan: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars),
    ) {
        // Header with wordmark + rotating LOCAL PROOF seal
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "FolioScan",
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(12.dp))
                LocalProofSeal(onClick = {})
            }
            MonoTokenBar(
                tokens = listOf("100% OFFLINE", "PADDLEOCR", "ON-DEVICE"),
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        HairlineDivider()

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
        ) {
            item(key = "intro") {
                Text(
                    text = "Quick Offline Setup",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Prepare FolioScan once so every scanned page is read locally on this phone with zero cloud upload.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(18.dp))
                HairlineDivider()
            }

            // Step 1: Camera Permission
            item(key = "step_camera") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Camera Access",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        ProofSealBadge(
                            label = if (hasCameraPermission) "GRANTED" else "OPTIONAL",
                            tone = if (hasCameraPermission) SealBadgeTone.PASS else SealBadgeTone.QUEUED,
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (hasCameraPermission) {
                            "Ready to scan pages live with corner registration."
                        } else {
                            "Grant camera permission to photograph pages directly, or import existing photos from your gallery."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!hasCameraPermission) {
                        Spacer(modifier = Modifier.height(12.dp))
                        ProofPlateOutlineButton(
                            text = "Enable Camera",
                            onClick = onRequestCameraPermission,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                HairlineDivider()
            }

            // Step 2: PP-OCRv5 Mobile Download (22.5 MB)
            item(key = "step_model") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = starterModel.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "${starterModel.sizeLabel} · ${starterModel.quant}",
                                style = FolioScanTokens.mono.tokenBar,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        ProofSealBadge(
                            label = when {
                                starterModel.installed -> "INSTALLED"
                                starterModel.downloading -> "${starterModel.downloadPercent}%"
                                starterModel.downloadStatus == "FAILED" -> "ERROR"
                                else -> "REQUIRED"
                            },
                            tone = when {
                                starterModel.installed -> SealBadgeTone.PASS
                                starterModel.downloading -> SealBadgeTone.SEAL
                                starterModel.downloadStatus == "FAILED" -> SealBadgeTone.CAUTION
                                else -> SealBadgeTone.SEAL
                            },
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Downloads the lightweight multilingual OCR engine directly from PaddlePaddle on Hugging Face. After this one-time download, OCR runs 100% offline.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    when {
                        starterModel.installed -> {
                            ProofVerifiedBanner(message = "PP-OCR-V5 READY · ONNX RUNTIME MOBILE")
                        }
                        starterModel.downloading -> {
                            val dlMb = "%.1f".format(starterModel.bytesDownloaded / (1024.0 * 1024.0))
                            val totMb = "%.1f".format(
                                starterModel.totalBytes.coerceAtLeast(1L) / (1024.0 * 1024.0),
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = if (starterModel.downloadStatus == "VERIFYING") {
                                        "VERIFYING SHA-256..."
                                    } else {
                                        "DOWNLOADING · $dlMb / $totMb MB"
                                    },
                                    style = FolioScanTokens.mono.tokenBar,
                                    color = MaterialTheme.colorScheme.onBackground,
                                )
                                Text(
                                    text = "${starterModel.downloadPercent}%",
                                    style = FolioScanTokens.mono.tokenBar,
                                    color = MaterialTheme.colorScheme.onBackground,
                                )
                            }
                            ProofProgressTrack(progress = starterModel.downloadPercent / 100f)
                            Spacer(modifier = Modifier.height(10.dp))
                            ProofPlateOutlineButton(
                                text = "Pause Download",
                                onClick = onPauseStarterDownload,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        else -> {
                            if (!starterModel.errorMessage.isNullOrBlank()) {
                                ProofCautionBanner(
                                    message = starterModel.errorMessage,
                                    modifier = Modifier.padding(bottom = 10.dp),
                                )
                            }
                            val label = when (starterModel.downloadStatus) {
                                "PAUSED" -> "Resume Download (${starterModel.downloadPercent}%)"
                                "FAILED" -> "Retry Download (${starterModel.sizeLabel})"
                                else -> "Download PP-OCRv5 (${starterModel.sizeLabel})"
                            }
                            ProofPlatePrimaryButton(
                                text = label,
                                onClick = onDownloadStarterModel,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                HairlineDivider()
            }

            // Step 3: Optional upgrade info
            item(key = "step_upgrades") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                ) {
                    Text(
                        text = "Optional Upgrades Later",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Install PP-StructureV3 (160 MB) anytime in Models for automatic layout blocks and HTML tables — it reuses the 22.5 MB OCR files you download here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HairlineDivider()
            }
        }

        // Bottom CTAs
        HairlineDivider()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (starterModel.installed) {
                ProofPlatePrimaryButton(
                    text = "Start Scanning",
                    onClick = { onFinishSetup(true) },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                ProofPlateOutlineButton(
                    text = "Skip for Now",
                    onClick = { onFinishSetup(false) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Preview(name = "Setup — Light", showBackground = true, widthDp = 390, heightDp = 844)
@Preview(
    name = "Setup — Dark",
    showBackground = true,
    widthDp = 390,
    heightDp = 844,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun SetupScreenPreview() {
    FolioScanTheme {
        ProofPlateCanvas(modifier = Modifier.fillMaxSize()) {
            SetupScreen(
                starterModel = FolioScanSampleData.models.first().copy(installed = false),
                hasCameraPermission = false,
                onRequestCameraPermission = {},
                onDownloadStarterModel = {},
                onPauseStarterDownload = {},
                onFinishSetup = {},
            )
        }
    }
}
