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
import com.folioscan.imaging.DocumentPreprocessor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Isolated `:ocr` foreground service running a **true FIFO background queue** for
 * `PaddleOCR-VL-1.8 + PP-DocLayoutV4`.
 *
 * Updates Room directly on every region so main-process Compose Flows update automatically via
 * `enableMultiInstanceInvalidation()`. Posts a persistent low-importance progress notification
 * while working, plus a separate high-importance tap-to-open completion notification.
 */
class OcrForegroundService : Service() {

    private sealed class ServiceJob(val documentId: String) {
        class ScanPage(
            documentId: String,
            val imagePath: String,
            val options: OcrRunOptions,
            val mergeMultiPage: Boolean,
        ) : ServiceJob(documentId)

        class RerunRegion(
            documentId: String,
            val regionIndex: Int,
            val imagePath: String,
            val taskMode: PaddleVlTaskMode,
            val options: OcrRunOptions,
        ) : ServiceJob(documentId)
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val jobQueue = Channel<ServiceJob>(capacity = Channel.UNLIMITED)
    private val pendingJobCount = java.util.concurrent.atomic.AtomicInteger(0)
    private val cancelledDocIds = ConcurrentHashMap.newKeySet<String>()

    private var workerLoopJob: Job? = null
    @Volatile
    private var activeDocumentId: String? = null
    @Volatile
    private var activePipeline: TwoStageOcrPipeline? = null

    private lateinit var notificationManager: NotificationManager
    private lateinit var scanRepository: ScanRepository
    private lateinit var downloadManager: ModelDownloadManager
    private val preprocessor = DocumentPreprocessor()

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        scanRepository = ScanRepository(applicationContext)
        downloadManager = ModelDownloadManager(applicationContext)
        createNotificationChannels()
        startWorkerLoop()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_ENQUEUE_SCAN, ACTION_RUN_OCR -> {
                val docId = intent.getStringExtra(EXTRA_DOCUMENT_ID).orEmpty()
                val imagePath = intent.getStringExtra(EXTRA_IMAGE_PATH).orEmpty()
                if (docId.isBlank() || imagePath.isBlank()) return START_NOT_STICKY

                cancelledDocIds.remove(docId)
                val taskMode = PaddleVlTaskMode.fromName(intent.getStringExtra(EXTRA_TASK_MODE))
                val appendToDocId = intent.getStringExtra(EXTRA_APPEND_TO_DOC_ID)
                val targetDocId = appendToDocId?.takeIf { it.isNotBlank() } ?: docId

                val options = OcrRunOptions(
                    documentId = targetDocId,
                    modelId = ModelCatalog.MODEL_ID_PADDLE_VL_1_8,
                    maxCropResolutionPx = intent.getIntExtra(EXTRA_MAX_CROP_RES, 1600),
                    softGrayscale = intent.getBooleanExtra(EXTRA_SOFT_GRAYSCALE, true),
                    dpi = intent.getIntExtra(EXTRA_DPI, 300),
                    nThreads = resolveThreads(intent.getIntExtra(EXTRA_CPU_THREADS, 0)),
                    saveRegionCrops = true,
                    taskMode = taskMode,
                    recognizeCharts = intent.getBooleanExtra(EXTRA_RECOGNIZE_CHARTS, true),
                    recognizeSeals = intent.getBooleanExtra(EXTRA_RECOGNIZE_SEALS, true),
                    pageIndex = intent.getIntExtra(EXTRA_PAGE_INDEX, 0),
                    appendToDocumentId = appendToDocId,
                )
                val mergeMultiPage = intent.getBooleanExtra(EXTRA_MERGE_MULTI_PAGE, true)

                startForegroundCompat(
                    buildProgressNotification(
                        title = "FolioScan scanning in background",
                        text = "Queued · ${taskMode.label}",
                        progressPercent = 0,
                        indeterminate = true,
                        documentId = targetDocId,
                    ),
                )

                if (jobQueue.trySend(
                        ServiceJob.ScanPage(
                            documentId = targetDocId,
                            imagePath = imagePath,
                            options = options,
                            mergeMultiPage = mergeMultiPage,
                        ),
                    ).isSuccess
                ) {
                    pendingJobCount.incrementAndGet()
                }
            }

            ACTION_RERUN_REGION -> {
                val docId = intent.getStringExtra(EXTRA_DOCUMENT_ID).orEmpty()
                val imagePath = intent.getStringExtra(EXTRA_IMAGE_PATH).orEmpty()
                val regionIndex = intent.getIntExtra(EXTRA_REGION_INDEX, -1)
                if (docId.isBlank() || imagePath.isBlank() || regionIndex < 0) return START_NOT_STICKY

                cancelledDocIds.remove(docId)
                val taskMode = PaddleVlTaskMode.fromName(intent.getStringExtra(EXTRA_TASK_MODE))
                val options = OcrRunOptions(
                    documentId = docId,
                    modelId = ModelCatalog.MODEL_ID_PADDLE_VL_1_8,
                    maxCropResolutionPx = intent.getIntExtra(EXTRA_MAX_CROP_RES, 1600),
                    softGrayscale = false,
                    nThreads = resolveThreads(intent.getIntExtra(EXTRA_CPU_THREADS, 0)),
                    taskMode = taskMode,
                )

                startForegroundCompat(
                    buildProgressNotification(
                        title = "Re-running region (${taskMode.label})",
                        text = "Processing with PaddleOCR-VL-1.8…",
                        progressPercent = 25,
                        indeterminate = true,
                        documentId = docId,
                    ),
                )

                if (jobQueue.trySend(
                        ServiceJob.RerunRegion(
                            documentId = docId,
                            regionIndex = regionIndex,
                            imagePath = imagePath,
                            taskMode = taskMode,
                            options = options,
                        ),
                    ).isSuccess
                ) {
                    pendingJobCount.incrementAndGet()
                }
            }

            ACTION_CANCEL_DOC -> {
                val docId = intent.getStringExtra(EXTRA_DOCUMENT_ID).orEmpty()
                if (docId.isNotBlank()) {
                    cancelledDocIds.add(docId)
                    if (activeDocumentId == docId) {
                        activePipeline?.cancel()
                    }
                    serviceScope.launch {
                        scanRepository.markDocumentFailed(docId, "Cancelled by user")
                    }
                }
            }

            ACTION_CANCEL_ALL, ACTION_CANCEL_OCR -> {
                activeDocumentId?.let { cancelledDocIds.add(it) }
                activePipeline?.cancel()
                while (jobQueue.tryReceive().isSuccess) {
                    pendingJobCount.decrementAndGet()
                }
                pendingJobCount.set(0)
                stopForegroundCompat()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        activePipeline?.cancel()
        workerLoopJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startWorkerLoop() {
        workerLoopJob = serviceScope.launch {
            for (job in jobQueue) {
                if (cancelledDocIds.contains(job.documentId)) {
                    cancelledDocIds.remove(job.documentId)
                    if (pendingJobCount.decrementAndGet() <= 0) {
                        pendingJobCount.set(0)
                        stopForegroundCompat()
                        stopSelf()
                        break
                    }
                    continue
                }
                activeDocumentId = job.documentId
                try {
                    when (job) {
                        is ServiceJob.ScanPage -> executeScanPage(job)
                        is ServiceJob.RerunRegion -> executeRerunRegion(job)
                    }
                } catch (_: CancellationException) {
                    scanRepository.markDocumentFailed(job.documentId, "Cancelled")
                } catch (error: Exception) {
                    scanRepository.markDocumentFailed(
                        job.documentId,
                        error.message ?: "Scan failed",
                    )
                    broadcastFailure(job.documentId, error.message ?: "Scan failed")
                } finally {
                    activePipeline = null
                    activeDocumentId = null
                    cancelledDocIds.remove(job.documentId)
                }

                if (pendingJobCount.decrementAndGet() <= 0) {
                    pendingJobCount.set(0)
                    stopForegroundCompat()
                    stopSelf()
                    break
                }
            }
        }
    }

    private suspend fun executeScanPage(job: ServiceJob.ScanPage) {
        val docId = job.documentId
        val pipeline = TwoStageOcrPipeline(
            modelDownloadManager = downloadManager,
            preprocessor = preprocessor,
            scanRepository = scanRepository,
        )
        activePipeline = pipeline

        scanRepository.updateProcessingProgress(
            documentId = docId,
            status = ScanDocumentEntity.STATUS_PROCESSING,
            progressPercent = 4,
            progressMessage = "Starting PaddleOCR-VL-1.8…",
        )

        val bitmap = BitmapFactory.decodeFile(job.imagePath)
            ?: throw IllegalStateException("Unable to decode image at ${job.imagePath}")

        val result = try {
            pipeline.run(bitmap, job.options) { progress ->
                val pct = (progress.progressFraction * 100f).toInt().coerceIn(0, 100)
                notificationManager.notify(
                    NOTIFICATION_ID_PROGRESS,
                    buildProgressNotification(
                        title = "FolioScan · ${progress.engineToken}",
                        text = progress.message,
                        progressPercent = pct,
                        indeterminate = progress.stage == OcrStage.PREPROCESSING,
                        documentId = docId,
                    ),
                )
                serviceScope.launch {
                    scanRepository.updateProcessingProgress(
                        documentId = docId,
                        status = ScanDocumentEntity.STATUS_PROCESSING,
                        progressPercent = pct,
                        progressMessage = progress.message,
                    )
                }
                broadcastProgress(docId, progress)
            }
        } finally {
            bitmap.recycle()
        }

        if (cancelledDocIds.contains(docId)) {
            throw CancellationException("Cancelled")
        }

        if (!job.options.appendToDocumentId.isNullOrBlank()) {
            scanRepository.appendPageRegionsAndReconstruct(
                documentId = docId,
                newPageRegions = result.regions,
                newPageImagePath = result.processedImagePath ?: job.imagePath,
                modelToken = result.modelToken,
                dpi = result.dpi,
                mergeMultiPage = job.mergeMultiPage,
                statusMessage = result.statusMessage,
            )
        } else {
            val entities = result.regions.map { r ->
                ScanRegionEntity(
                    documentId = docId,
                    regionIndex = r.index,
                    code = r.code,
                    label = r.label,
                    type = r.type.name,
                    normLeft = r.rect.left,
                    normTop = r.rect.top,
                    normRight = r.rect.right,
                    normBottom = r.rect.bottom,
                    rawText = r.rawText,
                    confidence = r.confidence,
                    verified = r.verified,
                    cropImagePath = r.cropImagePath,
                    pageIndex = r.pageIndex,
                    taskMode = r.taskMode.name,
                )
            }
            scanRepository.completeDocumentWithRegions(
                documentId = docId,
                regions = entities,
                rawMarkdown = result.rawMarkdown,
                modelToken = result.modelToken,
                dpi = result.dpi,
                processedImagePath = result.processedImagePath,
                suggestedTitle = result.suggestedTitle,
                statusMessage = result.statusMessage,
            )
        }

        val finalTitle = scanRepository.getDocumentById(docId)?.title ?: "Document ready"
        postCompletionNotification(
            documentId = docId,
            title = finalTitle,
            message = result.statusMessage,
        )
        broadcastComplete(docId, result)
    }

    private suspend fun executeRerunRegion(job: ServiceJob.RerunRegion) {
        val pipeline = TwoStageOcrPipeline(
            modelDownloadManager = downloadManager,
            preprocessor = preprocessor,
            scanRepository = scanRepository,
        )
        activePipeline = pipeline

        val crop = BitmapFactory.decodeFile(job.imagePath)
            ?: throw IllegalStateException("Unable to decode region crop at ${job.imagePath}")

        val (newText, usedNative) = try {
            pipeline.reRunSingleRegion(crop, job.taskMode, job.options)
        } finally {
            crop.recycle()
        }

        scanRepository.updateSingleRegionResult(
            documentId = job.documentId,
            regionIndex = job.regionIndex,
            newRawText = newText,
            taskMode = job.taskMode.name,
            verified = usedNative,
        )

        postCompletionNotification(
            documentId = job.documentId,
            title = "Region updated (${job.taskMode.label})",
            message = if (usedNative) "Tap to review updated text" else newText,
        )
    }

    private fun resolveThreads(requested: Int): Int =
        if (requested <= 0) Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
        else requested.coerceIn(1, 8)

    private fun broadcastProgress(documentId: String, progress: OcrProgress) {
        sendBroadcast(
            Intent(ACTION_OCR_PROGRESS).apply {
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
            },
        )
    }

    private fun broadcastComplete(documentId: String, result: OcrResult) {
        sendBroadcast(
            Intent(ACTION_OCR_COMPLETE).apply {
                setPackage(packageName)
                putExtra(EXTRA_DOCUMENT_ID, documentId)
                putExtra(EXTRA_ENGINE_TOKEN, result.modelToken)
                putExtra(EXTRA_STATUS, result.status.name)
                putExtra(EXTRA_MESSAGE, result.statusMessage)
                putExtra(EXTRA_USED_NATIVE, result.usedNativeInference)
            },
        )
    }

    private fun broadcastFailure(documentId: String, reason: String) {
        sendBroadcast(
            Intent(ACTION_OCR_FAILED).apply {
                setPackage(packageName)
                putExtra(EXTRA_DOCUMENT_ID, documentId)
                putExtra(EXTRA_MESSAGE, reason)
            },
        )
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val progressChannel = NotificationChannel(
                CHANNEL_ID,
                "Scanning progress",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Ongoing background PaddleOCR-VL-1.8 scanning progress"
                setShowBadge(false)
            }
            val completeChannel = NotificationChannel(
                CHANNEL_COMPLETE_ID,
                "Scan complete",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Alerts when a background document scan finishes"
            }
            notificationManager.createNotificationChannel(progressChannel)
            notificationManager.createNotificationChannel(completeChannel)
        }
    }

    private fun buildProgressNotification(
        title: String,
        text: String,
        progressPercent: Int,
        indeterminate: Boolean,
        documentId: String,
    ): Notification {
        val cancelIntent = Intent(this, OcrForegroundService::class.java).apply {
            action = ACTION_CANCEL_DOC
            putExtra(EXTRA_DOCUMENT_ID, documentId)
        }
        val cancelPendingIntent = PendingIntent.getService(
            this,
            documentId.hashCode(),
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val openIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_DOCUMENT_ID, documentId)
        }
        val openPendingIntent = openIntent?.let {
            PendingIntent.getActivity(
                this,
                documentId.hashCode(),
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_crop)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progressPercent, indeterminate)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openPendingIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelPendingIntent)
            .build()
    }

    private fun postCompletionNotification(
        documentId: String,
        title: String,
        message: String,
    ) {
        val openIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_DOCUMENT_ID, documentId)
        }
        val openPendingIntent = openIntent?.let {
            PendingIntent.getActivity(
                this,
                documentId.hashCode() + 17,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        val notification = NotificationCompat.Builder(this, CHANNEL_COMPLETE_ID)
            .setSmallIcon(android.R.drawable.ic_menu_agenda)
            .setContentTitle(title)
            .setContentText(message)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openPendingIntent)
            .build()

        notificationManager.notify(NOTIFICATION_ID_COMPLETE_BASE + (documentId.hashCode() and 0x0FFF), notification)
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID_PROGRESS,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID_PROGRESS, notification)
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
        const val CHANNEL_COMPLETE_ID = "folioscan_complete"
        const val NOTIFICATION_ID_PROGRESS = 4102
        const val NOTIFICATION_ID_COMPLETE_BASE = 5000

        const val ACTION_ENQUEUE_SCAN = "com.folioscan.ocr.ACTION_ENQUEUE_SCAN"
        const val ACTION_RERUN_REGION = "com.folioscan.ocr.ACTION_RERUN_REGION"
        const val ACTION_CANCEL_DOC = "com.folioscan.ocr.ACTION_CANCEL_DOC"
        const val ACTION_CANCEL_ALL = "com.folioscan.ocr.ACTION_CANCEL_ALL"

        // Legacy aliases retained for compatibility.
        const val ACTION_RUN_OCR = ACTION_ENQUEUE_SCAN
        const val ACTION_CANCEL_OCR = ACTION_CANCEL_ALL

        const val ACTION_OCR_PROGRESS = "com.folioscan.ocr.ACTION_OCR_PROGRESS"
        const val ACTION_OCR_COMPLETE = "com.folioscan.ocr.ACTION_OCR_COMPLETE"
        const val ACTION_OCR_FAILED = "com.folioscan.ocr.ACTION_OCR_FAILED"

        const val EXTRA_DOCUMENT_ID = "extra_document_id"
        const val EXTRA_OPEN_DOCUMENT_ID = "extra_open_document_id"
        const val EXTRA_IMAGE_PATH = "extra_image_path"
        const val EXTRA_MODEL_ID = "extra_model_id"
        const val EXTRA_TASK_MODE = "extra_task_mode"
        const val EXTRA_APPEND_TO_DOC_ID = "extra_append_to_doc_id"
        const val EXTRA_PAGE_INDEX = "extra_page_index"
        const val EXTRA_MAX_CROP_RES = "extra_max_crop_res"
        const val EXTRA_SOFT_GRAYSCALE = "extra_soft_grayscale"
        const val EXTRA_RECOGNIZE_CHARTS = "extra_recognize_charts"
        const val EXTRA_RECOGNIZE_SEALS = "extra_recognize_seals"
        const val EXTRA_MERGE_MULTI_PAGE = "extra_merge_multi_page"
        const val EXTRA_CPU_THREADS = "extra_cpu_threads"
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

        fun enqueueScan(
            context: Context,
            documentId: String,
            imagePath: String,
            taskMode: PaddleVlTaskMode = PaddleVlTaskMode.AUTO,
            maxCropResolutionPx: Int = 1600,
            softGrayscale: Boolean = true,
            recognizeCharts: Boolean = true,
            recognizeSeals: Boolean = true,
            mergeMultiPage: Boolean = true,
            cpuThreads: Int = 0,
            pageIndex: Int = 0,
            appendToDocumentId: String? = null,
            dpi: Int = 300,
        ) {
            val intent = Intent(context, OcrForegroundService::class.java).apply {
                action = ACTION_ENQUEUE_SCAN
                putExtra(EXTRA_DOCUMENT_ID, documentId)
                putExtra(EXTRA_IMAGE_PATH, imagePath)
                putExtra(EXTRA_TASK_MODE, taskMode.name)
                putExtra(EXTRA_MAX_CROP_RES, maxCropResolutionPx)
                putExtra(EXTRA_SOFT_GRAYSCALE, softGrayscale)
                putExtra(EXTRA_RECOGNIZE_CHARTS, recognizeCharts)
                putExtra(EXTRA_RECOGNIZE_SEALS, recognizeSeals)
                putExtra(EXTRA_MERGE_MULTI_PAGE, mergeMultiPage)
                putExtra(EXTRA_CPU_THREADS, cpuThreads)
                putExtra(EXTRA_PAGE_INDEX, pageIndex)
                putExtra(EXTRA_APPEND_TO_DOC_ID, appendToDocumentId)
                putExtra(EXTRA_DPI, dpi)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun enqueueRegionRerun(
            context: Context,
            documentId: String,
            regionIndex: Int,
            cropImagePath: String,
            taskMode: PaddleVlTaskMode,
            maxCropResolutionPx: Int = 1600,
            cpuThreads: Int = 0,
        ) {
            val intent = Intent(context, OcrForegroundService::class.java).apply {
                action = ACTION_RERUN_REGION
                putExtra(EXTRA_DOCUMENT_ID, documentId)
                putExtra(EXTRA_REGION_INDEX, regionIndex)
                putExtra(EXTRA_IMAGE_PATH, cropImagePath)
                putExtra(EXTRA_TASK_MODE, taskMode.name)
                putExtra(EXTRA_MAX_CROP_RES, maxCropResolutionPx)
                putExtra(EXTRA_CPU_THREADS, cpuThreads)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun cancelDocument(context: Context, documentId: String) {
            val intent = Intent(context, OcrForegroundService::class.java).apply {
                action = ACTION_CANCEL_DOC
                putExtra(EXTRA_DOCUMENT_ID, documentId)
            }
            context.startService(intent)
        }

        fun cancelOcr(context: Context) {
            val intent = Intent(context, OcrForegroundService::class.java).apply {
                action = ACTION_CANCEL_ALL
            }
            context.startService(intent)
        }
    }
}
