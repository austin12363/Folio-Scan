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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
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
import com.folioscan.ui.theme.FolioScanTheme
import com.folioscan.ui.theme.FolioScanTokens
import com.folioscan.ui.theme.PillShape
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private data class LiveQuadOverlay(
    val state: SmoothedQuadState,
    val srcWidth: Int,
    val srcHeight: Int,
)

@Composable
fun ScanScreen(
    softGrayscale: Boolean,
    hasCameraPermission: Boolean,
    onToggleGrayscale: () -> Unit,
    onRequestCameraPermission: () -> Unit,
    onImportImage: () -> Unit,
    onBitmapCaptured: (Bitmap, QuadPoints?) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    isAddingPage: Boolean = false,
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

    val useLiveCamera = hasCameraPermission && !isInspection && !cameraBindFailed

    val vfBg = FolioScanTokens.colors.viewfinderBg
    val vfInk = FolioScanTokens.colors.viewfinderInk
    val quadActiveColor = FolioScanTokens.colors.viewfinderQuadActive
    val quadLockedColor = FolioScanTokens.colors.viewfinderQuadLocked
    val exteriorDim = MaterialTheme.colorScheme.scrim.copy(alpha = 0.36f)
    val pillBg = vfBg.copy(alpha = 0.56f)

    val isQuadLocked = useLiveCamera && (liveQuad?.state?.isLocked == true)
    val isStableLock = useLiveCamera && (liveQuad?.state?.isStableLock == true)

    val zoomOptions = remember(minZoom, maxZoom) {
        buildList {
            if (minZoom <= 0.65f) add(0.6f)
            add(1f)
            if (maxZoom >= 2f) add(2f)
            if (maxZoom >= 3.5f) add(3.5f)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(vfBg),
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

            // Live rectangle lock overlay
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .semantics {
                        contentDescription = if (isQuadLocked) {
                            "Document rectangle locked"
                        } else {
                            "Align page within viewfinder"
                        }
                    },
            ) {
                val overlay = liveQuad
                if (overlay != null && overlay.state.isLocked) {
                    val q = overlay.state.quad
                    val p0 = mapNormalizedPointToFillCenter(q.topLeft, overlay.srcWidth, overlay.srcHeight, size.width, size.height)
                    val p1 = mapNormalizedPointToFillCenter(q.topRight, overlay.srcWidth, overlay.srcHeight, size.width, size.height)
                    val p2 = mapNormalizedPointToFillCenter(q.bottomRight, overlay.srcWidth, overlay.srcHeight, size.width, size.height)
                    val p3 = mapNormalizedPointToFillCenter(q.bottomLeft, overlay.srcWidth, overlay.srcHeight, size.width, size.height)

                    val dimPath = Path().apply {
                        fillType = PathFillType.EvenOdd
                        moveTo(0f, 0f)
                        lineTo(size.width, 0f)
                        lineTo(size.width, size.height)
                        lineTo(0f, size.height)
                        close()
                        moveTo(p0.x, p0.y)
                        lineTo(p1.x, p1.y)
                        lineTo(p2.x, p2.y)
                        lineTo(p3.x, p3.y)
                        close()
                    }
                    drawPath(dimPath, color = exteriorDim)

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
                    listOf(p0, p1, p2, p3).forEach { c ->
                        drawLine(borderColor, Offset(c.x - tick, c.y), Offset(c.x + tick, c.y), 2.5.dp.toPx())
                        drawLine(borderColor, Offset(c.x, c.y - tick), Offset(c.x, c.y + tick), 2.5.dp.toPx())
                    }
                } else {
                    val padX = size.width * 0.1f
                    val padY = size.height * 0.16f
                    val arm = 24.dp.toPx()
                    val strokeW = 2.dp.toPx()
                    val guide = vfInk.copy(alpha = 0.55f)
                    drawLine(guide, Offset(padX, padY), Offset(padX + arm, padY), strokeW)
                    drawLine(guide, Offset(padX, padY), Offset(padX, padY + arm), strokeW)
                    drawLine(guide, Offset(size.width - padX, padY), Offset(size.width - padX - arm, padY), strokeW)
                    drawLine(guide, Offset(size.width - padX, padY), Offset(size.width - padX, padY + arm), strokeW)
                    drawLine(guide, Offset(size.width - padX, size.height - padY), Offset(size.width - padX - arm, size.height - padY), strokeW)
                    drawLine(guide, Offset(size.width - padX, size.height - padY), Offset(size.width - padX, size.height - padY - arm), strokeW)
                    drawLine(guide, Offset(padX, size.height - padY), Offset(padX + arm, size.height - padY), strokeW)
                    drawLine(guide, Offset(padX, size.height - padY), Offset(padX, size.height - padY - arm), strokeW)
                }
            }
        } else {
            // Permission prompt / unavailable fallback inside clean darkroom viewfinder
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = if (cameraBindFailed) "Camera unavailable" else "Camera permission needed",
                    style = MaterialTheme.typography.titleLarge,
                    color = vfInk,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = if (cameraBindFailed) {
                        "Import a photo from your gallery to scan it."
                    } else {
                        "Allow camera access to frame documents live, or import from your gallery."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = vfInk.copy(alpha = 0.78f),
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = if (cameraBindFailed) onImportImage else onRequestCameraPermission,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(if (cameraBindFailed) "Import photo" else "Allow camera")
                }
            }
        }

        // Floating translucent top bar (Back, Status pill, Flash, Enhance)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    color = pillBg,
                    shape = CircleShape,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = vfInk,
                        )
                    }
                }

                if (isAddingPage) {
                    Surface(
                        color = pillBg,
                        shape = PillShape,
                    ) {
                        Text(
                            text = "Add page",
                            style = MaterialTheme.typography.labelMedium,
                            color = vfInk,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (useLiveCamera && hasFlash) {
                        Surface(
                            color = if (torchEnabled) quadLockedColor else pillBg,
                            shape = CircleShape,
                        ) {
                            IconButton(
                                onClick = {
                                    val next = !torchEnabled
                                    boundCamera?.cameraControl?.enableTorch(next)
                                    torchEnabled = next
                                },
                            ) {
                                Icon(
                                    imageVector = if (torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                                    contentDescription = if (torchEnabled) "Turn flash off" else "Turn flash on",
                                    tint = if (torchEnabled) vfBg else vfInk,
                                )
                            }
                        }
                    }
                    Surface(
                        color = if (softGrayscale) MaterialTheme.colorScheme.primary else pillBg,
                        shape = CircleShape,
                    ) {
                        IconButton(onClick = onToggleGrayscale) {
                            Icon(
                                imageVector = Icons.Rounded.AutoFixHigh,
                                contentDescription = if (softGrayscale) "Disable enhance" else "Enable enhance",
                                tint = if (softGrayscale) MaterialTheme.colorScheme.onPrimary else vfInk,
                            )
                        }
                    }
                }
            }

            if (useLiveCamera) {
                Surface(
                    color = if (isQuadLocked) quadLockedColor else pillBg,
                    shape = PillShape,
                ) {
                    Text(
                        text = if (isQuadLocked) "Page locked" else "Point at a document",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isQuadLocked) vfBg else vfInk,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // Right-edge zoom pills
        if (useLiveCamera && zoomOptions.size > 1) {
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                zoomOptions.forEach { ratio ->
                    val selected = abs(currentZoom - ratio) < 0.25f
                    val label = if (ratio % 1f == 0f) "${ratio.toInt()}×" else "${ratio}×"
                    Surface(
                        color = if (selected) quadLockedColor else pillBg,
                        shape = CircleShape,
                        modifier = Modifier
                            .size(48.dp)
                            .clickable { boundCamera?.cameraControl?.setZoomRatio(ratio) },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) vfBg else vfInk,
                            )
                        }
                    }
                }
            }
        }

        // Bottom capture dock (Gallery, tactile shutter, balance spacer)
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 28.dp, vertical = 22.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                color = pillBg,
                shape = CircleShape,
                modifier = Modifier.size(52.dp),
            ) {
                IconButton(onClick = onImportImage) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = "Import from gallery",
                        tint = vfInk,
                    )
                }
            }

            // Tactile circular shutter button
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .border(3.dp, vfInk, CircleShape)
                    .clickable(enabled = !isCapturing) {
                        if (useLiveCamera) {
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
                                        }
                                    }

                                    override fun onError(exception: ImageCaptureException) {
                                        isCapturing = false
                                    }
                                },
                            )
                        } else {
                            onImportImage()
                        }
                    }
                    .semantics {
                        contentDescription = "Capture page"
                        role = Role.Button
                    }
                    .padding(6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(if (isStableLock) quadLockedColor else vfInk, CircleShape),
                )
            }

            Spacer(modifier = Modifier.size(52.dp))
        }
    }
}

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
        if (now - prev < 120L || !lastAnalysisMs.compareAndSet(prev, now)) return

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
        // Ignore transient analyzer frame errors.
    } finally {
        proxy.close()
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

@Preview(name = "Scan Fallback — Light", showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun ScanScreenPreview() {
    FolioScanTheme {
        ScanScreen(
            softGrayscale = true,
            hasCameraPermission = false,
            onToggleGrayscale = {},
            onRequestCameraPermission = {},
            onImportImage = {},
            onBitmapCaptured = { _, _ -> },
            onBack = {},
        )
    }
}
