package com.folioscan.ui.screens

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.folioscan.ui.ExportConfirmation
import com.folioscan.ui.ExportFormat
import com.folioscan.ui.ExportOptions
import com.folioscan.ui.FolioSampleData
import com.folioscan.ui.ScanDoc
import com.folioscan.ui.components.SoftDivider
import com.folioscan.ui.components.StatusBanner
import com.folioscan.ui.components.StatusTone
import com.folioscan.ui.theme.FolioScanTheme
import com.folioscan.ui.theme.FolioScanTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportBottomSheet(
    doc: ScanDoc,
    format: ExportFormat,
    options: ExportOptions,
    isExporting: Boolean,
    confirmation: ExportConfirmation?,
    onDismiss: () -> Unit,
    onSelectFormat: (ExportFormat) -> Unit,
    onToggleOption: (ExportOptions) -> Unit,
    onRunExport: () -> Unit,
    onShare: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = modifier,
    ) {
        ExportBottomSheetContent(
            doc = doc,
            format = format,
            options = options,
            isExporting = isExporting,
            confirmation = confirmation,
            onDismiss = onDismiss,
            onSelectFormat = onSelectFormat,
            onToggleOption = onToggleOption,
            onRunExport = onRunExport,
            onShare = onShare,
        )
    }
}

@Composable
internal fun ExportBottomSheetContent(
    doc: ScanDoc,
    format: ExportFormat,
    options: ExportOptions,
    isExporting: Boolean,
    confirmation: ExportConfirmation?,
    onDismiss: () -> Unit,
    onSelectFormat: (ExportFormat) -> Unit,
    onToggleOption: (ExportOptions) -> Unit,
    onRunExport: () -> Unit,
    onShare: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 20.dp)
            .padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Export document",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "${doc.title} · ${doc.pages} page${if (doc.pages == 1) "" else "s"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = "Close")
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ExportFormat.entries.forEach { item ->
                val selected = item == format
                Surface(
                    color = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    },
                    shape = MaterialTheme.shapes.small,
                    border = if (selected) {
                        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                    } else {
                        BorderStroke(1.dp, FolioScanTokens.colors.divider)
                    },
                    onClick = { onSelectFormat(item) },
                    modifier = Modifier.weight(1f),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                        Text(
                            text = item.shortDesc,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        SoftDivider()

        Column {
            ExportSwitchRow(
                label = "Editable Word equations (OMML)",
                checked = options.embedOmml,
                onCheckedChange = { onToggleOption(options.copy(embedOmml = it)) },
            )
            ExportSwitchRow(
                label = "Preserve merged table spans",
                checked = options.preserveSpans,
                onCheckedChange = { onToggleOption(options.copy(preserveSpans = it)) },
            )
            ExportSwitchRow(
                label = "Embed cropped figures & seals",
                checked = options.embedFigures,
                onCheckedChange = { onToggleOption(options.copy(embedFigures = it)) },
            )
            ExportSwitchRow(
                label = "Strip running headers & footers",
                checked = options.stripHeaders,
                onCheckedChange = { onToggleOption(options.copy(stripHeaders = it)) },
            )
        }

        if (confirmation != null) {
            StatusBanner(
                message = "Saved ${confirmation.filePath} (${confirmation.fileSizeKb} KB)",
                tone = StatusTone.SUCCESS,
            )
            if (onShare != null) {
                OutlinedButton(
                    onClick = onShare,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Share file")
                }
            }
        }

        Button(
            onClick = onRunExport,
            enabled = !isExporting,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
        ) {
            Text(
                when {
                    isExporting -> "Exporting ${format.label}..."
                    else -> "Export ${format.label}"
                },
            )
        }
    }
}

@Composable
private fun ExportSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Preview(name = "Export Sheet — Light", showBackground = true, widthDp = 390)
@Preview(
    name = "Export Sheet — Dark",
    showBackground = true,
    widthDp = 390,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun ExportBottomSheetPreview() {
    FolioScanTheme {
        ExportBottomSheetContent(
            doc = FolioSampleData.docs.first(),
            format = ExportFormat.DOCX,
            options = ExportOptions(),
            isExporting = false,
            confirmation = ExportConfirmation(
                fileSizeKb = 42,
                filePath = "Documents/FolioScan/physics_notes.docx",
            ),
            onDismiss = {},
            onSelectFormat = {},
            onToggleOption = {},
            onRunExport = {},
            onShare = {},
        )
    }
}
