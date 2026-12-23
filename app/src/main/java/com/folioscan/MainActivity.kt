package com.folioscan

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.folioscan.data.prefs.DarkThemeMode
import com.folioscan.ocr.OcrForegroundService
import com.folioscan.ui.FolioScanApp
import com.folioscan.ui.FolioScanUiEvent
import com.folioscan.ui.FolioScanViewModel
import com.folioscan.ui.theme.FolioScanTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private var pendingOpenDocId = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        handleIncomingIntent(intent)
        val appContainer = (application as FolioScanApplication).container

        setContent {
            val viewModel: FolioScanViewModel = viewModel(
                factory = FolioScanViewModel.Factory(appContainer),
            )
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val scope = rememberCoroutineScope()

            var hasCameraPermission by remember {
                mutableStateOf(
                    ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.CAMERA,
                    ) == PackageManager.PERMISSION_GRANTED,
                )
            }
            var hasNotificationPermission by remember {
                mutableStateOf(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.POST_NOTIFICATIONS,
                        ) == PackageManager.PERMISSION_GRANTED
                    } else {
                        true
                    },
                )
            }

            val cameraPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
            ) { granted ->
                hasCameraPermission = granted
                if (!granted) {
                    viewModel.notifyMessage("Camera permission denied — use Import instead")
                }
            }

            val notificationPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
            ) { granted ->
                hasNotificationPermission = granted
            }

            val pickImageLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.PickVisualMedia(),
            ) { uri: Uri? ->
                if (uri != null) {
                    scope.launch {
                        val bitmap = decodeUriToBitmap(uri)
                        if (bitmap != null) {
                            viewModel.stageImageForCrop(
                                bitmap = bitmap,
                                initialQuad = null,
                                sourceLabel = "Imported Scan",
                            )
                        } else {
                            viewModel.notifyMessage("Could not decode selected image")
                        }
                    }
                }
            }

            val openDocId by pendingOpenDocId
            LaunchedEffect(openDocId) {
                if (!openDocId.isNullOrBlank()) {
                    viewModel.openDocument(openDocId!!)
                    pendingOpenDocId.value = null
                }
            }

            LaunchedEffect(viewModel) {
                viewModel.events.collect { event ->
                    when (event) {
                        is FolioScanUiEvent.LaunchShare -> {
                            runCatching {
                                startActivity(Intent.createChooser(event.intent, "Share document"))
                            }
                        }
                        is FolioScanUiEvent.LaunchIntent -> {
                            runCatching {
                                startActivity(event.intent)
                            }.onFailure {
                                viewModel.notifyMessage("Unable to open system screen")
                            }
                        }
                        is FolioScanUiEvent.ShowMessage -> Unit
                    }
                }
            }

            val darkTheme = when (uiState.darkThemeMode) {
                DarkThemeMode.SYSTEM -> isSystemInDarkTheme()
                DarkThemeMode.LIGHT -> false
                DarkThemeMode.DARK -> true
            }

            FolioScanTheme(darkTheme = darkTheme) {
                FolioScanApp(
                    viewModel = viewModel,
                    hasCameraPermission = hasCameraPermission,
                    hasNotificationPermission = hasNotificationPermission,
                    onRequestCameraPermission = {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    },
                    onRequestNotificationPermission = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    onImportImage = {
                        pickImageLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val docId = intent?.getStringExtra(OcrForegroundService.EXTRA_OPEN_DOCUMENT_ID)
        if (!docId.isNullOrBlank()) {
            pendingOpenDocId.value = docId
        }
    }

    private suspend fun decodeUriToBitmap(uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.isMutableRequired = false
                }
            } else {
                contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }
        }.getOrNull()
    }
}
