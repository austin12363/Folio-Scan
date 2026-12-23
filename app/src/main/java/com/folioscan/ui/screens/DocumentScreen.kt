package com.folioscan.ui.screens

import android.content.res.Configuration
import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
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
import com.folioscan.ocr.PaddleVlTaskMode
import com.folioscan.ui.DocumentTab
import com.folioscan.ui.ExportFormat
import com.folioscan.ui.FolioSampleData
import com.folioscan.ui.OcrRegion
import com.folioscan.ui.RegionRole
import com.folioscan.ui.ScanDoc
import com.folioscan.ui.components.ElementTagChip
import com.folioscan.ui.components.FolioCard
import com.folioscan.ui.components.SoftDivider
import com.folioscan.ui.components.StatusBanner
import com.folioscan.ui.components.StatusPill
import com.folioscan.ui.components.StatusTone
import com.folioscan.ui.theme.FolioScanTheme
import com.folioscan.ui.theme.FolioScanTokens
import com.folioscan.ui.theme.PillShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DocumentScreen(
    doc: ScanDoc?,
    selectedTab: DocumentTab,
    selectedRegionId: Int,
    onBack: () -> Unit,
    onSelectTab: (DocumentTab) -> Unit,
    onSelectRegion: (Int) -> Unit,
    onAddPage: () -> Unit,
    onExportClick: (ExportFormat) -> Unit,
    onCopyMarkdown: () -> Unit,
    onRenameDoc: (String) -> Unit,
    onDeleteDoc: () -> Unit,
    onSaveRegionText: (regionIndex: Int, newText: String) -> Unit,
    onVerifyRegion: (regionId: Int) -> Unit,
    onRerunRegion: (regionIndex: Int, taskMode: PaddleVlTaskMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (doc == null) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Document") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.Rounded.ArrowBack, contentDescription = "Back")
                        }
                    },
                )
            },
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "No document selected",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    var showRenameDialog by remember(doc.id) { mutableStateOf(false) }
    var renameDraft by remember(doc.id, doc.title) { mutableStateOf(doc.title) }
    var showDeleteDialog by remember(doc.id) { mutableStateOf(false) }
    var sheetRegion by remember(doc.id) { mutableStateOf<OcrRegion?>(null) }

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename document") },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    singleLine = true,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameDoc(renameDraft)
                        showRenameDialog = false
                    },
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete document?") },
            text = { Text("This removes \"${doc.title}\" and all saved page images from your phone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        onDeleteDoc()
                    },
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    sheetRegion?.let { region ->
        RegionActionBottomSheet(
            region = region,
            onDismiss = { sheetRegion = null },
            onSave = { newText ->
                onSaveRegionText(region.regionIndex, newText)
                sheetRegion = null
            },
            onVerify = {
                onVerifyRegion(region.id)
                sheetRegion = null
            },
            onRerun = { mode ->
                onRerunRegion(region.regionIndex, mode)
                sheetRegion = null
            },
        )
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.clickable {
                                renameDraft = doc.title
                                showRenameDialog = true
                            },
                        ) {
                            Text(
                                text = doc.title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Rename",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.Rounded.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        IconButton(onClick = onAddPage) {
                            Icon(Icons.Rounded.Add, contentDescription = "Add page")
                        }
                        IconButton(onClick = { onExportClick(ExportFormat.DOCX) }) {
                            Icon(Icons.Rounded.FileUpload, contentDescription = "Export")
                        }
                        IconButton(onClick = { showDeleteDialog = true }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                )

                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 10.dp),
                ) {
                    DocumentTab.entries.forEachIndexed { idx, tab ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(
                                index = idx,
                                count = DocumentTab.entries.size,
                            ),
                            selected = selectedTab == tab,
                            onClick = { onSelectTab(tab) },
                        ) {
                            Text(tab.label)
                        }
                    }
                }
                SoftDivider()
            }
        },
        bottomBar = {
            if (doc.processingStatus == "READY") {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    tonalElevation = 0.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.navigationBars),
                    ) {
                        SoftDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = { onExportClick(ExportFormat.MD) },
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                            ) {
                                Text("Export .MD")
                            }
                            Button(
                                onClick = { onExportClick(ExportFormat.DOCX) },
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                            ) {
                                Text("Export .DOCX")
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (doc.processingStatus == "QUEUED" || doc.processingStatus == "PROCESSING") {
                item(key = "live_progress") {
                    FolioCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = doc.progressMessage.ifBlank { "Processing in background..." },
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f),
                                )
                                StatusPill(label = "${doc.progressPercent}%", tone = StatusTone.INFO)
                            }
                            LinearProgressIndicator(
                                progress = { (doc.progressPercent / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(PillShape),
                            )
                        }
                    }
                }
            } else if (doc.processingStatus == "FAILED") {
                item(key = "failed_banner") {
                    StatusBanner(
                        message = doc.progressMessage.ifBlank { "Background scan failed." },
                        tone = StatusTone.ERROR,
                    )
                }
            }

            when (selectedTab) {
                DocumentTab.DOCUMENT -> {
                    item(key = "rendered_body") {
                        RenderedDocumentReader(
                            doc = doc,
                            onRegionTap = { region ->
                                onSelectRegion(region.id)
                                sheetRegion = region
                            },
                        )
                    }
                }

                DocumentTab.SPLIT -> {
                    item(key = "split_photo") {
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

                        FolioCard {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(240.dp)
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                            ) {
                                if (pageBitmap != null) {
                                    Image(
                                        bitmap = pageBitmap!!.asImageBitmap(),
                                        contentDescription = doc.title,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                SplitRegionOverlayCanvas(
                                    regions = doc.regions,
                                    selectedRegionId = selectedRegionId,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }

                    if (doc.regions.isEmpty()) {
                        item(key = "split_empty") {
                            Text(
                                text = "No regions extracted yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                        }
                    } else {
                        items(items = doc.regions, key = { it.id }) { region ->
                            val isSelected = region.id == selectedRegionId
                            RegionCardRow(
                                region = region,
                                selected = isSelected,
                                onClick = {
                                    onSelectRegion(region.id)
                                    sheetRegion = region
                                },
                            )
                        }
                    }
                }

                DocumentTab.MARKDOWN -> {
                    item(key = "md_toolbar") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Raw Markdown",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = onCopyMarkdown) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Copy")
                            }
                        }
                    }
                    item(key = "md_block") {
                        FolioCard(color = MaterialTheme.colorScheme.surfaceVariant) {
                            Text(
                                text = doc.rawMarkdown.ifBlank { "No extracted Markdown yet." },
                                style = FolioScanTokens.code.markdown,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(14.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RenderedDocumentReader(
    doc: ScanDoc,
    onRegionTap: (OcrRegion) -> Unit,
) {
    val groupedByPage = remember(doc.regions) {
        doc.regions.groupBy { it.pageIndex }.toSortedMap()
    }
    val showPageHeaders = groupedByPage.size > 1

    FolioCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (doc.regions.isEmpty()) {
                Text(
                    text = parseInlineMarkdown(doc.rawMarkdown.ifBlank { "No extracted text yet." }),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                return@Column
            }

            groupedByPage.forEach { (pageIdx, pageRegions) ->
                if (showPageHeaders) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatusPill(label = "Page ${pageIdx + 1}", tone = StatusTone.INFO)
                        SoftDivider(modifier = Modifier.weight(1f))
                    }
                }
                pageRegions.forEach { region ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.extraSmall)
                            .clickable { onRegionTap(region) }
                            .padding(vertical = 2.dp),
                    ) {
                        when (region.role) {
                            RegionRole.HEADING -> {
                                Text(
                                    text = region.rawPreview.replace(Regex("^#+\\s*"), ""),
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }

                            RegionRole.TABLE, RegionRole.CHART -> {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (region.role == RegionRole.CHART) {
                                        ElementTagChip(label = "Chart data")
                                    }
                                    val parsed = remember(region.rawPreview) {
                                        HtmlTableParser.parse(region.rawPreview, preserveMergedSpans = true)
                                    }
                                    if (parsed.rows.isNotEmpty()) {
                                        CleanHtmlTable(rows = parsed.rows)
                                    } else {
                                        Text(
                                            text = region.rawPreview,
                                            style = FolioScanTokens.code.markdown,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            }

                            RegionRole.EQUATION -> {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = region.rawPreview.trim().removeSurrounding("$$").removeSurrounding("$"),
                                            style = MaterialTheme.typography.bodyLarge.copy(
                                                fontFamily = FontFamily.Serif,
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            textAlign = TextAlign.Center,
                                        )
                                        Text(
                                            text = "Tap to edit or re-run formula",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }

                            RegionRole.SEAL -> {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                    shape = MaterialTheme.shapes.small,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Verified,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Seal",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                            Text(
                                                text = region.rawPreview,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                        }
                                    }
                                }
                            }

                            RegionRole.FIGURE -> {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = region.rawPreview.ifBlank { "Figure region" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(12.dp),
                                    )
                                }
                            }

                            RegionRole.EMPHASIS -> {
                                Text(
                                    text = parseInlineMarkdown(region.rawPreview),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RegionCardRow(
    region: OcrRegion,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val border = if (selected) {
        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, FolioScanTokens.colors.divider)
    }
    FolioCard(
        border = border,
        modifier = Modifier
            .alpha(if (selected) 1f else 0.85f)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.size(28.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = region.code,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = region.label,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = region.rawPreview.ifBlank { "Empty region" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            StatusPill(
                label = if (region.verified) "Verified" else "Review",
                tone = if (region.verified) StatusTone.SUCCESS else StatusTone.WARNING,
            )
        }
    }
}

@Composable
private fun SplitRegionOverlayCanvas(
    regions: List<OcrRegion>,
    selectedRegionId: Int,
    modifier: Modifier = Modifier,
) {
    val colors = FolioScanTokens.colors
    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    val density = LocalDensity.current
    val badgeSizePx = with(density) { MaterialTheme.typography.labelSmall.fontSize.toPx() * 0.9f }
    val badgePaint = remember(badgeSizePx) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = badgeSizePx
            textAlign = android.graphics.Paint.Align.CENTER
            isFakeBoldText = true
        }
    }

    Canvas(modifier = modifier) {
        regions.forEach { region ->
            val isSelected = region.id == selectedRegionId
            val roleColor = when (region.role) {
                RegionRole.HEADING -> colors.regionHeading
                RegionRole.TABLE -> colors.regionTable
                RegionRole.EQUATION -> colors.regionFormula
                RegionRole.CHART -> colors.regionChart
                RegionRole.SEAL -> colors.regionSeal
                RegionRole.EMPHASIS, RegionRole.FIGURE -> colors.regionText
            }
            val strokeColor = if (isSelected) primary else roleColor.copy(alpha = 0.55f)
            val left = region.xFraction.coerceIn(0f, 0.96f) * size.width
            val top = region.yFraction.coerceIn(0f, 0.96f) * size.height
            val w = (region.wFraction.coerceIn(0.04f, 1f) * size.width).coerceAtMost(size.width - left)
            val h = (region.hFraction.coerceIn(0.04f, 1f) * size.height).coerceAtMost(size.height - top)

            if (isSelected) {
                drawRect(primary.copy(alpha = 0.16f), Offset(left, top), Size(w, h))
            }
            drawRect(strokeColor, Offset(left, top), Size(w, h), style = Stroke(if (isSelected) 2.2.dp.toPx() else 1.2.dp.toPx()))
            val bw = 20.dp.toPx()
            val bh = 15.dp.toPx()
            drawRect(if (isSelected) primary else roleColor.copy(alpha = 0.85f), Offset(left, top), Size(bw, bh))
            badgePaint.color = (if (isSelected) onPrimary else Color.White).toArgb()
            drawContext.canvas.nativeCanvas.drawText(region.code, left + bw / 2f, top + bh * 0.78f, badgePaint)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RegionActionBottomSheet(
    region: OcrRegion,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onVerify: () -> Unit,
    onRerun: (PaddleVlTaskMode) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var draft by remember(region.id, region.rawPreview) { mutableStateOf(region.rawPreview) }
    var rerunMode by remember(region.id) { mutableStateOf(PaddleVlTaskMode.OCR) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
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
                Text(
                    text = "${region.label} (${region.code})",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (!region.verified) {
                    TextButton(onClick = onVerify) {
                        Text("Mark verified")
                    }
                }
            }

            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                minLines = 3,
                maxLines = 8,
                textStyle = FolioScanTokens.code.markdown,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = { onSave(draft) },
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text("Save text")
            }

            SoftDivider()

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Re-run with PaddleOCR-VL-1.8",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf(
                    PaddleVlTaskMode.OCR,
                    PaddleVlTaskMode.TABLE,
                    PaddleVlTaskMode.FORMULA,
                    PaddleVlTaskMode.CHART,
                    PaddleVlTaskMode.SEAL,
                    PaddleVlTaskMode.SPOTTING,
                ).forEach { mode ->
                    FilterChip(
                        selected = rerunMode == mode,
                        onClick = { rerunMode = mode },
                        label = { Text(mode.label) },
                        shape = PillShape,
                    )
                }
            }

            OutlinedButton(
                onClick = { onRerun(rerunMode) },
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Re-run as ${rerunMode.label}")
            }
        }
    }
}

@Composable
private fun CleanHtmlTable(
    rows: List<List<com.folioscan.export.ParsedTableCell>>,
) {
    val divider = FolioScanTokens.colors.divider
    val headerBg = MaterialTheme.colorScheme.surfaceVariant

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .clip(MaterialTheme.shapes.extraSmall)
            .border(1.dp, divider, MaterialTheme.shapes.extraSmall),
    ) {
        rows.forEach { row ->
            Row {
                row.forEach { cell ->
                    if (cell.vMerge == VMergeState.CONTINUE) {
                        Box(
                            modifier = Modifier
                                .width(88.dp * cell.gridSpan)
                                .heightIn(min = 38.dp)
                                .background(if (cell.isHeader) headerBg else Color.Transparent)
                                .border(0.5.dp, divider),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .width(88.dp * cell.gridSpan)
                                .heightIn(min = 38.dp)
                                .background(if (cell.isHeader) headerBg else Color.Transparent)
                                .border(0.5.dp, divider)
                                .padding(horizontal = 8.dp, vertical = 6.dp),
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
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun parseInlineMarkdown(input: String): AnnotatedString = buildAnnotatedString {
    val regex = Regex("""(\*\*\*[^*]+\*\*\*|\*\*[^*]+\*\*|\*[^*]+\*)""")
    var cursor = 0
    for (match in regex.findAll(input)) {
        if (match.range.first > cursor) append(input.substring(cursor, match.range.first))
        val token = match.value
        when {
            token.startsWith("***") && token.endsWith("***") ->
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)) {
                    append(token.substring(3, token.length - 3))
                }
            token.startsWith("**") && token.endsWith("**") ->
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    append(token.substring(2, token.length - 2))
                }
            token.startsWith("*") && token.endsWith("*") ->
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    append(token.substring(1, token.length - 1))
                }
            else -> append(token)
        }
        cursor = match.range.last + 1
    }
    if (cursor < input.length) append(input.substring(cursor))
}

@Preview(name = "Document — Light", showBackground = true, widthDp = 390, heightDp = 844)
@Preview(
    name = "Document — Dark",
    showBackground = true,
    widthDp = 390,
    heightDp = 844,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun DocumentScreenPreview() {
    FolioScanTheme {
        DocumentScreen(
            doc = FolioSampleData.docs.first(),
            selectedTab = DocumentTab.DOCUMENT,
            selectedRegionId = 1,
            onBack = {},
            onSelectTab = {},
            onSelectRegion = {},
            onAddPage = {},
            onExportClick = {},
            onCopyMarkdown = {},
            onRenameDoc = {},
            onDeleteDoc = {},
            onSaveRegionText = { _, _ -> },
            onVerifyRegion = {},
            onRerunRegion = { _, _ -> },
        )
    }
}
