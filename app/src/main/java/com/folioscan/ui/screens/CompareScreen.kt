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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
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
    doc: ScanDoc,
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
) {
    Column(modifier = modifier.fillMaxSize()) {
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
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                ProofSealBadge(
                    label = if (eqVerified) "PASS" else doc.plate,
                    tone = if (eqVerified) SealBadgeTone.PASS else SealBadgeTone.SEAL,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .selectableGroup()
                    .padding(top = 6.dp),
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
                    item(key = "split_hint") {
                        Text(
                            text = "TAP REGION 01–04 TO LOCK 1:1 FOCUS",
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
                                    .height(192.dp),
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
                                    drawWireframePage = pageBitmap == null,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        HairlineDivider()
                    }
                    items(items = regions, key = { it.id }) { region ->
                        val isSelected = region.id == selectedRegionId
                        val isFlagged = !eqVerified && (!region.verified || (regions.all { it.verified } && region.id == 4))
                        SplitRegionRow(
                            region = region,
                            selected = isSelected,
                            flagged = isFlagged,
                            onClick = { onSelectRegion(region.id) },
                        )
                        HairlineDivider()
                    }
                    item(key = "split_verify") {
                        Spacer(modifier = Modifier.height(12.dp))
                        val flaggedRegion = regions.firstOrNull { !it.verified }
                        if (!eqVerified) {
                            ProofCautionBanner(
                                message = if (flaggedRegion != null) {
                                    "${flaggedRegion.label} verification pending"
                                } else {
                                    "Eq. 2 subscript check pending"
                                },
                                actionLabel = "Verify",
                                onAction = onVerifyEqFlag,
                            )
                        } else {
                            ProofVerifiedBanner(message = "ALL ${regions.size} REGIONS VERIFIED · 1:1 PARITY")
                        }
                    }
                }

                CompareTab.RENDERED -> {
                    item(key = "rendered_content") {
                        RenderedSoftcopyPane(
                            showRawLatex = showRawLatex,
                            onToggleRawLatex = onToggleRawLatex,
                        )
                    }
                }

                CompareTab.RAW_MD -> {
                    item(key = "raw_md_content") {
                        RawMarkdownPane(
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
private fun SplitRegionRow(
    region: OcrRegion,
    selected: Boolean,
    flagged: Boolean,
    onClick: () -> Unit,
) {
    val rowBg = if (selected) {
        FolioScanTokens.colors.sealContainer.copy(alpha = 0.45f)
    } else {
        Color.Transparent
    }
    val rowAlpha = if (selected) 1f else 0.42f

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .background(rowBg)
            .clickable(onClick = onClick)
            .semantics { role = Role.Button }
            .alpha(rowAlpha)
            .padding(horizontal = 4.dp, vertical = 11.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Numbered index box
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
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }

        ProofSealBadge(
            label = if (flagged) "FLAG" else "OK",
            tone = if (flagged) SealBadgeTone.CAUTION else SealBadgeTone.PASS,
        )
    }
}

@Composable
private fun SplitPreviewCanvas(
    regions: List<OcrRegion>,
    selectedRegionId: Int,
    modifier: Modifier = Modifier,
    drawWireframePage: Boolean = true,
) {
    val pageSoft = MaterialTheme.colorScheme.surfaceVariant
    val hairline = FolioScanTokens.colors.hairline
    val ink = MaterialTheme.colorScheme.onBackground
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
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
    val eqSizePx = with(density) { MaterialTheme.typography.bodyLarge.fontSize.toPx() }
    val badgeSizePx = with(density) { FolioScanTokens.mono.sealStamp.fontSize.toPx() * 0.9f }

    val eqPaint = remember(ink, eqSizePx) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = ink.copy(alpha = 0.82f).toArgb()
            textSize = eqSizePx
            typeface = android.graphics.Typeface.create(
                android.graphics.Typeface.SERIF,
                android.graphics.Typeface.ITALIC,
            )
            textAlign = android.graphics.Paint.Align.CENTER
        }
    }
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
        val sx = size.width / 280f
        val sy = size.height / 242f

        if (drawWireframePage) {
            drawRect(pageSoft, Offset(20f * sx, 6f * sy), Size(240f * sx, 230f * sy))
            drawRect(hairline, Offset(20f * sx, 6f * sy), Size(240f * sx, 230f * sy), style = Stroke(1.dp.toPx()))
            drawRect(ink.copy(alpha = 0.72f), Offset(34f * sx, 23f * sy), Size(154f * sx, 8f * sy))
            drawRect(muted.copy(alpha = 0.45f), Offset(34f * sx, 55f * sy), Size(208f * sx, 4f * sy))
            drawRect(muted.copy(alpha = 0.40f), Offset(34f * sx, 66f * sy), Size(184f * sx, 4f * sy))
            drawRect(hairline, Offset(34f * sx, 102f * sy), Size(212f * sx, 70f * sy), style = Stroke(1.2.dp.toPx()))
            drawLine(hairline, Offset(34f * sx, 124f * sy), Offset(246f * sx, 124f * sy), 1.dp.toPx())
            drawLine(hairline, Offset(94f * sx, 102f * sy), Offset(94f * sx, 172f * sy), 1.dp.toPx())
            drawContext.canvas.nativeCanvas.drawText("∫ e⁻ˣ² dx = √π", 140f * sx, 216f * sy, eqPaint)
        }

        regions.forEach { region ->
            val isSelected = region.id == selectedRegionId
            val baseColor = roleColors[region.role] ?: ink
            val strokeColor = if (isSelected) baseColor else baseColor.copy(alpha = 0.35f)
            val top = region.yFraction * size.height
            val boxH = region.hFraction * size.height
            val boxLeft = 28f * sx
            val boxW = 224f * sx

            if (isSelected) {
                drawRect(sealContainer.copy(alpha = 0.45f), Offset(boxLeft, top), Size(boxW, boxH))
            }
            drawRect(
                color = strokeColor,
                topLeft = Offset(boxLeft, top),
                size = Size(boxW, boxH),
                style = Stroke(width = if (isSelected) 2.dp.toPx() else 1.2.dp.toPx()),
            )

            val badgeW = 24f * sx
            val badgeH = 16f * sy
            val badgeBg = if (isSelected) ink else baseColor.copy(alpha = 0.72f)
            drawRect(badgeBg, Offset(boxLeft, top), Size(badgeW, badgeH))
            badgePaint.color = (if (isSelected) ground else (roleLabelColors[region.role] ?: ground)).toArgb()
            drawContext.canvas.nativeCanvas.drawText(
                region.code,
                boxLeft + badgeW / 2f,
                top + badgeH * 0.74f,
                badgePaint,
            )
        }
    }
}

@Composable
private fun RenderedSoftcopyPane(
    showRawLatex: Boolean,
    onToggleRawLatex: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = "1. Thermal Conductivity Results",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )

        val paragraph = buildAnnotatedString {
            append("The ")
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("measured flux") }
            append(" across copper and aluminum plates showed ")
            withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append("near-linear") }
            append(" decay, confirming ")
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)) {
                append("strong correlation")
            }
            append(" with Fourier’s law (")
            withStyle(SpanStyle(fontFamily = FontFamily.Serif)) { append("R² = 0.994") }
            append(").")
        }
        Text(
            text = paragraph,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )

        // Merged HTML/OOXML Table preview
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Table 1. Trial summary",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "COLSPAN / ROWSPAN",
                    style = FolioScanTokens.mono.tokenBar,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            MergedConductivityTable()
        }

        // Interactive OMML Equation Plate (tap to reveal raw LaTeX)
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
                        text = "OMML VALID",
                        style = FolioScanTokens.mono.tokenBar,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = if (showRawLatex) "HIDE TEX" else "INSPECT TEX",
                        style = FolioScanTokens.mono.tokenBar,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
                Text(
                    text = "I = ∫₋∞∞ e⁻ˣ² dx = √π",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = FontFamily.Serif,
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                )
                if (showRawLatex) {
                    HairlineDivider()
                    Text(
                        text = "\$\$I = \\int_{-\\infty}^{\\infty} e^{-x^2}\\,dx = \\sqrt{\\pi}\$\$",
                        style = FolioScanTokens.mono.codeBlock,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MergedConductivityTable() {
    val hairline = FolioScanTokens.colors.hairline
    val headerBg = MaterialTheme.colorScheme.surfaceContainerLow

    Column(modifier = Modifier.fillMaxWidth().border(1.dp, hairline)) {
        // Header rows with simulated rowspan=2 and colspan=2
        Row(modifier = Modifier.fillMaxWidth()) {
            RenderedCell("Sample", isHeader = true, modifier = Modifier.weight(1.1f).heightIn(min = 48.dp).background(headerBg))
            Column(modifier = Modifier.weight(2f)) {
                RenderedCell("Conductivity (W/m·K)", isHeader = true, modifier = Modifier.fillMaxWidth().background(headerBg))
                Row(modifier = Modifier.fillMaxWidth()) {
                    RenderedCell("Trial A", isHeader = true, modifier = Modifier.weight(1f).background(headerBg))
                    RenderedCell("Trial B", isHeader = true, modifier = Modifier.weight(1f).background(headerBg))
                }
            }
            RenderedCell("Status", isHeader = true, modifier = Modifier.weight(0.9f).heightIn(min = 48.dp).background(headerBg))
        }
        // Data rows
        Row(modifier = Modifier.fillMaxWidth()) {
            RenderedCell("Cu-101", isBold = true, modifier = Modifier.weight(1.1f))
            RenderedCell("398.4", modifier = Modifier.weight(1f))
            RenderedCell("401.2", modifier = Modifier.weight(1f))
            RenderedCell("Pass", isItalic = true, textColor = FolioScanTokens.colors.verifiedInk, modifier = Modifier.weight(0.9f))
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            RenderedCell("Al-6061", isBold = true, modifier = Modifier.weight(1.1f))
            RenderedCell("167.0", modifier = Modifier.weight(1f))
            RenderedCell("165.8", modifier = Modifier.weight(1f))
            RenderedCell("Pass", isItalic = true, textColor = FolioScanTokens.colors.verifiedInk, modifier = Modifier.weight(0.9f))
        }
    }
}

@Composable
private fun RenderedCell(
    text: String,
    modifier: Modifier = Modifier,
    isHeader: Boolean = false,
    isBold: Boolean = false,
    isItalic: Boolean = false,
    textColor: Color = MaterialTheme.colorScheme.onBackground,
) {
    Box(
        modifier = modifier
            .border(0.5.dp, FolioScanTokens.colors.hairline)
            .padding(horizontal = 5.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = FolioScanTokens.mono.tokenBar.copy(
                fontWeight = if (isHeader || isBold) FontWeight.SemiBold else FontWeight.Normal,
                fontStyle = if (isItalic) FontStyle.Italic else FontStyle.Normal,
            ),
            color = textColor,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RawMarkdownPane(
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
                text = "thermo_lab_p1.md",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
            text = rawMarkdown,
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
            )
        }
    }
}

@Preview(name = "Compare Rendered — Light", showBackground = true, widthDp = 390, heightDp = 768)
@Composable
private fun CompareRenderedPreview() {
    FolioScanTheme {
        ProofPlateCanvas(modifier = Modifier.fillMaxSize()) {
            CompareScreen(
                doc = FolioScanSampleData.docs.first(),
                regions = FolioScanSampleData.regions,
                rawMarkdown = FolioScanSampleData.rawMarkdown,
                selectedTab = CompareTab.RENDERED,
                selectedRegionId = 3,
                eqVerified = true,
                showRawLatex = true,
                onBack = {},
                onSelectTab = {},
                onSelectRegion = {},
                onVerifyEqFlag = {},
                onToggleRawLatex = {},
                onCopyMarkdown = {},
                onExportClick = {},
            )
        }
    }
}
