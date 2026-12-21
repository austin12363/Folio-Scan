package com.folioscan.ui.screens

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.folioscan.ui.FolioScanSampleData
import com.folioscan.ui.ModelInfo
import com.folioscan.ui.components.HairlineDivider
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
import com.folioscan.update.AppReleaseInfo
import com.folioscan.update.UpdateCheckState

@Composable
fun ModelsScreen(
    models: List<ModelInfo>,
    activeModelId: String,
    ramTierGb: Int,
    vulkanEnabled: Boolean,
    isolatedProcessEnabled: Boolean,
    maxCropResPx: Int,
    onSetActiveModel: (String) -> Unit,
    onDownloadModel: (String) -> Unit,
    onToggleVulkan: () -> Unit,
    onToggleIsolated: () -> Unit,
    onToggleMaxRes: () -> Unit,
    modifier: Modifier = Modifier,
    memoryCautionMessage: String? = null,
    vulkanLabel: String? = null,
    ramDetailLabel: String? = null,
    nativeLlamaLinked: Boolean = false,
    onCancelDownload: (String) -> Unit = {},
    onDeleteModel: ((String) -> Unit)? = null,
    onOpenSetup: (() -> Unit)? = null,
    appVersionName: String = "1.1.0",
    updateState: UpdateCheckState = UpdateCheckState.Idle,
    canInstallPackages: Boolean = true,
    githubToken: String = "",
    onSaveGithubToken: (String) -> Unit = {},
    onCheckForUpdate: () -> Unit = {},
    onDownloadUpdate: (AppReleaseInfo) -> Unit = {},
    onInstallReadyUpdate: () -> Unit = {},
    onOpenUnknownSources: () -> Unit = {},
) {
    val showRamCaution = memoryCautionMessage != null || (ramTierGb <= 6 && activeModelId == "paddle_ocr_vl")
    val cautionText = memoryCautionMessage
        ?: "PaddleOCR-VL-1.6 needs ~1.3 GB peak RAM. On lower-RAM phones use PP-StructureV3 (160 MB) or PP-OCRv5 Mobile (22.5 MB)."
    val resolvedVulkan = vulkanLabel ?: if (vulkanEnabled) "VULKAN 1.3" else "CPU ONLY"
    val resolvedRamToken = if (ramDetailLabel.isNullOrBlank()) "$ramTierGb GB RAM" else "$ramTierGb GB · $ramDetailLabel"

    Column(modifier = modifier.fillMaxSize()) {
        // Screen header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "PaddleOCR Models",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                ProofSealBadge(label = "OFFLINE", tone = SealBadgeTone.SEAL)
            }
            MonoTokenBar(
                tokens = listOf(
                    resolvedRamToken,
                    resolvedVulkan,
                    "${maxCropResPx}PX CAP",
                ),
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        HairlineDivider()

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 28.dp),
        ) {
            if (showRamCaution) {
                item(key = "ram_caution") {
                    ProofCautionBanner(
                        message = cautionText,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }

            if (onOpenSetup != null) {
                item(key = "setup_wizard_link") {
                    Column(modifier = Modifier.padding(top = 12.dp)) {
                        ProofPlateOutlineButton(
                            text = "Open First-Run Setup Wizard",
                            onClick = onOpenSetup,
                            borderColor = FolioScanTokens.colors.hairline,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                }
            }

            items(items = models, key = { it.id }) { model ->
                val isActive = model.id == activeModelId
                ModelRow(
                    model = model,
                    isActive = isActive,
                    ramTierGb = ramTierGb,
                    nativeLlamaLinked = nativeLlamaLinked,
                    onSetActive = { onSetActiveModel(model.id) },
                    onDownload = { onDownloadModel(model.id) },
                    onCancelDownload = { onCancelDownload(model.id) },
                    onDelete = onDeleteModel?.let { fn -> { fn(model.id) } },
                )
                HairlineDivider()
            }

            item(key = "engine_controls") {
                Column(modifier = Modifier.padding(top = 14.dp)) {
                    RuntimeToggleRow(
                        title = "Vulkan GPU Offload",
                        subtitle = "ACCELERATES VISION ENCODER",
                        checked = vulkanEnabled,
                        onCheckedChange = { onToggleVulkan() },
                    )
                    HairlineDivider()
                    RuntimeToggleRow(
                        title = "Isolated :ocr Process",
                        subtitle = "PROTECTS UI FROM LOW-RAM KILLS",
                        checked = isolatedProcessEnabled,
                        onCheckedChange = { onToggleIsolated() },
                    )
                    HairlineDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Max Crop Resolution",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            Text(
                                text = "SUBSCRIPT CLARITY VS. MEMORY",
                                style = FolioScanTokens.mono.tokenBar,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        ProofPlateOutlineButton(
                            text = "${maxCropResPx}px",
                            onClick = onToggleMaxRes,
                            borderColor = FolioScanTokens.colors.hairline,
                        )
                    }
                    HairlineDivider()
                }
            }

            item(key = "app_updates") {
                AppUpdatesSection(
                    appVersionName = appVersionName,
                    updateState = updateState,
                    canInstallPackages = canInstallPackages,
                    savedToken = githubToken,
                    onSaveToken = onSaveGithubToken,
                    onCheckForUpdate = onCheckForUpdate,
                    onDownloadUpdate = onDownloadUpdate,
                    onInstallReadyUpdate = onInstallReadyUpdate,
                    onOpenUnknownSources = onOpenUnknownSources,
                    modifier = Modifier.padding(top = 24.dp),
                )
            }
        }
    }
}

@Composable
private fun ModelRow(
    model: ModelInfo,
    isActive: Boolean,
    ramTierGb: Int,
    nativeLlamaLinked: Boolean,
    onSetActive: () -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit = {},
    onDelete: (() -> Unit)? = null,
) {
    val needsNativeBuild = model.requiresNativeLlamaCpp && !nativeLlamaLinked

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = model.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${model.params} · ${model.sizeLabel} · ${model.quant}",
                    style = FolioScanTokens.mono.tokenBar,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (isActive) {
                Spacer(modifier = Modifier.width(8.dp))
                ProofSealBadge(label = "ACTIVE", tone = SealBadgeTone.SEAL)
            } else if (needsNativeBuild) {
                Spacer(modifier = Modifier.width(8.dp))
                ProofSealBadge(label = "LLAMA.CPP", tone = SealBadgeTone.CAUTION)
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = model.note,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (needsNativeBuild) {
            Spacer(modifier = Modifier.height(8.dp))
            ProofCautionBanner(
                message = "Optional VLM: requires a native llama.cpp APK build. Use PP-OCRv5 Mobile or PP-StructureV3 for instant ONNX OCR.",
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        when {
            model.downloading -> {
                val dlMb = "%.1f".format(model.bytesDownloaded / (1024.0 * 1024.0))
                val totMb = "%.1f".format(model.totalBytes.coerceAtLeast(1L) / (1024.0 * 1024.0))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (model.downloadStatus == "VERIFYING") {
                            "VERIFYING SHA-256..."
                        } else {
                            "DOWNLOADING · $dlMb / $totMb MB"
                        },
                        style = FolioScanTokens.mono.tokenBar,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "${model.downloadPercent}%",
                        style = FolioScanTokens.mono.tokenBar,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
                ProofProgressTrack(progress = model.downloadPercent / 100f)
                Spacer(modifier = Modifier.height(8.dp))
                ProofPlateOutlineButton(
                    text = "Pause Download",
                    onClick = onCancelDownload,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            model.installed -> {
                val speed = if (ramTierGb >= 12) model.speed12Gb else model.speed8Gb
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (model.checksumVerified) {
                            "SHA-256 VERIFIED · $speed"
                        } else {
                            "INSTALLED LOCALLY · $speed"
                        },
                        style = FolioScanTokens.mono.tokenBar,
                        color = FolioScanTokens.colors.verifiedInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!isActive) {
                            ProofPlatePrimaryButton(
                                text = "Set Active",
                                onClick = onSetActive,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (onDelete != null) {
                            ProofPlateOutlineButton(
                                text = "Delete",
                                onClick = onDelete,
                                borderColor = FolioScanTokens.colors.hairline,
                                contentColor = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(if (isActive) 1f else 0.7f),
                            )
                        }
                    }
                }
            }
            else -> {
                if (!model.errorMessage.isNullOrBlank()) {
                    ProofCautionBanner(
                        message = model.errorMessage,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                val actionLabel = when (model.downloadStatus) {
                    "PAUSED" -> "Resume (${model.downloadPercent}%)"
                    "FAILED" -> "Retry (${model.sizeLabel})"
                    else -> "Download (${model.sizeLabel})"
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ProofPlateOutlineButton(
                        text = actionLabel,
                        onClick = onDownload,
                        modifier = Modifier.weight(1f),
                    )
                    if (!isActive && !needsNativeBuild) {
                        ProofPlatePrimaryButton(
                            text = "Select",
                            onClick = onSetActive,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppUpdatesSection(
    appVersionName: String,
    updateState: UpdateCheckState,
    canInstallPackages: Boolean,
    savedToken: String,
    onSaveToken: (String) -> Unit,
    onCheckForUpdate: () -> Unit,
    onDownloadUpdate: (AppReleaseInfo) -> Unit,
    onInstallReadyUpdate: () -> Unit,
    onOpenUnknownSources: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var tokenDraft by remember(savedToken) { mutableStateOf(savedToken) }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "App Updates",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(8.dp))
            ProofSealBadge(label = "v$appVersionName", tone = SealBadgeTone.QUEUED)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Signed APKs from GitHub Releases (austin12363/Folio-Scan). Scans never leave this device.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(12.dp))

        when (updateState) {
            UpdateCheckState.Idle -> {
                ProofPlateOutlineButton(
                    text = "Check for Updates",
                    onClick = onCheckForUpdate,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            UpdateCheckState.Checking -> {
                ProofPlateOutlineButton(
                    text = "Checking GitHub...",
                    onClick = {},
                    borderColor = FolioScanTokens.colors.hairline,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            is UpdateCheckState.UpToDate -> {
                ProofVerifiedBanner(message = "UP TO DATE · v${updateState.currentVersion}")
                Spacer(modifier = Modifier.height(10.dp))
                ProofPlateOutlineButton(
                    text = "Check Again",
                    onClick = onCheckForUpdate,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            is UpdateCheckState.UpdateAvailable -> {
                val release = updateState.release
                val sizeMb = if (release.apkSizeBytes > 0L) {
                    "%.1f MB".format(release.apkSizeBytes / (1024.0 * 1024.0))
                } else {
                    "APK"
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(FolioScanTokens.colors.sealContainer.copy(alpha = 0.4f))
                        .border(1.dp, FolioScanTokens.colors.sealBorder)
                        .padding(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = release.title.ifBlank { "v${release.versionName}" },
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        ProofSealBadge(label = sizeMb, tone = SealBadgeTone.SEAL)
                    }
                    if (release.releaseNotes.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = release.releaseNotes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    ProofPlatePrimaryButton(
                        text = "Download & Install v${release.versionName}",
                        onClick = { onDownloadUpdate(release) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            is UpdateCheckState.Downloading -> {
                val dlMb = "%.1f".format(updateState.downloadedBytes / (1024.0 * 1024.0))
                val totMb = if (updateState.totalBytes > 0L) {
                    "%.1f MB".format(updateState.totalBytes / (1024.0 * 1024.0))
                } else {
                    "APK"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "DOWNLOADING v${updateState.release.versionName} · $dlMb / $totMb",
                        style = FolioScanTokens.mono.tokenBar,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "${updateState.progressPct}%",
                        style = FolioScanTokens.mono.tokenBar,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
                ProofProgressTrack(progress = updateState.progressPct / 100f)
            }
            is UpdateCheckState.ReadyToInstall -> {
                ProofVerifiedBanner(message = "v${updateState.release.versionName} READY TO INSTALL")
                Spacer(modifier = Modifier.height(10.dp))
                if (!canInstallPackages) {
                    ProofCautionBanner(
                        message = "Grant 'Install unknown apps' permission in Android settings to install this APK.",
                        actionLabel = "Settings",
                        onAction = onOpenUnknownSources,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                ProofPlatePrimaryButton(
                    text = "Install APK",
                    onClick = onInstallReadyUpdate,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            is UpdateCheckState.Error -> {
                ProofCautionBanner(message = updateState.message)
                Spacer(modifier = Modifier.height(10.dp))
                ProofPlateOutlineButton(
                    text = "Retry Update Check",
                    onClick = onCheckForUpdate,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        HairlineDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (tokenDraft.isEmpty()) {
                        Text(
                            text = "Optional GitHub token (private repo)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = tokenDraft,
                        onValueChange = { tokenDraft = it },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        textStyle = FolioScanTokens.mono.tokenBar.copy(
                            color = MaterialTheme.colorScheme.onBackground,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.onBackground),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                HairlineDivider(color = MaterialTheme.colorScheme.onBackground)
            }
            ProofPlateOutlineButton(
                text = "Save",
                onClick = { onSaveToken(tokenDraft) },
                borderColor = FolioScanTokens.colors.hairline,
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Stored locally via DataStore. Leave blank for public releases.",
            style = FolioScanTokens.mono.tokenBar,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RuntimeToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = subtitle,
                style = FolioScanTokens.mono.tokenBar,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.background,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                checkedBorderColor = MaterialTheme.colorScheme.primary,
                uncheckedThumbColor = MaterialTheme.colorScheme.primary,
                uncheckedTrackColor = Color.Transparent,
                uncheckedBorderColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }
}

@Preview(name = "Models + Update — Light", showBackground = true, widthDp = 390, heightDp = 820)
@Preview(
    name = "Models + Update — Dark",
    showBackground = true,
    widthDp = 390,
    heightDp = 820,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun ModelsScreenPreview() {
    FolioScanTheme {
        ProofPlateCanvas(modifier = Modifier.fillMaxSize()) {
            ModelsScreen(
                models = FolioScanSampleData.models,
                activeModelId = "pp_ocr_v5",
                ramTierGb = 8,
                vulkanEnabled = true,
                isolatedProcessEnabled = true,
                maxCropResPx = 1600,
                appVersionName = "1.1.0",
                updateState = UpdateCheckState.UpdateAvailable(
                    release = AppReleaseInfo(
                        tagName = "v1.2.0",
                        versionName = "1.2.0",
                        title = "FolioScan v1.2.0",
                        releaseNotes = "Faster DBNet box extraction and improved table cell mapping.",
                        publishedAt = "2026-12-21T00:00:00Z",
                        htmlUrl = "",
                        apkAssetName = "FolioScan-1.2.0-release.apk",
                        apkDownloadUrl = "",
                        apkSizeBytes = 54_000_000L,
                    ),
                ),
                onSetActiveModel = {},
                onDownloadModel = {},
                onToggleVulkan = {},
                onToggleIsolated = {},
                onToggleMaxRes = {},
            )
        }
    }
}
