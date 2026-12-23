package com.folioscan.ui.screens

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.folioscan.imaging.NormPoint
import com.folioscan.imaging.QuadPoints
import com.folioscan.ocr.PaddleVlTaskMode
import com.folioscan.ui.theme.FolioScanTheme
import com.folioscan.ui.theme.FolioScanTokens
import com.folioscan.ui.theme.PillShape
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun CropScreen(
    sourceBitmap: Bitmap?,
    quad: QuadPoints,
    isDetecting: Boolean,
    softGrayscale: Boolean,
    selectedTaskMode: PaddleVlTaskMode,
    isAddingPage: Boolean,
    cropRevision: Int,
    onQuadChange: (QuadPoints) -> Unit,
    onSelectTaskMode: (PaddleVlTaskMode) -> Unit,
    onAutoDetect: () -> Unit,
    onResetFull: () -> Unit,
    onRotate90: () -> Unit,
    onToggleGrayscale: () -> Unit,
    onRetake: () -> Unit,
    onConfirmCrop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val vfBg = FolioScanTokens.colors.viewfinderBg
    val vfInk = FolioScanTokens.colors.viewfinderInk
    val quadActive = FolioScanTokens.colors.viewfinderQuadActive
    val quadLocked = FolioScanTokens.colors.viewfinderQuadLocked
    val exteriorDim = MaterialTheme.colorScheme.scrim.copy(alpha = 0.50f)

    val imageBitmap = remember(sourceBitmap, cropRevision) {
        sourceBitmap?.asImageBitmap()
    }

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var activeCornerIndex by remember { mutableStateOf<Int?>(null) }
    var workingQuad by remember(quad, cropRevision) { mutableStateOf(quad) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(vfBg),
    ) {
        // Darkroom top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(onClick = onRetake) {
                Icon(
                    imageVector = Icons.Rounded.ArrowBack,
                    contentDescription = "Cancel crop",
                    tint = vfInk,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isAddingPage) "Adjust new page" else "Adjust crop",
                    style = MaterialTheme.typography.titleMedium,
                    color = vfInk,
                )
                Text(
                    text = if (isDetecting) "Finding page edges..." else "Drag corners to refine",
                    style = MaterialTheme.typography.bodySmall,
                    color = vfInk.copy(alpha = 0.72f),
                )
            }
        }

        // Interactive 4-corner Canvas with 2.2x zoomed corner magnifier loupe
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { canvasSize = it }
                    .semantics {
                        contentDescription = "Interactive four-corner document crop"
                    }
                    .pointerInput(imageBitmap, cropRevision, canvasSize) {
                        val hitRadiusPx = 44.dp.toPx()
                        detectDragGestures(
                            onDragStart = { startOffset ->
                                val rect = computeFitRect(
                                    imgW = imageBitmap?.width ?: 768,
                                    imgH = imageBitmap?.height ?: 1024,
                                    canvasW = canvasSize.width.toFloat(),
                                    canvasH = canvasSize.height.toFloat(),
                                )
                                val corners = workingQuad.asList().map { pt ->
                                    Offset(
                                        x = rect.left + pt.x * rect.width,
                                        y = rect.top + pt.y * rect.height,
                                    )
                                }
                                val closest = corners
                                    .mapIndexed { idx, offset ->
                                        idx to hypot(startOffset.x - offset.x, startOffset.y - offset.y)
                                    }
                                    .minByOrNull { it.second }
                                activeCornerIndex = if (closest != null && closest.second <= hitRadiusPx) {
                                    closest.first
                                } else {
                                    null
                                }
                            },
                            onDragEnd = { activeCornerIndex = null },
                            onDragCancel = { activeCornerIndex = null },
                            onDrag = { change, _ ->
                                val idx = activeCornerIndex ?: return@detectDragGestures
                                change.consume()
                                val rect = computeFitRect(
                                    imgW = imageBitmap?.width ?: 768,
                                    imgH = imageBitmap?.height ?: 1024,
                                    canvasW = canvasSize.width.toFloat(),
                                    canvasH = canvasSize.height.toFloat(),
                                )
                                if (rect.width <= 1f || rect.height <= 1f) return@detectDragGestures
                                val nx = ((change.position.x - rect.left) / rect.width).coerceIn(0f, 1f)
                                val ny = ((change.position.y - rect.top) / rect.height).coerceIn(0f, 1f)
                                val updatedPt = NormPoint(nx, ny)
                                val candidate = when (idx) {
                                    0 -> workingQuad.copy(topLeft = updatedPt)
                                    1 -> workingQuad.copy(topRight = updatedPt)
                                    2 -> workingQuad.copy(bottomRight = updatedPt)
                                    else -> workingQuad.copy(bottomLeft = updatedPt)
                                }
                                if (candidate.isConvex() && candidate.area() >= 0.04f) {
                                    workingQuad = candidate
                                    onQuadChange(candidate)
                                }
                            },
                        )
                    },
            ) {
                val rect = computeFitRect(
                    imgW = imageBitmap?.width ?: 768,
                    imgH = imageBitmap?.height ?: 1024,
                    canvasW = size.width,
                    canvasH = size.height,
                )

                if (imageBitmap != null) {
                    drawImage(
                        image = imageBitmap,
                        dstOffset = IntOffset(rect.left.roundToInt(), rect.top.roundToInt()),
                        dstSize = IntSize(
                            rect.width.roundToInt().coerceAtLeast(1),
                            rect.height.roundToInt().coerceAtLeast(1),
                        ),
                    )
                } else {
                    drawRect(
                        color = vfInk.copy(alpha = 0.9f),
                        topLeft = Offset(rect.left, rect.top),
                        size = Size(rect.width, rect.height),
                    )
                }

                val corners = workingQuad.asList().map { pt ->
                    Offset(rect.left + pt.x * rect.width, rect.top + pt.y * rect.height)
                }

                val dimPath = Path().apply {
                    fillType = PathFillType.EvenOdd
                    moveTo(rect.left, rect.top)
                    lineTo(rect.left + rect.width, rect.top)
                    lineTo(rect.left + rect.width, rect.top + rect.height)
                    lineTo(rect.left, rect.top + rect.height)
                    close()
                    moveTo(corners[0].x, corners[0].y)
                    lineTo(corners[1].x, corners[1].y)
                    lineTo(corners[2].x, corners[2].y)
                    lineTo(corners[3].x, corners[3].y)
                    close()
                }
                drawPath(dimPath, color = exteriorDim)

                val edgeColor = if (activeCornerIndex != null) quadLocked else quadActive
                val quadPath = Path().apply {
                    moveTo(corners[0].x, corners[0].y)
                    lineTo(corners[1].x, corners[1].y)
                    lineTo(corners[2].x, corners[2].y)
                    lineTo(corners[3].x, corners[3].y)
                    close()
                }
                drawPath(
                    path = quadPath,
                    color = edgeColor,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Square),
                )

                val ringRadius = 12.dp.toPx()
                val dotRadius = 3.5.dp.toPx()
                corners.forEachIndexed { idx, center ->
                    val isActive = idx == activeCornerIndex
                    drawCircle(
                        color = if (isActive) quadLocked else vfBg.copy(alpha = 0.65f),
                        radius = ringRadius,
                        center = center,
                    )
                    drawCircle(
                        color = if (isActive) vfBg else edgeColor,
                        radius = ringRadius,
                        center = center,
                        style = Stroke(width = 2.dp.toPx()),
                    )
                    drawCircle(
                        color = if (isActive) vfBg else edgeColor,
                        radius = dotRadius,
                        center = center,
                    )
                }

                // 96dp zoomed corner magnifier loupe (2.2x) while dragging
                val draggingIdx = activeCornerIndex
                if (draggingIdx != null && imageBitmap != null) {
                    val loupeSizePx = 96.dp.toPx()
                    val padPx = 8.dp.toPx()
                    val placeOnRight = draggingIdx == 0 || draggingIdx == 3
                    val loupeLeft = if (placeOnRight) size.width - loupeSizePx - padPx else padPx
                    val loupeTop = padPx

                    val normPt = workingQuad.asList()[draggingIdx]
                    val zoomFactor = 2.2f
                    val srcCropW = (imageBitmap.width / zoomFactor * (loupeSizePx / rect.width.coerceAtLeast(1f)))
                        .roundToInt()
                        .coerceIn(16, imageBitmap.width)
                    val srcCropH = (imageBitmap.height / zoomFactor * (loupeSizePx / rect.height.coerceAtLeast(1f)))
                        .roundToInt()
                        .coerceIn(16, imageBitmap.height)
                    val srcLeft = (normPt.x * imageBitmap.width - srcCropW / 2f)
                        .roundToInt()
                        .coerceIn(0, (imageBitmap.width - srcCropW).coerceAtLeast(0))
                    val srcTop = (normPt.y * imageBitmap.height - srcCropH / 2f)
                        .roundToInt()
                        .coerceIn(0, (imageBitmap.height - srcCropH).coerceAtLeast(0))

                    drawRect(
                        color = vfBg,
                        topLeft = Offset(loupeLeft - 2f, loupeTop - 2f),
                        size = Size(loupeSizePx + 4f, loupeSizePx + 4f),
                    )
                    drawImage(
                        image = imageBitmap,
                        srcOffset = IntOffset(srcLeft, srcTop),
                        srcSize = IntSize(srcCropW, srcCropH),
                        dstOffset = IntOffset(loupeLeft.roundToInt(), loupeTop.roundToInt()),
                        dstSize = IntSize(loupeSizePx.roundToInt(), loupeSizePx.roundToInt()),
                    )
                    drawRect(
                        color = quadLocked,
                        topLeft = Offset(loupeLeft, loupeTop),
                        size = Size(loupeSizePx, loupeSizePx),
                        style = Stroke(width = 1.5.dp.toPx()),
                    )
                    val cx = loupeLeft + loupeSizePx / 2f
                    val cy = loupeTop + loupeSizePx / 2f
                    val crossArm = 10.dp.toPx()
                    drawLine(vfInk, Offset(cx - crossArm, cy), Offset(cx + crossArm, cy), 1.4.dp.toPx())
                    drawLine(vfInk, Offset(cx, cy - crossArm), Offset(cx, cy + crossArm), 1.4.dp.toPx())
                }
            }
        }

        // Bottom controls surface
        Surface(
            color = MaterialTheme.colorScheme.background,
            shape = MaterialTheme.shapes.extraLarge.copy(
                bottomStart = androidx.compose.foundation.shape.CornerSize(0.dp),
                bottomEnd = androidx.compose.foundation.shape.CornerSize(0.dp),
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Utility pills
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CropPillButton("Auto", Icons.Rounded.Crop, onClick = onAutoDetect, modifier = Modifier.weight(1f))
                    CropPillButton("Full", Icons.Rounded.CropFree, onClick = onResetFull, modifier = Modifier.weight(1f))
                    CropPillButton("Rotate", Icons.Rounded.RotateRight, onClick = onRotate90, modifier = Modifier.weight(1.1f))
                    CropPillButton(
                        label = "Enhance",
                        icon = Icons.Rounded.AutoFixHigh,
                        selected = softGrayscale,
                        onClick = onToggleGrayscale,
                        modifier = Modifier.weight(1.2f),
                    )
                }

                // PaddleOCR-VL-1.8 task chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PaddleVlTaskMode.entries.forEach { mode ->
                        FilterChip(
                            selected = mode == selectedTaskMode,
                            onClick = { onSelectTaskMode(mode) },
                            label = { Text(mode.label) },
                            shape = PillShape,
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }

                // Primary CTA row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onRetake,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .weight(0.85f)
                            .height(50.dp),
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = onConfirmCrop,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .weight(1.5f)
                            .height(50.dp),
                    ) {
                        Text(if (isAddingPage) "Add page" else "Scan")
                    }
                }
            }
        }
    }
}

@Composable
private fun CropPillButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        shape = PillShape,
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

private data class FitRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

private fun computeFitRect(
    imgW: Int,
    imgH: Int,
    canvasW: Float,
    canvasH: Float,
): FitRect {
    if (imgW <= 0 || imgH <= 0 || canvasW <= 0f || canvasH <= 0f) {
        return FitRect(0f, 0f, canvasW, canvasH)
    }
    val scale = min(canvasW / imgW.toFloat(), canvasH / imgH.toFloat())
    val w = imgW * scale
    val h = imgH * scale
    return FitRect(
        left = (canvasW - w) * 0.5f,
        top = (canvasH - h) * 0.5f,
        width = w,
        height = h,
    )
}

@Preview(name = "Crop — Light", showBackground = true, widthDp = 390, heightDp = 844)
@Preview(
    name = "Crop — Dark",
    showBackground = true,
    widthDp = 390,
    heightDp = 844,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun CropScreenPreview() {
    FolioScanTheme {
        CropScreen(
            sourceBitmap = null,
            quad = QuadPoints(
                topLeft = NormPoint(0.11f, 0.06f),
                topRight = NormPoint(0.92f, 0.08f),
                bottomRight = NormPoint(0.95f, 0.91f),
                bottomLeft = NormPoint(0.08f, 0.93f),
            ),
            isDetecting = false,
            softGrayscale = true,
            selectedTaskMode = PaddleVlTaskMode.AUTO,
            isAddingPage = false,
            cropRevision = 0,
            onQuadChange = {},
            onSelectTaskMode = {},
            onAutoDetect = {},
            onResetFull = {},
            onRotate90 = {},
            onToggleGrayscale = {},
            onRetake = {},
            onConfirmCrop = {},
        )
    }
}
