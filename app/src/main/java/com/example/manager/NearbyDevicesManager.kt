package com.example.manager

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.media.AudioManager
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pManager
import android.os.BatteryManager
import android.os.Build
import android.os.Looper
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

enum class NearbyDeviceCategory(val label: String) {
    PHONE("Teléfonos"),
    PRINTER("Impresoras"),
    TV("TV y Pantalla"),
    WATCH("Relojes"),
    AUDIO("Audio"),
    COMPUTER("Equipos"),
    STORAGE("Memorias USB"),
    IOT("IoT / Red")
}

enum class NearbyTransport(val label: String) {
    WIFI_MDNS("Wi-Fi mDNS"),
    WIFI_SSDP("Wi-Fi UPnP/SSDP"),
    WIFI_DIRECT("Wi-Fi Direct"),
    BLUETOOTH_CLASSIC("Bluetooth"),
    BLUETOOTH_BLE("Bluetooth LE"),
    AETHER_MESH("Aether Wi-Fi"),
    USB("USB / Mini-USB")
}

enum class NearbyConnectionState(val label: String) {
    DISCOVERED("Detectado"),
    CONNECTING("Conectando"),
    CONNECTED("Conectado"),
    UNREACHABLE("No accesible"),
    ERROR("Error")
}

enum class DeviceControlAction(val label: String) {
    CONNECT("Conectar"),
    DISCONNECT("Desconectar"),
    PING_TEST("Comprobar enlace"),
    PRINT_TEXT("Imprimir directo (Wi-Fi)"),
    PRINT_SYSTEM_SPOOLER("Imprimir con Android"),
    TV_PLAY("Reproducir"),
    TV_PAUSE("Pausar"),
    TV_STOP("Detener"),
    TV_VOL_UP("Subir volumen"),
    TV_VOL_DOWN("Bajar volumen"),
    TV_MUTE("Silenciar"),
    TV_HOME("Inicio TV"),
    TV_POWER("Encender / Apagar"),
    CAST_SETTINGS("Enviar pantalla (Cast)"),
    BLE_READ_BATTERY("Leer batería BLE"),
    BLE_FIND_VIBRATE("Localizar / Vibrar"),
    SEND_TEXT_MESSAGE("Enviar mensaje"),
    SHARE_NEARBY("Compartir (Nearby)"),
    WAKE_ON_LAN("Wake-on-LAN"),
    OPEN_WEB_PANEL("Abrir panel web"),
    USB_OPEN_STORAGE("Explorar memoria USB"),
    USB_REQUEST_PERMISSION("Autorizar enlace USB"),
    USB_SETTINGS("Ajustes modo USB")
}

data class NearbyDevice(
    val id: String,
    val name: String,
    val category: NearbyDeviceCategory,
    val transport: NearbyTransport,
    val host: String = "",
    val port: Int = 0,
    val macAddress: String = "",
    val serviceType: String = "",
    val rssi: Int? = null,
    val isPaired: Boolean = false,
    val connectionState: NearbyConnectionState = NearbyConnectionState.DISCOVERED,
    val manufacturer: String = "",
    val model: String = "",
    val batteryPercent: Int? = null,
    val controlUrl: String = "",
    val renderingControlUrl: String = "",
    val capabilities: List<DeviceControlAction> = emptyList(),
    val lastActionStatus: String = "",
    val ports: List<Int> = emptyList(),
    val services: List<String> = emptyList(),
    val usbDeviceName: String = "",
    val usbVendorId: Int? = null,
    val usbProductId: Int? = null,
    val usbFunctionMode: String = ""
)

data class DeviceCommandOutcome(
    val success: Boolean,
    val message: String,
    val updatedDevice: NearbyDevice? = null
)

object NearbyDevicesManager {

    private const val TAG = "AETHER_NearbyDevices"
    const val AETHER_P2P_PORT = 8765
    const val ACTION_USB_PERMISSION = "com.daniiglesias.aether.app.USB_PERMISSION"
    private const val ACTION_USB_STATE = "android.hardware.usb.action.USB_STATE"
    private const val USB_HOST_PC_ID = "usb_host_pc"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .build()

    private val discoveredMap = ConcurrentHashMap<String, NearbyDevice>()
    private val activeGatts = ConcurrentHashMap<String, BluetoothGatt>()
    private val activeUsbConnections = ConcurrentHashMap<String, UsbDeviceConnection>()

    private val _devices = MutableStateFlow<List<NearbyDevice>>(emptyList())
    val devices: StateFlow<List<NearbyDevice>> = _devices.asStateFlow()

    private val _incomingMeshMessages = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 16)
    val incomingMeshMessages: SharedFlow<Pair<String, String>> = _incomingMeshMessages.asSharedFlow()

    private val _usbStatusEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val usbStatusEvents: SharedFlow<String> = _usbStatusEvents.asSharedFlow()

    private val _isP2pServerRunning = MutableStateFlow(false)
    val isP2pServerRunning: StateFlow<Boolean> = _isP2pServerRunning.asStateFlow()

    private var serverSocket: ServerSocket? = null
    private var registeredNsdListener: NsdManager.RegistrationListener? = null
    private var registeredNsdManager: NsdManager? = null
    private var usbReceiver: BroadcastReceiver? = null
    private var usbMonitorContext: Context? = null

    private val BATTERY_SERVICE_UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
    private val BATTERY_LEVEL_CHAR_UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
    private val IMMEDIATE_ALERT_SERVICE_UUID = UUID.fromString("00001802-0000-1000-8000-00805f9b34fb")
    private val ALERT_LEVEL_CHAR_UUID = UUID.fromString("00002a06-0000-1000-8000-00805f9b34fb")

    fun requiredPermissions(): Array<String> {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms.add(Manifest.permission.BLUETOOTH_SCAN)
            perms.add(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            perms.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return perms.toTypedArray()
    }

    fun hasBluetoothConnectPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun hasBluetoothScanPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasWifiNearbyPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasAnyNearbyPermission(context: Context): Boolean {
        return hasBluetoothConnectPermission(context) ||
            hasBluetoothScanPermission(context) ||
            hasWifiNearbyPermission(context)
    }

    fun isWifiEnabled(context: Context): Boolean {
        val wifiMgr = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        return wifiMgr?.isWifiEnabled == true
    }

    fun isBluetoothEnabled(context: Context): Boolean {
        val btMgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return btMgr?.adapter?.isEnabled == true
    }

    fun canonicalHostKey(device: NearbyDevice): String {
        if (device.transport == NearbyTransport.USB && device.host.isBlank()) {
            return device.id
        }
        val normHost = device.host.trim().lowercase().removeSuffix(".local")
        if (normHost.isNotBlank()) return "host_$normHost"
        val normMac = device.macAddress.trim().lowercase().replace("-", ":")
        if (normMac.isNotBlank()) return "mac_$normMac"
        return device.id
    }

    private fun mergeTwoDevices(existing: NearbyDevice, incoming: NearbyDevice): NearbyDevice {
        val key = canonicalHostKey(incoming)
        val mergedPorts = (existing.ports + incoming.ports + listOf(existing.port, incoming.port))
            .filter { it > 0 }
            .distinct()
            .sorted()
        val mergedServices = (existing.services + incoming.services + listOf(existing.serviceType, incoming.serviceType))
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()

        val nextState = when {
            incoming.connectionState == NearbyConnectionState.UNREACHABLE ||
                existing.connectionState == NearbyConnectionState.UNREACHABLE && incoming.connectionState == NearbyConnectionState.DISCOVERED ->
                NearbyConnectionState.UNREACHABLE
            existing.connectionState == NearbyConnectionState.CONNECTED && incoming.connectionState != NearbyConnectionState.UNREACHABLE ->
                NearbyConnectionState.CONNECTED
            else -> incoming.connectionState
        }

        val preferredCategory = if (incoming.category != NearbyDeviceCategory.IOT) incoming.category else existing.category
        val preferredName = when {
            existing.name.contains("host_", ignoreCase = true) -> incoming.name
            incoming.name.length > existing.name.length && !incoming.name.startsWith("Dispositivo ") -> incoming.name
            else -> existing.name.ifBlank { incoming.name }
        }

        return existing.copy(
            id = key,
            name = preferredName,
            category = preferredCategory,
            port = if (existing.port > 0) existing.port else incoming.port,
            ports = mergedPorts,
            services = mergedServices,
            serviceType = mergedServices.joinToString(", ").ifBlank { incoming.serviceType },
            macAddress = incoming.macAddress.ifBlank { existing.macAddress },
            connectionState = nextState,
            isPaired = existing.isPaired || incoming.isPaired,
            rssi = incoming.rssi ?: existing.rssi,
            batteryPercent = incoming.batteryPercent ?: existing.batteryPercent,
            controlUrl = incoming.controlUrl.ifBlank { existing.controlUrl },
            renderingControlUrl = incoming.renderingControlUrl.ifBlank { existing.renderingControlUrl },
            manufacturer = incoming.manufacturer.ifBlank { existing.manufacturer },
            model = incoming.model.ifBlank { existing.model },
            capabilities = (existing.capabilities + incoming.capabilities).distinct(),
            lastActionStatus = incoming.lastActionStatus.ifBlank { existing.lastActionStatus },
            usbDeviceName = incoming.usbDeviceName.ifBlank { existing.usbDeviceName },
            usbVendorId = incoming.usbVendorId ?: existing.usbVendorId,
            usbProductId = incoming.usbProductId ?: existing.usbProductId,
            usbFunctionMode = incoming.usbFunctionMode.ifBlank { existing.usbFunctionMode }
        )
    }

    /**
     * Deduplica dispositivos que comparten host IP / hostname / MAC, agrupando todos sus puertos y servicios.
     */
    fun deduplicateByHost(devices: List<NearbyDevice>): List<NearbyDevice> {
        val grouped = LinkedHashMap<String, NearbyDevice>()
        for (raw in devices) {
            val key = canonicalHostKey(raw)
            val normalizedIncoming = raw.copy(
                id = key,
                ports = (raw.ports + listOfNotNull(raw.port.takeIf { it > 0 })).distinct().sorted(),
                services = (raw.services + listOfNotNull(raw.serviceType.takeIf { it.isNotBlank() })).distinct()
            )
            val existing = grouped[key]
            grouped[key] = if (existing != null) mergeTwoDevices(existing, normalizedIncoming) else normalizedIncoming
        }
        return grouped.values.toList()
    }

    private fun publishDevices() {
        val sorted = deduplicateByHost(discoveredMap.values.toList()).sortedWith(
            compareByDescending<NearbyDevice> { it.connectionState == NearbyConnectionState.CONNECTED }
                .thenBy { it.connectionState == NearbyConnectionState.UNREACHABLE }
                .thenByDescending { it.isPaired }
                .thenBy { it.category.ordinal }
                .thenBy { it.name.lowercase() }
        )
        _devices.value = sorted
    }

    private fun upsertDevice(device: NearbyDevice) {
        val key = canonicalHostKey(device)
        val normalizedIncoming = device.copy(
            id = key,
            ports = (device.ports + listOfNotNull(device.port.takeIf { it > 0 })).distinct().sorted(),
            services = (device.services + listOfNotNull(device.serviceType.takeIf { it.isNotBlank() })).distinct()
        )
        val existing = discoveredMap[key]
        val merged = if (existing != null) mergeTwoDevices(existing, normalizedIncoming) else normalizedIncoming
        discoveredMap[key] = merged
        publishDevices()
    }

    suspend fun scanAllNearbyDevices(context: Context): List<NearbyDevice> = withContext(Dispatchers.IO) {
        // 0. Instant USB / Mini-USB Host, Storage & PC/Mac link detection
        scanUsbDevices(context, autoConnect = true)

        // 1. Paired Bluetooth devices (instant)
        if (hasBluetoothConnectPermission(context)) {
            scanBondedBluetoothDevices(context)
        }

        // 2. Concurrent discovery across Wi-Fi SSDP, mDNS/NSD, Wi-Fi Direct, and BLE
        val jobs = listOf(
            scope.launch { discoverSsdpDevices(context, timeoutMs = 2600L) },
            scope.launch { discoverMdnsServices(context, durationMs = 3200L) },
            scope.launch {
                if (hasWifiNearbyPermission(context)) {
                    discoverWifiDirectPeers(context)
                }
            },
            scope.launch {
                if (hasBluetoothScanPermission(context)) {
                    scanBleDevices(context, durationMs = 4000L)
                }
            }
        )

        jobs.forEach { it.join() }
        publishDevices()
        _devices.value
    }

    fun hasUsbHostSupport(context: Context): Boolean {
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST)
    }

    fun isUsbCablePluggedToHost(context: Context): Boolean {
        val usbIntent = try {
            context.registerReceiver(null, IntentFilter(ACTION_USB_STATE))
        } catch (_: Exception) {
            null
        }
        val usbConnected = usbIntent?.getBooleanExtra("connected", false) == true ||
            usbIntent?.getBooleanExtra("host_connected", false) == true
        if (usbConnected) return true

        val batteryIntent = try {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        } catch (_: Exception) {
            null
        }
        val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        return plugged == BatteryManager.BATTERY_PLUGGED_USB
    }

    /**
     * Clasifica hardware USB real por clase de interfaz, VID y descriptores para Mac, Windows, móviles y memorias USB.
     */
    fun classifyUsbHardware(
        vendorId: Int,
        productId: Int,
        interfaceClasses: List<Int>,
        manufacturer: String = "",
        productName: String = ""
    ): Pair<NearbyDeviceCategory, String> {
        val meta = "$manufacturer $productName".lowercase()
        val hasMassStorage = interfaceClasses.contains(UsbConstants.USB_CLASS_MASS_STORAGE)
        val hasPrinter = interfaceClasses.contains(UsbConstants.USB_CLASS_PRINTER)
        val hasAudio = interfaceClasses.contains(UsbConstants.USB_CLASS_AUDIO)
        val hasStillImage = interfaceClasses.contains(UsbConstants.USB_CLASS_STILL_IMAGE)
        val hasCommOrCdc = interfaceClasses.contains(UsbConstants.USB_CLASS_COMM) ||
            interfaceClasses.contains(UsbConstants.USB_CLASS_CDC_DATA)

        return when {
            hasMassStorage ||
                meta.contains("flash") || meta.contains("sandisk") || meta.contains("kingston") ||
                meta.contains("pendrive") || meta.contains("mass storage") || meta.contains("disk") ||
                meta.contains("ssd") || meta.contains("nvme") || meta.contains("card reader") ||
                vendorId in setOf(0x0781, 0x0951, 0x090C, 0x058F, 0x8564, 0x13FE, 0x0930) ->
                NearbyDeviceCategory.STORAGE to "Memoria USB / Almacenamiento"

            meta.contains("mac") || meta.contains("imac") || meta.contains("macbook") ||
                meta.contains("windows") || meta.contains("surface") || meta.contains("pc") ||
                meta.contains("ethernet") || meta.contains("rndis") || meta.contains("ncm") ->
                NearbyDeviceCategory.COMPUTER to "Equipo Mac / Windows por USB"

            vendorId == 0x05AC -> {
                if (meta.contains("iphone") || meta.contains("ipad") || hasStillImage || hasCommOrCdc) {
                    NearbyDeviceCategory.PHONE to "Dispositivo Apple (iPhone / iPad USB)"
                } else {
                    NearbyDeviceCategory.COMPUTER to "Apple Mac / Accesorio USB"
                }
            }

            vendorId == 0x045E ->
                NearbyDeviceCategory.COMPUTER to "Equipo Microsoft / Windows USB"

            vendorId in setOf(0x04E8, 0x18D1, 0x2717, 0x22D9, 0x12D1, 0x2A70, 0x0BB4, 0x1004, 0x0FCE) ||
                hasStillImage || meta.contains("android") || meta.contains("galaxy") ||
                meta.contains("pixel") || meta.contains("xiaomi") || meta.contains("mtp") ||
                meta.contains("adb") ->
                NearbyDeviceCategory.PHONE to "Dispositivo móvil USB / OTG"

            hasPrinter ->
                NearbyDeviceCategory.PRINTER to "Impresora USB"

            hasAudio ->
                NearbyDeviceCategory.AUDIO to "Audio / DAC USB"

            else ->
                NearbyDeviceCategory.IOT to "Periférico USB / Mini-USB (${String.format("0x%04X:0x%04X", vendorId, productId)})"
        }
    }

    private fun detectUsbNetworkPeerIp(): Pair<String, String>? {
        return try {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return null
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                val name = iface.name.lowercase()
                if (!iface.isUp || iface.isLoopback) continue
                if (name.startsWith("usb") || name.startsWith("rndis") || name.startsWith("ncm") || name.startsWith("eth")) {
                    val addr = iface.inetAddresses.toList()
                        .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                    if (addr != null) {
                        val ip = addr.hostAddress ?: continue
                        val parts = ip.split(".")
                        val peerGuess = if (parts.size == 4) "${parts[0]}.${parts[1]}.${parts[2]}.1" else ip
                        return iface.name to peerGuess
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun buildUsbPermissionIntent(context: Context, deviceId: String): PendingIntent {
        val intent = Intent(ACTION_USB_PERMISSION).apply {
            setPackage(context.packageName)
            putExtra("usb_target_id", deviceId)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        return PendingIntent.getBroadcast(
            context.applicationContext,
            deviceId.hashCode(),
            intent,
            flags
        )
    }

    private fun openUsbHostDeviceInternal(
        usbManager: UsbManager,
        usbDev: UsbDevice,
        deviceId: String
    ): Pair<Boolean, String> {
        return try {
            val existing = activeUsbConnections[deviceId]
            val conn = existing ?: usbManager.openDevice(usbDev)
                ?: return false to "Android no pudo abrir el enlace USB con ${usbDev.productName ?: usbDev.deviceName}."
            activeUsbConnections[deviceId] = conn
            if (usbDev.interfaceCount > 0) {
                try {
                    conn.claimInterface(usbDev.getInterface(0), true)
                } catch (_: Exception) {
                }
            }
            val serial = try {
                conn.serial?.takeIf { it.isNotBlank() }
            } catch (_: SecurityException) {
                null
            }
            val vidPid = String.format("VID %04X · PID %04X", usbDev.vendorId, usbDev.productId)
            val serialNote = if (serial != null) " · Serie: $serial" else ""
            true to "Enlace USB activo ($vidPid · ${usbDev.interfaceCount} interfaz/ces$serialNote)."
        } catch (e: Exception) {
            false to "Error abriendo enlace USB: ${e.message}"
        }
    }

    fun scanUsbDevices(
        context: Context,
        autoConnect: Boolean = false,
        requestPermissionIfMissing: Boolean = false
    ): List<NearbyDevice> {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
        val activeUsbIds = HashSet<String>()
        val detectedUsbList = mutableListOf<NearbyDevice>()

        // 1. USB / Mini-USB Host devices attached to the phone (memorias USB, otros móviles, adaptadores, etc.)
        if (usbManager != null) {
            for ((_, usbDev) in usbManager.deviceList) {
                val id = "usb_${usbDev.vendorId}_${usbDev.productId}_${usbDev.deviceId}"
                activeUsbIds.add(id)

                val ifaceClasses = (0 until usbDev.interfaceCount).map { idx ->
                    usbDev.getInterface(idx).interfaceClass
                }
                val manufacturer = try {
                    usbDev.manufacturerName?.trim().orEmpty()
                } catch (_: SecurityException) {
                    ""
                }
                val productName = try {
                    usbDev.productName?.trim().orEmpty()
                } catch (_: SecurityException) {
                    ""
                }
                val (category, roleLabel) = classifyUsbHardware(
                    vendorId = usbDev.vendorId,
                    productId = usbDev.productId,
                    interfaceClasses = ifaceClasses,
                    manufacturer = manufacturer,
                    productName = productName
                )
                val displayName = listOf(manufacturer, productName)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(" ")
                    .ifBlank { roleLabel }

                val hasPerm = try {
                    usbManager.hasPermission(usbDev)
                } catch (_: Exception) {
                    false
                }

                var connState = if (activeUsbConnections.containsKey(id)) {
                    NearbyConnectionState.CONNECTED
                } else {
                    NearbyConnectionState.DISCOVERED
                }
                var statusText = if (hasPerm) {
                    "USB autorizado · $roleLabel"
                } else {
                    "Detectado por USB/Mini-USB ($roleLabel). Requiere autorización USB."
                }

                if (autoConnect && hasPerm) {
                    val (opened, msg) = openUsbHostDeviceInternal(usbManager, usbDev, id)
                    connState = if (opened) NearbyConnectionState.CONNECTED else NearbyConnectionState.ERROR
                    statusText = msg
                } else if (requestPermissionIfMissing && !hasPerm) {
                    try {
                        usbManager.requestPermission(usbDev, buildUsbPermissionIntent(context, id))
                        statusText = "Solicitando permiso USB del sistema para $displayName..."
                    } catch (_: Exception) {
                    }
                }

                val caps = defaultCapabilitiesFor(category, NearbyTransport.USB).toMutableList()
                if (!hasPerm && !caps.contains(DeviceControlAction.USB_REQUEST_PERMISSION)) {
                    caps.add(1, DeviceControlAction.USB_REQUEST_PERMISSION)
                }

                val vidPid = String.format("VID:%04X PID:%04X", usbDev.vendorId, usbDev.productId)
                val nearbyUsb = NearbyDevice(
                    id = id,
                    name = displayName,
                    category = category,
                    transport = NearbyTransport.USB,
                    serviceType = "$roleLabel ($vidPid)",
                    connectionState = connState,
                    manufacturer = manufacturer.ifBlank { "USB Host" },
                    model = productName.ifBlank { vidPid },
                    capabilities = caps.distinct(),
                    lastActionStatus = statusText,
                    services = listOf("USB Host", roleLabel, vidPid),
                    usbDeviceName = usbDev.deviceName,
                    usbVendorId = usbDev.vendorId,
                    usbProductId = usbDev.productId,
                    usbFunctionMode = roleLabel
                )
                upsertDevice(nearbyUsb)
                detectedUsbList.add(nearbyUsb)
            }

            // 2. USB Accessories (AOA / Mac / Windows / Car systems acting as USB accessory host)
            val accessories: Array<UsbAccessory> = try {
                usbManager.accessoryList ?: emptyArray()
            } catch (_: Exception) {
                emptyArray()
            }
            accessories.forEachIndexed { idx, acc ->
                val id = "usb_acc_${acc.manufacturer}_${acc.model}_$idx".replace(Regex("\\s+"), "_").lowercase()
                activeUsbIds.add(id)
                val name = listOfNotNull(acc.manufacturer?.takeIf { it.isNotBlank() }, acc.model?.takeIf { it.isNotBlank() })
                    .joinToString(" ")
                    .ifBlank { "Accesorio / Host USB" }
                val hasPerm = try {
                    usbManager.hasPermission(acc)
                } catch (_: Exception) {
                    false
                }
                val category = classifyServiceOrName("$name ${acc.description.orEmpty()}")
                    .let { if (it == NearbyDeviceCategory.IOT) NearbyDeviceCategory.COMPUTER else it }
                val nearbyAcc = NearbyDevice(
                    id = id,
                    name = name,
                    category = category,
                    transport = NearbyTransport.USB,
                    serviceType = "USB Accessory (${acc.version ?: "AOA"})",
                    connectionState = if (hasPerm) NearbyConnectionState.CONNECTED else NearbyConnectionState.DISCOVERED,
                    manufacturer = acc.manufacturer.orEmpty(),
                    model = acc.model.orEmpty(),
                    capabilities = defaultCapabilitiesFor(category, NearbyTransport.USB),
                    lastActionStatus = if (hasPerm) {
                        "Accesorio USB conectado ($name)."
                    } else {
                        "Accesorio USB detectado; pulsa CONECTAR para autorizar."
                    },
                    services = listOf("USB Accessory"),
                    usbFunctionMode = acc.description ?: "USB Accessory"
                )
                upsertDevice(nearbyAcc)
                detectedUsbList.add(nearbyAcc)
            }
        }

        // 3. Removable USB Mass Storage volumes mounted by Android (memorias USB / lectores Mini-USB OTG)
        try {
            val storageMgr = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            val volumes: List<StorageVolume> = if (storageMgr != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) storageMgr.storageVolumes else emptyList()
            } else emptyList()

            volumes.filter { vol ->
                vol.isRemovable && !vol.isEmulated && vol.state == android.os.Environment.MEDIA_MOUNTED
            }.forEachIndexed { idx, vol ->
                val desc = try {
                    vol.getDescription(context)
                } catch (_: Exception) {
                    "Memoria USB"
                }
                val alreadyRepresented = detectedUsbList.any {
                    it.category == NearbyDeviceCategory.STORAGE &&
                        (it.name.contains(desc, ignoreCase = true) || desc.contains("USB", ignoreCase = true))
                }
                if (!alreadyRepresented) {
                    val volUuid = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        vol.uuid ?: idx.toString()
                    } else {
                        idx.toString()
                    }
                    val id = "usb_vol_$volUuid"
                    activeUsbIds.add(id)
                    val volDevice = NearbyDevice(
                        id = id,
                        name = desc,
                        category = NearbyDeviceCategory.STORAGE,
                        transport = NearbyTransport.USB,
                        serviceType = "Almacenamiento USB montado",
                        connectionState = NearbyConnectionState.CONNECTED,
                        manufacturer = "USB Mass Storage",
                        model = vol.mediaStoreVolumeName ?: "USB",
                        capabilities = defaultCapabilitiesFor(NearbyDeviceCategory.STORAGE, NearbyTransport.USB),
                        lastActionStatus = "Memoria USB montada y conectada. Pulsa 'Explorar memoria USB' para abrir sus archivos.",
                        services = listOf("USB Mass Storage", "SAF"),
                        usbFunctionMode = "Almacenamiento masivo"
                    )
                    upsertDevice(volDevice)
                    detectedUsbList.add(volDevice)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "StorageVolume USB scan skipped: ${e.message}")
        }

        // 4. Connected to a Mac or Windows PC (phone as USB peripheral / host PC detected via USB_STATE & USB power)
        val usbStateIntent = try {
            context.registerReceiver(null, IntentFilter(ACTION_USB_STATE))
        } catch (_: Exception) {
            null
        }
        val stateConnected = usbStateIntent?.getBooleanExtra("connected", false) == true ||
            usbStateIntent?.getBooleanExtra("host_connected", false) == true
        val usbChargingPlugged = isUsbCablePluggedToHost(context)

        if (stateConnected || usbChargingPlugged) {
            activeUsbIds.add(USB_HOST_PC_ID)
            val modes = mutableListOf<String>()
            if (usbStateIntent?.getBooleanExtra("mtp", false) == true) modes.add("MTP (Archivos)")
            if (usbStateIntent?.getBooleanExtra("ptp", false) == true) modes.add("PTP (Fotos)")
            if (usbStateIntent?.getBooleanExtra("rndis", false) == true) modes.add("RNDIS (Red USB)")
            if (usbStateIntent?.getBooleanExtra("ncm", false) == true) modes.add("NCM (Red Mac/USB)")
            if (usbStateIntent?.getBooleanExtra("adb", false) == true) modes.add("ADB Depuración")
            if (usbStateIntent?.getBooleanExtra("midi", false) == true) modes.add("MIDI USB")
            val configured = usbStateIntent?.getBooleanExtra("configured", false) == true
            val usbNet = detectUsbNetworkPeerIp()

            val modeSummary = when {
                modes.isNotEmpty() -> modes.joinToString(" · ")
                configured -> "USB Datos configurados"
                else -> "Cable USB conectado (Carga / Esperando modo datos)"
            }
            val inferredHostName = when {
                usbStateIntent?.getBooleanExtra("ncm", false) == true -> "Mac / Equipo Host (USB NCM)"
                usbNet != null -> "PC Windows / Mac por Red USB (${usbNet.first})"
                modes.isNotEmpty() -> "Ordenador Mac / Windows (USB)"
                else -> "Host USB conectado (Mac / Windows)"
            }
            val isDataActive = modes.isNotEmpty() || configured || usbNet != null
            val existingPc = discoveredMap[USB_HOST_PC_ID]
            val nextState = when {
                isDataActive && (autoConnect || existingPc?.connectionState == NearbyConnectionState.CONNECTED) ->
                    NearbyConnectionState.CONNECTED
                isDataActive -> NearbyConnectionState.CONNECTED
                else -> NearbyConnectionState.DISCOVERED
            }
            val pcDevice = NearbyDevice(
                id = USB_HOST_PC_ID,
                name = inferredHostName,
                category = NearbyDeviceCategory.COMPUTER,
                transport = NearbyTransport.USB,
                host = usbNet?.second ?: "",
                port = if (usbNet != null) AETHER_P2P_PORT else 0,
                serviceType = modeSummary,
                connectionState = nextState,
                manufacturer = if (usbStateIntent?.getBooleanExtra("ncm", false) == true) "Apple / NCM" else "Host USB (PC/Mac)",
                model = modeSummary,
                capabilities = listOf(
                    DeviceControlAction.CONNECT,
                    DeviceControlAction.PING_TEST,
                    DeviceControlAction.SEND_TEXT_MESSAGE,
                    DeviceControlAction.SHARE_NEARBY,
                    DeviceControlAction.USB_SETTINGS,
                    DeviceControlAction.DISCONNECT
                ),
                lastActionStatus = if (isDataActive) {
                    "Enlace USB activo con Mac/Windows: $modeSummary." +
                        (if (usbNet != null) " Interfaz ${usbNet.first} -> peer ${usbNet.second}." else "")
                } else {
                    "Cable USB/Mini-USB detectado en modo solo carga. Toca 'Ajustes modo USB' o cambia en la notificación del sistema a Transferencia de archivos / Anclaje USB."
                },
                services = (listOf("USB Host PC/Mac") + modes).distinct(),
                usbFunctionMode = modeSummary
            )
            upsertDevice(pcDevice)
            detectedUsbList.add(pcDevice)
        }

        // Remove previously detected USB entries that were physically unplugged
        val staleUsbKeys = discoveredMap.entries
            .filter { (_, dev) -> dev.transport == NearbyTransport.USB && dev.id !in activeUsbIds }
            .map { it.key }
        staleUsbKeys.forEach { staleId ->
            discoveredMap.remove(staleId)
            try {
                activeUsbConnections.remove(staleId)?.close()
            } catch (_: Exception) {
            }
        }
        if (staleUsbKeys.isNotEmpty()) {
            publishDevices()
        }

        return detectedUsbList
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    fun registerUsbMonitor(
        context: Context,
        onEvent: (String) -> Unit
    ) {
        if (usbReceiver != null) return
        val appCtx = context.applicationContext
        usbMonitorContext = appCtx

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val action = intent.action ?: return
                scope.launch {
                    when (action) {
                        UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                            val attached = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                            } else {
                                @Suppress("DEPRECATION")
                                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                            }
                            val found = scanUsbDevices(appCtx, autoConnect = true, requestPermissionIfMissing = true)
                            val label = attached?.productName?.takeIf { it.isNotBlank() }
                                ?: found.firstOrNull()?.name
                                ?: "Dispositivo USB / Mini-USB"
                            val msg = "Dispositivo USB detectado: $label."
                            _usbStatusEvents.tryEmit(msg)
                            onEvent(msg)
                        }
                        UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                            scanUsbDevices(appCtx, autoConnect = false)
                            val msg = "Dispositivo USB desconectado."
                            _usbStatusEvents.tryEmit(msg)
                            onEvent(msg)
                        }
                        UsbManager.ACTION_USB_ACCESSORY_ATTACHED -> {
                            scanUsbDevices(appCtx, autoConnect = true)
                            val msg = "Accesorio / Host USB detectado."
                            _usbStatusEvents.tryEmit(msg)
                            onEvent(msg)
                        }
                        UsbManager.ACTION_USB_ACCESSORY_DETACHED -> {
                            scanUsbDevices(appCtx, autoConnect = false)
                            val msg = "Accesorio USB desconectado."
                            _usbStatusEvents.tryEmit(msg)
                            onEvent(msg)
                        }
                        ACTION_USB_STATE, Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED -> {
                            val beforeHadHost = discoveredMap.containsKey(USB_HOST_PC_ID)
                            val usbList = scanUsbDevices(appCtx, autoConnect = true)
                            val nowHasHost = usbList.any { it.id == USB_HOST_PC_ID }
                            if (!beforeHadHost && nowHasHost) {
                                val pcName = usbList.firstOrNull { it.id == USB_HOST_PC_ID }?.name ?: "Mac / Windows"
                                val msg = "Cable USB conectado a $pcName."
                                _usbStatusEvents.tryEmit(msg)
                                onEvent(msg)
                            } else if (beforeHadHost && !nowHasHost) {
                                val msg = "Cable USB desconectado del equipo."
                                _usbStatusEvents.tryEmit(msg)
                                onEvent(msg)
                            }
                        }
                        ACTION_USB_PERMISSION -> {
                            val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                            val usbDev = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                            } else {
                                @Suppress("DEPRECATION")
                                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                            }
                            if (granted) {
                                scanUsbDevices(appCtx, autoConnect = true)
                                val label = usbDev?.productName?.takeIf { it.isNotBlank() } ?: "dispositivo USB"
                                val msg = "Permiso USB concedido y conectado a $label."
                                _usbStatusEvents.tryEmit(msg)
                                onEvent(msg)
                            } else {
                                val msg = "Permiso USB denegado por el usuario."
                                _usbStatusEvents.tryEmit(msg)
                                onEvent(msg)
                            }
                        }
                    }
                }
            }
        }

        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(UsbManager.ACTION_USB_ACCESSORY_ATTACHED)
            addAction(UsbManager.ACTION_USB_ACCESSORY_DETACHED)
            addAction(ACTION_USB_STATE)
            addAction(ACTION_USB_PERMISSION)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appCtx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                appCtx.registerReceiver(receiver, filter)
            }
            usbReceiver = receiver
            // Initial scan right away if cable/USB is already plugged in
            scope.launch { scanUsbDevices(appCtx, autoConnect = true) }
        } catch (e: Exception) {
            Log.w(TAG, "Could not register USB monitor: ${e.message}")
        }
    }

    fun unregisterUsbMonitor() {
        val rec = usbReceiver ?: return
        val ctx = usbMonitorContext ?: return
        try {
            ctx.unregisterReceiver(rec)
        } catch (_: Exception) {
        }
        usbReceiver = null
        usbMonitorContext = null
    }

    @SuppressLint("MissingPermission")
    private fun scanBondedBluetoothDevices(context: Context) {
        try {
            val btMgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return
            val adapter: BluetoothAdapter = btMgr.adapter ?: return
            if (!adapter.isEnabled) return

            val bonded = adapter.bondedDevices ?: emptySet()
            for (btDevice in bonded) {
                val category = classifyBluetoothDevice(btDevice)
                val name = btDevice.name?.takeIf { it.isNotBlank() } ?: "Dispositivo BT (${btDevice.address})"
                val id = "bt_${btDevice.address}"
                val isActiveGatt = activeGatts.containsKey(id)
                upsertDevice(
                    NearbyDevice(
                        id = id,
                        name = name,
                        category = category,
                        transport = if (btDevice.type == BluetoothDevice.DEVICE_TYPE_LE) {
                            NearbyTransport.BLUETOOTH_BLE
                        } else {
                            NearbyTransport.BLUETOOTH_CLASSIC
                        },
                        macAddress = btDevice.address ?: "",
                        isPaired = true,
                        connectionState = if (isActiveGatt) NearbyConnectionState.CONNECTED else NearbyConnectionState.DISCOVERED,
                        capabilities = defaultCapabilitiesFor(category, NearbyTransport.BLUETOOTH_CLASSIC)
                    )
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error listing bonded Bluetooth devices: ${e.message}", e)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun scanBleDevices(context: Context, durationMs: Long = 4000L) {
        try {
            val btMgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return
            val adapter = btMgr.adapter ?: return
            if (!adapter.isEnabled) return
            val scanner = adapter.bluetoothLeScanner ?: return

            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    val dev = result.device ?: return
                    val name = try {
                        result.scanRecord?.deviceName?.takeIf { it.isNotBlank() }
                            ?: dev.name?.takeIf { it.isNotBlank() }
                    } catch (_: SecurityException) {
                        null
                    } ?: return

                    val category = classifyBluetoothDevice(dev, name)
                    val id = "bt_${dev.address}"
                    upsertDevice(
                        NearbyDevice(
                            id = id,
                            name = name,
                            category = category,
                            transport = NearbyTransport.BLUETOOTH_BLE,
                            macAddress = dev.address ?: "",
                            rssi = result.rssi,
                            isPaired = try {
                                dev.bondState == BluetoothDevice.BOND_BONDED
                            } catch (_: SecurityException) {
                                false
                            },
                            capabilities = defaultCapabilitiesFor(category, NearbyTransport.BLUETOOTH_BLE)
                        )
                    )
                }
            }

            scanner.startScan(callback)
            delay(durationMs)
            try {
                scanner.stopScan(callback)
            } catch (_: Exception) {
            }
        } catch (e: Exception) {
            Log.w(TAG, "BLE scan skipped/failed: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun discoverWifiDirectPeers(context: Context) {
        try {
            val p2pMgr = context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager ?: return
            val channel = p2pMgr.initialize(context, Looper.getMainLooper(), null) ?: return

            val done = CompletableDeferred<Unit>()
            p2pMgr.discoverPeers(channel, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    p2pMgr.requestPeers(channel) { peerList ->
                        peerList?.deviceList?.forEach { peer ->
                            val category = classifyPeerName(peer.deviceName ?: "", isWifiDirect = true)
                            val connected = peer.status == WifiP2pDevice.CONNECTED
                            val id = "p2p_${peer.deviceAddress}"
                            upsertDevice(
                                NearbyDevice(
                                    id = id,
                                    name = peer.deviceName?.takeIf { it.isNotBlank() } ?: "Dispositivo Wi-Fi Direct",
                                    category = category,
                                    transport = NearbyTransport.WIFI_DIRECT,
                                    macAddress = peer.deviceAddress ?: "",
                                    connectionState = if (connected) NearbyConnectionState.CONNECTED else NearbyConnectionState.DISCOVERED,
                                    model = peer.primaryDeviceType ?: "",
                                    capabilities = defaultCapabilitiesFor(category, NearbyTransport.WIFI_DIRECT)
                                )
                            )
                        }
                        if (!done.isCompleted) done.complete(Unit)
                    }
                }

                override fun onFailure(reason: Int) {
                    if (!done.isCompleted) done.complete(Unit)
                }
            })

            withTimeoutOrNull(2500L) { done.await() }
        } catch (e: Exception) {
            Log.w(TAG, "Wi-Fi Direct discovery failed: ${e.message}")
        }
    }

    private suspend fun discoverMdnsServices(context: Context, durationMs: Long = 3200L) {
        val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        val serviceTypes = listOf(
            "_ipp._tcp.",
            "_pdl-datastream._tcp.",
            "_googlecast._tcp.",
            "_androidtvremote2._tcp.",
            "_airplay._tcp.",
            "_aether._tcp.",
            "_http._tcp."
        )

        val activeListeners = mutableListOf<NsdManager.DiscoveryListener>()

        for (type in serviceTypes) {
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {}
                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    val resolvedType = serviceInfo.serviceType ?: type
                    try {
                        @Suppress("DEPRECATION")
                        nsdManager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}
                            override fun onServiceResolved(resolved: NsdServiceInfo) {
                                @Suppress("DEPRECATION")
                                val host = resolved.host?.hostAddress ?: return
                                val port = resolved.port
                                val name = resolved.serviceName?.takeIf { it.isNotBlank() } ?: host
                                val isAether = resolvedType.contains("_aether") || name.contains("aether", ignoreCase = true)
                                val transport = if (isAether) NearbyTransport.AETHER_MESH else NearbyTransport.WIFI_MDNS
                                val category = classifyServiceOrName(name, resolvedType)
                                val id = "host_${host.lowercase()}"
                                upsertDevice(
                                    NearbyDevice(
                                        id = id,
                                        name = name,
                                        category = category,
                                        transport = transport,
                                        host = host,
                                        port = port,
                                        serviceType = resolvedType,
                                        controlUrl = if (port == 80 || port == 8080 || port == 8060 || port == 8008) "http://$host:$port" else "",
                                        capabilities = defaultCapabilitiesFor(category, transport),
                                        ports = listOfNotNull(port.takeIf { it > 0 }),
                                        services = listOf(resolvedType)
                                    )
                                )
                            }
                        })
                    } catch (e: Exception) {
                        Log.w(TAG, "Resolve error for ${serviceInfo.serviceName}: ${e.message}")
                    }
                }

                override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            }

            try {
                nsdManager.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
                activeListeners.add(listener)
            } catch (e: Exception) {
                Log.w(TAG, "Failed mDNS discover $type: ${e.message}")
            }
        }

        delay(durationMs)
        activeListeners.forEach { listener ->
            try {
                nsdManager.stopServiceDiscovery(listener)
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun discoverSsdpDevices(context: Context, timeoutMs: Long = 2600L) {
        val wifiMgr = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = wifiMgr?.createMulticastLock("AETHER_SSDP_LOCK")?.apply {
            setReferenceCounted(false)
            try {
                acquire()
            } catch (_: Exception) {
            }
        }

        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket()
            socket.soTimeout = 700
            socket.broadcast = true

            val searchQuery = buildString {
                append("M-SEARCH * HTTP/1.1\r\n")
                append("HOST: 239.255.255.250:1900\r\n")
                append("MAN: \"ssdp:discover\"\r\n")
                append("MX: 2\r\n")
                append("ST: ssdp:all\r\n\r\n")
            }.toByteArray(Charsets.UTF_8)

            val ssdpGroup = InetAddress.getByName("239.255.255.250")
            val packet = DatagramPacket(searchQuery, searchQuery.size, ssdpGroup, 1900)
            socket.send(packet)

            val seenLocations = HashSet<String>()
            val deadline = System.currentTimeMillis() + timeoutMs
            val buf = ByteArray(4096)

            while (System.currentTimeMillis() < deadline) {
                try {
                    val recv = DatagramPacket(buf, buf.size)
                    socket.receive(recv)
                    val raw = String(recv.data, 0, recv.length, Charsets.UTF_8)
                    val senderIp = recv.address.hostAddress ?: continue
                    val parsed = parseSsdpResponse(raw)
                    val location = parsed["LOCATION"] ?: continue
                    if (!seenLocations.add(location)) continue

                    val st = parsed["ST"] ?: ""
                    val serverHeader = parsed["SERVER"] ?: ""
                    val xmlInfo = fetchSsdpDeviceDetails(location)
                    val friendlyName = xmlInfo.friendlyName.ifBlank {
                        when {
                            st.contains("MediaRenderer", ignoreCase = true) -> "Smart TV ($senderIp)"
                            st.contains("Printer", ignoreCase = true) -> "Impresora Wi-Fi ($senderIp)"
                            serverHeader.isNotBlank() -> "${serverHeader.substringBefore('/')} ($senderIp)"
                            else -> "Dispositivo UPnP ($senderIp)"
                        }
                    }

                    val port = try {
                        URL(location).port.let { if (it > 0) it else 80 }
                    } catch (_: Exception) {
                        80
                    }

                    val category = classifyServiceOrName(
                        "$friendlyName ${xmlInfo.deviceType} ${xmlInfo.modelName} $st $serverHeader",
                        st
                    )
                    val id = "host_${senderIp.lowercase()}"
                    val svc = st.ifBlank { "UPnP/SSDP" }
                    upsertDevice(
                        NearbyDevice(
                            id = id,
                            name = friendlyName,
                            category = category,
                            transport = NearbyTransport.WIFI_SSDP,
                            host = senderIp,
                            port = port,
                            serviceType = svc,
                            manufacturer = xmlInfo.manufacturer,
                            model = xmlInfo.modelName,
                            controlUrl = xmlInfo.avTransportControlUrl.ifBlank { location },
                            renderingControlUrl = xmlInfo.renderingControlUrl,
                            capabilities = defaultCapabilitiesFor(category, NearbyTransport.WIFI_SSDP),
                            ports = listOfNotNull(port.takeIf { it > 0 }),
                            services = listOf(svc)
                        )
                    )
                } catch (_: java.net.SocketTimeoutException) {
                    // Continue until deadline
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "SSDP discovery error: ${e.message}")
        } finally {
            try {
                socket?.close()
            } catch (_: Exception) {
            }
            try {
                if (multicastLock?.isHeld == true) multicastLock.release()
            } catch (_: Exception) {
            }
        }
    }

    data class SsdpDeviceDetails(
        val friendlyName: String = "",
        val manufacturer: String = "",
        val modelName: String = "",
        val deviceType: String = "",
        val avTransportControlUrl: String = "",
        val renderingControlUrl: String = ""
    )

    private fun fetchSsdpDeviceDetails(locationUrl: String): SsdpDeviceDetails {
        return try {
            val req = Request.Builder().url(locationUrl).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return SsdpDeviceDetails()
                val xml = resp.body?.string() ?: return SsdpDeviceDetails()
                parseSsdpDeviceXml(xml, locationUrl)
            }
        } catch (_: Exception) {
            SsdpDeviceDetails()
        }
    }

    fun parseSsdpResponse(raw: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        raw.lines().forEach { line ->
            val idx = line.indexOf(':')
            if (idx > 0) {
                val key = line.substring(0, idx).trim().uppercase()
                val value = line.substring(idx + 1).trim()
                map[key] = value
            }
        }
        return map
    }

    fun parseSsdpDeviceXml(xml: String, baseLocationUrl: String): SsdpDeviceDetails {
        fun extractTag(tag: String): String {
            val match = Regex("<$tag[^>]*>([^<]+)</$tag>", RegexOption.IGNORE_CASE).find(xml)
            return match?.groupValues?.get(1)?.trim() ?: ""
        }

        fun extractControlUrl(serviceKeyword: String): String {
            val serviceBlockRegex = Regex("<service>(.*?)</service>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            val block = serviceBlockRegex.findAll(xml).firstOrNull {
                it.groupValues[1].contains(serviceKeyword, ignoreCase = true)
            }?.groupValues?.get(1) ?: return ""

            val relPath = Regex("<controlURL>([^<]+)</controlURL>", RegexOption.IGNORE_CASE)
                .find(block)?.groupValues?.get(1)?.trim() ?: return ""

            return try {
                URL(URL(baseLocationUrl), relPath).toString()
            } catch (_: Exception) {
                relPath
            }
        }

        return SsdpDeviceDetails(
            friendlyName = extractTag("friendlyName"),
            manufacturer = extractTag("manufacturer"),
            modelName = extractTag("modelName"),
            deviceType = extractTag("deviceType"),
            avTransportControlUrl = extractControlUrl("AVTransport"),
            renderingControlUrl = extractControlUrl("RenderingControl")
        )
    }

    fun classifyServiceOrName(nameAndMeta: String, serviceType: String = ""): NearbyDeviceCategory {
        val s = "$nameAndMeta $serviceType".lowercase()
        return when {
            s.contains("_ipp") || s.contains("_pdl") || s.contains("printer") || s.contains("impresora") ||
                s.contains("hp ") || s.contains("epson") || s.contains("canon") || s.contains("brother") ||
                s.contains("xerox") || s.contains("ricoh") || s.contains("lexmark") -> NearbyDeviceCategory.PRINTER

            s.contains("_googlecast") || s.contains("_androidtv") || s.contains("_airplay") ||
                s.contains("mediarenderer") || s.contains("bravia") || s.contains("webos") ||
                s.contains("tizen") || s.contains("roku") || s.contains("chromecast") ||
                s.contains("apple tv") || s.contains("firetv") || s.contains("smart tv") ||
                s.contains("televisor") || Regex("\\btv\\b").containsMatchIn(s) -> NearbyDeviceCategory.TV

            s.contains("watch") || s.contains("reloj") || s.contains("wear") || s.contains("band") ||
                s.contains("garmin") || s.contains("fitbit") || s.contains("amazfit") ||
                s.contains("ticwatch") -> NearbyDeviceCategory.WATCH

            s.contains("phone") || s.contains("pixel") || s.contains("galaxy") || s.contains("iphone") ||
                s.contains("redmi") || s.contains("xiaomi") || s.contains("oneplus") ||
                s.contains("motorola") || s.contains("poco") || s.contains("aether") ||
                s.contains("teléfono") || s.contains("telefono") || s.contains("android") -> NearbyDeviceCategory.PHONE

            s.contains("speaker") || s.contains("audio") || s.contains("soundbar") || s.contains("sonos") ||
                s.contains("jbl") || s.contains("bose") || s.contains("sony wh") || s.contains("airpods") ||
                s.contains("buds") || s.contains("headphone") || s.contains("auricular") -> NearbyDeviceCategory.AUDIO

            s.contains("macbook") || s.contains("desktop") || s.contains("laptop") || s.contains("windows") ||
                s.contains("ubuntu") || s.contains("linux") || s.contains("_smb") || s.contains("_ssh") -> NearbyDeviceCategory.COMPUTER

            else -> NearbyDeviceCategory.IOT
        }
    }

    @SuppressLint("MissingPermission")
    private fun classifyBluetoothDevice(device: BluetoothDevice, fallbackName: String = ""): NearbyDeviceCategory {
        val name = try {
            device.name ?: fallbackName
        } catch (_: SecurityException) {
            fallbackName
        }
        val byName = classifyServiceOrName(name)
        if (byName != NearbyDeviceCategory.IOT) return byName

        val major = try {
            device.bluetoothClass?.majorDeviceClass
        } catch (_: SecurityException) {
            null
        }
        return when (major) {
            BluetoothClass.Device.Major.PHONE -> NearbyDeviceCategory.PHONE
            BluetoothClass.Device.Major.WEARABLE -> NearbyDeviceCategory.WATCH
            BluetoothClass.Device.Major.IMAGING -> NearbyDeviceCategory.PRINTER
            BluetoothClass.Device.Major.AUDIO_VIDEO -> NearbyDeviceCategory.AUDIO
            BluetoothClass.Device.Major.COMPUTER -> NearbyDeviceCategory.COMPUTER
            else -> NearbyDeviceCategory.IOT
        }
    }

    private fun classifyPeerName(name: String, isWifiDirect: Boolean): NearbyDeviceCategory {
        val guessed = classifyServiceOrName(name)
        return if (guessed == NearbyDeviceCategory.IOT && isWifiDirect) NearbyDeviceCategory.PHONE else guessed
    }

    fun defaultCapabilitiesFor(
        category: NearbyDeviceCategory,
        transport: NearbyTransport
    ): List<DeviceControlAction> {
        val list = mutableListOf(DeviceControlAction.CONNECT, DeviceControlAction.PING_TEST)
        when (category) {
            NearbyDeviceCategory.TV -> {
                list.addAll(
                    listOf(
                        DeviceControlAction.TV_PLAY,
                        DeviceControlAction.TV_PAUSE,
                        DeviceControlAction.TV_STOP,
                        DeviceControlAction.TV_VOL_UP,
                        DeviceControlAction.TV_VOL_DOWN,
                        DeviceControlAction.TV_MUTE,
                        DeviceControlAction.TV_HOME,
                        DeviceControlAction.TV_POWER,
                        DeviceControlAction.CAST_SETTINGS,
                        DeviceControlAction.WAKE_ON_LAN,
                        DeviceControlAction.OPEN_WEB_PANEL
                    )
                )
            }
            NearbyDeviceCategory.PRINTER -> {
                list.addAll(
                    listOf(
                        DeviceControlAction.PRINT_TEXT,
                        DeviceControlAction.PRINT_SYSTEM_SPOOLER,
                        DeviceControlAction.OPEN_WEB_PANEL
                    )
                )
            }
            NearbyDeviceCategory.WATCH -> {
                list.addAll(
                    listOf(
                        DeviceControlAction.BLE_READ_BATTERY,
                        DeviceControlAction.BLE_FIND_VIBRATE,
                        DeviceControlAction.TV_PLAY,
                        DeviceControlAction.TV_PAUSE
                    )
                )
            }
            NearbyDeviceCategory.PHONE -> {
                list.addAll(
                    listOf(
                        DeviceControlAction.SEND_TEXT_MESSAGE,
                        DeviceControlAction.SHARE_NEARBY
                    )
                )
            }
            NearbyDeviceCategory.AUDIO -> {
                list.addAll(
                    listOf(
                        DeviceControlAction.BLE_READ_BATTERY,
                        DeviceControlAction.TV_PLAY,
                        DeviceControlAction.TV_PAUSE,
                        DeviceControlAction.TV_VOL_UP,
                        DeviceControlAction.TV_VOL_DOWN
                    )
                )
            }
            NearbyDeviceCategory.COMPUTER, NearbyDeviceCategory.IOT -> {
                list.addAll(
                    listOf(
                        DeviceControlAction.SEND_TEXT_MESSAGE,
                        DeviceControlAction.WAKE_ON_LAN,
                        DeviceControlAction.OPEN_WEB_PANEL
                    )
                )
            }
            NearbyDeviceCategory.STORAGE -> {
                list.addAll(
                    listOf(
                        DeviceControlAction.USB_OPEN_STORAGE,
                        DeviceControlAction.USB_SETTINGS
                    )
                )
            }
        }
        if (transport == NearbyTransport.USB) {
            if (category == NearbyDeviceCategory.PHONE || category == NearbyDeviceCategory.COMPUTER) {
                list.add(DeviceControlAction.USB_OPEN_STORAGE)
                list.add(DeviceControlAction.USB_SETTINGS)
            }
        }
        if (transport == NearbyTransport.BLUETOOTH_BLE && !list.contains(DeviceControlAction.BLE_READ_BATTERY)) {
            list.add(DeviceControlAction.BLE_READ_BATTERY)
        }
        return list.distinct()
    }

    suspend fun connectToDevice(context: Context, device: NearbyDevice): DeviceCommandOutcome = withContext(Dispatchers.IO) {
        upsertDevice(device.copy(connectionState = NearbyConnectionState.CONNECTING))

        val outcome = when (device.transport) {
            NearbyTransport.USB -> connectUsbDevice(context, device)
            NearbyTransport.WIFI_DIRECT -> connectWifiDirect(context, device)
            NearbyTransport.BLUETOOTH_BLE -> connectBleGatt(context, device, writeAlert = false)
            NearbyTransport.BLUETOOTH_CLASSIC -> connectOrVerifyClassicBluetooth(context, device)
            NearbyTransport.WIFI_MDNS, NearbyTransport.WIFI_SSDP, NearbyTransport.AETHER_MESH -> pingTcpOrHttpHost(device)
        }

        val failedUnreachable = !outcome.success && (
            outcome.updatedDevice?.connectionState == NearbyConnectionState.UNREACHABLE ||
                outcome.message.contains("EHOSTUNREACH", ignoreCase = true) ||
                outcome.message.contains("NoRouteToHost", ignoreCase = true) ||
                outcome.message.contains("Sin respuesta", ignoreCase = true) ||
                outcome.message.contains("no accesible", ignoreCase = true)
            )

        val updated = (outcome.updatedDevice ?: device).copy(
            connectionState = when {
                outcome.success -> NearbyConnectionState.CONNECTED
                failedUnreachable -> NearbyConnectionState.UNREACHABLE
                else -> NearbyConnectionState.ERROR
            },
            lastActionStatus = outcome.message
        )
        upsertDevice(updated)
        outcome.copy(updatedDevice = updated)
    }

    private fun connectUsbDevice(context: Context, device: NearbyDevice): DeviceCommandOutcome {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager

        // Case A: Physical USB Host device (Android/iPhone/USB drive/Mac adapter) in usbManager.deviceList
        if (usbManager != null && device.usbDeviceName.isNotBlank()) {
            val targetUsb = usbManager.deviceList.values.firstOrNull {
                it.deviceName == device.usbDeviceName ||
                    (device.usbVendorId == it.vendorId && device.usbProductId == it.productId)
            }
            if (targetUsb == null) {
                return DeviceCommandOutcome(
                    false,
                    "El dispositivo USB '${device.name}' ya no está conectado físicamente.",
                    device.copy(connectionState = NearbyConnectionState.UNREACHABLE)
                )
            }
            if (!usbManager.hasPermission(targetUsb)) {
                return try {
                    usbManager.requestPermission(targetUsb, buildUsbPermissionIntent(context, device.id))
                    DeviceCommandOutcome(
                        false,
                        "Permiso USB solicitado al sistema para ${device.name}. Acepta el diálogo para completar la conexión.",
                        device.copy(connectionState = NearbyConnectionState.CONNECTING)
                    )
                } catch (e: Exception) {
                    DeviceCommandOutcome(false, "No se pudo solicitar permiso USB: ${e.message}")
                }
            }
            val (opened, msg) = openUsbHostDeviceInternal(usbManager, targetUsb, device.id)
            return DeviceCommandOutcome(
                opened,
                msg,
                device.copy(
                    connectionState = if (opened) NearbyConnectionState.CONNECTED else NearbyConnectionState.ERROR
                )
            )
        }

        // Case B: Mounted StorageVolume (USB flash drive / Mini-USB card reader)
        if (device.id.startsWith("usb_vol_")) {
            return DeviceCommandOutcome(
                true,
                "Memoria USB '${device.name}' conectada y montada. Toca 'Explorar memoria USB' para acceder a los archivos.",
                device.copy(connectionState = NearbyConnectionState.CONNECTED)
            )
        }

        // Case C: Phone plugged via USB/Mini-USB to a Mac or Windows PC
        if (device.id == USB_HOST_PC_ID) {
            val refreshed = scanUsbDevices(context, autoConnect = true).firstOrNull { it.id == USB_HOST_PC_ID }
            if (refreshed == null) {
                return DeviceCommandOutcome(
                    false,
                    "No se detecta cable USB conectado a ningún Mac o Windows.",
                    device.copy(connectionState = NearbyConnectionState.UNREACHABLE)
                )
            }
            if (refreshed.host.isNotBlank()) {
                val ping = pingTcpOrHttpHost(refreshed)
                if (ping.success) return ping
            }
            val hasDataChannel = !refreshed.usbFunctionMode.contains("solo carga", ignoreCase = true)
            return DeviceCommandOutcome(
                hasDataChannel,
                refreshed.lastActionStatus,
                refreshed.copy(
                    connectionState = if (hasDataChannel) NearbyConnectionState.CONNECTED else NearbyConnectionState.DISCOVERED
                )
            )
        }

        // Case D: USB Accessory
        val accessories = usbManager?.accessoryList ?: emptyArray()
        val acc = accessories.firstOrNull { device.name.contains(it.model ?: "", ignoreCase = true) }
        if (acc != null && usbManager != null) {
            if (!usbManager.hasPermission(acc)) {
                usbManager.requestPermission(acc, buildUsbPermissionIntent(context, device.id))
                return DeviceCommandOutcome(
                    false,
                    "Solicitando permiso para accesorio USB ${device.name}.",
                    device.copy(connectionState = NearbyConnectionState.CONNECTING)
                )
            }
            return DeviceCommandOutcome(
                true,
                "Accesorio USB ${device.name} conectado y autorizado.",
                device.copy(connectionState = NearbyConnectionState.CONNECTED)
            )
        }

        return DeviceCommandOutcome(false, "No se pudo verificar el enlace USB de ${device.name}.")
    }

    private fun openUsbStorageBrowser(context: Context, device: NearbyDevice): DeviceCommandOutcome {
        return try {
            val storageMgr = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            val matchingVol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && storageMgr != null) {
                storageMgr.storageVolumes.firstOrNull { vol ->
                    vol.isRemovable && !vol.isEmulated && (
                        vol.getDescription(context).contains(device.name, ignoreCase = true) ||
                            device.name.contains(vol.getDescription(context), ignoreCase = true) ||
                            device.category == NearbyDeviceCategory.STORAGE
                        )
                }
            } else null

            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && matchingVol != null) {
                matchingVol.createOpenDocumentTreeIntent()
            } else {
                Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            }.apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
            DeviceCommandOutcome(
                true,
                "Selector seguro de archivos USB (SAF) abierto para ${device.name}.",
                device.copy(connectionState = NearbyConnectionState.CONNECTED)
            )
        } catch (e: Exception) {
            DeviceCommandOutcome(false, "No se pudo abrir el explorador de memoria USB: ${e.message}")
        }
    }

    private fun openUsbSystemSettings(context: Context): DeviceCommandOutcome {
        val candidates = listOf(
            Intent("android.settings.USB_SETTINGS"),
            Intent(Settings.ACTION_WIRELESS_SETTINGS),
            Intent(Settings.ACTION_DEVICE_INFO_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (candidate in candidates) {
            try {
                candidate.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                context.startActivity(candidate)
                return DeviceCommandOutcome(
                    true,
                    "Abriendo ajustes del sistema para seleccionar modo USB (MTP / Anclaje / Mac / Windows)."
                )
            } catch (_: Exception) {
            }
        }
        return DeviceCommandOutcome(false, "No se pudieron abrir los ajustes USB en este dispositivo.")
    }

    fun disconnectDevice(device: NearbyDevice): DeviceCommandOutcome {
        activeGatts.remove(device.id)?.let { gatt ->
            try {
                @SuppressLint("MissingPermission")
                gatt.disconnect()
                @SuppressLint("MissingPermission")
                gatt.close()
            } catch (_: Exception) {
            }
        }
        activeUsbConnections.remove(device.id)?.let { usbConn ->
            try {
                usbConn.close()
            } catch (_: Exception) {
            }
        }
        val updated = device.copy(
            connectionState = NearbyConnectionState.DISCOVERED,
            lastActionStatus = "Sesión cerrada por Aether."
        )
        upsertDevice(updated)
        return DeviceCommandOutcome(true, "Desconectado de ${device.name}.", updated)
    }

    suspend fun executeCommand(
        context: Context,
        device: NearbyDevice,
        action: DeviceControlAction,
        payload: String = ""
    ): DeviceCommandOutcome = withContext(Dispatchers.IO) {
        val result = when (action) {
            DeviceControlAction.CONNECT -> connectToDevice(context, device)
            DeviceControlAction.DISCONNECT -> disconnectDevice(device)
            DeviceControlAction.PING_TEST -> if (device.transport == NearbyTransport.USB && device.host.isBlank()) {
                connectUsbDevice(context, device)
            } else {
                pingTcpOrHttpHost(device)
            }
            DeviceControlAction.USB_OPEN_STORAGE -> openUsbStorageBrowser(context, device)
            DeviceControlAction.USB_REQUEST_PERMISSION -> connectUsbDevice(context, device)
            DeviceControlAction.USB_SETTINGS -> openUsbSystemSettings(context)
            DeviceControlAction.PRINT_TEXT -> sendRawOrIppPrint(device, payload.ifBlank {
                "=== AETHER :: DOCUMENTO DE PRUEBA ===\nDispositivo destino: ${device.name}\nFecha: ${java.util.Date()}\nEmitido por Aether."
            })
            DeviceControlAction.PRINT_SYSTEM_SPOOLER -> {
                printViaAndroidFramework(context, device.name, payload.ifBlank {
                    "Documento generado por Aether para ${device.name}"
                })
            }
            DeviceControlAction.TV_PLAY -> sendTvOrMediaCommand(context, device, "Play", "Play", KeyEvent.KEYCODE_MEDIA_PLAY)
            DeviceControlAction.TV_PAUSE -> sendTvOrMediaCommand(context, device, "Pause", "Pause", KeyEvent.KEYCODE_MEDIA_PAUSE)
            DeviceControlAction.TV_STOP -> sendTvOrMediaCommand(context, device, "Stop", "Home", KeyEvent.KEYCODE_MEDIA_STOP)
            DeviceControlAction.TV_VOL_UP -> sendTvVolumeCommand(context, device, up = true)
            DeviceControlAction.TV_VOL_DOWN -> sendTvVolumeCommand(context, device, up = false)
            DeviceControlAction.TV_MUTE -> sendTvMuteCommand(context, device)
            DeviceControlAction.TV_HOME -> sendRokuOrHttpKey(device, "Home", "Ejecutado HOME en ${device.name}")
            DeviceControlAction.TV_POWER -> sendTvPowerOrWol(context, device)
            DeviceControlAction.CAST_SETTINGS -> openSystemCastSettings(context)
            DeviceControlAction.BLE_READ_BATTERY -> connectBleGatt(context, device, writeAlert = false)
            DeviceControlAction.BLE_FIND_VIBRATE -> connectBleGatt(context, device, writeAlert = true)
            DeviceControlAction.SEND_TEXT_MESSAGE -> sendTextToLanPeer(context, device, payload.ifBlank {
                "Hola desde Aether. Enlace remoto verificado."
            })
            DeviceControlAction.SHARE_NEARBY -> launchAndroidShareSheet(context, payload.ifBlank {
                "Mensaje compartido desde Aether"
            })
            DeviceControlAction.WAKE_ON_LAN -> sendWakeOnLan(device.macAddress.ifBlank { payload })
            DeviceControlAction.OPEN_WEB_PANEL -> openDeviceWebPanel(context, device)
        }

        val baseUpdated = result.updatedDevice ?: device
        val finalDevice = baseUpdated.copy(lastActionStatus = result.message)
        upsertDevice(finalDevice)
        result.copy(updatedDevice = finalDevice)
    }

    private fun pingTcpOrHttpHost(device: NearbyDevice): DeviceCommandOutcome {
        if (device.host.isBlank()) {
            return DeviceCommandOutcome(
                false,
                "El dispositivo no expone dirección IP todavía.",
                device.copy(connectionState = NearbyConnectionState.UNREACHABLE)
            )
        }
        val candidatePorts = (device.ports + listOf(device.port, if (device.category == NearbyDeviceCategory.PRINTER) 9100 else 80))
            .filter { it > 0 }
            .distinct()

        var lastError: Exception? = null
        for (targetPort in candidatePorts) {
            try {
                val start = System.currentTimeMillis()
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(device.host, targetPort), 2200)
                }
                val latency = System.currentTimeMillis() - start
                return DeviceCommandOutcome(
                    true,
                    "Enlace Wi-Fi activo con ${device.name} (${device.host}:$targetPort · ${latency} ms).",
                    device.copy(port = targetPort, connectionState = NearbyConnectionState.CONNECTED)
                )
            } catch (e: Exception) {
                lastError = e
            }
        }

        // Fallback ICMP reachability check
        val reachable = try {
            InetAddress.getByName(device.host).isReachable(1800)
        } catch (_: Exception) {
            false
        }
        return if (reachable) {
            DeviceCommandOutcome(
                true,
                "Host ${device.host} accesible en la red Wi-Fi (puertos ${candidatePorts.joinToString(",")} filtrados).",
                device.copy(connectionState = NearbyConnectionState.CONNECTED)
            )
        } else {
            val reason = lastError?.message ?: "EHOSTUNREACH"
            DeviceCommandOutcome(
                false,
                "No accesible desde ${device.host} ($reason).",
                device.copy(connectionState = NearbyConnectionState.UNREACHABLE)
            )
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun connectWifiDirect(context: Context, device: NearbyDevice): DeviceCommandOutcome {
        if (!hasWifiNearbyPermission(context)) {
            return DeviceCommandOutcome(false, "Falta permiso de dispositivos Wi-Fi cercanos.")
        }
        if (device.macAddress.isBlank()) {
            return DeviceCommandOutcome(false, "Dirección MAC P2P no disponible.")
        }
        val p2pMgr = context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
            ?: return DeviceCommandOutcome(false, "Wi-Fi Direct no disponible en este dispositivo.")
        val channel = p2pMgr.initialize(context, Looper.getMainLooper(), null)
            ?: return DeviceCommandOutcome(false, "No se pudo inicializar el canal Wi-Fi Direct.")

        val deferred = CompletableDeferred<DeviceCommandOutcome>()
        val config = WifiP2pConfig().apply {
            deviceAddress = device.macAddress
        }
        p2pMgr.connect(channel, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                if (!deferred.isCompleted) {
                    deferred.complete(
                        DeviceCommandOutcome(
                            true,
                            "Invitación Wi-Fi Direct enviada a ${device.name}. Acepta la conexión en el dispositivo destino."
                        )
                    )
                }
            }

            override fun onFailure(reason: Int) {
                if (!deferred.isCompleted) {
                    deferred.complete(
                        DeviceCommandOutcome(false, "Error al iniciar Wi-Fi Direct (código $reason).")
                    )
                }
            }
        })
        return withTimeoutOrNull(4500L) { deferred.await() }
            ?: DeviceCommandOutcome(false, "Tiempo de espera agotado en enlace Wi-Fi Direct.")
    }

    @SuppressLint("MissingPermission")
    private fun connectOrVerifyClassicBluetooth(context: Context, device: NearbyDevice): DeviceCommandOutcome {
        if (!hasBluetoothConnectPermission(context)) {
            return DeviceCommandOutcome(false, "Falta permiso BLUETOOTH_CONNECT.")
        }
        val btMgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            ?: return DeviceCommandOutcome(false, "Bluetooth no disponible.")
        val adapter = btMgr.adapter ?: return DeviceCommandOutcome(false, "Adaptador Bluetooth ausente.")
        if (!adapter.isEnabled) {
            return DeviceCommandOutcome(false, "Enciende el Bluetooth del dispositivo primero.")
        }
        if (device.macAddress.isBlank()) {
            return DeviceCommandOutcome(false, "Dirección MAC Bluetooth no disponible.")
        }
        return try {
            val remote = adapter.getRemoteDevice(device.macAddress)
            if (remote.bondState != BluetoothDevice.BOND_BONDED) {
                remote.createBond()
                DeviceCommandOutcome(true, "Solicitud de emparejamiento Bluetooth enviada a ${device.name}.")
            } else {
                DeviceCommandOutcome(
                    true,
                    "Dispositivo Bluetooth emparejado (${device.name} · ${device.macAddress}) listo para control multimedia/sistema.",
                    device.copy(connectionState = NearbyConnectionState.CONNECTED, isPaired = true)
                )
            }
        } catch (e: Exception) {
            DeviceCommandOutcome(false, "Error Bluetooth: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun connectBleGatt(
        context: Context,
        device: NearbyDevice,
        writeAlert: Boolean
    ): DeviceCommandOutcome {
        if (!hasBluetoothConnectPermission(context)) {
            return DeviceCommandOutcome(false, "Falta permiso BLUETOOTH_CONNECT para BLE GATT.")
        }
        val btMgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            ?: return DeviceCommandOutcome(false, "Adaptador Bluetooth no disponible.")
        val adapter = btMgr.adapter ?: return DeviceCommandOutcome(false, "Bluetooth no disponible.")
        if (!adapter.isEnabled) return DeviceCommandOutcome(false, "Activa Bluetooth para conectar con ${device.name}.")
        if (device.macAddress.isBlank()) return DeviceCommandOutcome(false, "Dirección BLE ausente.")

        val deferred = CompletableDeferred<DeviceCommandOutcome>()
        val remote = adapter.getRemoteDevice(device.macAddress)

        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    activeGatts[device.id] = gatt
                    gatt.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    activeGatts.remove(device.id)
                    if (!deferred.isCompleted) {
                        deferred.complete(
                            DeviceCommandOutcome(false, "Desconectado de ${device.name} (estado $status).")
                        )
                    }
                    try {
                        gatt.close()
                    } catch (_: Exception) {
                    }
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    if (!deferred.isCompleted) {
                        deferred.complete(DeviceCommandOutcome(true, "Conectado por BLE GATT a ${device.name}, sin servicios legibles."))
                    }
                    return
                }

                if (writeAlert) {
                    val alertChar = gatt.getService(IMMEDIATE_ALERT_SERVICE_UUID)
                        ?.getCharacteristic(ALERT_LEVEL_CHAR_UUID)
                    if (alertChar != null) {
                        val payload = byteArrayOf(0x02) // High Alert (vibrate/ring)
                        val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            gatt.writeCharacteristic(alertChar, payload, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) == android.bluetooth.BluetoothStatusCodes.SUCCESS
                        } else {
                            @Suppress("DEPRECATION")
                            alertChar.value = payload
                            @Suppress("DEPRECATION")
                            gatt.writeCharacteristic(alertChar)
                        }
                        if (!deferred.isCompleted) {
                            deferred.complete(
                                DeviceCommandOutcome(
                                    ok,
                                    if (ok) "Alerta / vibración enviada al reloj o dispositivo ${device.name}."
                                    else "No se pudo escribir la alerta BLE en ${device.name}."
                                )
                            )
                        }
                        return
                    }
                }

                val batteryChar = gatt.getService(BATTERY_SERVICE_UUID)
                    ?.getCharacteristic(BATTERY_LEVEL_CHAR_UUID)
                if (batteryChar != null) {
                    gatt.readCharacteristic(batteryChar)
                } else if (!deferred.isCompleted) {
                    val svcCount = gatt.services?.size ?: 0
                    deferred.complete(
                        DeviceCommandOutcome(
                            true,
                            "Enlace BLE GATT establecido con ${device.name} ($svcCount servicios activos).",
                            device.copy(connectionState = NearbyConnectionState.CONNECTED)
                        )
                    )
                }
            }

            @Suppress("DEPRECATION")
            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                if (characteristic.uuid == BATTERY_LEVEL_CHAR_UUID && status == BluetoothGatt.GATT_SUCCESS) {
                    val level = characteristic.value?.firstOrNull()?.toInt()?.and(0xFF)
                    if (!deferred.isCompleted) {
                        val msg = if (level != null) {
                            "Conectado a ${device.name} por BLE · Batería: $level%"
                        } else {
                            "Conectado a ${device.name} por BLE."
                        }
                        deferred.complete(
                            DeviceCommandOutcome(
                                true,
                                msg,
                                device.copy(
                                    connectionState = NearbyConnectionState.CONNECTED,
                                    batteryPercent = level ?: device.batteryPercent
                                )
                            )
                        )
                    }
                }
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int
            ) {
                if (characteristic.uuid == BATTERY_LEVEL_CHAR_UUID && status == BluetoothGatt.GATT_SUCCESS) {
                    val level = value.firstOrNull()?.toInt()?.and(0xFF)
                    if (!deferred.isCompleted) {
                        val msg = if (level != null) {
                            "Conectado a ${device.name} por BLE · Batería: $level%"
                        } else {
                            "Conectado a ${device.name} por BLE."
                        }
                        deferred.complete(
                            DeviceCommandOutcome(
                                true,
                                msg,
                                device.copy(
                                    connectionState = NearbyConnectionState.CONNECTED,
                                    batteryPercent = level ?: device.batteryPercent
                                )
                            )
                        )
                    }
                }
            }
        }

        remote.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        return withTimeoutOrNull(6000L) { deferred.await() }
            ?: DeviceCommandOutcome(false, "Tiempo de espera agotado conectando BLE con ${device.name}.")
    }

    private fun sendRawOrIppPrint(device: NearbyDevice, textToPrint: String): DeviceCommandOutcome {
        if (device.host.isBlank()) {
            return DeviceCommandOutcome(false, "La impresora no tiene IP resuelta. Usa 'Imprimir con Android'.")
        }
        val printPort = if (device.port > 0 && device.port != 631) device.port else 9100
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(device.host, printPort), 3000)
                val formattedJob = "$textToPrint\r\n\r\n\u000C" // Form feed eject page
                socket.getOutputStream().write(formattedJob.toByteArray(Charsets.UTF_8))
                socket.getOutputStream().flush()
            }
            DeviceCommandOutcome(
                true,
                "Trabajo enviado directamente a impresora ${device.name} (${device.host}:$printPort).",
                device.copy(connectionState = NearbyConnectionState.CONNECTED)
            )
        } catch (e: Exception) {
            DeviceCommandOutcome(
                false,
                "Puerto directo $printPort no accesible (${e.message}). Usa el botón 'Imprimir con Android' para imprimir vía Mopria/IPP del sistema."
            )
        }
    }

    suspend fun printViaAndroidFramework(
        context: Context,
        jobTitle: String,
        contentText: String
    ): DeviceCommandOutcome = withContext(Dispatchers.Main) {
        try {
            val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
                ?: return@withContext DeviceCommandOutcome(false, "Servicio de impresión de Android no disponible.")
            val webView = WebView(context)
            val escaped = android.text.TextUtils.htmlEncode(contentText).replace("\n", "<br/>")
            val html = """
                <html><body style="font-family: sans-serif; padding: 24px;">
                <h2 style="color:#00838F;">AETHER — Documento Impreso</h2>
                <hr/>
                <p style="font-size:14px; line-height:1.6;">$escaped</p>
                </body></html>
            """.trimIndent()
            webView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    val adapter = view.createPrintDocumentAdapter("Aether_${jobTitle.take(20)}")
                    printManager.print("Aether: $jobTitle", adapter, PrintAttributes.Builder().build())
                }
            }
            webView.loadDataWithBaseURL(null, html, "text/HTML", "UTF-8", null)
            DeviceCommandOutcome(true, "Cola de impresión Android abierta para '$jobTitle'.")
        } catch (e: Exception) {
            DeviceCommandOutcome(false, "No se pudo abrir la impresión del sistema: ${e.message}")
        }
    }

    private fun sendTvOrMediaCommand(
        context: Context,
        device: NearbyDevice,
        upnpAction: String,
        rokuKey: String,
        mediaKeyCode: Int
    ): DeviceCommandOutcome {
        // 1. UPnP AVTransport SOAP if controlUrl is available
        if (device.controlUrl.isNotBlank() && device.transport == NearbyTransport.WIFI_SSDP) {
            val soapBody = """
                <?xml version="1.0" encoding="utf-8"?>
                <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
                  <s:Body>
                    <u:$upnpAction xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
                      <InstanceID>0</InstanceID>
                      ${if (upnpAction == "Play") "<Speed>1</Speed>" else ""}
                    </u:$upnpAction>
                  </s:Body>
                </s:Envelope>
            """.trimIndent()
            val ok = postSoap(device.controlUrl, "urn:schemas-upnp-org:service:AVTransport:1#$upnpAction", soapBody)
            if (ok) {
                return DeviceCommandOutcome(true, "Comando TV '$upnpAction' ejecutado en ${device.name} vía UPnP/DLNA.")
            }
        }

        // 2. Try Roku ECP HTTP if host exists
        if (device.host.isNotBlank() && device.transport != NearbyTransport.BLUETOOTH_CLASSIC && device.transport != NearbyTransport.BLUETOOTH_BLE) {
            val rokuOutcome = sendRokuOrHttpKey(device, rokuKey, "Comando '$rokuKey' enviado a ${device.name}.")
            if (rokuOutcome.success) return rokuOutcome
        }

        // 3. Bluetooth/Global Media key dispatch if paired audio/TV/watch
        if (device.transport == NearbyTransport.BLUETOOTH_CLASSIC || device.transport == NearbyTransport.BLUETOOTH_BLE) {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audioManager != null) {
                audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, mediaKeyCode))
                audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, mediaKeyCode))
                return DeviceCommandOutcome(true, "Señal multimedia ($upnpAction) enviada por Bluetooth hacia ${device.name}.")
            }
        }

        return DeviceCommandOutcome(
            false,
            "${device.name} requiere enlace Cast/Control propietario o confirmación desde 'Enviar pantalla (Cast)'."
        )
    }

    private fun sendTvVolumeCommand(context: Context, device: NearbyDevice, up: Boolean): DeviceCommandOutcome {
        val rokuKey = if (up) "VolumeUp" else "VolumeDown"
        if (device.host.isNotBlank()) {
            val rokuOk = sendRokuOrHttpKey(device, rokuKey, "Volumen ${if (up) "subido" else "bajado"} en ${device.name}.")
            if (rokuOk.success) return rokuOk
        }
        if (device.transport == NearbyTransport.BLUETOOTH_CLASSIC || device.transport == NearbyTransport.BLUETOOTH_BLE) {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audioManager != null) {
                audioManager.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                    AudioManager.FLAG_SHOW_UI
                )
                return DeviceCommandOutcome(true, "Volumen ${if (up) "incrementado" else "reducido"} en canal Bluetooth para ${device.name}.")
            }
        }
        return DeviceCommandOutcome(false, "${device.name} no respondió al control de volumen HTTP/ECP ni Bluetooth directo.")
    }

    private fun sendTvMuteCommand(context: Context, device: NearbyDevice): DeviceCommandOutcome {
        if (device.renderingControlUrl.isNotBlank()) {
            val soap = """
                <?xml version="1.0" encoding="utf-8"?>
                <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
                  <s:Body>
                    <u:SetMute xmlns:u="urn:schemas-upnp-org:service:RenderingControl:1">
                      <InstanceID>0</InstanceID>
                      <Channel>Master</Channel>
                      <DesiredMute>1</DesiredMute>
                    </u:SetMute>
                  </s:Body>
                </s:Envelope>
            """.trimIndent()
            if (postSoap(device.renderingControlUrl, "urn:schemas-upnp-org:service:RenderingControl:1#SetMute", soap)) {
                return DeviceCommandOutcome(true, "Audio silenciado en ${device.name} vía UPnP RenderingControl.")
            }
        }
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audioManager != null && (device.transport == NearbyTransport.BLUETOOTH_CLASSIC || device.transport == NearbyTransport.BLUETOOTH_BLE)) {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
            return DeviceCommandOutcome(true, "Audio silenciado en dispositivo Bluetooth ${device.name}.")
        }
        return DeviceCommandOutcome(false, "No se pudo silenciar ${device.name} de forma remota.")
    }

    private fun sendTvPowerOrWol(context: Context, device: NearbyDevice): DeviceCommandOutcome {
        if (device.host.isNotBlank()) {
            val rokuOk = sendRokuOrHttpKey(device, "Power", "Señal Power enviada a ${device.name}.")
            if (rokuOk.success) return rokuOk
        }
        if (device.macAddress.isNotBlank()) {
            return sendWakeOnLan(device.macAddress)
        }
        return openSystemCastSettings(context)
    }

    private fun sendRokuOrHttpKey(device: NearbyDevice, key: String, okMessage: String): DeviceCommandOutcome {
        if (device.host.isBlank()) return DeviceCommandOutcome(false, "Sin dirección IP.")
        val ecpPort = if (device.port == 8060 || device.name.contains("roku", ignoreCase = true)) 8060 else return DeviceCommandOutcome(false, "No es endpoint ECP.")
        return try {
            val req = Request.Builder()
                .url("http://${device.host}:$ecpPort/keypress/$key")
                .post("".toRequestBody(null))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    DeviceCommandOutcome(true, okMessage)
                } else {
                    DeviceCommandOutcome(false, "HTTP ${resp.code} desde ${device.name}")
                }
            }
        } catch (e: Exception) {
            DeviceCommandOutcome(false, "Error HTTP ECP: ${e.message}")
        }
    }

    private fun postSoap(url: String, soapAction: String, bodyXml: String): Boolean {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("SOAPACTION", "\"$soapAction\"")
                .post(bodyXml.toRequestBody("text/xml; charset=\"utf-8\"".toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    private fun sendTextToLanPeer(context: Context, device: NearbyDevice, message: String): DeviceCommandOutcome {
        if (device.host.isNotBlank() && (device.transport == NearbyTransport.AETHER_MESH || device.port == AETHER_P2P_PORT)) {
            return try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(device.host, AETHER_P2P_PORT), 3000)
                    val writer = OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8)
                    writer.write("${Build.MODEL}|$message\n")
                    writer.flush()
                }
                DeviceCommandOutcome(true, "Mensaje transmitido por Wi-Fi a Aether en ${device.name}: \"$message\"")
            } catch (e: Exception) {
                DeviceCommandOutcome(false, "No se pudo conectar al receptor Aether (${device.host}:$AETHER_P2P_PORT): ${e.message}")
            }
        }
        return launchAndroidShareSheet(context, message)
    }

    private fun launchAndroidShareSheet(context: Context, text: String): DeviceCommandOutcome {
        return try {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
            val chooser = Intent.createChooser(sendIntent, "Enviar con Aether / Nearby Share").apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(chooser)
            DeviceCommandOutcome(true, "Selector de envío cercano (Quick Share / Bluetooth / Wi-Fi) abierto.")
        } catch (e: Exception) {
            DeviceCommandOutcome(false, "No se pudo abrir compartir cercano: ${e.message}")
        }
    }

    private fun openSystemCastSettings(context: Context): DeviceCommandOutcome {
        return try {
            val intent = Intent(Settings.ACTION_CAST_SETTINGS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
            DeviceCommandOutcome(true, "Abriendo ajustes de pantalla inalámbrica / Cast del sistema.")
        } catch (e: Exception) {
            DeviceCommandOutcome(false, "No se pudieron abrir ajustes Cast: ${e.message}")
        }
    }

    private fun openDeviceWebPanel(context: Context, device: NearbyDevice): DeviceCommandOutcome {
        val url = when {
            device.controlUrl.startsWith("http") -> device.controlUrl
            device.host.isNotBlank() -> "http://${device.host}${if (device.port > 0 && device.port != 80) ":${device.port}" else ""}"
            else -> return DeviceCommandOutcome(false, "El dispositivo no expone interfaz web local.")
        }
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
            DeviceCommandOutcome(true, "Abriendo panel web del dispositivo en $url")
        } catch (e: Exception) {
            DeviceCommandOutcome(false, "No se pudo abrir el panel web: ${e.message}")
        }
    }

    fun buildWakeOnLanPacket(macAddress: String): ByteArray? {
        val hex = macAddress.replace(":", "").replace("-", "").trim()
        if (hex.length != 12) return null
        val macBytes = ByteArray(6)
        return try {
            for (i in 0 until 6) {
                macBytes[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
            val bytes = ByteArray(6 + 16 * 6)
            for (i in 0 until 6) bytes[i] = 0xFF.toByte()
            for (i in 6 until bytes.size step 6) {
                System.arraycopy(macBytes, 0, bytes, i, 6)
            }
            bytes
        } catch (_: Exception) {
            null
        }
    }

    fun sendWakeOnLan(macAddress: String): DeviceCommandOutcome {
        val bytes = buildWakeOnLanPacket(macAddress)
            ?: return DeviceCommandOutcome(false, "MAC inválida para Wake-on-LAN (formato AA:BB:CC:DD:EE:FF).")
        return try {
            val address = InetAddress.getByName("255.255.255.255")
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.send(DatagramPacket(bytes, bytes.size, address, 9))
            }
            DeviceCommandOutcome(true, "Paquete Wake-on-LAN enviado por Wi-Fi a $macAddress.")
        } catch (e: Exception) {
            DeviceCommandOutcome(false, "Error enviando Wake-on-LAN: ${e.message}")
        }
    }

    fun startAetherMeshServer(context: Context) {
        if (_isP2pServerRunning.value) return
        scope.launch {
            try {
                val srv = ServerSocket(AETHER_P2P_PORT)
                serverSocket = srv
                _isP2pServerRunning.value = true

                // Advertise _aether._tcp. on Wi-Fi NSD
                val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
                registeredNsdManager = nsd
                val serviceInfo = NsdServiceInfo().apply {
                    serviceName = "Aether-${Build.MODEL.take(18)}"
                    serviceType = "_aether._tcp."
                    port = AETHER_P2P_PORT
                }
                val regListener = object : NsdManager.RegistrationListener {
                    override fun onServiceRegistered(info: NsdServiceInfo) {}
                    override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
                    override fun onServiceUnregistered(info: NsdServiceInfo) {}
                    override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
                }
                registeredNsdListener = regListener
                nsd?.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, regListener)

                while (!srv.isClosed) {
                    val client = srv.accept()
                    scope.launch {
                        try {
                            BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8)).use { reader ->
                                val line = reader.readLine()
                                if (!line.isNullOrBlank()) {
                                    val sender = line.substringBefore('|', client.inetAddress.hostAddress ?: "Dispositivo")
                                    val msg = line.substringAfter('|', line)
                                    _incomingMeshMessages.emit(sender to msg)
                                }
                            }
                        } catch (_: Exception) {
                        } finally {
                            try {
                                client.close()
                            } catch (_: Exception) {
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Aether Mesh Server stopped/failed: ${e.message}")
                _isP2pServerRunning.value = false
            }
        }
    }

    fun stopAetherMeshServer() {
        try {
            registeredNsdListener?.let { listener ->
                registeredNsdManager?.unregisterService(listener)
            }
        } catch (_: Exception) {
        }
        registeredNsdListener = null
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        _isP2pServerRunning.value = false
    }

    fun filterByCategory(
        devices: List<NearbyDevice>,
        category: NearbyDeviceCategory?
    ): List<NearbyDevice> {
        return if (category == null) devices else devices.filter { it.category == category }
    }
}
