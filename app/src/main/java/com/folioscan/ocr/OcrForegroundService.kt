package com.folioscan.ocr

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.folioscan.data.ScanRepository
import com.folioscan.data.db.ScanDocumentEntity
import com.folioscan.data.db.ScanRegionEntity
import com.folioscan.data.models.ModelCatalog
import com.folioscan.data.models.ModelDownloadManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Isolated `:ocr` foreground service that executes two-stage on-device OCR without blocking or
 * OOM-crashing the UI process on 8 GB RAM Android phones.
 *
 * Registered in `AndroidManifest.xml` with `android:process=":ocr"` and
 * `android:foregroundServiceType="dataSync"`.
 */
class OcrForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var activeJob: Job? = null
    private var activePipeline: TwoStageOcrPipeline? = null

    private lateinit var notificationManager: NotificationManager
    private lateinit var scanRepository: ScanRepository
    private lateinit var downloadManager: ModelDownloadManager

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        scanRepository = ScanRepository(applicationContext)
        downloadManager = ModelDownloadManager(applicationContext)
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL_OCR -> {
                activePipeline?.cancel()
                activeJob?.cancel()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RUN_OCR -> {
                val docId = intent.getStringExtra(EXTRA_DOCUMENT_ID)
                val imagePath = intent.getStringExtra(EXTRA_IMAGE_PATH)
                if (docId.isNullOrBlank() || imagePath.isNullOrBlank()) {
                    broadcastFailure(
                        docId ?: "",
                        "Missing documentId or imagePath for OCR run",
                    )
                    stopSelf()
                    return START_NOT_STICKY
                }
                val modelId = intent.getStringExtra(EXTRA_MODEL_ID) ?: ModelCatalog.MODEL_ID_PP_OCR_V5
                val useVulkan = intent.getBooleanExtra(EXTRA_USE_VULKAN, true)
                val maxCropRes = intent.getIntExtra(EXTRA_MAX_CROP_RES, 1600)
                val softGrayscale = intent.getBooleanExtra(EXTRA_SOFT_GRAYSCALE, true)
                val dpi = intent.getIntExtra(EXTRA_DPI, 300)

                startForegroundCompat(
                    buildNotification(
                        title = "FolioScan :ocr preparing plate",
                        text = "Loading offline layout segmenter…",
                        progressPercent = 0,
                        indeterminate = true,
                    ),
                )

                activeJob?.cancel()
                activeJob = serviceScope.launch {
                    runPipeline(
                        documentId = docId,
                        imagePath = imagePath,
                        options = OcrRunOptions(
                            documentId = docId,
                            modelId = modelId,
                            useVulkan = useVulkan,
                            maxCropResolutionPx = maxCropRes,
                            softGrayscale = softGrayscale,
                            dpi = dpi,
                            saveRegionCrops = true,
                        ),
                    )
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        activePipeline?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private suspend fun runPipeline(
        documentId: String,
        imagePath: String,
        options: OcrRunOptions,
    ) {
        val pipeline = TwoStageOcrPipeline(
            modelDownloadManager = downloadManager,
            scanRepository = scanRepository,
        )
        activePipeline = pipeline

        try {
            val bitmap = BitmapFactory.decodeFile(imagePath)
                ?: throw IllegalStateException("Unable to decode scan bitmap at $imagePath")

            val result = pipeline.run(bitmap, options) { progress ->
                val pct = (progress.progressFraction * 100f).toInt().coerceIn(0, 100)
                notificationManager.notify(
                    NOTIFICATION_ID,
                    buildNotification(
                        title = "FolioScan · ${progress.engineToken}",
                        text = progress.message,
                        progressPercent = pct,
                        indeterminate = progress.stage == OcrStage.PREPROCESSING,
                    ),
                )
                broadcastProgress(documentId, progress)
            }
            bitmap.recycle()

            persistResult(documentId, imagePath, result)
            broadcastComplete(documentId, result)
        } catch (_: CancellationException) {
            broadcastFailure(documentId, "OCR cancelled")
        } catch (error: Exception) {
            broadcastFailure(documentId, error.message ?: "OCR failed unexpectedly")
        } finally {
            activePipeline = null
            stopForegroundCompat()
            stopSelf()
        }
    }

    private suspend fun persistResult(
        documentId: String,
        sourceImagePath: String,
        result: OcrResult,
    ) {
        val existing = scanRepository.getDocumentById(documentId)
        val regionEntities = result.regions.map { region ->
            ScanRegionEntity(
                documentId = documentId,
                regionIndex = region.index,
                code = region.code,
                label = region.label,
                type = region.type.name,
                normLeft = region.rect.left,
                normTop = region.rect.top,
                normRight = region.rect.right,
                normBottom = region.rect.bottom,
                rawText = region.rawText,
                confidence = region.confidence,
                verified = region.verified,
                cropImagePath = region.cropImagePath,
            )
        }
        val allVerified = regionEntities.isNotEmpty() && regionEntities.all { it.verified }
        if (existing != null) {
            scanRepository.updateExtractedRegions(
                documentId = documentId,
                regions = regionEntities,
                rawMarkdown = result.rawMarkdown,
                modelToken = result.modelToken,
                dpi = result.dpi,
                isVerifiedPass = allVerified,
            )
        } else {
            val now = System.currentTimeMillis()
            val hasTable = regionEntities.any { it.type == OcrRegionType.TABLE.name }
            val hasEq = regionEntities.any { it.type == OcrRegionType.EQUATION.name }
            val cats = buildSet {
                add("All")
                if (hasTable) add("Tables")
                if (hasEq) add("LaTeX")
                if (allVerified) add("Verified")
            }
            val eqCount = regionEntities.count { it.type == OcrRegionType.EQUATION.name }
            val plate = scanRepository.nextPlateLabel()
            val doc = ScanDocumentEntity(
                id = documentId,
                plateLabel = plate,
                title = "Scanned Plate $plate",
                pageCount = 1,
                metaSummary = "${regionEntities.size} REG · $eqCount EQ · ${result.dpi} DPI",
                categoriesCsv = ScanDocumentEntity.encodeCategories(cats),
                thumbKind = when {
                    hasTable && hasEq -> "MIXED"
                    hasTable -> "TABLE"
                    else -> "MATH"
                },
                isVerifiedPass = allVerified,
                sourceImagePath = sourceImagePath,
                processedImagePath = result.processedImagePath,
                modelToken = result.modelToken,
                dpi = result.dpi,
                rawMarkdown = result.rawMarkdown,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            )
            scanRepository.saveScannedPlate(doc, regionEntities)
        }
    }

    private fun broadcastProgress(documentId: String, progress: OcrProgress) {
        val intent = Intent(ACTION_OCR_PROGRESS).apply {
            setPackage(packageName)
            putExtra(EXTRA_DOCUMENT_ID, documentId)
            putExtra(EXTRA_STAGE, progress.stage.name)
            putExtra(EXTRA_REGION_INDEX, progress.currentRegionIndex)
            putExtra(EXTRA_REGION_TOTAL, progress.totalRegions)
            putExtra(EXTRA_ACTIVE_LABEL, progress.activeLabel)
            putExtra(EXTRA_PROGRESS_FRACTION, progress.progressFraction)
            putExtra(EXTRA_MESSAGE, progress.message)
            putExtra(EXTRA_ENGINE_TOKEN, progress.engineToken)
            putExtra(EXTRA_STATUS, progress.status.name)
        }
        sendBroadcast(intent)
    }

    private fun broadcastComplete(documentId: String, result: OcrResult) {
        val intent = Intent(ACTION_OCR_COMPLETE).apply {
            setPackage(packageName)
            putExtra(EXTRA_DOCUMENT_ID, documentId)
            putExtra(EXTRA_ENGINE_TOKEN, result.modelToken)
            putExtra(EXTRA_STATUS, result.status.name)
            putExtra(EXTRA_MESSAGE, result.statusMessage)
            putExtra(EXTRA_USED_NATIVE, result.usedNativeInference)
        }
        sendBroadcast(intent)
    }

    private fun broadcastFailure(documentId: String, reason: String) {
        val intent = Intent(ACTION_OCR_FAILED).apply {
            setPackage(packageName)
            putExtra(EXTRA_DOCUMENT_ID, documentId)
            putExtra(EXTRA_MESSAGE, reason)
        }
        sendBroadcast(intent)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Offline OCR Processing",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Progress updates for local :ocr Vision-Language inference"
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(
        title: String,
        text: String,
        progressPercent: Int,
        indeterminate: Boolean,
    ): Notification {
        val cancelIntent = Intent(this, OcrForegroundService::class.java).apply {
            action = ACTION_CANCEL_OCR
        }
        val cancelPendingIntent = PendingIntent.getService(
            this,
            0,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_crop)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progressPercent, indeterminate)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelPendingIntent)
            .build()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    companion object {
        const val CHANNEL_ID = "folioscan_ocr_channel"
        const val NOTIFICATION_ID = 4102

        const val ACTION_RUN_OCR = "com.folioscan.ocr.ACTION_RUN_OCR"
        const val ACTION_CANCEL_OCR = "com.folioscan.ocr.ACTION_CANCEL_OCR"

        const val ACTION_OCR_PROGRESS = "com.folioscan.ocr.ACTION_OCR_PROGRESS"
        const val ACTION_OCR_COMPLETE = "com.folioscan.ocr.ACTION_OCR_COMPLETE"
        const val ACTION_OCR_FAILED = "com.folioscan.ocr.ACTION_OCR_FAILED"

        const val EXTRA_DOCUMENT_ID = "extra_document_id"
        const val EXTRA_IMAGE_PATH = "extra_image_path"
        const val EXTRA_MODEL_ID = "extra_model_id"
        const val EXTRA_USE_VULKAN = "extra_use_vulkan"
        const val EXTRA_MAX_CROP_RES = "extra_max_crop_res"
        const val EXTRA_SOFT_GRAYSCALE = "extra_soft_grayscale"
        const val EXTRA_DPI = "extra_dpi"

        const val EXTRA_STAGE = "extra_stage"
        const val EXTRA_REGION_INDEX = "extra_region_index"
        const val EXTRA_REGION_TOTAL = "extra_region_total"
        const val EXTRA_ACTIVE_LABEL = "extra_active_label"
        const val EXTRA_PROGRESS_FRACTION = "extra_progress_fraction"
        const val EXTRA_MESSAGE = "extra_message"
        const val EXTRA_ENGINE_TOKEN = "extra_engine_token"
        const val EXTRA_STATUS = "extra_status"
        const val EXTRA_USED_NATIVE = "extra_used_native"

        fun startOcr(
            context: Context,
            documentId: String,
            imagePath: String,
            modelId: String = ModelCatalog.MODEL_ID_PP_OCR_V5,
            useVulkan: Boolean = true,
            maxCropResolutionPx: Int = 1600,
            softGrayscale: Boolean = true,
            dpi: Int = 300,
        ) {
            val intent = Intent(context, OcrForegroundService::class.java).apply {
                action = ACTION_RUN_OCR
                putExtra(EXTRA_DOCUMENT_ID, documentId)
                putExtra(EXTRA_IMAGE_PATH, imagePath)
                putExtra(EXTRA_MODEL_ID, modelId)
                putExtra(EXTRA_USE_VULKAN, useVulkan)
                putExtra(EXTRA_MAX_CROP_RES, maxCropResolutionPx)
                putExtra(EXTRA_SOFT_GRAYSCALE, softGrayscale)
                putExtra(EXTRA_DPI, dpi)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun cancelOcr(context: Context) {
            val intent = Intent(context, OcrForegroundService::class.java).apply {
                action = ACTION_CANCEL_OCR
            }
            context.startService(intent)
        }
    }
}
