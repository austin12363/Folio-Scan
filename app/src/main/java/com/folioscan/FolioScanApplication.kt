package com.folioscan

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import com.folioscan.data.ScanRepository
import com.folioscan.data.db.FolioScanDatabase
import com.folioscan.data.models.DeviceMemoryMonitor
import com.folioscan.data.models.ModelDownloadManager
import com.folioscan.data.prefs.EnginePreferences
import com.folioscan.export.ExportManager
import com.folioscan.imaging.DocumentPreprocessor
import com.folioscan.ocr.TwoStageOcrPipeline
import com.folioscan.update.GitHubUpdateManager

/**
 * Application-scoped dependency container hosting Room, DataStore, model management,
 * device memory telemetry, imaging preprocessing, two-stage PaddleOCR, offline export,
 * and GitHub Releases in-app updates.
 */
class AppContainer(
    val applicationContext: Context,
) {
    val database: FolioScanDatabase by lazy {
        FolioScanDatabase.getInstance(applicationContext)
    }

    val enginePreferences: EnginePreferences by lazy {
        EnginePreferences(applicationContext)
    }

    val modelDownloadManager: ModelDownloadManager by lazy {
        ModelDownloadManager(applicationContext)
    }

    val deviceMemoryMonitor: DeviceMemoryMonitor by lazy {
        DeviceMemoryMonitor(applicationContext)
    }

    val scanRepository: ScanRepository by lazy {
        ScanRepository(
            context = applicationContext,
            dao = database.scanDocumentDao(),
        )
    }

    val documentPreprocessor: DocumentPreprocessor by lazy {
        DocumentPreprocessor()
    }

    val ocrPipeline: TwoStageOcrPipeline by lazy {
        TwoStageOcrPipeline(
            modelDownloadManager = modelDownloadManager,
            preprocessor = documentPreprocessor,
            scanRepository = scanRepository,
        )
    }

    val exportManager: ExportManager = ExportManager

    val updateManager: GitHubUpdateManager by lazy {
        GitHubUpdateManager()
    }
}

class FolioScanApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(applicationContext)
        createOcrNotificationChannel()
    }

    private fun createOcrNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                OCR_NOTIFICATION_CHANNEL_ID,
                getString(R.string.ocr_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.ocr_notification_channel_description)
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java)
                ?.createNotificationChannel(channel)
        }
    }

    companion object {
        const val OCR_NOTIFICATION_CHANNEL_ID = "folioscan_ocr_progress"
    }
}
