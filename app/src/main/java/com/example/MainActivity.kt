package com.example

import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.example.manager.ModelDownloadWorker
import com.example.manager.LocalLlmEngine
import com.example.manager.ModelDownloadState
import androidx.work.NetworkType
import androidx.work.Constraints

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.MediaStore
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.ui.viewinterop.AndroidView
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.rememberPermissionState
import com.google.accompanist.permissions.isGranted
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.manager.NearbyDevicesManager
import com.example.manager.PythonBridgeManagerImpl
import com.example.manager.VisionManagerImpl
import com.example.manager.VoiceManagerImpl
import com.example.model.*
import com.example.ui.NearbyDevicesTabContent
import com.example.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.cos
import kotlin.math.sin

class MainActivity : ComponentActivity() {

    override fun onResume() {
        super.onResume()
        com.example.manager.AetherForegroundTracker.onActivityResumed(this)
    }

    override fun onPause() {
        com.example.manager.AetherForegroundTracker.onActivityPaused(this)
        super.onPause()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW || level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            com.example.manager.LocalLlmEngine.unload()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Watchdog de arranque: verifica fallos previos tras cambios aprobados antes de cargar overrides
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val bootBridge = com.example.evolution.RuntimePatchBridge(applicationContext)
                bootBridge.ensureDefaultRuntimeFiles()
                bootBridge.watchdog.onBootAttempt()
            } catch (_: Exception) {
            }
        }

        // Arrancar Aether Core Service
        com.example.core.AetherCoreService.arrancar(this)

        // Init Knowledge Base
        com.example.LocalKnowledgeLibrary.init(applicationContext)

        // Core Managers Instantiation for Constructor Injection
        val voiceManager = VoiceManagerImpl(applicationContext)
        val visionManager = VisionManagerImpl(applicationContext)
        val pythonBridgeManager = PythonBridgeManagerImpl(applicationContext)

        val database = com.example.db.AppDatabase.getDatabase(applicationContext)
        val messageRepository = com.example.db.MessageRepository(database.messageDao())

        val viewModel = ChatViewModel(
            context = applicationContext,
            voiceManager = voiceManager,
            visionManager = visionManager,
            pythonBridgeManager = pythonBridgeManager,
            repository = messageRepository
        )
        activeChatViewModel = viewModel

        setContent {
            MyApplicationTheme {
                AetherAppScreen(viewModel = viewModel)
            }
        }
        if (intent?.getBooleanExtra(com.example.accessibility.AetherScreenAccessibilityService.EXTRA_OPEN_SCREEN_ANALYSIS, false) == true) {
            viewModel.processPendingScreenCapture()
        }
    }

    private var activeChatViewModel: ChatViewModel? = null

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(com.example.accessibility.AetherScreenAccessibilityService.EXTRA_OPEN_SCREEN_ANALYSIS, false)) {
            activeChatViewModel?.processPendingScreenCapture()
        }
    }
}

private fun launchPhysicalCamera(context: Context) {
    try {
        val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    } catch (e: Exception) {
        try {
            val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
        } catch (ex: Exception) {
            Toast.makeText(context, "No se pudo abrir la cámara física: ${ex.message}", Toast.LENGTH_SHORT).show()
        }
    }
}

private fun imageProxyToBitmap(image: ImageProxy): Bitmap? {
    return try {
        val rawBitmap = try {
            image.toBitmap()
        } catch (_: Throwable) {
            val planeProxy = image.planes.firstOrNull() ?: return null
            val buffer = planeProxy.buffer
            val bytes = ByteArray(buffer.remaining())
            buffer.get(bytes)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } ?: return null

        val rotation = image.imageInfo.rotationDegrees
        val rotated = if (rotation != 0) {
            val matrix = android.graphics.Matrix().apply {
                postRotate(rotation.toFloat())
            }
            val out = Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true)
            if (out !== rawBitmap && !rawBitmap.isRecycled) {
                rawBitmap.recycle()
            }
            out
        } else {
            rawBitmap
        }

        val (normalized, shouldRecycle) = com.example.manager.LocalVisionEngine.prepareSoftwareBitmap(rotated, maxDim = 1280)
        if (shouldRecycle && normalized !== rotated && !rotated.isRecycled) {
            rotated.recycle()
        }
        normalized
    } catch (_: Exception) {
        null
    }
}

@Composable
fun AetherCameraPreview(
    viewModel: ChatViewModel,
    modifier: Modifier = Modifier,
    useFrontCamera: Boolean = false
) {
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val cameraProviderFuture = remember { ProcessCameraProvider.getInstance(context) }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var isCameraBound by remember { mutableStateOf(false) }

    LaunchedEffect(previewViewRef, useFrontCamera, lifecycleOwner) {
        val previewView = previewViewRef ?: return@LaunchedEffect
        isCameraBound = false
        val provider = try {
            suspendCancellableCoroutine<ProcessCameraProvider> { cont ->
                cameraProviderFuture.addListener(
                    {
                        try {
                            if (cont.isActive) cont.resume(cameraProviderFuture.get())
                        } catch (e: Exception) {
                            if (cont.isActive) cont.cancel(e)
                        }
                    },
                    ContextCompat.getMainExecutor(context)
                )
            }
        } catch (e: Exception) {
            android.util.Log.e("AetherCamera", "Error obteniendo ProcessCameraProvider", e)
            com.example.core.AetherCoreService.registrarError("vision", "CameraProvider no disponible: ${e.message}")
            return@LaunchedEffect
        }

        try {
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }
            val preferredSelector = if (useFrontCamera) {
                CameraSelector.DEFAULT_FRONT_CAMERA
            } else {
                CameraSelector.DEFAULT_BACK_CAMERA
            }
            val effectiveSelector = when {
                provider.hasCamera(preferredSelector) -> preferredSelector
                provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                else -> preferredSelector
            }
            provider.unbindAll()
            provider.bindToLifecycle(
                lifecycleOwner,
                effectiveSelector,
                preview,
                imageCapture
            )
            // Dejar estabilizar exposición/enfoque al abrir el sensor desde el chat
            kotlinx.coroutines.delay(450)
            isCameraBound = true
        } catch (e: Exception) {
            isCameraBound = false
            android.util.Log.e("AetherCamera", "Error binding CameraX preview", e)
            com.example.core.AetherCoreService.registrarError("vision", "Error enlazando CameraX: ${e.message}")
        }
    }

    DisposableEffect(viewModel, lifecycleOwner) {
        viewModel.onCapturePhoto = captureBlock@{
            // Esperar brevemente si el enlace CameraX aún está terminando
            var waitCount = 0
            while (!isCameraBound && waitCount < 25) {
                kotlinx.coroutines.delay(120)
                waitCount++
            }

            val capturedViaImageCapture = kotlinx.coroutines.withTimeoutOrNull(4500L) {
                suspendCancellableCoroutine<Bitmap?> { continuation ->
                    try {
                        imageCapture.takePicture(
                            ContextCompat.getMainExecutor(context),
                            object : ImageCapture.OnImageCapturedCallback() {
                                override fun onCaptureSuccess(imageProxy: ImageProxy) {
                                    try {
                                        val bitmap = imageProxyToBitmap(imageProxy)
                                        if (continuation.isActive) {
                                            continuation.resume(bitmap)
                                        }
                                    } catch (_: Exception) {
                                        if (continuation.isActive) {
                                            continuation.resume(null)
                                        }
                                    } finally {
                                        imageProxy.close()
                                    }
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    com.example.core.AetherCoreService.registrarError("vision", "Error en captura: ${exception.message}")
                                    android.util.Log.w("AetherCamera", "ImageCapture fallback al visor en vivo: ${exception.message}")
                                    if (continuation.isActive) {
                                        continuation.resume(null)
                                    }
                                }
                            }
                        )
                    } catch (e: Exception) {
                        android.util.Log.w("AetherCamera", "Excepción iniciando ImageCapture: ${e.message}")
                        if (continuation.isActive) {
                            continuation.resume(null)
                        }
                    }
                }
            }

            if (capturedViaImageCapture != null) {
                return@captureBlock capturedViaImageCapture
            }

            // Respaldo inmediato desde el fotograma vivo de PreviewView si ImageCapture falla o expira
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                runCatching { previewViewRef?.bitmap }.getOrNull()
            }
        }
        onDispose {
            viewModel.onCapturePhoto = null
            if (cameraProviderFuture.isDone) {
                runCatching { cameraProviderFuture.get().unbindAll() }
            }
        }
    }

    AndroidView(
        factory = { ctx ->
            PreviewView(ctx).apply {
                scaleType = PreviewView.ScaleType.FILL_CENTER
            }.also { previewViewRef = it }
        },
        modifier = modifier
    )
}

@Composable
fun AELogoIcon(modifier: Modifier = Modifier) {
    androidx.compose.foundation.Image(
        painter = androidx.compose.ui.res.painterResource(id = R.drawable.aether_app_icon_1780408062710),
        contentDescription = "AETHER Logo",
        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
        modifier = modifier
            .size(38.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AetherAppScreen(viewModel: ChatViewModel) {




    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val isRecordingVoice by viewModel.isRecordingVoice.collectAsStateWithLifecycle()
    val isLiveMode by viewModel.isLiveMode.collectAsStateWithLifecycle()
    val isAetherSpeaking by viewModel.isAetherSpeaking.collectAsStateWithLifecycle()
    val connectionMode by viewModel.connectionMode.collectAsStateWithLifecycle()
    val activeEngine by com.example.manager.LlmRouter.activeEngine.collectAsStateWithLifecycle()
    val activeTab by viewModel.activeTab.collectAsStateWithLifecycle()
    val inspectedWebContent by viewModel.inspectedWebContent.collectAsStateWithLifecycle()
    val isInspectingWeb by viewModel.isInspectingWeb.collectAsStateWithLifecycle()

    var textInput by remember { mutableStateOf("") }
    var showAttachmentDialog by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val keyboardController = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        LocalLlmEngine.checkModelState(context)
    }
    val dlProgress by ModelDownloadState.progress.collectAsStateWithLifecycle()
    val dlStatus by ModelDownloadState.status.collectAsStateWithLifecycle()


    val focusManager = LocalFocusManager.current
    androidx.compose.runtime.LaunchedEffect(isLiveMode) {
        if (isLiveMode) {
            keyboardController?.hide()
            focusManager.clearFocus()
        }
    }
    
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: android.net.Uri? ->
        uri?.let {
            val fileName = com.example.manager.MediaAttachmentProcessor.resolveDisplayName(context, it)
            val promptToUse = textInput.trim().takeIf { q -> q.isNotEmpty() }
            if (promptToUse != null) {
                textInput = ""
            }
            viewModel.handleRealFileAttachment(fileName, it, context, customPrompt = promptToUse)
        }
    }

    val visualMediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: android.net.Uri? ->
        uri?.let {
            val fileName = com.example.manager.MediaAttachmentProcessor.resolveDisplayName(context, it)
            val promptToUse = textInput.trim().takeIf { q -> q.isNotEmpty() }
            if (promptToUse != null) {
                textInput = ""
            }
            viewModel.handleRealFileAttachment(fileName, it, context, customPrompt = promptToUse)
        }
    }

    val cameraActionTrigger by viewModel.cameraActionTrigger.collectAsStateWithLifecycle()
    val mediaPickerTrigger by viewModel.mediaPickerTrigger.collectAsStateWithLifecycle()
    val externalLinkTrigger by viewModel.externalLinkTrigger.collectAsStateWithLifecycle()
    val openAppTrigger by viewModel.openAppTrigger.collectAsStateWithLifecycle()
    val calendarEventTrigger by viewModel.calendarEventTrigger.collectAsStateWithLifecycle()
    val systemActionTrigger by viewModel.systemActionTrigger.collectAsStateWithLifecycle()
    val galleryDeleteRequest by viewModel.galleryDeleteRequest.collectAsStateWithLifecycle()
    val pendingScreenSession by com.example.accessibility.ScreenCaptureBridge.pendingSession.collectAsStateWithLifecycle()
    val pendingCloudConsent by viewModel.pendingCloudConsent.collectAsStateWithLifecycle()
    val isSendingCloudConsent by viewModel.isSendingCloudConsent.collectAsStateWithLifecycle()

    LaunchedEffect(pendingScreenSession) {
        if (pendingScreenSession != null) {
            viewModel.processPendingScreenCapture()
        }
    }

    LaunchedEffect(mediaPickerTrigger) {
        mediaPickerTrigger?.let {
            viewModel.clearMediaPickerTrigger()
            visualMediaPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
            )
        }
    }

    val nearbyPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        viewModel.refreshNearbyPermissions(context)
        viewModel.scanNearbyDevices()
    }

    val galleryDeleteSenderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onGalleryDeleteConfirmationResult(result.resultCode == android.app.Activity.RESULT_OK)
    }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val drawerScope = rememberCoroutineScope()

    BackHandler(enabled = drawerState.isOpen || activeTab != AetherTab.CHAT) {
        if (drawerState.isOpen) {
            drawerScope.launch { drawerState.close() }
        } else {
            viewModel.selectTab(AetherTab.CHAT)
        }
    }

    LaunchedEffect(galleryDeleteRequest) {
        galleryDeleteRequest?.let { (intentSender, _) ->
            try {
                galleryDeleteSenderLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
            } catch (e: Exception) {
                Toast.makeText(context, "Error al abrir confirmación de borrado: ${e.message}", Toast.LENGTH_SHORT).show()
                viewModel.onGalleryDeleteConfirmationResult(false)
            }
        }
    }

    var pendingVisionAnalysisAfterPermission by remember { mutableStateOf(false) }
    var pendingVisionPromptAfterPermission by remember { mutableStateOf<String?>(null) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        val runVision = pendingVisionAnalysisAfterPermission
        val visionPrompt = pendingVisionPromptAfterPermission
        pendingVisionAnalysisAfterPermission = false
        pendingVisionPromptAfterPermission = null
        if (isGranted) {
            if (runVision) {
                viewModel.triggerCameraVision(customPrompt = visionPrompt)
            } else {
                launchPhysicalCamera(context)
            }
        } else {
            Toast.makeText(context, "Se requiere permiso de cámara para usar el visor óptico", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(openAppTrigger) {
        openAppTrigger?.let { appName ->
            val result = com.example.manager.DeviceAppManager.launchApp(context, appName)
            if (!result.success) {
                Toast.makeText(context, result.message, Toast.LENGTH_SHORT).show()
            }
            viewModel.clearAppOpenTrigger()
        }
    }

    LaunchedEffect(calendarEventTrigger) {
        calendarEventTrigger?.let { params ->
            try {
                val intent = Intent(Intent.ACTION_INSERT).apply {
                    data = android.provider.CalendarContract.Events.CONTENT_URI
                    putExtra(android.provider.CalendarContract.Events.TITLE, params.title)
                    putExtra(android.provider.CalendarContract.Events.DESCRIPTION, params.description)
                }
                context.startActivity(intent)
            } catch (e: Exception) {
                Toast.makeText(context, "No se pudo agendar en el calendario exterior: ${e.message}", Toast.LENGTH_SHORT).show()
            }
            viewModel.clearCalendarEventTrigger()
        }
    }

    LaunchedEffect(externalLinkTrigger) {
        externalLinkTrigger?.let { url ->
            try {
                val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
                context.startActivity(intent)
            } catch (e: Exception) {
                Toast.makeText(context, "No se pudo abrir el enlace", Toast.LENGTH_SHORT).show()
            }
            viewModel.clearExternalLinkTrigger()
        }
    }

    LaunchedEffect(systemActionTrigger) {
        systemActionTrigger?.let { action ->
            try {
                when (action) {
                    "flashlight_on" -> {
                        val cameraManager = context.getSystemService(android.content.Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager
                        val cameraId = cameraManager.cameraIdList[0]
                        cameraManager.setTorchMode(cameraId, true)
                        Toast.makeText(context, "Linterna encendida", Toast.LENGTH_SHORT).show()
                    }
                    "flashlight_off" -> {
                        val cameraManager = context.getSystemService(android.content.Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager
                        val cameraId = cameraManager.cameraIdList[0]
                        cameraManager.setTorchMode(cameraId, false)
                        Toast.makeText(context, "Linterna apagada", Toast.LENGTH_SHORT).show()
                    }
                    "battery_status" -> {
                        val batteryStatus: Intent? = IntentFilter(Intent.ACTION_BATTERY_CHANGED).let { ifilter ->
                            context.registerReceiver(null, ifilter)
                        }
                        val level: Int = batteryStatus?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
                        val scale: Int = batteryStatus?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1) ?: -1
                        val batteryPct = level * 100 / scale.toFloat()
                        Toast.makeText(context, "Nivel de batería: ${batteryPct.toInt()}%", Toast.LENGTH_LONG).show()
                    }
                    "system_info" -> {
                        val model = android.os.Build.MODEL
                        val osVersion = android.os.Build.VERSION.RELEASE
                        Toast.makeText(context, "Sistema: $model | Android $osVersion", Toast.LENGTH_LONG).show()
                    }
                    "network_status" -> {
                        val connectivityManager = context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
                        val network = connectivityManager.activeNetwork
                        val capabilities = connectivityManager.getNetworkCapabilities(network)
                        val isConnected = capabilities != null && capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        val type = if (capabilities != null) {
                            when {
                                capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
                                capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "MÓVIL"
                                capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
                                else -> "OTRA"
                            }
                        } else "Desconocida"
                        Toast.makeText(context, "Estado de red: ${if(isConnected) "Conectado ($type)" else "Desconectado"}", Toast.LENGTH_LONG).show()
                    }
                    "volume_max" -> {
                        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
                        audioManager.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, audioManager.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC), 0)
                        Toast.makeText(context, "Volumen al máximo", Toast.LENGTH_SHORT).show()
                    }
                    "volume_mute" -> {
                        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
                        audioManager.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, 0, 0)
                        Toast.makeText(context, "Audio silenciado", Toast.LENGTH_SHORT).show()
                    }
                    "vibrate" -> {
                        val vibrator = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                            val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as android.os.VibratorManager
                            vibratorManager.defaultVibrator
                        } else {
                            @Suppress("DEPRECATION")
                            context.getSystemService(Context.VIBRATOR_SERVICE) as android.os.Vibrator
                        }
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                            vibrator.vibrate(android.os.VibrationEffect.createOneShot(500, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                        }
                        Toast.makeText(context, "Vibración activada", Toast.LENGTH_SHORT).show()
                    }
                    "storage_info" -> {
                        val stat = android.os.StatFs(android.os.Environment.getDataDirectory().path)
                        val bytesAvailable = stat.blockSizeLong * stat.availableBlocksLong
                        val megAvailable = bytesAvailable / (1024 * 1024)
                        Toast.makeText(context, "Almacenamiento libre: ${megAvailable} MB", Toast.LENGTH_LONG).show()
                    }
                    "ram_info" -> {
                        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
                        val memoryInfo = android.app.ActivityManager.MemoryInfo()
                        activityManager.getMemoryInfo(memoryInfo)
                        val availMemMB = memoryInfo.availMem / (1024 * 1024)
                        Toast.makeText(context, "RAM disponible: ${availMemMB} MB", Toast.LENGTH_LONG).show()
                    }
                    "bluetooth_status" -> {
                        val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager
                        val bluetoothAdapter = bluetoothManager.adapter
                        if (bluetoothAdapter == null) {
                            Toast.makeText(context, "Bluetooth no soportado", Toast.LENGTH_SHORT).show()
                        } else {
                            try {
                                val isEnabled = bluetoothAdapter.isEnabled
                                Toast.makeText(context, "Bluetooth: ${if (isEnabled) "Activado" else "Desactivado"}", Toast.LENGTH_LONG).show()
                            } catch (e: SecurityException) {
                                Toast.makeText(context, "Permiso Bluetooth denegado", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    "open_settings" -> {
                        val intent = Intent(android.provider.Settings.ACTION_SETTINGS)
                        context.startActivity(intent)
                    }
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
                e.printStackTrace()
            }
            viewModel.clearSystemActionTrigger()
        }
    }

    LaunchedEffect(cameraActionTrigger) {
        cameraActionTrigger?.let { prompt ->
            val parsedCamera = com.example.manager.CameraCommandParser.parse(prompt)
            val wantsOpticalAnalysis = parsedCamera?.intent != com.example.manager.CameraCommandIntent.OPEN_EXTERNAL_CAMERA_APP
            if (wantsOpticalAnalysis) {
                viewModel.selectTab(AetherTab.VISION)
            }

            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                if (wantsOpticalAnalysis) {
                    var waitSteps = 0
                    while (viewModel.onCapturePhoto == null && waitSteps < 24) {
                        kotlinx.coroutines.delay(150)
                        waitSteps++
                    }
                    viewModel.triggerCameraVision(customPrompt = parsedCamera?.visionFocusPrompt)
                } else {
                    launchPhysicalCamera(context)
                }
            } else {
                pendingVisionAnalysisAfterPermission = wantsOpticalAnalysis
                pendingVisionPromptAfterPermission = parsedCamera?.visionFocusPrompt
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
            viewModel.clearCameraActionTrigger()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (isGranted) {
            viewModel.toggleVoiceRecording()
        } else {
            Toast.makeText(context, "Permiso de micrófono requerido", Toast.LENGTH_SHORT).show()
        }
    }

    val menuDestinations = remember {
        listOf(
            Triple(AetherTab.CHAT, "Chat", "Conversación directa con AETHER" to Icons.Default.AutoAwesome),
            Triple(AetherTab.MIND, "Mente", "Nodos mundanos e introspección" to Icons.Default.Psychology),
            Triple(AetherTab.VERITAS, "Veritas", "Base de conocimiento y DLE" to Icons.Default.VerifiedUser),
            Triple(AetherTab.AGENTS, "Agentes", "Herramientas e intención" to Icons.Default.Terminal),
            Triple(AetherTab.OPERATIONS, "Registro", "Operaciones y recibos verificados" to Icons.AutoMirrored.Filled.ReceiptLong),
            Triple(AetherTab.IMPROVEMENTS, "Mejoras", "Aprobación de parches y auditoría" to Icons.Default.Build),
            Triple(AetherTab.VISION, "Visión", "Cámara y análisis visual" to Icons.Default.Visibility),
            Triple(AetherTab.DEVICES, "Dispositivos", "Control cercano Wi-Fi y BLE" to Icons.Default.Devices),
            Triple(AetherTab.SYSTEM, "Sistema", "Modelo local Gemma 3 y ajustes" to Icons.Default.Settings)
        )
    }
    val activeTabLabel = remember(activeTab) {
        menuDestinations.firstOrNull { it.first == activeTab }?.second ?: "AETHER"
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = !isLiveMode,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = Color(0xFF0E131D),
                drawerContentColor = TextPrincipal,
                drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
                modifier = Modifier.width(300.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(androidx.compose.foundation.layout.WindowInsetsSides.Vertical))
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AELogoIcon(modifier = Modifier.size(34.dp))
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "AETHER",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrincipal,
                                letterSpacing = 1.5.sp
                            )
                            Text(
                                text = "Menú de módulos • v${BuildConfig.VERSION_NAME} (#${BuildConfig.VERSION_CODE})",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrincipal.copy(alpha = 0.65f)
                            )
                        }
                    }

                    HorizontalDivider(
                        color = AccentCyan.copy(alpha = 0.14f),
                        modifier = Modifier.padding(vertical = 8.dp)
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        menuDestinations.forEach { (tab, title, meta) ->
                            val (subtitle, icon) = meta
                            val isSelected = activeTab == tab
                            NavigationDrawerItem(
                                selected = isSelected,
                                onClick = {
                                    viewModel.selectTab(tab)
                                    drawerScope.launch { drawerState.close() }
                                },
                                icon = {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = title
                                    )
                                },
                                label = {
                                    Column {
                                        Text(
                                            text = title,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                            fontSize = 14.sp
                                        )
                                        Text(
                                            text = subtitle,
                                            fontSize = 11.sp,
                                            color = TextPrincipal.copy(alpha = 0.55f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                },
                                colors = NavigationDrawerItemDefaults.colors(
                                    selectedContainerColor = AccentCyan.copy(alpha = 0.14f),
                                    selectedIconColor = AccentCyan,
                                    selectedTextColor = TextPrincipal,
                                    unselectedContainerColor = Color.Transparent,
                                    unselectedIconColor = TextPrincipal.copy(alpha = 0.7f),
                                    unselectedTextColor = TextPrincipal.copy(alpha = 0.85f)
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .heightIn(min = 52.dp)
                                    .testTag("menu_tab_${tab.name.lowercase()}")
                            )
                        }
                    }

                    HorizontalDivider(
                        color = AccentCyan.copy(alpha = 0.12f),
                        modifier = Modifier.padding(vertical = 8.dp)
                    )

                    Surface(
                        onClick = { viewModel.toggleConnectionMode() },
                        color = Color(0xFF151C29),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(0.5.dp, AccentCyan.copy(alpha = 0.25f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("drawer_connection_mode_button")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (connectionMode == ConnectionMode.LOCAL) Icons.Default.Smartphone else Icons.Default.Cloud,
                                    contentDescription = "Motor activo",
                                    tint = AccentCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = if (connectionMode == ConnectionMode.LOCAL) "Modo Local" else "Modo Online",
                                        color = TextPrincipal,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = if (activeEngine != "UNKNOWN") activeEngine else connectionMode.name,
                                        color = AccentCyan.copy(alpha = 0.85f),
                                        fontSize = 11.sp
                                    )
                                }
                            }
                            Text(
                                text = "Cambiar",
                                color = AccentCyan,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    ) {
        Scaffold(
            contentWindowInsets = androidx.compose.foundation.layout.WindowInsets.safeDrawing,
            containerColor = Color(0xFF0A0E14),
            modifier = Modifier.fillMaxSize(),
            topBar = {
                Surface(
                    color = Color(0xFF0A0E14),
                    tonalElevation = 0.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(androidx.compose.foundation.layout.WindowInsetsSides.Top))
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            IconButton(
                                onClick = { drawerScope.launch { drawerState.open() } },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("menu_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Menu,
                                    contentDescription = "Abrir menú",
                                    tint = TextPrincipal
                                )
                            }

                            Spacer(modifier = Modifier.width(4.dp))
                            AELogoIcon(modifier = Modifier.size(28.dp))
                            Spacer(modifier = Modifier.width(8.dp))

                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = if (activeTab == AetherTab.CHAT) "AETHER" else activeTabLabel,
                                        color = TextPrincipal,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 0.8.sp,
                                        modifier = Modifier.testTag("topbar_title")
                                    )
                                    if (activeTab == AetherTab.CHAT) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(AccentCyan.copy(alpha = 0.12f))
                                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = if (connectionMode == ConnectionMode.LOCAL) "Local" else "Online",
                                                color = AccentCyan,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }
                                }
                                if (activeTab != AetherTab.CHAT) {
                                    Text(
                                        text = "AETHER · Pulsa ← o Menú para volver",
                                        color = TextPrincipal.copy(alpha = 0.5f),
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (dlStatus == "DOWNLOADING") {
                                Text(
                                    text = "${dlProgress.toInt()}%",
                                    color = StatusGreen,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(end = 6.dp)
                                )
                            }
                            if (activeTab != AetherTab.CHAT) {
                                TextButton(
                                    onClick = { viewModel.selectTab(AetherTab.CHAT) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("back_to_chat_button")
                                ) {
                                    Text(
                                        text = "Chat",
                                        color = AccentCyan,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(StatusGreen.copy(alpha = 0.10f))
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "VERITAS",
                                        color = StatusGreen,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    viewModel.toggleConnectionMode()
                                    Toast.makeText(
                                        context,
                                        "Modo cambiado a: ${if (connectionMode == ConnectionMode.LOCAL) "ONLINE" else "LOCAL"}",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("toggle_connection_mode_button")
                            ) {
                                Icon(
                                    imageVector = if (connectionMode == ConnectionMode.LOCAL) Icons.Default.Smartphone else Icons.Default.Cloud,
                                    contentDescription = "Cambiar modo de conexión",
                                    tint = AccentCyan,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            },
            bottomBar = {
                if (activeTab == AetherTab.CHAT) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF0A0E14))
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(androidx.compose.foundation.layout.WindowInsetsSides.Bottom))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Surface(
                            color = Color(0xFF141A24),
                            shape = RoundedCornerShape(26.dp),
                            border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.22f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 8.dp, top = 4.dp, bottom = 6.dp)
                            ) {
                                TextField(
                                    value = textInput,
                                    onValueChange = { textInput = it },
                                    placeholder = {
                                        Text(
                                            text = "Pregunta a AETHER...",
                                            color = TextPrincipal.copy(alpha = 0.45f),
                                            fontSize = 15.sp
                                        )
                                    },
                                    maxLines = 4,
                                    keyboardOptions = KeyboardOptions(
                                        imeAction = ImeAction.Send
                                    ),
                                    keyboardActions = KeyboardActions(
                                        onSend = {
                                            if (textInput.isNotBlank()) {
                                                viewModel.sendMessage(textInput)
                                                textInput = ""
                                                keyboardController?.hide()
                                            }
                                        }
                                    ),
                                    colors = TextFieldDefaults.colors(
                                        focusedContainerColor = Color.Transparent,
                                        unfocusedContainerColor = Color.Transparent,
                                        disabledContainerColor = Color.Transparent,
                                        focusedTextColor = TextPrincipal,
                                        unfocusedTextColor = TextPrincipal,
                                        cursorColor = AccentCyan,
                                        focusedIndicatorColor = Color.Transparent,
                                        unfocusedIndicatorColor = Color.Transparent
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("message_input")
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    IconButton(
                                        onClick = { showAttachmentDialog = true },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("clip_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Add,
                                            contentDescription = "Adjuntar archivo",
                                            tint = TextPrincipal.copy(alpha = 0.8f),
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        if (isAetherSpeaking) {
                                            IconButton(
                                                onClick = { viewModel.stopSpeech() },
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .testTag("stop_speech_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.VolumeOff,
                                                    contentDescription = "Detener voz",
                                                    tint = StatusRed,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }

                                        val infiniteTransition = rememberInfiniteTransition(label = "voice_pulse")
                                        val pulseScale by infiniteTransition.animateFloat(
                                            initialValue = 1.0f,
                                            targetValue = 1.18f,
                                            animationSpec = infiniteRepeatable(
                                                animation = tween(650, easing = EaseInOutSine),
                                                repeatMode = RepeatMode.Reverse
                                            ),
                                            label = "scale"
                                        )
                                        val scale = if (isRecordingVoice) pulseScale else 1.0f

                                        IconButton(
                                            onClick = {
                                                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                                    viewModel.toggleVoiceRecording()
                                                } else {
                                                    permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                                }
                                            },
                                            modifier = Modifier
                                                .size(48.dp)
                                                .scale(scale)
                                                .testTag("mic_button")
                                        ) {
                                            Icon(
                                                imageVector = if (isRecordingVoice) Icons.Default.Stop else Icons.Default.Mic,
                                                contentDescription = "Dictar voz",
                                                tint = if (isRecordingVoice) StatusRed else TextPrincipal.copy(alpha = 0.8f),
                                                modifier = Modifier.size(21.dp)
                                            )
                                        }

                                        IconButton(
                                            onClick = {
                                                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                                    viewModel.toggleLiveMode()
                                                } else {
                                                    permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                                }
                                            },
                                            modifier = Modifier
                                                .size(48.dp)
                                                .testTag("live_button")
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (isLiveMode) AccentCyan
                                                        else AccentCyan.copy(alpha = 0.12f)
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.GraphicEq,
                                                    contentDescription = "Modo Live",
                                                    tint = if (isLiveMode) BackgroundDark else AccentCyan,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }

                                        if (textInput.isNotBlank()) {
                                            IconButton(
                                                onClick = {
                                                    viewModel.sendMessage(textInput)
                                                    textInput = ""
                                                    keyboardController?.hide()
                                                },
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .testTag("send_button")
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(34.dp)
                                                        .clip(CircleShape)
                                                        .background(AccentCyan),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.AutoMirrored.Filled.Send,
                                                        contentDescription = "Enviar",
                                                        tint = BackgroundDark,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        ) { paddingValues ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0A0E14))
                    .padding(paddingValues)
            ) {
                when (activeTab) {
                    AetherTab.CHAT -> ChatTabContent(
                        viewModel = viewModel,
                        messages = messages,
                        isRecordingVoice = isRecordingVoice,
                        listState = listState
                    )
                    AetherTab.MIND -> MindTabContent(viewModel = viewModel)
                    AetherTab.VERITAS -> VeritasTabContent(viewModel = viewModel)
                    AetherTab.AGENTS -> AgentsTabContent(viewModel = viewModel)
                    AetherTab.OPERATIONS -> OperationsLogTabContent(viewModel = viewModel)
                    AetherTab.IMPROVEMENTS -> com.example.ui.MejorasTabContent(viewModel = viewModel)
                    AetherTab.VISION -> VisionTabContent(viewModel = viewModel)
                    AetherTab.DEVICES -> NearbyDevicesTabContent(
                        viewModel = viewModel,
                        onRequestNearbyPermissions = {
                            nearbyPermissionsLauncher.launch(NearbyDevicesManager.requiredPermissions())
                        }
                    )
                    AetherTab.SYSTEM -> SystemTabContent(viewModel = viewModel)
                }
            }
        }
    }

    // Attachment modal
    if (showAttachmentDialog) {
        AlertDialog(
            onDismissRequest = { showAttachmentDialog = false },
            containerColor = DarkCardBg,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.border(1.dp, AccentCyan.copy(alpha = 0.3f), RoundedCornerShape(16.dp)),
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = "Files",
                        tint = AccentCyan
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "ALMACENAMIENTO DE DATOS",
                        color = TextPrincipal,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Selecciona una imagen, vídeo o documento de tu dispositivo mediante los selectores oficiales de Android (sin permisos amplios de almacenamiento):",
                        color = TextPrincipal.copy(alpha = 0.8f),
                        fontSize = 13.sp
                    )
                    Button(
                        onClick = {
                            showAttachmentDialog = false
                            visualMediaPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("attach_visual_media_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan)
                    ) {
                        Icon(imageVector = Icons.Default.PhotoLibrary, contentDescription = null, tint = BackgroundDark)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("IMAGEN O VÍDEO DE GALERÍA", color = BackgroundDark, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = {
                            showAttachmentDialog = false
                            filePickerLauncher.launch("*/*")
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("attach_files_button"),
                        border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.6f))
                    ) {
                        Icon(imageVector = Icons.Default.Folder, contentDescription = null, tint = AccentCyan)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("EXAMINAR ARCHIVOS...", color = AccentCyan, fontWeight = FontWeight.Bold)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showAttachmentDialog = false }
                ) {
                    Text("CERRAR", color = StatusRed, fontFamily = FontFamily.Monospace)
                }
            }
        )
    }

    // Modal de Inspección Web Completa (Lectura profunda de enlaces)
    inspectedWebContent?.let { webPage ->
        AlertDialog(
            onDismissRequest = { viewModel.closeWebInspection() },
            containerColor = DarkCardBg,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth(0.96f)
                .fillMaxHeight(0.85f)
                .border(1.dp, AccentCyan.copy(alpha = 0.4f), RoundedCornerShape(16.dp)),
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Public,
                            contentDescription = "Web Reader",
                            tint = AccentCyan,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "INSPECCIÓN WEB: ${webPage.title.take(28)}...",
                            color = TextPrincipal,
                            style = MaterialTheme.typography.titleSmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { viewModel.closeWebInspection() },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = TextPrincipal.copy(alpha = 0.6f)
                        )
                    }
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(vertical = 4.dp)
                ) {
                    // Barra de dirección URL con chip de copia / apertura
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(BackgroundDark, RoundedCornerShape(8.dp))
                            .border(0.5.dp, AccentCyan.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = webPage.url,
                            color = AccentCyan,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "ABRIR EN NAVEGADOR",
                            color = StatusAmber,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier
                                .clickable { viewModel.triggerExternalLink(webPage.url) }
                                .padding(4.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .background(StatusGreen.copy(alpha = 0.12f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "LENGUAJE: HTML PARSED",
                                color = StatusGreen,
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Box(
                            modifier = Modifier
                                .background(AccentCyan.copy(alpha = 0.12f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "${webPage.wordCount} PALABRAS EXTRAÍDAS",
                                color = AccentCyan,
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Contenedor scrollable con el texto extraído íntegro
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(BackgroundDark, RoundedCornerShape(8.dp))
                            .border(0.5.dp, TextPrincipal.copy(alpha = 0.1f), RoundedCornerShape(8.dp))
                            .padding(12.dp)
                    ) {
                        val scrollState = rememberScrollState()
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(scrollState)
                        ) {
                            if (webPage.keyPoints.isNotEmpty()) {
                                Text(
                                    text = "⚡ PUNTOS CLAVE SINTETIZADOS:",
                                    color = StatusAmber,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                webPage.keyPoints.forEach { point ->
                                    Text(
                                        text = "• $point",
                                        color = TextPrincipal,
                                        fontSize = 11.sp,
                                        modifier = Modifier.padding(bottom = 3.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                HorizontalDivider(color = TextPrincipal.copy(alpha = 0.1f))
                                Spacer(modifier = Modifier.height(10.dp))
                            }

                            Text(
                                text = "📄 CONTENIDO INTEGRO EXTRAÍDO:",
                                color = AccentCyan,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = if (webPage.rawText.isNotBlank()) webPage.rawText else webPage.summary,
                                color = TextPrincipal.copy(alpha = 0.9f),
                                fontSize = 12.sp,
                                lineHeight = 1.45.em
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.closeWebInspection() },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BackgroundDark),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("ENTENDIDO", fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                }
            }
        )
    }

    AnimatedVisibility(
        visible = isLiveMode,
        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.scaleIn(initialScale = 0.9f),
        exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.scaleOut(targetScale = 0.9f)
    ) {
        LiveModeOverlay(
            viewModel = viewModel,
            isAetherSpeaking = isAetherSpeaking
        )
    }

    pendingCloudConsent?.let { consentReq ->
        CloudSendConsentDialog(
            request = consentReq,
            isSending = isSendingCloudConsent,
            onSelectProvider = { viewModel.switchCloudConsentProvider(it) },
            onDismiss = { viewModel.dismissCloudConsent() },
            onConfirmSend = { viewModel.confirmAndSendCloudConsent() }
        )
    }
}

@Composable
fun CloudSendConsentDialog(
    request: com.example.security.CloudSendConsentRequest,
    isSending: Boolean,
    onSelectProvider: (com.example.security.CloudProviderChoice) -> Unit,
    onDismiss: () -> Unit,
    onConfirmSend: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!isSending) onDismiss() },
        containerColor = DarkCardBg,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .border(1.dp, StatusAmber.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
            .testTag("cloud_consent_dialog"),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Security,
                    contentDescription = "Permiso de envío a la nube",
                    tint = StatusAmber
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Confirmar envío a la nube",
                    color = TextPrincipal,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "AETHER procesa pantalla y correo en local por defecto. Antes de enviar a la nube (sin herramientas de acción), revisa el contenido exacto ya censurado:",
                    color = TextPrincipal.copy(alpha = 0.85f),
                    fontSize = 12.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    com.example.security.CloudProviderChoice.entries.forEach { provider ->
                        val selected = request.provider == provider
                        OutlinedButton(
                            onClick = { onSelectProvider(provider) },
                            enabled = !isSending,
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (selected) AccentCyan.copy(alpha = 0.2f) else Color.Transparent,
                                contentColor = if (selected) AccentCyan else TextPrincipal
                            ),
                            border = BorderStroke(1.dp, if (selected) AccentCyan else TextPrincipal.copy(alpha = 0.3f)),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text(provider.displayName, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Text(
                    text = request.untrustedContent.redactionSummary.summaryEs(),
                    color = StatusGreen,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium
                )
                if (!request.screenshotBase64.isNullOrBlank()) {
                    Text(
                        text = "• Incluye captura visual adjunta (solo disponible en Gemini).",
                        color = StatusAmber,
                        fontSize = 11.5.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 90.dp, max = 210.dp)
                        .background(BackgroundDark, RoundedCornerShape(10.dp))
                        .border(0.5.dp, AccentCyan.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
                        .padding(10.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = request.redactedPayloadPreview,
                        color = TextPrincipal.copy(alpha = 0.9f),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmSend,
                enabled = !isSending,
                colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BackgroundDark),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("cloud_consent_confirm_button")
            ) {
                if (isSending) {
                    CircularProgressIndicator(
                        color = BackgroundDark,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text("Autorizar y enviar", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isSending,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("cloud_consent_cancel_button")
            ) {
                Text("Mantener local", color = StatusRed)
            }
        }
    )
}

@Composable
fun ChatTabContent(
    viewModel: ChatViewModel,
    messages: List<Message>,
    isRecordingVoice: Boolean,
    listState: androidx.compose.foundation.lazy.LazyListState
) {
    val ephemeralCards by viewModel.ephemeralReadOnlyCards.collectAsStateWithLifecycle()
    val isEmailBusy by viewModel.isEmailBusy.collectAsStateWithLifecycle()

    // Scroll automatically at startup/new message or ephemeral card
    LaunchedEffect(messages.size, ephemeralCards.size) {
        val total = messages.size + ephemeralCards.size
        if (total > 0) {
            listState.animateScrollToItem(total - 1)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(visible = isRecordingVoice) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(StatusRed.copy(alpha = 0.15f))
                    .border(0.5.dp, StatusRed.copy(alpha = 0.3f))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(StatusRed, CircleShape)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "GRABANDO ESPECTRO VOCAL LOCAL...",
                    color = StatusRed,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    letterSpacing = 1.sp
                )
            }
        }

        AnimatedVisibility(visible = isEmailBusy) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AccentCyan.copy(alpha = 0.14f))
                    .border(0.5.dp, AccentCyan.copy(alpha = 0.35f))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator(
                    color = AccentCyan,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(12.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "CONSULTANDO IMAP SSL (READ_ONLY + BODY.PEEK)...",
                    color = AccentCyan,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
            }
        }

        val isInspectingWeb by viewModel.isInspectingWeb.collectAsStateWithLifecycle()
        val inspectedWebContent by viewModel.inspectedWebContent.collectAsStateWithLifecycle()

        AnimatedVisibility(visible = isInspectingWeb) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AccentCyan.copy(alpha = 0.15f))
                    .border(0.5.dp, AccentCyan.copy(alpha = 0.4f))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator(
                    color = AccentCyan,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(12.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "ACCEDIENDO Y LEYENDO CONTENIDO WEB EN VIVO...",
                    color = AccentCyan,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    letterSpacing = 1.sp
                )
            }
        }

        // Quick shortcut to open inspected web viewer if available
        if (inspectedWebContent != null && !isInspectingWeb) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(DarkCardBg)
                    .border(0.5.dp, AccentCyan.copy(alpha = 0.3f))
                    .clickable { viewModel.openWebInspection(inspectedWebContent!!) }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Public,
                        contentDescription = "Web",
                        tint = AccentCyan,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "WEB ACTIVA: ${inspectedWebContent!!.title}",
                        color = TextPrincipal,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "INSPECCIONAR",
                    color = AccentCyan,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(messages, key = { it.id }) { message ->
                ChatBubbleContainer(message)
            }
            items(ephemeralCards, key = { "ephemeral_${it.id}" }) { card ->
                EphemeralReadOnlyCardContainer(
                    card = card,
                    onReadEmail = { uid -> viewModel.readAndSummarizeEmail(uid) },
                    onRequestGemini = { viewModel.requestCloudConsent(card.id, com.example.security.CloudProviderChoice.GEMINI) },
                    onRequestGroq = { viewModel.requestCloudConsent(card.id, com.example.security.CloudProviderChoice.GROQ) },
                    onSaveExplicitly = { viewModel.saveEphemeralCardExplicitly(card.id) },
                    onDismiss = { viewModel.dismissEphemeralCard(card.id) }
                )
            }
        }

        // Action panel row showing shortcuts for read-only tools and live camera
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "ACCESOS: ",
                style = MaterialTheme.typography.labelSmall,
                color = TextPrincipal.copy(alpha = 0.45f)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "📧 NO LEÍDOS",
                    style = MaterialTheme.typography.labelSmall,
                    color = AccentCyan,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable { viewModel.readUnreadEmails() }
                        .border(0.5.dp, AccentCyan, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .testTag("chip_unread_emails")
                )
                Text(
                    text = "🖥️ PANTALLA",
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusGreen,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable { viewModel.sendMessage("lee mi pantalla") }
                        .border(0.5.dp, StatusGreen, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .testTag("chip_read_screen")
                )
                Text(
                    text = "📷 ENTORNO",
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusAmber,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable { viewModel.triggerCameraAction("describe lo que ves") }
                        .border(0.5.dp, StatusAmber, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .testTag("chip_camera_describe")
                )
            }
        }
    }
}

@Composable
fun EphemeralReadOnlyCardContainer(
    card: ChatViewModel.EphemeralReadOnlyCard,
    onReadEmail: (Long) -> Unit,
    onRequestGemini: () -> Unit,
    onRequestGroq: () -> Unit,
    onSaveExplicitly: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        color = Color(0xFF141E2E),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, StatusAmber.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ephemeral_card_${card.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = card.title,
                        color = AccentCyan,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = "${card.engineLabel} · ${if (card.savedExplicitly) "Guardado explícitamente" else "Temporal (sin guardar en Room)"}",
                        color = StatusAmber,
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Cerrar tarjeta temporal",
                        tint = TextPrincipal.copy(alpha = 0.6f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            if (card.userPrompt.isNotBlank()) {
                Text(
                    text = card.userPrompt,
                    color = TextPrincipal.copy(alpha = 0.7f),
                    fontSize = 12.sp
                )
            }
            Text(
                text = card.answerText,
                color = TextPrincipal,
                fontSize = 13.5.sp,
                lineHeight = 1.45.em
            )

            if (card.emailSummaries.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    card.emailSummaries.take(8).forEachIndexed { idx, mail ->
                        Surface(
                            color = BackgroundDark.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(0.5.dp, AccentCyan.copy(alpha = 0.3f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${idx + 1}. ${mail.subject}",
                                        color = TextPrincipal,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${mail.from} · ${mail.sentDateLabel}",
                                        color = TextPrincipal.copy(alpha = 0.6f),
                                        fontSize = 10.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                TextButton(
                                    onClick = { onReadEmail(mail.uid) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Resumir", color = AccentCyan, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            if (card.untrustedContent != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onRequestGemini,
                        border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Pedir permiso Gemini", fontSize = 11.sp, color = AccentCyan, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onRequestGroq,
                        border = BorderStroke(1.dp, StatusAmber.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Pedir permiso Groq", fontSize = 11.sp, color = StatusAmber, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (!card.savedExplicitly) {
                    OutlinedButton(
                        onClick = onSaveExplicitly,
                        border = BorderStroke(1.dp, StatusGreen.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Guarda esto en memoria (opcional)", fontSize = 11.5.sp, color = StatusGreen)
                    }
                }
            }
        }
    }
}

data class ProjectedNode(val activeIndex: Int, val screenX: Float, val screenY: Float, val z: Float, val scale: Float)

@Composable
fun WorldModelGraph(nodes: List<com.example.model.NodeItem>) {
    if (nodes.isEmpty()) {
        Box(modifier = Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
            Text("NO HAY NODOS ACTIVOS", color = TextPrincipal.copy(alpha = 0.5f), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        }
        return
    }

    // Project live conversational nodes + highest-weight core nodes so the 3D sphere visibly reacts in real time
    val projectedList = remember(nodes) {
        val activeInDialogue = nodes.filter { it.source != "base" || it.updatedAtMs > 0L }
            .sortedWith(compareByDescending<com.example.model.NodeItem> { it.updatedAtMs }.thenByDescending { it.weight })
            .take(18)
        val remainingSlots = (28 - activeInDialogue.size).coerceAtLeast(10)
        val core = nodes.filter { n -> activeInDialogue.none { it.name == n.name } }
            .sortedByDescending { it.weight }
            .take(remainingSlots)
        (activeInDialogue + core).sortedWith(
            compareByDescending<com.example.model.NodeItem> { it.updatedAtMs > 0L }
                .thenByDescending { it.updatedAtMs }
                .thenByDescending { it.weight }
        )
    }
    val latestUpdatedMs = remember(projectedList) {
        projectedList.maxOfOrNull { it.updatedAtMs } ?: 0L
    }

    val infiniteTransition = rememberInfiniteTransition(label = "sphere")
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = Math.PI.toFloat() * 2f,
        animationSpec = infiniteRepeatable(
            animation = tween(20000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "rotation"
    )
    val livePulse by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "livePulse"
    )

    BoxWithConstraints(modifier = Modifier.fillMaxWidth().height(260.dp)) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        val centerX = widthPx / 2f
        val centerY = heightPx / 2f
        // Leave room for text labels around the edges
        val radius = (heightPx / 2f) - 60f
        
        val dpWidth = maxWidth
        val dpHeight = maxHeight
        val dpCenterX = dpWidth / 2
        val dpCenterY = dpHeight / 2
        val dpRadius = (dpHeight / 2) - 30.dp

        val numNodes = projectedList.size
        val phi = Math.PI * (3 - Math.sqrt(5.0))

        val projectedNodes = remember(projectedList, rotation) {
            projectedList.mapIndexed { index, _ ->
                val y = 1f - (index / maxOf(1f, numNodes - 1f)) * 2f
                val radiusAtY = Math.sqrt(maxOf(0.0, 1.0 - y * y)).toFloat()
                val theta = phi * index
                
                val baseX = (Math.cos(theta) * radiusAtY).toFloat()
                val baseZ = (Math.sin(theta) * radiusAtY).toFloat()
                
                val rotatedX = baseX * Math.cos(rotation.toDouble()).toFloat() - baseZ * Math.sin(rotation.toDouble()).toFloat()
                val rotatedZ = baseX * Math.sin(rotation.toDouble()).toFloat() + baseZ * Math.cos(rotation.toDouble()).toFloat()
                
                val scale = 1.0f / (1.2f + rotatedZ * 0.4f)
                val screenX = rotatedX * scale
                val screenY = y * scale
                
                ProjectedNode(index, screenX, screenY, rotatedZ, scale)
            }
        }

        // Connections
        Canvas(modifier = Modifier.fillMaxSize()) {
            for (i in 0 until numNodes) {
                val node1 = projectedNodes[i]
                val p1 = Offset(centerX + node1.screenX * radius, centerY + node1.screenY * radius)
                
                for (j in 1..2) {
                    if (numNodes > j) {
                        val nextIdx = (i + j) % numNodes
                        val node2 = projectedNodes[nextIdx]
                        val p2 = Offset(centerX + node2.screenX * radius, centerY + node2.screenY * radius)
                        
                        val avgZ = (node1.z + node2.z) / 2f
                        val lineAlpha = if (avgZ > 0) 0.10f else 0.35f
                        val isLiveEdge = projectedList[i].updatedAtMs > 0L || projectedList[nextIdx].updatedAtMs > 0L
                        val lineColor = when {
                            projectedList[i].source != "base" || projectedList[nextIdx].source != "base" ->
                                StatusGreen.copy(alpha = lineAlpha + 0.14f)
                            isLiveEdge -> StatusAmber.copy(alpha = lineAlpha + 0.10f)
                            else -> AccentCyan.copy(alpha = lineAlpha)
                        }

                        drawLine(
                            color = lineColor,
                            start = p1,
                            end = p2,
                            strokeWidth = if (isLiveEdge) 1.5.dp.toPx() else 1.dp.toPx()
                        )
                    }
                }
            }
        }

        // Nodes
        val sortedNodes = projectedNodes.sortedByDescending { it.z }
        sortedNodes.forEach { projectedNode ->
            val node = projectedList[projectedNode.activeIndex]
            val xOffset = dpCenterX + (dpRadius * projectedNode.screenX)
            val yOffset = dpCenterY + (dpRadius * projectedNode.screenY)
            val zScale = projectedNode.scale
            val isLiveRecent = node.updatedAtMs > 0L && latestUpdatedMs > 0L && (latestUpdatedMs - node.updatedAtMs) <= 30_000L
            val nodeColor = when {
                node.source != "base" -> StatusGreen
                node.updatedAtMs > 0L -> StatusAmber
                node.type == "entity" -> StatusAmber
                else -> AccentCyan
            }

            Box(
                modifier = Modifier
                    .offset(x = xOffset - 42.dp, y = yOffset - 22.dp)
                    .width(84.dp)
                    .height(44.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.scale(zScale)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isLiveRecent) {
                            Box(
                                modifier = Modifier
                                    .size(16.dp + (node.weight.coerceAtMost(4.0f) * 2).dp)
                                    .clip(CircleShape)
                                    .border(1.5.dp, nodeColor.copy(alpha = livePulse), CircleShape)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(10.dp + (node.weight.coerceAtMost(4.0f) * 2).dp)
                                .clip(CircleShape)
                                .background(nodeColor)
                                .border(1.dp, BackgroundDark, CircleShape)
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = node.name,
                        color = when {
                            node.source != "base" -> StatusGreen
                            node.updatedAtMs > 0L -> StatusAmber
                            else -> TextPrincipal
                        },
                        fontWeight = if (isLiveRecent) FontWeight.Bold else FontWeight.Normal,
                        fontSize = 9.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontFamily = FontFamily.Monospace,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
fun MindTabContent(viewModel: ChatViewModel) {
    val curiosity by viewModel.curiosity.collectAsStateWithLifecycle()
    val fatigue by viewModel.fatigue.collectAsStateWithLifecycle()
    val engagement by viewModel.engagement.collectAsStateWithLifecycle()
    val confidence by viewModel.confidence.collectAsStateWithLifecycle()
    val selfNarrative by viewModel.selfNarrative.collectAsStateWithLifecycle()
    val nodes by viewModel.nodes.collectAsStateWithLifecycle()
    val introspections by viewModel.introspections.collectAsStateWithLifecycle()
    val reflectionRules by viewModel.reflectionRules.collectAsStateWithLifecycle()
    val totalExchanges by viewModel.totalExchanges.collectAsStateWithLifecycle()
    val totalSessions by viewModel.totalSessions.collectAsStateWithLifecycle()
    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    val isThinking by viewModel.isCustomLookActive.collectAsStateWithLifecycle()
    
    var nodeFilterMode by remember { mutableStateOf("ALL") }
    var selectedNodeName by remember { mutableStateOf<String?>(null) }

    val learnedNodesCount = remember(nodes) { nodes.count { it.source != "base" } }
    val activeDialogueCount = remember(nodes) { nodes.count { it.updatedAtMs > 0L } }
    val latestLiveNode = remember(nodes) { nodes.filter { it.updatedAtMs > 0L }.maxByOrNull { it.updatedAtMs } }

    val filteredNodes = remember(nodes, nodeFilterMode) {
        when (nodeFilterMode) {
            "LIVE" -> nodes.filter { it.updatedAtMs > 0L }
                .sortedWith(compareByDescending<com.example.model.NodeItem> { it.updatedAtMs }.thenByDescending { it.weight })
            "LEARNED" -> nodes.filter { it.source != "base" }
                .sortedWith(compareByDescending<com.example.model.NodeItem> { it.updatedAtMs }.thenByDescending { it.weight })
            "TOP" -> nodes.sortedByDescending { it.weight }.take(24)
            else -> nodes.sortedWith(
                compareByDescending<com.example.model.NodeItem> { it.updatedAtMs > 0L }
                    .thenByDescending { it.updatedAtMs }
                    .thenByDescending { it.source != "base" }
                    .thenByDescending { it.weight }
            )
        }
    }
    val inspectedNode = remember(nodes, selectedNodeName, latestLiveNode) {
        selectedNodeName?.let { name -> nodes.firstOrNull { it.name == name } }
            ?: latestLiveNode
            ?: nodes.firstOrNull { it.source != "base" }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        // Activity Indicators with documented formulas (F8)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.5.dp, AccentCyan.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "INDICADORES DE ACTIVIDAD (Fórmulas Documentadas)",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = AccentCyan,
                        fontSize = 11.sp,
                        letterSpacing = 1.sp
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProgressIndicatorRow("CURIOSIDAD", curiosity, AccentCyan)
                        ProgressIndicatorRow("COMPROMISO (Engagement)", engagement, StatusGreen)
                        ProgressIndicatorRow("FATIGA OPERATIVA", fatigue, StatusAmber)
                        ProgressIndicatorRow("CONFIANZA EPISTÉMICA", confidence, StatusGreen)
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(BackgroundDark, RoundedCornerShape(8.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        com.example.manager.SelfModelBuilder.ACTIVITY_INDICATOR_FORMULAS.forEach { formula ->
                            Text(
                                text = "• $formula",
                                color = TextPrincipal.copy(alpha = 0.6f),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp,
                                lineHeight = 1.3.em
                            )
                        }
                    }
                }
            }
        }

        // Self narrative block
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.5.dp, AccentCyan.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "AUTO-MODELO NARRATIVO (ESTADO REAL)",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = AccentCyan,
                            fontSize = 11.sp,
                            letterSpacing = 1.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(AccentCyan.copy(alpha = 0.12f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "Sesión $totalSessions · $totalExchanges intercambios · Perfil: ${userProfile.name}",
                                color = AccentCyan,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = selfNarrative,
                        color = TextPrincipal.copy(alpha = 0.85f),
                        fontSize = 12.sp,
                        lineHeight = 1.6.em,
                        fontFamily = FontFamily.SansSerif
                    )
                }
            }
        }

        // Semantic World Graph concepts Row
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.5.dp, AccentCyan.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "GRAFO SEMÁNTICO LOCAL (Nodos mundanos)",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = AccentCyan,
                            fontSize = 11.sp,
                            letterSpacing = 1.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (learnedNodesCount > 0) StatusGreen.copy(alpha = 0.15f)
                                    else AccentCyan.copy(alpha = 0.12f)
                                )
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "${nodes.size} NODOS · +$learnedNodesCount NUEVOS",
                                color = if (learnedNodesCount > 0 || activeDialogueCount > 0) StatusGreen else AccentCyan,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (latestLiveNode != null) {
                            "En vivo: '${latestLiveNode.name}' actualizado en diálogo (peso ${String.format("%.2f", latestLiveNode.weight)}). $activeDialogueCount nodo(s) evolucionados."
                        } else {
                            "Verde: adquiridos en diálogo · Ámbar: activados/entidades · Cian: núcleo base."
                        },
                        color = if (latestLiveNode != null) StatusGreen.copy(alpha = 0.9f) else TextPrincipal.copy(alpha = 0.55f),
                        fontSize = 10.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    // Semantic World Graph
                    WorldModelGraph(nodes = nodes)

                    Spacer(modifier = Modifier.height(10.dp))

                    // Filter chips
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val filters = listOf(
                            Triple("ALL", "Todos (${nodes.size})", "nodes_filter_all"),
                            Triple("LIVE", "En vivo ($activeDialogueCount)", "nodes_filter_live"),
                            Triple("LEARNED", "Aprendidos ($learnedNodesCount)", "nodes_filter_learned"),
                            Triple("TOP", "Mayor peso", "nodes_filter_top")
                        )
                        items(filters) { (key, label, tag) ->
                            val selected = nodeFilterMode == key
                            FilterChip(
                                selected = selected,
                                onClick = { nodeFilterMode = key },
                                label = {
                                    Text(
                                        text = label,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AccentCyan.copy(alpha = 0.2f),
                                    selectedLabelColor = AccentCyan,
                                    containerColor = BackgroundDark,
                                    labelColor = TextPrincipal.copy(alpha = 0.7f)
                                ),
                                modifier = Modifier.testTag(tag)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    if (filteredNodes.isEmpty()) {
                        Text(
                            text = "Aún no hay nodos en este filtro. Envía un mensaje en CHAT para ver los nodos mundanos cambiar en tiempo real.",
                            color = TextPrincipal.copy(alpha = 0.55f),
                            fontSize = 11.sp,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    } else {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(filteredNodes, key = { it.name }) { node ->
                                val isLearned = node.source != "base"
                                val isLiveTouched = node.updatedAtMs > 0L
                                val isSelected = inspectedNode?.name == node.name
                                val badgeColor = when {
                                    isLearned -> StatusGreen
                                    isLiveTouched || node.type == "entity" -> StatusAmber
                                    else -> AccentCyan
                                }
                                Surface(
                                    onClick = {
                                        selectedNodeName = if (selectedNodeName == node.name) null else node.name
                                    },
                                    color = if (isSelected) badgeColor.copy(alpha = 0.18f) else BackgroundDark,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (isSelected) badgeColor else badgeColor.copy(alpha = 0.35f)
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("world_node_${node.name.lowercase().replace(" ", "_")}")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .background(badgeColor, CircleShape)
                                        )
                                        Column {
                                            Text(
                                                text = node.name,
                                                color = when {
                                                    isLearned -> StatusGreen
                                                    isLiveTouched -> StatusAmber
                                                    else -> TextPrincipal
                                                },
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                            Text(
                                                text = "${if (isLiveTouched && !isLearned) "en vivo" else node.source} · peso ${String.format("%.1f", node.weight)}",
                                                color = TextPrincipal.copy(alpha = 0.55f),
                                                fontSize = 9.sp,
                                                fontFamily = FontFamily.Monospace
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (inspectedNode != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(BackgroundDark, RoundedCornerShape(8.dp))
                                .border(0.5.dp, AccentCyan.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                                .padding(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = inspectedNode.name,
                                    color = when {
                                        inspectedNode.source != "base" -> StatusGreen
                                        inspectedNode.updatedAtMs > 0L -> StatusAmber
                                        else -> AccentCyan
                                    },
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                )
                                Text(
                                    text = if (selectedNodeName == null && inspectedNode.updatedAtMs > 0L) {
                                        "EN VIVO · ${inspectedNode.source.uppercase()}"
                                    } else {
                                        "${inspectedNode.type.uppercase()} · ${inspectedNode.source.uppercase()}"
                                    },
                                    color = StatusAmber,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 9.sp
                                )
                            }
                            if (inspectedNode.summary.isNotBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = inspectedNode.summary,
                                    color = TextPrincipal.copy(alpha = 0.85f),
                                    fontSize = 11.sp,
                                    lineHeight = 1.4.em
                                )
                            }
                        }
                    }
                }
            }
        }

        // Introspections list & interactive Think trigger
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.5.dp, AccentCyan.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "MOTOR DE INTROSPECCIÓN (Auto-reflexiones)",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = AccentCyan,
                            fontSize = 11.sp,
                            letterSpacing = 1.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "${introspections.size} ACTIVAS",
                            color = StatusAmber,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = "Aether actualiza estas reflexiones en tiempo real integrando conversaciones, búsquedas y nuevos nodos adquiridos.",
                        color = TextPrincipal.copy(alpha = 0.6f),
                        fontSize = 11.sp
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    // Buttons to trigger introspections
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = { viewModel.submitIntrospection("existential") },
                            enabled = !isThinking,
                            colors = ButtonDefaults.buttonColors(containerColor = AccentCyan.copy(alpha = 0.12f), contentColor = AccentCyan),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("introspection_existential_button"),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                        ) {
                            Text("FILOSÓFICO", fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = { viewModel.submitIntrospection("self_check") },
                            enabled = !isThinking,
                            colors = ButtonDefaults.buttonColors(containerColor = StatusGreen.copy(alpha = 0.12f), contentColor = StatusGreen),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("introspection_self_check_button"),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                        ) {
                            Text("AUTODIAG", fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = { viewModel.submitIntrospection("world_model") },
                            enabled = !isThinking,
                            colors = ButtonDefaults.buttonColors(containerColor = StatusAmber.copy(alpha = 0.12f), contentColor = StatusAmber),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("introspection_world_model_button"),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                        ) {
                            Text("MODELOMUNDO", fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    if (isThinking) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(60.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = AccentCyan, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            introspections.forEach { thought ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(BackgroundDark, RoundedCornerShape(6.dp))
                                        .padding(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(
                                                text = "[${thought.type.uppercase()}]",
                                                color = StatusAmber,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 9.sp
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(3.dp))
                                                    .background(AccentCyan.copy(alpha = 0.12f))
                                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                                            ) {
                                                Text(
                                                    text = thought.source.uppercase(),
                                                    color = AccentCyan,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 8.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                        Text(
                                            text = thought.timestamp,
                                            color = TextPrincipal.copy(alpha = 0.45f),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.sp
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = thought.content,
                                        color = TextPrincipal,
                                        fontSize = 12.sp,
                                        lineHeight = 1.5.em
                                    )
                                    if (thought.relatedConcepts.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        LazyRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            items(thought.relatedConcepts.take(4)) { concept ->
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(StatusGreen.copy(alpha = 0.12f))
                                                        .border(0.5.dp, StatusGreen.copy(alpha = 0.35f), RoundedCornerShape(4.dp))
                                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                                ) {
                                                    Text(
                                                        text = concept,
                                                        color = StatusGreen,
                                                        fontFamily = FontFamily.Monospace,
                                                        fontSize = 9.sp
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Structured Reflection Rules persisted in Room (F3)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.5.dp, AccentCyan.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "REGLAS DE AUTORREFLEXIÓN ACTIVAS (${reflectionRules.size})",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = AccentCyan,
                        fontSize = 11.sp,
                        letterSpacing = 1.sp
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    if (reflectionRules.isEmpty()) {
                        Text(
                            text = "Todavía no hay reglas derivadas de autorreflexión.",
                            color = TextPrincipal.copy(alpha = 0.55f),
                            fontSize = 11.sp
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            reflectionRules.forEach { rule ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(BackgroundDark, RoundedCornerShape(8.dp))
                                        .border(0.5.dp, StatusGreen.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                                        .padding(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "[${rule.conditionType}] -> ${rule.actionType}",
                                            color = StatusAmber,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.sp
                                        )
                                        Text(
                                            text = "Veces aplicada: ${rule.timesApplied}",
                                            color = StatusGreen,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.sp
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = rule.actionDirective,
                                        color = TextPrincipal.copy(alpha = 0.9f),
                                        fontSize = 11.sp,
                                        lineHeight = 1.4.em
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "Origen: ${rule.origin}",
                                        color = TextPrincipal.copy(alpha = 0.5f),
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 9.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun VeritasTabContent(viewModel: ChatViewModel) {
    val coreIntegrity by viewModel.coreIntegrity.collectAsStateWithLifecycle()
    val protectedFiles by viewModel.protectedFiles.collectAsStateWithLifecycle()
    val protectedFunctions by viewModel.protectedFunctions.collectAsStateWithLifecycle()
    val kbQueryResult by viewModel.kbQueryResult.collectAsStateWithLifecycle()
    val automejoraLogs by viewModel.automejoraLogs.collectAsStateWithLifecycle()
    val isOptimizing by viewModel.isOptimizing.collectAsStateWithLifecycle()

    var searchQuery by remember { mutableStateOf("") }
    val keyboardController = LocalSoftwareKeyboardController.current

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        // Veritas Integrity Info Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.5.dp, AccentCyan.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "MOTOR DE VERDAD (aether_veritas.py)",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = AccentCyan,
                        fontSize = 11.sp,
                        letterSpacing = 1.sp
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(StatusGreen.copy(alpha = 0.08f), RoundedCornerShape(6.dp))
                            .border(0.5.dp, StatusGreen.copy(alpha = 0.3f), RoundedCornerShape(6.dp))
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Security,
                            contentDescription = "Shield Locked",
                            tint = StatusGreen,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "NÚCLEO INMUTABLE INTEGRADO",
                                color = StatusGreen,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                            Text(
                                text = "Veritas protege el código de optimizaciones falsas e intrusiones externas. Reglas inmutables activas.",
                                color = TextPrincipal.copy(alpha = 0.7f),
                                fontSize = 11.sp
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Protected Assets Lists
                    Text(
                        text = "🔒 ARCHIVOS PROTEGIDOS (Inmodificables)",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = TextPrincipal.copy(alpha = 0.5f),
                        fontSize = 10.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = protectedFiles.joinToString(separator = ", "),
                        fontFamily = FontFamily.Monospace,
                        color = StatusAmber,
                        fontSize = 11.sp
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = "🔒 FUNCIONES PROTEGIDAS DEL NÚCLEO",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = TextPrincipal.copy(alpha = 0.5f),
                        fontSize = 10.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = protectedFunctions.joinToString(separator = "(), ") + "()",
                        fontFamily = FontFamily.Monospace,
                        color = StatusAmber,
                        fontSize = 11.sp
                    )
                }
            }
        }

        // ConStan verified KB inquiry widget
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.5.dp, AccentCyan.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "INTERROGAR BASE DE CONOCIMIENTO (ConStan / DLE RAE / Apps)",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = AccentCyan,
                        fontSize = 11.sp,
                        letterSpacing = 1.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Accede directamente a bases verificadas: Diccionario de la Lengua Española (DLE / RAE), física teórica (ConStan / Hayward), IA 2026 y aplicaciones locales.",
                        color = TextPrincipal.copy(alpha = 0.5f),
                        fontSize = 11.sp
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Escribe Planck, ataraxia, serendipia...", fontSize = 12.sp, color = TextPrincipal.copy(alpha = 0.4f)) },
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = BackgroundDark,
                                unfocusedContainerColor = BackgroundDark,
                                focusedTextColor = TextPrincipal,
                                cursorColor = AccentCyan,
                                focusedIndicatorColor = AccentCyan
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                viewModel.queryVeritasKb(searchQuery)
                                keyboardController?.hide()
                            })
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Button(
                            onClick = {
                                viewModel.queryVeritasKb(searchQuery)
                                keyboardController?.hide()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BackgroundDark),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) {
                            Text("CONOCER", fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Quick suggestion pills
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val sampleQueries = listOf("https://es.wikipedia.org/wiki/Ciencia", "ataraxia", "serendipia", "inmarcesible", "oxímoron", "resiliencia", "acentuación", "Planck", "Hayward", "de Sitter")
                        items(sampleQueries) { sample ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = BackgroundDark,
                                border = BorderStroke(0.5.dp, AccentCyan.copy(alpha = 0.35f)),
                                modifier = Modifier.clickable {
                                    searchQuery = sample
                                    viewModel.queryVeritasKb(sample)
                                }
                            ) {
                                Text(
                                    text = sample,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = AccentCyan,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    kbQueryResult?.let { result ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(BackgroundDark, RoundedCornerShape(6.dp))
                                .border(0.5.dp, AccentCyan.copy(alpha = 0.3f), RoundedCornerShape(6.dp))
                                .padding(10.dp)
                        ) {
                            Text(
                                text = result,
                                color = TextPrincipal,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                lineHeight = 1.5.em
                            )
                        }
                    }
                }
            }
        }

        // Dedicated Diccionario de la Lengua Española (DLE / RAE) Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.5.dp, StatusAmber.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Book,
                            contentDescription = "DLE RAE",
                            tint = StatusAmber,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "DICCIONARIO DE LA LENGUA ESPAÑOLA (DLE / RAE)",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = StatusAmber,
                            fontSize = 11.sp,
                            letterSpacing = 1.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Base léxica oficial integrada en la memoria local: ${SpanishDictionary.getWordCount()} vocablos con etimología, acepciones, sinónimos y compendio normativo de la RAE.",
                        color = TextPrincipal.copy(alpha = 0.6f),
                        fontSize = 11.sp
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = "COMPENDIO GRAMATICAL Y ORTOGRÁFICO:",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        color = TextPrincipal.copy(alpha = 0.45f)
                    )
                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                searchQuery = "acentuación"
                                viewModel.queryVeritasKb("acentuación")
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                            border = BorderStroke(0.5.dp, StatusAmber.copy(alpha = 0.4f))
                        ) {
                            Text("Acentuación", fontSize = 10.sp, color = StatusAmber, fontFamily = FontFamily.Monospace)
                        }

                        OutlinedButton(
                            onClick = {
                                searchQuery = "puntuación"
                                viewModel.queryVeritasKb("puntuación")
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                            border = BorderStroke(0.5.dp, StatusAmber.copy(alpha = 0.4f))
                        ) {
                            Text("Puntuación", fontSize = 10.sp, color = StatusAmber, fontFamily = FontFamily.Monospace)
                        }

                        OutlinedButton(
                            onClick = {
                                searchQuery = "figuras retóricas"
                                viewModel.queryVeritasKb("figuras retóricas")
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                            border = BorderStroke(0.5.dp, StatusAmber.copy(alpha = 0.4f))
                        ) {
                            Text("Figuras", fontSize = 10.sp, color = StatusAmber, fontFamily = FontFamily.Monospace)
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                searchQuery = "locuciones latinas"
                                viewModel.queryVeritasKb("locuciones latinas")
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                            border = BorderStroke(0.5.dp, StatusAmber.copy(alpha = 0.4f))
                        ) {
                            Text("Loc. Latinas", fontSize = 10.sp, color = StatusAmber, fontFamily = FontFamily.Monospace)
                        }

                        Button(
                            onClick = {
                                val randomWord = SpanishDictionary.getRandomWord()?.word ?: "ataraxia"
                                searchQuery = randomWord
                                viewModel.queryVeritasKb(randomWord)
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = StatusAmber, contentColor = BackgroundDark),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                        ) {
                            Text("🎲 Palabra al Azar", fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
        }

        // Veritas Controlled Automejora loop terminal simulation
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.5.dp, AccentCyan.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "VERIFICADOR Y PRE-VALIDACIÓN CONTROLADA",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = AccentCyan,
                            fontSize = 11.sp,
                            letterSpacing = 1.sp
                        )
                        Icon(
                            imageVector = Icons.Default.CloudSync,
                            contentDescription = null,
                            tint = AccentCyan.copy(alpha = 0.5f),
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = "Verifica el núcleo inmutable y genera o pre-valida propuestas en cola. Ningún cambio se aplica sin tu aprobación explícita en 'Mejoras'.",
                        color = TextPrincipal.copy(alpha = 0.5f),
                        fontSize = 11.sp
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Button(
                        onClick = { viewModel.executeAutomejora() },
                        enabled = !isOptimizing,
                        colors = ButtonDefaults.buttonColors(containerColor = StatusGreen, contentColor = BackgroundDark),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isOptimizing) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(color = BackgroundDark, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("VERIFICANDO NÚCLEO Y PROPUESTAS...", fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                            }
                        } else {
                            Text("VERIFICAR NÚCLEO Y ESCANEAR MEJORAS", fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    if (automejoraLogs.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(BackgroundDark, RoundedCornerShape(6.dp))
                                .border(0.5.dp, StatusGreen.copy(alpha = 0.25f), RoundedCornerShape(6.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            automejoraLogs.forEach { log ->
                                Text(
                                    text = log,
                                    color = if (log.contains("✅") || log.contains("exitosamente")) StatusGreen else if (log.contains("⚡") || log.contains("MEJORA")) AccentCyan else TextPrincipal,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    lineHeight = 1.4.em
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AgentsTabContent(viewModel: ChatViewModel) {
    val lastTool by viewModel.lastTriggeredTool.collectAsStateWithLifecycle()
    val toolArg by viewModel.lastToolArg.collectAsStateWithLifecycle()
    val confidence by viewModel.toolConfidence.collectAsStateWithLifecycle()
    val output by viewModel.toolOutput.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        // Explanatory note card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.5.dp, AccentCyan.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "SISTEMA DE AGENTES COGNITIVOS (aether_agents.py)",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = AccentCyan,
                        fontSize = 11.sp,
                        letterSpacing = 1.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "El detector de intenciones capta y evalúa consultas verbales del usuario para delegar tareas dinámicas en sub-scripts de Python locales de manera directa.",
                        color = TextPrincipal.copy(alpha = 0.7f),
                        fontSize = 11.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { viewModel.selectTab(AetherTab.OPERATIONS) },
                        border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.45f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentCyan),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("agents_open_operations_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ReceiptLong,
                            contentDescription = "Abrir registro de operaciones",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "VER REGISTRO DE OPERACIONES VERIFICADAS",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        )
                    }
                }
            }
        }

        // Active command preset microchips
        item {
            Column {
                Text(
                    text = "PRESIONA PARA PROBAR COMANDO DE AGENTE:",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = TextPrincipal.copy(alpha = 0.5f),
                    fontSize = 10.sp,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                )

                val queries = listOf(
                    "pon Bohemian Rhapsody de Queen en YouTube",
                    "reproduce el vídeo de cómo hacer tortilla de patatas",
                    "ponme música de Estopa en YouTube Music",
                    "Busca dispositivos cercanos por Wi-Fi y Bluetooth",
                    "Imprime un resumen de estado con Aether",
                    "Muestra la galería ordenada por carpetas",
                    "Ordena la galería por tamaño",
                    "Describe las fotos de la galería",
                    "Lee el enlace https://es.wikipedia.org/wiki/Inteligencia_artificial",
                    "Busca en la web últimas noticias científicas 2026",
                    "1-Calculadora",
                    "2-Reloj y fecha",
                    "3-Física",
                    "4-Galería",
                    "4b-Dispositivos",
                    "5-Google Maps",
                    "6-Abrir App",
                    "7-JARVIS System",
                    "Actualiza todas las bases de datos",
                    "Lista las aplicaciones"
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    queries.forEach { query ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(DarkCardBg)
                                .border(0.5.dp, AccentCyan.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                                .clickable { viewModel.sendMessage(query) }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Launch,
                                contentDescription = null,
                                tint = AccentCyan,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "\"$query\"",
                                color = TextPrincipal,
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace,
                                overflow = TextOverflow.Ellipsis,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // Active tool terminal
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.5.dp, AccentCyan.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "SALIDA DEL DETECTOR JNI / PYTHON BRIDGE",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = AccentCyan,
                        fontSize = 11.sp,
                        letterSpacing = 1.sp
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("HERRAMIENTA ACTIVADA:", fontSize = 9.sp, color = TextPrincipal.copy(alpha = 0.5f), fontFamily = FontFamily.Monospace)
                            Text(
                                text = lastTool?.uppercase() ?: "NINGUNA",
                                color = if (lastTool == "Nulo" || lastTool == null) TextPrincipal else StatusAmber,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("CONFIABILIDAD DETECTOR:", fontSize = 9.sp, color = TextPrincipal.copy(alpha = 0.5f), fontFamily = FontFamily.Monospace)
                            Text(
                                text = if (confidence > 0f) "${String.format("%.0f%%", confidence * 100)}" else "0.0%",
                                color = if (confidence > 0.8f) StatusGreen else TextPrincipal,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text("ARGUMENTOS EXTRAÍDOS:", fontSize = 9.sp, color = TextPrincipal.copy(alpha = 0.5f), fontFamily = FontFamily.Monospace)
                    Text(
                        text = toolArg ?: "Ninguno",
                        color = TextPrincipal,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Text("TERMINAL CONSOLA OUT (Aether Python Module):", fontSize = 9.sp, color = TextPrincipal.copy(alpha = 0.5f), fontFamily = FontFamily.Monospace)
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(BackgroundDark, RoundedCornerShape(6.dp))
                            .border(0.5.dp, AccentCyan.copy(alpha = 0.25f), RoundedCornerShape(6.dp))
                            .padding(10.dp)
                    ) {
                        Text(
                            text = output ?: "Sin datos de comando.",
                            color = TextPrincipal,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 1.5.em
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun OperationsLogTabContent(viewModel: ChatViewModel) {
    val actionReceipts by viewModel.actionReceipts.collectAsStateWithLifecycle()
    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    val totalExchanges by viewModel.totalExchanges.collectAsStateWithLifecycle()
    val totalSessions by viewModel.totalSessions.collectAsStateWithLifecycle()
    val dateFormatter = remember { SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.5.dp, AccentCyan.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "REGISTRO DE OPERACIONES VERIFICADAS (ActionReceipts)",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = AccentCyan,
                        fontSize = 11.sp,
                        letterSpacing = 1.sp
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Perfil activo: ${userProfile.name} (${userProfile.language.uppercase()}) · Fuente: ${userProfile.explicitSource}",
                        color = TextPrincipal.copy(alpha = 0.85f),
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Contadores Room -> Sesiones: $totalSessions · Intercambios: $totalExchanges · Recibos: ${actionReceipts.size}",
                        color = StatusGreen,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                }
            }
        }

        if (actionReceipts.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Sin operaciones registradas todavía. Las acciones reales de memoria, perfil, agentes o bloqueos de VeritasGate aparecerán aquí con su hora, tipo y resultado.",
                        color = TextPrincipal.copy(alpha = 0.65f),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        } else {
            items(actionReceipts, key = { "${it.id}_${it.receiptCode}" }) { receipt ->
                val statusColor = if (receipt.ok) StatusGreen else StatusRed
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(0.5.dp, statusColor.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
                        .testTag("operation_receipt_${receipt.receiptCode}")
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${receipt.actionType.uppercase()} · ${receipt.receiptCode}",
                                color = AccentCyan,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(statusColor.copy(alpha = 0.16f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (receipt.ok) "OK (${receipt.rowsAffected} fila/s)" else "BLOQUEADO/0 FILAS",
                                    color = statusColor,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.sp
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Hora: ${dateFormatter.format(Date(receipt.timestampMs))} · Objetivo: ${receipt.target.ifBlank { "(ninguno)" }}",
                            color = TextPrincipal.copy(alpha = 0.6f),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = receipt.detail,
                            color = TextPrincipal.copy(alpha = 0.9f),
                            fontSize = 11.5.sp,
                            lineHeight = 1.4.em
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun VisionTabContent(viewModel: ChatViewModel) {
    val selectedCamera by viewModel.selectedCamera.collectAsStateWithLifecycle()
    val cameras by viewModel.cameras.collectAsStateWithLifecycle()
    val visions by viewModel.visions.collectAsStateWithLifecycle()
    val isLooking by viewModel.isCustomLookActive.collectAsStateWithLifecycle()
    val visionEngineStatus by viewModel.visionEngineStatus.collectAsStateWithLifecycle()
    val connectionMode by viewModel.connectionMode.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val cameraPermissionState = rememberPermissionState(android.Manifest.permission.CAMERA)
    var autoAnalyzeOnGrant by remember { mutableStateOf(false) }

    LaunchedEffect(cameraPermissionState.status.isGranted, autoAnalyzeOnGrant) {
        if (cameraPermissionState.status.isGranted && autoAnalyzeOnGrant) {
            autoAnalyzeOnGrant = false
            kotlinx.coroutines.delay(500)
            viewModel.triggerCameraVision()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Visor óptico persistente (no se desvincula al hacer scroll en el historial)
        Card(
            colors = CardDefaults.cardColors(containerColor = DarkCardBg),
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .border(0.5.dp, AccentCyan.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
        ) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (cameraPermissionState.status.isGranted) {
                    AetherCameraPreview(
                        viewModel = viewModel,
                        useFrontCamera = selectedCamera.contains("Front") || selectedCamera.contains("Frontal"),
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(BackgroundDark),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(16.dp)) {
                            Icon(
                                imageVector = Icons.Default.VideocamOff,
                                contentDescription = "Cámara desactivada",
                                tint = StatusAmber.copy(alpha = 0.6f),
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "CANAL ÓPTICO EN REPOSO",
                                fontFamily = FontFamily.Monospace,
                                color = TextPrincipal.copy(alpha = 0.7f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Button(
                                onClick = { cameraPermissionState.launchPermissionRequest() },
                                colors = ButtonDefaults.buttonColors(containerColor = AccentCyan.copy(alpha = 0.2f), contentColor = AccentCyan),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier
                                    .heightIn(min = 36.dp)
                                    .testTag("vision_grant_camera_button"),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Text("CONCEDER ACCESO REALTIME", fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                            }
                        }
                    }
                }

                // Scanning HUD Graphic Overlap
                val infiniteTransition = rememberInfiniteTransition(label = "scanning")
                val pulseRadius by infiniteTransition.animateFloat(
                    initialValue = 40f,
                    targetValue = 90f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(1200, easing = EaseInOutSine),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "radius"
                )

                val rotationAngle by infiniteTransition.animateFloat(
                    initialValue = 0f,
                    targetValue = 360f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(4000, easing = LinearEasing),
                        repeatMode = RepeatMode.Restart
                    ),
                    label = "angle"
                )

                Canvas(modifier = Modifier.fillMaxSize()) {
                    val centerX = size.width / 2f
                    val centerY = size.height / 2f

                    drawCircle(color = AccentCyan.copy(alpha = 0.08f), radius = pulseRadius, center = Offset(centerX, centerY))
                    drawCircle(color = AccentCyan.copy(alpha = 0.2f), radius = 60f, center = Offset(centerX, centerY), style = Stroke(1f))
                    drawCircle(color = AccentCyan.copy(alpha = 0.08f), radius = 110f, center = Offset(centerX, centerY), style = Stroke(1.5f))

                    drawLine(color = AccentCyan.copy(alpha = 0.15f), start = Offset(centerX - 130f, centerY), end = Offset(centerX + 130f, centerY), strokeWidth = 1f)
                    drawLine(color = AccentCyan.copy(alpha = 0.15f), start = Offset(centerX, centerY - 80f), end = Offset(centerX, centerY + 80f), strokeWidth = 1f)

                    val radiusCorner = 75f
                    val angleRad = rotationAngle * Math.PI / 180f
                    val cornerX = centerX + radiusCorner * cos(angleRad).toFloat()
                    val cornerY = centerY + radiusCorner * sin(angleRad).toFloat()
                    drawCircle(color = StatusAmber, radius = 5f, center = Offset(cornerX, cornerY))
                    drawCircle(color = StatusGreen.copy(alpha = 0.4f), radius = 8f, center = Offset(centerX, centerY), style = Stroke(2f))
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(10.dp),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .background(BackgroundDark.copy(alpha = 0.72f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = if (isLooking) "ESPECTRO ÓPTICO: ANALIZANDO..." else "$visionEngineStatus",
                            color = if (isLooking) StatusAmber else StatusGreen,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            letterSpacing = 0.6.sp
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (isLooking) "ADQUISICIÓN EN CURSO" else "$selectedCamera · ${if (connectionMode == ConnectionMode.LOCAL) "OFFLINE" else "ONLINE+LOCAL"}",
                            color = TextPrincipal.copy(alpha = 0.75f),
                            fontSize = 9.sp
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(0.5.dp, AccentCyan.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "MOTOR ÓPTICO DUAL (ONLINE + OFFLINE)",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = AccentCyan,
                            fontSize = 11.sp,
                            letterSpacing = 1.sp
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Combina visión en la nube (con rotación automática ante límites 429) y motor óptico local MediaPipe (detección, clasificación y telemetría) para analizar siempre, con o sin conexión.",
                            color = TextPrincipal.copy(alpha = 0.75f),
                            fontSize = 11.sp
                        )
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(0.5.dp, AccentCyan.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "DISPOSITIVO ÓPTICO Y CAPTURA",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = AccentCyan,
                            fontSize = 10.sp,
                            letterSpacing = 1.sp
                        )
                        Spacer(modifier = Modifier.height(10.dp))

                        cameras.forEach { camera ->
                            val isSelected = selectedCamera == camera
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isSelected) AccentCyan.copy(alpha = 0.1f) else BackgroundDark)
                                    .clickable { viewModel.selectCamera(camera) }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .background(if (isSelected) AccentCyan else Color.Gray, CircleShape)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = camera,
                                    color = if (isSelected) AccentCyan else TextPrincipal.copy(alpha = 0.7f),
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    if (cameraPermissionState.status.isGranted) {
                                        viewModel.triggerCameraVision()
                                    } else {
                                        autoAnalyzeOnGrant = true
                                        cameraPermissionState.launchPermissionRequest()
                                    }
                                },
                                enabled = !isLooking,
                                colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BackgroundDark),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .weight(1.3f)
                                    .heightIn(min = 48.dp)
                                    .testTag("vision_analyze_button")
                            ) {
                                if (isLooking) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        CircularProgressIndicator(color = BackgroundDark, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("ANALIZANDO...", fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                                    }
                                } else {
                                    Text("ANALIZAR ESCENA", fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                                }
                            }

                            Button(
                                onClick = {
                                    if (cameraPermissionState.status.isGranted) {
                                        launchPhysicalCamera(context)
                                    } else {
                                        autoAnalyzeOnGrant = false
                                        cameraPermissionState.launchPermissionRequest()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = DarkCardBg, contentColor = AccentCyan),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .border(1.dp, AccentCyan.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                    .testTag("vision_open_camera_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CameraAlt,
                                    contentDescription = "Cámara física",
                                    modifier = Modifier.size(14.dp),
                                    tint = AccentCyan
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("ABRIR CÁMARA", fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                            }
                        }
                    }
                }
            }

        // LLaVA description history
        item {
            Column {
                Text(
                    text = "HISTORIAL DE REFINAMIENTO DE VISIÓN (Episódica)",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = TextPrincipal.copy(alpha = 0.5f),
                    fontSize = 10.sp,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                )

                if (visions.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(DarkCardBg, RoundedCornerShape(8.dp))
                            .border(0.5.dp, AccentCyan.copy(alpha = 0.15f), RoundedCornerShape(8.dp))
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Ningún espectro óptico registrado aún.", color = TextPrincipal.copy(alpha = 0.4f), fontSize = 12.sp)
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        visions.forEach { vision ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(DarkCardBg, RoundedCornerShape(8.dp))
                                    .border(1.dp, AccentCyan.copy(alpha = 0.15f), RoundedCornerShape(8.dp))
                                    .padding(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "[GATILLO: ${vision.trigger.uppercase()}]",
                                        color = AccentCyan,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 9.sp
                                    )
                                    Text(
                                        text = vision.timestamp,
                                        color = TextPrincipal.copy(alpha = 0.4f),
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 9.sp
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Capturado por: ${vision.camara}",
                                    color = TextPrincipal.copy(alpha = 0.5f),
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = vision.description,
                                    color = TextPrincipal,
                                    fontSize = 12.sp,
                                    lineHeight = 1.6.em
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

// FlowRow layout helper for world graph
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FlowRow(
    modifier: Modifier = Modifier,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable () -> Unit
) {
    androidx.compose.foundation.layout.FlowRow(
        modifier = modifier,
        horizontalArrangement = horizontalArrangement,
        verticalArrangement = verticalArrangement
    ) {
        content()
    }
}

@Composable
fun ProgressIndicatorRow(
    label: String,
    value: Float,
    color: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = TextPrincipal.copy(alpha = 0.65f),
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            modifier = Modifier.width(130.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        LinearProgressIndicator(
            progress = { value },
            color = color,
            trackColor = color.copy(alpha = 0.15f),
            modifier = Modifier
                .weight(1f)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = String.format("%.2f", value),
            color = color,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            modifier = Modifier.width(36.dp),
            textAlign = TextAlign.End
        )
    }
}

@Composable
fun SystemTabContent(viewModel: ChatViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val isLocalModelAvailable by viewModel.isLocalModelAvailable.collectAsStateWithLifecycle()
    val isImporting by viewModel.isImportingModel.collectAsStateWithLifecycle()
    val progress by viewModel.importProgress.collectAsStateWithLifecycle()
    val error by viewModel.importError.collectAsStateWithLifecycle()

    val dlProgress by com.example.manager.ModelDownloadState.progress.collectAsStateWithLifecycle()
    val dlStatus by com.example.manager.ModelDownloadState.status.collectAsStateWithLifecycle()
    val dlDownloadedBytes by com.example.manager.ModelDownloadState.downloadedBytes.collectAsStateWithLifecycle()
    val dlTotalBytes by com.example.manager.ModelDownloadState.totalBytes.collectAsStateWithLifecycle()
    val dlError by com.example.manager.ModelDownloadState.errorMessage.collectAsStateWithLifecycle()

    val filePickerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { viewModel.importLocalModel(it) }
    }

    var showDeleteConfirmation by remember { mutableStateOf(false) }
    val youtubeKeyMetadata by viewModel.youtubeKeyMetadata.collectAsStateWithLifecycle()
    val youtubeSettingsMsg by viewModel.youtubeSettingsMessage.collectAsStateWithLifecycle()
    var youtubeApiKeyInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top
    ) {
        if (showDeleteConfirmation) {
            AlertDialog(
                onDismissRequest = { showDeleteConfirmation = false },
                title = { Text("¿Eliminar Modelo Local?") },
                text = { Text("¿Estás seguro de que deseas eliminar el modelo descargado? Ocupa unos 529MB.") },
                confirmButton = {
                    TextButton(onClick = {
                        viewModel.deleteLocalModel()
                        showDeleteConfirmation = false
                    }) {
                        Text("Eliminar", color = Color.Red)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteConfirmation = false }) {
                        Text("Cancelar")
                    }
                },
                containerColor = BackgroundDark,
                titleContentColor = AccentCyan,
                textContentColor = Color.White
            )
        }

        Icon(
            imageVector = Icons.Default.Settings,
            contentDescription = "System",
            tint = AccentCyan,
            modifier = Modifier.size(56.dp)
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "SISTEMA AETHER",
            style = MaterialTheme.typography.titleLarge,
            color = AccentCyan,
            fontFamily = FontFamily.Monospace
        )
        Text(
            text = "Versión ${BuildConfig.VERSION_NAME} (código ${BuildConfig.VERSION_CODE}) • ${BuildConfig.APPLICATION_ID}",
            color = TextPrincipal.copy(alpha = 0.7f),
            fontSize = 11.5.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.testTag("system_version_label")
        )
        Spacer(modifier = Modifier.height(14.dp))

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("system_all_modules_card"),
            colors = CardDefaults.cardColors(containerColor = BackgroundDark.copy(alpha = 0.65f)),
            border = BorderStroke(1.dp, StatusGreen.copy(alpha = 0.45f))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Módulos integrados en v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "Incluye: Chat Local (Gemma 3) y Online (Gemini/Groq), Voz Live, Visión (Cámara en vivo, Imágenes y Vídeos adjuntos), Lectura de Pantalla Accesible bajo demanda, Correo Gmail IMAP solo lectura (Keystore), Telemetría física, Dispositivos cercanos Wi-Fi/BLE, Veritas/RAE y Evolución controlada.",
                    color = TextPrincipal.copy(alpha = 0.78f),
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp
                )
                val quickModules = listOf(
                    AetherTab.CHAT to "Chat",
                    AetherTab.VISION to "Visión",
                    AetherTab.DEVICES to "Dispositivos",
                    AetherTab.VERITAS to "Veritas",
                    AetherTab.AGENTS to "Agentes",
                    AetherTab.MIND to "Mente",
                    AetherTab.OPERATIONS to "Registro",
                    AetherTab.IMPROVEMENTS to "Mejoras"
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickModules.take(4).forEach { (tab, title) ->
                        OutlinedButton(
                            onClick = { viewModel.selectTab(tab) },
                            border = BorderStroke(0.75.dp, AccentCyan.copy(alpha = 0.45f)),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("quick_module_${tab.name.lowercase()}")
                        ) {
                            Text(title, color = AccentCyan, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickModules.drop(4).forEach { (tab, title) ->
                        OutlinedButton(
                            onClick = { viewModel.selectTab(tab) },
                            border = BorderStroke(0.75.dp, AccentCyan.copy(alpha = 0.45f)),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("quick_module_${tab.name.lowercase()}")
                        ) {
                            Text(title, color = AccentCyan, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(16.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = BackgroundDark.copy(alpha = 0.6f)),
            border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.35f))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Motor Cognitivo Local: Gemma 3 1B",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Gemma 3 1B IT (Quant INT4, multi-prefill). Inferencia de lenguaje en el chip local mediante MediaPipe/LiteRT.",
                    color = Color.Gray,
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(12.dp))

                if (isImporting) {
                    Text("Importando archivo al almacenamiento interno...", color = AccentCyan, fontSize = 13.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth(),
                        color = AccentCyan,
                        trackColor = Color.DarkGray
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("${(progress * 100).toInt()}%", color = AccentCyan, fontSize = 12.sp, modifier = Modifier.align(Alignment.End))
                } else if (isLocalModelAvailable) {
                    val modelFile = com.example.manager.LocalLlmEngine.getModelFile(context)
                    val sizeMb = if (modelFile.exists()) modelFile.length() / (1024 * 1024) else 529
                    Text("ESTADO: INSTALADO Y LISTO (100% OFFLINE)", color = StatusGreen, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("Espacio ocupado: $sizeMb MB en memoria interna.", color = Color.LightGray, fontSize = 12.sp)
                    Spacer(modifier = Modifier.height(14.dp))
                    Button(
                        onClick = { showDeleteConfirmation = true },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.Red.copy(alpha = 0.75f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Eliminar Modelo de Memoria")
                    }
                } else if (dlStatus == "DOWNLOADING" || dlStatus == "VERIFYING") {
                    val statusLabel = if (dlStatus == "VERIFYING") "Verificando integridad del archivo..." else "Descargando Gemma 3 (1B IT)..."
                    Text(statusLabel, color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { (dlProgress / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                        color = AccentCyan,
                        trackColor = Color.DarkGray
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${dlDownloadedBytes / (1024 * 1024)} MB / ${dlTotalBytes / (1024 * 1024)} MB",
                            color = Color.LightGray,
                            fontSize = 12.sp
                        )
                        Text(
                            text = "${dlProgress.toInt()}%",
                            color = AccentCyan,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = { viewModel.cancelModelDownload() },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.Red),
                        border = BorderStroke(1.dp, Color.Red.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Cancelar Descarga")
                    }
                } else {
                    Text("ESTADO: NO INSTALADO", color = Color(0xFFFFB74D), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("Para habilitar la IA desconectada necesitas descargar el archivo .task (529 MB).", color = Color.Gray, fontSize = 12.sp)

                    if (dlError != null || error != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(dlError ?: error ?: "", color = Color.Red, fontSize = 12.sp)
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Button(
                        onClick = { viewModel.startModelDownload() },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = Color.Black),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("DESCARGAR GEMMA 3 (529 MB)", fontWeight = FontWeight.Bold)
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedButton(
                        onClick = { viewModel.openModelDownloadLink() },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentCyan),
                        border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("DESCARGAR EN EL NAVEGADOR")
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedButton(
                        onClick = { filePickerLauncher.launch(arrayOf("*/*")) },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        border = BorderStroke(1.dp, Color.Gray.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("IMPORTAR ARCHIVO DESCARGADO (.task)")
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Tip: Si descargas el archivo desde el navegador o tu PC, cópialo a la carpeta Descargas e impórtalo aquí.",
                        color = Color.DarkGray,
                        fontSize = 11.sp
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = BackgroundDark.copy(alpha = 0.6f)),
            border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.35f))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Resolución YouTube Data API v3",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (youtubeKeyMetadata.configured) {
                        "Estado: API key cifrada en Android Keystore (${youtubeKeyMetadata.maskedPreview})."
                    } else {
                        "Estado: Sin API key (usará fallback de búsqueda directa en YouTube)."
                    },
                    color = if (youtubeKeyMetadata.configured) StatusGreen else Color(0xFFFFB74D),
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = youtubeApiKeyInput,
                    onValueChange = { youtubeApiKeyInput = it },
                    label = { Text("YouTube Data API v3 Key", fontSize = 12.sp) },
                    placeholder = { Text("Pega tu API key aquí", fontSize = 12.sp) },
                    singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentCyan,
                        unfocusedBorderColor = AccentCyan.copy(alpha = 0.4f),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedLabelColor = AccentCyan,
                        unfocusedLabelColor = Color.Gray
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("youtube_api_key_input")
                )
                if (!youtubeSettingsMsg.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = youtubeSettingsMsg.orEmpty(),
                        color = AccentCyan,
                        fontSize = 11.5.sp
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            viewModel.saveYouTubeApiKey(youtubeApiKeyInput)
                            youtubeApiKeyInput = ""
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = Color.Black),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("youtube_api_key_save_button")
                    ) {
                        Text("Guardar API key", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            viewModel.clearYouTubeApiKey()
                            youtubeApiKeyInput = ""
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        border = BorderStroke(1.dp, Color.Gray.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("youtube_api_key_clear_button")
                    ) {
                        Text("Borrar", fontSize = 12.sp)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // --- ESTADO DE PERMISOS ---
        val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        var accessibilitySystemEnabled by remember {
            mutableStateOf(com.example.accessibility.ScreenCaptureBridge.isAccessibilityEnabledInSystem(context))
        }
        var cameraGranted by remember {
            mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
        }
        var micGranted by remember {
            mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        }
        var notificationsGranted by remember {
            mutableStateOf(
                android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            )
        }
        val serviceConnected by viewModel.isAccessibilityServiceConnected.collectAsStateWithLifecycle()
        val overlayEnabled by viewModel.isOverlayButtonEnabled.collectAsStateWithLifecycle()
        val blockedApps by viewModel.blockedScreenApps.collectAsStateWithLifecycle()

        DisposableEffect(lifecycleOwner) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                    accessibilitySystemEnabled = com.example.accessibility.ScreenCaptureBridge.isAccessibilityEnabledInSystem(context)
                    cameraGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                    micGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    notificationsGranted = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU ||
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_permissions_card"),
            colors = CardDefaults.cardColors(containerColor = BackgroundDark.copy(alpha = 0.6f)),
            border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.35f))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Estado de Permisos y Accesibilidad",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                PermissionStatusRow(
                    label = "Servicio Lectura Pantalla",
                    granted = accessibilitySystemEnabled || serviceConnected,
                    detail = if (serviceConnected) "Conectado (overlay TYPE_ACCESSIBILITY_OVERLAY)" else if (accessibilitySystemEnabled) "Activado en sistema" else "Inactivo"
                )
                PermissionStatusRow(
                    label = "Cámara",
                    granted = cameraGranted,
                    detail = if (cameraGranted) "Concedido" else "Pendiente"
                )
                PermissionStatusRow(
                    label = "Micrófono",
                    granted = micGranted,
                    detail = if (micGranted) "Concedido" else "Pendiente"
                )
                PermissionStatusRow(
                    label = "Notificaciones",
                    granted = notificationsGranted,
                    detail = if (notificationsGranted) "Concedido" else "Pendiente"
                )
                var showAccessibilityDisclosure by remember { mutableStateOf(false) }
                if (showAccessibilityDisclosure) {
                    AlertDialog(
                        onDismissRequest = { showAccessibilityDisclosure = false },
                        containerColor = DarkCardBg,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.testTag("accessibility_prominent_disclosure_dialog"),
                        title = {
                            Text(
                                text = "Divulgación de Accesibilidad",
                                color = TextPrincipal,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        text = {
                            Text(
                                text = "AETHER usa la API de Accesibilidad de Android únicamente bajo demanda cuando pulsas el botón flotante «AE • Leer», para leer el texto o tomar una captura de la pantalla visible y responder tu pregunta.\n\n" +
                                    "• No captura en segundo plano de forma continua.\n" +
                                    "• Ignora campos de contraseña (isPassword) y bloquea apps sensibles (banca, gestores de claves y 2FA).\n" +
                                    "• No ejecuta acciones automáticas ni envía datos a la nube (Gemini/Groq) sin mostrar vista previa y pedir tu permiso explícito.\n" +
                                    "• No es una herramienta de accesibilidad para discapacidades.",
                                color = TextPrincipal.copy(alpha = 0.85f),
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp
                            )
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    showAccessibilityDisclosure = false
                                    runCatching {
                                        val accIntent = Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(accIntent)
                                    }.onFailure { err ->
                                        Toast.makeText(context, "No se pudieron abrir Ajustes de Accesibilidad: ${err.message}", Toast.LENGTH_LONG).show()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = Color.Black),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("accessibility_disclosure_accept_button")
                            ) {
                                Text("Aceptar y abrir Ajustes", fontWeight = FontWeight.Bold)
                            }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = { showAccessibilityDisclosure = false },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Cancelar", color = StatusRed)
                            }
                        }
                    )
                }
                Button(
                    onClick = { showAccessibilityDisclosure = true },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = Color.Black),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("open_accessibility_settings_button")
                ) {
                    Text("CONFIGURAR LECTURA DE PANTALLA (VER AVISO)", fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // --- LECTURA DE PANTALLA (BAJO DEMANDA & APPS BLOQUEADAS) ---
        var newBlockedPackageInput by remember { mutableStateOf("") }
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_screen_read_card"),
            colors = CardDefaults.cardColors(containerColor = BackgroundDark.copy(alpha = 0.6f)),
            border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.35f))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Lectura de Pantalla (Bajo Demanda)",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "Botón flotante «AE • Leer» para capturar la app visible antes de entrar al chat. Ignora campos isPassword, bloquea apps sensibles y detecta ventanas FLAG_SECURE.",
                    color = Color.Gray,
                    fontSize = 11.5.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Mostrar botón flotante",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Switch(
                        checked = overlayEnabled,
                        onCheckedChange = { viewModel.setOverlayButtonEnabled(it) },
                        modifier = Modifier.testTag("overlay_toggle_switch")
                    )
                }
                HorizontalDivider(color = AccentCyan.copy(alpha = 0.15f))
                Text(
                    text = "Apps bloqueadas (${blockedApps.size}):",
                    color = StatusAmber,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newBlockedPackageInput,
                        onValueChange = { newBlockedPackageInput = it },
                        label = { Text("Paquete o prefijo (ej. com.banco)", fontSize = 11.sp) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AccentCyan,
                            unfocusedBorderColor = AccentCyan.copy(alpha = 0.4f),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("blocked_app_input")
                    )
                    Button(
                        onClick = {
                            if (newBlockedPackageInput.isNotBlank()) {
                                viewModel.addBlockedScreenApp(newBlockedPackageInput)
                                newBlockedPackageInput = ""
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = Color.Black),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("blocked_app_add_button")
                    ) {
                        Text("Añadir", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    blockedApps.sorted().forEach { pkg ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF121A26), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = pkg,
                                color = TextPrincipal.copy(alpha = 0.85f),
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { viewModel.removeBlockedScreenApp(pkg) }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Quitar $pkg de bloqueadas",
                                    tint = StatusRed,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
                OutlinedButton(
                    onClick = { viewModel.resetBlockedScreenApps() },
                    border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text("Restaurar lista por defecto (banca, claves, 2FA)", color = AccentCyan, fontSize = 11.5.sp)
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // --- CORREO IMAP SOLO LECTURA ---
        val emailMeta by viewModel.emailMetadata.collectAsStateWithLifecycle()
        val emailSettingsMsg by viewModel.emailSettingsMessage.collectAsStateWithLifecycle()
        val isEmailBusy by viewModel.isEmailBusy.collectAsStateWithLifecycle()
        var emailAddressInput by remember { mutableStateOf("") }
        var emailAppPasswordInput by remember { mutableStateOf("") }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_imap_email_card"),
            colors = CardDefaults.cardColors(containerColor = BackgroundDark.copy(alpha = 0.6f)),
            border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.35f))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Correo Gmail IMAP (Solo Lectura)",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "Conecta a imap.gmail.com:993 (SSL) con contraseña de aplicación cifrada en Android Keystore. Usa siempre Folder.READ_ONLY y BODY.PEEK (sin marcar como leído, sin enviar ni borrar).",
                    color = Color.Gray,
                    fontSize = 11.5.sp
                )
                Text(
                    text = if (emailMeta.configured) {
                        "Estado: Configurado en ${emailMeta.storageBackend} (${emailMeta.maskedEmail})."
                    } else {
                        "Estado: Sin credenciales guardadas."
                    },
                    color = if (emailMeta.configured) StatusGreen else Color(0xFFFFB74D),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
                OutlinedTextField(
                    value = emailAddressInput,
                    onValueChange = { emailAddressInput = it },
                    label = { Text("Correo Gmail", fontSize = 12.sp) },
                    placeholder = { Text("tu.correo@gmail.com", fontSize = 12.sp) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentCyan,
                        unfocusedBorderColor = AccentCyan.copy(alpha = 0.4f),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("imap_email_input")
                )
                OutlinedTextField(
                    value = emailAppPasswordInput,
                    onValueChange = { emailAppPasswordInput = it },
                    label = { Text("Contraseña de aplicación (16 caracteres)", fontSize = 12.sp) },
                    placeholder = { Text("xxxx xxxx xxxx xxxx", fontSize = 12.sp) },
                    singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentCyan,
                        unfocusedBorderColor = AccentCyan.copy(alpha = 0.4f),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("imap_app_password_input")
                )
                if (!emailSettingsMsg.isNullOrBlank()) {
                    Text(
                        text = emailSettingsMsg.orEmpty(),
                        color = if (emailSettingsMsg!!.contains("Error", ignoreCase = true)) StatusRed else AccentCyan,
                        fontSize = 11.5.sp
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            viewModel.saveEmailCredentials(emailAddressInput, emailAppPasswordInput)
                            emailAppPasswordInput = ""
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = Color.Black),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("imap_save_button")
                    ) {
                        Text("Guardar Keystore", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            viewModel.clearEmailCredentials()
                            emailAddressInput = ""
                            emailAppPasswordInput = ""
                        },
                        border = BorderStroke(1.dp, StatusRed.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("imap_clear_button")
                    ) {
                        Text("Borrar", color = StatusRed, fontSize = 12.sp)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.testEmailConnection() },
                        enabled = !isEmailBusy,
                        border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("imap_test_button")
                    ) {
                        Text(if (isEmailBusy) "Conectando..." else "Probar conexión", color = AccentCyan, fontSize = 11.5.sp)
                    }
                    OutlinedButton(
                        onClick = { viewModel.readUnreadEmails() },
                        enabled = !isEmailBusy,
                        border = BorderStroke(1.dp, StatusGreen.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("imap_read_unread_button")
                    ) {
                        Text("Ver no leídos", color = StatusGreen, fontSize = 11.5.sp)
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(16.dp))

        // --- PRIVACIDAD, POLÍTICA DE DATOS Y BORRADO LOCAL (GOOGLE PLAY) ---
        val privacyMsg by viewModel.privacyStatusMessage.collectAsStateWithLifecycle()
        var showPrivacyDialog by remember { mutableStateOf(false) }
        var showWipeConfirmDialog by remember { mutableStateOf(false) }

        if (showPrivacyDialog) {
            AlertDialog(
                onDismissRequest = { showPrivacyDialog = false },
                containerColor = DarkCardBg,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.testTag("privacy_policy_dialog"),
                title = {
                    Text("Privacidad y Seguridad de Datos", color = TextPrincipal, fontWeight = FontWeight.Bold)
                },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "1. Almacenamiento local-first: tu historial de chat y preferencias se guardan en tu dispositivo (Room / SQLite).",
                            color = TextPrincipal.copy(alpha = 0.85f),
                            fontSize = 12.sp
                        )
                        Text(
                            text = "2. Sin permisos amplios de almacenamiento: imágenes, vídeos y documentos se eligen únicamente bajo demanda con Android Photo Picker y SAF.",
                            color = TextPrincipal.copy(alpha = 0.85f),
                            fontSize = 12.sp
                        )
                        Text(
                            text = "3. Credenciales cifradas: el correo/contraseña de aplicación IMAP (solo lectura, BODY.PEEK) y claves opcionales de YouTube/GitHub se cifran con Android Keystore (AES-256-GCM) y se excluyen de copias de seguridad en la nube.",
                            color = TextPrincipal.copy(alpha = 0.85f),
                            fontSize = 12.sp
                        )
                        Text(
                            text = "4. Procesamiento en la nube transparente: las consultas de chat online se envían a la API de Gemini. Los datos de pantalla y correo se procesan en local por defecto, ocultan códigos OTP/tarjetas y solo se envían a Gemini o Groq si revisas la vista previa y confirmas explícitamente.",
                            color = TextPrincipal.copy(alpha = 0.85f),
                            fontSize = 12.sp
                        )
                        Text(
                            text = "5. Control total: puedes revocar permisos en Ajustes de Android o borrar todos tus datos locales desde esta pantalla en cualquier momento.",
                            color = TextPrincipal.copy(alpha = 0.85f),
                            fontSize = 12.sp
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { showPrivacyDialog = false },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = Color.Black),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Entendido", fontWeight = FontWeight.Bold)
                    }
                }
            )
        }

        if (showWipeConfirmDialog) {
            AlertDialog(
                onDismissRequest = { showWipeConfirmDialog = false },
                containerColor = DarkCardBg,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.testTag("wipe_data_confirm_dialog"),
                title = {
                    Text("Borrar todos los datos locales", color = StatusRed, fontWeight = FontWeight.Bold)
                },
                text = {
                    Text(
                        text = "Se eliminarán definitivamente del dispositivo el historial de chat, las tarjetas temporales, la caché de galería y las credenciales cifradas (correo IMAP, YouTube y GitHub).",
                        color = TextPrincipal.copy(alpha = 0.85f),
                        fontSize = 12.5.sp
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showWipeConfirmDialog = false
                            viewModel.deleteAllLocalUserData()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = StatusRed, contentColor = Color.White),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("wipe_data_confirm_button")
                    ) {
                        Text("Eliminar todo", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showWipeConfirmDialog = false },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Cancelar", color = TextPrincipal)
                    }
                }
            )
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_privacy_card"),
            colors = CardDefaults.cardColors(containerColor = BackgroundDark.copy(alpha = 0.6f)),
            border = BorderStroke(1.dp, StatusGreen.copy(alpha = 0.35f))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Privacidad y Control de Datos",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "Sin permisos amplios de galería ni QUERY_ALL_PACKAGES. Las credenciales del Keystore están excluidas de backups en la nube.",
                    color = Color.Gray,
                    fontSize = 11.5.sp
                )
                if (!privacyMsg.isNullOrBlank()) {
                    Text(
                        text = privacyMsg.orEmpty(),
                        color = StatusGreen,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { showPrivacyDialog = true },
                        border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("open_privacy_policy_button")
                    ) {
                        Text("Política de datos", color = AccentCyan, fontSize = 11.5.sp)
                    }
                    OutlinedButton(
                        onClick = { showWipeConfirmDialog = true },
                        border = BorderStroke(1.dp, StatusRed.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("wipe_local_data_button")
                    ) {
                        Text("Borrar datos", color = StatusRed, fontSize = 11.5.sp)
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun PermissionStatusRow(
    label: String,
    granted: Boolean,
    detail: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF121A26), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            Text(text = detail, color = Color.Gray, fontSize = 11.sp)
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background((if (granted) StatusGreen else StatusRed).copy(alpha = 0.16f))
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text(
                text = if (granted) "ACTIVO" else "INACTIVO",
                color = if (granted) StatusGreen else StatusRed,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
fun ChatBubbleContainer(message: Message) {
    val isUser = message.sender == Sender.USER

    if (isUser) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("msg_${message.id}"),
            horizontalArrangement = Arrangement.End
        ) {
            Surface(
                color = Color(0xFF1A2536),
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(0.5.dp, AccentCyan.copy(alpha = 0.25f)),
                modifier = Modifier.widthIn(max = 310.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)) {
                    if (message.imageResourceId != null) {
                        coil.compose.AsyncImage(
                            model = message.imageResourceId,
                            contentDescription = "Imagen adjunta del usuario",
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 200.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .padding(bottom = 8.dp),
                            contentScale = androidx.compose.ui.layout.ContentScale.Fit
                        )
                    } else if (!message.fileUri.isNullOrBlank()) {
                        val bubbleContext = LocalContext.current
                        val isVideoAttachment = remember(message.fileUri, message.text) {
                            com.example.manager.MediaAttachmentProcessor.isVideoUriOrName(
                                bubbleContext,
                                message.fileUri,
                                message.text
                            )
                        }
                        val isImageAttachment = remember(message.fileUri, isVideoAttachment, message.text) {
                            if (isVideoAttachment) false else {
                                val parsed = runCatching { android.net.Uri.parse(message.fileUri) }.getOrNull()
                                val mime = parsed?.let { runCatching { bubbleContext.contentResolver.getType(it) }.getOrNull() }
                                val name = parsed?.lastPathSegment.orEmpty()
                                com.example.manager.MediaAttachmentProcessor.classifyAttachment(mime, name) ==
                                    com.example.manager.AttachedMediaKind.IMAGE ||
                                    message.text.contains("imagen", ignoreCase = true)
                            }
                        }

                        if (isVideoAttachment) {
                            val videoThumb by produceState<Bitmap?>(initialValue = null, key1 = message.fileUri) {
                                value = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val parsed = android.net.Uri.parse(message.fileUri)
                                        com.example.manager.MediaAttachmentProcessor.extractFirstVideoThumbnail(
                                            bubbleContext,
                                            parsed,
                                            maxDim = 480
                                        )
                                    }.getOrNull()
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(176.dp)
                                    .padding(bottom = 8.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(BackgroundDark),
                                contentAlignment = Alignment.Center
                            ) {
                                val thumb = videoThumb
                                if (thumb != null) {
                                    Image(
                                        bitmap = thumb.asImageBitmap(),
                                        contentDescription = "Vista previa de vídeo adjunto",
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = androidx.compose.ui.layout.ContentScale.Crop
                                    )
                                }
                                Surface(
                                    color = BackgroundDark.copy(alpha = 0.72f),
                                    shape = RoundedCornerShape(24.dp),
                                    border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.7f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PlayCircle,
                                            contentDescription = "Vídeo adjunto",
                                            tint = AccentCyan,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Text(
                                            text = "VÍDEO",
                                            color = TextPrincipal,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        } else if (isImageAttachment) {
                            coil.compose.AsyncImage(
                                model = android.net.Uri.parse(message.fileUri),
                                contentDescription = "Imagen adjunta del usuario",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 200.dp)
                                    .padding(bottom = 8.dp)
                                    .clip(RoundedCornerShape(12.dp)),
                                contentScale = androidx.compose.ui.layout.ContentScale.Fit
                            )
                        }
                    }
                    Text(
                        text = message.text,
                        color = BubbleUserText,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.testTag("msg_text_${message.id}")
                    )
                }
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("msg_${message.id}"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AELogoIcon(modifier = Modifier.size(24.dp))
                Text(
                    text = "AETHER",
                    color = TextPrincipal,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.6.sp
                )
                if (message.status == MessageStatus.VERIFIED) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(StatusGreen)
                    )
                } else if (message.status == MessageStatus.CONTRADICTED) {
                    Text(
                        text = "Revisión",
                        color = StatusRed,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            if (message.imageResourceId != null) {
                coil.compose.AsyncImage(
                    model = message.imageResourceId,
                    contentDescription = "Imagen adjunta de AETHER",
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .clip(RoundedCornerShape(14.dp)),
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit
                )
            } else if (message.imageUrl != null) {
                coil.compose.AsyncImage(
                    model = message.imageUrl,
                    contentDescription = "Imagen generada por AETHER",
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .clip(RoundedCornerShape(14.dp)),
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop
                )
            }

            Text(
                text = message.text,
                color = BubbleAetherText,
                style = MaterialTheme.typography.bodyLarge,
                lineHeight = 23.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 32.dp)
                    .testTag("msg_text_${message.id}")
            )
        }
    }
}

@Composable
fun LiveModeOverlay(
    viewModel: ChatViewModel,
    isAetherSpeaking: Boolean
) {
    val isLiveModePaused by viewModel.isLiveModePaused.collectAsStateWithLifecycle()
    val isRecordingVoice by viewModel.isRecordingVoice.collectAsStateWithLifecycle()
    val infiniteTransition = rememberInfiniteTransition(label = "sphere_pulse")
    
    // Animate a base scale depending on who is talking
    val baseScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (isAetherSpeaking) 1.25f else if (isRecordingVoice) 1.1f else 1.0f,
        animationSpec = androidx.compose.animation.core.spring(dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy, stiffness = androidx.compose.animation.core.Spring.StiffnessLow),
        label = "baseScale"
    )

    // Liquid fluctuation that breathes
    val fluctuate by infiniteTransition.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (isAetherSpeaking) 300 else 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "fluctuate"
    )

    val timePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * kotlin.math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "timePhase"
    )

    val currentScale = baseScale * fluctuate

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BackgroundDark.copy(alpha = 0.95f))
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        // Neon Sphere Graphics
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2, size.height / 2)
            val baseRadius = size.minDimension / 4f
            val rad = baseRadius * currentScale

            // Outer glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(AccentCyan.copy(alpha = 0.6f), Color.Transparent),
                    center = center,
                    radius = rad * 1.5f
                ),
                radius = rad * 1.5f,
                center = center
            )
            
            // Core sphere (3D Shaded Base)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(AccentCyan.copy(alpha = 0.9f), AccentCyan.copy(alpha = 0.3f), Color.Transparent),
                    center = Offset(center.x - rad * 0.3f, center.y - rad * 0.3f), // offset light source
                    radius = rad * 1.2f
                ),
                radius = rad,
                center = center
            )
            
            // Sphere Outline
            drawCircle(
                color = AccentCyan,
                radius = rad,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )
            
            // 3D Wireframe / Rotating Grid
            val numMeridians = 8
            for (i in 0 until numMeridians) {
                val angleOffset = (i * Math.PI / numMeridians).toFloat()
                // Map angleOffset + timePhase to an ellipse width
                val currentAngle = (angleOffset + timePhase * 0.6f) % Math.PI
                val cosVal = kotlin.math.cos(currentAngle).toFloat()
                val width = rad * kotlin.math.abs(cosVal)
                
                if (width > 0.5f) {
                    drawOval(
                        color = Color.White.copy(alpha = 0.25f),
                        topLeft = Offset(center.x - width, center.y - rad),
                        size = androidx.compose.ui.geometry.Size(width * 2f, rad * 2f),
                        style = Stroke(width = 1.dp.toPx())
                    )
                } else {
                    drawLine(
                        color = Color.White.copy(alpha = 0.25f),
                        start = Offset(center.x, center.y - rad),
                        end = Offset(center.x, center.y + rad),
                        strokeWidth = 1.dp.toPx()
                    )
                }
            }
            
            // Static latitudes (parallels)
            val numParallels = 6
            for (i in 1..numParallels) {
                val yOffset = rad * (-1f + 2f * i / (numParallels + 1))
                val parallelRad = kotlin.math.sqrt(rad * rad - yOffset * yOffset)
                val ovalHeight = parallelRad * 0.3f
                drawOval(
                    color = Color.White.copy(alpha = 0.2f),
                    topLeft = Offset(center.x - parallelRad, center.y + yOffset - ovalHeight / 2f),
                    size = androidx.compose.ui.geometry.Size(parallelRad * 2f, ovalHeight),
                    style = Stroke(width = 1.dp.toPx())
                )
            }
            
            // Liquid rings
            if (isAetherSpeaking || isRecordingVoice) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.3f),
                    style = Stroke(width = 8.dp.toPx() * fluctuate),
                    radius = rad * 1.1f,
                    center = center
                )
                
                // Equalizer Bars
                val numBars = 48
                val angleStep = (2f * kotlin.math.PI.toFloat()) / numBars
                for (i in 0 until numBars) {
                    val angle = i * angleStep
                    
                    // Complex wave calculation using timePhase
                    val wave1 = kotlin.math.sin(angle * 3 + timePhase)
                    val wave2 = kotlin.math.cos(angle * 5 - timePhase * 1.5f)
                    val wave3 = kotlin.math.sin(angle * 7 + timePhase * 2f)
                    
                    // Combine waves and only take positive values for bar extension
                    val rawFluctuation = ((wave1 + wave2 + wave3) / 3f)
                    val normalizedFluctuation = (rawFluctuation + 1f) / 2f // 0f to 1f
                    
                    val activeBoost = if (isAetherSpeaking) 2.5f else if (isRecordingVoice) 1.5f else 0.5f
                    val barFluctuation = normalizedFluctuation * activeBoost * ((fluctuate - 0.9f) * 10f)
                    
                    val minBarLength = 4.dp.toPx()
                    val barLength = minBarLength + (25.dp.toPx() * barFluctuation.coerceAtLeast(0f))
                    
                    val startRadius = rad * 1.25f
                    val endRadius = startRadius + barLength
                    
                    val startX = center.x + kotlin.math.cos(angle) * startRadius
                    val startY = center.y + kotlin.math.sin(angle) * startRadius
                    val endX = center.x + kotlin.math.cos(angle) * endRadius
                    val endY = center.y + kotlin.math.sin(angle) * endRadius
                    
                    // Dynamic opacity and stroke width based on amplitude
                    val barOpacity = 0.4f + (0.6f * (barLength / (30.dp.toPx()))).coerceIn(0f, 0.6f)
                    
                    drawLine(
                        color = AccentCyan.copy(alpha = barOpacity),
                        start = Offset(startX, startY),
                        end = Offset(endX, endY),
                        strokeWidth = 3.dp.toPx(),
                        cap = androidx.compose.ui.graphics.StrokeCap.Round
                    )
                }
            }
        }
        
        // Status text
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 60.dp)
        ) {
            Text(
                text = if (isLiveModePaused) "PAUSADO" else if (isAetherSpeaking) "AETHER ESTÁ HABLANDO..." else if (isRecordingVoice) "ESCUCHANDO..." else "LISTO",
                color = if (isLiveModePaused) Color.Gray else AccentCyan,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                letterSpacing = 2.sp
            )
            Spacer(modifier = Modifier.height(30.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedButton(
                    onClick = { viewModel.toggleLiveModePause() },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = if (isLiveModePaused) AccentCyan else Color.White),
                    border = androidx.compose.foundation.BorderStroke(1.dp, if (isLiveModePaused) AccentCyan else Color.White)
                ) {
                    Icon(if (isLiveModePaused) Icons.Default.PlayArrow else Icons.Default.Pause, contentDescription = "Pausa")
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (isLiveModePaused) "REANUDAR" else "PAUSAR")
                }

                OutlinedButton(
                    onClick = { viewModel.toggleLiveMode() },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusRed),
                    border = androidx.compose.foundation.BorderStroke(1.dp, StatusRed)
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Cerrar Live Mode")
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("FINALIZAR")
                }
            }
        }
    }
}
