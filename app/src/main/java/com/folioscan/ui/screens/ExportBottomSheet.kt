package com.folioscan.ui.screens

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.folioscan.ui.ExportConfirmation
import com.folioscan.ui.ExportFormat
import com.folioscan.ui.ExportOptions
import com.folioscan.ui.FolioScanSampleData
import com.folioscan.ui.ScanDoc
import com.folioscan.ui.components.HairlineDivider
import com.folioscan.ui.components.ProofCloseIcon
import com.folioscan.ui.components.ProofPlateCanvas
import com.folioscan.ui.components.ProofPlateIconButton
import com.folioscan.ui.components.ProofPlateOutlineButton
import com.folioscan.ui.components.ProofPlatePrimaryButton
import com.folioscan.ui.theme.FolioScanTheme
import com.folioscan.ui.theme.FolioScanTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportBottomSheet(
    doc: ScanDoc,
    activeModelToken: String,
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
        shape = MaterialTheme.shapes.large,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        contentColor = MaterialTheme.colorScheme.onBackground,
        tonalElevation = 0.dp,
        dragHandle = null,
        modifier = modifier,
    ) {
        ExportBottomSheetContent(
            doc = doc,
            activeModelToken = activeModelToken,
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
    activeModelToken: String,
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
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .windowInsetsPadding(WindowInsets.navigationBars),
    ) {
        HairlineDivider(color = MaterialTheme.colorScheme.onBackground)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Export Offline Softcopy",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${doc.plate} · ${doc.pages} PAGES · $activeModelToken",
                        style = FolioScanTokens.mono.tokenBar,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ProofPlateIconButton(
                    contentDescription = "Close export sheet",
                    onClick = onDismiss,
                ) {
                    ProofCloseIcon(
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            HairlineDivider()

            // Format selector cards (.DOCX / .MD)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ExportFormat.entries.forEach { item ->
                    val selected = item == format
                    val bg = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
                    val border = if (selected) MaterialTheme.colorScheme.primary else FolioScanTokens.colors.hairline
                    val titleInk = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground
                    val subInk = if (selected) {
                        MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp)
                            .background(bg)
                            .border(1.dp, border)
                            .clickable { onSelectFormat(item) }
                            .semantics { role = Role.Button }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = titleInk,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = item.description,
                            style = MaterialTheme.typography.labelSmall,
                            color = subInk,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            HairlineDivider()

            // Export fidelity switches
            ExportOptionRow(
                label = "Editable Word Equations (OMML)",
                checked = options.embedOmml,
                onCheckedChange = { onToggleOption(options.copy(embedOmml = it)) },
            )
            HairlineDivider()
            ExportOptionRow(
                label = "Preserve Merged Table Spans",
                checked = options.preserveSpans,
                onCheckedChange = { onToggleOption(options.copy(preserveSpans = it)) },
            )
            HairlineDivider()
            ExportOptionRow(
                label = "Embed Cropped Figures",
                checked = options.embedFigures,
                onCheckedChange = { onToggleOption(options.copy(embedFigures = it)) },
            )
            HairlineDivider()
            ExportOptionRow(
                label = "Strip Running Headers & Footers",
                checked = options.stripHeaders,
                onCheckedChange = { onToggleOption(options.copy(stripHeaders = it)) },
            )
            HairlineDivider()

            if (confirmation != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(FolioScanTokens.colors.verifiedContainer)
                        .border(1.dp, FolioScanTokens.colors.verifiedInk)
                        .padding(10.dp),
                ) {
                    Text(
                        text = "SAVED LOCALLY (${confirmation.fileSizeKb} KB · 0 B UPLOADED)",
                        style = MaterialTheme.typography.labelMedium,
                        color = FolioScanTokens.colors.verifiedInk,
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = confirmation.filePath,
                        style = FolioScanTokens.mono.tokenBar,
                        color = FolioScanTokens.colors.verifiedInk,
                    )
                    if (onShare != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        ProofPlateOutlineButton(
                            text = "Share File",
                            onClick = onShare,
                            borderColor = FolioScanTokens.colors.verifiedInk,
                            contentColor = FolioScanTokens.colors.verifiedInk,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            ProofPlatePrimaryButton(
                text = when {
                    isExporting && format == ExportFormat.DOCX -> "Building OOXML..."
                    isExporting -> "Writing Markdown..."
                    else -> "Generate Offline File"
                },
                enabled = !isExporting,
                onClick = onRunExport,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ExportOptionRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
        )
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
        ProofPlateCanvas(modifier = Modifier.fillMaxWidth()) {
            ExportBottomSheetContent(
                doc = FolioScanSampleData.docs.first(),
                activeModelToken = "PADDLE-VL-1.6",
                format = ExportFormat.DOCX,
                options = ExportOptions(),
                isExporting = false,
                confirmation = ExportConfirmation(
                    fileSizeKb = 184,
                    filePath = "/Documents/FolioScan/thermodynamics_lab_report.docx",
                ),
                onDismiss = {},
                onSelectFormat = {},
                onToggleOption = {},
                onRunExport = {},
            )
        }
    }
}
