package com.folioscan.ui.screens

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview as CameraXPreview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.ByteArrayOutputStream
import com.folioscan.ui.CaptureMode
import com.folioscan.ui.FolioScanSampleData
import com.folioscan.ui.ModelInfo
import com.folioscan.ui.components.HairlineDivider
import com.folioscan.ui.components.ProofBackIcon
import com.folioscan.ui.components.ProofCameraIcon
import com.folioscan.ui.components.ProofCompareIcon
import com.folioscan.ui.components.ProofHairlineTab
import com.folioscan.ui.components.ProofPlateCanvas
import com.folioscan.ui.components.ProofPlateIconButton
import com.folioscan.ui.theme.FolioScanTheme
import com.folioscan.ui.theme.FolioScanTokens
import com.folioscan.ui.theme.SealShape

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScanScreen(
    activeModel: ModelInfo,
    softGrayscale: Boolean,
    captureMode: CaptureMode,
    onSwapModel: () -> Unit,
    onToggleGrayscale: () -> Unit,
    onSelectCaptureMode: (CaptureMode) -> Unit,
    onBack: () -> Unit,
    onCapture: () -> Unit,
    onOpenCompare: () -> Unit,
    modifier: Modifier = Modifier,
    hasCameraPermission: Boolean = false,
    cameraModeEnabled: Boolean = false,
    onRequestCameraPermission: () -> Unit = {},
    onImportImage: () -> Unit = {},
    onBitmapCaptured: ((Bitmap) -> Unit)? = null,
    onOpenModels: (() -> Unit)? = null,
) {
    val isInspection = LocalInspectionMode.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var cameraBindFailed by remember { mutableStateOf(false) }
    var isCapturing by remember { mutableStateOf(false) }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }
    val useLiveCamera = cameraModeEnabled && hasCameraPermission && !isInspection && !cameraBindFailed

    val vfBg = FolioScanTokens.colors.viewfinderBg
    val vfInk = FolioScanTokens.colors.viewfinderInk
    val vfRule = vfInk.copy(alpha = 0.24f)
    val quadStroke = FolioScanTokens.colors.sealContainer
    val pagePaper = if (softGrayscale) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val pageInk = MaterialTheme.colorScheme.onBackground
    val pageMuted = MaterialTheme.colorScheme.onSurfaceVariant
    val pageSurface = MaterialTheme.colorScheme.surfaceContainerLowest

    // Stroke-safety status strip uses paired semantic container + ink for >=7:1 contrast on viewfinder
    val (statusBg, statusColor) = if (softGrayscale) {
        FolioScanTokens.colors.verifiedContainer to FolioScanTokens.colors.verifiedInk
    } else {
        FolioScanTokens.colors.cautionContainer to FolioScanTokens.colors.cautionInk
    }
    val statusText = if (softGrayscale) {
        "300 DPI · QUAD LOCKED · STROKE SAFE"
    } else {
        "COLOR MODE · VERIFY BOLD WEIGHT"
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Darkroom viewfinder filling top edge-to-edge including status bar
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(vfBg)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Engine switcher & Soft Grayscale toggle
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ViewfinderToggleChip(
                    label = activeModel.token,
                    borderColor = vfRule,
                    contentColor = vfInk,
                    onClick = onSwapModel,
                )
                ViewfinderToggleChip(
                    label = if (softGrayscale) "Soft Grayscale" else "Original Color",
                    borderColor = if (softGrayscale) quadStroke else vfRule,
                    contentColor = vfInk,
                    onClick = onToggleGrayscale,
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Stroke-weight status indicator
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(statusBg, MaterialTheme.shapes.small)
                    .border(1.dp, statusColor, MaterialTheme.shapes.small)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = statusText,
                    style = FolioScanTokens.mono.tokenBar,
                    color = statusColor,
                    textAlign = TextAlign.Center,
                )
            }

            // Document quad overlay preview with live CameraX feed (when permitted) or Proof Plate fallback
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (useLiveCamera) {
                    DisposableEffect(lifecycleOwner, imageCapture) {
                        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
                        onDispose {
                            runCatching { cameraProviderFuture.get().unbindAll() }
                        }
                    }

                    AndroidView(
                        factory = { ctx ->
                            PreviewView(ctx).apply {
                                scaleType = PreviewView.ScaleType.FILL_CENTER
                                val future = ProcessCameraProvider.getInstance(ctx)
                                future.addListener(
                                    {
                                        runCatching {
                                            val provider = future.get()
                                            val preview = CameraXPreview.Builder().build().also {
                                                it.surfaceProvider = surfaceProvider
                                            }
                                            provider.unbindAll()
                                            provider.bindToLifecycle(
                                                lifecycleOwner,
                                                CameraSelector.DEFAULT_BACK_CAMERA,
                                                preview,
                                                imageCapture,
                                            )
                                        }.onFailure {
                                            cameraBindFailed = true
                                        }
                                    },
                                    ContextCompat.getMainExecutor(ctx),
                                )
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )

                    // Crisp '+' registration crosshairs framing live camera stream
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .semantics {
                                contentDescription = "Live camera preview with corner registration crosshairs"
                            },
                    ) {
                        val padX = size.width * 0.1f
                        val padY = size.height * 0.08f
                        val corners = listOf(
                            Offset(padX, padY),
                            Offset(size.width - padX, padY),
                            Offset(size.width - padX, size.height - padY),
                            Offset(padX, size.height - padY),
                        )
                        val arm = 14.dp.toPx()
                        val strokeW = 2.dp.toPx()
                        val quadPath = Path().apply {
                            moveTo(corners[0].x, corners[0].y)
                            lineTo(corners[1].x, corners[1].y)
                            lineTo(corners[2].x, corners[2].y)
                            lineTo(corners[3].x, corners[3].y)
                            close()
                        }
                        drawPath(quadPath, color = quadStroke.copy(alpha = 0.72f), style = Stroke(1.2.dp.toPx()))
                        corners.forEach { c ->
                            drawLine(quadStroke, Offset(c.x, c.y - arm), Offset(c.x, c.y + arm), strokeWidth = strokeW)
                            drawLine(quadStroke, Offset(c.x - arm, c.y), Offset(c.x + arm, c.y), strokeWidth = strokeW)
                        }
                    }
                } else {
                    val density = LocalDensity.current
                    val eqTextSizePx = with(density) { MaterialTheme.typography.titleMedium.fontSize.toPx() }
                    val eqPaint = remember(pageInk, eqTextSizePx) {
                        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            color = pageInk.toArgb()
                            textSize = eqTextSizePx
                            typeface = android.graphics.Typeface.create(
                                android.graphics.Typeface.SERIF,
                                android.graphics.Typeface.ITALIC,
                            )
                            textAlign = android.graphics.Paint.Align.CENTER
                        }
                    }

                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .semantics {
                                contentDescription = "Camera viewfinder framing academic page with corner registration crosshairs"
                            },
                    ) {
                        drawDocumentQuad(
                            pagePaper = pagePaper,
                            pageSurface = pageSurface,
                            pageInk = pageInk,
                            pageMuted = pageMuted,
                            quadStroke = quadStroke,
                            eqPaint = eqPaint,
                        )
                    }
                }
            }

            if (cameraModeEnabled && !isInspection) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!hasCameraPermission || cameraBindFailed) {
                        ViewfinderToggleChip(
                            label = if (cameraBindFailed) "Camera Unavailable" else "Enable Camera",
                            borderColor = quadStroke,
                            contentColor = vfInk,
                            onClick = {
                                if (cameraBindFailed) {
                                    onImportImage()
                                } else {
                                    onRequestCameraPermission()
                                }
                            },
                        )
                    }
                    ViewfinderToggleChip(
                        label = "Import Image",
                        borderColor = vfRule,
                        contentColor = vfInk,
                        onClick = onImportImage,
                    )
                    if (!activeModel.installed && onOpenModels != null) {
                        ViewfinderToggleChip(
                            label = "Get ${activeModel.token}",
                            borderColor = quadStroke,
                            contentColor = vfInk,
                            onClick = onOpenModels,
                        )
                    }
                }
            }
        }

        // Bottom capture controls on app ground
        HairlineDivider()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CaptureMode.entries.forEach { mode ->
                    ProofHairlineTab(
                        label = mode.label,
                        selected = captureMode == mode,
                        onClick = { onSelectCaptureMode(mode) },
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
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

                // Circular shutter button (68dp outer, 2dp Plate Ink ring)
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .clip(SealShape)
                        .border(2.dp, MaterialTheme.colorScheme.onBackground, SealShape)
                        .clickable(enabled = !isCapturing) {
                            if (useLiveCamera && onBitmapCaptured != null) {
                                isCapturing = true
                                imageCapture.takePicture(
                                    ContextCompat.getMainExecutor(context),
                                    object : ImageCapture.OnImageCapturedCallback() {
                                        override fun onCaptureSuccess(image: ImageProxy) {
                                            val bmp = imageProxyToBitmap(image)
                                            image.close()
                                            isCapturing = false
                                            if (bmp != null) {
                                                onBitmapCaptured(bmp)
                                            } else {
                                                onCapture()
                                            }
                                        }

                                        override fun onError(exception: ImageCaptureException) {
                                            isCapturing = false
                                            onCapture()
                                        }
                                    },
                                )
                            } else {
                                onCapture()
                            }
                        }
                        .semantics {
                            contentDescription = "Capture page and run offline extraction"
                            role = Role.Button
                        }
                        .padding(5.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.onBackground, SealShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        ProofCameraIcon(
                            tint = MaterialTheme.colorScheme.background,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                ProofPlateIconButton(
                    contentDescription = "Open split compare",
                    onClick = onOpenCompare,
                ) {
                    ProofCompareIcon(
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ViewfinderToggleChip(
    label: String,
    borderColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .border(1.dp, borderColor, MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .semantics { role = Role.Button }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            maxLines = 1,
            softWrap = false,
        )
    }
}

private fun imageProxyToBitmap(image: ImageProxy): Bitmap? = runCatching {
    val raw = when (image.format) {
        ImageFormat.JPEG -> {
            val buffer = image.planes[0].buffer
            val bytes = ByteArray(buffer.remaining())
            buffer.get(bytes)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
        ImageFormat.YUV_420_888 -> {
            val yBuffer = image.planes[0].buffer
            val uBuffer = image.planes[1].buffer
            val vBuffer = image.planes[2].buffer
            val ySize = yBuffer.remaining()
            val uSize = uBuffer.remaining()
            val vSize = vBuffer.remaining()
            val nv21 = ByteArray(ySize + uSize + vSize)
            yBuffer.get(nv21, 0, ySize)
            vBuffer.get(nv21, ySize, vSize)
            uBuffer.get(nv21, ySize + vSize, uSize)
            val yuv = YuvImage(nv21, ImageFormat.NV21, image.width, image.height, null)
            val out = ByteArrayOutputStream()
            yuv.compressToJpeg(Rect(0, 0, image.width, image.height), 92, out)
            val jpegBytes = out.toByteArray()
            BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
        }
        else -> image.toBitmap()
    } ?: return null

    val rotation = image.imageInfo.rotationDegrees
    if (rotation == 0) {
        raw
    } else {
        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true).also {
            if (it !== raw) raw.recycle()
        }
    }
}.getOrNull()

private fun DrawScope.drawDocumentQuad(
    pagePaper: Color,
    pageSurface: Color,
    pageInk: Color,
    pageMuted: Color,
    quadStroke: Color,
    eqPaint: android.graphics.Paint,
) {
    val sx = size.width / 320f
    val sy = size.height / 380f
    val scale = minOf(sx, sy)
    val ox = (size.width - 320f * scale) / 2f
    val oy = (size.height - 380f * scale) / 2f

    fun pt(x: Float, y: Float) = Offset(ox + x * scale, oy + y * scale)

    val tl = pt(48f, 30f)
    val tr = pt(278f, 44f)
    val br = pt(260f, 340f)
    val bl = pt(32f, 324f)

    val quadPath = Path().apply {
        moveTo(tl.x, tl.y)
        lineTo(tr.x, tr.y)
        lineTo(br.x, br.y)
        lineTo(bl.x, bl.y)
        close()
    }
    drawPath(quadPath, color = pagePaper)
    drawPath(quadPath, color = quadStroke, style = Stroke(width = 1.5.dp.toPx()))

    // Slightly skewed academic page skeleton lines
    rotate(degrees = 2.2f, pivot = pt(155f, 186f)) {
        drawRect(pageInk.copy(alpha = 0.86f), pt(68f, 60f), Size(144f * scale, 10f * scale))
        drawRect(pageMuted.copy(alpha = 0.65f), pt(68f, 80f), Size(170f * scale, 4.5f * scale))
        drawRect(pageMuted.copy(alpha = 0.50f), pt(68f, 90f), Size(152f * scale, 4.5f * scale))
        drawRect(pageInk.copy(alpha = 0.72f), pt(68f, 100f), Size(124f * scale, 4.5f * scale))

        // Table grid wireframe
        drawRect(
            pageInk.copy(alpha = 0.65f),
            pt(68f, 124f),
            Size(170f * scale, 84f * scale),
            style = Stroke(1.2.dp.toPx()),
        )
        drawLine(pageInk.copy(alpha = 0.55f), pt(68f, 146f), pt(238f, 146f), 1.dp.toPx())
        drawLine(pageMuted.copy(alpha = 0.5f), pt(68f, 168f), pt(238f, 168f), 0.9.dp.toPx())
        drawLine(pageMuted.copy(alpha = 0.5f), pt(68f, 188f), pt(238f, 188f), 0.9.dp.toPx())
        drawLine(pageMuted.copy(alpha = 0.5f), pt(122f, 124f), pt(122f, 208f), 0.9.dp.toPx())
        drawLine(pageMuted.copy(alpha = 0.5f), pt(182f, 146f), pt(182f, 208f), 0.9.dp.toPx())

        // Equation callout box
        drawRect(pageSurface.copy(alpha = 0.88f), pt(68f, 230f), Size(170f * scale, 44f * scale))
        drawRect(
            pageMuted.copy(alpha = 0.85f),
            pt(68f, 230f),
            Size(170f * scale, 44f * scale),
            style = Stroke(1.dp.toPx()),
        )
        val eqCenter = pt(153f, 258f)
        drawContext.canvas.nativeCanvas.drawText("∫ e⁻ˣ² dx = √π", eqCenter.x, eqCenter.y, eqPaint)

        drawRect(pageMuted.copy(alpha = 0.45f), pt(68f, 290f), Size(150f * scale, 4.5f * scale))
    }

    // Crisp '+' registration crosshairs on all 4 detected corners
    val arm = 12f * scale
    val strokeW = 2.dp.toPx()
    listOf(tl, tr, br, bl).forEach { c ->
        drawLine(quadStroke, Offset(c.x, c.y - arm), Offset(c.x, c.y + arm), strokeWidth = strokeW)
        drawLine(quadStroke, Offset(c.x - arm, c.y), Offset(c.x + arm, c.y), strokeWidth = strokeW)
    }
}

@Preview(name = "Scan — Light", showBackground = true, widthDp = 390, heightDp = 768)
@Preview(
    name = "Scan — Dark",
    showBackground = true,
    widthDp = 390,
    heightDp = 768,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun ScanScreenPreview() {
    FolioScanTheme {
        ProofPlateCanvas(modifier = Modifier.fillMaxSize()) {
            ScanScreen(
                activeModel = FolioScanSampleData.models.first(),
                softGrayscale = true,
                captureMode = CaptureMode.SINGLE,
                onSwapModel = {},
                onToggleGrayscale = {},
                onSelectCaptureMode = {},
                onBack = {},
                onCapture = {},
                onOpenCompare = {},
            )
        }
    }
}
