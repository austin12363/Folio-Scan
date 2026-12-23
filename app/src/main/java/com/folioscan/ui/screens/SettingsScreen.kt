package com.folioscan.ui.screens

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.folioscan.data.prefs.DarkThemeMode
import com.folioscan.ui.FolioSampleData
import com.folioscan.ui.ModelInfo
import com.folioscan.ui.components.FolioCard
import com.folioscan.ui.components.SectionHeader
import com.folioscan.ui.components.SoftDivider
import com.folioscan.ui.components.StatusBanner
import com.folioscan.ui.components.StatusPill
import com.folioscan.ui.components.StatusTone
import com.folioscan.ui.theme.FolioScanTheme
import com.folioscan.ui.theme.PillShape
import com.folioscan.update.AppReleaseInfo
import com.folioscan.update.UpdateCheckState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    model: ModelInfo,
    ramTierGb: Int,
    ramDetailLabel: String?,
    maxCropResPx: Int,
    cpuThreads: Int,
    recognizeCharts: Boolean,
    recognizeSeals: Boolean,
    autoMergeMultiPage: Boolean,
    softGrayscale: Boolean,
    darkThemeMode: DarkThemeMode,
    appVersionName: String,
    updateState: UpdateCheckState,
    canInstallPackages: Boolean,
    githubToken: String,
    onBack: () -> Unit,
    onDownloadModel: () -> Unit,
    onPauseDownload: () -> Unit,
    onDeleteModel: () -> Unit,
    onSetCpuThreads: (Int) -> Unit,
    onSetMaxCropRes: (Int) -> Unit,
    onToggleCharts: (Boolean) -> Unit,
    onToggleSeals: (Boolean) -> Unit,
    onToggleAutoMerge: (Boolean) -> Unit,
    onToggleSoftGrayscale: (Boolean) -> Unit,
    onSetDarkThemeMode: (DarkThemeMode) -> Unit,
    onSaveGithubToken: (String) -> Unit,
    onCheckForUpdate: () -> Unit,
    onDownloadUpdate: (AppReleaseInfo) -> Unit,
    onInstallReadyUpdate: () -> Unit,
    onOpenUnknownSources: () -> Unit,
    onOpenSetup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showTokenInput by remember { mutableStateOf(githubToken.isNotBlank()) }
    var tokenDraft by remember(githubToken) { mutableStateOf(githubToken) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "engine_section") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader(
                        title = "Vision Engine",
                        trailing = {
                            if (!ramDetailLabel.isNullOrBlank()) {
                                Text(
                                    text = "$ramTierGb GB RAM · $ramDetailLabel",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                    )
                    FolioCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = model.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "${model.sizeLabel} · ${model.quant}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                StatusPill(
                                    label = when {
                                        model.installed -> "Installed"
                                        model.downloading -> "${model.downloadPercent}%"
                                        model.downloadStatus == "PAUSED" -> "Paused"
                                        model.downloadStatus == "FAILED" -> "Error"
                                        else -> "Not installed"
                                    },
                                    tone = when {
                                        model.installed -> StatusTone.SUCCESS
                                        model.downloading -> StatusTone.INFO
                                        model.downloadStatus == "FAILED" -> StatusTone.ERROR
                                        else -> StatusTone.WARNING
                                    },
                                )
                            }

                            when {
                                model.downloading -> {
                                    val dlMb = "%.1f".format(model.bytesDownloaded / (1024.0 * 1024.0))
                                    val totMb = "%.1f".format(model.totalBytes.coerceAtLeast(1L) / (1024.0 * 1024.0))
                                    LinearProgressIndicator(
                                        progress = { model.downloadPercent / 100f },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(8.dp)
                                            .clip(PillShape),
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = if (model.downloadStatus == "VERIFYING") "Verifying..." else "$dlMb MB / $totMb MB",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = "${model.downloadPercent}%",
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = onPauseDownload,
                                        shape = MaterialTheme.shapes.small,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp),
                                    ) {
                                        Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Pause download")
                                    }
                                }

                                model.installed -> {
                                    OutlinedButton(
                                        onClick = onDeleteModel,
                                        shape = MaterialTheme.shapes.small,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Delete downloaded weights", color = MaterialTheme.colorScheme.error)
                                    }
                                }

                                else -> {
                                    if (!model.errorMessage.isNullOrBlank()) {
                                        StatusBanner(message = model.errorMessage, tone = StatusTone.ERROR)
                                    }
                                    val label = when (model.downloadStatus) {
                                        "PAUSED" -> "Resume (${model.downloadPercent}%)"
                                        "FAILED" -> "Retry (${model.sizeLabel})"
                                        else -> "Download (${model.sizeLabel})"
                                    }
                                    FilledTonalButton(
                                        onClick = onDownloadModel,
                                        shape = MaterialTheme.shapes.small,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp),
                                    ) {
                                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(label)
                                    }
                                }
                            }

                            SoftDivider()

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "CPU threads",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                val threadOptions = listOf(0 to "Auto", 4 to "4", 6 to "6")
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    threadOptions.forEachIndexed { idx, (count, label) ->
                                        SegmentedButton(
                                            shape = SegmentedButtonDefaults.itemShape(idx, threadOptions.size),
                                            selected = cpuThreads == count,
                                            onClick = { onSetCpuThreads(count) },
                                        ) {
                                            Text(label)
                                        }
                                    }
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Max page resolution",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                val resOptions = listOf(1600 to "1600 px", 2048 to "2048 px")
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    resOptions.forEachIndexed { idx, (px, label) ->
                                        SegmentedButton(
                                            shape = SegmentedButtonDefaults.itemShape(idx, resOptions.size),
                                            selected = maxCropResPx == px,
                                            onClick = { onSetMaxCropRes(px) },
                                        ) {
                                            Text(label)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "parsing_section") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader(title = "Parsing defaults")
                    FolioCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                        ) {
                            SettingsSwitchRow(
                                title = "Recognize charts",
                                subtitle = "Convert bar/line charts into structured tables",
                                checked = recognizeCharts,
                                onCheckedChange = onToggleCharts,
                            )
                            SoftDivider()
                            SettingsSwitchRow(
                                title = "Recognize seals & stamps",
                                subtitle = "Extract text inside circular or rectangular seals",
                                checked = recognizeSeals,
                                onCheckedChange = onToggleSeals,
                            )
                            SoftDivider()
                            SettingsSwitchRow(
                                title = "Auto-merge multi-page",
                                subtitle = "Join split tables and paragraphs across pages",
                                checked = autoMergeMultiPage,
                                onCheckedChange = onToggleAutoMerge,
                            )
                            SoftDivider()
                            SettingsSwitchRow(
                                title = "Soft grayscale enhance",
                                subtitle = "Preserve bold and italic stroke weights",
                                checked = softGrayscale,
                                onCheckedChange = onToggleSoftGrayscale,
                            )
                        }
                    }
                }
            }

            item(key = "appearance_section") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader(title = "Appearance")
                    FolioCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            val modes = listOf(
                                DarkThemeMode.SYSTEM to "System",
                                DarkThemeMode.LIGHT to "Light",
                                DarkThemeMode.DARK to "Dark",
                            )
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                modes.forEachIndexed { idx, (mode, label) ->
                                    SegmentedButton(
                                        shape = SegmentedButtonDefaults.itemShape(idx, modes.size),
                                        selected = darkThemeMode == mode,
                                        onClick = { onSetDarkThemeMode(mode) },
                                    ) {
                                        Text(label)
                                    }
                                }
                            }
                            TextButton(onClick = onOpenSetup) {
                                Text("Run setup wizard again")
                            }
                        }
                    }
                }
            }

            item(key = "updates_section") {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(bottom = 24.dp),
                ) {
                    SectionHeader(
                        title = "App updates",
                        trailing = {
                            StatusPill(label = "v$appVersionName", tone = StatusTone.INFO)
                        },
                    )
                    FolioCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "Check GitHub Releases (austin12363/Folio-Scan) for signed APK updates.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            when (updateState) {
                                UpdateCheckState.Idle -> {
                                    OutlinedButton(
                                        onClick = onCheckForUpdate,
                                        shape = MaterialTheme.shapes.small,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp),
                                    ) {
                                        Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Check for updates")
                                    }
                                }
                                UpdateCheckState.Checking -> {
                                    LinearProgressIndicator(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(PillShape),
                                    )
                                    Text(
                                        text = "Checking GitHub...",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                is UpdateCheckState.UpToDate -> {
                                    StatusBanner(
                                        message = "You're up to date (v${updateState.currentVersion}).",
                                        tone = StatusTone.SUCCESS,
                                    )
                                    TextButton(onClick = onCheckForUpdate) {
                                        Text("Check again")
                                    }
                                }
                                is UpdateCheckState.UpdateAvailable -> {
                                    val rel = updateState.release
                                    val sizeMb = if (rel.apkSizeBytes > 0L) {
                                        "%.1f MB".format(rel.apkSizeBytes / (1024.0 * 1024.0))
                                    } else {
                                        "APK"
                                    }
                                    StatusBanner(
                                        message = "${rel.title.ifBlank { "v${rel.versionName}" }} available ($sizeMb).",
                                        tone = StatusTone.INFO,
                                    )
                                    if (rel.releaseNotes.isNotBlank()) {
                                        Text(
                                            text = rel.releaseNotes,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Button(
                                        onClick = { onDownloadUpdate(rel) },
                                        shape = MaterialTheme.shapes.small,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp),
                                    ) {
                                        Text("Download & install v${rel.versionName}")
                                    }
                                }
                                is UpdateCheckState.Downloading -> {
                                    LinearProgressIndicator(
                                        progress = { updateState.progressPct / 100f },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(8.dp)
                                            .clip(PillShape),
                                    )
                                    Text(
                                        text = "Downloading v${updateState.release.versionName} (${updateState.progressPct}%)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                is UpdateCheckState.ReadyToInstall -> {
                                    StatusBanner(
                                        message = "v${updateState.release.versionName} is ready to install.",
                                        tone = StatusTone.SUCCESS,
                                    )
                                    if (!canInstallPackages) {
                                        StatusBanner(
                                            message = "Allow \"Install unknown apps\" to continue.",
                                            tone = StatusTone.WARNING,
                                            actionLabel = "Allow",
                                            onAction = onOpenUnknownSources,
                                        )
                                    }
                                    Button(
                                        onClick = onInstallReadyUpdate,
                                        shape = MaterialTheme.shapes.small,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp),
                                    ) {
                                        Text("Install update")
                                    }
                                }
                                is UpdateCheckState.Error -> {
                                    StatusBanner(
                                        message = updateState.message,
                                        tone = StatusTone.WARNING,
                                        actionLabel = "Retry",
                                        onAction = onCheckForUpdate,
                                    )
                                }
                            }

                            SoftDivider()

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showTokenInput = !showTokenInput }
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Private repo token (optional)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Icon(
                                    imageVector = if (showTokenInput) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            AnimatedVisibility(visible = showTokenInput) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    OutlinedTextField(
                                        value = tokenDraft,
                                        onValueChange = { tokenDraft = it },
                                        singleLine = true,
                                        visualTransformation = PasswordVisualTransformation(),
                                        placeholder = { Text("ghp_...") },
                                        shape = MaterialTheme.shapes.small,
                                        modifier = Modifier.weight(1f),
                                    )
                                    FilledTonalButton(
                                        onClick = { onSaveGithubToken(tokenDraft) },
                                        shape = MaterialTheme.shapes.small,
                                    ) {
                                        Text("Save")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Preview(name = "Settings — Light", showBackground = true, widthDp = 390, heightDp = 844)
@Preview(
    name = "Settings — Dark",
    showBackground = true,
    widthDp = 390,
    heightDp = 844,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun SettingsScreenPreview() {
    FolioScanTheme {
        SettingsScreen(
            model = FolioSampleData.model,
            ramTierGb = 8,
            ramDetailLabel = "3.4 GB free",
            maxCropResPx = 1600,
            cpuThreads = 0,
            recognizeCharts = true,
            recognizeSeals = true,
            autoMergeMultiPage = true,
            softGrayscale = true,
            darkThemeMode = DarkThemeMode.SYSTEM,
            appVersionName = "2.0.0",
            updateState = UpdateCheckState.Idle,
            canInstallPackages = true,
            githubToken = "",
            onBack = {},
            onDownloadModel = {},
            onPauseDownload = {},
            onDeleteModel = {},
            onSetCpuThreads = {},
            onSetMaxCropRes = {},
            onToggleCharts = {},
            onToggleSeals = {},
            onToggleAutoMerge = {},
            onToggleSoftGrayscale = {},
            onSetDarkThemeMode = {},
            onSaveGithubToken = {},
            onCheckForUpdate = {},
            onDownloadUpdate = {},
            onInstallReadyUpdate = {},
            onOpenUnknownSources = {},
            onOpenSetup = {},
        )
    }
}
