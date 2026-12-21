package com.folioscan.ui.screens

import android.content.res.Configuration
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.folioscan.export.HtmlTableParser
import com.folioscan.export.VMergeState
import com.folioscan.ui.CompareTab
import com.folioscan.ui.ExportFormat
import com.folioscan.ui.FolioScanSampleData
import com.folioscan.ui.OcrRegion
import com.folioscan.ui.RegionRole
import com.folioscan.ui.ScanDoc
import com.folioscan.ui.components.CrosshairPlateFrame
import com.folioscan.ui.components.HairlineDivider
import com.folioscan.ui.components.ProofBackIcon
import com.folioscan.ui.components.ProofCautionBanner
import com.folioscan.ui.components.ProofCopyIcon
import com.folioscan.ui.components.ProofHairlineTab
import com.folioscan.ui.components.ProofPlateCanvas
import com.folioscan.ui.components.ProofPlateIconButton
import com.folioscan.ui.components.ProofPlateOutlineButton
import com.folioscan.ui.components.ProofPlatePrimaryButton
import com.folioscan.ui.components.ProofSealBadge
import com.folioscan.ui.components.ProofVerifiedBanner
import com.folioscan.ui.components.SealBadgeTone
import com.folioscan.ui.theme.FolioScanTheme
import com.folioscan.ui.theme.FolioScanTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun CompareScreen(
    doc: ScanDoc?,
    regions: List<OcrRegion>,
    rawMarkdown: String,
    selectedTab: CompareTab,
    selectedRegionId: Int,
    eqVerified: Boolean,
    showRawLatex: Boolean,
    onBack: () -> Unit,
    onSelectTab: (CompareTab) -> Unit,
    onSelectRegion: (Int) -> Unit,
    onVerifyEqFlag: () -> Unit,
    onToggleRawLatex: () -> Unit,
    onCopyMarkdown: () -> Unit,
    onExportClick: (ExportFormat) -> Unit,
    modifier: Modifier = Modifier,
    onUpdateRegionText: ((regionIndex: Int, newText: String) -> Unit)? = null,
    onRenameDoc: ((String) -> Unit)? = null,
    onDeleteDoc: (() -> Unit)? = null,
    onStartScan: (() -> Unit)? = null,
) {
    if (doc == null) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProofPlateIconButton(
                    contentDescription = "Back to library",
                    onClick = onBack,
                ) {
                    ProofBackIcon(
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text = "Compare",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
            Spacer(modifier = Modifier.height(24.dp))
            CrosshairPlateFrame(
                backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
                contentPadding = 18.dp,
                showAllCorners = true,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "No scan selected",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Capture or import a page first to inspect extracted text, edit regions inline, and export .DOCX or .MD.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (onStartScan != null) {
                        ProofPlatePrimaryButton(
                            text = "Scan Paper",
                            onClick = onStartScan,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
        return
    }

    var editingRegionIndex by remember(doc.id) { mutableStateOf<Int?>(null) }
    var editDraft by remember(doc.id) { mutableStateOf("") }
    var showRenameDialog by remember(doc.id) { mutableStateOf(false) }
    var renameDraft by remember(doc.id, doc.title) { mutableStateOf(doc.title) }
    var showDeleteConfirm by remember(doc.id) { mutableStateOf(false) }

    if (showRenameDialog && onRenameDoc != null) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            shape = MaterialTheme.shapes.small,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            title = {
                Text(
                    text = "Rename Scan",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            },
            text = {
                Column {
                    BasicTextField(
                        value = renameDraft,
                        onValueChange = { renameDraft = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onBackground,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.onBackground),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                    )
                    HairlineDivider(color = MaterialTheme.colorScheme.onBackground)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameDoc(renameDraft)
                        showRenameDialog = false
                    },
                ) {
                    Text(
                        text = "SAVE",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text(
                        text = "CANCEL",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
        )
    }

    if (showDeleteConfirm && onDeleteDoc != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            shape = MaterialTheme.shapes.small,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            title = {
                Text(
                    text = "Delete ${doc.plate}?",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            },
            text = {
                Text(
                    text = "Removes \"${doc.title}\" and its saved local images from this phone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteDoc()
                    },
                ) {
                    Text(
                        text = "DELETE",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(
                        text = "CANCEL",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
        )
    }

    val mdFilename = remember(doc.title, doc.id) {
        val slug = doc.title.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
        "${slug.ifEmpty { doc.id }}.md"
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        // Header + Hairline Tabs
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 18.dp, top = 6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ProofPlateIconButton(
                        contentDescription = "Back to library",
                        onClick = onBack,
                    ) {
                        ProofBackIcon(
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Text(
                        text = doc.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .then(
                                if (onRenameDoc != null) {
                                    Modifier.clickable {
                                        renameDraft = doc.title
                                        showRenameDialog = true
                                    }
                                } else {
                                    Modifier
                                },
                            ),
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                ProofSealBadge(
                    label = if (eqVerified) "PASS" else doc.plate,
                    tone = if (eqVerified) SealBadgeTone.PASS else SealBadgeTone.SEAL,
                )
            }

            if (onRenameDoc != null || onDeleteDoc != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (onRenameDoc != null) {
                        Text(
                            text = "RENAME",
                            style = FolioScanTokens.mono.tokenBar,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .heightIn(min = 36.dp)
                                .clickable {
                                    renameDraft = doc.title
                                    showRenameDialog = true
                                }
                                .padding(vertical = 8.dp),
                        )
                    }
                    if (onDeleteDoc != null) {
                        Text(
                            text = "DELETE",
                            style = FolioScanTokens.mono.tokenBar,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier
                                .heightIn(min = 36.dp)
                                .clickable { showDeleteConfirm = true }
                                .padding(vertical = 8.dp),
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = doc.modelToken,
                        style = FolioScanTokens.mono.tokenBar,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .selectableGroup()
                    .padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CompareTab.entries.forEach { tab ->
                    ProofHairlineTab(
                        label = tab.label,
                        selected = selectedTab == tab,
                        onClick = { onSelectTab(tab) },
                    )
                }
            }
        }
        HairlineDivider()

        // Active Compare tab body
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 18.dp),
        ) {
            when (selectedTab) {
                CompareTab.SPLIT -> {
                    if (regions.isEmpty()) {
                        item(key = "no_regions") {
                            Text(
                                text = "No text regions were detected on this page.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 24.dp),
                            )
                        }
                    } else {
                        item(key = "split_hint") {
                            Text(
                                text = "TAP A REGION TO FOCUS OR EDIT INLINE",
                                style = FolioScanTokens.mono.tokenBar,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                        }
                        item(key = "split_preview") {
                            val isInspection = LocalInspectionMode.current
                            val pageBitmap by produceState(
                                initialValue = null as android.graphics.Bitmap?,
                                key1 = doc.processedImagePath,
                                key2 = isInspection,
                            ) {
                                val path = doc.processedImagePath
                                if (!isInspection && !path.isNullOrBlank()) {
                                    value = withContext(Dispatchers.IO) {
                                        val file = File(path)
                                        if (file.isFile) {
                                            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                                            BitmapFactory.decodeFile(file.absolutePath, opts)
                                        } else {
                                            null
                                        }
                                    }
                                } else {
                                    value = null
                                }
                            }

                            CrosshairPlateFrame(
                                backgroundColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                contentPadding = 8.dp,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(210.dp),
                                ) {
                                    if (pageBitmap != null) {
                                        Image(
                                            bitmap = pageBitmap!!.asImageBitmap(),
                                            contentDescription = doc.title,
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    SplitPreviewCanvas(
                                        regions = regions,
                                        selectedRegionId = selectedRegionId,
                                        drawPlaceholderPage = pageBitmap == null,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            HairlineDivider()
                        }

                        items(items = regions, key = { it.id }) { region ->
                            val isSelected = region.id == selectedRegionId
                            val isEditing = editingRegionIndex == region.regionIndex
                            val isFlagged = !eqVerified && !region.verified

                            if (isEditing && onUpdateRegionText != null) {
                                InlineRegionEditor(
                                    region = region,
                                    draft = editDraft,
                                    onDraftChange = { editDraft = it },
                                    onSave = {
                                        onUpdateRegionText(region.regionIndex, editDraft)
                                        editingRegionIndex = null
                                    },
                                    onCancel = { editingRegionIndex = null },
                                )
                            } else {
                                SplitRegionRow(
                                    region = region,
                                    selected = isSelected,
                                    flagged = isFlagged,
                                    onClick = { onSelectRegion(region.id) },
                                    onEditClick = if (isSelected && onUpdateRegionText != null) {
                                        {
                                            editDraft = region.rawPreview
                                            editingRegionIndex = region.regionIndex
                                        }
                                    } else {
                                        null
                                    },
                                )
                            }
                            HairlineDivider()
                        }

                        item(key = "split_verify") {
                            Spacer(modifier = Modifier.height(12.dp))
                            val flaggedRegion = regions.firstOrNull { !it.verified }
                            if (!eqVerified && flaggedRegion != null) {
                                ProofCautionBanner(
                                    message = "${flaggedRegion.label} verification pending",
                                    actionLabel = "Verify",
                                    onAction = onVerifyEqFlag,
                                )
                            } else {
                                ProofVerifiedBanner(
                                    message = "ALL ${regions.size} REGIONS VERIFIED · 1:1 PARITY",
                                )
                            }
                        }
                    }
                }

                CompareTab.RENDERED -> {
                    item(key = "rendered_content") {
                        DynamicRenderedSoftcopyPane(
                            regions = regions,
                            rawMarkdown = rawMarkdown,
                            showRawLatex = showRawLatex,
                            onToggleRawLatex = onToggleRawLatex,
                        )
                    }
                }

                CompareTab.RAW_MD -> {
                    item(key = "raw_md_content") {
                        RawMarkdownPane(
                            filename = mdFilename,
                            rawMarkdown = rawMarkdown,
                            onCopy = onCopyMarkdown,
                        )
                    }
                }
            }
        }

        // Bottom Export action bar
        HairlineDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ProofPlateOutlineButton(
                text = "Export .MD",
                onClick = { onExportClick(ExportFormat.MD) },
                modifier = Modifier.weight(1f),
            )
            ProofPlatePrimaryButton(
                text = "Export .DOCX",
                onClick = { onExportClick(ExportFormat.DOCX) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun InlineRegionEditor(
    region: OcrRegion,
    draft: String,
    onDraftChange: (String) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(FolioScanTokens.colors.sealContainer.copy(alpha = 0.28f))
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "EDITING ${region.code} · ${region.label.uppercase()}",
            style = FolioScanTokens.mono.tokenBar,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 84.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .border(1.dp, MaterialTheme.colorScheme.onBackground)
                .padding(10.dp),
        ) {
            BasicTextField(
                value = draft,
                onValueChange = onDraftChange,
                textStyle = FolioScanTokens.mono.codeBlock.copy(
                    color = MaterialTheme.colorScheme.onBackground,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.onBackground),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ProofPlateOutlineButton(
                text = "Cancel",
                onClick = onCancel,
                modifier = Modifier.weight(1f),
            )
            ProofPlatePrimaryButton(
                text = "Save",
                onClick = onSave,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SplitRegionRow(
    region: OcrRegion,
    selected: Boolean,
    flagged: Boolean,
    onClick: () -> Unit,
    onEditClick: (() -> Unit)? = null,
) {
    val rowBg = if (selected) {
        FolioScanTokens.colors.sealContainer.copy(alpha = 0.45f)
    } else {
        Color.Transparent
    }
    val rowAlpha = if (selected) 1f else 0.45f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .clickable(onClick = onClick)
            .semantics { role = Role.Button }
            .alpha(rowAlpha)
            .padding(horizontal = 4.dp, vertical = 11.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .background(
                        if (selected) MaterialTheme.colorScheme.onBackground else Color.Transparent,
                    )
                    .border(1.dp, MaterialTheme.colorScheme.onBackground),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = region.code,
                    style = FolioScanTokens.mono.indexLabel,
                    color = if (selected) {
                        MaterialTheme.colorScheme.background
                    } else {
                        MaterialTheme.colorScheme.onBackground
                    },
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = region.label,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = region.rawPreview,
                    style = FolioScanTokens.mono.tokenBar,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (selected) 6 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            ProofSealBadge(
                label = if (flagged) "FLAG" else "OK",
                tone = if (flagged) SealBadgeTone.CAUTION else SealBadgeTone.PASS,
            )
        }

        if (onEditClick != null) {
            Spacer(modifier = Modifier.height(8.dp))
            ProofPlateOutlineButton(
                text = "Edit Text",
                onClick = onEditClick,
                borderColor = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun SplitPreviewCanvas(
    regions: List<OcrRegion>,
    selectedRegionId: Int,
    modifier: Modifier = Modifier,
    drawPlaceholderPage: Boolean = true,
) {
    val pageSoft = MaterialTheme.colorScheme.surfaceVariant
    val hairline = FolioScanTokens.colors.hairline
    val ink = MaterialTheme.colorScheme.onBackground
    val sealContainer = FolioScanTokens.colors.sealContainer
    val ground = MaterialTheme.colorScheme.background

    val roleColors = mapOf(
        RegionRole.HEADING to ink,
        RegionRole.EMPHASIS to FolioScanTokens.colors.sealBorder,
        RegionRole.TABLE to FolioScanTokens.colors.verifiedInk,
        RegionRole.EQUATION to FolioScanTokens.colors.cautionInk,
    )
    val roleLabelColors = mapOf(
        RegionRole.HEADING to ground,
        RegionRole.EMPHASIS to ink,
        RegionRole.TABLE to MaterialTheme.colorScheme.onTertiary,
        RegionRole.EQUATION to ground,
    )

    val density = LocalDensity.current
    val badgeSizePx = with(density) { FolioScanTokens.mono.sealStamp.fontSize.toPx() * 0.85f }
    val badgePaint = remember(badgeSizePx) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = badgeSizePx
            typeface = android.graphics.Typeface.create(
                android.graphics.Typeface.MONOSPACE,
                android.graphics.Typeface.BOLD,
            )
            textAlign = android.graphics.Paint.Align.CENTER
        }
    }

    Canvas(modifier = modifier) {
        if (drawPlaceholderPage) {
            drawRect(pageSoft, Offset.Zero, size)
            drawRect(hairline, Offset.Zero, size, style = Stroke(1.dp.toPx()))
        }

        regions.forEach { region ->
            val isSelected = region.id == selectedRegionId
            val baseColor = roleColors[region.role] ?: ink
            val strokeColor = if (isSelected) baseColor else baseColor.copy(alpha = 0.4f)
            val left = region.xFraction.coerceIn(0f, 0.96f) * size.width
            val top = region.yFraction.coerceIn(0f, 0.96f) * size.height
            val boxW = (region.wFraction.coerceIn(0.04f, 1f) * size.width).coerceAtMost(size.width - left)
            val boxH = (region.hFraction.coerceIn(0.04f, 1f) * size.height).coerceAtMost(size.height - top)

            if (isSelected) {
                drawRect(sealContainer.copy(alpha = 0.4f), Offset(left, top), Size(boxW, boxH))
            }
            drawRect(
                color = strokeColor,
                topLeft = Offset(left, top),
                size = Size(boxW, boxH),
                style = Stroke(width = if (isSelected) 2.dp.toPx() else 1.1.dp.toPx()),
            )

            val badgeW = 22.dp.toPx()
            val badgeH = 14.dp.toPx()
            val badgeBg = if (isSelected) ink else baseColor.copy(alpha = 0.78f)
            drawRect(badgeBg, Offset(left, top), Size(badgeW, badgeH))
            badgePaint.color = (if (isSelected) ground else (roleLabelColors[region.role] ?: ground)).toArgb()
            drawContext.canvas.nativeCanvas.drawText(
                region.code,
                left + badgeW / 2f,
                top + badgeH * 0.76f,
                badgePaint,
            )
        }
    }
}

@Composable
private fun DynamicRenderedSoftcopyPane(
    regions: List<OcrRegion>,
    rawMarkdown: String,
    showRawLatex: Boolean,
    onToggleRawLatex: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (regions.isEmpty()) {
            Text(
                text = parseSimpleMarkdown(rawMarkdown.ifBlank { "No extracted text yet." }),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            return@Column
        }

        regions.forEach { region ->
            when (region.role) {
                RegionRole.HEADING -> {
                    Text(
                        text = region.rawPreview.replace(Regex("^#+\\s*"), ""),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }

                RegionRole.TABLE -> {
                    val parsed = remember(region.rawPreview) {
                        HtmlTableParser.parse(region.rawPreview, preserveMergedSpans = true)
                    }
                    if (parsed.rows.isNotEmpty()) {
                        DynamicHtmlTable(rows = parsed.rows)
                    } else {
                        Text(
                            text = region.rawPreview,
                            style = FolioScanTokens.mono.codeBlock,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                }

                RegionRole.EQUATION -> {
                    CrosshairPlateFrame(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onToggleRawLatex)
                            .semantics { role = Role.Button },
                        backgroundColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        contentPadding = 14.dp,
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "LATEX / OMML",
                                    style = FolioScanTokens.mono.tokenBar,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = if (showRawLatex) "HIDE RAW" else "INSPECT RAW",
                                    style = FolioScanTokens.mono.tokenBar,
                                    color = MaterialTheme.colorScheme.onBackground,
                                )
                            }
                            Text(
                                text = region.rawPreview.trim().removeSurrounding("$$").removeSurrounding("$"),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = FontFamily.Serif,
                                ),
                                color = MaterialTheme.colorScheme.onBackground,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp),
                            )
                            if (showRawLatex) {
                                HairlineDivider()
                                Text(
                                    text = region.rawPreview,
                                    style = FolioScanTokens.mono.codeBlock,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                            }
                        }
                    }
                }

                RegionRole.EMPHASIS -> {
                    Text(
                        text = parseSimpleMarkdown(region.rawPreview),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
            }
        }
    }
}

@Composable
private fun DynamicHtmlTable(
    rows: List<List<com.folioscan.export.ParsedTableCell>>,
) {
    val hairline = FolioScanTokens.colors.hairline
    val headerBg = MaterialTheme.colorScheme.surfaceContainerLow

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .border(1.dp, hairline),
    ) {
        rows.forEach { row ->
            Row {
                row.forEach { cell ->
                    if (cell.vMerge == VMergeState.CONTINUE) {
                        Box(
                            modifier = Modifier
                                .width(84.dp * cell.gridSpan)
                                .heightIn(min = 36.dp)
                                .background(if (cell.isHeader) headerBg else Color.Transparent)
                                .border(0.5.dp, hairline),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .width(84.dp * cell.gridSpan)
                                .heightIn(min = 36.dp)
                                .background(if (cell.isHeader) headerBg else Color.Transparent)
                                .border(0.5.dp, hairline)
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            val cellText = buildAnnotatedString {
                                cell.runs.forEach { run ->
                                    withStyle(
                                        SpanStyle(
                                            fontWeight = if (run.bold || cell.isHeader) FontWeight.SemiBold else FontWeight.Normal,
                                            fontStyle = if (run.italic) FontStyle.Italic else FontStyle.Normal,
                                        ),
                                    ) {
                                        append(run.text)
                                    }
                                }
                            }
                            Text(
                                text = cellText,
                                style = FolioScanTokens.mono.tokenBar,
                                color = MaterialTheme.colorScheme.onBackground,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun parseSimpleMarkdown(input: String): AnnotatedString = buildAnnotatedString {
    val regex = Regex("""(\*\*\*[^*]+\*\*\*|\*\*[^*]+\*\*|\*[^*]+\*)""")
    var cursor = 0
    for (match in regex.findAll(input)) {
        if (match.range.first > cursor) {
            append(input.substring(cursor, match.range.first))
        }
        val token = match.value
        when {
            token.startsWith("***") && token.endsWith("***") -> {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)) {
                    append(token.substring(3, token.length - 3))
                }
            }
            token.startsWith("**") && token.endsWith("**") -> {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    append(token.substring(2, token.length - 2))
                }
            }
            token.startsWith("*") && token.endsWith("*") -> {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    append(token.substring(1, token.length - 1))
                }
            }
            else -> append(token)
        }
        cursor = match.range.last + 1
    }
    if (cursor < input.length) {
        append(input.substring(cursor))
    }
}

@Composable
private fun RawMarkdownPane(
    filename: String,
    rawMarkdown: String,
    onCopy: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = filename,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(8.dp))
            ProofPlateOutlineButton(
                text = "Copy",
                onClick = onCopy,
                borderColor = FolioScanTokens.colors.hairline,
                leadingIcon = {
                    ProofCopyIcon(
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(14.dp),
                    )
                },
            )
        }
        HairlineDivider()
        Text(
            text = rawMarkdown.ifBlank { "No extracted Markdown yet." },
            style = FolioScanTokens.mono.codeBlock,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 12.dp),
        )
    }
}

@Preview(name = "Compare Split — Light", showBackground = true, widthDp = 390, heightDp = 768)
@Preview(
    name = "Compare Split — Dark",
    showBackground = true,
    widthDp = 390,
    heightDp = 768,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun CompareSplitPreview() {
    FolioScanTheme {
        ProofPlateCanvas(modifier = Modifier.fillMaxSize()) {
            CompareScreen(
                doc = FolioScanSampleData.docs.first(),
                regions = FolioScanSampleData.regions,
                rawMarkdown = FolioScanSampleData.rawMarkdown,
                selectedTab = CompareTab.SPLIT,
                selectedRegionId = 3,
                eqVerified = false,
                showRawLatex = false,
                onBack = {},
                onSelectTab = {},
                onSelectRegion = {},
                onVerifyEqFlag = {},
                onToggleRawLatex = {},
                onCopyMarkdown = {},
                onExportClick = {},
                onUpdateRegionText = { _, _ -> },
                onRenameDoc = {},
                onDeleteDoc = {},
            )
        }
    }
}
