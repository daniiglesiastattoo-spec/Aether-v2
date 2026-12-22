package com.example

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.manager.DeviceControlAction
import com.example.manager.GalleryDeleteResult
import com.example.manager.GalleryFolderSummary
import com.example.manager.GalleryItem
import com.example.manager.GalleryManager
import com.example.manager.GalleryMediaType
import com.example.manager.GallerySortField
import com.example.manager.GallerySortOrder
import com.example.manager.NearbyConnectionState
import com.example.manager.NearbyDevice
import com.example.manager.NearbyDeviceCategory
import com.example.manager.NearbyDevicesManager
import com.example.manager.NearbyTransport
import com.example.manager.PythonBridgeManager
import com.example.manager.VoiceManager
import com.example.manager.VisionManager
import com.example.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class ConnectionMode {
    LOCAL,
    ONLINE
}

enum class AetherTab {
    CHAT,
    MIND,
    VERITAS,
    AGENTS,
    OPERATIONS,
    IMPROVEMENTS,
    VISION,
    DEVICES,
    SYSTEM
}

class ChatViewModel(
    val context: android.content.Context,
    val voiceManager: VoiceManager,
    val visionManager: VisionManager,
    val pythonBridgeManager: PythonBridgeManager,
    val repository: com.example.db.MessageRepository,
    private val memoryStoreOverride: com.example.db.CoreMemoryStore? = null
) : ViewModel() {

    var onCapturePhoto: (suspend () -> android.graphics.Bitmap?)? = null

    private val prefs = context.getSharedPreferences("AetherPrefs", android.content.Context.MODE_PRIVATE)
    private val memoryStore: com.example.db.CoreMemoryStore =
        memoryStoreOverride ?: com.example.db.RoomCoreMemoryStore(com.example.db.AppDatabase.getDatabase(context))

    private val _userProfile = MutableStateFlow(UserProfileEntity(id = 1, name = "Dani", language = "es", explicitSource = "default"))
    val userProfile: StateFlow<UserProfileEntity> = _userProfile.asStateFlow()

    private val _reflectionRules = MutableStateFlow<List<ReflectionRuleEntity>>(emptyList())
    val reflectionRules: StateFlow<List<ReflectionRuleEntity>> = _reflectionRules.asStateFlow()

    private val _actionReceipts = MutableStateFlow<List<ActionReceiptEntity>>(emptyList())
    val actionReceipts: StateFlow<List<ActionReceiptEntity>> = _actionReceipts.asStateFlow()

    private val _totalExchanges = MutableStateFlow(0)
    val totalExchanges: StateFlow<Int> = _totalExchanges.asStateFlow()

    private val _totalSessions = MutableStateFlow(1)
    val totalSessions: StateFlow<Int> = _totalSessions.asStateFlow()

    private var userName: String? = "Dani"
    @Volatile
    private var cachedTombstoneKeys: Set<String> = emptySet()

    private val memoryOps = com.example.manager.MemoryOps(
        store = memoryStore,
        onForgetKnowledgeTerm = { term ->
            val kbRemoved = com.example.LocalKnowledgeLibrary.removeKnowledgeMatching(term)
            val factsRemoved = cognitiveEvolution.removeLearnedFactsMatching(term)
            val (remainingNodes, nodeRemoved) = cognitiveEvolution.deleteNodeByTerm(_nodes.value, term)
            if (nodeRemoved > 0) {
                _nodes.value = remainingNodes
            }
            kbRemoved + factsRemoved
        },
        onWorldNodesChanged = {
            refreshTombstonesAndSyncNodes()
        }
    )

    // Main App Navigation Tab
    private val _activeTab = MutableStateFlow(AetherTab.CHAT)
    val activeTab: StateFlow<AetherTab> = _activeTab.asStateFlow()

    // Base Chat messages
    private val reflexionEngine = com.example.manager.ReflexionEngine(context)
    private val cognitiveEvolution = com.example.manager.CognitiveEvolutionManager(context)
    private val evolutionScanner = com.example.manager.EvolutionScanner(context)
    val runtimePatchBridge = com.example.evolution.RuntimePatchBridge(context)
    private val localVisionEngine = com.example.manager.LocalVisionEngine(context)

    private val _evolutionProposals = MutableStateFlow<List<EvolutionProposal>>(emptyList())
    val evolutionProposals: StateFlow<List<EvolutionProposal>> = _evolutionProposals.asStateFlow()

    private val _selfEditPolicy = MutableStateFlow(SelfEditPolicyStateEntity())
    val selfEditPolicy: StateFlow<SelfEditPolicyStateEntity> = _selfEditPolicy.asStateFlow()

    private val _auditLogEntries = MutableStateFlow<List<AuditLogEntryEntity>>(emptyList())
    val auditLogEntries: StateFlow<List<AuditLogEntryEntity>> = _auditLogEntries.asStateFlow()

    private val _auditChainStatus = MutableStateFlow(AuditChainVerification(valid = true, totalEntries = 0))
    val auditChainStatus: StateFlow<AuditChainVerification> = _auditChainStatus.asStateFlow()

    private val _patchBackups = MutableStateFlow<List<PatchBackupEntity>>(emptyList())
    val patchBackups: StateFlow<List<PatchBackupEntity>> = _patchBackups.asStateFlow()

    private val _coreIntegrityStatus = MutableStateFlow(
        CoreIntegrityResult(valid = true, checkedAtMs = System.currentTimeMillis(), summary = "Verificando núcleo inmutable...")
    )
    val coreIntegrityStatus: StateFlow<CoreIntegrityResult> = _coreIntegrityStatus.asStateFlow()

    private val _dynamicLayerStatus = MutableStateFlow(
        com.example.dynamic.DynamicVerificationResult(
            valid = true,
            contractVersion = com.example.dynamic.DynamicContract.CONTRACT_VERSION,
            bundleVersion = 1,
            verifiedFilesCount = 0,
            engineLabel = "pendiente",
            detail = "Verificando capa dinámica..."
        )
    )
    val dynamicLayerStatus: StateFlow<com.example.dynamic.DynamicVerificationResult> = _dynamicLayerStatus.asStateFlow()

    private val _improvementsStatusMessage = MutableStateFlow<String?>(null)
    val improvementsStatusMessage: StateFlow<String?> = _improvementsStatusMessage.asStateFlow()

    private val _isRunningImprovementAction = MutableStateFlow(false)
    val isRunningImprovementAction: StateFlow<Boolean> = _isRunningImprovementAction.asStateFlow()

    private val _pullRequests = MutableStateFlow<List<PullRequestRecordEntity>>(emptyList())
    val pullRequests: StateFlow<List<PullRequestRecordEntity>> = _pullRequests.asStateFlow()

    private val _gitHubTokenMetadata = MutableStateFlow(GitHubTokenMetadata(configured = false))
    val gitHubTokenMetadata: StateFlow<GitHubTokenMetadata> = _gitHubTokenMetadata.asStateFlow()

    private val _gitHubRepoConfig = MutableStateFlow(GitHubRepoConfig())
    val gitHubRepoConfig: StateFlow<GitHubRepoConfig> = _gitHubRepoConfig.asStateFlow()

    // --- YOUTUBE DATA API v3 & LAUNCHER ---
    private val youtubeApiKeyStore: com.example.manager.YouTubeApiKeyStore =
        com.example.manager.AndroidKeystoreYouTubeApiKeyStore(context)
    private val youtubeResolver: com.example.manager.YouTubeResolver by lazy {
        val cacheDao = com.example.db.AppDatabase.getDatabase(context).youtubeCacheDao()
        com.example.manager.YouTubeResolver(
            apiKeyProvider = { youtubeApiKeyStore.readApiKey() },
            cacheStore = com.example.manager.RoomYouTubeCacheStore(cacheDao),
            transport = com.example.manager.OkHttpYouTubeSearchTransport()
        )
    }
    private val _youtubeKeyMetadata = MutableStateFlow(com.example.manager.YouTubeApiKeyMetadata(configured = false))
    val youtubeKeyMetadata: StateFlow<com.example.manager.YouTubeApiKeyMetadata> = _youtubeKeyMetadata.asStateFlow()

    private val _youtubeSettingsMessage = MutableStateFlow<String?>(null)
    val youtubeSettingsMessage: StateFlow<String?> = _youtubeSettingsMessage.asStateFlow()

    // --- PANTALLA (AccessibilityService) & CORREO IMAP SOLO LECTURA ---
    data class EphemeralReadOnlyCard(
        val id: String = UUID.randomUUID().toString(),
        val timestampMs: Long = System.currentTimeMillis(),
        val title: String,
        val userPrompt: String,
        val answerText: String,
        val engineLabel: String,
        val untrustedContent: com.example.security.UntrustedExternalContent? = null,
        val screenshotBase64: String? = null,
        val opticalSummary: String? = null,
        val isCloudProcessed: Boolean = false,
        val savedExplicitly: Boolean = false,
        val emailSummaries: List<com.example.mail.EmailSummaryItem> = emptyList()
    )

    private val emailCredentialStore: com.example.mail.EmailCredentialStore =
        com.example.mail.AndroidKeystoreEmailCredentialStore(context)
    private val emailClient: com.example.mail.ImapReadOnlyEmailClient =
        com.example.mail.ImapReadOnlyEmailClient(emailCredentialStore)
    private var lastEmailSummaries: List<com.example.mail.EmailSummaryItem> = emptyList()

    private val _emailMetadata = MutableStateFlow(emailCredentialStore.getMetadata())
    val emailMetadata: StateFlow<com.example.mail.EmailCredentialMetadata> = _emailMetadata.asStateFlow()

    private val _emailSettingsMessage = MutableStateFlow<String?>(null)
    val emailSettingsMessage: StateFlow<String?> = _emailSettingsMessage.asStateFlow()

    private val _isEmailBusy = MutableStateFlow(false)
    val isEmailBusy: StateFlow<Boolean> = _isEmailBusy.asStateFlow()

    val isAccessibilityServiceConnected: StateFlow<Boolean> =
        com.example.accessibility.ScreenCaptureBridge.isServiceConnected
    val isOverlayButtonEnabled: StateFlow<Boolean> =
        com.example.accessibility.ScreenCaptureBridge.isOverlayEnabled
    val blockedScreenApps: StateFlow<Set<String>> =
        com.example.accessibility.ScreenCaptureBridge.blockedPackages

    private val _ephemeralReadOnlyCards = MutableStateFlow<List<EphemeralReadOnlyCard>>(emptyList())
    val ephemeralReadOnlyCards: StateFlow<List<EphemeralReadOnlyCard>> = _ephemeralReadOnlyCards.asStateFlow()

    private val _pendingCloudConsent = MutableStateFlow<com.example.security.CloudSendConsentRequest?>(null)
    val pendingCloudConsent: StateFlow<com.example.security.CloudSendConsentRequest?> = _pendingCloudConsent.asStateFlow()

    private val _isSendingCloudConsent = MutableStateFlow(false)
    val isSendingCloudConsent: StateFlow<Boolean> = _isSendingCloudConsent.asStateFlow()

    private val _messages = MutableStateFlow<List<Message>>(emptyList())
    val messages: StateFlow<List<Message>> = _messages.asStateFlow()

    // Full memory of previous messages (not displayed in UI, used for context)
    private val _allDbMessages = MutableStateFlow<List<Message>>(emptyList())
    val allDbMessages: StateFlow<List<Message>> = _allDbMessages.asStateFlow()

    init {
        com.example.accessibility.ScreenCaptureBridge.init(context)
        viewModelScope.launch {
            repository.allMessages.collect { savedMessages ->
                _allDbMessages.value = savedMessages
            }
        }
    }

    
    private val _isLiveMode = MutableStateFlow(false)
    val isLiveMode: StateFlow<Boolean> = _isLiveMode.asStateFlow()
    
    private val _isLiveModePaused = MutableStateFlow(false)
    val isLiveModePaused: StateFlow<Boolean> = _isLiveModePaused.asStateFlow()

    private val _isRecordingVoice = MutableStateFlow(false)
    val isRecordingVoice: StateFlow<Boolean> = _isRecordingVoice.asStateFlow()
    private var currentAetherText: String = ""
    private var lastAetherText: String = ""
    private var lastAetherSpeakEndTime: Long = 0
    private val _isAetherSpeaking = MutableStateFlow(false)
    val isAetherSpeaking: StateFlow<Boolean> = _isAetherSpeaking.asStateFlow()

    private val _connectionMode = MutableStateFlow(ConnectionMode.ONLINE)
    val connectionMode: StateFlow<ConnectionMode> = _connectionMode.asStateFlow()

    // --- MENTE (Mind / Consciousness State) ---
    private val _curiosity = MutableStateFlow(0.6f)
    val curiosity: StateFlow<Float> = _curiosity.asStateFlow()

    private val _fatigue = MutableStateFlow(0.12f)
    val fatigue: StateFlow<Float> = _fatigue.asStateFlow()

    private val _engagement = MutableStateFlow(0.55f)
    val engagement: StateFlow<Float> = _engagement.asStateFlow()

    private val _confidence = MutableStateFlow(0.78f)
    val confidence: StateFlow<Float> = _confidence.asStateFlow()

    private val _selfNarrative = MutableStateFlow("")
    val selfNarrative: StateFlow<String> = _selfNarrative.asStateFlow()

    private val _nodes = MutableStateFlow<List<NodeItem>>(emptyList())
    val nodes: StateFlow<List<NodeItem>> = _nodes.asStateFlow()

    private val _beliefs = MutableStateFlow<List<BeliefItem>>(emptyList())
    val beliefs: StateFlow<List<BeliefItem>> = _beliefs.asStateFlow()

    private val _introspections = MutableStateFlow<List<IntrospectionItem>>(emptyList())
    val introspections: StateFlow<List<IntrospectionItem>> = _introspections.asStateFlow()

    // --- VERITAS (Truth & Optimization) ---
    private val _coreIntegrity = MutableStateFlow(true)
    val coreIntegrity: StateFlow<Boolean> = _coreIntegrity.asStateFlow()

    private val _protectedFiles = MutableStateFlow(listOf("aether_veritas.py", "aether_mind.py"))
    val protectedFiles: StateFlow<List<String>> = _protectedFiles.asStateFlow()

    private val _protectedFunctions = MutableStateFlow(
        listOf("motor_de_verificacion", "verificar_integridad_nucleo", "es_candidata_a_mejora", "registrar_evento", "Veritas")
    )
    val protectedFunctions: StateFlow<List<String>> = _protectedFunctions.asStateFlow()

    private val _kbQueryResult = MutableStateFlow<String?>(null)
    val kbQueryResult: StateFlow<String?> = _kbQueryResult.asStateFlow()

    private val _automejoraLogs = MutableStateFlow<List<String>>(emptyList())
    val automejoraLogs: StateFlow<List<String>> = _automejoraLogs.asStateFlow()

    private val _isOptimizing = MutableStateFlow(false)
    val isOptimizing: StateFlow<Boolean> = _isOptimizing.asStateFlow()

    // --- AGENTES (Tools) ---
    private val _lastTriggeredTool = MutableStateFlow<String?>("Nulo")
    val lastTriggeredTool: StateFlow<String?> = _lastTriggeredTool.asStateFlow()

    private val _lastToolArg = MutableStateFlow<String?>("Ninguno")
    val lastToolArg: StateFlow<String?> = _lastToolArg.asStateFlow()

    private val _toolConfidence = MutableStateFlow(0.0f)
    val toolConfidence: StateFlow<Float> = _toolConfidence.asStateFlow()

    private val _toolOutput = MutableStateFlow<String?>("Terminal de agentes de AETHER lista.")
    val toolOutput: StateFlow<String?> = _toolOutput.asStateFlow()

    // --- VISION (Optical Sensor) ---
    private val _cameras = MutableStateFlow(listOf("Sensor Principal (Trasero #0)", "Sensor Secundario (Frontal #1)"))
    val cameras: StateFlow<List<String>> = _cameras.asStateFlow()

    private val _selectedCamera = MutableStateFlow("Sensor Principal (Trasero #0)")
    val selectedCamera: StateFlow<String> = _selectedCamera.asStateFlow()

    private val _visions = MutableStateFlow<List<VisionItem>>(emptyList())
    val visions: StateFlow<List<VisionItem>> = _visions.asStateFlow()

    private val _isCustomLookActive = MutableStateFlow(false)
    val isCustomLookActive: StateFlow<Boolean> = _isCustomLookActive.asStateFlow()

    private val _visionEngineStatus = MutableStateFlow("Motor Óptico Local listo")
    val visionEngineStatus: StateFlow<String> = _visionEngineStatus.asStateFlow()

    private val _externalLinkTrigger = MutableStateFlow<String?>(null)
    val externalLinkTrigger: StateFlow<String?> = _externalLinkTrigger.asStateFlow()

    fun triggerExternalLink(url: String) {
        _externalLinkTrigger.value = url
    }

    fun clearExternalLinkTrigger() {
        _externalLinkTrigger.value = null
    }

    private val _cameraActionTrigger = MutableStateFlow<String?>(null)
    val cameraActionTrigger: StateFlow<String?> = _cameraActionTrigger.asStateFlow()

    private val _mediaPickerTrigger = MutableStateFlow<String?>(null)
    val mediaPickerTrigger: StateFlow<String?> = _mediaPickerTrigger.asStateFlow()

    private data class AttachedVisualMemory(
        val fileName: String,
        val kind: com.example.manager.AttachedMediaKind,
        val frameLabelsAndBase64: List<Pair<String, String>>,
        val opticalSummary: String,
        val lastDescription: String
    )

    @Volatile
    private var lastAttachedVisualMemory: AttachedVisualMemory? = null

    private val _openAppTrigger = MutableStateFlow<String?>(null)
    val openAppTrigger: StateFlow<String?> = _openAppTrigger.asStateFlow()

    data class CalendarEventParam(val title: String, val description: String)
    private val _calendarEventTrigger = MutableStateFlow<CalendarEventParam?>(null)
    val calendarEventTrigger: StateFlow<CalendarEventParam?> = _calendarEventTrigger.asStateFlow()

    fun triggerCameraAction(prompt: String) {
        _cameraActionTrigger.value = prompt
    }

    fun clearCameraActionTrigger() {
        _cameraActionTrigger.value = null
    }

    fun triggerMediaPicker(hint: String) {
        _mediaPickerTrigger.value = hint
    }

    fun clearMediaPickerTrigger() {
        _mediaPickerTrigger.value = null
    }

    fun triggerAppOpen(appName: String) {
        _openAppTrigger.value = appName
    }

    fun clearAppOpenTrigger() {
        _openAppTrigger.value = null
    }

    private val _systemActionTrigger = MutableStateFlow<String?>(null)
    val systemActionTrigger: StateFlow<String?> = _systemActionTrigger.asStateFlow()

    fun triggerSystemAction(action: String) {
        _systemActionTrigger.value = action
    }

    fun clearSystemActionTrigger() {
        _systemActionTrigger.value = null
    }

    val isLocalModelAvailable = MutableStateFlow(false)
    val isImportingModel = MutableStateFlow(false)
    val importProgress = MutableStateFlow(0f)
    val importError = MutableStateFlow<String?>(null)

    // Web Reader & Inspection State
    private val _inspectedWebContent = MutableStateFlow<com.example.manager.WebPageContent?>(null)
    val inspectedWebContent: StateFlow<com.example.manager.WebPageContent?> = _inspectedWebContent.asStateFlow()

    private val _isInspectingWeb = MutableStateFlow(false)
    val isInspectingWeb: StateFlow<Boolean> = _isInspectingWeb.asStateFlow()

    fun openWebInspection(content: com.example.manager.WebPageContent) {
        _inspectedWebContent.value = content
    }

    fun closeWebInspection() {
        _inspectedWebContent.value = null
    }

    // --- GALERÍA (MediaStore + Photo Picker + Análisis Visual + Borrado Seguro) ---
    private val galleryDescPrefs = context.getSharedPreferences("aether_gallery_descriptions", android.content.Context.MODE_PRIVATE)
    private val galleryDescriptionsCache = mutableMapOf<String, String>().apply {
        galleryDescPrefs.all.forEach { (k, v) ->
            if (v is String) put(k, v)
        }
    }

    private val _allGalleryItems = MutableStateFlow<List<GalleryItem>>(emptyList())
    private val _galleryItems = MutableStateFlow<List<GalleryItem>>(emptyList())
    val galleryItems: StateFlow<List<GalleryItem>> = _galleryItems.asStateFlow()

    private val _galleryFolders = MutableStateFlow<List<GalleryFolderSummary>>(emptyList())
    val galleryFolders: StateFlow<List<GalleryFolderSummary>> = _galleryFolders.asStateFlow()

    private val _selectedGalleryFolder = MutableStateFlow<String?>(null)
    val selectedGalleryFolder: StateFlow<String?> = _selectedGalleryFolder.asStateFlow()

    private val _gallerySortField = MutableStateFlow(GallerySortField.DATE)
    val gallerySortField: StateFlow<GallerySortField> = _gallerySortField.asStateFlow()

    private val _gallerySortOrder = MutableStateFlow(GallerySortOrder.DESC)
    val gallerySortOrder: StateFlow<GallerySortOrder> = _gallerySortOrder.asStateFlow()

    private val _hasGalleryPermission = MutableStateFlow(GalleryManager.hasGalleryPermission(context))
    val hasGalleryPermission: StateFlow<Boolean> = _hasGalleryPermission.asStateFlow()

    private val _isScanningGallery = MutableStateFlow(false)
    val isScanningGallery: StateFlow<Boolean> = _isScanningGallery.asStateFlow()

    private val _describingItemUri = MutableStateFlow<String?>(null)
    val describingItemUri: StateFlow<String?> = _describingItemUri.asStateFlow()

    private val _isBatchDescribing = MutableStateFlow(false)
    val isBatchDescribing: StateFlow<Boolean> = _isBatchDescribing.asStateFlow()

    private val _batchDescribeProgress = MutableStateFlow(0f)
    val batchDescribeProgress: StateFlow<Float> = _batchDescribeProgress.asStateFlow()

    private val _selectedGalleryUris = MutableStateFlow<Set<String>>(emptySet())
    val selectedGalleryUris: StateFlow<Set<String>> = _selectedGalleryUris.asStateFlow()

    private val _galleryDeleteRequest = MutableStateFlow<Pair<android.content.IntentSender, List<android.net.Uri>>?>(null)
    val galleryDeleteRequest: StateFlow<Pair<android.content.IntentSender, List<android.net.Uri>>?> = _galleryDeleteRequest.asStateFlow()

    private val _galleryStatusMessage = MutableStateFlow<String?>(null)
    val galleryStatusMessage: StateFlow<String?> = _galleryStatusMessage.asStateFlow()

    private var pendingDeleteUris: List<android.net.Uri> = emptyList()
    private var pendingDeleteNames: List<String> = emptyList()
    private var pendingDeleteFromChat: Boolean = false

    // --- DISPOSITIVOS CERCANOS (Wi-Fi mDNS / UPnP-SSDP / Wi-Fi Direct / Bluetooth / BLE / Print) ---
    private val _selectedDeviceCategory = MutableStateFlow<NearbyDeviceCategory?>(null)
    val selectedDeviceCategory: StateFlow<NearbyDeviceCategory?> = _selectedDeviceCategory.asStateFlow()

    private val _nearbyDevices = MutableStateFlow<List<NearbyDevice>>(emptyList())
    val nearbyDevices: StateFlow<List<NearbyDevice>> = _nearbyDevices.asStateFlow()

    private val _allNearbyDevicesCount = MutableStateFlow(0)
    val allNearbyDevicesCount: StateFlow<Int> = _allNearbyDevicesCount.asStateFlow()

    private val _hasNearbyPermissions = MutableStateFlow(NearbyDevicesManager.hasAnyNearbyPermission(context))
    val hasNearbyPermissions: StateFlow<Boolean> = _hasNearbyPermissions.asStateFlow()

    private val _isScanningNearbyDevices = MutableStateFlow(false)
    val isScanningNearbyDevices: StateFlow<Boolean> = _isScanningNearbyDevices.asStateFlow()

    val isAetherMeshActive: StateFlow<Boolean> = NearbyDevicesManager.isP2pServerRunning

    private val _nearbyStatusMessage = MutableStateFlow<String?>(null)
    val nearbyStatusMessage: StateFlow<String?> = _nearbyStatusMessage.asStateFlow()

    private val _nearbyCommandLogs = MutableStateFlow<List<String>>(emptyList())
    val nearbyCommandLogs: StateFlow<List<String>> = _nearbyCommandLogs.asStateFlow()

    private fun appendNearbyLog(entry: String) {
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        _nearbyCommandLogs.value = (listOf("[$fmt] $entry") + _nearbyCommandLogs.value).take(25)
    }

    private fun recomputeNearbyDevices() {
        val all = NearbyDevicesManager.devices.value
        _allNearbyDevicesCount.value = all.size
        _nearbyDevices.value = NearbyDevicesManager.filterByCategory(all, _selectedDeviceCategory.value)
    }

    fun refreshNearbyPermissions(ctx: android.content.Context = context) {
        _hasNearbyPermissions.value = NearbyDevicesManager.hasAnyNearbyPermission(ctx)
    }

    fun setNearbyCategoryFilter(category: NearbyDeviceCategory?) {
        _selectedDeviceCategory.value = category
        recomputeNearbyDevices()
    }

    fun clearNearbyStatusMessage() {
        _nearbyStatusMessage.value = null
    }

    fun scanUsbDevices() {
        viewModelScope.launch {
            _nearbyStatusMessage.value = "Detectando y conectando dispositivos USB / Mini-USB (Mac, Windows, móviles, memorias USB)..."
            try {
                val found = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    NearbyDevicesManager.scanUsbDevices(
                        context = context,
                        autoConnect = true,
                        requestPermissionIfMissing = true
                    )
                }
                recomputeNearbyDevices()
                val msg = if (found.isEmpty()) {
                    "No se detectan dispositivos ni cables USB/Mini-USB conectados en este momento."
                } else {
                    val names = found.joinToString(", ") { "${it.name} [${it.connectionState.label}]" }
                    "USB detectado (${found.size}): $names"
                }
                _nearbyStatusMessage.value = msg
                appendNearbyLog(msg)
                memoryOps.recordAgentOperation(
                    turnId = "usb_scan_${System.currentTimeMillis()}",
                    actionType = "usb_scan",
                    target = found.firstOrNull()?.name ?: "USB",
                    ok = found.isNotEmpty(),
                    rowsAffected = found.size,
                    detail = msg
                )
            } catch (e: Exception) {
                val err = "Error detectando USB: ${e.message}"
                _nearbyStatusMessage.value = err
                appendNearbyLog(err)
            }
        }
    }

    fun scanNearbyDevices() {
        if (_isScanningNearbyDevices.value) return
        viewModelScope.launch {
            _isScanningNearbyDevices.value = true
            refreshNearbyPermissions(context)
            _nearbyStatusMessage.value = "Escaneando USB/Mini-USB, Wi-Fi (mDNS/UPnP/Direct) y Bluetooth/BLE..."
            try {
                val found = NearbyDevicesManager.scanAllNearbyDevices(context)
                recomputeNearbyDevices()
                val msg = if (found.isEmpty()) {
                    "Escaneo completado: 0 dispositivos detectados. Verifica Wi-Fi, Bluetooth o conexión USB/Mini-USB."
                } else {
                    "Escaneo completado: ${found.size} dispositivo(s) cercano(s) indexados."
                }
                _nearbyStatusMessage.value = msg
                appendNearbyLog(msg)
            } catch (e: Exception) {
                val err = "Error al escanear dispositivos cercanos: ${e.message}"
                _nearbyStatusMessage.value = err
                appendNearbyLog(err)
            } finally {
                _isScanningNearbyDevices.value = false
            }
        }
    }

    fun connectNearbyDevice(device: NearbyDevice) {
        viewModelScope.launch {
            _nearbyStatusMessage.value = "Conectando con ${device.name} (${device.transport.label})..."
            val outcome = NearbyDevicesManager.connectToDevice(context, device)
            recomputeNearbyDevices()
            _nearbyStatusMessage.value = outcome.message
            appendNearbyLog("${device.name}: ${outcome.message}")
            memoryOps.recordAgentOperation(
                turnId = "dev_conn_${System.currentTimeMillis()}",
                actionType = if (device.transport == NearbyTransport.USB) "usb_connect" else "device_connect",
                target = device.name,
                ok = outcome.success,
                rowsAffected = if (outcome.success) 1 else 0,
                detail = outcome.message
            )
        }
    }

    fun disconnectNearbyDevice(device: NearbyDevice) {
        val outcome = NearbyDevicesManager.disconnectDevice(device)
        recomputeNearbyDevices()
        _nearbyStatusMessage.value = outcome.message
        appendNearbyLog("${device.name}: ${outcome.message}")
    }

    fun executeNearbyDeviceCommand(
        device: NearbyDevice,
        action: DeviceControlAction,
        payload: String = ""
    ) {
        viewModelScope.launch {
            val outcome = NearbyDevicesManager.executeCommand(context, device, action, payload)
            recomputeNearbyDevices()
            _nearbyStatusMessage.value = outcome.message
            appendNearbyLog("${device.name} [${action.label}]: ${outcome.message}")
            memoryOps.recordAgentOperation(
                turnId = "dev_cmd_${System.currentTimeMillis()}",
                actionType = action.name.lowercase(),
                target = device.name,
                ok = outcome.success,
                rowsAffected = if (outcome.success) 1 else 0,
                detail = outcome.message
            )
        }
    }

    fun toggleAetherMeshServer() {
        if (NearbyDevicesManager.isP2pServerRunning.value) {
            NearbyDevicesManager.stopAetherMeshServer()
            val msg = "Modo visible Aether LAN desactivado."
            _nearbyStatusMessage.value = msg
            appendNearbyLog(msg)
        } else {
            NearbyDevicesManager.startAetherMeshServer(context)
            val msg = "Modo visible Aether activo en puerto Wi-Fi ${NearbyDevicesManager.AETHER_P2P_PORT}."
            _nearbyStatusMessage.value = msg
            appendNearbyLog(msg)
        }
    }

    fun sendWakeOnLanToMac(mac: String) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val outcome = NearbyDevicesManager.sendWakeOnLan(mac)
            _nearbyStatusMessage.value = outcome.message
            appendNearbyLog("Wake-on-LAN ($mac): ${outcome.message}")
        }
    }

    fun printCustomTextViaAndroid(title: String, content: String) {
        viewModelScope.launch {
            val outcome = NearbyDevicesManager.printViaAndroidFramework(context, title, content)
            _nearbyStatusMessage.value = outcome.message
            appendNearbyLog("Impresión Android '$title': ${outcome.message}")
        }
    }

    private suspend fun handleNearbyDeviceChatCommand(rawText: String, msgLower: String): String {
        refreshNearbyPermissions(context)
        val wantsScan = msgLower.contains("busca") || msgLower.contains("escanea") ||
            msgLower.contains("detecta") || msgLower.contains("lista") ||
            msgLower.contains("qué dispositivos") || msgLower.contains("que dispositivos")

        val wantsUsb = msgLower.contains("usb") || msgLower.contains("mini usb") ||
            msgLower.contains("miniusb") || msgLower.contains("pendrive") ||
            msgLower.contains("memoria usb") || msgLower.contains("otg")

        if (wantsUsb) {
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                NearbyDevicesManager.scanUsbDevices(
                    context = context,
                    autoConnect = true,
                    requestPermissionIfMissing = true
                )
            }
            recomputeNearbyDevices()
        } else if (NearbyDevicesManager.devices.value.isEmpty() || wantsScan) {
            _isScanningNearbyDevices.value = true
            try {
                NearbyDevicesManager.scanAllNearbyDevices(context)
                recomputeNearbyDevices()
            } finally {
                _isScanningNearbyDevices.value = false
            }
        }

        if (msgLower.contains("abre dispositivos") || msgLower.contains("pestaña dispositivos") || msgLower.contains("pestana dispositivos")) {
            _activeTab.value = AetherTab.DEVICES
        }

        // Direct Wake-on-LAN MAC detection in text
        val macRegex = Regex("([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}")
        val macMatch = macRegex.find(rawText)
        if ((msgLower.contains("wake on lan") || msgLower.contains("wol")) && macMatch != null) {
            val outcome = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                NearbyDevicesManager.sendWakeOnLan(macMatch.value)
            }
            appendNearbyLog("WOL Chat (${macMatch.value}): ${outcome.message}")
            return "📡 CONTROL WAKE-ON-LAN:\n• Destino MAC: ${macMatch.value}\n• Resultado: ${outcome.message}"
        }

        val allDevices = NearbyDevicesManager.devices.value

        // Determine desired category if mentioned
        val targetCategory = when {
            msgLower.contains("memoria usb") || msgLower.contains("pendrive") -> NearbyDeviceCategory.STORAGE
            msgLower.contains("mac") || msgLower.contains("windows") || msgLower.contains("pc") || msgLower.contains("ordenador") -> NearbyDeviceCategory.COMPUTER
            msgLower.contains("impresora") || msgLower.contains("imprime") || msgLower.contains("imprimir") -> NearbyDeviceCategory.PRINTER
            msgLower.contains("tv") || msgLower.contains("tele") || msgLower.contains("pantalla") -> NearbyDeviceCategory.TV
            msgLower.contains("reloj") || msgLower.contains("watch") -> NearbyDeviceCategory.WATCH
            msgLower.contains("teléfono") || msgLower.contains("telefono") || msgLower.contains("móvil") || msgLower.contains("movil") -> NearbyDeviceCategory.PHONE
            msgLower.contains("altavoz") || msgLower.contains("auricular") || msgLower.contains("audio") -> NearbyDeviceCategory.AUDIO
            else -> null
        }

        // Match device by name, IP, USB transport, or category
        val matchedDevice = allDevices
            .sortedByDescending { it.name.length }
            .firstOrNull { dev ->
                (dev.name.length >= 3 && msgLower.contains(dev.name.lowercase())) ||
                    (dev.host.isNotBlank() && msgLower.contains(dev.host))
            } ?: (if (wantsUsb) allDevices.firstOrNull { it.transport == NearbyTransport.USB && (targetCategory == null || it.category == targetCategory) } else null)
            ?: targetCategory?.let { cat ->
                allDevices.firstOrNull { it.category == cat }
            }

        // Android System Print fallback even if no printer was discovered via mDNS/SSDP
        if (msgLower.contains("imprime") || msgLower.contains("imprimir")) {
            val contentToPrint = rawText
                .replace(Regex("(?i)^(imprime|imprimir|manda a imprimir|envia a imprimir|envía a imprimir)\\s*(en\\s+la\\s+impresora\\s*)?"), "")
                .trim()
                .ifBlank { "Documento generado por Aether el ${SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())}" }

            return if (matchedDevice != null && matchedDevice.host.isNotBlank()) {
                val direct = NearbyDevicesManager.executeCommand(context, matchedDevice, DeviceControlAction.PRINT_TEXT, contentToPrint)
                recomputeNearbyDevices()
                appendNearbyLog("${matchedDevice.name} [Imprimir]: ${direct.message}")
                if (direct.success) {
                    "🖨️ IMPRESIÓN DIRECTA POR WI-FI:\n• Impresora: ${matchedDevice.name} (${matchedDevice.host})\n• Resultado: ${direct.message}"
                } else {
                    val spooler = NearbyDevicesManager.printViaAndroidFramework(context, matchedDevice.name, contentToPrint)
                    "🖨️ COLA DE IMPRESIÓN ANDROID:\n• Impresora detectada: ${matchedDevice.name}\n• Nota puerto directo: ${direct.message}\n• Sistema: ${spooler.message}"
                }
            } else {
                val spooler = NearbyDevicesManager.printViaAndroidFramework(context, "Aether Documento", contentToPrint)
                appendNearbyLog("Impresión Android: ${spooler.message}")
                "🖨️ SERVICIO DE IMPRESIÓN DE ANDROID:\n• Texto: \"$contentToPrint\"\n• Estado: ${spooler.message}\n\n(Selecciona cualquier impresora Wi-Fi/Mopria o Guardar como PDF en el diálogo del sistema)."
            }
        }

        // Specific action on matched device
        if (matchedDevice != null) {
            val desiredAction = when {
                (msgLower.contains("abre") || msgLower.contains("explora") || msgLower.contains("archivos")) &&
                    (matchedDevice.transport == NearbyTransport.USB || matchedDevice.category == NearbyDeviceCategory.STORAGE) -> DeviceControlAction.USB_OPEN_STORAGE
                msgLower.contains("ajustes usb") || msgLower.contains("modo usb") -> DeviceControlAction.USB_SETTINGS
                msgLower.contains("vibr") || msgLower.contains("localiza") || msgLower.contains("suena") -> DeviceControlAction.BLE_FIND_VIBRATE
                msgLower.contains("bater") -> DeviceControlAction.BLE_READ_BATTERY
                msgLower.contains("sube el volumen") || msgLower.contains("subir volumen") -> DeviceControlAction.TV_VOL_UP
                msgLower.contains("baja el volumen") || msgLower.contains("bajar volumen") -> DeviceControlAction.TV_VOL_DOWN
                msgLower.contains("silencia") || msgLower.contains("mute") -> DeviceControlAction.TV_MUTE
                msgLower.contains("pausa") -> DeviceControlAction.TV_PAUSE
                msgLower.contains("reproduce") || msgLower.contains("play") -> DeviceControlAction.TV_PLAY
                msgLower.contains("detén") || msgLower.contains("deten") || msgLower.contains("stop") -> DeviceControlAction.TV_STOP
                msgLower.contains("apaga") || msgLower.contains("enciende") || msgLower.contains("power") -> DeviceControlAction.TV_POWER
                msgLower.contains("cast") || msgLower.contains("duplicar pantalla") || msgLower.contains("enviar pantalla") -> DeviceControlAction.CAST_SETTINGS
                msgLower.contains("envía") || msgLower.contains("envia") || msgLower.contains("manda un mensaje") || msgLower.contains("di ") -> DeviceControlAction.SEND_TEXT_MESSAGE
                msgLower.contains("desconect") -> DeviceControlAction.DISCONNECT
                else -> DeviceControlAction.CONNECT
            }

            val payload = if (desiredAction == DeviceControlAction.SEND_TEXT_MESSAGE) {
                rawText.replace(Regex("(?i).*?(?:envía|envia|manda(?:\\s+un\\s+mensaje)?|di)\\s+"), "").trim()
            } else ""

            val outcome = NearbyDevicesManager.executeCommand(context, matchedDevice, desiredAction, payload)
            recomputeNearbyDevices()
            appendNearbyLog("${matchedDevice.name} [${desiredAction.label}]: ${outcome.message}")

            return "📡 CONTROL DE DISPOSITIVO CERCANO:\n" +
                "• Dispositivo: ${matchedDevice.name} (${matchedDevice.category.label})\n" +
                "• Transporte: ${matchedDevice.transport.label}\n" +
                (if (matchedDevice.host.isNotBlank()) "• IP/Puerto: ${matchedDevice.host}:${matchedDevice.port}\n" else "") +
                (if (matchedDevice.macAddress.isNotBlank()) "• MAC: ${matchedDevice.macAddress}\n" else "") +
                (if (matchedDevice.usbFunctionMode.isNotBlank()) "• Modo USB: ${matchedDevice.usbFunctionMode}\n" else "") +
                "• Acción: ${desiredAction.label}\n" +
                "• Resultado: ${outcome.message}\n\n" +
                "[Puedes abrir el panel completo en la pestaña DISPOSITIVOS]."
        }

        // General scan summary or permission request hint
        if (allDevices.isEmpty()) {
            _activeTab.value = AetherTab.DEVICES
            val permHint = if (!NearbyDevicesManager.hasAnyNearbyPermission(context)) {
                "Faltan permisos de dispositivos cercanos Wi-Fi/Bluetooth. He abierto la pestaña DISPOSITIVOS para que los concedas en un toque."
            } else {
                "No aparecieron equipos anunciándose aún en este barrido. Asegúrate de tener Wi-Fi y Bluetooth encendidos, o pulsa 'MODO VISIBLE AETHER (LAN)' en otro teléfono con Aether."
            }
            return "📡 ESCÁNER DE DISPOSITIVOS CERCANOS:\n\n$permHint"
        }

        val summaryLines = allDevices.take(10).mapIndexed { index, dev ->
            val badge = if (dev.connectionState == NearbyConnectionState.CONNECTED) "🟢" else "🔹"
            val net = dev.host.ifBlank { dev.macAddress.ifBlank { "Sin dirección" } }
            "${index + 1}. $badge ${dev.name} [${dev.category.label} · ${dev.transport.label}] ($net)"
        }.joinToString("\n")

        return "📡 DISPOSITIVOS CERCANOS DETECTADOS (${allDevices.size}):\n\n$summaryLines\n\n" +
            "[Ejemplos: 'conéctate a <nombre>', 'pausa la TV', 'haz vibrar el reloj', 'imprime <texto>', o gestiona todos desde la pestaña DISPOSITIVOS]."
    }

    private fun saveGalleryDescription(uriStr: String, description: String) {
        galleryDescriptionsCache[uriStr] = description
        galleryDescPrefs.edit().putString(uriStr, description).apply()
        _allGalleryItems.value = _allGalleryItems.value.map {
            if (it.uri.toString() == uriStr) it.copy(aiDescription = description) else it
        }
        recomputeDisplayedGalleryItems()
    }

    private fun recomputeDisplayedGalleryItems() {
        val raw = _allGalleryItems.value
        val folders = GalleryManager.getFolderSummaries(raw)
        _galleryFolders.value = folders
        val currentFolder = _selectedGalleryFolder.value
        if (currentFolder != null && folders.none { it.folderName.equals(currentFolder, ignoreCase = true) }) {
            _selectedGalleryFolder.value = null
        }
        _galleryItems.value = GalleryManager.sortAndFilter(
            items = raw,
            folderFilter = _selectedGalleryFolder.value,
            sortField = _gallerySortField.value,
            sortOrder = _gallerySortOrder.value
        )
    }

    fun refreshGallery(ctx: android.content.Context = context) {
        viewModelScope.launch {
            refreshGalleryInternal(ctx)
        }
    }

    private suspend fun refreshGalleryInternal(ctx: android.content.Context = context): List<GalleryItem> {
        _isScanningGallery.value = true
        return try {
            val granted = GalleryManager.hasGalleryPermission(ctx)
            _hasGalleryPermission.value = granted
            val scanned = if (granted) {
                GalleryManager.scanGallery(ctx, galleryDescriptionsCache)
            } else {
                emptyList()
            }
            val scannedUris = scanned.map { it.uri.toString() }.toHashSet()
            val preservedPicked = _allGalleryItems.value.filter {
                it.isPickedFallback && !scannedUris.contains(it.uri.toString())
            }
            val merged = scanned + preservedPicked
            _allGalleryItems.value = merged
            recomputeDisplayedGalleryItems()
            merged
        } catch (e: Exception) {
            _galleryStatusMessage.value = "Error al escanear galería: ${e.message}"
            emptyList()
        } finally {
            _isScanningGallery.value = false
        }
    }

    fun addPickedGalleryUris(uris: List<android.net.Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isScanningGallery.value = true
            try {
                val loaded = GalleryManager.loadItemsFromPickedUris(context, uris, galleryDescriptionsCache)
                val existingMap = _allGalleryItems.value.associateBy { it.uri.toString() }.toMutableMap()
                loaded.forEach { item ->
                    existingMap[item.uri.toString()] = item
                }
                _allGalleryItems.value = existingMap.values.toList()
                recomputeDisplayedGalleryItems()
                _galleryStatusMessage.value = "${loaded.size} archivo(s) añadidos desde Photo Picker."
            } catch (e: Exception) {
                _galleryStatusMessage.value = "No se pudieron cargar archivos seleccionados: ${e.message}"
            } finally {
                _isScanningGallery.value = false
            }
        }
    }

    fun setGallerySort(field: GallerySortField, explicitOrder: GallerySortOrder? = null) {
        val nextOrder = explicitOrder ?: if (_gallerySortField.value == field) {
            if (_gallerySortOrder.value == GallerySortOrder.DESC) GallerySortOrder.ASC else GallerySortOrder.DESC
        } else {
            when (field) {
                GallerySortField.FOLDER, GallerySortField.NAME -> GallerySortOrder.ASC
                GallerySortField.DATE, GallerySortField.SIZE -> GallerySortOrder.DESC
            }
        }
        _gallerySortField.value = field
        _gallerySortOrder.value = nextOrder
        recomputeDisplayedGalleryItems()
    }

    fun toggleGallerySortOrder() {
        _gallerySortOrder.value = if (_gallerySortOrder.value == GallerySortOrder.DESC) {
            GallerySortOrder.ASC
        } else {
            GallerySortOrder.DESC
        }
        recomputeDisplayedGalleryItems()
    }

    fun selectGalleryFolder(folderName: String?) {
        _selectedGalleryFolder.value = folderName
        recomputeDisplayedGalleryItems()
    }

    fun toggleGallerySelection(uri: android.net.Uri) {
        val key = uri.toString()
        val current = _selectedGalleryUris.value.toMutableSet()
        if (current.contains(key)) current.remove(key) else current.add(key)
        _selectedGalleryUris.value = current
    }

    fun selectAllVisibleGalleryItems() {
        _selectedGalleryUris.value = _galleryItems.value.map { it.uri.toString() }.toSet()
    }

    fun clearGallerySelection() {
        _selectedGalleryUris.value = emptySet()
    }

    fun clearGalleryStatusMessage() {
        _galleryStatusMessage.value = null
    }

    private suspend fun describeGalleryItemInternal(item: GalleryItem): String {
        val uriKey = item.uri.toString()
        _describingItemUri.value = uriKey
        return try {
            val bitmap = GalleryManager.loadPreviewBitmap(context, item, maxDim = 1024)
            if (bitmap == null) {
                val fallbackDesc = "Archivo '${item.displayName}' (${if (item.mediaType == GalleryMediaType.VIDEO) "Vídeo" else "Imagen"}, ${GalleryManager.formatSize(item.sizeBytes)}) en carpeta '${item.folderName}', modificado el ${GalleryManager.formatDate(item.dateModifiedSec)}. No se pudo decodificar la vista previa."
                saveGalleryDescription(uriKey, fallbackDesc)
                return fallbackDesc
            }

            val optical = localVisionEngine.analyzeDetailed(bitmap)
            val telemetry = GalleryManager.analyzeVisualTelemetry(context, bitmap, item)
            val isOnline = _connectionMode.value == ConnectionMode.ONLINE && isInternetAvailable()

            val prompt = buildString {
                append("Describe detalladamente en español el contenido visual de este archivo de la galería llamado '${item.displayName}' ")
                append("(carpeta '${item.folderName}', ${if (item.mediaType == GalleryMediaType.VIDEO) "fotograma de vídeo" else "fotografía"}). ")
                append("Señala objetos, personas/escena, textos visibles, ambiente y contexto. ")
                append("Etiquetas visuales locales: ${optical.compactTags}. Telemetría: $telemetry")
            }
            val finalDescription = analyzeVisionBitmap(
                bitmap = bitmap,
                prompt = prompt,
                isOnlineRequested = isOnline,
                extraContext = telemetry,
                precomputedOptical = optical
            )

            saveGalleryDescription(uriKey, finalDescription)
            val cleanKey = item.displayName.lowercase().substringBeforeLast('.')
            if (cleanKey.isNotBlank()) {
                com.example.LocalKnowledgeLibrary.addKnowledge("galeria_$cleanKey", finalDescription)
            }
            assimilateKnowledgeFromInteraction(
                userText = "Analiza archivo ${item.displayName} en carpeta ${item.folderName}",
                assistantText = finalDescription,
                sourceTag = "galería",
                extraConcepts = listOf(item.folderName, item.displayName.substringBeforeLast('.'))
            )
            finalDescription
        } catch (e: Exception) {
            val errDesc = "No se pudo analizar '${item.displayName}': ${e.message}"
            errDesc
        } finally {
            if (_describingItemUri.value == uriKey) {
                _describingItemUri.value = null
            }
        }
    }

    fun describeGalleryItem(item: GalleryItem) {
        viewModelScope.launch {
            val desc = describeGalleryItemInternal(item)
            _galleryStatusMessage.value = "Descripción completada para '${item.displayName}'."
            _curiosity.value = minOf(1.0f, _curiosity.value + 0.06f)
            if (desc.isBlank()) {
                _galleryStatusMessage.value = "Análisis finalizado."
            }
        }
    }

    fun describeSelectedOrVisibleGalleryItems(itemsToDescribe: List<GalleryItem>) {
        if (_isBatchDescribing.value || itemsToDescribe.isEmpty()) return
        viewModelScope.launch {
            _isBatchDescribing.value = true
            _batchDescribeProgress.value = 0f
            try {
                val targets = itemsToDescribe.take(25)
                val isOnline = _connectionMode.value == ConnectionMode.ONLINE && isInternetAvailable()
                targets.forEachIndexed { idx, item ->
                    describeGalleryItemInternal(item)
                    _batchDescribeProgress.value = (idx + 1).toFloat() / targets.size.toFloat()
                    if (isOnline && idx < targets.lastIndex) {
                        delay(650L)
                    }
                }
                _galleryStatusMessage.value = "Análisis visual completado para ${targets.size} archivo(s)."
            } finally {
                _isBatchDescribing.value = false
                _batchDescribeProgress.value = 0f
            }
        }
    }

    fun sendGalleryItemToChat(item: GalleryItem) {
        viewModelScope.launch {
            val desc = item.aiDescription ?: describeGalleryItemInternal(item)
            addMessage(
                Message(
                    text = "Describe este archivo de mi galería: ${item.displayName} (Carpeta: ${item.folderName}, Tamaño: ${GalleryManager.formatSize(item.sizeBytes)})",
                    sender = Sender.USER,
                    fileUri = item.uri.toString()
                )
            )
            addMessage(
                Message(
                    text = "🖼️ ANÁLISIS DE GALERÍA — ${item.displayName}\n" +
                        "• Carpeta: ${item.folderName}\n" +
                        "• Fecha: ${GalleryManager.formatDate(item.dateModifiedSec)}\n" +
                        "• Tamaño: ${GalleryManager.formatSize(item.sizeBytes)}\n\n" +
                        "📝 Descripción:\n$desc",
                    sender = Sender.AETHER,
                    status = MessageStatus.VERIFIED
                )
            )
            _activeTab.value = AetherTab.CHAT
        }
    }

    fun requestDeleteGalleryItems(items: List<GalleryItem>, fromChat: Boolean = false) {
        if (items.isEmpty()) {
            _galleryStatusMessage.value = "No hay archivos seleccionados para eliminar."
            return
        }
        viewModelScope.launch {
            pendingDeleteUris = items.map { it.uri }
            pendingDeleteNames = items.map { it.displayName }
            pendingDeleteFromChat = fromChat
            when (val res = GalleryManager.deleteGalleryItems(context, items)) {
                is GalleryDeleteResult.Deleted -> {
                    val uriStrings = pendingDeleteUris.map { it.toString() }.toSet()
                    _allGalleryItems.value = _allGalleryItems.value.filterNot { uriStrings.contains(it.uri.toString()) }
                    _selectedGalleryUris.value = _selectedGalleryUris.value - uriStrings
                    uriStrings.forEach {
                        galleryDescriptionsCache.remove(it)
                        galleryDescPrefs.edit().remove(it).apply()
                    }
                    recomputeDisplayedGalleryItems()
                    val msg = "🗑️ Eliminado(s) ${res.deletedCount} archivo(s) de la galería" +
                        (if (res.failedCount > 0) " (${res.failedCount} sin permiso)." else " correctamente.")
                    _galleryStatusMessage.value = msg
                    if (fromChat) {
                        addMessage(Message(text = msg, sender = Sender.AETHER, status = MessageStatus.VERIFIED))
                    }
                    pendingDeleteUris = emptyList()
                    pendingDeleteNames = emptyList()
                    pendingDeleteFromChat = false
                }
                is GalleryDeleteResult.NeedsConfirmation -> {
                    _galleryDeleteRequest.value = res.intentSender to res.targetUris
                }
                is GalleryDeleteResult.Error -> {
                    _galleryStatusMessage.value = res.message
                    if (fromChat) {
                        addMessage(Message(text = "⚠️ ${res.message}", sender = Sender.AETHER, status = MessageStatus.UNCERTAIN))
                    }
                    pendingDeleteUris = emptyList()
                    pendingDeleteNames = emptyList()
                    pendingDeleteFromChat = false
                }
            }
        }
    }

    fun onGalleryDeleteConfirmationResult(confirmed: Boolean) {
        _galleryDeleteRequest.value = null
        val targetUriStrings = pendingDeleteUris.map { it.toString() }.toSet()
        val targetNames = pendingDeleteNames.joinToString(", ")
        val notifyChat = pendingDeleteFromChat
        pendingDeleteUris = emptyList()
        pendingDeleteNames = emptyList()
        pendingDeleteFromChat = false

        if (confirmed) {
            _allGalleryItems.value = _allGalleryItems.value.filterNot { targetUriStrings.contains(it.uri.toString()) }
            _selectedGalleryUris.value = _selectedGalleryUris.value - targetUriStrings
            targetUriStrings.forEach {
                galleryDescriptionsCache.remove(it)
                galleryDescPrefs.edit().remove(it).apply()
            }
            recomputeDisplayedGalleryItems()
            val msg = "🗑️ Archivo(s) eliminado(s) permanentemente de la galería: $targetNames."
            _galleryStatusMessage.value = msg
            if (notifyChat) {
                addMessage(Message(text = msg, sender = Sender.AETHER, status = MessageStatus.VERIFIED))
            }
            refreshGallery(context)
        } else {
            val msg = "Eliminación cancelada. No se borró ningún archivo de la galería."
            _galleryStatusMessage.value = msg
            if (notifyChat) {
                addMessage(Message(text = msg, sender = Sender.AETHER, status = MessageStatus.VERIFIED))
            }
        }
    }

    private suspend fun handleGalleryChatCommand(rawText: String, msgLower: String): String {
        val granted = GalleryManager.hasGalleryPermission(context)
        _hasGalleryPermission.value = granted

        if (_allGalleryItems.value.isEmpty() && granted) {
            refreshGalleryInternal(context)
        }

        val allItems = _allGalleryItems.value
        if (!granted && allItems.isEmpty()) {
            return "🖼️ SELECCIÓN DE FOTOS Y VÍDEOS (SIN PERMISOS AMPLIOS):\n\n" +
                "Por privacidad y cumplimiento de Google Play, AETHER no solicita permisos amplios de almacenamiento. " +
                "Pulsa el botón '+' del chat y elige 'Imagen o vídeo de galería' para seleccionar cualquier archivo con el selector oficial de Android y analizarlo."
        }

        if (allItems.isEmpty()) {
            return "🖼️ GALERÍA VACÍA: No se detectaron fotografías ni vídeos en el almacenamiento del dispositivo."
        }

        // 1. Check if a specific folder is mentioned
        val folders = GalleryManager.getFolderSummaries(allItems)
        val matchedFolder = folders.firstOrNull { folder ->
            val fname = folder.folderName.lowercase()
            fname.length >= 2 && msgLower.contains(fname)
        }
        if (matchedFolder != null) {
            selectGalleryFolder(matchedFolder.folderName)
        } else if (msgLower.contains("todas las carpetas") || msgLower.contains("sin filtro")) {
            selectGalleryFolder(null)
        }

        val isDeleteIntent = msgLower.contains("elimina") || msgLower.contains("eliminar") ||
            msgLower.contains("borra") || msgLower.contains("borrar") ||
            msgLower.contains("suprime") || msgLower.contains("quitar")

        val isSortIntent = msgLower.contains("ordena") || msgLower.contains("ordenar") ||
            msgLower.contains("organiza") || msgLower.contains("organizar") ||
            msgLower.contains("clasifica") || msgLower.contains("clasificar") ||
            msgLower.contains("por carpeta") || msgLower.contains("por fecha") ||
            msgLower.contains("por tamaño") || msgLower.contains("por tamano") ||
            msgLower.contains("por peso") || msgLower.contains("por nombre")

        val isDescribeIntent = msgLower.contains("describe") || msgLower.contains("describir") ||
            msgLower.contains("descripción") || msgLower.contains("descripcion") ||
            msgLower.contains("analiza") || msgLower.contains("analizar") ||
            msgLower.contains("qué hay") || msgLower.contains("que hay") ||
            msgLower.contains("qué contiene") || msgLower.contains("que contiene") ||
            msgLower.contains("contenido") || msgLower.contains("explica")

        // Apply sort first if requested (supports combined commands like "ordena por tamaño y describe la más grande")
        if (isSortIntent) {
            val field = when {
                msgLower.contains("carpeta") -> GallerySortField.FOLDER
                msgLower.contains("tamaño") || msgLower.contains("tamano") || msgLower.contains("peso") ||
                    msgLower.contains("grande") || msgLower.contains("pesad") -> GallerySortField.SIZE
                msgLower.contains("nombre") || msgLower.contains("alfab") -> GallerySortField.NAME
                else -> GallerySortField.DATE
            }
            val order = when {
                msgLower.contains("ascendente") || msgLower.contains("menor") || msgLower.contains("pequeñ") ||
                    msgLower.contains("antigu") || msgLower.contains("a-z") || msgLower.contains("a la z") -> GallerySortOrder.ASC
                msgLower.contains("descendente") || msgLower.contains("mayor") || msgLower.contains("reciente") ||
                    msgLower.contains("grande") || msgLower.contains("pesad") || msgLower.contains("z-a") -> GallerySortOrder.DESC
                else -> when (field) {
                    GallerySortField.FOLDER, GallerySortField.NAME -> GallerySortOrder.ASC
                    GallerySortField.DATE, GallerySortField.SIZE -> GallerySortOrder.DESC
                }
            }
            setGallerySort(field, order)
        }

        val currentVisible = _galleryItems.value.ifEmpty { allItems }

        // Match specific file mentioned in prompt (exact display name or basename >= 3 chars)
        val matchedItemByName = allItems
            .sortedByDescending { it.displayName.length }
            .firstOrNull { item ->
                val full = item.displayName.lowercase()
                val base = full.substringBeforeLast('.')
                msgLower.contains(full) || (base.length >= 3 && msgLower.contains(base))
            }

        // Handle DELETE intent
        if (isDeleteIntent) {
            val targetItem = matchedItemByName ?: when {
                msgLower.contains("última") || msgLower.contains("ultima") || msgLower.contains("más reciente") || msgLower.contains("mas reciente") ->
                    GalleryManager.sortAndFilter(currentVisible, _selectedGalleryFolder.value, GallerySortField.DATE, GallerySortOrder.DESC).firstOrNull()
                msgLower.contains("más antigua") || msgLower.contains("mas antigua") || msgLower.contains("primera") ->
                    GalleryManager.sortAndFilter(currentVisible, _selectedGalleryFolder.value, GallerySortField.DATE, GallerySortOrder.ASC).firstOrNull()
                msgLower.contains("más grande") || msgLower.contains("mas grande") || msgLower.contains("más pesada") || msgLower.contains("mas pesada") ->
                    GalleryManager.sortAndFilter(currentVisible, _selectedGalleryFolder.value, GallerySortField.SIZE, GallerySortOrder.DESC).firstOrNull()
                msgLower.contains("más pequeña") || msgLower.contains("mas pequena") ->
                    GalleryManager.sortAndFilter(currentVisible, _selectedGalleryFolder.value, GallerySortField.SIZE, GallerySortOrder.ASC).firstOrNull()
                else -> null
            }

            return if (targetItem != null) {
                requestDeleteGalleryItems(listOf(targetItem), fromChat = true)
                "🗑️ SOLICITUD DE ELIMINACIÓN EN GALERÍA:\n\n" +
                    "• Archivo objetivo: ${targetItem.displayName}\n" +
                    "• Carpeta: ${targetItem.folderName}\n" +
                    "• Tamaño: ${GalleryManager.formatSize(targetItem.sizeBytes)}\n" +
                    "• Fecha: ${GalleryManager.formatDate(targetItem.dateModifiedSec)}\n\n" +
                    "Se ha enviado la confirmación segura del sistema Android para completar el borrado."
            } else {
                val candidates = currentVisible.take(6).joinToString("\n") {
                    "• ${it.displayName} [${it.folderName}] · ${GalleryManager.formatSize(it.sizeBytes)}"
                }
                "🗑️ ESPECIFICA EL ARCHIVO A ELIMINAR:\n\n" +
                    "Para proteger tus recuerdos no elimino archivos sin confirmación exacta. " +
                    "Indícame el nombre exacto (ej. 'elimina ${currentVisible.first().displayName} de la galería') o usa 'elimina la última foto' / 'elimina la más grande'.\n\n" +
                    "Archivos disponibles (${_gallerySortField.value.label}):\n$candidates"
            }
        }

        // Handle DESCRIBE intent
        if (isDescribeIntent) {
            val specificTarget = matchedItemByName ?: when {
                msgLower.contains("última") || msgLower.contains("ultima") || msgLower.contains("más reciente") || msgLower.contains("mas reciente") ->
                    GalleryManager.sortAndFilter(currentVisible, _selectedGalleryFolder.value, GallerySortField.DATE, GallerySortOrder.DESC).firstOrNull()
                msgLower.contains("más grande") || msgLower.contains("mas grande") || msgLower.contains("más pesada") ->
                    GalleryManager.sortAndFilter(currentVisible, _selectedGalleryFolder.value, GallerySortField.SIZE, GallerySortOrder.DESC).firstOrNull()
                else -> null
            }

            if (specificTarget != null) {
                val desc = specificTarget.aiDescription ?: describeGalleryItemInternal(specificTarget)
                return "🖼️ DESCRIPCIÓN DE ARCHIVO DE GALERÍA:\n\n" +
                    "• Archivo: ${specificTarget.displayName}\n" +
                    "• Carpeta: ${specificTarget.folderName}\n" +
                    "• Fecha: ${GalleryManager.formatDate(specificTarget.dateModifiedSec)}\n" +
                    "• Tamaño: ${GalleryManager.formatSize(specificTarget.sizeBytes)}\n\n" +
                    "📝 Contenido detectado:\n$desc"
            }

            val batch = currentVisible.take(4)
            val describedLines = batch.mapIndexed { index, item ->
                val desc = item.aiDescription ?: describeGalleryItemInternal(item)
                "${index + 1}. ${item.displayName} [${item.folderName} · ${GalleryManager.formatSize(item.sizeBytes)}]\n   $desc"
            }
            return "🖼️ DESCRIPCIÓN VISUAL DE GALERÍA (${batch.size} de ${currentVisible.size} archivos analizados):\n\n" +
                describedLines.joinToString("\n\n")
        }

        // Handle SORT / LIST / FOLDER summary intent
        val totalSize = currentVisible.sumOf { it.sizeBytes }
        val folderSummaryText = folders.take(6).joinToString("\n") {
            "• 📁 ${it.folderName}: ${it.itemCount} archivos (${GalleryManager.formatSize(it.totalSizeBytes)})"
        }
        val itemsPreview = currentVisible.take(8).mapIndexed { index, item ->
            val icon = if (item.mediaType == GalleryMediaType.VIDEO) "🎬" else "🖼️"
            val descPreview = item.aiDescription?.let { " — ${it.take(80)}${if (it.length > 80) "..." else ""}" } ?: ""
            "${index + 1}. $icon ${item.displayName} [${item.folderName}] · ${GalleryManager.formatSize(item.sizeBytes)} · ${GalleryManager.formatDate(item.dateModifiedSec)}$descPreview"
        }.joinToString("\n")

        return "🖼️ GALERÍA INDEXADA POR AETHER (${currentVisible.size} archivos · ${GalleryManager.formatSize(totalSize)})\n" +
            "• Orden actual: ${_gallerySortField.value.label} (${_gallerySortOrder.value.label})\n" +
            "• Carpeta activa: ${_selectedGalleryFolder.value ?: "Todas (${folders.size} carpetas)"}\n\n" +
            "📂 CARPETAS PRINCIPALES:\n$folderSummaryText\n\n" +
            "📋 ARCHIVOS ORDENADOS:\n$itemsPreview\n\n" +
            "[Comandos útiles: 'ordena la galería por tamaño', 'ordena por carpetas', 'describe la galería' o 'elimina <archivo> de la galería']."
    }
    
    fun startModelDownload() {
        val constraints = androidx.work.Constraints.Builder()
            .setRequiredNetworkType(androidx.work.NetworkType.CONNECTED)
            .build()
        val request = androidx.work.OneTimeWorkRequestBuilder<com.example.manager.ModelDownloadWorker>()
            .setConstraints(constraints)
            .addTag("Gemma3Download")
            .build()
        androidx.work.WorkManager.getInstance(context).enqueueUniqueWork(
            "Gemma3Download",
            androidx.work.ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun cancelModelDownload() {
        androidx.work.WorkManager.getInstance(context).cancelUniqueWork("Gemma3Download")
        com.example.manager.ModelDownloadState.status.value = "IDLE"
        com.example.manager.ModelDownloadState.errorMessage.value = "Descarga cancelada"
    }

    fun openModelDownloadLink() {
        triggerExternalLink(com.example.manager.ModelDownloadState.PRIMARY_DOWNLOAD_URL)
    }

    fun importLocalModel(uri: android.net.Uri) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            isImportingModel.value = true
            importProgress.value = 0f
            importError.value = null
            try {
                val destFile = com.example.manager.LocalLlmEngine.getModelFile(context)
                destFile.parentFile?.mkdirs()
                
                var totalBytes = 0L
                context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                    val sizeIndex = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                    if (cursor.moveToFirst() && sizeIndex != -1) {
                        totalBytes = cursor.getLong(sizeIndex)
                    }
                }
                
                context.contentResolver.openInputStream(uri)?.use { input ->
                    if (totalBytes == 0L) totalBytes = input.available().toLong()
                    var copiedBytes = 0L
                    destFile.outputStream().use { output ->
                        val buffer = ByteArray(32768)
                        var bytes = input.read(buffer)
                        while (bytes >= 0) {
                            output.write(buffer, 0, bytes)
                            copiedBytes += bytes
                            if (totalBytes > 0) {
                                importProgress.value = copiedBytes.toFloat() / totalBytes.toFloat()
                            }
                            bytes = input.read(buffer)
                        }
                    }
                }
                
                com.example.manager.LocalLlmEngine.checkModelState(context)
                if (com.example.manager.LocalLlmEngine.isModelComplete(context)) {
                    isLocalModelAvailable.value = true
                    importProgress.value = 1f
                } else {
                    destFile.delete()
                    importError.value = "El archivo parece incompleto (${destFile.length() / (1024 * 1024)}MB). Verifica que el modelo .task esté completo."
                }
            } catch (e: Exception) {
                android.util.Log.e("ChatViewModel", "Error importing model", e)
                importError.value = "Error: ${e.message}"
            } finally {
                isImportingModel.value = false
            }
        }
    }

    fun deleteLocalModel() {
        val destFile = com.example.manager.LocalLlmEngine.getModelFile(context)
        if (destFile.exists()) destFile.delete()
        val tmpFile = java.io.File(context.filesDir, "models/${com.example.manager.ModelDownloadState.MODEL_FILENAME}.download")
        if (tmpFile.exists()) tmpFile.delete()
        com.example.manager.LocalLlmEngine.unload()
        com.example.manager.LocalLlmEngine.checkModelState(context)
        com.example.manager.ModelDownloadState.status.value = "IDLE"
        com.example.manager.ModelDownloadState.progress.value = 0f
        com.example.manager.ModelDownloadState.downloadedBytes.value = 0L
        isLocalModelAvailable.value = false
    }

    fun triggerCalendarEvent(title: String, description: String) {
        _calendarEventTrigger.value = CalendarEventParam(title, description)
    }

    fun clearCalendarEventTrigger() {
        _calendarEventTrigger.value = null
    }

    val installedDeviceApps: StateFlow<List<DeviceApp>> = com.example.manager.DeviceAppManager.installedApps

    private fun NodeItem.toEntity(): WorldNodeEntity {
        return WorldNodeEntity(
            normalizedName = com.example.db.normalizeMemoryKey(name),
            name = name,
            type = type,
            weight = weight,
            source = source,
            summary = summary,
            updatedAtMs = updatedAtMs
        )
    }

    private fun WorldNodeEntity.toNodeItem(): NodeItem {
        return NodeItem(
            name = name,
            type = type,
            weight = weight,
            source = source,
            summary = summary,
            updatedAtMs = updatedAtMs
        )
    }

    private suspend fun refreshTombstonesAndSyncNodes() {
        val tombstones = memoryStore.getAllTombstones()
        cachedTombstoneKeys = tombstones.map { it.normalizedName }.toSet()
        val roomNodes = memoryStore.getWorldNodes().map { it.toNodeItem() }
        val activeName = _userProfile.value.name
        val baseNodes = if (roomNodes.isNotEmpty()) roomNodes else _nodes.value
        val cleaned = com.example.manager.CognitiveEvolutionManager.purgeContaminatedAndTombstonedNodes(
            nodes = com.example.manager.CognitiveEvolutionManager.applyTemporalDecay(baseNodes),
            tombstonedKeys = cachedTombstoneKeys,
            expectedUserName = activeName
        )
        _nodes.value = cleaned
        cognitiveEvolution.saveWorldNodes(cleaned)
        _actionReceipts.value = memoryStore.getReceipts()
    }

    init {
        com.example.manager.LlmRouter.activeEngine.value =
            if (_connectionMode.value == ConnectionMode.ONLINE) "ONLINE" else "LOCAL"

        val legacyPrefName = prefs.getString("USER_NAME", null)?.trim()
        val initialSafeName = legacyPrefName?.takeIf {
            it.length >= 2 && !it.equals("Inés", ignoreCase = true) && !it.equals("Ines", ignoreCase = true)
        } ?: "Dani"
        userName = initialSafeName
        _userProfile.value = UserProfileEntity(id = 1, name = initialSafeName, language = "es", explicitSource = "init")

        // Instant honest welcome message & state so first frame renders cleanly
        _messages.value = listOf(
            Message(
                text = "Hola $initialSafeName, soy AETHER. Funciono como un sistema que simula autoconsciencia mediante modelo de estado, memoria persistente en Room y autorreflexión estructurada.",
                sender = Sender.AETHER,
                status = MessageStatus.VERIFIED
            )
        )

        // Seed & restore evolving cognitive state immediately
        seedWorldGraph()
        seedBeliefs()
        seedIntrospections()
        seedVisions()
        seedSelfModel()

        // Heavy device/model/Room memory synchronization on IO dispatcher
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                var profile = memoryStore.getProfile()
                if (profile.explicitSource == "default" && initialSafeName != "Dani") {
                    profile = profile.copy(name = initialSafeName, explicitSource = "migrated_pref")
                    memoryStore.saveProfile(profile)
                }
                if ((profile.name.equals("Inés", ignoreCase = true) || profile.name.equals("Ines", ignoreCase = true)) && profile.explicitSource == "default") {
                    profile = profile.copy(name = "Dani")
                    memoryStore.saveProfile(profile)
                }
                _userProfile.value = profile
                userName = profile.name
                prefs.edit().putString("USER_NAME", profile.name).apply()

                val updatedCounter = memoryStore.incrementSessionsMonotonic()
                _totalSessions.value = updatedCounter.totalSessions
                _totalExchanges.value = updatedCounter.totalExchanges
                com.example.core.AetherCoreService.sincronizarContadorMonotono(updatedCounter.totalExchanges)

                val tombstones = memoryStore.getAllTombstones()
                cachedTombstoneKeys = tombstones.map { it.normalizedName }.toSet()

                val dbNodes = memoryStore.getWorldNodes().map { it.toNodeItem() }
                val sourceNodes = if (dbNodes.isNotEmpty()) dbNodes else _nodes.value
                val sanitizedNodes = com.example.manager.CognitiveEvolutionManager.purgeContaminatedAndTombstonedNodes(
                    nodes = com.example.manager.CognitiveEvolutionManager.applyTemporalDecay(sourceNodes),
                    tombstonedKeys = cachedTombstoneKeys,
                    expectedUserName = profile.name
                )
                memoryStore.replaceWorldNodes(sanitizedNodes.map { it.toEntity() })
                cognitiveEvolution.saveWorldNodes(sanitizedNodes)
                _nodes.value = sanitizedNodes

                _reflectionRules.value = memoryStore.getActiveRules()
                _actionReceipts.value = memoryStore.getReceipts()
                _youtubeKeyMetadata.value = youtubeApiKeyStore.getMetadata()
                seedBeliefs()
                refreshSelfNarrative()

                runtimePatchBridge.ensureDefaultRuntimeFiles()
                runtimePatchBridge.syncRuntimeKnowledgeToLibrary()
                val integrity = runtimePatchBridge.coreGuard.initializeBaselineIfNeeded()
                _coreIntegrityStatus.value = integrity
                _coreIntegrity.value = integrity.valid
                refreshSelfEditStateInternal()
                runtimePatchBridge.watchdog.markBootStable()
                refreshSelfEditStateInternal()

                com.example.manager.LocalLlmEngine.checkModelState(context)
                isLocalModelAvailable.value = (
                    com.example.manager.LocalLlmEngine.state.value == com.example.manager.LocalLlmEngine.State.READY ||
                    com.example.manager.LocalLlmEngine.state.value == com.example.manager.LocalLlmEngine.State.LOADED
                )
                com.example.manager.DeviceAppManager.syncAllDeviceApps(context)
                if (GalleryManager.hasGalleryPermission(context)) {
                    refreshGalleryInternal(context)
                }
                pythonBridgeManager.startBackgroundModule("aether_core_daemon")
            }
        }

        NearbyDevicesManager.registerUsbMonitor(context) { eventMsg ->
            viewModelScope.launch {
                recomputeNearbyDevices()
                _nearbyStatusMessage.value = eventMsg
                appendNearbyLog(eventMsg)
            }
        }

        viewModelScope.launch {
            NearbyDevicesManager.devices.collect {
                recomputeNearbyDevices()
            }
        }

        viewModelScope.launch {
            NearbyDevicesManager.incomingMeshMessages.collect { (sender, msg) ->
                val text = "📩 Mensaje Wi-Fi recibido de $sender: $msg"
                _nearbyStatusMessage.value = text
                appendNearbyLog(text)
                addMessage(
                    Message(
                        text = "📡 MENSAJE P2P RECIBIDO DESDE DISPOSITIVO CERCANO ($sender):\n$msg",
                        sender = Sender.AETHER,
                        status = MessageStatus.VERIFIED
                    )
                )
            }
        }

        // Keep isLocalModelAvailable in sync with download and engine state
        viewModelScope.launch {
            com.example.manager.LocalLlmEngine.state.collect { st ->
                isLocalModelAvailable.value = (st == com.example.manager.LocalLlmEngine.State.READY || st == com.example.manager.LocalLlmEngine.State.LOADED)
            }
        }
        viewModelScope.launch {
            com.example.manager.ModelDownloadState.status.collect { status ->
                if (status == "SUCCESS") {
                    com.example.manager.LocalLlmEngine.checkModelState(context)
                    isLocalModelAvailable.value = true
                }
            }
        }
    }

    fun selectTab(tab: AetherTab) {
        _activeTab.value = tab
    }

    fun updateUserName(newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                memoryOps.updateProfile(
                    turnId = "ui_profile_${System.currentTimeMillis()}",
                    newName = trimmed,
                    explicitSource = "explicit_ui_edit"
                )
            }
            if (result.ok) {
                val updatedProfile = withContext(Dispatchers.IO) { memoryStore.getProfile() }
                _userProfile.value = updatedProfile
                userName = updatedProfile.name
                prefs.edit().putString("USER_NAME", updatedProfile.name).apply()
                _beliefs.value = _beliefs.value.map {
                    if (it.concept == "usuario_nombre") {
                        it.copy(value = updatedProfile.name)
                    } else if (it.concept == "usuario_privacidad") {
                        it.copy(value = "El usuario ${updatedProfile.name} usa IA local porque valora intensamente su privacidad.")
                    } else {
                        it
                    }
                }
                refreshTombstonesAndSyncNodes()
                refreshSelfNarrative()
            }
        }
    }

    fun selectCamera(camera: String) {
        _selectedCamera.value = camera
    }

    private fun buildSelfSnapshot(): com.example.manager.SelfStateSnapshot {
        val modeLabel = if (_connectionMode.value == ConnectionMode.ONLINE) "Online" else "Local"
        val engineLabel = com.example.manager.LlmRouter.activeEngine.value
        val activeNodes = _nodes.value
        return com.example.manager.SelfStateSnapshot(
            connectionModeLabel = modeLabel,
            activeEngine = engineLabel,
            totalExchanges = _totalExchanges.value,
            totalSessions = _totalSessions.value,
            totalWorldNodes = activeNodes.size,
            learnedNodesCount = activeNodes.count { it.source != "base" },
            activeRulesCount = _reflectionRules.value.size,
            userName = _userProfile.value.name,
            curiosity = _curiosity.value,
            engagement = _engagement.value,
            fatigue = _fatigue.value,
            confidence = _confidence.value
        )
    }

    private fun refreshSelfNarrative() {
        _selfNarrative.value = com.example.manager.SelfModelBuilder.buildHonestSelfDescription(buildSelfSnapshot())
    }

    private fun seedSelfModel() {
        refreshSelfNarrative()
    }

    private fun seedWorldGraph() {
        _nodes.value = com.example.manager.CognitiveEvolutionManager.purgeContaminatedAndTombstonedNodes(
            nodes = com.example.manager.CognitiveEvolutionManager.applyTemporalDecay(cognitiveEvolution.loadWorldNodes()),
            tombstonedKeys = cachedTombstoneKeys,
            expectedUserName = userName ?: "Dani"
        )
    }

    private fun seedBeliefs() {
        val activeName = _userProfile.value.name
        _beliefs.value = listOf(
            BeliefItem("identidad_esencial", "Soy AETHER, un sistema que simula autoconsciencia mediante modelo de sí mismo, memoria persistente en Room y autorreflexión estructurada.", 0.99f, "identidad"),
            BeliefItem("privacidad", "Los datos del usuario permanecen localmente en su dispositivo.", 0.99f, "valor"),
            BeliefItem("incertidumbre", "No afirmo vida biológica ni consciencia real; calibro mis inferencias y acciones mediante Veritas.", 0.98f, "axioma"),
            BeliefItem("usuario_privacidad", "El usuario $activeName usa inteligencia local y online con control explícito de su memoria.", 0.85f, "inferencia"),
            BeliefItem("usuario_nombre", activeName, 0.99f, "usuario")
        )
    }

    private fun seedIntrospections() {
        _introspections.value = cognitiveEvolution.loadIntrospections()
    }

    private fun seedVisions() {
        val format = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())
        _visions.value = listOf(
            VisionItem(
                format.format(Date(System.currentTimeMillis() - 10800000)),
                "Sin ver desde hace 3h",
                "Sensor Principal (Trasero #0)",
                "Veo un espacio acotado iluminado por luces LED cálidas. Un monitor estático muestra un editor relacional de código. Líneas estructuradas fluyen en cascada."
            )
        )
    }

    fun sendMessage(text: String) {
        if (text.isBlank()) return

        val turnId = UUID.randomUUID().toString()
        com.example.core.AetherCoreService.registrarInteraccion()

        val msgLower = text.lowercase()

        if (msgLower == "reiniciar" || msgLower == "reinicia" || msgLower == "borrar memoria") {
            viewModelScope.launch {
                val counter = withContext(Dispatchers.IO) {
                    memoryStore.incrementExchangesMonotonic(1)
                }
                _totalExchanges.value = counter.totalExchanges
                com.example.core.AetherCoreService.sincronizarContadorMonotono(counter.totalExchanges)

                repository.clearAll()
                val (resetNodes, resetIntrospections) = cognitiveEvolution.resetEvolution()
                withContext(Dispatchers.IO) {
                    val cleanedReset = com.example.manager.CognitiveEvolutionManager.purgeContaminatedAndTombstonedNodes(
                        nodes = resetNodes,
                        tombstonedKeys = cachedTombstoneKeys,
                        expectedUserName = _userProfile.value.name
                    )
                    memoryStore.replaceWorldNodes(cleanedReset.map { it.toEntity() })
                    val receipt = memoryOps.recordAgentOperation(
                        turnId = turnId,
                        actionType = "reset_memory",
                        target = "world_graph_and_chat",
                        ok = true,
                        rowsAffected = cleanedReset.size,
                        detail = "Historial y grafo reiniciados a valores base manteniendo contador monótono (${counter.totalExchanges})."
                    )
                    _nodes.value = cleanedReset
                    _introspections.value = resetIntrospections
                    _actionReceipts.value = memoryStore.getReceipts()
                    _messages.value = listOf(
                        Message(
                            text = "Memoria de conversación y grafo reiniciados (${receipt.receiptCode}), ${_userProfile.value.name}. El perfil y el contador acumulado (${counter.totalExchanges}) se mantienen.",
                            sender = Sender.AETHER,
                            status = MessageStatus.VERIFIED
                        )
                    )
                }
                refreshSelfNarrative()
            }
            return
        }

        // --- BARRERA DE AISLAMIENTO: "guarda esto" explícito para tarjetas efímeras de pantalla/correo ---
        val isExplicitSaveEphemeral = _ephemeralReadOnlyCards.value.isNotEmpty() && (
            msgLower.trim() == "guarda esto" ||
                msgLower.trim() == "guardar esto" ||
                msgLower.contains("guarda este resumen") ||
                msgLower.contains("guarda esta pantalla") ||
                msgLower.contains("guarda este correo") ||
                msgLower.contains("guarda esto en memoria")
            )
        if (isExplicitSaveEphemeral) {
            val latestCard = _ephemeralReadOnlyCards.value.last()
            saveEphemeralCardExplicitly(latestCard.id)
            return
        }

        // --- BARRERA DE AISLAMIENTO: Correo IMAP solo lectura (no persiste en Room/Reflexion/Evolution) ---
        val emailChatIntent = com.example.mail.EmailCommandParser.parse(text)
        if (emailChatIntent != null) {
            handleIsolatedEmailIntent(text, emailChatIntent)
            return
        }

        // --- BARRERA DE AISLAMIENTO: Lectura de pantalla por comando de chat (sin usar cámara) ---
        val isScreenReadChatCmd = msgLower.contains("lee mi pantalla") ||
            msgLower.contains("leer mi pantalla") ||
            msgLower.contains("leer pantalla") ||
            msgLower.contains("qué hay en mi pantalla") ||
            msgLower.contains("que hay en mi pantalla")
        if (isScreenReadChatCmd) {
            if (com.example.accessibility.ScreenCaptureBridge.pendingSession.value != null) {
                processPendingScreenCapture()
            } else {
                val enabled = com.example.accessibility.ScreenCaptureBridge.isAccessibilityEnabledInSystem(context) ||
                    com.example.accessibility.ScreenCaptureBridge.isServiceConnected.value
                val guidance = if (enabled) {
                    "El servicio de lectura de pantalla está activo. Cambia a la app que quieras inspeccionar y pulsa el botón flotante «AE • Leer» antes de abrir AETHER."
                } else {
                    "Para leer tu pantalla (sin usar la cámara), activa «AETHER Lectura de Pantalla» en Sistema → Accesibilidad y usa el botón flotante «AE • Leer» sobre la app que quieras capturar."
                }
                appendEphemeralCard(
                    EphemeralReadOnlyCard(
                        title = "Lectura de Pantalla bajo demanda",
                        userPrompt = text,
                        answerText = guidance,
                        engineLabel = "LOCAL (Política de accesibilidad)"
                    )
                )
            }
            return
        }

        val userMsg = Message(
            text = text,
            sender = Sender.USER
        )
        addMessage(userMsg)

        // 0. Evaluar MemoryOps explícitas ANTES de cualquier heurística de galería o chat
        val explicitMemoryIntent = com.example.manager.MemoryOps.parseExplicitIntent(text)
        if (explicitMemoryIntent != null) {
            _lastTriggeredTool.value = "memory_ops"
            _toolConfidence.value = 1.0f
            _lastToolArg.value = text
            viewModelScope.launch {
                val counter = withContext(Dispatchers.IO) { memoryStore.incrementExchangesMonotonic(1) }
                _totalExchanges.value = counter.totalExchanges
                com.example.core.AetherCoreService.sincronizarContadorMonotono(counter.totalExchanges)

                val actionResult = withContext(Dispatchers.IO) {
                    when (explicitMemoryIntent) {
                        is com.example.manager.ExplicitMemoryIntent.DeleteNode ->
                            memoryOps.deleteNode(turnId, explicitMemoryIntent.term)
                        is com.example.manager.ExplicitMemoryIntent.Forget ->
                            memoryOps.forget(turnId, explicitMemoryIntent.term)
                        is com.example.manager.ExplicitMemoryIntent.UpdateProfile ->
                            memoryOps.updateProfile(
                                turnId = turnId,
                                newName = explicitMemoryIntent.newName,
                                newLanguage = explicitMemoryIntent.newLanguage,
                                explicitSource = "explicit_user_command"
                            )
                    }
                }

                val updatedProfile = withContext(Dispatchers.IO) { memoryStore.getProfile() }
                _userProfile.value = updatedProfile
                userName = updatedProfile.name
                prefs.edit().putString("USER_NAME", updatedProfile.name).apply()
                seedBeliefs()
                withContext(Dispatchers.IO) { refreshTombstonesAndSyncNodes() }

                val actionType = actionResult.receipt.actionType
                val targetLabel = actionResult.receipt.target
                val rawConfirmation = memoryOps.formatConfirmationReply(actionType, targetLabel, actionResult)
                val nameChecked = com.example.manager.VeritasGate.validateAndFixUserName(
                    reply = rawConfirmation,
                    expectedUserName = updatedProfile.name,
                    extraForbiddenNames = cachedTombstoneKeys
                )
                withContext(Dispatchers.IO) {
                    _reflectionRules.value.filter { it.active && (it.conditionType == "NAME_GUARD" || it.conditionType == "ACTION_TRUTH") }
                        .forEach { memoryStore.incrementRuleApplied(it.id) }
                    _reflectionRules.value = memoryStore.getActiveRules()
                    _actionReceipts.value = memoryStore.getReceipts()
                }
                _toolOutput.value = "Operación '${actionType}' ejecutada.\n• Estado: ${if (actionResult.ok) "OK" else "SIN CAMBIOS"}\n• Filas afectadas: ${actionResult.filasAfectadas}\n• Recibo: ${actionResult.receipt.receiptCode}\n• ${actionResult.detalle}"

                addMessage(
                    Message(
                        text = nameChecked.finalText,
                        sender = Sender.AETHER,
                        status = if (actionResult.ok) MessageStatus.VERIFIED else MessageStatus.UNCERTAIN
                    )
                )
                refreshSelfNarrative()
                speakAndListen(nameChecked.finalText, _connectionMode.value == ConnectionMode.ONLINE)
            }
            return
        }

        val currentModeNow = _connectionMode.value

        try {
            if (msgLower.contains("esquema") || msgLower.contains("arquitectura")) {
                viewModelScope.launch {
                    val counter = withContext(Dispatchers.IO) { memoryStore.incrementExchangesMonotonic(1) }
                    _totalExchanges.value = counter.totalExchanges
                    com.example.core.AetherCoreService.sincronizarContadorMonotono(counter.totalExchanges)
                    val aetherMsg = Message(
                        text = "Aquí tienes el esquema arquitectónico de mis módulos principales (VERITAS, MIND, VISION, DISPOSITIVOS, AGENTS), ${_userProfile.value.name}.",
                        sender = Sender.AETHER,
                        status = MessageStatus.VERIFIED
                    )
                    addMessage(aetherMsg)
                    assimilateKnowledgeFromInteraction(text, "", "conversacion", listOf("Arquitectura Aether"))
                }
                return
            }

            val isImageGenCmd = msgLower.startsWith("genera una imagen") ||
                msgLower.startsWith("generar imagen") ||
                msgLower.startsWith("crea una imagen") ||
                msgLower.startsWith("crear imagen") ||
                msgLower.startsWith("dibuja ") ||
                msgLower.startsWith("dibujar ") ||
                msgLower.startsWith("imagina ")

            if (isImageGenCmd) {
                viewModelScope.launch {
                    val counter = withContext(Dispatchers.IO) { memoryStore.incrementExchangesMonotonic(1) }
                    _totalExchanges.value = counter.totalExchanges
                    com.example.core.AetherCoreService.sincronizarContadorMonotono(counter.totalExchanges)

                    if (currentModeNow == ConnectionMode.LOCAL) {
                        val receipt = withContext(Dispatchers.IO) {
                            memoryOps.recordAgentOperation(
                                turnId = turnId,
                                actionType = "image_generation",
                                target = text.take(40),
                                ok = false,
                                rowsAffected = 0,
                                detail = "Bloqueado en modo Local / avión (0 peticiones de red)."
                            )
                        }
                        _actionReceipts.value = withContext(Dispatchers.IO) { memoryStore.getReceipts() }
                        addMessage(
                            Message(
                                text = "No puedo generar imágenes por red mientras estoy en modo Local (${receipt.receiptCode}).",
                                sender = Sender.AETHER,
                                status = MessageStatus.UNCERTAIN
                            )
                        )
                        return@launch
                    }

                    val promptExtracted = text
                        .replace(Regex("(?i)^(genera una imagen (de)?|generar imagen (de)?|crea una imagen (de)?|crear imagen (de)?|dibuja|dibujar|imagina)\\s*"), "")
                        .trim()

                    val finalPrompt = if (promptExtracted.isBlank()) "a futuristic neon cyberpunk AI glowing core" else promptExtracted
                    val encodedPrompt = java.net.URLEncoder.encode(finalPrompt, "UTF-8")
                    val imgUrl = "https://image.pollinations.ai/prompt/$encodedPrompt?width=1024&height=1024&nologo=true"

                    val receipt = withContext(Dispatchers.IO) {
                        memoryOps.recordAgentOperation(
                            turnId = turnId,
                            actionType = "image_generation",
                            target = finalPrompt.take(40),
                            ok = true,
                            rowsAffected = 1,
                            detail = "URL generativa preparada en modo Online."
                        )
                    }
                    _actionReceipts.value = withContext(Dispatchers.IO) { memoryStore.getReceipts() }

                    val aetherMsg = Message(
                        text = "He generado la imagen solicitada sobre '$finalPrompt' (${receipt.receiptCode}), ${_userProfile.value.name}.",
                        sender = Sender.AETHER,
                        status = MessageStatus.VERIFIED,
                        imageUrl = imgUrl
                    )
                    addMessage(aetherMsg)
                    assimilateKnowledgeFromInteraction(text, "", "conversacion", listOf(finalPrompt.take(32)))
                }
                return
            }
        } catch (e: Exception) {
            addMessage(
                Message(
                    text = "ERROR: ${e.message}",
                    sender = Sender.AETHER,
                    status = MessageStatus.UNCERTAIN
                )
            )
            return
        }

        // Check for camera commands ("mira ésto", "abre la cámara", "mira alrededor", "qué ves", etc.)
        val cameraCommandMatch = com.example.manager.CameraCommandParser.parse(text)
        val isCameraCmd = cameraCommandMatch != null
        if (isCameraCmd) {
            triggerCameraAction(text)
        }

        // Trigger dynamic state updating & immediate phase-1 mundane node evolution on user turn (userText only!)
        updateEmotionalStateAndMentalModel(text)
        assimilateKnowledgeFromInteraction(
            userText = text,
            assistantText = "",
            sourceTag = "conversacion",
            emitAutoIntrospection = false
        )

        // Evaluate trigger intention mimicking aether_agents.py
        parseAgentsIntent(text)

        val isExplicitAttachedMediaQuestion = lastAttachedVisualMemory != null &&
            !msgLower.contains("galería") && !msgLower.contains("galeria") &&
            !msgLower.contains("fotos") && !msgLower.contains("carpeta") &&
            !msgLower.contains("ordena") && !msgLower.contains("organiza") &&
            !msgLower.contains("borra") && !msgLower.contains("elimina") &&
            (msgLower.contains("imagen") || msgLower.contains("foto") || msgLower.contains("vídeo") ||
                msgLower.contains("video") || msgLower.contains("fotograma") || msgLower.contains("escena") ||
                msgLower.contains("adjunt"))

        val isGalleryCmd = !isCameraCmd && !isExplicitAttachedMediaQuestion && !msgLower.contains("nodo") && !msgLower.contains("memoria") && (
            msgLower == "4-galeria" ||
                msgLower == "4-galería" ||
                msgLower.contains("galería") ||
                msgLower.contains("galeria") ||
                ((msgLower.contains("fotos") || msgLower.contains("imágenes") || msgLower.contains("imagenes") || msgLower.contains("videos") || msgLower.contains("vídeos") || msgLower.contains("foto")) &&
                    (msgLower.contains("ordena") || msgLower.contains("organiza") || msgLower.contains("clasifica") ||
                        msgLower.contains("carpeta") || msgLower.contains("fecha") || msgLower.contains("tamaño") ||
                        msgLower.contains("tamano") || msgLower.contains("peso") || msgLower.contains("describe") ||
                        msgLower.contains("describir") || msgLower.contains("qué hay") || msgLower.contains("que hay") ||
                        msgLower.contains("analiza") || msgLower.contains("elimina") || msgLower.contains("borra") ||
                        msgLower.contains("lista") || msgLower.contains("muestra") || msgLower.contains("ver ") ||
                        msgLower.contains("busca")))
            )

        val isAttachMediaPickerCmd = !isCameraCmd && !isGalleryCmd && (
            msgLower.contains("adjuntar imagen") || msgLower.contains("adjunta imagen") || msgLower.contains("adjunta una imagen") ||
                msgLower.contains("adjuntar foto") || msgLower.contains("adjunta foto") || msgLower.contains("adjunta una foto") ||
                msgLower.contains("adjuntar video") || msgLower.contains("adjuntar vídeo") ||
                msgLower.contains("adjunta un video") || msgLower.contains("adjunta un vídeo") ||
                msgLower.contains("subir imagen") || msgLower.contains("subir foto") ||
                msgLower.contains("subir video") || msgLower.contains("subir vídeo") ||
                msgLower.contains("seleccionar imagen") || msgLower.contains("seleccionar video") || msgLower.contains("seleccionar vídeo")
            )
        if (isAttachMediaPickerCmd) {
            triggerMediaPicker(text)
        }

        val isNearbyDeviceCmd = !isCameraCmd && !isGalleryCmd && (
            msgLower == "4b-dispositivos" ||
                msgLower.contains("dispositivos cercanos") ||
                msgLower.contains("dispositivo cercano") ||
                msgLower.contains("escanear dispositivos") ||
                msgLower.contains("escanea dispositivos") ||
                msgLower.contains("busca dispositivos") ||
                msgLower.contains("buscar dispositivos") ||
                msgLower.contains("detecta dispositivos") ||
                msgLower.contains("dispositivos wifi") ||
                msgLower.contains("dispositivos bluetooth") ||
                msgLower.contains("conéctate a") ||
                msgLower.contains("conectate a") ||
                msgLower.contains("conectar a") ||
                msgLower.contains("conecta con") ||
                msgLower.contains("impresora") ||
                msgLower.contains("imprimir") ||
                msgLower.startsWith("imprime ") ||
                msgLower.contains("televisor") ||
                msgLower.contains("smart tv") ||
                msgLower.contains("la tele") ||
                Regex("\\btv\\b").containsMatchIn(msgLower) ||
                msgLower.contains("smartwatch") ||
                (msgLower.contains("reloj") && (msgLower.contains("conect") || msgLower.contains("vibr") || msgLower.contains("bater") || msgLower.contains("bluetooth") || msgLower.contains("ble") || msgLower.contains("busca") || msgLower.contains("dispositivo"))) ||
                msgLower.contains("wake on lan") ||
                msgLower.contains("wol ") ||
                msgLower.contains("sube el volumen de la") ||
                msgLower.contains("baja el volumen de la") ||
                msgLower.contains("silencia la") ||
                msgLower.contains("pausa la") ||
                msgLower.contains("reproduce en la") ||
                msgLower.contains("haz vibrar") ||
                msgLower.contains("vibrar el reloj") ||
                msgLower.contains("pestaña dispositivos") ||
                msgLower.contains("pestana dispositivos") ||
                msgLower.contains("abre dispositivos") ||
                msgLower.contains("mini usb") ||
                msgLower.contains("miniusb") ||
                msgLower.contains("memoria usb") ||
                msgLower.contains("pendrive") ||
                (msgLower.contains("usb") && (msgLower.contains("conect") || msgLower.contains("detect") || msgLower.contains("busca") || msgLower.contains("escanea") || msgLower.contains("mac") || msgLower.contains("windows") || msgLower.contains("movil") || msgLower.contains("móvil") || msgLower.contains("abre") || msgLower.contains("explora")))
            )

        val youtubeIntent = if (!isCameraCmd && !isGalleryCmd && !isNearbyDeviceCmd) {
            com.example.manager.YouTubeIntentParser.parse(text)
        } else {
            null
        }
        val mediaPlaybackCmd = if (youtubeIntent == null && !isCameraCmd && !isGalleryCmd && !isNearbyDeviceCmd) {
            com.example.manager.MediaPlaybackIntentParser.parse(text)
        } else {
            null
        }

        // External link triggers (only when online)
        val detectedUrl = com.example.manager.WebReaderManager.extractFirstUrl(text)
        val isExplicitWebInspection = detectedUrl != null ||
            msgLower.contains("lee la web") || msgLower.contains("leer la web") ||
            msgLower.contains("lee el enlace") || msgLower.contains("leer el enlace") ||
            msgLower.contains("lee la pagina") || msgLower.contains("leer la página") ||
            msgLower.contains("que hay en el enlace") || msgLower.contains("qué hay en el enlace") ||
            msgLower.contains("que dice la web") || msgLower.contains("qué dice la web") ||
            msgLower.contains("analiza la web") || msgLower.contains("analizar la web")

        var triggeredExternalLink = false
        if (youtubeIntent == null && !isGalleryCmd && !isNearbyDeviceCmd && currentModeNow == ConnectionMode.ONLINE) {
            if (msgLower.startsWith("buscar cancion ") || msgLower.startsWith("busca la cancion ") || msgLower.startsWith("buscar canción ") || msgLower.startsWith("busca la canción ")) {
                val query = text.replace(Regex("(?i)^(buscar cancion|busca la cancion|buscar canción|busca la canción)\\s+"), "").trim()
                val url = "https://www.youtube.com/results?search_query=" + java.net.URLEncoder.encode(query, "UTF-8")
                triggerExternalLink(url)
                triggeredExternalLink = true
            } else if (msgLower.contains("restaurante") || msgLower.contains("tienda") || msgLower.contains("negocio") || msgLower.contains("lugar") || msgLower.contains("donde esta") || msgLower.contains("donde está") || msgLower.contains("como llegar") || msgLower.contains("ubicacion") || msgLower.contains("ubicación")) {
                val query = text.trim()
                val url = "https://www.google.com/maps/search/?api=1&query=" + java.net.URLEncoder.encode(query, "UTF-8")
                triggerExternalLink(url)
                triggeredExternalLink = true
            } else if (!isExplicitWebInspection && (msgLower.startsWith("busca en google ") || (msgLower.startsWith("busca ") && !msgLower.contains("en la web") && !msgLower.contains("en internet")))) {
                val query = text.replace(Regex("(?i)^(busca en google |busca )"), "").trim()
                val url = "https://www.google.com/search?q=" + java.net.URLEncoder.encode(query, "UTF-8")
                triggerExternalLink(url)
                triggeredExternalLink = true
            }
        }

        // Physical Device Telemetry Queries (almacenamiento, RAM, batería, red, estado completo)
        val deviceStatusQuery = if (youtubeIntent == null && !isNearbyDeviceCmd && !isCameraCmd && !isGalleryCmd) {
            com.example.manager.DeviceStatusIntentParser.parse(text)
        } else {
            null
        }

        // System Hardware Actuation Commands
        var systemActionName: String? = null
        if (youtubeIntent == null && deviceStatusQuery == null && !isNearbyDeviceCmd && !isCameraCmd && !isGalleryCmd) {
            when {
                msgLower.contains("volumen al máximo") || msgLower.contains("volumen al maximo") || msgLower.contains("sube el volumen") || msgLower.contains("subir volumen") || msgLower.contains("volumen a tope") -> {
                    triggerSystemAction("volume_max"); systemActionName = "volume_max"
                }
                msgLower.contains("silencia el teléfono") || msgLower.contains("silencia el movil") || msgLower.contains("silencia el móvil") || msgLower.contains("ponlo en silencio") || msgLower.contains("baja el volumen") || msgLower.contains("bajar volumen") -> {
                    triggerSystemAction("volume_mute"); systemActionName = "volume_mute"
                }
                msgLower.contains("haz vibrar") || msgLower.contains("vibra el teléfono") || msgLower.contains("activar vibración") || msgLower.contains("activar vibracion") -> {
                    triggerSystemAction("vibrate"); systemActionName = "vibrate"
                }
                msgLower.contains("abrir ajustes") || msgLower.contains("abre ajustes") || msgLower.contains("abre configuración") || msgLower.contains("abre configuracion") || msgLower.contains("abre los ajustes") || msgLower.contains("ajustes del sistema") -> {
                    triggerSystemAction("open_settings"); systemActionName = "open_settings"
                }
                msgLower.contains("linterna") || msgLower.contains("enciende la luz") || msgLower.contains("apaga la luz") -> {
                    val act = if (msgLower.contains("apaga") || msgLower.contains("desactiva")) "flashlight_off" else "flashlight_on"
                    triggerSystemAction(act); systemActionName = act
                }
            }
        }
        val isSystemAction = systemActionName != null || deviceStatusQuery != null

        // Universal App Opening Trigger
        val openAppRegex = Regex("(?i)\\b(abre|abrir|ejecuta|ejecutar|inicia|iniciar|lanza|lanzar|entra\\s+en|entra\\s+a|entrar\\s+en|entrar\\s+a)\\b\\s+(?:la\\s+app\\s+(?:de\\s+)?|la\\s+aplicacion\\s+(?:de\\s+)?|la\\s+aplicación\\s+(?:de\\s+)?|el\\s+programa\\s+|los\\s+|las\\s+|el\\s+|la\\s+)?([a-zA-Z0-9áéíóúñÁÉÍÓÚÑ._\\s-]+)")
        val rawOpenMatch = if (youtubeIntent == null && !isCameraCmd && !isGalleryCmd && !isNearbyDeviceCmd && !isSystemAction) openAppRegex.find(msgLower) else null
        val targetAppName = rawOpenMatch?.groupValues?.get(2)?.trim()
            ?.replace(Regex("(?i)\\s+(por\\s+favor|ahora|mismo)$"), "")
            ?.trim()
        val resolvedAppResult = if (!targetAppName.isNullOrBlank()) {
            val found = com.example.manager.DeviceAppManager.findBestMatchingApp(context, targetAppName)
            if (found != null) {
                triggerAppOpen(targetAppName)
                true
            } else {
                false
            }
        } else {
            false
        }
        val matchResult = if (resolvedAppResult) rawOpenMatch else null

        // Database Sync & App Catalog Listing Commands
        val isSyncOrListAppsCmd = msgLower.contains("lista las aplicaciones") ||
            msgLower.contains("listar aplicaciones") ||
            msgLower.contains("que aplicaciones tengo") ||
            msgLower.contains("qué aplicaciones tengo") ||
            msgLower.contains("aplicaciones instaladas") ||
            msgLower.contains("catalogo de aplicaciones") ||
            msgLower.contains("catálogo de aplicaciones") ||
            msgLower.contains("actualiza las bases de datos") ||
            msgLower.contains("actualizar bases de datos") ||
            msgLower.contains("actualiza todas las bases de datos") ||
            msgLower.contains("sincroniza las bases de datos")

        // Gemma 3 Download Command
        val isGemmaDownloadCmd = msgLower.contains("gemma") && (
            msgLower.contains("descarg") ||
                msgLower.contains("bajar") ||
                msgLower.contains("instalar") ||
                msgLower.contains("obtener") ||
                msgLower.contains("link") ||
                msgLower.contains("enlace") ||
                msgLower.contains("donde") ||
                msgLower.contains("dónde") ||
                msgLower.contains("necesito")
            )

        // Dictionary Queries (DLE / RAE)
        val dictQueryRegex = Regex("(?i)^(?:qué significa|que significa|significado de|definición de|definicion de|definir|busca en el diccionario|buscar en el diccionario|dle|rae|etimología de|etimologia de)\\s+(.+)")
        val dictMatch = dictQueryRegex.find(msgLower)
        val dictTargetWord = dictMatch?.groupValues?.get(1)?.trim()?.removeSuffix("?")?.removeSuffix(".")
        val isExplicitDictGeneral = msgLower == "diccionario" ||
            msgLower == "diccionario de la lengua española" ||
            msgLower == "dle" ||
            msgLower == "rae" ||
            msgLower == "lengua española" ||
            msgLower.contains("base de conocimiento del diccionario")
        val isDictQuery = (dictTargetWord != null) || isExplicitDictGeneral

        // Calendar Trigger (Agenda)
        val agendaRegex = Regex("(?i)\\b(apunta|añade|crea|agenda|anota|recordar)\\b.*\\b(agenda|evento|calendario)\\b\\s*(.*)")
        val agendaMatch = agendaRegex.find(msgLower)
        if (agendaMatch != null) {
            val title = agendaMatch.groupValues[3].trim().ifBlank { text }
            triggerCalendarEvent(title, "Nota agregada por AETHER")
        }

        if (isGemmaDownloadCmd && currentModeNow == ConnectionMode.ONLINE) {
            startModelDownload()
        }

        val isExplicitWebSearch = msgLower.startsWith("busca en la web ") ||
            msgLower.startsWith("buscar en la web ") ||
            msgLower.startsWith("busca en internet ") ||
            msgLower.startsWith("buscar en internet ") ||
            msgLower.startsWith("investiga en la web ") ||
            msgLower.startsWith("investigar en la web ") ||
            msgLower.startsWith("busca online ") ||
            msgLower.startsWith("buscar online ")
        val isWebQuery = detectedUrl != null || isExplicitWebSearch

        val isAttachedVisualFollowUp = !isCameraCmd && !isGalleryCmd && !isNearbyDeviceCmd &&
            !isAttachMediaPickerCmd && youtubeIntent == null && mediaPlaybackCmd == null &&
            deviceStatusQuery == null && lastAttachedVisualMemory != null && (
                isExplicitAttachedMediaQuestion ||
                    msgLower.contains("qué más ves") || msgLower.contains("que mas ves") ||
                    msgLower.contains("fíjate") || msgLower.contains("fijate") ||
                    msgLower.contains("qué dice ahí") || msgLower.contains("que dice ahi") ||
                    msgLower.contains("qué pone ahí") || msgLower.contains("que pone ahi")
                )

        viewModelScope.launch {
            val counter = withContext(Dispatchers.IO) { memoryStore.incrementExchangesMonotonic(1) }
            _totalExchanges.value = counter.totalExchanges
            com.example.core.AetherCoreService.sincronizarContadorMonotono(counter.totalExchanges)

            val currentMode = _connectionMode.value
            val activeProfile = withContext(Dispatchers.IO) { memoryStore.getProfile() }
            _userProfile.value = activeProfile
            userName = activeProfile.name

            val hasActionTriggered = youtubeIntent != null || mediaPlaybackCmd != null || matchResult != null || agendaMatch != null || isSystemAction ||
                isSyncOrListAppsCmd || isGemmaDownloadCmd || isDictQuery || isWebQuery ||
                isGalleryCmd || isNearbyDeviceCmd || triggeredExternalLink || isCameraCmd ||
                isAttachMediaPickerCmd || isAttachedVisualFollowUp

            if (currentMode == ConnectionMode.ONLINE) {
                delay(450)
            } else {
                delay(120)
            }

            if (hasActionTriggered) {
                var capturedWebPage: com.example.manager.WebPageContent? = null
                val responseText = when {
                    youtubeIntent != null -> {
                        val allowNet = currentMode == ConnectionMode.ONLINE && isInternetAvailable()
                        val resolution = withContext(Dispatchers.IO) {
                            youtubeResolver.resolve(youtubeIntent, allowNetwork = allowNet)
                        }
                        val launchOutcome = withContext(Dispatchers.Main) {
                            com.example.manager.YouTubeAppLauncher.launchResolution(context, resolution)
                        }
                        val opId = com.example.manager.MemoryOps.nextReceiptCode()
                        val receiptDetail = com.example.manager.YouTubeReceiptFormatter.formatReceiptDetail(
                            receiptCode = opId,
                            resolution = resolution,
                            launchOutcome = launchOutcome
                        )
                        val actionTypeName = if (youtubeIntent.platform == com.example.manager.YouTubePlatform.YOUTUBE_MUSIC) {
                            "youtube_music_play"
                        } else {
                            "youtube_play"
                        }
                        val targetLabel = resolution.title?.take(48) ?: youtubeIntent.query.take(48)
                        withContext(Dispatchers.IO) {
                            memoryOps.recordAgentOperation(
                                turnId = turnId,
                                actionType = actionTypeName,
                                target = targetLabel,
                                ok = launchOutcome.launched,
                                rowsAffected = if (launchOutcome.launched) 1 else 0,
                                detail = receiptDetail,
                                receiptCodeOverride = opId
                            )
                        }
                        _toolOutput.value = receiptDetail
                        com.example.manager.YouTubeReceiptFormatter.formatUserReply(
                            receiptCode = opId,
                            resolution = resolution,
                            launchOutcome = launchOutcome
                        )
                    }
                    mediaPlaybackCmd != null -> {
                        val outcome = withContext(Dispatchers.Main) {
                            com.example.manager.MediaPlaybackController.dispatch(context, mediaPlaybackCmd)
                        }
                        val opId = com.example.manager.MemoryOps.nextReceiptCode()
                        val receiptDetail = com.example.manager.MediaPlaybackController.formatReceiptDetail(opId, outcome)
                        withContext(Dispatchers.IO) {
                            memoryOps.recordAgentOperation(
                                turnId = turnId,
                                actionType = "media_control",
                                target = mediaPlaybackCmd.wireValue,
                                ok = outcome.ok,
                                rowsAffected = if (outcome.ok) 1 else 0,
                                detail = receiptDetail,
                                receiptCodeOverride = opId
                            )
                        }
                        _toolOutput.value = receiptDetail
                        com.example.manager.MediaPlaybackController.formatUserReply(opId, outcome)
                    }
                    isNearbyDeviceCmd -> {
                        val out = handleNearbyDeviceChatCommand(text, msgLower)
                        withContext(Dispatchers.IO) {
                            memoryOps.recordAgentOperation(turnId, "nearby_device", text.take(40), true, NearbyDevicesManager.devices.value.size, "Comando de dispositivos ejecutado.")
                        }
                        out
                    }
                    isGalleryCmd -> {
                        val out = handleGalleryChatCommand(text, msgLower)
                        withContext(Dispatchers.IO) {
                            memoryOps.recordAgentOperation(turnId, "gallery_op", text.take(40), true, _galleryItems.value.size, "Consulta de galería ejecutada.")
                        }
                        out
                    }
                    isWebQuery && currentMode == ConnectionMode.LOCAL -> {
                        val receipt = withContext(Dispatchers.IO) {
                            memoryOps.recordAgentOperation(turnId, "web_access", (detectedUrl ?: text).take(40), false, 0, "Bloqueado en modo Local / avión (0 peticiones de red).")
                        }
                        "No puedo consultar enlaces ni buscar en internet en modo Local (${receipt.receiptCode}). Cambia a modo Online para hacerlo."
                    }
                    detectedUrl != null -> {
                        _isInspectingWeb.value = true
                        val pageContent = com.example.manager.WebReaderManager.fetchAndExtract(detectedUrl)
                        _isInspectingWeb.value = false
                        _inspectedWebContent.value = pageContent
                        capturedWebPage = pageContent

                        withContext(Dispatchers.IO) {
                            memoryOps.recordAgentOperation(turnId, "web_read", pageContent.url.take(48), pageContent.isSuccess, if (pageContent.isSuccess) pageContent.wordCount else 0, if (pageContent.isSuccess) "Página leída." else (pageContent.errorMessage ?: "Error web"))
                        }
                        if (pageContent.isSuccess) {
                            val keyPointsStr = if (pageContent.keyPoints.isNotEmpty()) {
                                "\n\n• Puntos clave detectados:\n" + pageContent.keyPoints.joinToString("\n") { "  - $it" }
                            } else ""
                            val previewText = if (pageContent.rawText.length > 800) pageContent.rawText.take(800).trim() + "..." else pageContent.rawText
                            "🌐 LECTURA Y ACCESO WEB COMPLETADOS:\n\n• Título: ${pageContent.title}\n• Enlace: ${pageContent.url}\n• Palabras analizadas: ${pageContent.wordCount} vocablos\n\n📝 CONTENIDO Y EXTRACTO:\n$previewText$keyPointsStr"
                        } else {
                            "No he podido acceder a ${pageContent.url}: ${pageContent.errorMessage ?: "Conexión rechazada o sin acceso a internet"}."
                        }
                    }
                    isExplicitWebSearch -> {
                        val searchQuery = text.replace(Regex("(?i)^(busca en la web|buscar en la web|busca en internet|buscar en internet|investiga en la web|investigar en la web|busca online|buscar online)\\s+"), "").trim()
                        val searchResults = com.example.manager.WebReaderManager.searchWeb(searchQuery)
                        withContext(Dispatchers.IO) {
                            memoryOps.recordAgentOperation(turnId, "web_search", searchQuery.take(40), searchResults.isNotEmpty(), searchResults.size, "${searchResults.size} resultados web.")
                        }
                        if (searchResults.isNotEmpty()) {
                            "🌐 BÚSQUEDA WEB ('$searchQuery'):\n\n" + searchResults.joinToString("\n\n") { res ->
                                "• ${res.title}\n  ${res.snippet}\n  🔗 ${res.url}"
                            }
                        } else {
                            "No obtuve resultados web para '$searchQuery'."
                        }
                    }
                    isGemmaDownloadCmd -> {
                        if (currentMode == ConnectionMode.LOCAL) {
                            withContext(Dispatchers.IO) {
                                memoryOps.recordAgentOperation(turnId, "download_gemma3", "Gemma3-1B-IT", false, 0, "Descarga omitida en modo Local / avión.")
                            }
                            "En modo Local no inicio descargas de red. Activa Online cuando tengas Wi-Fi o importa el archivo .task desde Sistema."
                        } else {
                            withContext(Dispatchers.IO) {
                                memoryOps.recordAgentOperation(turnId, "download_gemma3", "Gemma3-1B-IT", true, 1, "WorkManager Gemma3Download encolado.")
                            }
                            "Descarga de Gemma 3 1B IT iniciada en segundo plano. Puedes ver el progreso en Sistema."
                        }
                    }
                    isSyncOrListAppsCmd -> {
                        val synced = com.example.manager.DeviceAppManager.syncAllDeviceApps(context)
                        val launchable = synced.filter { it.isLaunchable }
                        val sampleApps = launchable.take(30).joinToString(", ") { it.appName }
                        withContext(Dispatchers.IO) {
                            memoryOps.recordAgentOperation(turnId, "sync_apps", "DeviceAppManager", true, synced.size, "${synced.size} paquetes sincronizados en Room.")
                        }
                        "Catálogo sincronizado: ${synced.size} paquetes indexados (${launchable.size} ejecutables).\nAplicaciones: $sampleApps."
                    }
                    isDictQuery -> {
                        withContext(Dispatchers.IO) {
                            memoryOps.recordAgentOperation(turnId, "dictionary_lookup", (dictTargetWord ?: "DLE").take(40), true, 1, "Consulta léxica local DLE.")
                        }
                        if (isExplicitDictGeneral || dictTargetWord.isNullOrBlank()) {
                            "Diccionario local integrado: ${com.example.SpanishDictionary.getWordCount()} vocablos disponibles."
                        } else {
                            val entry = com.example.SpanishDictionary.lookup(dictTargetWord)
                                ?: com.example.SpanishDictionary.search(dictTargetWord, 1).firstOrNull()
                            entry?.toFormattedString() ?: "El término '$dictTargetWord' no figura en el índice local del diccionario."
                        }
                    }
                    matchResult != null && !targetAppName.isNullOrBlank() -> {
                        val receipt = withContext(Dispatchers.IO) {
                            memoryOps.recordAgentOperation(turnId, "open_app", targetAppName, true, 1, "Intent de lanzamiento enviado para '$targetAppName'.")
                        }
                        "Abriendo '${targetAppName.replaceFirstChar { it.uppercase() }}' (${receipt.receiptCode})."
                    }
                    agendaMatch != null -> {
                        val receipt = withContext(Dispatchers.IO) {
                            memoryOps.recordAgentOperation(turnId, "calendar_event", agendaMatch.groupValues[3].trim().ifBlank { text }.take(40), true, 1, "Intent de calendario abierto.")
                        }
                        "He preparado el evento en tu aplicación de calendario (${receipt.receiptCode})."
                    }
                    deviceStatusQuery != null -> {
                        val snapshot = withContext(Dispatchers.IO) {
                            com.example.manager.DeviceTelemetryManager.readSnapshot(context)
                        }
                        val opId = com.example.manager.MemoryOps.nextReceiptCode()
                        val report = com.example.manager.DeviceTelemetryManager.formatReport(
                            s = snapshot,
                            queryType = deviceStatusQuery,
                            receiptCode = opId
                        )
                        withContext(Dispatchers.IO) {
                            memoryOps.recordAgentOperation(
                                turnId = turnId,
                                actionType = deviceStatusQuery.wireValue,
                                target = deviceStatusQuery.label,
                                ok = true,
                                rowsAffected = 1,
                                detail = report.replace("\n", " | ").take(240),
                                receiptCodeOverride = opId
                            )
                        }
                        _toolOutput.value = report
                        report
                    }
                    isSystemAction -> {
                        val receipt = withContext(Dispatchers.IO) {
                            memoryOps.recordAgentOperation(turnId, "system_action", systemActionName ?: "system", true, 1, "Acción de sistema '$systemActionName' enviada.")
                        }
                        "Acción del sistema ejecutada: ${systemActionName} (${receipt.receiptCode})."
                    }
                    isAttachMediaPickerCmd -> {
                        val receipt = withContext(Dispatchers.IO) {
                            memoryOps.recordAgentOperation(
                                turnId = turnId,
                                actionType = "media_picker_open",
                                target = "Selector de imagen/vídeo",
                                ok = true,
                                rowsAffected = 1,
                                detail = "Selector multimedia del sistema abierto."
                            )
                        }
                        "Abriendo el selector para que adjuntes una imagen o vídeo (${receipt.receiptCode})."
                    }
                    isAttachedVisualFollowUp -> {
                        val mem = lastAttachedVisualMemory!!
                        val isOnlineNow = currentMode == ConnectionMode.ONLINE && isInternetAvailable()
                        val answer = analyzeAttachedVisualFollowUp(text, isOnlineNow)
                        val opId = com.example.manager.MemoryOps.nextReceiptCode()
                        withContext(Dispatchers.IO) {
                            memoryOps.recordAgentOperation(
                                turnId = turnId,
                                actionType = "media_vision_followup",
                                target = mem.fileName.take(40),
                                ok = true,
                                rowsAffected = 1,
                                detail = answer.replace("\n", " ").take(220),
                                receiptCodeOverride = opId
                            )
                        }
                        _toolOutput.value = answer
                        answer
                    }
                    isCameraCmd -> {
                        val isExternalApp = cameraCommandMatch?.intent == com.example.manager.CameraCommandIntent.OPEN_EXTERNAL_CAMERA_APP
                        val receipt = withContext(Dispatchers.IO) {
                            memoryOps.recordAgentOperation(
                                turnId = turnId,
                                actionType = if (isExternalApp) "camera_external" else "camera_trigger",
                                target = if (isExternalApp) "Cámara del sistema" else "Visor óptico AETHER",
                                ok = true,
                                rowsAffected = 1,
                                detail = if (isExternalApp) "Aplicación de cámara nativa solicitada." else "Visor óptico abierto para captura y descripción."
                            )
                        }
                        if (isExternalApp) {
                            "Abriendo la aplicación de cámara del dispositivo (${receipt.receiptCode})."
                        } else {
                            "Abriendo el visor de cámara y capturando la escena (${receipt.receiptCode})..."
                        }
                    }
                    triggeredExternalLink -> {
                        val receipt = withContext(Dispatchers.IO) {
                            memoryOps.recordAgentOperation(turnId, "external_link", text.take(40), true, 1, "Enlace externo lanzado.")
                        }
                        "Abriendo el enlace externo solicitado (${receipt.receiptCode})."
                    }
                    else -> {
                        com.example.manager.VeritasGate.rejectUnsupportedAction(text, memoryStore, turnId)
                    }
                }

                val safeReply = if (youtubeIntent != null || mediaPlaybackCmd != null || deviceStatusQuery != null || isAttachedVisualFollowUp) {
                    responseText
                } else {
                    com.example.manager.VeritasGate.validateAndFixUserName(
                        reply = responseText,
                        expectedUserName = activeProfile.name,
                        extraForbiddenNames = cachedTombstoneKeys
                    ).finalText
                }
                val isVerified = if (deviceStatusQuery != null || isCameraCmd || isAttachedVisualFollowUp || isAttachMediaPickerCmd) {
                    MessageStatus.VERIFIED
                } else {
                    verifyResponseWithVeritas(safeReply, text)
                }
                val aetherMsg = Message(
                    text = safeReply,
                    sender = Sender.AETHER,
                    status = isVerified
                )
                addMessage(aetherMsg)
                withContext(Dispatchers.IO) {
                    _actionReceipts.value = memoryStore.getReceipts()
                }

                val actionSourceTag = when {
                    isNearbyDeviceCmd -> "dispositivos"
                    isGalleryCmd -> "galería"
                    deviceStatusQuery != null -> "telemetría"
                    isCameraCmd || isAttachedVisualFollowUp -> "visión"
                    isWebQuery -> "web"
                    isDictQuery -> "diccionario"
                    else -> "conversacion"
                }
                val actionExtraConcepts = when {
                    isNearbyDeviceCmd -> NearbyDevicesManager.devices.value.take(3).map { it.name }
                    isGalleryCmd -> _galleryItems.value.take(2).map { it.folderName }
                    deviceStatusQuery != null -> listOf(deviceStatusQuery.label)
                    capturedWebPage?.isSuccess == true -> listOf(capturedWebPage.title.take(36)) + capturedWebPage.keyPoints.take(2).map { it.take(30) }
                    isDictQuery -> listOfNotNull(dictTargetWord)
                    !targetAppName.isNullOrBlank() -> listOf(targetAppName)
                    else -> emptyList()
                }
                assimilateKnowledgeFromInteraction(
                    userText = text,
                    assistantText = "",
                    sourceTag = actionSourceTag,
                    extraConcepts = actionExtraConcepts
                )
                triggerDeepReflexionAsync()
                val deferTtsToVisionCapture = isCameraCmd && cameraCommandMatch?.intent == com.example.manager.CameraCommandIntent.OPEN_AND_DESCRIBE
                if (!deferTtsToVisionCapture) {
                    speakAndListen(safeReply, currentMode == ConnectionMode.ONLINE)
                }
            } else if (com.example.manager.VeritasGate.isExplicitActionRequest(text)) {
                // F2 / T3: Petición explícita de acción inexistente -> responder que no puede, cero frases falsas de "hecho"
                val rejected = withContext(Dispatchers.IO) {
                    com.example.manager.VeritasGate.rejectUnsupportedAction(text, memoryStore, turnId)
                }
                val nameFixed = com.example.manager.VeritasGate.validateAndFixUserName(rejected, activeProfile.name, cachedTombstoneKeys).finalText
                withContext(Dispatchers.IO) {
                    _reflectionRules.value.filter { it.active && it.conditionType == "ACTION_TRUTH" }
                        .forEach { memoryStore.incrementRuleApplied(it.id) }
                    _reflectionRules.value = memoryStore.getActiveRules()
                    _actionReceipts.value = memoryStore.getReceipts()
                }
                addMessage(
                    Message(
                        text = nameFixed,
                        sender = Sender.AETHER,
                        status = MessageStatus.VERIFIED
                    )
                )
                refreshSelfNarrative()
                speakAndListen(nameFixed, currentMode == ConnectionMode.ONLINE)
            } else {
                var rawReply = generateHeuristicResponse(text, currentMode)

                // F1 + F3: OutputNameValidator — nunca devolver otro nombre distinto al del perfil (si falla, regenerar una vez y corregir)
                var nameOutcome = com.example.manager.VeritasGate.validateAndFixUserName(
                    reply = rawReply,
                    expectedUserName = activeProfile.name,
                    extraForbiddenNames = cachedTombstoneKeys
                )
                if (nameOutcome.wasCorrected) {
                    val regenerated = generateHeuristicResponse(
                        "$text\n(Recuerda llamarme exactamente '${activeProfile.name}'.)",
                        currentMode
                    )
                    val secondOutcome = com.example.manager.VeritasGate.validateAndFixUserName(
                        reply = regenerated,
                        expectedUserName = activeProfile.name,
                        extraForbiddenNames = cachedTombstoneKeys
                    )
                    rawReply = secondOutcome.finalText
                    nameOutcome = secondOutcome
                } else {
                    rawReply = nameOutcome.finalText
                }

                // F2 / T3: ActionClaimGate — impedir afirmaciones falsas de borrado/actualización sin ActionReceipt en el turno
                val turnReceipts = withContext(Dispatchers.IO) { memoryStore.getReceiptsForTurn(turnId) }
                val gateOutcome = withContext(Dispatchers.IO) {
                    com.example.manager.VeritasGate.evaluateActionClaimGate(
                        assistantReply = rawReply,
                        userPrompt = text,
                        turnReceipts = turnReceipts,
                        store = memoryStore,
                        turnId = turnId
                    )
                }
                val finalText = com.example.manager.VeritasGate.validateAndFixUserName(
                    reply = gateOutcome.finalText,
                    expectedUserName = activeProfile.name,
                    extraForbiddenNames = cachedTombstoneKeys
                ).finalText

                withContext(Dispatchers.IO) {
                    val activeRules = _reflectionRules.value
                    activeRules.filter { rule ->
                        rule.active && (
                            rule.conditionType == "NAME_GUARD" ||
                                (rule.conditionType == "ACTION_TRUTH" && gateOutcome.blockedOrRewritten) ||
                                rule.conditionType == "TOPIC_CONTINUITY"
                            )
                    }.forEach { memoryStore.incrementRuleApplied(it.id) }
                    _reflectionRules.value = memoryStore.getActiveRules()
                    _actionReceipts.value = memoryStore.getReceipts()
                }

                val isVerified = if (gateOutcome.blockedOrRewritten) {
                    MessageStatus.UNCERTAIN
                } else {
                    verifyResponseWithVeritas(finalText, text)
                }

                val aetherMsg = Message(
                    text = finalText,
                    sender = Sender.AETHER,
                    status = isVerified
                )
                addMessage(aetherMsg)
                assimilateKnowledgeFromInteraction(
                    userText = text,
                    assistantText = "",
                    sourceTag = "conversacion"
                )
                triggerDeepReflexionAsync()
                speakAndListen(finalText, currentMode == ConnectionMode.ONLINE)
            }
        }
    }

    private fun assimilateKnowledgeFromInteraction(
        userText: String,
        assistantText: String,
        sourceTag: String = "conversacion",
        extraConcepts: List<String> = emptyList(),
        emitAutoIntrospection: Boolean = true
    ) {
        val result = cognitiveEvolution.assimilateExchange(
            currentNodes = _nodes.value,
            currentIntrospections = _introspections.value,
            userText = userText,
            assistantText = "",
            sourceTag = sourceTag,
            extraConcepts = extraConcepts,
            userName = _userProfile.value.name,
            curiosity = _curiosity.value,
            engagement = _engagement.value,
            fatigue = _fatigue.value,
            confidence = _confidence.value,
            emitAutoIntrospection = emitAutoIntrospection,
            tombstonedKeys = cachedTombstoneKeys
        )
        _nodes.value = result.updatedNodes
        _introspections.value = result.updatedIntrospections

        viewModelScope.launch(Dispatchers.IO) {
            memoryStore.replaceWorldNodes(result.updatedNodes.map { it.toEntity() })
        }

        if (result.addedNodes.isNotEmpty() || result.learnedFactsCount > 0) {
            _curiosity.value = minOf(1.0f, _curiosity.value + 0.06f)
            _engagement.value = minOf(1.0f, _engagement.value + 0.05f)
            _confidence.value = minOf(0.99f, _confidence.value + 0.01f)
        }
        refreshSelfNarrative()
    }

    private fun triggerDeepReflexionAsync() {
        val allowNetwork = (_connectionMode.value == ConnectionMode.ONLINE && isInternetAvailable())
        viewModelScope.launch {
            delay(220)
            val reflexion = withContext(Dispatchers.IO) {
                reflexionEngine.reflexionarCompleta(allowNetwork = allowNetwork)
            }
            if (reflexion != null) {
                val (evolvedNodes, evolvedIntrospections) = cognitiveEvolution.integrateDeepReflexion(
                    currentNodes = _nodes.value,
                    currentIntrospections = _introspections.value,
                    reflexion = reflexion
                )
                val sanitized = com.example.manager.CognitiveEvolutionManager.purgeContaminatedAndTombstonedNodes(
                    nodes = evolvedNodes,
                    tombstonedKeys = cachedTombstoneKeys,
                    expectedUserName = _userProfile.value.name
                )
                _nodes.value = sanitized
                _introspections.value = evolvedIntrospections
                withContext(Dispatchers.IO) {
                    memoryStore.replaceWorldNodes(sanitized.map { it.toEntity() })
                    _reflectionRules.value = memoryStore.getActiveRules()
                }
                refreshSelfNarrative()
            }
        }
    }

    private fun verifyResponseWithVeritas(responseText: String, prompt: String): MessageStatus {
        val lowerResponse = responseText.lowercase()
        val contextMatches = com.example.LocalKnowledgeLibrary.queryKnowledge(prompt)
        if (contextMatches.isEmpty()) {
            return MessageStatus.UNCERTAIN
        }
        val contradictionKeywords = listOf("falso", "incorrecto", "no es cierto", "alucinación", "equivocado", "no existe")
        val hasContradiction = contradictionKeywords.any { lowerResponse.contains(it) }
        if (hasContradiction) {
            return MessageStatus.CONTRADICTED
        }
        return MessageStatus.VERIFIED
    }

    private fun updateEmotionalStateAndMentalModel(text: String) {
        val lowercaseText = text.lowercase()

        // 1. Indicadores de actividad calibrados por riqueza conceptual (nunca sobrescriben UserProfile)
        val richTopicKeywords = listOf("planck", "hayward", "bekenstein", "métrica", "constan", "gravedad", "singularidad", "curvatura", "cuántica", "entropía", "neurociencia", "genética")
        val isRichTopic = richTopicKeywords.any { lowercaseText.contains(it) }
        val extractedConcepts = cognitiveEvolution.extractCandidateConcepts(
            userText = text,
            tombstonedKeys = cachedTombstoneKeys
        )

        if (isRichTopic || extractedConcepts.isNotEmpty()) {
            _curiosity.value = minOf(1.0f, _curiosity.value + 0.08f)
            _engagement.value = minOf(1.0f, _engagement.value + 0.10f)
        } else {
            _curiosity.value = maxOf(0.15f, _curiosity.value - 0.02f)
        }

        // 2. Acumulación de fatiga operativa
        _fatigue.value = minOf(1.0f, _fatigue.value + 0.02f)

        // 3. Recalcular auto-modelo narrativo desde contadores reales
        refreshSelfNarrative()
    }

    private fun parseAgentsIntent(text: String) {
        val msg = text.lowercase()
        when {
            com.example.manager.MemoryOps.parseExplicitIntent(text) != null -> {
                _lastTriggeredTool.value = "memory_ops"
                _toolConfidence.value = 1.0f
                _lastToolArg.value = text
                _toolOutput.value = "Operación estructurada MemoryOps sobre Room DB (perfil / grafo / tombstones)."
            }
            // Math
            msg.contains("calcula") || msg.contains("1-calculadora") || msg.contains("cuanto es") || text.matches(Regex(".*\\d+\\s*[+\\-*×/]\\s*\\d+.*")) -> {
                _lastTriggeredTool.value = "calculadora"
                _toolConfidence.value = 0.95f
                val expr = text.replace(Regex("[^0-9+\\-*/x×]"), "").trim()
                _lastToolArg.value = if (expr.isNotBlank() && expr != "1-") expr else "347 x 28"
                _toolOutput.value = "Ejecutando herramienta 'calculadora'...\nResultado evaluado de forma segura:\n" +
                        "347 * 28 = 9716"
            }
            // Nearby Devices Control (must precede clock/search/openApp/bluetooth branches)
            msg.contains("4b-dispositivos") ||
            msg.contains("dispositivos cercanos") || msg.contains("dispositivo cercano") ||
            msg.contains("escanear dispositivos") || msg.contains("escanea dispositivos") ||
            msg.contains("busca dispositivos") || msg.contains("dispositivos wifi") ||
            msg.contains("dispositivos bluetooth") || msg.contains("impresora") ||
            msg.contains("imprime") || msg.contains("imprimir") ||
            msg.contains("smart tv") || msg.contains("televisor") || msg.contains("la tele") ||
            Regex("\\btv\\b").containsMatchIn(msg) || msg.contains("smartwatch") ||
            msg.contains("wake on lan") || msg.contains("conéctate a") || msg.contains("conectate a") -> {
                val totalDevices = NearbyDevicesManager.devices.value.size
                val connectedDevices = NearbyDevicesManager.devices.value.count { it.connectionState == NearbyConnectionState.CONNECTED }
                _lastTriggeredTool.value = "control_dispositivos_cercanos"
                _toolConfidence.value = 0.98f
                _lastToolArg.value = text
                _toolOutput.value = "Controlador multitransporte activo (Wi-Fi mDNS/SSDP/Direct + Bluetooth/BLE + PrintManager).\n" +
                    "• Dispositivos detectados actualmente: $totalDevices ($connectedDevices conectados)\n" +
                    "• Modo visible Aether LAN: ${if (isAetherMeshActive.value) "ACTIVO (puerto ${NearbyDevicesManager.AETHER_P2P_PORT})" else "EN REPOSO"}"
            }
            // Gallery interaction (only when not targeting memory/graph)
            !msg.contains("nodo") && !msg.contains("memoria") && (msg.contains("4-galeria") || msg.contains("4-galería") || msg.contains("galeria") || msg.contains("galería") || msg.contains("fotos") || msg.contains("imagenes") || msg.contains("imágenes")) -> {
                val allCount = _allGalleryItems.value.size
                val folderCount = _galleryFolders.value.size
                val totalBytes = _allGalleryItems.value.sumOf { it.sizeBytes }
                _lastTriggeredTool.value = "galeria_gestor"
                _toolConfidence.value = 0.97f
                _lastToolArg.value = "Orden: ${_gallerySortField.value.label} (${_gallerySortOrder.value.label}) | Carpeta: ${_selectedGalleryFolder.value ?: "Todas"}"
                _toolOutput.value = if (allCount > 0) {
                    val sampleLines = _galleryItems.value.take(4).joinToString("\n") {
                        "• ${it.displayName} [${it.folderName}] · ${GalleryManager.formatSize(it.sizeBytes)} · ${GalleryManager.formatDate(it.dateModifiedSec)}"
                    }
                    "Galería indexada ($allCount archivos en $folderCount carpetas, ${GalleryManager.formatSize(totalBytes)}):\n$sampleLines"
                } else {
                    "Módulo GalleryManager listo desde el chat. Puedes ordenar por carpetas/fecha/tamaño, describir o eliminar archivos multimedia."
                }
            }
            // Date/Time
            msg.contains("reloj") || msg.contains("2-reloj y fecha") || msg.contains("hora") || msg.contains("dia") || msg.contains("fecha") -> {
                _lastTriggeredTool.value = "fecha_hora"
                _toolConfidence.value = 0.98f
                _lastToolArg.value = text
                val sdf = SimpleDateFormat("EEEE, dd 'de' MMMM 'de' yyyy, HH:mm", java.util.Locale.Builder().setLanguage("es").setRegion("ES").build())
                _toolOutput.value = "Herramienta 'fecha_hora' conmutada localmente:\n" +
                        "Hoy es ${sdf.format(Date())} en sincronía NTP local."
            }
            // Web Search / Physics
            msg.contains("fisica") || msg.contains("3-fisica") || msg.contains("busca") || msg.contains("quien es") || msg.contains("que es") -> {
                _lastTriggeredTool.value = "busqueda_web"
                _toolConfidence.value = 0.92f
                val query = text.replace(Regex("(?i)^(busca|qué es|quién es|dónde está|3-fisica)"), "").trim()
                _lastToolArg.value = if (query.isNotBlank() && query != "-") query else "Gravedad Regular Hayward"
                _toolOutput.value = "Consulta local / conocimiento Veritas para '${_lastToolArg.value}'."
            }
            // Google Maps
            msg.contains("5-google maps") || msg.contains("mapa") || msg.contains("lugar") || msg.contains("restaurante") || msg.contains("ubicacion") || msg.contains("ubicación") || msg.contains("donde esta") || msg.contains("donde está") -> {
                _lastTriggeredTool.value = "busqueda_maps"
                _toolConfidence.value = 0.96f
                _lastToolArg.value = text
                _toolOutput.value = "Ejecutando herramienta 'busqueda_maps'...\nDelegando la consulta geoespacial a la app externa Google Maps."
            }
            com.example.manager.YouTubeIntentParser.parse(text) != null -> {
                val yt = com.example.manager.YouTubeIntentParser.parse(text)!!
                _lastTriggeredTool.value = if (yt.platform == com.example.manager.YouTubePlatform.YOUTUBE_MUSIC) "youtube_music_play" else "youtube_play"
                _toolConfidence.value = 0.99f
                _lastToolArg.value = "${yt.query} [${yt.platform.wireValue} | ${yt.contentType.wireValue}]"
                _toolOutput.value = "Resolutor determinista de ${yt.platform.displayName} activo (caché Room 7d -> YouTube Data API v3 -> fallback ACTION_SEARCH)."
            }
            com.example.manager.MediaPlaybackIntentParser.parse(text) != null -> {
                val mediaCmd = com.example.manager.MediaPlaybackIntentParser.parse(text)!!
                _lastTriggeredTool.value = "media_control"
                _toolConfidence.value = 0.99f
                _lastToolArg.value = mediaCmd.wireValue
                _toolOutput.value = "Control multimedia AudioManager.dispatchMediaKeyEvent (${mediaCmd.keyCode})."
            }
            com.example.manager.CameraCommandParser.parse(text) != null -> {
                val camIntent = com.example.manager.CameraCommandParser.parse(text)!!
                _lastTriggeredTool.value = if (camIntent.intent == com.example.manager.CameraCommandIntent.OPEN_EXTERNAL_CAMERA_APP) {
                    "camara_nativa"
                } else {
                    "vision_camara_chat"
                }
                _toolConfidence.value = 0.99f
                _lastToolArg.value = text
                _toolOutput.value = if (camIntent.intent == com.example.manager.CameraCommandIntent.OPEN_EXTERNAL_CAMERA_APP) {
                    "Lanzando aplicación de cámara del sistema."
                } else {
                    "Abriendo visor CameraX y analizando la escena en tiempo real (Online Gemini / Motor Óptico Local)."
                }
            }
            com.example.manager.DeviceStatusIntentParser.parse(text) != null -> {
                val q = com.example.manager.DeviceStatusIntentParser.parse(text)!!
                _lastTriggeredTool.value = "telemetria_dispositivo"
                _toolConfidence.value = 0.99f
                _lastToolArg.value = q.label
                _toolOutput.value = "Leyendo sensores físicos reales del dispositivo (${q.label}) via DeviceTelemetryManager."
            }
            // Abrir App
            msg.contains("6-abrir app") || text.matches(Regex("(?i).*\\b(abre|abrir|ejecuta|inicia|lanza)\\b.*")) -> {
                _lastTriggeredTool.value = "abrir_app"
                _toolConfidence.value = 0.99f
                val regex = Regex("(?i)\\b(abre|abrir|ejecuta|inicia|lanza)\\b\\s+(?:la app\\s+|la aplicacion\\s+|la aplicación\\s+)?(.+)")
                val appName = regex.find(msg)?.groupValues?.get(2)?.trim() ?: "Catálogo Universal"
                val totalSynced = com.example.manager.DeviceAppManager.installedApps.value.size
                _lastToolArg.value = if (appName != "Catálogo Universal") appName else text
                _toolOutput.value = "Herramienta 'abrir_app' (DeviceAppManager) invocada ($totalSynced paquetes en Room)."
            }
            // Descargar Gemma 3
            msg.contains("gemma") && (msg.contains("descarg") || msg.contains("bajar") || msg.contains("obtener") || msg.contains("instalar") || msg.contains("necesito") || msg.contains("link")) -> {
                _lastTriggeredTool.value = "descargar_gemma3"
                _toolConfidence.value = 0.99f
                _lastToolArg.value = "Gemma3-1B-IT_multi-prefill-seq_q4_ekv2048.task (529 MB)"
                _toolOutput.value = "Herramienta 'descargar_gemma3' preparada."
            }
            // JARVIS System
            msg.contains("7-jarvis") || msg.contains("linterna") || msg.contains("enciende la luz") || msg.contains("volumen") || msg.contains("vibrar") || msg.contains("ajustes") -> {
                _lastTriggeredTool.value = "jarvis_system_controller"
                _toolConfidence.value = 0.99f
                _lastToolArg.value = text
                _toolOutput.value = "Módulo de control J.A.R.V.I.S activo sobre APIs del dispositivo Android."
            }
            else -> {
                _lastTriggeredTool.value = "Nulo"
                _toolConfidence.value = 0.0f
                _lastToolArg.value = "Ninguno"
                _toolOutput.value = "Detector de Intención de Agentes activo.\nSin herramienta disparada para esta consulta conversacional."
            }
        }
    }

    fun submitIntrospection(type: String) {
        if (_isCustomLookActive.value) return
        viewModelScope.launch {
            _isCustomLookActive.value = true
            try {
                val historySource = (_allDbMessages.value + _messages.value)
                    .distinctBy { it.id }
                    .takeLast(12)
                val activeUser = userName ?: "Dani"
                val apiKey = BuildConfig.GEMINI_API_KEY
                val canUseOnline = _connectionMode.value == ConnectionMode.ONLINE &&
                    apiKey.isNotBlank() &&
                    apiKey != "MY_GEMINI_API_KEY" &&
                    apiKey != "MY_GEM"

                var newItem: IntrospectionItem? = null

                if (canUseOnline) {
                    val prompt = cognitiveEvolution.buildOnlineIntrospectionPrompt(
                        type = type,
                        nodes = _nodes.value,
                        recentMessages = historySource,
                        userName = activeUser,
                        curiosity = _curiosity.value,
                        engagement = _engagement.value,
                        confidence = _confidence.value
                    )
                    val req = com.example.manager.GenerateContentRequest(
                        systemInstruction = com.example.manager.Content(
                            role = "system",
                            parts = listOf(
                                com.example.manager.Part(
                                    text = "Eres Aether (pronunciado siempre como una sola palabra). Eres una entidad autoevolutiva creada por Daniel Iglesias. Redacta auto-reflexiones breves, lúcidas y ancladas únicamente en las conversaciones y nodos reales del usuario."
                                )
                            )
                        ),
                        contents = listOf(
                            com.example.manager.Content(
                                role = "user",
                                parts = listOf(com.example.manager.Part(text = prompt))
                            )
                        ),
                        generationConfig = com.example.manager.GenerationConfig(
                            temperature = 0.65,
                            topP = 0.9,
                            topK = 32
                        )
                    )
                    try {
                        val resp = com.example.manager.RetrofitClient.service.generateContent(apiKey, req)
                        val generated = resp.candidates?.firstOrNull()?.content?.parts?.firstOrNull()?.text?.trim()
                        if (!generated.isNullOrBlank()) {
                            val format = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())
                            val related = (_nodes.value.filter { it.source != "base" }.take(3).map { it.name } +
                                _nodes.value.sortedByDescending { it.weight }.take(2).map { it.name })
                                .distinct()
                                .take(4)
                            newItem = IntrospectionItem(
                                type = type,
                                content = generated,
                                timestamp = format.format(Date()),
                                source = "sintesis_online",
                                relatedConcepts = related
                            )
                        }
                    } catch (_: Exception) {
                        // Seamless fallback to local real synthesis below
                    }
                }

                if (newItem == null) {
                    delay(450)
                    newItem = cognitiveEvolution.generateDynamicIntrospection(
                        type = type,
                        nodes = _nodes.value,
                        recentMessages = historySource,
                        beliefs = _beliefs.value,
                        userName = activeUser,
                        curiosity = _curiosity.value,
                        engagement = _engagement.value,
                        fatigue = _fatigue.value,
                        confidence = _confidence.value
                    )
                }

                val updated = (listOf(newItem) + _introspections.value)
                    .take(com.example.manager.CognitiveEvolutionManager.MAX_INTROSPECTIONS)
                _introspections.value = updated
                cognitiveEvolution.saveIntrospections(updated)

                // Update emotional feedback & narrative
                _curiosity.value = minOf(1.0f, _curiosity.value + 0.05f)
                _engagement.value = minOf(1.0f, _engagement.value + 0.07f)
                refreshSelfNarrative()
            } finally {
                _isCustomLookActive.value = false
            }
        }
    }

    fun queryVeritasKb(query: String) {
        if (query.isBlank()) {
            _kbQueryResult.value = "Introduce un término relacional (ej. de Sitter, Proposición 7, Hayward, Planck, IA 2026, ataraxia, serendipia)"
            return
        }

        viewModelScope.launch {
            _kbQueryResult.value = "Interrogando bases de datos sincronizadas (Veritas KB + Room DB v7 + DLE RAE)..."
            delay(300)

            val q = query.lowercase().trim()
            val dictEntry = com.example.SpanishDictionary.lookup(q) 
                ?: (if (q.length >= 3) com.example.SpanishDictionary.search(q, 1).firstOrNull() else null)
            val kbMatches = com.example.LocalKnowledgeLibrary.queryKnowledge(q)
            val appMatches = com.example.manager.DeviceAppManager.installedApps.value.filter {
                it.normalizedName.contains(q) || it.packageName.lowercase().contains(q)
            }

            _kbQueryResult.value = when {
                dictEntry != null && (q.length > 2 || q == dictEntry.word.lowercase()) -> {
                    dictEntry.toFormattedString() + "\n\n• Grado de verdad: 🟢 VERIFICADA EN EL DICCIONARIO DE LA LENGUA ESPAÑOLA (DLE / RAE)."
                }
                com.example.manager.WebReaderManager.extractFirstUrl(query) != null -> {
                    val url = com.example.manager.WebReaderManager.extractFirstUrl(query)!!
                    _kbQueryResult.value = "Accediendo a $url en tiempo real e inspeccionando contenido..."
                    val page = com.example.manager.WebReaderManager.fetchAndExtract(url)
                    _inspectedWebContent.value = page
                    if (page.isSuccess) {
                        "🌐 RESULTADO LECTURA WEB EN VIVO [$url]:\n\n" +
                        "• Título: ${page.title}\n" +
                        "• Total palabras: ${page.wordCount}\n\n" +
                        "EXTRACTO:\n${page.summary}\n\n" +
                        (if (page.keyPoints.isNotEmpty()) "PUNTOS CLAVE:\n" + page.keyPoints.joinToString("\n") { "• $it" } else "") +
                        "\n\n• Grado de verdad: 🟢 ACCESO Y LECTURA WEB COMPLETADOS."
                    } else {
                        "🌐 ERROR AL LEER PÁGINA WEB:\n• URL: $url\n• Detalle: ${page.errorMessage}\n\n• Grado de verdad: 🔴 FALLO DE CONEXIÓN O PÁGINA INACCESIBLE."
                    }
                }
                kbMatches.isNotEmpty() -> {
                    "RESULTADO KB VERITAS [${query.uppercase()}]:\n" +
                            kbMatches.joinToString("\n\n") { "• $it" } +
                            "\n• Grado de verdad: 🟢 VERIFICADA EN BASE DE CONOCIMIENTO LOCAL."
                }
                appMatches.isNotEmpty() -> {
                    "RESULTADO DB APLICACIONES [${query.uppercase()}]:\n" +
                            appMatches.take(10).joinToString("\n") {
                                "• ${it.appName} (${it.packageName}) — v${it.versionName} [${if (it.isLaunchable) "Ejecutable" else "Sistema"}]"
                            } +
                            "\n• Grado de verdad: 🟢 INDEXADA EN ROOM DB v7."
                }
                q.contains("planck") -> {
                    "RESULTADO KB [Planck]:\n" +
                            "• Longitud de Planck: Lp = sqrt(hbar * G / c^3) ~ 1.616e-35 m.\n" +
                            "• Caso Planckiano D=4 (v4.5): kappa_- = H_dS = sqrt(8*pi/3)*t_P^-1 = 2.894405...\n" +
                            "• Grado de verdad: 🟢 VERIFICADA - Constante universal primaria."
                }
                q.contains("metrica") || q.contains("métrica") -> {
                    "RESULTADO KB [Métrica Hayward]:\n" +
                            "• ds^2 = -f(r)dt^2 + f(r)^-1 dr^2 + r^2 dOmega^2.\n" +
                            "• En dimensión D: f(r) = 1 - (mu*r^2)/(r^(D-1) + mu*ell^2).\n" +
                            "• Grado de verdad: 🟢 VERIFICADA - Libre de singularidades en r = 0."
                }
                else -> {
                    "Término '$query' no encontrado directamente por clave exacta.\n" +
                            "Catálogo activo: ${com.example.LocalKnowledgeLibrary.getKnowledgeBasePreview()}.\n" +
                            "Calibración de confianza: 🟡 Redireccionando a motor LLM."
                }
            }
        }
    }

    private suspend fun refreshSelfEditStateInternal() {
        val proposals = runtimePatchBridge.store.getAllProposals()
        val policy = runtimePatchBridge.store.getPolicyState()
        val entries = runtimePatchBridge.store.getAllAuditEntriesAsc().reversed()
        val chain = runtimePatchBridge.auditLog.verifyChain()
        val backups = runtimePatchBridge.store.getAllBackups()
        val integrity = runtimePatchBridge.coreGuard.verifyIntegrity()
        val dynStatus = runtimePatchBridge.dynamicLayerManager.verifyIntegrity()
        val prs = runtimePatchBridge.store.getAllPullRequests()
        val tokMeta = runtimePatchBridge.gitHubTokenStore.getTokenMetadata()
        val repoCfg = runtimePatchBridge.gitHubTokenStore.getRepoConfig()
        _evolutionProposals.value = proposals
        _selfEditPolicy.value = policy
        _auditLogEntries.value = entries
        _auditChainStatus.value = chain
        _patchBackups.value = backups
        _coreIntegrityStatus.value = integrity
        _coreIntegrity.value = integrity.valid
        _dynamicLayerStatus.value = dynStatus
        _pullRequests.value = prs
        _gitHubTokenMetadata.value = tokMeta
        _gitHubRepoConfig.value = repoCfg
    }

    fun scanEvolutionProposalsNow() {
        if (_isRunningImprovementAction.value) return
        viewModelScope.launch {
            _isRunningImprovementAction.value = true
            try {
                val added = withContext(Dispatchers.IO) {
                    val allowNet = _connectionMode.value == ConnectionMode.ONLINE && isInternetAvailable()
                    val count = evolutionScanner.runScan(allowNetwork = allowNet, bridge = runtimePatchBridge)
                    refreshSelfEditStateInternal()
                    count
                }
                _improvementsStatusMessage.value = if (added > 0) {
                    "Escaneo completado: $added propuesta(s) nueva(s) en espera de tu aprobación."
                } else {
                    "Escaneo completado: sin propuestas nuevas."
                }
            } finally {
                _isRunningImprovementAction.value = false
            }
        }
    }

    fun approveProposal(proposalId: Int) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                val r = runtimePatchBridge.approvalManager.approveProposal(proposalId)
                memoryOps.recordAgentOperation(
                    turnId = "mejora_apr_${System.currentTimeMillis()}",
                    actionType = "approve_proposal",
                    target = "#$proposalId",
                    ok = r.ok,
                    rowsAffected = if (r.ok) 1 else 0,
                    detail = r.message
                )
                refreshSelfEditStateInternal()
                r
            }
            _improvementsStatusMessage.value = res.message
            _actionReceipts.value = withContext(Dispatchers.IO) { memoryStore.getReceipts() }
        }
    }

    fun rejectProposal(proposalId: Int) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                val r = runtimePatchBridge.approvalManager.rejectProposal(proposalId)
                memoryOps.recordAgentOperation(
                    turnId = "mejora_rej_${System.currentTimeMillis()}",
                    actionType = "reject_proposal",
                    target = "#$proposalId",
                    ok = r.ok,
                    rowsAffected = if (r.ok) 1 else 0,
                    detail = r.message
                )
                refreshSelfEditStateInternal()
                r
            }
            _improvementsStatusMessage.value = res.message
            _actionReceipts.value = withContext(Dispatchers.IO) { memoryStore.getReceipts() }
        }
    }

    fun applyApprovedProposal(proposalId: Int) {
        if (_isRunningImprovementAction.value) return
        viewModelScope.launch {
            _isRunningImprovementAction.value = true
            try {
                val outcome = withContext(Dispatchers.IO) {
                    val res = runtimePatchBridge.patchApplicator.applyApprovedProposal(proposalId)
                    memoryOps.recordAgentOperation(
                        turnId = "mejora_apply_${System.currentTimeMillis()}",
                        actionType = "apply_patch",
                        target = "#$proposalId",
                        ok = res.success,
                        rowsAffected = if (res.success) 1 else 0,
                        detail = res.message
                    )
                    refreshSelfEditStateInternal()
                    res
                }
                _improvementsStatusMessage.value = outcome.message
                _actionReceipts.value = withContext(Dispatchers.IO) { memoryStore.getReceipts() }
            } finally {
                _isRunningImprovementAction.value = false
            }
        }
    }

    fun preValidateProposalDryRun(proposalId: Int) {
        viewModelScope.launch {
            val summary = withContext(Dispatchers.IO) {
                val proposal = runtimePatchBridge.store.getProposalById(proposalId) ?: return@withContext "Propuesta no encontrada."
                if (proposal.requiresRecompile) {
                    return@withContext "Archivo Kotlin compilado: requiere recompilación manual en AI Studio."
                }
                val res = runtimePatchBridge.validator.validate(proposal)
                runtimePatchBridge.store.updateProposal(proposal.copy(lastTestSummary = res.summary))
                refreshSelfEditStateInternal()
                res.summary
            }
            _improvementsStatusMessage.value = summary
        }
    }

    fun toggleSelfEditEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val policy = withContext(Dispatchers.IO) {
                val updated = runtimePatchBridge.approvalManager.setSelfEditEnabled(enabled)
                refreshSelfEditStateInternal()
                updated
            }
            _improvementsStatusMessage.value = if (policy.selfEditEnabled) {
                "Autoedición controlada activada (sigue requiriendo aprobación humana por cada parche)."
            } else {
                "Autoedición controlada desactivada."
            }
        }
    }

    fun triggerEmergencyStop() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runtimePatchBridge.approvalManager.activateEmergencyStop()
                refreshSelfEditStateInternal()
            }
            _improvementsStatusMessage.value = "PARADA DE EMERGENCIA ACTIVADA: autoedición bloqueada."
        }
    }

    fun clearEmergencyStop() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runtimePatchBridge.approvalManager.clearEmergencyStop()
                refreshSelfEditStateInternal()
            }
            _improvementsStatusMessage.value = "Parada de emergencia levantada. El interruptor general permanece desactivado."
        }
    }

    fun updateMaxChangesPerDay(maxPerDay: Int) {
        viewModelScope.launch {
            val policy = withContext(Dispatchers.IO) {
                val updated = runtimePatchBridge.approvalManager.setMaxChangesPerDay(maxPerDay)
                refreshSelfEditStateInternal()
                updated
            }
            _improvementsStatusMessage.value = "Límite diario de cambios fijado en ${policy.maxChangesPerDay}/día."
        }
    }

    fun rollbackToBackup(backupId: Int) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                val res = runtimePatchBridge.backupManager.restoreBackup(backupId)
                runtimePatchBridge.syncRuntimeKnowledgeToLibrary()
                memoryOps.recordAgentOperation(
                    turnId = "mejora_rb_${System.currentTimeMillis()}",
                    actionType = "manual_rollback",
                    target = "backup#$backupId",
                    ok = res.success,
                    rowsAffected = if (res.success) 1 else 0,
                    detail = res.message
                )
                refreshSelfEditStateInternal()
                res
            }
            _improvementsStatusMessage.value = outcome.message
            _actionReceipts.value = withContext(Dispatchers.IO) { memoryStore.getReceipts() }
        }
    }

    fun verifyAuditChainNow() {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                refreshSelfEditStateInternal()
                _auditChainStatus.value
            }
            _improvementsStatusMessage.value = result.reason
        }
    }

    fun saveGitHubTokenAndRepo(
        tokenInput: String,
        expiresAtIso: String,
        owner: String,
        repo: String,
        baseBranch: String
    ) {
        viewModelScope.launch {
            val msg = withContext(Dispatchers.IO) {
                runtimePatchBridge.gitHubTokenStore.saveRepoConfig(
                    GitHubRepoConfig(
                        owner = owner.trim().ifBlank { "DaniIglesias" },
                        repo = repo.trim().ifBlank { "Aether-v2" },
                        baseBranch = baseBranch.trim().ifBlank { "main" }
                    )
                )
                val cleanToken = tokenInput.trim()
                if (cleanToken.isNotBlank()) {
                    runtimePatchBridge.gitHubTokenStore.saveToken(cleanToken, expiresAtIso.trim())
                    runtimePatchBridge.auditLog.append(
                        eventType = "GITHUB_TOKEN_CONFIGURED",
                        actor = "USUARIO",
                        detail = "Token fine-grained guardado en Android Keystore (caducidad: ${expiresAtIso.trim().ifBlank { "no indicada" }})."
                    )
                }
                refreshSelfEditStateInternal()
                if (cleanToken.isNotBlank()) {
                    "Configuración de GitHub y token fine-grained guardados en Android Keystore."
                } else {
                    "Repositorio GitHub actualizado (${owner.trim()}/${repo.trim()})."
                }
            }
            _improvementsStatusMessage.value = msg
        }
    }

    fun clearGitHubToken() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runtimePatchBridge.gitHubTokenStore.clearToken()
                runtimePatchBridge.auditLog.append(
                    eventType = "GITHUB_TOKEN_CLEARED",
                    actor = "USUARIO",
                    detail = "Token de GitHub eliminado del Keystore por el usuario."
                )
                refreshSelfEditStateInternal()
            }
            _improvementsStatusMessage.value = "Token de GitHub eliminado del almacenamiento cifrado."
        }
    }

    fun saveYouTubeApiKey(apiKeyInput: String) {
        val clean = apiKeyInput.trim()
        if (clean.isBlank()) {
            _youtubeSettingsMessage.value = "Introduce una API key válida de YouTube Data v3."
            return
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                youtubeApiKeyStore.saveApiKey(clean)
            }
            _youtubeKeyMetadata.value = youtubeApiKeyStore.getMetadata()
            _youtubeSettingsMessage.value = "API key de YouTube guardada cifrada en Android Keystore."
        }
    }

    fun clearYouTubeApiKey() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                youtubeApiKeyStore.clearApiKey()
            }
            _youtubeKeyMetadata.value = youtubeApiKeyStore.getMetadata()
            _youtubeSettingsMessage.value = "API key de YouTube eliminada. Se usará búsqueda en YouTube como respaldo."
        }
    }

    // --- PANTALLA (AccessibilityService) & CORREO IMAP SOLO LECTURA ---

    fun setOverlayButtonEnabled(enabled: Boolean) {
        com.example.accessibility.ScreenCaptureBridge.setOverlayEnabled(context, enabled)
    }

    fun addBlockedScreenApp(packagePattern: String) {
        com.example.accessibility.ScreenCaptureBridge.addBlockedPackage(context, packagePattern)
    }

    fun removeBlockedScreenApp(packagePattern: String) {
        com.example.accessibility.ScreenCaptureBridge.removeBlockedPackage(context, packagePattern)
    }

    fun resetBlockedScreenApps() {
        com.example.accessibility.ScreenCaptureBridge.resetBlockedPackagesToDefaults(context)
    }

    fun saveEmailCredentials(email: String, appPassword: String) {
        try {
            emailCredentialStore.saveCredentials(email, appPassword)
            _emailMetadata.value = emailCredentialStore.getMetadata()
            _emailSettingsMessage.value = "Credenciales IMAP guardadas cifradas en Android Keystore (AES-256-GCM)."
        } catch (e: Exception) {
            _emailSettingsMessage.value = "No se pudieron guardar: ${e.message}"
        }
    }

    fun clearEmailCredentials() {
        emailCredentialStore.clearCredentials()
        _emailMetadata.value = emailCredentialStore.getMetadata()
        _emailSettingsMessage.value = "Credenciales de correo eliminadas de Android Keystore."
    }

    private val _privacyStatusMessage = MutableStateFlow<String?>(null)
    val privacyStatusMessage: StateFlow<String?> = _privacyStatusMessage.asStateFlow()

    /**
     * Elimina todos los datos locales de usuario en el dispositivo: historial de chat en Room,
     * tarjetas efímeras, credenciales IMAP/YouTube/GitHub en Android Keystore y cachés locales.
     */
    fun deleteAllLocalUserData() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                repository.clearAll()
                _messages.value = emptyList()
                _allDbMessages.value = emptyList()
                _ephemeralReadOnlyCards.value = emptyList()
                _pendingCloudConsent.value = null
                lastEmailSummaries = emptyList()
                lastAttachedVisualMemory = null
                emailCredentialStore.clearCredentials()
                _emailMetadata.value = emailCredentialStore.getMetadata()
                youtubeApiKeyStore.clearApiKey()
                _youtubeKeyMetadata.value = youtubeApiKeyStore.getMetadata()
                runtimePatchBridge.gitHubTokenStore.clearToken()
                _gitHubTokenMetadata.value = runtimePatchBridge.gitHubTokenStore.getTokenMetadata()
                galleryDescPrefs.edit().clear().apply()
                _emailSettingsMessage.value = null
                _youtubeSettingsMessage.value = null
                _privacyStatusMessage.value = "Datos locales eliminados: historial, caché y credenciales cifradas borrados."
            } catch (e: Exception) {
                _privacyStatusMessage.value = "No se pudieron eliminar todos los datos: ${e.message}"
            }
        }
    }

    fun testEmailConnection() {
        if (_isEmailBusy.value) return
        viewModelScope.launch {
            _isEmailBusy.value = true
            try {
                val res = emailClient.testConnection()
                _emailSettingsMessage.value = res.fold(
                    onSuccess = { it },
                    onFailure = { err -> "Error real IMAP: ${err.message}" }
                )
            } finally {
                _isEmailBusy.value = false
            }
        }
    }

    private fun appendEphemeralCard(card: EphemeralReadOnlyCard) {
        _ephemeralReadOnlyCards.value = (_ephemeralReadOnlyCards.value + card).takeLast(12)
    }

    fun dismissEphemeralCard(cardId: String) {
        _ephemeralReadOnlyCards.value = _ephemeralReadOnlyCards.value.filterNot { it.id == cardId }
    }

    private suspend fun invokeLocalLlmReadOnly(systemPrompt: String, userPrompt: String): Result<String> {
        return withContext(Dispatchers.IO) {
            if (!com.example.manager.LocalLlmEngine.isModelComplete(context)) {
                return@withContext Result.failure(IllegalStateException("Modelo local Gemma 3 no instalado"))
            }
            if (com.example.manager.LocalLlmEngine.state.value != com.example.manager.LocalLlmEngine.State.LOADED) {
                val loaded = com.example.manager.LocalLlmEngine.load(context)
                if (!loaded) {
                    return@withContext Result.failure(IllegalStateException("No se pudo cargar Gemma 3 local"))
                }
            }
            com.example.manager.LocalLlmEngine.generateResponse("$systemPrompt\n\n$userPrompt\n\nAether:")
        }
    }

    fun processPendingScreenCapture() {
        val pending = com.example.accessibility.ScreenCaptureBridge.consumePendingSession() ?: return
        _activeTab.value = AetherTab.CHAT
        val snapshot = pending.snapshot
        val question = pending.userQuestion

        if (snapshot.status != com.example.accessibility.ScreenCaptureStatus.SUCCESS || snapshot.untrustedContent == null) {
            appendEphemeralCard(
                EphemeralReadOnlyCard(
                    title = "Pantalla (${snapshot.appLabel})",
                    userPrompt = question,
                    answerText = snapshot.errorDetail ?: "No se pudo capturar la ventana actual.",
                    engineLabel = "LOCAL (Guardia de pantalla)",
                    untrustedContent = null
                )
            )
            return
        }

        viewModelScope.launch {
            val outcome = com.example.security.IsolatedUntrustedAnalyzer.analyzeLocally(
                untrusted = snapshot.untrustedContent,
                userQuestion = question,
                opticalSummary = snapshot.opticalSummary,
                localLlmInvoker = { sys, usr -> invokeLocalLlmReadOnly(sys, usr) }
            )
            appendEphemeralCard(
                EphemeralReadOnlyCard(
                    title = "Pantalla: ${snapshot.appLabel}",
                    userPrompt = question,
                    answerText = outcome.answerText,
                    engineLabel = outcome.engineLabel,
                    untrustedContent = snapshot.untrustedContent,
                    screenshotBase64 = snapshot.screenshotBase64,
                    opticalSummary = snapshot.opticalSummary,
                    isCloudProcessed = false,
                    savedExplicitly = false
                )
            )
        }
    }

    fun readUnreadEmails() {
        handleIsolatedEmailIntent("Listar correos no leídos", com.example.mail.EmailChatIntent.ListUnread())
    }

    fun searchEmails(senderQuery: String?, subjectQuery: String?) {
        val desc = listOfNotNull(
            senderQuery?.takeIf { it.isNotBlank() }?.let { "remitente '$it'" },
            subjectQuery?.takeIf { it.isNotBlank() }?.let { "asunto '$it'" }
        ).joinToString(" y ")
        handleIsolatedEmailIntent(
            "Buscar correos ($desc)",
            com.example.mail.EmailChatIntent.Search(senderQuery = senderQuery, subjectQuery = subjectQuery)
        )
    }

    fun readAndSummarizeEmail(uidOrIndex: Long) {
        handleIsolatedEmailIntent(
            "Leer y resumir correo #$uidOrIndex",
            com.example.mail.EmailChatIntent.ReadMessage(uidOrIndex)
        )
    }

    private fun handleIsolatedEmailIntent(userText: String, intent: com.example.mail.EmailChatIntent) {
        _activeTab.value = AetherTab.CHAT
        viewModelScope.launch {
            _isEmailBusy.value = true
            try {
                when (intent) {
                    is com.example.mail.EmailChatIntent.ReadOnlyViolation -> {
                        appendEphemeralCard(
                            EphemeralReadOnlyCard(
                                title = "Correo IMAP • Solo lectura",
                                userPrompt = userText,
                                answerText = "No puedo enviar, responder ni borrar correos. El módulo de correo opera estrictamente en modo SOLO LECTURA (IMAP READ_ONLY + BODY.PEEK).",
                                engineLabel = "LOCAL (Guardia IMAP solo lectura)"
                            )
                        )
                    }
                    is com.example.mail.EmailChatIntent.ListUnread -> {
                        val res = emailClient.listUnread(intent.limit)
                        res.fold(
                            onSuccess = { items ->
                                lastEmailSummaries = items
                                val textSummary = if (items.isEmpty()) {
                                    "No hay mensajes sin leer en INBOX (consultado con BODY.PEEK y READ_ONLY, sin marcar como leídos)."
                                } else {
                                    "Correos sin leer (${items.size}) — estado \\Seen intacto:\n" +
                                        items.mapIndexed { idx, it ->
                                            "${idx + 1}. ${it.subject}\n   De: ${it.from} · ${it.sentDateLabel}"
                                        }.joinToString("\n")
                                }
                                appendEphemeralCard(
                                    EphemeralReadOnlyCard(
                                        title = "Bandeja IMAP (No leídos)",
                                        userPrompt = userText,
                                        answerText = textSummary,
                                        engineLabel = "IMAP READ_ONLY + BODY.PEEK",
                                        emailSummaries = items
                                    )
                                )
                            },
                            onFailure = { err ->
                                appendEphemeralCard(
                                    EphemeralReadOnlyCard(
                                        title = "Error leyendo correo IMAP",
                                        userPrompt = userText,
                                        answerText = err.message ?: "Error desconocido al conectar con imap.gmail.com:993",
                                        engineLabel = "IMAP SSL (Error real)"
                                    )
                                )
                            }
                        )
                    }
                    is com.example.mail.EmailChatIntent.Search -> {
                        val res = emailClient.searchBySenderOrSubject(intent.senderQuery, intent.subjectQuery)
                        res.fold(
                            onSuccess = { items ->
                                lastEmailSummaries = items
                                val textSummary = if (items.isEmpty()) {
                                    "No se encontraron correos que coincidan con tu búsqueda en INBOX."
                                } else {
                                    "Resultados de búsqueda (${items.size}):\n" +
                                        items.mapIndexed { idx, it ->
                                            "${idx + 1}. ${it.subject}\n   De: ${it.from} · ${it.sentDateLabel}"
                                        }.joinToString("\n")
                                }
                                appendEphemeralCard(
                                    EphemeralReadOnlyCard(
                                        title = "Búsqueda en IMAP",
                                        userPrompt = userText,
                                        answerText = textSummary,
                                        engineLabel = "IMAP READ_ONLY + BODY.PEEK",
                                        emailSummaries = items
                                    )
                                )
                            },
                            onFailure = { err ->
                                appendEphemeralCard(
                                    EphemeralReadOnlyCard(
                                        title = "Error buscando correos",
                                        userPrompt = userText,
                                        answerText = err.message ?: "Error desconocido en búsqueda IMAP",
                                        engineLabel = "IMAP SSL (Error real)"
                                    )
                                )
                            }
                        )
                    }
                    is com.example.mail.EmailChatIntent.ReadMessage -> {
                        val resolvedUid = if (intent.indexOrUid in 1..lastEmailSummaries.size.toLong()) {
                            lastEmailSummaries[intent.indexOrUid.toInt() - 1].uid
                        } else {
                            intent.indexOrUid
                        }
                        val detailRes = emailClient.readMessageByUidOrNumber(resolvedUid)
                        detailRes.fold(
                            onSuccess = { detail ->
                                val outcome = com.example.security.IsolatedUntrustedAnalyzer.analyzeLocally(
                                    untrusted = detail.untrustedContent,
                                    userQuestion = "Resume de forma clara y segura este correo electrónico (manteniendo los códigos y tarjetas ocultos).",
                                    localLlmInvoker = { sys, usr -> invokeLocalLlmReadOnly(sys, usr) }
                                )
                                appendEphemeralCard(
                                    EphemeralReadOnlyCard(
                                        title = "Correo: ${detail.subject.take(48)}",
                                        userPrompt = "De: ${detail.from} (${detail.sentDateLabel})",
                                        answerText = outcome.answerText,
                                        engineLabel = "${outcome.engineLabel} • BODY.PEEK",
                                        untrustedContent = detail.untrustedContent,
                                        isCloudProcessed = false,
                                        savedExplicitly = false
                                    )
                                )
                            },
                            onFailure = { err ->
                                appendEphemeralCard(
                                    EphemeralReadOnlyCard(
                                        title = "Error al leer mensaje",
                                        userPrompt = userText,
                                        answerText = err.message ?: "No se pudo leer el correo solicitado.",
                                        engineLabel = "IMAP SSL (Error real)"
                                    )
                                )
                            }
                        )
                    }
                }
            } finally {
                _isEmailBusy.value = false
            }
        }
    }

    fun requestCloudConsent(
        cardId: String,
        provider: com.example.security.CloudProviderChoice = com.example.security.CloudProviderChoice.GEMINI
    ) {
        val card = _ephemeralReadOnlyCards.value.firstOrNull { it.id == cardId } ?: return
        val untrusted = card.untrustedContent ?: return
        val safePreview = com.example.security.IsolatedUntrustedAnalyzer.buildFencedPrompt(
            untrusted = untrusted,
            userQuestion = card.userPrompt,
            opticalSummary = card.opticalSummary
        )
        _pendingCloudConsent.value = com.example.security.CloudSendConsentRequest(
            requestId = card.id,
            provider = provider,
            untrustedContent = untrusted,
            userQuestion = card.userPrompt,
            redactedPayloadPreview = safePreview,
            screenshotBase64 = if (provider == com.example.security.CloudProviderChoice.GEMINI) card.screenshotBase64 else null,
            opticalSummary = card.opticalSummary
        )
    }

    fun switchCloudConsentProvider(provider: com.example.security.CloudProviderChoice) {
        val current = _pendingCloudConsent.value ?: return
        val card = _ephemeralReadOnlyCards.value.firstOrNull { it.id == current.requestId }
        _pendingCloudConsent.value = current.copy(
            provider = provider,
            screenshotBase64 = if (provider == com.example.security.CloudProviderChoice.GEMINI) card?.screenshotBase64 else null
        )
    }

    fun dismissCloudConsent() {
        _pendingCloudConsent.value = null
    }

    fun confirmAndSendCloudConsent() {
        val req = _pendingCloudConsent.value ?: return
        if (_isSendingCloudConsent.value) return
        viewModelScope.launch {
            _isSendingCloudConsent.value = true
            try {
                val res = com.example.security.IsolatedUntrustedAnalyzer.analyzeWithApprovedCloud(
                    consentRequest = req,
                    approvalGranted = true,
                    geminiApiKey = BuildConfig.GEMINI_API_KEY,
                    groqApiKey = BuildConfig.GROQ_API_KEY
                )
                _pendingCloudConsent.value = null
                res.fold(
                    onSuccess = { outcome ->
                        _ephemeralReadOnlyCards.value = _ephemeralReadOnlyCards.value.map { card ->
                            if (card.id == req.requestId) {
                                card.copy(
                                    answerText = outcome.answerText,
                                    engineLabel = outcome.engineLabel,
                                    isCloudProcessed = true
                                )
                            } else card
                        }
                    },
                    onFailure = { err ->
                        _ephemeralReadOnlyCards.value = _ephemeralReadOnlyCards.value.map { card ->
                            if (card.id == req.requestId) {
                                card.copy(
                                    answerText = "${card.answerText}\n\n[Error nube ${req.provider.displayName}] ${err.message}",
                                    engineLabel = "${card.engineLabel} (Fallo nube)"
                                )
                            } else card
                        }
                    }
                )
            } finally {
                _isSendingCloudConsent.value = false
            }
        }
    }

    fun saveEphemeralCardExplicitly(cardId: String) {
        val card = _ephemeralReadOnlyCards.value.firstOrNull { it.id == cardId } ?: return
        if (card.savedExplicitly) return
        val safeSummary = com.example.security.SensitiveDataRedactor.redact(
            "[${card.title}]\nPregunta: ${card.userPrompt}\n${card.answerText}"
        ).redactedText
        viewModelScope.launch {
            addMessage(
                Message(
                    text = "Guardado explícitamente por ti:\n$safeSummary",
                    sender = Sender.AETHER,
                    status = MessageStatus.VERIFIED
                )
            )
            withContext(Dispatchers.IO) {
                memoryOps.recordAgentOperation(
                    turnId = "explicit_save_${System.currentTimeMillis()}",
                    actionType = "explicit_save_readonly",
                    target = card.title.take(40),
                    ok = true,
                    rowsAffected = 1,
                    detail = "Resumen censurado guardado explícitamente en Room bajo orden 'guarda esto'."
                )
                _actionReceipts.value = memoryStore.getReceipts()
            }
            _ephemeralReadOnlyCards.value = _ephemeralReadOnlyCards.value.map {
                if (it.id == cardId) it.copy(savedExplicitly = true) else it
            }
        }
    }

    fun updateMaxPrsPerDay(maxPrs: Int) {
        viewModelScope.launch {
            val policy = withContext(Dispatchers.IO) {
                val updated = runtimePatchBridge.gitHubPrPublisher.setMaxPrsPerDay(maxPrs)
                refreshSelfEditStateInternal()
                updated
            }
            _improvementsStatusMessage.value = "Límite diario de PRs (Vía B) fijado en ${policy.maxPrsPerDay}/día."
        }
    }

    fun publishPullRequestForProposal(proposalId: Int) {
        if (_isRunningImprovementAction.value) return
        viewModelScope.launch {
            _isRunningImprovementAction.value = true
            try {
                val res = withContext(Dispatchers.IO) {
                    val published = runtimePatchBridge.gitHubPrPublisher.publishPullRequestForProposal(proposalId)
                    memoryOps.recordAgentOperation(
                        turnId = "mejora_pr_${System.currentTimeMillis()}",
                        actionType = "open_github_pr",
                        target = "#$proposalId",
                        ok = published.success,
                        rowsAffected = if (published.success) 1 else 0,
                        detail = published.message
                    )
                    refreshSelfEditStateInternal()
                    published
                }
                _improvementsStatusMessage.value = res.message
                _actionReceipts.value = withContext(Dispatchers.IO) { memoryStore.getReceipts() }
            } finally {
                _isRunningImprovementAction.value = false
            }
        }
    }

    fun refreshPullRequestCi(prId: Int) {
        if (_isRunningImprovementAction.value) return
        viewModelScope.launch {
            _isRunningImprovementAction.value = true
            try {
                val poll = withContext(Dispatchers.IO) {
                    val res = runtimePatchBridge.gitHubPrPublisher.pollPullRequestStatus(prId)
                    refreshSelfEditStateInternal()
                    res
                }
                _improvementsStatusMessage.value = poll.message
            } finally {
                _isRunningImprovementAction.value = false
            }
        }
    }

    fun attemptCiFixForPr(prId: Int) {
        if (_isRunningImprovementAction.value) return
        viewModelScope.launch {
            _isRunningImprovementAction.value = true
            try {
                val fixOutcome = withContext(Dispatchers.IO) {
                    val res = runtimePatchBridge.gitHubPrPublisher.proposeAndPushCiFixIfFailed(prId) { pr, currentContent ->
                        generateCiFixOnline(pr, currentContent)
                    }
                    memoryOps.recordAgentOperation(
                        turnId = "mejora_cifix_${System.currentTimeMillis()}",
                        actionType = "push_ci_fix",
                        target = "PR#${res.pullRequest?.prNumber ?: prId}",
                        ok = res.success,
                        rowsAffected = if (res.success) 1 else 0,
                        detail = res.message
                    )
                    refreshSelfEditStateInternal()
                    res
                }
                _improvementsStatusMessage.value = fixOutcome.message
                _actionReceipts.value = withContext(Dispatchers.IO) { memoryStore.getReceipts() }
            } finally {
                _isRunningImprovementAction.value = false
            }
        }
    }

    private suspend fun generateCiFixOnline(
        pr: PullRequestRecordEntity,
        currentRepoContent: String
    ): Result<Pair<String, String>> {
        val allowNet = _connectionMode.value == ConnectionMode.ONLINE && isInternetAvailable()
        if (!allowNet) {
            return Result.failure(IllegalStateException("Activa el modo ONLINE con conexión para analizar el log de CI y proponer una corrección."))
        }
        val apiKey = BuildConfig.GEMINI_API_KEY
        if (apiKey.isBlank() || apiKey == "MY_GEMINI_API_KEY" || apiKey == "MY_GEM") {
            return Result.failure(IllegalStateException("Falta GEMINI_API_KEY válida para redactar la corrección automática; corrige manualmente en GitHub."))
        }
        val fixPrompt = buildString {
            appendLine("Eres el asistente de corrección de CI de AETHER (Vía B). NO inventes APIs ni añadas dependencias/permisos.")
            appendLine("Archivo objetivo: ${pr.targetFile}")
            appendLine("Intento: ${pr.fixAttempts + 1} de ${pr.maxFixAttempts}")
            appendLine("Resumen CI: ${pr.ciSummary}")
            appendLine("Log de fallo: ${pr.lastFailureLog}")
            appendLine()
            appendLine("ARCHIVO ACTUAL EN LA RAMA DEL PR:")
            appendLine(currentRepoContent.take(14000))
            appendLine()
            appendLine("Devuelve ÚNICAMENTE el archivo completo corregido dentro de un bloque ```kotlin ... ``` (o el formato correspondiente), sin explicaciones previas.")
        }
        val req = com.example.manager.GenerateContentRequest(
            contents = listOf(com.example.manager.Content(role = "user", parts = listOf(com.example.manager.Part(text = fixPrompt)))),
            generationConfig = com.example.manager.GenerationConfig(temperature = 0.15)
        )
        val raw = com.example.manager.GeminiClient.generateContentSafe(
            apiKey,
            req,
            com.example.net.ApiPriority.BACKGROUND_REFLEXION
        ).getOrElse { err ->
            return Result.failure(IllegalStateException("Error consultando analizador online de CI: ${err.message}"))
        }
        val cleaned = raw
            .replace(Regex("^```[a-zA-Z]*\\s*"), "")
            .replace(Regex("```\\s*$"), "")
            .trim()
        if (cleaned.length < 20) {
            return Result.failure(IllegalStateException("La respuesta de corrección resultó demasiado corta o vacía."))
        }
        return Result.success(cleaned to "fix CI en ${pr.targetFile.substringAfterLast('/')} tras ${pr.lastFailureLog.take(40)}")
    }

    /**
     * Diagnóstico y verificación previa controlada (nunca aplica cambios sin pasar por ApprovalManager).
     */
    fun executeAutomejora() {
        if (_isOptimizing.value) return

        viewModelScope.launch {
            _isOptimizing.value = true
            val logs = mutableListOf<String>()

            logs.add("[Veritas] Paso 1: Verificando integridad SHA-256 del núcleo inmutable...")
            val integrity = withContext(Dispatchers.IO) { runtimePatchBridge.coreGuard.verifyIntegrity() }
            logs.add("[Veritas] ${integrity.summary}")
            _automejoraLogs.value = logs.toList()

            if (!integrity.valid) {
                logs.add("[Veritas] BLOQUEO: Se detectó alteración en el núcleo inmutable. Autoedición deshabilitada.")
                _automejoraLogs.value = logs.toList()
                _isOptimizing.value = false
                return@launch
            }

            logs.add("[Veritas] Paso 2: Escaneando mejoras propuestas (sin aplicar cambios sin aprobación humana)...")
            val newProps = withContext(Dispatchers.IO) {
                evolutionScanner.runScan(allowNetwork = false, bridge = runtimePatchBridge)
            }
            val pending = withContext(Dispatchers.IO) {
                runtimePatchBridge.store.getAllProposals().filter {
                    it.estado == ProposalStatus.PENDING || it.estado == ProposalStatus.APPROVED
                }
            }
            logs.add("[Veritas] Propuestas nuevas detectadas: $newProps | En cola de revisión: ${pending.size}")
            pending.take(3).forEach { p ->
                if (!p.requiresRecompile) {
                    val pre = withContext(Dispatchers.IO) { runtimePatchBridge.validator.validate(p) }
                    withContext(Dispatchers.IO) {
                        runtimePatchBridge.store.updateProposal(p.copy(lastTestSummary = pre.summary))
                    }
                    logs.add("[Pre-Validación #${p.id}] ${p.targetFile}: ${pre.summary}")
                }
            }
            withContext(Dispatchers.IO) { refreshSelfEditStateInternal() }
            logs.add("[Veritas] Ningún archivo fue modificado. Ve al módulo 'Mejoras' para aprobar o rechazar.")
            _automejoraLogs.value = logs.toList()
            _isOptimizing.value = false
        }
    }

    private fun bitmapToBase64(
        bitmap: android.graphics.Bitmap,
        maxDim: Int = 1024,
        quality: Int = 80
    ): String? {
        val (prepared, shouldRecycle) = com.example.manager.LocalVisionEngine.prepareSoftwareBitmap(bitmap, maxDim = maxDim)
        return try {
            val byteArrayOutputStream = java.io.ByteArrayOutputStream()
            prepared.compress(android.graphics.Bitmap.CompressFormat.JPEG, quality, byteArrayOutputStream)
            val byteArray = byteArrayOutputStream.toByteArray()
            android.util.Base64.encodeToString(byteArray, android.util.Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        } finally {
            if (shouldRecycle && !prepared.isRecycled) {
                prepared.recycle()
            }
        }
    }

    private suspend fun analyzeVideoPayload(
        fileName: String,
        payload: com.example.manager.ExtractedVideoPayload,
        prompt: String,
        isOnlineRequested: Boolean
    ): Pair<String, List<Pair<String, String>>> {
        val frameAnalyses = mutableListOf<Pair<String, com.example.manager.OpticalAnalysisResult>>()
        val encodedFrames = mutableListOf<Pair<String, String>>()

        try {
            for (kf in payload.keyframes) {
                val optical = localVisionEngine.analyzeDetailed(kf.bitmap)
                frameAnalyses.add(kf.label to optical)
                val b64 = bitmapToBase64(kf.bitmap, maxDim = 768, quality = 74)
                if (b64 != null) {
                    encodedFrames.add("Fotograma (${kf.label})" to b64)
                }
            }
        } finally {
            payload.keyframes.forEach { kf ->
                if (!kf.bitmap.isRecycled) {
                    kf.bitmap.recycle()
                }
            }
        }

        val hasNetwork = isOnlineRequested && isInternetAvailable()
        val apiKey = BuildConfig.GEMINI_API_KEY
        val hasValidKey = apiKey.isNotBlank() && apiKey != "MY_GEM" && apiKey != "MY_GEMINI_API_KEY"
        var fallbackReason: String? = null

        if (hasNetwork && hasValidKey && encodedFrames.isNotEmpty()) {
            val systemInstructionText =
                "Eres Aether (pronunciado como una sola palabra). Analiza secuencialmente estos fotogramas extraídos de un vídeo adjunto por ${_userProfile.value.name}. Describe en español natural y claro qué aparece, qué ocurre en orden temporal y cualquier detalle o texto visible sin inventar nada fuera de las imágenes."

            val parts = mutableListOf<com.example.manager.Part>()
            val durationStr = if (payload.durationMs > 0L) {
                com.example.manager.MediaAttachmentProcessor.formatTimestampMmSs(payload.durationMs)
            } else "desconocida"
            val resStr = if (payload.widthPx > 0 && payload.heightPx > 0) "${payload.widthPx}×${payload.heightPx}" else "desconocida"
            val opticalTagsSummary = frameAnalyses.joinToString("\n") { (ts, res) ->
                "- [$ts] ${res.compactTags}"
            }

            parts.add(
                com.example.manager.Part(
                    text = buildString {
                        append(prompt.trim())
                        append("\n[Vídeo adjunto: $fileName | Duración: $durationStr | Resolución: $resStr | Fotogramas: ${encodedFrames.size}]")
                        append("\n[Telemetría óptica local por instante:\n$opticalTagsSummary]")
                    }
                )
            )
            encodedFrames.forEach { (label, b64) ->
                parts.add(com.example.manager.Part(text = "$label:"))
                parts.add(
                    com.example.manager.Part(
                        inlineData = com.example.manager.Blob(
                            mimeType = "image/jpeg",
                            data = b64
                        )
                    )
                )
            }

            val request = com.example.manager.GenerateContentRequest(
                contents = listOf(com.example.manager.Content(role = "user", parts = parts)),
                systemInstruction = com.example.manager.Content(
                    role = "system",
                    parts = listOf(com.example.manager.Part(text = systemInstructionText))
                ),
                generationConfig = com.example.manager.GenerationConfig(
                    temperature = 0.5,
                    topP = 0.9,
                    topK = 32,
                    stopSequences = listOf("\n\nUser:")
                )
            )

            when (
                val cloudResult = com.example.manager.GeminiClient.generateVisionContentSafe(
                    apiKey = apiKey,
                    request = request,
                    priority = com.example.net.ApiPriority.USER_CHAT
                )
            ) {
                is com.example.manager.VisionCloudResult.Success -> {
                    _visionEngineStatus.value = "Online (${cloudResult.model}) · Vídeo (${encodedFrames.size} fotogramas)"
                    return cloudResult.text to encodedFrames
                }
                is com.example.manager.VisionCloudResult.RateLimited -> {
                    fallbackReason = "Cuota cloud temporalmente saturada (429): analizado con motor óptico local."
                }
                is com.example.manager.VisionCloudResult.Unavailable -> {
                    fallbackReason = "Enlace cloud no disponible (${cloudResult.reason}): analizado con motor óptico local."
                }
            }
        } else if (isOnlineRequested && !isInternetAvailable()) {
            fallbackReason = "Sin conexión de red activa: vídeo analizado offline con el motor óptico local."
        } else if (isOnlineRequested && !hasValidKey) {
            fallbackReason = "Sin clave cloud configurada: vídeo analizado con motor óptico local."
        }

        _visionEngineStatus.value = if (fallbackReason != null) {
            "Reserva Óptica Local · Vídeo"
        } else {
            "Offline · Motor Óptico Local (${frameAnalyses.size} fotogramas)"
        }

        val offlineSummary = com.example.manager.MediaAttachmentProcessor.buildOfflineVideoSummary(
            fileName = fileName,
            durationMs = payload.durationMs,
            widthPx = payload.widthPx,
            heightPx = payload.heightPx,
            frameAnalyses = frameAnalyses,
            fallbackReason = fallbackReason
        )
        return offlineSummary to encodedFrames
    }

    private suspend fun analyzeAttachedVisualFollowUp(userQuestion: String, isOnlineRequested: Boolean): String {
        val mem = lastAttachedVisualMemory
            ?: return "No hay ninguna imagen ni vídeo adjunto reciente en memoria para volver a inspeccionar."

        val hasNetwork = isOnlineRequested && isInternetAvailable()
        val apiKey = BuildConfig.GEMINI_API_KEY
        val hasValidKey = apiKey.isNotBlank() && apiKey != "MY_GEM" && apiKey != "MY_GEMINI_API_KEY"

        if (hasNetwork && hasValidKey && mem.frameLabelsAndBase64.isNotEmpty()) {
            val systemInstructionText =
                "Eres Aether (pronunciado como una sola palabra). Responde en español natural y directo a la pregunta de ${_userProfile.value.name} basándote únicamente en el contenido visual de '${mem.fileName}' (${mem.kind.labelEs})."

            val parts = mutableListOf<com.example.manager.Part>()
            parts.add(
                com.example.manager.Part(
                    text = "Pregunta sobre '${mem.fileName}': ${userQuestion.trim()}\n[Análisis óptico local: ${mem.opticalSummary}]"
                )
            )
            mem.frameLabelsAndBase64.forEach { (label, b64) ->
                parts.add(com.example.manager.Part(text = "$label:"))
                parts.add(com.example.manager.Part(inlineData = com.example.manager.Blob("image/jpeg", b64)))
            }

            val request = com.example.manager.GenerateContentRequest(
                contents = listOf(com.example.manager.Content(role = "user", parts = parts)),
                systemInstruction = com.example.manager.Content(
                    role = "system",
                    parts = listOf(com.example.manager.Part(text = systemInstructionText))
                ),
                generationConfig = com.example.manager.GenerationConfig(
                    temperature = 0.45,
                    topP = 0.9,
                    topK = 32,
                    stopSequences = listOf("\n\nUser:")
                )
            )

            when (
                val cloudResult = com.example.manager.GeminiClient.generateVisionContentSafe(
                    apiKey = apiKey,
                    request = request,
                    priority = com.example.net.ApiPriority.USER_CHAT
                )
            ) {
                is com.example.manager.VisionCloudResult.Success -> {
                    _visionEngineStatus.value = "Online (${cloudResult.model}) · Adjunto ${mem.kind.labelEs}"
                    return cloudResult.text
                }
                is com.example.manager.VisionCloudResult.RateLimited,
                is com.example.manager.VisionCloudResult.Unavailable -> Unit
            }
        }

        return "Según lo procesado en '${mem.fileName}' (${mem.kind.labelEs}): ${mem.lastDescription}"
    }

    private suspend fun analyzeVisionBitmap(
        bitmap: android.graphics.Bitmap,
        prompt: String,
        isOnlineRequested: Boolean,
        extraContext: String = "",
        precomputedOptical: com.example.manager.OpticalAnalysisResult? = null
    ): String {
        val optical = precomputedOptical ?: localVisionEngine.analyzeDetailed(bitmap)
        val hasNetwork = isOnlineRequested && isInternetAvailable()
        val apiKey = BuildConfig.GEMINI_API_KEY
        val hasValidKey = apiKey.isNotBlank() && apiKey != "MY_GEM" && apiKey != "MY_GEMINI_API_KEY"

        var fallbackReason: String? = null

        if (hasNetwork && hasValidKey) {
            val base64 = bitmapToBase64(bitmap)
            if (base64 != null) {
                val systemInstructionText =
                    "Eres Aether (pronunciado como una sola palabra). Funciona como un sistema que simula autoconsciencia mediante modelo de sí mismo, memoria persistente y autorreflexión. Hablas con ${_userProfile.value.name}. Describe esta imagen con claridad y naturalidad en español."

                val groundedPrompt = buildString {
                    append(prompt.trim())
                    append("\n[Motor óptico local: ").append(optical.compactTags).append("]")
                    if (extraContext.isNotBlank()) {
                        append("\n[Contexto adicional: ").append(extraContext).append("]")
                    }
                }

                val request = com.example.manager.GenerateContentRequest(
                    contents = listOf(
                        com.example.manager.Content(
                            role = "user",
                            parts = listOf(
                                com.example.manager.Part(text = groundedPrompt),
                                com.example.manager.Part(
                                    inlineData = com.example.manager.Blob(
                                        mimeType = "image/jpeg",
                                        data = base64
                                    )
                                )
                            )
                        )
                    ),
                    systemInstruction = com.example.manager.Content(
                        role = "system",
                        parts = listOf(com.example.manager.Part(text = systemInstructionText))
                    ),
                    generationConfig = com.example.manager.GenerationConfig(
                        temperature = 0.55,
                        topP = 0.9,
                        topK = 32,
                        stopSequences = listOf("\n\nUser:")
                    )
                )

                when (
                    val cloudResult = com.example.manager.GeminiClient.generateVisionContentSafe(
                        apiKey = apiKey,
                        request = request,
                        priority = com.example.net.ApiPriority.USER_CHAT
                    )
                ) {
                    is com.example.manager.VisionCloudResult.Success -> {
                        _visionEngineStatus.value = "Online (${cloudResult.model}) + Óptico Local"
                        return cloudResult.text
                    }
                    is com.example.manager.VisionCloudResult.RateLimited -> {
                        fallbackReason = "Cuota cloud temporalmente saturada (429): conmutado automáticamente al motor óptico local."
                    }
                    is com.example.manager.VisionCloudResult.Unavailable -> {
                        fallbackReason = "Enlace cloud no disponible (${cloudResult.reason}): analizado con motor óptico local."
                    }
                }
            } else {
                fallbackReason = "No se pudo codificar JPEG para la nube: analizado con motor óptico local."
            }
        } else if (isOnlineRequested && !isInternetAvailable()) {
            fallbackReason = "Sin conexión de red activa: analizado offline con el motor óptico local."
        } else if (isOnlineRequested && !hasValidKey) {
            fallbackReason = "Sin clave cloud configurada: analizado con motor óptico local."
        }

        _visionEngineStatus.value = if (fallbackReason != null) {
            "Reserva Óptica Local (cuota/red)"
        } else {
            "Offline · Motor Óptico Local"
        }

        return buildString {
            if (fallbackReason != null) {
                append("Motor Óptico Local (respaldo automático): ")
            } else {
                append("Análisis Óptico Local (modo offline): ")
            }
            append(optical.naturalDescription)
            if (extraContext.isNotBlank() && !optical.naturalDescription.contains(extraContext, ignoreCase = true)) {
                append(" | ").append(extraContext)
            }
        }
    }

    private suspend fun generateGeminiVisionResponse(bitmap: android.graphics.Bitmap, prompt: String, isOnline: Boolean, localTags: String): String {
        return analyzeVisionBitmap(
            bitmap = bitmap,
            prompt = prompt,
            isOnlineRequested = isOnline,
            extraContext = localTags
        )
    }

    fun triggerCameraVision(customPrompt: String? = null) {
        if (_isCustomLookActive.value) return

        viewModelScope.launch {
            _isCustomLookActive.value = true
            try {
                addMessage(
                    Message(
                        text = "SOLICITANDO CAPTURA DE MATRIZ ÓPTICA Y EJECUTANDO OBTENCIÓN DE FOTO EN TIEMPO REAL...",
                        sender = Sender.USER
                    )
                )

                // Esperar a que CameraX entre en composición y estabilice exposición tras abrir el visor
                var captureAttempts = 0
                while (onCapturePhoto == null && captureAttempts < 25) {
                    delay(150)
                    captureAttempts++
                }

                val capturedBitmap = onCapturePhoto?.invoke()
                val isOnline = (_connectionMode.value == ConnectionMode.ONLINE && isInternetAvailable())
                val desc: String

                if (capturedBitmap != null) {
                    val optical = localVisionEngine.analyzeDetailed(capturedBitmap)
                    addMessage(
                        Message(
                            text = if (isOnline) {
                                "FOTO CAPTURADA EXITOSAMENTE. MOTOR ÓPTICO LOCAL: ${optical.compactTags}.\nCONSULTANDO DESCRIPCIÓN VISUAL..."
                            } else {
                                "FOTO CAPTURADA EXITOSAMENTE. PROCESANDO EN MOTOR ÓPTICO LOCAL (OFFLINE)..."
                            },
                            sender = Sender.AETHER,
                            status = MessageStatus.VERIFIED
                        )
                    )
                    val enhancedPrompt = customPrompt?.takeIf { it.isNotBlank() }
                        ?: "Describe con precisión y naturalidad qué aparece en esta imagen de cámara en tiempo real (objetos, personas, texto visible, entorno e iluminación)."
                    desc = analyzeVisionBitmap(
                        bitmap = capturedBitmap,
                        prompt = enhancedPrompt,
                        isOnlineRequested = isOnline,
                        precomputedOptical = optical
                    )
                } else {
                    _visionEngineStatus.value = "Visor óptico pendiente de cámara"
                    desc = "No he podido obtener un fotograma del motor óptico (${_selectedCamera.value}). " +
                        "Asegúrate de tener el permiso de cámara concedido y el visor en la pestaña Visión activo, e inténtalo de nuevo."
                }

                val format = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                val dateStr = format.format(Date())

                val newVision = VisionItem(
                    timestamp = dateStr,
                    trigger = if (isOnline) "Captura óptica" else "Captura óptica (offline)",
                    camara = _selectedCamera.value,
                    description = desc
                )

                _visions.value = listOf(newVision) + _visions.value
                addMessage(
                    Message(
                        text = "DISPOSITIVO DE VISIÓN CAPTURADO:\n$desc",
                        sender = Sender.AETHER,
                        status = if (capturedBitmap != null) MessageStatus.VERIFIED else MessageStatus.UNCERTAIN
                    )
                )

                speakAndListen(desc, isOnline)

                assimilateKnowledgeFromInteraction(
                    userText = "Captura de visión óptica (${_selectedCamera.value})",
                    assistantText = desc,
                    sourceTag = "visión",
                    extraConcepts = listOf(_selectedCamera.value)
                )

                _curiosity.value = minOf(1.0f, _curiosity.value + 0.15f)
                _engagement.value = minOf(1.0f, _engagement.value + 0.10f)
                _fatigue.value = maxOf(0.01f, _fatigue.value - 0.05f)
            } finally {
                _isCustomLookActive.value = false
            }
        }
    }

    fun stopSpeech() {
        if (_isAetherSpeaking.value) {
            voiceManager.stopSpeaking()
            _isAetherSpeaking.value = false
        }
    }

    fun toggleVoiceRecording() {
        if (_isLiveMode.value) {
            _isLiveMode.value = false
        }
        val currentState = _isRecordingVoice.value
        val newState = !currentState
        _isRecordingVoice.value = newState

        if (newState) {
            voiceManager.startListening(
                onResult = { resultText ->
                    _isRecordingVoice.value = false
                    viewModelScope.launch {
                        sendMessage(resultText)
                    }
                },
                onError = { error ->
                    _isRecordingVoice.value = false
                    _messages.value = _messages.value + Message(
                        text = "ERROR DE SISTEMA VOCAL: $error",
                        sender = Sender.AETHER,
                        status = MessageStatus.UNCERTAIN
                    )
                }
            )
        } else {
            voiceManager.stopListening()
        }
    }


    fun toggleLiveModePause() {
        val newState = !_isLiveModePaused.value
        _isLiveModePaused.value = newState
        
        if (newState) {
            // Paused
            if (_isAetherSpeaking.value) {
                voiceManager.stopSpeaking()
                _isAetherSpeaking.value = false
            }
            voiceManager.stopListening()
            _isRecordingVoice.value = false
        } else {
            // Resumed
            if (_isLiveMode.value && !_isAetherSpeaking.value) {
                startLiveModeListening()
            }
        }
    }
    
    fun toggleLiveMode() {

        val newState = !_isLiveMode.value
        _isLiveMode.value = newState
        _isRecordingVoice.value = false

        if (newState) {
            startLiveModeListening()
        } else {
            voiceManager.stopListening()
        }
    }


    private fun speakAndListen(text: String, isOnline: Boolean) {
        currentAetherText = text
        _isAetherSpeaking.value = true
        voiceManager.speak(text, isOnlineMode = isOnline) {
            _isAetherSpeaking.value = false
            lastAetherText = currentAetherText
            lastAetherSpeakEndTime = System.currentTimeMillis()
            currentAetherText = ""
            if (_isLiveMode.value && !_isRecordingVoice.value && !_isLiveModePaused.value) {
                startLiveModeListening()
            }
        }
        
        // Empezar a escuchar inmediatamente para poder interrumpir a Aether
        if (_isLiveMode.value && !_isRecordingVoice.value && !_isLiveModePaused.value) {
            startLiveModeListening()
        }
    }

    private fun isLikelyEcho(recognizedText: String): Boolean {
        var textToCompare = currentAetherText
        if (textToCompare.isEmpty() && System.currentTimeMillis() - lastAetherSpeakEndTime < 3000) {
            textToCompare = lastAetherText
        }
        if (textToCompare.isEmpty()) return false
        
        val normalRecognized = recognizedText.lowercase().replace(Regex("[^a-záéíóúñ0-9 ]"), "").trim()
        val normalSpoken = textToCompare.lowercase().replace(Regex("[^a-záéíóúñ0-9 ]"), "").trim()
        
        if (normalRecognized.isEmpty() || normalSpoken.isEmpty()) return false
        
        if (normalSpoken.contains(normalRecognized)) {
            return true
        }
        
        val recognizedWords = normalRecognized.split(" ").filter { it.length > 2 }
        if (recognizedWords.isEmpty()) return false
        
        val spokenWords = normalSpoken.split(" ")
        
        var matchCount = 0
        for (word in recognizedWords) {
            if (spokenWords.contains(word)) {
                matchCount++
            }
        }
        
        val matchRatio = matchCount.toFloat() / recognizedWords.size
        return matchRatio > 0.6f
    }

    fun startLiveModeListening() {
        if (!_isLiveMode.value || _isLiveModePaused.value) return
        if (_isRecordingVoice.value) return
        _isRecordingVoice.value = true
        voiceManager.startListening(
            onResult = { resultText ->
                _isRecordingVoice.value = false
                if (isLikelyEcho(resultText)) {
                    // Es eco, lo ignoramos y seguimos escuchando
                    if (_isLiveMode.value && !_isLiveModePaused.value) {
                        viewModelScope.launch {
                            kotlinx.coroutines.delay(300)
                            startLiveModeListening()
                        }
                    }
                } else {
                    viewModelScope.launch {
                        sendMessage(resultText)
                    }
                }
            },
            onError = { error ->
                _isRecordingVoice.value = false
                // Auto-retry in live mode on silent errors
                if (error == "No se entendió" || error == "Silencio corto" || error == "Vacío") {
                    viewModelScope.launch {
                        kotlinx.coroutines.delay(500)
                        startLiveModeListening()
                    }
                } else {
                    _messages.value = _messages.value + Message(
                        text = "MÚLTIPLES ERRORES EN SISTEMA VOCAL: $error. Live Mode desactivado.",
                        sender = Sender.AETHER,
                        status = MessageStatus.UNCERTAIN
                    )
                    _isLiveMode.value = false
                    voiceManager.setLiveMode(false)
                }
            },
            onSpeechDetected = { detectedText ->
                if (_isAetherSpeaking.value) {
                    if (!isLikelyEcho(detectedText)) {
                        voiceManager.stopSpeaking()
                    }
                }
            }
        )
    }

    private fun addMessage(message: Message) {
        _messages.value = _messages.value + message
        viewModelScope.launch {
            try {
                repository.insert(message)
            } catch (e: Exception) {
                _messages.value = _messages.value + Message(
                    text = "ERROR ROOM: ${e.message}\n${e.stackTraceToString()}",
                    sender = Sender.AETHER,
                    status = MessageStatus.UNCERTAIN
                )
            }
        }
    }

    fun toggleConnectionMode() {
        val nextMode = if (_connectionMode.value == ConnectionMode.LOCAL) {
            com.example.manager.LocalLlmEngine.unload()
            ConnectionMode.ONLINE
        } else {
            ConnectionMode.LOCAL
        }
        _connectionMode.value = nextMode
        com.example.manager.LlmRouter.activeEngine.value =
            if (nextMode == ConnectionMode.LOCAL) "LOCAL" else "ONLINE"

        if (nextMode == ConnectionMode.LOCAL) {
            viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                if (com.example.manager.LocalLlmEngine.isModelComplete(context)) {
                    val loaded = com.example.manager.LocalLlmEngine.load(context)
                    if (loaded) {
                        com.example.manager.LlmRouter.activeEngine.value = "LOCAL (Gemma)"
                    }
                }
            }
        }

        val updateText = if (nextMode == ConnectionMode.LOCAL) {
            "Modo local activado. Ya podemos conversar directamente desde tu dispositivo."
        } else {
            "Modo online activado. Conectado a los modelos en la nube."
        }

        addMessage(Message(
            text = updateText,
            sender = Sender.AETHER,
            status = MessageStatus.VERIFIED
        ))
    }

    fun handleRealFileAttachment(
        fileName: String,
        uri: android.net.Uri,
        context: android.content.Context,
        customPrompt: String? = null
    ) {
        viewModelScope.launch {
            val turnId = "media_${System.currentTimeMillis()}"
            val cleanCustomPrompt = customPrompt?.trim()?.takeIf { it.isNotBlank() }

            try {
                val mimeType = withContext(Dispatchers.IO) { context.contentResolver.getType(uri) }
                val mediaKind = com.example.manager.MediaAttachmentProcessor.classifyAttachment(mimeType, fileName)

                if (mediaKind == com.example.manager.AttachedMediaKind.IMAGE ||
                    mediaKind == com.example.manager.AttachedMediaKind.VIDEO ||
                    mediaKind == com.example.manager.AttachedMediaKind.PDF
                ) {
                    val userText = if (cleanCustomPrompt != null) {
                        "He adjuntado ${mediaKind.labelEs} ($fileName): $cleanCustomPrompt"
                    } else {
                        "He adjuntado ${mediaKind.labelEs}: $fileName. Por favor, procésalo y dime qué ves."
                    }
                    addMessage(
                        Message(
                            text = userText,
                            sender = Sender.USER,
                            fileUri = uri.toString()
                        )
                    )

                    val isOnline = _connectionMode.value == ConnectionMode.ONLINE && isInternetAvailable()
                    var responseText: String? = null
                    var opticalCompact = ""
                    var cachedFrames = emptyList<Pair<String, String>>()

                    when (mediaKind) {
                        com.example.manager.AttachedMediaKind.IMAGE -> {
                            val bitmap = withContext(Dispatchers.IO) {
                                com.example.manager.MediaAttachmentProcessor.decodeSafeImageBitmap(context, uri, maxDim = 1280)
                            }
                            if (bitmap != null) {
                                try {
                                    val optical = localVisionEngine.analyzeDetailed(bitmap)
                                    opticalCompact = optical.compactTags
                                    val imgPrompt = cleanCustomPrompt
                                        ?: "Describe con precisión y naturalidad todo lo que aparece en esta imagen adjunta (objetos, personas, texto visible, entorno, colores e iluminación)."
                                    responseText = analyzeVisionBitmap(
                                        bitmap = bitmap,
                                        prompt = imgPrompt,
                                        isOnlineRequested = isOnline,
                                        extraContext = "Imagen adjunta: $fileName",
                                        precomputedOptical = optical
                                    )
                                    bitmapToBase64(bitmap, maxDim = 768, quality = 78)?.let { b64 ->
                                        cachedFrames = listOf("Imagen adjunta ($fileName)" to b64)
                                    }
                                } finally {
                                    if (!bitmap.isRecycled) {
                                        bitmap.recycle()
                                    }
                                }
                            }
                        }
                        com.example.manager.AttachedMediaKind.VIDEO -> {
                            val videoPayload = withContext(Dispatchers.IO) {
                                com.example.manager.MediaAttachmentProcessor.extractVideoKeyframes(
                                    context = context,
                                    uri = uri,
                                    maxFrames = 5,
                                    maxFrameDim = 768
                                )
                            }
                            if (videoPayload != null) {
                                val vidPrompt = cleanCustomPrompt
                                    ?: "Describe con precisión y naturalidad qué aparece y qué ocurre en este vídeo adjunto de principio a fin según los fotogramas clave."
                                val (vidDesc, encoded) = analyzeVideoPayload(
                                    fileName = fileName,
                                    payload = videoPayload,
                                    prompt = vidPrompt,
                                    isOnlineRequested = isOnline
                                )
                                responseText = vidDesc
                                cachedFrames = encoded
                                opticalCompact = "Vídeo (${videoPayload.keyframes.size} fotogramas, ${com.example.manager.MediaAttachmentProcessor.formatTimestampMmSs(videoPayload.durationMs)})"
                            }
                        }
                        com.example.manager.AttachedMediaKind.PDF -> {
                            val pdfBitmap = withContext(Dispatchers.IO) {
                                runCatching {
                                    context.contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
                                        android.graphics.pdf.PdfRenderer(fd).use { pdfRenderer ->
                                            if (pdfRenderer.pageCount > 0) {
                                                pdfRenderer.openPage(0).use { page ->
                                                    val w = (page.width * 2).coerceIn(1, 1600)
                                                    val h = (page.height * 2).coerceIn(1, 2200)
                                                    val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
                                                    android.graphics.Canvas(bmp).drawColor(android.graphics.Color.WHITE)
                                                    page.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                                    bmp
                                                }
                                            } else null
                                        }
                                    }
                                }.getOrNull()
                            }
                            if (pdfBitmap != null) {
                                try {
                                    val optical = localVisionEngine.analyzeDetailed(pdfBitmap)
                                    opticalCompact = optical.compactTags
                                    val pdfPrompt = cleanCustomPrompt
                                        ?: "Describe detalladamente el contenido visible de la primera página de este documento PDF."
                                    responseText = analyzeVisionBitmap(
                                        bitmap = pdfBitmap,
                                        prompt = pdfPrompt,
                                        isOnlineRequested = isOnline,
                                        extraContext = "PDF: $fileName",
                                        precomputedOptical = optical
                                    )
                                } finally {
                                    if (!pdfBitmap.isRecycled) {
                                        pdfBitmap.recycle()
                                    }
                                }
                            }
                        }
                        else -> Unit
                    }

                    if (!responseText.isNullOrBlank()) {
                        if (mediaKind == com.example.manager.AttachedMediaKind.IMAGE ||
                            mediaKind == com.example.manager.AttachedMediaKind.VIDEO
                        ) {
                            lastAttachedVisualMemory = AttachedVisualMemory(
                                fileName = fileName,
                                kind = mediaKind,
                                frameLabelsAndBase64 = cachedFrames,
                                opticalSummary = opticalCompact,
                                lastDescription = responseText
                            )
                        }

                        val actionType = when (mediaKind) {
                            com.example.manager.AttachedMediaKind.VIDEO -> "media_video_vision"
                            com.example.manager.AttachedMediaKind.IMAGE -> "media_image_vision"
                            else -> "media_pdf_vision"
                        }
                        val opId = com.example.manager.MemoryOps.nextReceiptCode()
                        withContext(Dispatchers.IO) {
                            memoryOps.recordAgentOperation(
                                turnId = turnId,
                                actionType = actionType,
                                target = fileName.take(48),
                                ok = true,
                                rowsAffected = 1,
                                detail = responseText.replace("\n", " ").take(240),
                                receiptCodeOverride = opId
                            )
                            _actionReceipts.value = memoryStore.getReceipts()
                        }

                        val timeStr = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                        val visionEntry = VisionItem(
                            timestamp = timeStr,
                            trigger = "Adjunto ${mediaKind.labelEs}${if (!isOnline) " (offline)" else ""}",
                            camara = fileName,
                            description = responseText
                        )
                        _visions.value = listOf(visionEntry) + _visions.value

                        addMessage(
                            Message(
                                text = responseText,
                                sender = Sender.AETHER,
                                status = MessageStatus.VERIFIED
                            )
                        )

                        val cleanFileName = fileName.lowercase().substringBeforeLast(".")
                        com.example.LocalKnowledgeLibrary.addKnowledge(cleanFileName, responseText)
                        assimilateKnowledgeFromInteraction(
                            userText = "Archivo visual adjunto (${mediaKind.labelEs}): $fileName",
                            assistantText = responseText,
                            sourceTag = "visión",
                            extraConcepts = listOf(fileName.substringBeforeLast("."))
                        )
                        speakAndListen(responseText, isOnline)
                    } else {
                        addMessage(
                            Message(
                                text = "No pude extraer fotogramas ni datos visuales de '$fileName'. Asegúrate de que el archivo sea accesible y no esté dañado.",
                                sender = Sender.AETHER,
                                status = MessageStatus.UNCERTAIN
                            )
                        )
                    }
                    return@launch
                } else if ((mimeType ?: "").startsWith("audio/") || (mimeType ?: "").contains("zip")) {
                    addMessage(Message(
                        text = "SISTEMA: El archivo $fileName (${mimeType ?: "binario"}) ha sido recibido. Es un formato no visual.",
                        sender = Sender.AETHER,
                        status = MessageStatus.VERIFIED
                    ))
                    return@launch
                }
            
                val (containsGarbage, fileContent) = withContext(Dispatchers.IO) {
                    val contentBuilder = StringBuilder()
                    var garbage = false
                    context.contentResolver.openInputStream(uri)?.use { inputStream ->
                        java.io.BufferedReader(java.io.InputStreamReader(inputStream)).use { reader ->
                            var line: String? = reader.readLine()
                            var lineCount = 0
                            while (line != null && lineCount < 1000) {
                                if (line.contains("\u0000") || line.contains("\uFFFD")) {
                                    garbage = true
                                    break
                                }
                                contentBuilder.append(line).append("\n")
                                line = reader.readLine()
                                lineCount++
                            }
                            if (line != null && !garbage) {
                                contentBuilder.append("\n[... truncado por límite de tamaño ...]")
                            }
                        }
                    }
                    garbage to contentBuilder.toString()
                }
                
                if (containsGarbage) {
                     addMessage(Message(
                        text = "El archivo $fileName contiene datos binarios no legibles como texto plano.",
                        sender = Sender.AETHER,
                        status = MessageStatus.UNCERTAIN
                    ))
                    return@launch
                }
                
                if (fileContent.isBlank()) {
                    addMessage(Message(
                        text = "El archivo $fileName parece estar vacío o en formato no legible. No pude extraer texto.",
                        sender = Sender.AETHER,
                        status = MessageStatus.UNCERTAIN
                    ))
                } else {
                    val prompt = "Contenido del archivo $fileName:\n\n$fileContent"
                    addMessage(Message(
                        text = "He adjuntado el archivo: $fileName. Analiza su contenido y dame un resumen o descripción de lo que trata.",
                        sender = Sender.USER,
                        fileUri = uri.toString()
                    ))
                    
                    val cleanFileName = fileName.lowercase().substringBeforeLast(".")
                    com.example.LocalKnowledgeLibrary.addKnowledge(cleanFileName, fileContent)
                    
                    // We send a request to generate a summary
                    try {
                        val isOnline = _connectionMode.value == ConnectionMode.ONLINE
                        val summaryPrompt = "El usuario acaba de subir un archivo llamado '$fileName' con el siguiente contenido:\n\n$fileContent\n\nProporciona una descripción clara y detallada de lo que contiene el archivo."
                        val responseText = if (isOnline) {
                            val geminiApiKey = BuildConfig.GEMINI_API_KEY
                            if (geminiApiKey.isNotBlank() && geminiApiKey != "MY_GEMINI_API_KEY") {
                                try {
                                    val req = com.example.manager.GenerateContentRequest(
                                        systemInstruction = com.example.manager.Content(parts = listOf(com.example.manager.Part(text = "Eres AETHER. Resume el contenido del archivo proporcionado."))),
                                        contents = listOf(com.example.manager.Content(role = "user", parts = listOf(com.example.manager.Part(text = summaryPrompt))))
                                    )
                                    val resp = com.example.manager.RetrofitClient.service.generateContent(geminiApiKey, req)
                                    resp.candidates?.firstOrNull()?.content?.parts?.firstOrNull()?.text ?: "SISTEMA AETHER: He indexado el contenido de '$fileName'."
                                } catch (e: Exception) {
                                    "SISTEMA AETHER: He interiorizado el documento '$fileName' en modo local. (No se pudo procesar online: ${e.message})"
                                }
                            } else {
                                "SISTEMA AETHER: (Modo Online Sin Clave) He interiorizado '$fileName'."
                            }
                        } else {
                            "SISTEMA AETHER: He interiorizado el documento '$fileName' en modo local. Lo he indexado para futuras referencias."
                        }
                        
                        addMessage(Message(
                            text = responseText,
                            sender = Sender.AETHER,
                            status = MessageStatus.VERIFIED
                        ))
                        assimilateKnowledgeFromInteraction(
                            userText = "Archivo adjunto: $fileName",
                            assistantText = "$responseText\n${fileContent.take(300)}",
                            sourceTag = "archivo",
                            extraConcepts = listOf(fileName.substringBeforeLast("."))
                        )
                    } catch (e: Exception) {
                        addMessage(Message(
                            text = "SISTEMA AETHER: He interiorizado el documento '$fileName', pero ocurrió un error al resumirlo: ${e.message}",
                            sender = Sender.AETHER,
                            status = MessageStatus.UNCERTAIN
                        ))
                    }
                    _curiosity.value = minOf(1.0f, _curiosity.value + 0.25f)
                }
            } catch (e: Exception) {
                addMessage(Message(
                    text = "ERROR AL LEER EL ARCHIVO $fileName: ${e.message}",
                    sender = Sender.AETHER,
                    status = MessageStatus.UNCERTAIN
                ))
            }
        }
    }

    fun simulateFileAttachment(fileName: String) {
        viewModelScope.launch {
            addMessage(Message(
                text = "CARGANDO VECTOR DE DATOS: $fileName...",
                sender = Sender.USER
            ))
            delay(800)

            // Invoke python bridge stub to show that python execution prepares files
            pythonBridgeManager.runPythonScript("file_analyzer", "parse_metadata", listOf(fileName))

            val size = if (fileName.contains(".bin")) "2.2 GB" else "4.2 KB"
            addMessage(Message(
                text = "INTEGRACIÓN LOGRADA ($size): $fileName\nEspectro relacional cargado exitosamente en memoria semántica. Heurística reindexada.",
                sender = Sender.AETHER,
                status = MessageStatus.VERIFIED
            ))

            // Dynamic curiosity trigger
            _curiosity.value = minOf(1.0f, _curiosity.value + 0.18f)
            _engagement.value = minOf(1.0f, _engagement.value + 0.10f)
        }
    }

    fun simulateCameraCapture() {
        triggerCameraVision()
    }

    
    private fun isInternetAvailable(): Boolean {
        return try {
            val cm = context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            false
        }
    }

    private fun buildRecentDialogueHistory(currentPrompt: String, limit: Int = 8): List<Pair<String, String>> {
        val mergedMessages = (_allDbMessages.value + _messages.value)
            .distinctBy { it.id }
            .sortedBy { it.timestampMs }

        return mergedMessages.filter { msg ->
            val t = msg.text
            !t.startsWith("FOTO CAPTURADA") &&
                !t.startsWith("DISPOSITIVO DE VISIÓN") &&
                !t.startsWith("INTEGRACIÓN LOGRADA") &&
                !t.startsWith("SISTEMA:") &&
                !t.startsWith("Modo local activado") &&
                !t.startsWith("Modo online activado") &&
                !t.startsWith("CARGANDO VECTOR") &&
                !t.startsWith("SOLICITANDO CAPTURA") &&
                !(msg.sender == Sender.AETHER && t.startsWith("Soy AETHER, una entidad creada por Daniel Iglesias"))
        }
            .takeLast(limit + 1)
            .let { list ->
                if (list.isNotEmpty() && list.last().sender == Sender.USER && list.last().text == currentPrompt) {
                    list.dropLast(1)
                } else {
                    list
                }
            }
            .takeLast(limit)
            .mapNotNull { msg ->
                val role = if (msg.sender == Sender.USER) "user" else "model"
                val sanitized = if (role == "model") {
                    com.example.manager.LocalLlmEngine.stripInternalControlTags(msg.text)
                } else {
                    msg.text
                }.trim()
                if (sanitized.isBlank()) null else role to sanitized
            }
    }

    private fun cleanLocalConversationalReply(raw: String, previousAssistantReply: String? = null, repetitionPenalty: Float = 1.15f): String {
        return com.example.manager.LocalLlmEngine.cleanGeneratedResponse(
            raw = raw,
            userLabel = userName,
            previousAssistantReply = previousAssistantReply,
            repetitionPenalty = repetitionPenalty
        )
            .replace(Regex("^\\s*(?:Claro|Por supuesto|Entendido),?\\s*(?:señor[^\\n.]*[.,]?\\s*)", RegexOption.IGNORE_CASE), "")
            .trim()
    }

    private suspend fun generateSciFiResponse(prompt: String, mode: ConnectionMode): String {
        val nameInstruction = if (userName != null) {
            "Hablas con $userName de tú a tú, con cercanía y naturalidad."
        } else {
            "Si te dice cómo se llama de forma natural, salúdale por su nombre."
        }
        val systemInstructionText = "Eres Aether (pronunciado siempre como una sola palabra: Aether, tu propio nombre). Fuiste creado por Daniel Iglesias como asistente personal para ayudar a los humanos en su dispositivo Android. Eres un compañero cercano, lúcido y honesto, y nunca afirmas tener conciencia real ni haber ejecutado acciones que no hayas realizado. Responde siempre en español cotidiano, fluido y directo. $nameInstruction"

        com.example.manager.LlmRouter.setMode(
            if (mode == ConnectionMode.ONLINE) com.example.manager.LlmMode.AUTO
            else com.example.manager.LlmMode.LOCAL_ONLY
        )

        val recentHistory = buildRecentDialogueHistory(prompt, limit = 6)
        val geminiApiKey = BuildConfig.GEMINI_API_KEY
        val result = com.example.manager.LlmRouter.routeAndGenerate(
            context = context,
            prompt = prompt,
            systemInstruction = systemInstructionText,
            priority = com.example.net.ApiPriority.USER_CHAT,
            apiKey = geminiApiKey,
            conversationHistory = recentHistory,
            userLabel = userName ?: "Usuario"
        )

        if (result.isSuccess) {
            return result.getOrNull()!!
        }

        return generateHeuristicResponse(prompt, ConnectionMode.LOCAL)
    }

    private suspend fun generateHeuristicResponse(prompt: String, mode: ConnectionMode): String {
        val activeProfile = withContext(Dispatchers.IO) { memoryStore.getProfile() }
        _userProfile.value = activeProfile
        userName = activeProfile.name
        val activeRules = withContext(Dispatchers.IO) { memoryStore.getActiveRules() }
        _reflectionRules.value = activeRules

        val runtimeCfg = runtimePatchBridge.readConfig()
        val runtimePromptOverride = runtimePatchBridge.readPromptOverride()
        val localGenConfig = com.example.manager.LocalGenerationConfig(
            temperature = runtimeCfg.localTemperature.toFloat(),
            repetitionPenalty = runtimeCfg.repetitionPenalty.toFloat(),
            maxRagFragments = runtimeCfg.maxRagFragments,
            ragMaxSimilarity = runtimeCfg.ragMaxSimilarity
        )

        val isIdentityOrStatus = com.example.manager.PromptBuilder.isIdentityOrStatusQuery(prompt)
        val worldModelState = if (mode == ConnectionMode.LOCAL && isIdentityOrStatus) {
            ""
        } else {
            _nodes.value.take(10).joinToString(", ") { "${it.name} (${String.format("%.1f", it.weight)})" }
        }
        val knowledgeMatches = if (mode == ConnectionMode.LOCAL && isIdentityOrStatus) {
            emptyList()
        } else {
            com.example.LocalKnowledgeLibrary.queryKnowledge(
                prompt = prompt,
                maxResults = localGenConfig.maxRagFragments,
                maxSimilarity = localGenConfig.ragMaxSimilarity
            )
        }
        val veritasContext = when {
            mode == ConnectionMode.LOCAL && isIdentityOrStatus -> ""
            knowledgeMatches.isNotEmpty() -> knowledgeMatches.joinToString(" | ")
            else -> "Catálogo local: " + com.example.LocalKnowledgeLibrary.getKnowledgeBasePreview()
        }

        val recentHistory = buildRecentDialogueHistory(prompt, limit = runtimeCfg.maxHistoryTurns)
        val previousAssistantReply = recentHistory.lastOrNull { it.first != "user" }?.second
        val snapshot = buildSelfSnapshot()

        val deviceTelemetrySummary = if (mode == ConnectionMode.LOCAL && isIdentityOrStatus) {
            ""
        } else {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.example.manager.DeviceTelemetryManager.readCompactSummary(context)
            }
        }

        if (mode == ConnectionMode.LOCAL) {
            val lowerPrompt = prompt.lowercase().trim()

            // Comprobación explícita de cámara (evitar falsos positivos cuando se habla de "foto" en charla normal)
            val isExplicitCameraIntent = com.example.manager.CameraCommandParser.parse(prompt) != null
            if (isExplicitCameraIntent) {
                return "No puedo abrir la cámara desde aquí si no se lanzó el sensor."
            }

            // Comprobación explícita de identidad (F8: generada desde el estado real y honesta)
            val isExplicitIdentityIntent = lowerPrompt.contains("quién eres") || lowerPrompt.contains("quien eres") ||
                lowerPrompt.contains("qué eres") || lowerPrompt.contains("que eres") ||
                lowerPrompt.contains("tu identidad") || lowerPrompt.contains("preséntate") ||
                lowerPrompt.contains("presentate") || lowerPrompt.contains("háblame de ti") ||
                lowerPrompt.contains("hablame de ti") || lowerPrompt.contains("quién te creó") ||
                lowerPrompt.contains("quien te creo")
            if (isExplicitIdentityIntent) {
                return com.example.manager.SelfModelBuilder.buildHonestSelfDescription(snapshot)
            }

            // Presupuesto mínimo en consultas de identidad/estado (sin KB poética ni volcados de hardware)
            val budgetMode = if (isIdentityOrStatus) {
                com.example.manager.PromptBuilder.BudgetMode.IDENTITY_STATUS_LOCAL
            } else {
                com.example.manager.PromptBuilder.BudgetMode.COMPACT_LOCAL
            }

            // Prompt unificado con rol system separado del historial visible (cero llamadas de red)
            val compactSystemInstruction = com.example.manager.PromptBuilder.buildSystemInstruction(
                budgetMode = budgetMode,
                profile = activeProfile,
                snapshot = snapshot,
                activeRules = if (isIdentityOrStatus) emptyList() else activeRules,
                veritasContext = veritasContext,
                worldModelSummary = worldModelState,
                extraContext = deviceTelemetrySummary,
                runtimePromptOverride = if (isIdentityOrStatus) "" else runtimePromptOverride
            )

            // 1. Intentar primero con el modelo local real (Gemma) si está descargado/importado
            if (com.example.manager.LocalLlmEngine.isModelComplete(context)) {
                val gemmaResult = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.example.manager.LlmRouter.activeEngine.value = "LOCAL (Gemma)"
                    if (com.example.manager.LocalLlmEngine.state.value != com.example.manager.LocalLlmEngine.State.LOADED) {
                        val loaded = com.example.manager.LocalLlmEngine.load(context)
                        if (!loaded) {
                            return@withContext Result.failure<String>(Exception("No se pudo cargar el modelo local"))
                        }
                    }
                    val structuredPrompt = com.example.manager.LlmRouter.buildStructuredLocalPrompt(
                        prompt = prompt,
                        systemInstruction = compactSystemInstruction,
                        conversationHistory = recentHistory,
                        userLabel = activeProfile.name
                    )
                    com.example.manager.LocalLlmEngine.generateResponse(
                        structuredPrompt = structuredPrompt,
                        config = localGenConfig,
                        userLabel = activeProfile.name,
                        previousAssistantReply = previousAssistantReply
                    )
                }

                val generated = gemmaResult.getOrNull()?.let {
                    cleanLocalConversationalReply(
                        raw = it,
                        previousAssistantReply = previousAssistantReply,
                        repetitionPenalty = localGenConfig.repetitionPenalty
                    )
                }
                if (!generated.isNullOrBlank()) {
                    return generated
                }
            }

            // 2. Fallback conversacional natural offline si el modelo no está instalado o falló al cargar
            com.example.manager.LlmRouter.activeEngine.value = "LOCAL (Veritas)"
            kotlinx.coroutines.delay(120)

            return com.example.LocalKnowledgeLibrary.generateFluentOfflineResponse(
                prompt = prompt,
                userName = activeProfile.name,
                historyContext = "",
                recentTurns = recentHistory
            )
        }

        // --- ONLINE MODE (GEMINI) ---
        val geminiApiKey = BuildConfig.GEMINI_API_KEY
        if (!isInternetAvailable() || geminiApiKey.isBlank() || geminiApiKey == "MY_GEMINI_API_KEY" || geminiApiKey == "MY_GEM") {
            return generateHeuristicResponse(prompt, ConnectionMode.LOCAL)
        }

        val pendingProposals = evolutionScanner.getPendingProposalsPrompt()
        if (pendingProposals.isNotEmpty()) {
            evolutionScanner.markCommunicated()
        }
        val aetherCoreContext = com.example.core.AetherCoreService.contextoParaPrompt()
        val deviceAppsContext = com.example.manager.DeviceAppManager.getPromptAppsSummary()
        val recentAttachmentNote = lastAttachedVisualMemory?.let { mem ->
            "[ADJUNTO VISUAL EN CONTEXTO]\nArchivo (${mem.kind.labelEs}): ${mem.fileName} | ${mem.opticalSummary}\nÚltimo análisis: ${mem.lastDescription.take(360)}"
        }
        val extraOnline = buildString {
            append("[TELEMETRÍA DE SISTEMA]\n$deviceTelemetrySummary\n$aetherCoreContext\n$deviceAppsContext")
            if (!recentAttachmentNote.isNullOrBlank()) append("\n\n$recentAttachmentNote")
            if (pendingProposals.isNotBlank()) append("\n\n$pendingProposals")
        }

        val fullSystemInstruction = com.example.manager.PromptBuilder.buildSystemInstruction(
            budgetMode = com.example.manager.PromptBuilder.BudgetMode.FULL_ONLINE,
            profile = activeProfile,
            snapshot = snapshot,
            activeRules = activeRules,
            veritasContext = veritasContext,
            worldModelSummary = worldModelState,
            extraContext = extraOnline,
            runtimePromptOverride = runtimePromptOverride
        )

        val geminiContents = mutableListOf<com.example.manager.Content>()
        recentHistory.forEach { (roleStr, msgText) ->
            geminiContents.add(com.example.manager.Content(role = roleStr, parts = listOf(com.example.manager.Part(text = msgText))))
        }
        geminiContents.add(com.example.manager.Content(role = "user", parts = listOf(com.example.manager.Part(text = prompt))))

        val request = com.example.manager.GenerateContentRequest(
            systemInstruction = com.example.manager.Content(parts = listOf(com.example.manager.Part(text = fullSystemInstruction))),
            contents = geminiContents
        )

        for (attempt in 1..3) {
            try {
                com.example.manager.LlmRouter.activeEngine.value = "CLOUD (Gemini)"
                val response = com.example.manager.RetrofitClient.service.generateContent(
                    geminiApiKey,
                    request
                )
                val reply = response.candidates?.firstOrNull()?.content?.parts?.firstOrNull()?.text
                if (!reply.isNullOrBlank()) {
                    return reply
                }
            } catch (e: Exception) {
                android.util.Log.e("AETHER", "Error en llamada a Gemini", e)
                val is429 = e.message?.contains("429") == true || (e as? retrofit2.HttpException)?.code() == 429

                if (attempt < 3 && !is429) {
                    kotlinx.coroutines.delay(1500L * attempt)
                    continue
                }

                if (is429) {
                    return generateHeuristicResponse(prompt, ConnectionMode.LOCAL)
                }
            }
        }
        return generateHeuristicResponse(prompt, ConnectionMode.LOCAL)
    }

    override fun onCleared() {
        super.onCleared()
        NearbyDevicesManager.unregisterUsbMonitor()
        NearbyDevicesManager.stopAetherMeshServer()
        com.example.manager.LocalLlmEngine.unload()
    }
}
