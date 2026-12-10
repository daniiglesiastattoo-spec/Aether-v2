package com.example

import com.example.manager.CameraCommandIntent
import com.example.manager.CameraCommandParser
import com.example.manager.DeviceStatusIntentParser
import com.example.manager.DeviceStatusQueryType
import com.example.manager.DeviceTelemetryManager
import com.example.manager.DeviceTelemetrySnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceTelemetryAndCameraIntentTest {

    private fun sampleSnapshot(): DeviceTelemetrySnapshot = DeviceTelemetrySnapshot(
        deviceModel = "Xiaomi Redmi Note 13",
        androidVersion = "14",
        sdkInt = 34,
        cpuAbi = "arm64-v8a",
        cpuCores = 8,
        screenResolutionPx = "1080×2400",
        internalTotalBytes = 128L * 1024L * 1024L * 1024L,
        internalAvailableBytes = 42L * 1024L * 1024L * 1024L,
        externalStorageTotalBytes = null,
        externalStorageAvailableBytes = null,
        ramTotalBytes = 8L * 1024L * 1024L * 1024L,
        ramAvailableBytes = 3L * 1024L * 1024L * 1024L,
        ramLowMemory = false,
        batteryPercent = 82,
        batteryCharging = true,
        batteryChargeSource = "Cargando (USB)",
        batteryTempCelsius = 31.4f,
        batteryVoltageMv = 4180,
        batteryHealthLabel = "Buena",
        networkConnected = true,
        networkType = "Wi-Fi",
        networkValidated = true,
        networkDownstreamKbps = 45000,
        bluetoothSupported = true,
        bluetoothEnabled = true,
        bluetoothPermissionMissing = false,
        mediaVolumePercent = 65,
        ringerModeLabel = "Normal",
        isPowerSaveMode = false,
        thermalStatusLabel = "Normal",
        uptimeMillis = (3L * 60L + 25L) * 60_000L
    )

    @Test
    fun cameraParserRecognizesMiraEstoAbreCamaraMiraAlrededor() {
        val miraEsto = CameraCommandParser.parse("mira ésto")
        assertNotNull(miraEsto)
        assertEquals(CameraCommandIntent.OPEN_AND_DESCRIBE, miraEsto?.intent)

        val miraEstoSinTilde = CameraCommandParser.parse("mira esto")
        assertNotNull(miraEstoSinTilde)
        assertEquals(CameraCommandIntent.OPEN_AND_DESCRIBE, miraEstoSinTilde?.intent)

        val abreCamara = CameraCommandParser.parse("abre la cámara")
        assertNotNull(abreCamara)
        assertEquals(CameraCommandIntent.OPEN_AND_DESCRIBE, abreCamara?.intent)

        val miraAlrededor = CameraCommandParser.parse("mira alrededor")
        assertNotNull(miraAlrededor)
        assertEquals(CameraCommandIntent.OPEN_AND_DESCRIBE, miraAlrededor?.intent)
        assertTrue(miraAlrededor?.visionFocusPrompt?.contains("entorno alrededor", ignoreCase = true) == true)

        val chatDescribe = CameraCommandParser.parse("abre la cámara y dime qué marca es esa botella")
        assertNotNull(chatDescribe)
        assertEquals(CameraCommandIntent.OPEN_AND_DESCRIBE, chatDescribe?.intent)
        assertTrue(chatDescribe?.visionFocusPrompt?.contains("marca") == true)
    }

    @Test
    fun cameraParserDistinguishesNativeCameraAppAndIgnoresGallery() {
        val nativeApp = CameraCommandParser.parse("abre la cámara física")
        assertNotNull(nativeApp)
        assertEquals(CameraCommandIntent.OPEN_EXTERNAL_CAMERA_APP, nativeApp?.intent)

        assertNull(CameraCommandParser.parse("mira las fotos de la galería"))
        assertNull(CameraCommandParser.parse("abre YouTube"))
        assertNull(CameraCommandParser.parse("describe las imágenes guardadas"))
    }

    @Test
    fun deviceStatusParserRoutesFullAndSubsystemQueries() {
        assertEquals(DeviceStatusQueryType.FULL_STATUS, DeviceStatusIntentParser.parse("lee el estado del dispositivo"))
        assertEquals(DeviceStatusQueryType.FULL_STATUS, DeviceStatusIntentParser.parse("estado del dispositivo y almacenamiento"))
        assertEquals(DeviceStatusQueryType.STORAGE, DeviceStatusIntentParser.parse("cuánto almacenamiento tengo libre"))
        assertEquals(DeviceStatusQueryType.RAM, DeviceStatusIntentParser.parse("cuánta memoria RAM disponible hay"))
        assertEquals(DeviceStatusQueryType.BATTERY, DeviceStatusIntentParser.parse("nivel de batería"))
        assertEquals(DeviceStatusQueryType.NETWORK, DeviceStatusIntentParser.parse("estado del wifi"))
        assertEquals(DeviceStatusQueryType.BLUETOOTH, DeviceStatusIntentParser.parse("estado del bluetooth"))

        assertNull(DeviceStatusIntentParser.parse("busca dispositivos bluetooth cercanos"))
        assertNull(DeviceStatusIntentParser.parse("abre la cámara"))
    }

    @Test
    fun telemetryFormatterOutputsRealMetricsInSpanish() {
        val snap = sampleSnapshot()
        val full = DeviceTelemetryManager.formatReport(snap, DeviceStatusQueryType.FULL_STATUS, "OP-0123")
        assertTrue(full.contains("OP-0123"))
        assertTrue(full.contains("Xiaomi Redmi Note 13"))
        assertTrue(full.contains("42.0 GB libres de 128.0 GB"))
        assertTrue(full.contains("3.0 GB libres de 8.0 GB"))
        assertTrue(full.contains("82%"))
        assertTrue(full.contains("Wi-Fi (45.0 Mbps)"))
        assertTrue(full.contains("3h 25m"))

        val storage = DeviceTelemetryManager.formatReport(snap, DeviceStatusQueryType.STORAGE, "OP-0124")
        assertTrue(storage.contains("42.0 GB de 128.0 GB"))
        assertTrue(storage.contains("67% usado"))

        val compact = DeviceTelemetryManager.formatCompactPromptLine(snap)
        assertTrue(compact.startsWith("Dispositivo físico: Xiaomi Redmi Note 13"))
        assertTrue(compact.contains("42.0 GB/128.0 GB"))
        assertTrue(compact.contains("82%"))
    }
}
