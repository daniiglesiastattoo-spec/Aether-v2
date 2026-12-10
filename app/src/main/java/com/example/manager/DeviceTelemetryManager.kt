package com.example.manager

import android.app.ActivityManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class DeviceStatusQueryType(val wireValue: String, val label: String) {
    FULL_STATUS("device_status", "Estado completo del dispositivo"),
    STORAGE("storage_info", "Almacenamiento"),
    RAM("ram_info", "Memoria RAM"),
    BATTERY("battery_status", "Batería y energía"),
    NETWORK("network_status", "Conectividad de red"),
    BLUETOOTH("bluetooth_status", "Bluetooth")
}

enum class CameraCommandIntent {
    OPEN_AND_DESCRIBE,
    OPEN_EXTERNAL_CAMERA_APP
}

data class CameraCommandMatch(
    val intent: CameraCommandIntent,
    val visionFocusPrompt: String? = null
)

data class DeviceTelemetrySnapshot(
    val deviceModel: String,
    val androidVersion: String,
    val sdkInt: Int,
    val cpuAbi: String,
    val cpuCores: Int,
    val screenResolutionPx: String,
    val internalTotalBytes: Long,
    val internalAvailableBytes: Long,
    val externalStorageTotalBytes: Long? = null,
    val externalStorageAvailableBytes: Long? = null,
    val ramTotalBytes: Long,
    val ramAvailableBytes: Long,
    val ramLowMemory: Boolean,
    val batteryPercent: Int,
    val batteryCharging: Boolean,
    val batteryChargeSource: String,
    val batteryTempCelsius: Float? = null,
    val batteryVoltageMv: Int? = null,
    val batteryHealthLabel: String = "Normal",
    val networkConnected: Boolean,
    val networkType: String,
    val networkValidated: Boolean,
    val networkDownstreamKbps: Int? = null,
    val bluetoothSupported: Boolean,
    val bluetoothEnabled: Boolean? = null,
    val bluetoothPermissionMissing: Boolean = false,
    val mediaVolumePercent: Int,
    val ringerModeLabel: String,
    val isPowerSaveMode: Boolean,
    val thermalStatusLabel: String,
    val uptimeMillis: Long,
    val capturedAtMillis: Long = System.currentTimeMillis()
) {
    val internalUsedBytes: Long
        get() = (internalTotalBytes - internalAvailableBytes).coerceAtLeast(0L)

    val internalUsedPercent: Int
        get() = if (internalTotalBytes > 0L) ((internalUsedBytes * 100.0) / internalTotalBytes).roundToInt().coerceIn(0, 100) else 0

    val ramUsedBytes: Long
        get() = (ramTotalBytes - ramAvailableBytes).coerceAtLeast(0L)

    val ramUsedPercent: Int
        get() = if (ramTotalBytes > 0L) ((ramUsedBytes * 100.0) / ramTotalBytes).roundToInt().coerceIn(0, 100) else 0
}

internal object TextIntentNormalizer {
    private val combiningMarksRegex = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val multiSpaceRegex = Regex("\\s+")

    fun normalize(input: String): String {
        val decomposed = Normalizer.normalize(input.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return combiningMarksRegex.replace(decomposed, "")
            .replace('¿', ' ')
            .replace('¡', ' ')
            .replace(multiSpaceRegex, " ")
            .trim()
    }
}

object DeviceStatusIntentParser {

    fun parse(rawInput: String): DeviceStatusQueryType? {
        val norm = TextIntentNormalizer.normalize(rawInput)
        if (norm.isBlank()) return null

        // Excluir comandos de dispositivos cercanos, ajustes físicos o linterna
        if (norm.contains("dispositivos cercanos") ||
            norm.contains("dispositivo cercano") ||
            norm.contains("dispositivos wifi") ||
            norm.contains("dispositivos bluetooth") ||
            norm.contains("escanear dispositivos") ||
            norm.contains("escanea dispositivos") ||
            norm.contains("busca dispositivos") ||
            norm.contains("abre ajustes") ||
            norm.contains("abrir ajustes") ||
            norm.contains("abre configuracion") ||
            norm.contains("linterna")
        ) {
            return null
        }

        val wantsFullStatus = norm.contains("estado del dispositivo") ||
            norm.contains("estado dispositivo") ||
            norm.contains("estado del movil") ||
            norm.contains("estado movil") ||
            norm.contains("estado del telefono") ||
            norm.contains("estado telefono") ||
            norm.contains("estado fisico") ||
            norm.contains("datos del dispositivo") ||
            norm.contains("datos del telefono") ||
            norm.contains("datos del movil") ||
            norm.contains("informacion del dispositivo") ||
            norm.contains("informacion del telefono") ||
            norm.contains("informacion del sistema") ||
            norm.contains("estado del sistema") ||
            norm.contains("diagnostico del sistema") ||
            norm.contains("diagnostico del dispositivo") ||
            norm.contains("salud del dispositivo") ||
            norm.contains("como esta el telefono") ||
            norm.contains("como esta el movil") ||
            norm.contains("como esta el dispositivo") ||
            norm.contains("resumen del dispositivo") ||
            norm.contains("telemetria") ||
            norm.contains("7-jarvis") ||
            (norm.contains("lee") && norm.contains("dispositivo") && (norm.contains("estado") || norm.contains("almacenamiento")))

        val hasStorage = norm.contains("almacenamiento") ||
            norm.contains("espacio libre") ||
            norm.contains("espacio disponible") ||
            norm.contains("cuanto espacio") ||
            norm.contains("memoria interna") ||
            norm.contains("espacio en disco") ||
            norm.contains("capacidad disponible")

        val hasRam = norm.contains("memoria ram") ||
            norm.contains("cuanta ram") ||
            norm.contains("ram disponible") ||
            norm.contains("ram libre") ||
            norm.contains("uso de ram") ||
            Regex("\\bram\\b").containsMatchIn(norm)

        val hasBattery = norm.contains("bateria") ||
            norm.contains("nivel de carga") ||
            norm.contains("cuanta carga") ||
            norm.contains("porcentaje de carga") ||
            norm.contains("esta cargando")

        val hasNetwork = norm.contains("estado del wifi") ||
            norm.contains("estado de la red") ||
            norm.contains("estado de red") ||
            norm.contains("tengo wifi") ||
            norm.contains("tengo conexion") ||
            norm.contains("conexion de red") ||
            norm.contains("conexiones de red")

        val hasBluetooth = norm.contains("estado del bluetooth") ||
            norm.contains("tengo bluetooth") ||
            norm.contains("bluetooth activo") ||
            norm.contains("bluetooth encendido")

        val matchedCount = listOf(hasStorage, hasRam, hasBattery, hasNetwork, hasBluetooth).count { it }
        if (wantsFullStatus || matchedCount >= 2) {
            return DeviceStatusQueryType.FULL_STATUS
        }

        return when {
            hasStorage -> DeviceStatusQueryType.STORAGE
            hasRam -> DeviceStatusQueryType.RAM
            hasBattery -> DeviceStatusQueryType.BATTERY
            hasNetwork -> DeviceStatusQueryType.NETWORK
            hasBluetooth -> DeviceStatusQueryType.BLUETOOTH
            else -> null
        }
    }
}

object CameraCommandParser {

    fun parse(rawInput: String): CameraCommandMatch? {
        val norm = TextIntentNormalizer.normalize(rawInput)
        if (norm.isBlank()) return null

        // No confundir con consultas de galería / fotos guardadas / grafo de memoria
        if (norm.contains("galeria") ||
            norm.contains("fotos") ||
            norm.contains("imagenes") ||
            norm.contains("videos") ||
            norm.contains("carpeta") ||
            norm.contains("archivo") ||
            norm.contains("nodo") ||
            norm.contains("memoria")
        ) {
            return null
        }

        val explicitlyExternalCamera = (
            norm.contains("camara fisica") ||
                norm.contains("camara nativa") ||
                norm.contains("app de camara") ||
                norm.contains("aplicacion de camara") ||
                norm.contains("camara del sistema") ||
                norm.contains("camara externa")
            ) && (
            norm.contains("abre") ||
                norm.contains("abrir") ||
                norm.contains("lanza") ||
                norm.contains("inicia") ||
                norm.contains("ejecuta")
            )

        if (explicitlyExternalCamera) {
            return CameraCommandMatch(CameraCommandIntent.OPEN_EXTERNAL_CAMERA_APP)
        }

        val isLookAround = norm.contains("mira alrededor") ||
            norm.contains("mira a tu alrededor") ||
            norm.contains("mirar alrededor") ||
            norm.contains("que hay alrededor") ||
            norm.contains("observa alrededor") ||
            norm.contains("observa a tu alrededor") ||
            norm.contains("describe alrededor")

        val isLookAtThis = norm.contains("mira esto") ||
            norm.contains("miraeso") ||
            norm.contains("miralo") ||
            norm.contains("observa esto") ||
            norm.contains("mira aqui") ||
            norm.contains("mira por la camara") ||
            norm.contains("mira delante") ||
            norm.contains("mira a traves de la camara") ||
            norm.contains("echa un vistazo") ||
            norm.contains("echale un vistazo")

        val isOpenCamera = norm.contains("abre la camara") ||
            norm.contains("abrir la camara") ||
            norm.contains("abrir camara") ||
            norm.contains("abre camara") ||
            norm.contains("enciende la camara") ||
            norm.contains("activa la camara") ||
            norm.contains("activar camara") ||
            norm.contains("pon la camara") ||
            norm.contains("usa la camara")

        val isDescribeLiveVision = norm.contains("que ves") ||
            norm.contains("dime que ves") ||
            norm.contains("dime lo que ves") ||
            norm.contains("describe lo que ves") ||
            norm.contains("describe que ves") ||
            norm.contains("describeme lo que ves") ||
            norm.contains("que estas viendo") ||
            norm.contains("que es lo que ve") ||
            norm.contains("veo por la camara") ||
            norm.contains("ves en la camara") ||
            norm.contains("ves en camara") ||
            norm.contains("describe la camara") ||
            norm.contains("analiza la camara") ||
            norm.contains("analiza lo que ves") ||
            norm.contains("que hay delante") ||
            norm.contains("que aparece en la camara")

        val isTakePhoto = norm.contains("saca una foto") ||
            norm.contains("saca foto") ||
            norm.contains("hacer foto") ||
            norm.contains("haz una foto") ||
            norm.contains("tomar foto") ||
            norm.contains("toma una foto") ||
            norm.contains("analiza la escena") ||
            norm.contains("captura la escena")

        if (!isLookAround && !isLookAtThis && !isOpenCamera && !isDescribeLiveVision && !isTakePhoto) {
            return null
        }

        val focusPrompt = when {
            isLookAround -> {
                "Observa todo el entorno alrededor mostrado por la cámara y descríbeme con claridad y naturalidad qué hay en la escena (objetos, personas, mobiliario, texto visible e iluminación)."
            }
            norm.length > 28 && (
                norm.contains("dime") ||
                    norm.contains("describe") ||
                    norm.contains("lee") ||
                    norm.contains("identifica") ||
                    norm.contains("que es") ||
                    norm.contains("cuant") ||
                    norm.contains("color") ||
                    norm.contains("marca")
                ) -> {
                "El usuario pidió: \"${rawInput.trim()}\". Responde directamente en español basándote únicamente en lo que aparece en esta imagen de cámara en tiempo real."
            }
            else -> null
        }

        return CameraCommandMatch(
            intent = CameraCommandIntent.OPEN_AND_DESCRIBE,
            visionFocusPrompt = focusPrompt
        )
    }
}

object DeviceTelemetryManager {

    fun readSnapshot(context: Context): DeviceTelemetrySnapshot {
        val appContext = context.applicationContext

        val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
        val model = Build.MODEL?.trim().orEmpty()
        val fullModel = when {
            model.isBlank() -> manufacturer.ifBlank { "Dispositivo Android" }
            manufacturer.isBlank() || model.startsWith(manufacturer, ignoreCase = true) -> model
            else -> "${manufacturer.replaceFirstChar { it.uppercase(Locale.getDefault()) }} $model"
        }

        // Almacenamiento interno (y externo si es una partición separada)
        var internalTotal = 0L
        var internalAvail = 0L
        try {
            val dataStat = StatFs(Environment.getDataDirectory().path)
            internalTotal = dataStat.totalBytes
            internalAvail = dataStat.availableBytes
        } catch (_: Exception) {
        }

        var externalTotal: Long? = null
        var externalAvail: Long? = null
        try {
            if (Environment.getExternalStorageState() == Environment.MEDIA_MOUNTED) {
                val extDir = Environment.getExternalStorageDirectory()
                val extStat = StatFs(extDir.path)
                val extTot = extStat.totalBytes
                val extAv = extStat.availableBytes
                // Evitar duplicar si /sdcard comparte exactamente la partición de /data
                val differsSignificantly = internalTotal <= 0L ||
                    abs(extTot - internalTotal) > (internalTotal * 0.08)
                if (differsSignificantly && extTot > 0L) {
                    externalTotal = extTot
                    externalAvail = extAv
                }
            }
        } catch (_: Exception) {
        }

        // RAM física
        var ramTotal = 0L
        var ramAvail = 0L
        var ramLow = false
        try {
            val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null) {
                val memInfo = ActivityManager.MemoryInfo()
                am.getMemoryInfo(memInfo)
                ramTotal = memInfo.totalMem
                ramAvail = memInfo.availMem
                ramLow = memInfo.lowMemory
            }
        } catch (_: Exception) {
        }

        // Batería física
        var batPct = -1
        var batCharging = false
        var batSource = "Desconocido"
        var batTemp: Float? = null
        var batVoltage: Int? = null
        var batHealth = "Normal"
        try {
            val batteryIntent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (batteryIntent != null) {
                val level = batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = batteryIntent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (level >= 0 && scale > 0) {
                    batPct = ((level * 100f) / scale.toFloat()).roundToInt().coerceIn(0, 100)
                }
                val status = batteryIntent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val plugged = batteryIntent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                batCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL ||
                    plugged > 0
                batSource = when {
                    status == BatteryManager.BATTERY_STATUS_FULL -> "Completa"
                    plugged == BatteryManager.BATTERY_PLUGGED_AC -> "Cargando (AC)"
                    plugged == BatteryManager.BATTERY_PLUGGED_USB -> "Cargando (USB)"
                    plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Cargando (Inalámbrica)"
                    batCharging -> "Cargando"
                    else -> "Descargando"
                }
                val rawTemp = batteryIntent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                if (rawTemp != Int.MIN_VALUE && rawTemp > -500 && rawTemp < 1500) {
                    batTemp = rawTemp / 10f
                }
                val rawVolt = batteryIntent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
                if (rawVolt > 0) {
                    batVoltage = rawVolt
                }
                batHealth = when (batteryIntent.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)) {
                    BatteryManager.BATTERY_HEALTH_GOOD -> "Buena"
                    BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Sobrecalentamiento"
                    BatteryManager.BATTERY_HEALTH_DEAD -> "Degradada"
                    BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Sobrevoltaje"
                    BatteryManager.BATTERY_HEALTH_COLD -> "Fría"
                    else -> "Normal"
                }
            }
        } catch (_: Exception) {
        }

        // Red y ancho de banda
        var netConnected = false
        var netValidated = false
        var netType = "Sin conexión"
        var downstreamKbps: Int? = null
        try {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val network = cm?.activeNetwork
            val caps = if (network != null) cm.getNetworkCapabilities(network) else null
            if (caps != null) {
                netConnected = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                netValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                netType = when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Datos móviles"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                    else -> "Otra"
                }
                val bw = caps.linkDownstreamBandwidthKbps
                if (bw > 0) {
                    downstreamKbps = bw
                }
            }
        } catch (_: Exception) {
        }

        // Bluetooth
        var btSupported = false
        var btEnabled: Boolean? = null
        var btMissingPerm = false
        try {
            val bm = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = bm?.adapter
            if (adapter != null) {
                btSupported = true
                btEnabled = try {
                    adapter.isEnabled
                } catch (_: SecurityException) {
                    btMissingPerm = true
                    null
                }
            }
        } catch (_: Exception) {
        }

        // Audio
        var volPct = 0
        var ringerLabel = "Normal"
        try {
            val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audio != null) {
                val maxVol = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val curVol = audio.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxVol)
                volPct = ((curVol * 100f) / maxVol.toFloat()).roundToInt().coerceIn(0, 100)
                ringerLabel = when (audio.ringerMode) {
                    AudioManager.RINGER_MODE_SILENT -> "Silencio"
                    AudioManager.RINGER_MODE_VIBRATE -> "Vibración"
                    else -> "Normal"
                }
            }
        } catch (_: Exception) {
        }

        // Energía y estado térmico
        var powerSave = false
        var thermalLabel = "No disponible"
        try {
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null) {
                powerSave = pm.isPowerSaveMode
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    thermalLabel = when (pm.currentThermalStatus) {
                        PowerManager.THERMAL_STATUS_NONE -> "Normal"
                        PowerManager.THERMAL_STATUS_LIGHT -> "Templado"
                        PowerManager.THERMAL_STATUS_MODERATE -> "Moderado"
                        PowerManager.THERMAL_STATUS_SEVERE -> "Elevado"
                        PowerManager.THERMAL_STATUS_CRITICAL -> "Crítico"
                        PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergencia"
                        PowerManager.THERMAL_STATUS_SHUTDOWN -> "Apagado térmico"
                        else -> "Normal"
                    }
                }
            }
        } catch (_: Exception) {
        }

        val dm = appContext.resources.displayMetrics
        val resolution = "${dm.widthPixels}×${dm.heightPixels}"

        return DeviceTelemetrySnapshot(
            deviceModel = fullModel,
            androidVersion = Build.VERSION.RELEASE ?: "Desconocido",
            sdkInt = Build.VERSION.SDK_INT,
            cpuAbi = Build.SUPPORTED_ABIS.firstOrNull() ?: "desconocida",
            cpuCores = Runtime.getRuntime().availableProcessors(),
            screenResolutionPx = resolution,
            internalTotalBytes = internalTotal,
            internalAvailableBytes = internalAvail,
            externalStorageTotalBytes = externalTotal,
            externalStorageAvailableBytes = externalAvail,
            ramTotalBytes = ramTotal,
            ramAvailableBytes = ramAvail,
            ramLowMemory = ramLow,
            batteryPercent = batPct,
            batteryCharging = batCharging,
            batteryChargeSource = batSource,
            batteryTempCelsius = batTemp,
            batteryVoltageMv = batVoltage,
            batteryHealthLabel = batHealth,
            networkConnected = netConnected,
            networkType = netType,
            networkValidated = netValidated,
            networkDownstreamKbps = downstreamKbps,
            bluetoothSupported = btSupported,
            bluetoothEnabled = btEnabled,
            bluetoothPermissionMissing = btMissingPerm,
            mediaVolumePercent = volPct,
            ringerModeLabel = ringerLabel,
            isPowerSaveMode = powerSave,
            thermalStatusLabel = thermalLabel,
            uptimeMillis = SystemClock.elapsedRealtime()
        )
    }

    fun readCompactSummary(context: Context): String {
        return formatCompactPromptLine(readSnapshot(context))
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 MB"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.1f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.0f MB", bytes / mb)
            else -> String.format(Locale.US, "%.0f KB", bytes / kb)
        }
    }

    fun formatUptime(uptimeMillis: Long): String {
        val totalMinutes = (uptimeMillis / 60_000L).coerceAtLeast(0L)
        val days = totalMinutes / (24L * 60L)
        val hours = (totalMinutes % (24L * 60L)) / 60L
        val minutes = totalMinutes % 60L
        return buildString {
            if (days > 0) append("${days}d ")
            if (days > 0 || hours > 0) append("${hours}h ")
            append("${minutes}m")
        }.trim()
    }

    fun formatCompactPromptLine(s: DeviceTelemetrySnapshot): String {
        val batText = if (s.batteryPercent >= 0) {
            val tempSuffix = s.batteryTempCelsius?.let { String.format(Locale.US, " %.1f°C", it) }.orEmpty()
            "${s.batteryPercent}% (${s.batteryChargeSource}$tempSuffix)"
        } else "N/D"
        val netText = if (s.networkConnected) s.networkType else "Sin red"
        return "Dispositivo físico: ${s.deviceModel} (Android ${s.androidVersion}) | " +
            "Almacenamiento libre: ${formatBytes(s.internalAvailableBytes)}/${formatBytes(s.internalTotalBytes)} | " +
            "RAM libre: ${formatBytes(s.ramAvailableBytes)}/${formatBytes(s.ramTotalBytes)} | " +
            "Batería: $batText | Red: $netText | Térmica: ${s.thermalStatusLabel}"
    }

    fun formatReport(
        s: DeviceTelemetrySnapshot,
        queryType: DeviceStatusQueryType,
        receiptCode: String? = null
    ): String {
        val opSuffix = receiptCode?.let { " ($it)" }.orEmpty()
        return when (queryType) {
            DeviceStatusQueryType.STORAGE -> buildString {
                append("Almacenamiento del dispositivo$opSuffix:\n")
                append("• Interno libre: ${formatBytes(s.internalAvailableBytes)} de ${formatBytes(s.internalTotalBytes)} ")
                append("(${s.internalUsedPercent}% usado, ${formatBytes(s.internalUsedBytes)} ocupados)")
                if (s.externalStorageTotalBytes != null && s.externalStorageAvailableBytes != null) {
                    append("\n• Almacenamiento externo libre: ${formatBytes(s.externalStorageAvailableBytes)} de ${formatBytes(s.externalStorageTotalBytes)}")
                }
            }
            DeviceStatusQueryType.RAM -> buildString {
                append("Memoria RAM del dispositivo$opSuffix:\n")
                append("• Disponible: ${formatBytes(s.ramAvailableBytes)} de ${formatBytes(s.ramTotalBytes)} ")
                append("(${s.ramUsedPercent}% en uso, ${formatBytes(s.ramUsedBytes)} ocupados)")
                if (s.ramLowMemory) {
                    append("\n• Aviso: el sistema reporta presión de memoria baja.")
                }
            }
            DeviceStatusQueryType.BATTERY -> buildString {
                val pct = if (s.batteryPercent >= 0) "${s.batteryPercent}%" else "No disponible"
                append("Batería del dispositivo$opSuffix:\n")
                append("• Carga: $pct · ${s.batteryChargeSource} · Salud: ${s.batteryHealthLabel}")
                val tempStr = s.batteryTempCelsius?.let { String.format(Locale.US, "%.1f °C", it) }
                val voltStr = s.batteryVoltageMv?.let { "${it} mV" }
                if (tempStr != null || voltStr != null) {
                    append("\n• Sensores: ")
                    append(listOfNotNull(tempStr?.let { "Temperatura $it" }, voltStr?.let { "Voltaje $it" }).joinToString(" · "))
                }
                if (s.isPowerSaveMode) {
                    append("\n• Ahorro de batería activado.")
                }
            }
            DeviceStatusQueryType.NETWORK -> buildString {
                append("Estado de conectividad$opSuffix:\n")
                if (s.networkConnected) {
                    val validLabel = if (s.networkValidated) "validada con acceso a internet" else "conectada sin validación de internet"
                    append("• Red activa: ${s.networkType} ($validLabel)")
                    s.networkDownstreamKbps?.let { kbps ->
                        val mbps = kbps / 1000.0
                        append("\n• Enlace estimado de bajada: ${String.format(Locale.US, "%.1f Mbps", mbps)}")
                    }
                } else {
                    append("• Sin conexión de red activa.")
                }
            }
            DeviceStatusQueryType.BLUETOOTH -> buildString {
                val status = when {
                    !s.bluetoothSupported -> "No soportado en este hardware"
                    s.bluetoothPermissionMissing -> "Permiso Bluetooth pendiente en el sistema"
                    s.bluetoothEnabled == true -> "Activado"
                    else -> "Desactivado"
                }
                append("Estado de Bluetooth$opSuffix: $status.")
            }
            DeviceStatusQueryType.FULL_STATUS -> buildString {
                val batPct = if (s.batteryPercent >= 0) "${s.batteryPercent}%" else "N/D"
                val batTemp = s.batteryTempCelsius?.let { String.format(Locale.US, " · %.1f °C", it) }.orEmpty()
                val netStr = if (s.networkConnected) {
                    val bw = s.networkDownstreamKbps?.let { String.format(Locale.US, " (%.1f Mbps)", it / 1000.0) }.orEmpty()
                    "${s.networkType}$bw"
                } else {
                    "Desconectada"
                }
                val btStr = when {
                    !s.bluetoothSupported -> "No soportado"
                    s.bluetoothPermissionMissing -> "Sin permiso"
                    s.bluetoothEnabled == true -> "Activado"
                    else -> "Desactivado"
                }
                append("Estado físico del dispositivo$opSuffix:\n")
                append("• Equipo: ${s.deviceModel} · Android ${s.androidVersion} (API ${s.sdkInt}) · ${s.cpuCores} núcleos (${s.cpuAbi}) · ${s.screenResolutionPx}\n")
                append("• Almacenamiento interno: ${formatBytes(s.internalAvailableBytes)} libres de ${formatBytes(s.internalTotalBytes)} (${s.internalUsedPercent}% usado)")
                if (s.externalStorageTotalBytes != null && s.externalStorageAvailableBytes != null) {
                    append("\n• Almacenamiento externo: ${formatBytes(s.externalStorageAvailableBytes)} libres de ${formatBytes(s.externalStorageTotalBytes)}")
                }
                append("\n• Memoria RAM: ${formatBytes(s.ramAvailableBytes)} libres de ${formatBytes(s.ramTotalBytes)} (${s.ramUsedPercent}% usada)")
                if (s.ramLowMemory) append(" [Memoria baja]")
                append("\n• Batería: $batPct (${s.batteryChargeSource}$batTemp · Salud: ${s.batteryHealthLabel})")
                append("\n• Red: $netStr · Bluetooth: $btStr\n")
                append("• Energía y audio: Térmica ${s.thermalStatusLabel} · Ahorro ${if (s.isPowerSaveMode) "Sí" else "No"} · Volumen multimedia ${s.mediaVolumePercent}% (${s.ringerModeLabel}) · Encendido ${formatUptime(s.uptimeMillis)}")
            }
        }
    }
}
