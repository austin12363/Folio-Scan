package com.folioscan.ui.screens

import android.content.res.Configuration
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import com.folioscan.ui.FolioScanSampleData
import com.folioscan.ui.ModelInfo
import com.folioscan.ui.OcrRegion
import com.folioscan.ui.RegionRole
import com.folioscan.ui.components.CrosshairPlateFrame
import com.folioscan.ui.components.HairlineDivider
import com.folioscan.ui.components.MonoTokenBar
import com.folioscan.ui.components.ProofCautionBanner
import com.folioscan.ui.components.ProofPlateCanvas
import com.folioscan.ui.components.ProofPlateOutlineButton
import com.folioscan.ui.components.ProofPlatePrimaryButton
import com.folioscan.ui.components.ProofProgressTrack
import com.folioscan.ui.components.ProofReplayIcon
import com.folioscan.ui.components.ProofSealBadge
import com.folioscan.ui.components.SealBadgeTone
import com.folioscan.ui.components.rememberReducedMotion
import com.folioscan.ui.theme.FolioScanTheme
import com.folioscan.ui.theme.FolioScanTokens

@Composable
fun ProcessingScreen(
    activeModel: ModelInfo,
    regions: List<OcrRegion>,
    processingStep: Int,
    vulkanEnabled: Boolean,
    isolatedProcessEnabled: Boolean,
    onReplay: () -> Unit,
    onOpenCompare: () -> Unit,
    modifier: Modifier = Modifier,
    progressFraction: Float? = null,
    activeStageLabel: String? = null,
    offlineNotice: String? = null,
    elapsedLabel: String? = null,
    processedImagePath: String? = null,
    onOpenModels: (() -> Unit)? = null,
) {
    val effectiveFraction = (progressFraction ?: (processingStep * 0.2f)).coerceIn(0f, 1f)
    val pct = (effectiveFraction * 100f).toInt().coerceIn(0, 100)
    val stageLabel = activeStageLabel ?: when {
        processingStep == 0 -> "STAGE 1 · LAYOUT DETECTION"
        processingStep < 5 -> "STAGE 2 · NATIVE-RES OCR ($processingStep/${regions.size.coerceAtLeast(1)})"
        else -> "EXTRACTION COMPLETE"
    }
    val reducedMotion = rememberReducedMotion()
    val sweepFraction = if (processingStep >= 5 || reducedMotion) {
        0f
    } else {
        val transition = rememberInfiniteTransition(label = "ocrSweep")
        val anim by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2_200, easing = CubicBezierEasing(0.19f, 1f, 0.22f, 1f)),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "sweepY",
        )
        anim
    }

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
                    text = "On-Device Extraction",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "$pct%",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
            MonoTokenBar(
                tokens = listOf(
                    activeModel.token,
                    if (vulkanEnabled) "VULKAN GPU" else "CPU",
                    "${activeModel.ramLabel} RAM",
                ),
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        HairlineDivider()

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp),
        ) {
            // Live layout detection preview with sweeping scan line
            item(key = "bbox_canvas") {
                val isInspection = LocalInspectionMode.current
                val pageBitmap by produceState(
                    initialValue = null as android.graphics.Bitmap?,
                    key1 = processedImagePath,
                    key2 = isInspection,
                ) {
                    if (!isInspection && !processedImagePath.isNullOrBlank()) {
                        value = withContext(Dispatchers.IO) {
                            val file = File(processedImagePath)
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

                Box(modifier = Modifier.padding(top = 14.dp)) {
                    CrosshairPlateFrame(
                        showAllCorners = true,
                        contentPadding = 12.dp,
                        backgroundColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp),
                        ) {
                            if (pageBitmap != null) {
                                Image(
                                    bitmap = pageBitmap!!.asImageBitmap(),
                                    contentDescription = "Scanning page preview",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            ProcessingPageCanvas(
                                regions = regions,
                                processingStep = processingStep,
                                drawWireframePage = pageBitmap == null,
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (processingStep < 5) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = (sweepFraction * 204f).dp)
                                        .height(1.5.dp)
                                        .background(
                                            MaterialTheme.colorScheme.onBackground.copy(
                                                alpha = if (reducedMotion) 0.7f else (0.9f - sweepFraction * 0.45f),
                                            ),
                                        ),
                                )
                            }
                        }
                    }
                }
            }

            // Progress track & isolation state
            item(key = "progress") {
                Column(modifier = Modifier.padding(top = 12.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stageLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isolatedProcessEnabled) ":OCR SAFE" else "MAIN PROC",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    ProofProgressTrack(progress = effectiveFraction)
                    if (!elapsedLabel.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "ELAPSED · ${elapsedLabel.uppercase()}",
                            style = FolioScanTokens.mono.tokenBar,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!offlineNotice.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        ProofCautionBanner(
                            message = offlineNotice,
                            actionLabel = if (onOpenModels != null) "Models" else null,
                            onAction = onOpenModels,
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    HairlineDivider()
                }
            }

            // Streaming block-by-block log rows
            itemsIndexed(items = regions, key = { _, region -> region.id }) { index, region ->
                val done = processingStep > index + 1
                val reading = processingStep == index + 1
                val statusLabel = when {
                    done -> "DONE"
                    reading -> "READING"
                    else -> "QUEUED"
                }
                val tone = when {
                    done -> SealBadgeTone.PASS
                    reading -> SealBadgeTone.SEAL
                    else -> SealBadgeTone.QUEUED
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = region.code,
                        style = FolioScanTokens.mono.indexLabel,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(28.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = region.label,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = region.rawPreview,
                            style = FolioScanTokens.mono.tokenBar,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    ProofSealBadge(label = statusLabel, tone = tone)
                }
                HairlineDivider()
            }

            // Actions
            item(key = "actions") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ProofPlateOutlineButton(
                        text = "Replay",
                        onClick = onReplay,
                        leadingIcon = {
                            ProofReplayIcon(
                                tint = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.size(14.dp),
                            )
                        },
                        modifier = Modifier.weight(1f),
                    )
                    ProofPlatePrimaryButton(
                        text = "Open Compare",
                        onClick = onOpenCompare,
                        modifier = Modifier.weight(1.35f),
                    )
                }
            }
        }
    }
}

@Composable
private fun ProcessingPageCanvas(
    regions: List<OcrRegion>,
    processingStep: Int,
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
        RegionRole.HEADING to MaterialTheme.colorScheme.onBackground,
        RegionRole.EMPHASIS to FolioScanTokens.colors.sealBorder,
        RegionRole.TABLE to FolioScanTokens.colors.verifiedInk,
        RegionRole.EQUATION to FolioScanTokens.colors.cautionInk,
    )
    val roleLabelColors = mapOf(
        RegionRole.HEADING to ground,
        RegionRole.EMPHASIS to MaterialTheme.colorScheme.onBackground,
        RegionRole.TABLE to MaterialTheme.colorScheme.onTertiary,
        RegionRole.EQUATION to ground,
    )

    val density = LocalDensity.current
    val eqSizePx = with(density) { MaterialTheme.typography.bodyLarge.fontSize.toPx() }
    val badgeSizePx = with(density) { FolioScanTokens.mono.sealStamp.fontSize.toPx() * 0.9f }

    val eqPaint = remember(ink, eqSizePx) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = ink.copy(alpha = 0.85f).toArgb()
            textSize = eqSizePx
            typeface = android.graphics.Typeface.create(
                android.graphics.Typeface.SERIF,
                android.graphics.Typeface.ITALIC,
            )
            textAlign = android.graphics.Paint.Align.CENTER
        }
    }
    val badgeTextPaint = remember(badgeSizePx) {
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
        val sy = size.height / 245f
        val pageLeft = 20f * sx
        val pageTop = 6f * sy
        val pageW = 240f * sx
        val pageH = 232f * sy

        if (drawWireframePage) {
            drawRect(pageSoft, Offset(pageLeft, pageTop), Size(pageW, pageH))
            drawRect(hairline, Offset(pageLeft, pageTop), Size(pageW, pageH), style = Stroke(1.dp.toPx()))
            // Underlying document wireframe placeholder when no image bitmap is loaded
            drawRect(ink.copy(alpha = 0.78f), Offset(34f * sx, 23f * sy), Size(154f * sx, 8f * sy))
            drawRect(muted.copy(alpha = 0.45f), Offset(34f * sx, 55f * sy), Size(208f * sx, 4f * sy))
            drawRect(muted.copy(alpha = 0.40f), Offset(34f * sx, 66f * sy), Size(184f * sx, 4f * sy))
            drawRect(hairline, Offset(34f * sx, 102f * sy), Size(212f * sx, 70f * sy), style = Stroke(1.2.dp.toPx()))
            drawLine(hairline, Offset(34f * sx, 124f * sy), Offset(246f * sx, 124f * sy), 1.dp.toPx())
            drawLine(hairline, Offset(94f * sx, 102f * sy), Offset(94f * sx, 172f * sy), 1.dp.toPx())
        }

        // Detected bounding boxes appear once Stage 1 completes
        if (processingStep >= 1) {
            regions.forEachIndexed { index, region ->
                val done = processingStep > index + 1
                val active = processingStep == index + 1
                val strokeColor: Color = roleColors[region.role] ?: ink
                val top = region.yFraction.coerceIn(0f, 0.96f) * size.height
                val boxH = (region.hFraction.coerceIn(0.04f, 1f) * size.height).coerceAtMost(size.height - top)
                val boxLeft = region.xFraction.coerceIn(0f, 0.96f) * size.width
                val boxW = (region.wFraction.coerceIn(0.04f, 1f) * size.width).coerceAtMost(size.width - boxLeft)

                if (active) {
                    drawRect(sealContainer.copy(alpha = 0.38f), Offset(boxLeft, top), Size(boxW, boxH))
                }
                drawRect(
                    color = strokeColor,
                    topLeft = Offset(boxLeft, top),
                    size = Size(boxW, boxH),
                    style = Stroke(
                        width = if (active) 2.dp.toPx() else 1.2.dp.toPx(),
                        pathEffect = if (done) null else PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
                    ),
                )

                val badgeW = 24f * sx
                val badgeH = 16f * sy
                drawRect(strokeColor, Offset(boxLeft, top), Size(badgeW, badgeH))
                badgeTextPaint.color = (roleLabelColors[region.role] ?: ground).toArgb()
                drawContext.canvas.nativeCanvas.drawText(
                    region.code,
                    boxLeft + badgeW / 2f,
                    top + badgeH * 0.74f,
                    badgeTextPaint,
                )
            }
        }
    }
}

@Preview(name = "Processing — Light", showBackground = true, widthDp = 390, heightDp = 768)
@Preview(
    name = "Processing — Dark",
    showBackground = true,
    widthDp = 390,
    heightDp = 768,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun ProcessingScreenPreview() {
    FolioScanTheme {
        ProofPlateCanvas(modifier = Modifier.fillMaxSize()) {
            ProcessingScreen(
                activeModel = FolioScanSampleData.models.first(),
                regions = FolioScanSampleData.regions,
                processingStep = 3,
                vulkanEnabled = true,
                isolatedProcessEnabled = true,
                onReplay = {},
                onOpenCompare = {},
            )
        }
    }
}
