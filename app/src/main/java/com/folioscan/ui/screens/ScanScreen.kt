package com.folioscan.ui.screens

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.os.SystemClock
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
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
import com.folioscan.imaging.NormPoint
import com.folioscan.imaging.QuadGeometry
import com.folioscan.imaging.QuadPoints
import com.folioscan.imaging.QuadSmoother
import com.folioscan.imaging.SmoothedQuadState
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
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.roundToInt

private data class LiveQuadOverlay(
    val state: SmoothedQuadState,
    val srcWidth: Int,
    val srcHeight: Int,
)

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
    onBitmapCaptured: ((Bitmap, QuadPoints?) -> Unit)? = null,
    onOpenModels: (() -> Unit)? = null,
) {
    val isInspection = LocalInspectionMode.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }

    var cameraBindFailed by remember { mutableStateOf(false) }
    var isCapturing by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var hasFlash by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var minZoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(1f) }
    var currentZoom by remember { mutableFloatStateOf(1f) }
    var liveQuad by remember { mutableStateOf<LiveQuadOverlay?>(null) }

    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }
    val quadSmoother = remember { QuadSmoother() }
    val lastAnalysisMs = remember { AtomicLong(0L) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    val useLiveCamera = cameraModeEnabled && hasCameraPermission && !isInspection && !cameraBindFailed

    val vfBg = FolioScanTokens.colors.viewfinderBg
    val vfInk = FolioScanTokens.colors.viewfinderInk
    val vfRule = vfInk.copy(alpha = 0.28f)
    val quadActiveColor = FolioScanTokens.colors.viewfinderQuadActive
    val quadLockedColor = FolioScanTokens.colors.viewfinderQuadLocked
    val quadExteriorDim = MaterialTheme.colorScheme.scrim.copy(alpha = 0.36f)
    val sealStroke = FolioScanTokens.colors.sealContainer
    val pagePaper = if (softGrayscale) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val pageInk = MaterialTheme.colorScheme.onBackground
    val pageMuted = MaterialTheme.colorScheme.onSurfaceVariant
    val pageSurface = MaterialTheme.colorScheme.surfaceContainerLowest

    val isQuadLocked = useLiveCamera && (liveQuad?.state?.isLocked == true)
    val isStableLock = useLiveCamera && (liveQuad?.state?.isStableLock == true)

    val (statusBg, statusColor, statusText) = when {
        useLiveCamera && isQuadLocked && softGrayscale -> Triple(
            FolioScanTokens.colors.verifiedContainer,
            FolioScanTokens.colors.verifiedInk,
            "300 DPI · RECTANGLE LOCKED · STROKE SAFE",
        )
        useLiveCamera && isQuadLocked -> Triple(
            FolioScanTokens.colors.cautionContainer,
            FolioScanTokens.colors.cautionInk,
            "RECTANGLE LOCKED · COLOR MODE",
        )
        useLiveCamera -> Triple(
            vfBg,
            vfInk,
            "ALIGN PAGE · SEARCHING FOR EDGES",
        )
        softGrayscale -> Triple(
            FolioScanTokens.colors.verifiedContainer,
            FolioScanTokens.colors.verifiedInk,
            "300 DPI · QUAD LOCKED · STROKE SAFE",
        )
        else -> Triple(
            FolioScanTokens.colors.cautionContainer,
            FolioScanTokens.colors.cautionInk,
            "COLOR MODE · VERIFY BOLD WEIGHT",
        )
    }

    val zoomOptions = remember(minZoom, maxZoom) {
        buildList {
            if (minZoom <= 0.65f) add(0.6f)
            add(1f)
            if (maxZoom >= 2f) add(2f)
            if (maxZoom >= 3.5f) add(3.5f)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Darkroom viewfinder filling top edge-to-edge including status bar
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(vfBg)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top bar: Engine switcher, Soft Grayscale toggle, and Flash/Torch button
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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ViewfinderToggleChip(
                        label = if (softGrayscale) "Soft Gray" else "Color",
                        borderColor = if (softGrayscale) sealStroke else vfRule,
                        contentColor = vfInk,
                        onClick = onToggleGrayscale,
                    )
                    if (useLiveCamera && hasFlash) {
                        ViewfinderToggleChip(
                            label = if (torchEnabled) "Flash On" else "Flash",
                            borderColor = if (torchEnabled) quadLockedColor else vfRule,
                            contentColor = if (torchEnabled) quadLockedColor else vfInk,
                            onClick = {
                                val next = !torchEnabled
                                boundCamera?.cameraControl?.enableTorch(next)
                                torchEnabled = next
                            },
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Status strip
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(statusBg, MaterialTheme.shapes.small)
                    .border(
                        width = 1.dp,
                        color = if (useLiveCamera && !isQuadLocked) vfRule else statusColor,
                        shape = MaterialTheme.shapes.small,
                    )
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

            // Live CameraX preview + rectangle detector OR Proof Plate fallback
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
                            runCatching { analysisExecutor.shutdown() }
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
                                            val analysis = ImageAnalysis.Builder()
                                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                                .build()
                                                .also { useCase ->
                                                    useCase.setAnalyzer(analysisExecutor) { proxy ->
                                                        analyzeFrameForQuad(
                                                            proxy = proxy,
                                                            smoother = quadSmoother,
                                                            lastAnalysisMs = lastAnalysisMs,
                                                        ) { state, w, h ->
                                                            mainExecutor.execute {
                                                                liveQuad = LiveQuadOverlay(state, w, h)
                                                            }
                                                        }
                                                    }
                                                }
                                            provider.unbindAll()
                                            val cam = provider.bindToLifecycle(
                                                lifecycleOwner,
                                                CameraSelector.DEFAULT_BACK_CAMERA,
                                                preview,
                                                imageCapture,
                                                analysis,
                                            )
                                            boundCamera = cam
                                            hasFlash = cam.cameraInfo.hasFlashUnit()
                                            cam.cameraInfo.zoomState.observe(lifecycleOwner) { z ->
                                                if (z != null) {
                                                    minZoom = z.minZoomRatio
                                                    maxZoom = z.maxZoomRatio
                                                    currentZoom = z.zoomRatio
                                                }
                                            }
                                        }.onFailure {
                                            cameraBindFailed = true
                                        }
                                    },
                                    mainExecutor,
                                )
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )

                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .semantics {
                                contentDescription = if (isQuadLocked) {
                                    "Live camera preview with locked document rectangle"
                                } else {
                                    "Live camera preview searching for page edges"
                                }
                            },
                    ) {
                        val overlay = liveQuad
                        if (overlay != null && overlay.state.isLocked) {
                            val quad = overlay.state.quad
                            val viewW = size.width
                            val viewH = size.height
                            val p0 = mapNormalizedPointToFillCenter(quad.topLeft, overlay.srcWidth, overlay.srcHeight, viewW, viewH)
                            val p1 = mapNormalizedPointToFillCenter(quad.topRight, overlay.srcWidth, overlay.srcHeight, viewW, viewH)
                            val p2 = mapNormalizedPointToFillCenter(quad.bottomRight, overlay.srcWidth, overlay.srcHeight, viewW, viewH)
                            val p3 = mapNormalizedPointToFillCenter(quad.bottomLeft, overlay.srcWidth, overlay.srcHeight, viewW, viewH)

                            val dimPath = Path().apply {
                                fillType = PathFillType.EvenOdd
                                moveTo(0f, 0f)
                                lineTo(viewW, 0f)
                                lineTo(viewW, viewH)
                                lineTo(0f, viewH)
                                close()
                                moveTo(p0.x, p0.y)
                                lineTo(p1.x, p1.y)
                                lineTo(p2.x, p2.y)
                                lineTo(p3.x, p3.y)
                                close()
                            }
                            drawPath(dimPath, color = quadExteriorDim)

                            val borderColor = if (isStableLock) quadLockedColor else quadActiveColor
                            val quadPath = Path().apply {
                                moveTo(p0.x, p0.y)
                                lineTo(p1.x, p1.y)
                                lineTo(p2.x, p2.y)
                                lineTo(p3.x, p3.y)
                                close()
                            }
                            drawPath(
                                path = quadPath,
                                color = borderColor,
                                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Square),
                            )
                            val tick = 10.dp.toPx()
                            val tickW = 2.5.dp.toPx()
                            listOf(p0, p1, p2, p3).forEach { corner ->
                                drawLine(borderColor, Offset(corner.x - tick, corner.y), Offset(corner.x + tick, corner.y), tickW)
                                drawLine(borderColor, Offset(corner.x, corner.y - tick), Offset(corner.x, corner.y + tick), tickW)
                            }
                        } else {
                            // Subtle guide brackets while searching for page edges
                            val padX = size.width * 0.1f
                            val padY = size.height * 0.08f
                            val arm = 18.dp.toPx()
                            val w = 1.6.dp.toPx()
                            val guide = vfInk.copy(alpha = 0.55f)
                            drawLine(guide, Offset(padX, padY), Offset(padX + arm, padY), w)
                            drawLine(guide, Offset(padX, padY), Offset(padX, padY + arm), w)
                            drawLine(guide, Offset(size.width - padX, padY), Offset(size.width - padX - arm, padY), w)
                            drawLine(guide, Offset(size.width - padX, padY), Offset(size.width - padX, padY + arm), w)
                            drawLine(guide, Offset(size.width - padX, size.height - padY), Offset(size.width - padX - arm, size.height - padY), w)
                            drawLine(guide, Offset(size.width - padX, size.height - padY), Offset(size.width - padX, size.height - padY - arm), w)
                            drawLine(guide, Offset(padX, size.height - padY), Offset(padX + arm, size.height - padY), w)
                            drawLine(guide, Offset(padX, size.height - padY), Offset(padX, size.height - padY - arm), w)
                        }
                    }

                    // CameraX zoom pills (bottom center inside viewfinder)
                    if (zoomOptions.size > 1) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            zoomOptions.forEach { ratio ->
                                val selected = kotlin.math.abs(currentZoom - ratio) < 0.25f
                                val label = if (ratio % 1f == 0f) "${ratio.toInt()}x" else "${ratio}x"
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .widthIn(min = 48.dp)
                                        .background(
                                            if (selected) quadLockedColor else vfBg.copy(alpha = 0.72f),
                                            MaterialTheme.shapes.small,
                                        )
                                        .border(
                                            1.dp,
                                            if (selected) quadLockedColor else vfRule,
                                            MaterialTheme.shapes.small,
                                        )
                                        .clickable {
                                            boundCamera?.cameraControl?.setZoomRatio(ratio)
                                        }
                                        .padding(horizontal = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        style = FolioScanTokens.mono.tokenBar,
                                        color = if (selected) vfBg else vfInk,
                                        maxLines = 1,
                                    )
                                }
                            }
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
                            quadStroke = quadActiveColor,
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
                            borderColor = quadActiveColor,
                            contentColor = vfInk,
                            onClick = {
                                if (cameraBindFailed) onImportImage() else onRequestCameraPermission()
                            },
                        )
                    }
                    if (!activeModel.installed && onOpenModels != null) {
                        ViewfinderToggleChip(
                            label = "Get ${activeModel.token}",
                            borderColor = sealStroke,
                            contentColor = vfInk,
                            onClick = onOpenModels,
                        )
                    }
                }
            }
        }

        // Bottom capture controls dock on app ground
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
                // Gallery / Import Image button (48dp+ target)
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .widthIn(min = 64.dp)
                        .border(1.dp, FolioScanTokens.colors.hairline, MaterialTheme.shapes.small)
                        .clickable(onClick = if (cameraModeEnabled && !isInspection) onImportImage else onBack)
                        .semantics {
                            contentDescription = if (cameraModeEnabled && !isInspection) {
                                "Import image from gallery"
                            } else {
                                "Back to library"
                            }
                            role = Role.Button
                        }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (cameraModeEnabled && !isInspection) {
                        Text(
                            text = "IMPORT",
                            style = FolioScanTokens.mono.sealStamp,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    } else {
                        ProofBackIcon(
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(18.dp),
                        )
                    }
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
                                val lockedQuadSnapshot = liveQuad?.state?.takeIf { it.isLocked }?.quad
                                imageCapture.takePicture(
                                    mainExecutor,
                                    object : ImageCapture.OnImageCapturedCallback() {
                                        override fun onCaptureSuccess(image: ImageProxy) {
                                            val bmp = imageProxyToBitmap(image)
                                            image.close()
                                            isCapturing = false
                                            if (bmp != null) {
                                                onBitmapCaptured(bmp, lockedQuadSnapshot)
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
                            contentDescription = "Capture page and open crop adjustment"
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

/**
 * Exact `PreviewView.ScaleType.FILL_CENTER` mapping from normalized image coords `[0..1]`
 * into viewport pixel coords so the live amber quadrilateral snaps pixel-for-pixel to the page.
 */
fun mapNormalizedPointToFillCenter(
    pt: NormPoint,
    srcW: Int,
    srcH: Int,
    viewW: Float,
    viewH: Float,
): Offset {
    if (srcW <= 0 || srcH <= 0 || viewW <= 0f || viewH <= 0f) {
        return Offset(pt.x * viewW, pt.y * viewH)
    }
    val scale = max(viewW / srcW.toFloat(), viewH / srcH.toFloat())
    val drawnW = srcW * scale
    val drawnH = srcH * scale
    val offsetX = (viewW - drawnW) * 0.5f
    val offsetY = (viewH - drawnH) * 0.5f
    return Offset(offsetX + pt.x * drawnW, offsetY + pt.y * drawnH)
}

private fun analyzeFrameForQuad(
    proxy: ImageProxy,
    smoother: QuadSmoother,
    lastAnalysisMs: AtomicLong,
    onResult: (SmoothedQuadState, Int, Int) -> Unit,
) {
    try {
        val now = SystemClock.elapsedRealtime()
        val prev = lastAnalysisMs.get()
        if (now - prev < 120L || !lastAnalysisMs.compareAndSet(prev, now)) {
            return
        }

        val yPlane = proxy.planes.firstOrNull() ?: return
        val srcW = proxy.width
        val srcH = proxy.height
        val rowStride = yPlane.rowStride
        val pixelStride = yPlane.pixelStride
        val buffer = yPlane.buffer
        val rot = ((proxy.imageInfo.rotationDegrees % 360) + 360) % 360

        val longest = max(srcW, srcH).coerceAtLeast(1)
        val scale = (160f / longest.toFloat()).coerceAtMost(1f)
        val sampleW = max(16, (srcW * scale).roundToInt())
        val sampleH = max(16, (srcH * scale).roundToInt())

        val (outW, outH) = if (rot == 90 || rot == 270) sampleH to sampleW else sampleW to sampleH
        val gray = FloatArray(outW * outH)
        val cap = buffer.capacity()

        for (y in 0 until sampleH) {
            val srcY = ((y.toFloat() / sampleH) * srcH).toInt().coerceIn(0, srcH - 1)
            for (x in 0 until sampleW) {
                val srcX = ((x.toFloat() / sampleW) * srcW).toInt().coerceIn(0, srcW - 1)
                val idx = srcY * rowStride + srcX * pixelStride
                val luma = if (idx in 0 until cap) (buffer.get(idx).toInt() and 0xFF) / 255f else 0f

                val (dx, dy) = when (rot) {
                    90 -> (sampleH - 1 - y) to x
                    180 -> (sampleW - 1 - x) to (sampleH - 1 - y)
                    270 -> y to (sampleW - 1 - x)
                    else -> x to y
                }
                gray[dy * outW + dx] = luma
            }
        }

        val detection = QuadGeometry.detectQuadWithConfidence(gray, outW, outH)
        val smoothed = smoother.update(detection)
        onResult(smoothed, outW, outH)
    } catch (_: Exception) {
        // Ignore transient analyzer frame errors; keep live stream smooth.
    } finally {
        proxy.close()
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
    drawPath(quadPath, color = quadStroke, style = Stroke(width = 2.dp.toPx()))

    rotate(degrees = 2.2f, pivot = pt(155f, 186f)) {
        drawRect(pageInk.copy(alpha = 0.86f), pt(68f, 60f), Size(144f * scale, 10f * scale))
        drawRect(pageMuted.copy(alpha = 0.65f), pt(68f, 80f), Size(170f * scale, 4.5f * scale))
        drawRect(pageMuted.copy(alpha = 0.50f), pt(68f, 90f), Size(152f * scale, 4.5f * scale))
        drawRect(pageInk.copy(alpha = 0.72f), pt(68f, 100f), Size(124f * scale, 4.5f * scale))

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
