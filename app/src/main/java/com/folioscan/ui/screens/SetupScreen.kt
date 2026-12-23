package com.folioscan.ui.screens

import android.content.res.Configuration
import android.os.Build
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.folioscan.ui.FolioSampleData
import com.folioscan.ui.ModelInfo
import com.folioscan.ui.components.FolioCard
import com.folioscan.ui.components.SoftDivider
import com.folioscan.ui.components.StatusBanner
import com.folioscan.ui.components.StatusPill
import com.folioscan.ui.components.StatusTone
import com.folioscan.ui.theme.FolioScanTheme
import com.folioscan.ui.theme.FolioScanTokens
import com.folioscan.ui.theme.PillShape

@Composable
fun SetupScreen(
    model: ModelInfo,
    hasCameraPermission: Boolean,
    hasNotificationPermission: Boolean,
    onRequestCameraPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onDownloadModel: () -> Unit,
    onPauseDownload: () -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val needsNotificationPrompt = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.background,
                tonalElevation = 0.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (model.installed) {
                        Button(
                            onClick = onContinue,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                        ) {
                            Text("Continue to FolioScan")
                        }
                    } else {
                        Button(
                            onClick = onContinue,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                        ) {
                            Text("Continue without model")
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .windowInsetsPadding(WindowInsets.statusBars),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(11.dp),
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Welcome to FolioScan",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Set up permissions and download the offline vision engine once. Every scan stays on your device.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Card 1: Permissions (Camera + Notifications on Android 13+)
            item(key = "permissions_card") {
                FolioCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(
                            text = "Permissions",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )

                        PermissionRow(
                            icon = Icons.Rounded.CameraAlt,
                            title = "Camera",
                            description = "Capture pages live with automatic edge lock.",
                            granted = hasCameraPermission,
                            buttonLabel = "Allow",
                            onClick = onRequestCameraPermission,
                        )

                        if (needsNotificationPrompt) {
                            SoftDivider()
                            PermissionRow(
                                icon = Icons.Rounded.Notifications,
                                title = "Notifications",
                                description = "Show progress while scans finish in the background.",
                                granted = hasNotificationPermission,
                                buttonLabel = "Allow",
                                onClick = onRequestNotificationPermission,
                            )
                        }
                    }
                }
            }

            // Card 2: PaddleOCR-VL-1.8 Download (987 MB)
            item(key = "model_card") {
                FolioCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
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
                            Spacer(modifier = Modifier.width(8.dp))
                            StatusPill(
                                label = when {
                                    model.installed -> "Ready"
                                    model.downloading -> "${model.downloadPercent}%"
                                    model.downloadStatus == "PAUSED" -> "Paused"
                                    model.downloadStatus == "FAILED" -> "Retry"
                                    else -> "Required"
                                },
                                tone = when {
                                    model.installed -> StatusTone.SUCCESS
                                    model.downloading -> StatusTone.INFO
                                    model.downloadStatus == "FAILED" -> StatusTone.ERROR
                                    else -> StatusTone.INFO
                                },
                            )
                        }

                        Text(
                            text = "Includes PP-DocLayoutV4 layout detection plus PaddleOCR-VL-1.8 for text, merged tables, formulas, charts, and seals — 100% offline.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        when {
                            model.installed -> {
                                StatusBanner(
                                    message = "Engine downloaded and ready for offline scanning.",
                                    tone = StatusTone.SUCCESS,
                                )
                            }

                            model.downloading -> {
                                val dlMb = "%.1f".format(model.bytesDownloaded / (1024.0 * 1024.0))
                                val totMb = "%.1f".format(model.totalBytes.coerceAtLeast(1L) / (1024.0 * 1024.0))
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = if (model.downloadStatus == "VERIFYING") {
                                                "Verifying files..."
                                            } else {
                                                "$dlMb MB of $totMb MB"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = "${model.downloadPercent}%",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = onPauseDownload,
                                        shape = MaterialTheme.shapes.small,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Pause,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Pause download")
                                    }
                                }
                            }

                            else -> {
                                if (!model.errorMessage.isNullOrBlank()) {
                                    StatusBanner(
                                        message = model.errorMessage,
                                        tone = StatusTone.ERROR,
                                    )
                                }
                                val ctaLabel = when (model.downloadStatus) {
                                    "PAUSED" -> "Resume download (${model.downloadPercent}%)"
                                    "FAILED" -> "Retry download (${model.sizeLabel})"
                                    else -> "Download (${model.sizeLabel})"
                                }
                                FilledTonalButton(
                                    onClick = onDownloadModel,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(ctaLabel)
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
private fun PermissionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String,
    granted: Boolean,
    buttonLabel: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            color = if (granted) {
                FolioScanTokens.colors.successContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                imageVector = if (granted) Icons.Rounded.CheckCircle else icon,
                contentDescription = null,
                tint = if (granted) {
                    FolioScanTokens.colors.success
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(9.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (granted) {
            StatusPill(label = "Allowed", tone = StatusTone.SUCCESS)
        } else {
            TextButton(onClick = onClick) {
                Text(buttonLabel)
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
        SetupScreen(
            model = FolioSampleData.model.copy(installed = false),
            hasCameraPermission = false,
            hasNotificationPermission = false,
            onRequestCameraPermission = {},
            onRequestNotificationPermission = {},
            onDownloadModel = {},
            onPauseDownload = {},
            onContinue = {},
        )
    }
}
