package com.example.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DevicesOther
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ChatViewModel
import com.example.manager.DeviceControlAction
import com.example.manager.NearbyConnectionState
import com.example.manager.NearbyDevice
import com.example.manager.NearbyDeviceCategory
import com.example.manager.NearbyDevicesManager
import com.example.manager.NearbyTransport
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.BackgroundDark
import com.example.ui.theme.DarkCardBg
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusGreen
import com.example.ui.theme.StatusRed
import com.example.ui.theme.TextPrincipal

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NearbyDevicesTabContent(
    viewModel: ChatViewModel,
    onRequestNearbyPermissions: () -> Unit
) {
    val context = LocalContext.current
    val devices by viewModel.nearbyDevices.collectAsStateWithLifecycle()
    val allDevicesCount by viewModel.allNearbyDevicesCount.collectAsStateWithLifecycle()
    val selectedCategory by viewModel.selectedDeviceCategory.collectAsStateWithLifecycle()
    val hasPermissions by viewModel.hasNearbyPermissions.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanningNearbyDevices.collectAsStateWithLifecycle()
    val isMeshActive by viewModel.isAetherMeshActive.collectAsStateWithLifecycle()
    val statusMessage by viewModel.nearbyStatusMessage.collectAsStateWithLifecycle()
    val commandLogs by viewModel.nearbyCommandLogs.collectAsStateWithLifecycle()

    var inspectedDevice by remember { mutableStateOf<NearbyDevice?>(null) }
    var showPrintDialog by remember { mutableStateOf(false) }
    var printInputText by remember { mutableStateOf("Documento emitido por Aether desde Android.") }
    var showWolDialog by remember { mutableStateOf(false) }
    var wolMacInput by remember { mutableStateOf("") }

    val wifiEnabled = remember(isScanning, devices) { NearbyDevicesManager.isWifiEnabled(context) }
    val btEnabled = remember(isScanning, devices) { NearbyDevicesManager.isBluetoothEnabled(context) }
    val usbActive = remember(devices) {
        devices.any { it.transport == NearbyTransport.USB } || NearbyDevicesManager.isUsbCablePluggedToHost(context)
    }

    LaunchedEffect(Unit) {
        viewModel.refreshNearbyPermissions(context)
        viewModel.scanUsbDevices()
        if (allDevicesCount == 0 && NearbyDevicesManager.hasAnyNearbyPermission(context)) {
            viewModel.scanNearbyDevices()
        }
    }

    val currentInspectedDevice = inspectedDevice?.let { selected ->
        devices.find { it.id == selected.id } ?: selected
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp)
        ) {
            // Permission prompt banner when needed
            if (!hasPermissions) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                        border = BorderStroke(1.dp, StatusAmber.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.DevicesOther,
                                    contentDescription = "Permisos de dispositivos cercanos",
                                    tint = StatusAmber,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "PERMISOS DE CONECTIVIDAD REQUERIDOS",
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = StatusAmber,
                                    fontSize = 12.sp
                                )
                            }
                            Text(
                                text = "Para detectar y controlar teléfonos, impresoras, Smart TVs y relojes cercanos por Wi-Fi Direct, mDNS, UPnP y Bluetooth/BLE, concede los permisos de dispositivos cercanos.",
                                color = TextPrincipal.copy(alpha = 0.85f),
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp
                            )
                            Button(
                                onClick = onRequestNearbyPermissions,
                                colors = ButtonDefaults.buttonColors(containerColor = AccentCyan),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("grant_nearby_permissions_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Wifi,
                                    contentDescription = null,
                                    tint = BackgroundDark
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "CONCEDER PERMISOS DE CONEXIÓN",
                                    color = BackgroundDark,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }

            // Radio status + Main Radar Control Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                    border = BorderStroke(0.5.dp, AccentCyan.copy(alpha = 0.28f)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "RADAR DE DISPOSITIVOS CERCANOS",
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = AccentCyan,
                                    fontSize = 12.sp,
                                    letterSpacing = 1.sp
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "USB / Mini-USB · Wi-Fi mDNS · UPnP/SSDP · Wi-Fi Direct · Bluetooth",
                                    color = TextPrincipal.copy(alpha = 0.65f),
                                    fontSize = 10.5.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            Surface(
                                color = AccentCyan.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(0.5.dp, AccentCyan.copy(alpha = 0.4f))
                            ) {
                                Text(
                                    text = "$allDevicesCount DETECTADOS",
                                    color = AccentCyan,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        // Radio & USB telemetry pills
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                RadioBadge(
                                    icon = Icons.Default.Wifi,
                                    label = if (wifiEnabled) "WI-FI ACTIVO" else "WI-FI APAGADO",
                                    active = wifiEnabled,
                                    modifier = Modifier.weight(1f)
                                )
                                RadioBadge(
                                    icon = Icons.Default.Bluetooth,
                                    label = if (btEnabled) "BT ACTIVO" else "BT APAGADO",
                                    active = btEnabled,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                RadioBadge(
                                    icon = Icons.Default.Usb,
                                    label = if (usbActive) "USB / MINI-USB ACTIVO" else "USB EN ESPERA",
                                    active = usbActive,
                                    modifier = Modifier.weight(1f)
                                )
                                RadioBadge(
                                    icon = Icons.Default.Hub,
                                    label = if (isMeshActive) "P2P VISIBLE" else "P2P REPOSO",
                                    active = isMeshActive,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        // Primary Scan + USB quick detect + Aether Mesh toggle
                        Button(
                            onClick = { viewModel.scanNearbyDevices() },
                            enabled = !isScanning,
                            colors = ButtonDefaults.buttonColors(containerColor = AccentCyan),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("scan_nearby_devices_button")
                        ) {
                            if (isScanning) {
                                CircularProgressIndicator(
                                    color = BackgroundDark,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "ESCANEANDO USB, WI-FI Y BT...",
                                    color = BackgroundDark,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Radar,
                                    contentDescription = "Escanear cercanos",
                                    tint = BackgroundDark
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "ESCANEAR DISPOSITIVOS CERCANOS",
                                    color = BackgroundDark,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = { viewModel.scanUsbDevices() },
                            border = BorderStroke(
                                1.dp,
                                if (usbActive) StatusGreen else AccentCyan.copy(alpha = 0.5f)
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (usbActive) StatusGreen.copy(alpha = 0.1f) else Color.Transparent
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("scan_usb_devices_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Usb,
                                contentDescription = "Detectar y conectar USB o Mini-USB",
                                tint = if (usbActive) StatusGreen else AccentCyan
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "DETECTAR Y CONECTAR USB / MINI-USB",
                                color = if (usbActive) StatusGreen else AccentCyan,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        }

                        OutlinedButton(
                            onClick = { viewModel.toggleAetherMeshServer() },
                            border = BorderStroke(
                                1.dp,
                                if (isMeshActive) StatusGreen else AccentCyan.copy(alpha = 0.45f)
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (isMeshActive) StatusGreen.copy(alpha = 0.12f) else Color.Transparent
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("toggle_aether_mesh_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Hub,
                                contentDescription = "Modo visible Aether LAN",
                                tint = if (isMeshActive) StatusGreen else AccentCyan
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isMeshActive) {
                                    "MODO VISIBLE AETHER ACTIVO (PUERTO ${NearbyDevicesManager.AETHER_P2P_PORT})"
                                } else {
                                    "ACTIVAR MODO VISIBLE AETHER (LAN P2P)"
                                },
                                color = if (isMeshActive) StatusGreen else AccentCyan,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        }

                        // Quick universal tools row: Print, Cast Settings, Wake-on-LAN
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showPrintDialog = true },
                                border = BorderStroke(0.8.dp, AccentCyan.copy(alpha = 0.4f)),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("quick_android_print_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Print,
                                    contentDescription = null,
                                    tint = AccentCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "IMPRIMIR CON ANDROID",
                                    color = TextPrincipal,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.5.sp
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    try {
                                        val intent = Intent(Settings.ACTION_CAST_SETTINGS).apply {
                                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                        }
                                        context.startActivity(intent)
                                    } catch (_: Exception) {
                                    }
                                },
                                border = BorderStroke(0.8.dp, AccentCyan.copy(alpha = 0.4f)),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("quick_cast_settings_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Cast,
                                    contentDescription = null,
                                    tint = AccentCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "CAST / PANTALLA",
                                    color = TextPrincipal,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.5.sp
                                )
                            }

                            OutlinedButton(
                                onClick = { showWolDialog = true },
                                border = BorderStroke(0.8.dp, StatusAmber.copy(alpha = 0.45f)),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("quick_wol_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PowerSettingsNew,
                                    contentDescription = null,
                                    tint = StatusAmber,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "WAKE-ON-LAN",
                                    color = StatusAmber,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.5.sp
                                )
                            }
                        }
                    }
                }
            }

            // Status Notification Banner
            item {
                AnimatedVisibility(visible = !statusMessage.isNullOrBlank()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = AccentCyan.copy(alpha = 0.1f)),
                        border = BorderStroke(0.8.dp, AccentCyan.copy(alpha = 0.35f)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = statusMessage ?: "",
                                color = TextPrincipal,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { viewModel.clearNearbyStatusMessage() },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Cerrar aviso",
                                    tint = AccentCyan
                                )
                            }
                        }
                    }
                }
            }

            // Category Filter Chips
            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp)
                ) {
                    item {
                        FilterChip(
                            selected = selectedCategory == null,
                            onClick = { viewModel.setNearbyCategoryFilter(null) },
                            label = {
                                Text(
                                    text = "Todos ($allDevicesCount)",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AccentCyan,
                                selectedLabelColor = BackgroundDark,
                                containerColor = DarkCardBg,
                                labelColor = TextPrincipal
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("filter_category_all")
                        )
                    }
                    items(NearbyDeviceCategory.values().toList()) { category ->
                        FilterChip(
                            selected = selectedCategory == category,
                            onClick = { viewModel.setNearbyCategoryFilter(category) },
                            leadingIcon = {
                                Icon(
                                    imageVector = categoryIcon(category),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = category.label,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AccentCyan,
                                selectedLabelColor = BackgroundDark,
                                selectedLeadingIconColor = BackgroundDark,
                                containerColor = DarkCardBg,
                                labelColor = TextPrincipal,
                                iconColor = AccentCyan
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("filter_category_${category.name.lowercase()}")
                        )
                    }
                }
            }

            // Device list or Empty state
            if (devices.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                        border = BorderStroke(0.5.dp, AccentCyan.copy(alpha = 0.2f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Router,
                                contentDescription = "Sin dispositivos",
                                tint = AccentCyan.copy(alpha = 0.6f),
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = if (selectedCategory == null) {
                                    "NO HAY DISPOSITIVOS INDEXADOS TODAVÍA"
                                } else {
                                    "NINGÚN DISPOSITIVO EN '${selectedCategory?.label?.uppercase()}'"
                                },
                                color = TextPrincipal,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                            Text(
                                text = "Pulsa 'ESCANEAR DISPOSITIVOS CERCANOS' con Wi-Fi o Bluetooth encendidos. También puedes imprimir documentos del sistema o despertar equipos vía Wake-on-LAN desde los botones superiores.",
                                color = TextPrincipal.copy(alpha = 0.65f),
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )
                        }
                    }
                }
            } else {
                items(devices, key = { it.id }) { device ->
                    NearbyDeviceCard(
                        device = device,
                        onConnectToggle = {
                            if (device.connectionState == NearbyConnectionState.CONNECTED) {
                                viewModel.disconnectNearbyDevice(device)
                            } else {
                                viewModel.connectNearbyDevice(device)
                            }
                        },
                        onOpenConsole = { inspectedDevice = device },
                        onQuickShortcut = { action ->
                            when (action) {
                                DeviceControlAction.PRINT_TEXT -> {
                                    viewModel.executeNearbyDeviceCommand(
                                        device,
                                        DeviceControlAction.PRINT_TEXT,
                                        "Documento de prueba enviado por Aether a ${device.name}"
                                    )
                                }
                                else -> viewModel.executeNearbyDeviceCommand(device, action)
                            }
                        }
                    )
                }
            }

            // Recent command logs
            if (commandLogs.isNotEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                        border = BorderStroke(0.5.dp, AccentCyan.copy(alpha = 0.2f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "REGISTRO DE ÓRDENES DE CONTROL RECIENTES",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = AccentCyan,
                                fontSize = 11.sp
                            )
                            commandLogs.take(6).forEach { log ->
                                Text(
                                    text = log,
                                    color = TextPrincipal.copy(alpha = 0.8f),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.5.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Device Control Console Modal
    currentInspectedDevice?.let { device ->
        DeviceControlConsoleDialog(
            device = device,
            onDismiss = { inspectedDevice = null },
            onExecuteCommand = { action, payload ->
                viewModel.executeNearbyDeviceCommand(device, action, payload)
            }
        )
    }

    // Quick Android System Print Dialog
    if (showPrintDialog) {
        AlertDialog(
            onDismissRequest = { showPrintDialog = false },
            containerColor = DarkCardBg,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.border(1.dp, AccentCyan.copy(alpha = 0.4f), RoundedCornerShape(16.dp)),
            title = {
                Text(
                    text = "IMPRIMIR CON ANDROID",
                    color = AccentCyan,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Escribe el texto o informe que deseas enviar a cualquier impresora Wi-Fi/Mopria detectada por el sistema:",
                        color = TextPrincipal.copy(alpha = 0.8f),
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = printInputText,
                        onValueChange = { printInputText = it },
                        label = { Text("Contenido del documento") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AccentCyan,
                            unfocusedBorderColor = AccentCyan.copy(alpha = 0.4f),
                            focusedTextColor = TextPrincipal,
                            unfocusedTextColor = TextPrincipal,
                            focusedLabelColor = AccentCyan
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("android_print_text_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.printCustomTextViaAndroid("Documento Aether", printInputText)
                        showPrintDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentCyan),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("IMPRIMIR", color = BackgroundDark, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showPrintDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("CANCELAR", color = StatusRed)
                }
            }
        )
    }

    // Quick Wake-on-LAN Dialog
    if (showWolDialog) {
        AlertDialog(
            onDismissRequest = { showWolDialog = false },
            containerColor = DarkCardBg,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.border(1.dp, StatusAmber.copy(alpha = 0.4f), RoundedCornerShape(16.dp)),
            title = {
                Text(
                    text = "DESPERTAR EQUIPO (WAKE-ON-LAN)",
                    color = StatusAmber,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Introduce la dirección MAC de la TV, ordenador o consola en tu red local Wi-Fi (ej. AA:BB:CC:DD:EE:FF):",
                        color = TextPrincipal.copy(alpha = 0.8f),
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = wolMacInput,
                        onValueChange = { wolMacInput = it },
                        placeholder = { Text("AA:BB:CC:DD:EE:FF") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = StatusAmber,
                            unfocusedBorderColor = StatusAmber.copy(alpha = 0.4f),
                            focusedTextColor = TextPrincipal,
                            unfocusedTextColor = TextPrincipal
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("wol_mac_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.sendWakeOnLanToMac(wolMacInput)
                        showWolDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusAmber),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("ENVIAR PAQUETE MÁGICO", color = BackgroundDark, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showWolDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("CANCELAR", color = StatusRed)
                }
            }
        )
    }
}

@Composable
private fun RadioBadge(
    icon: ImageVector,
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val tint = if (active) StatusGreen else TextPrincipal.copy(alpha = 0.45f)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(BackgroundDark)
            .border(0.6.dp, tint.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(14.dp)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            color = tint,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 9.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NearbyDeviceCard(
    device: NearbyDevice,
    onConnectToggle: () -> Unit,
    onOpenConsole: () -> Unit,
    onQuickShortcut: (DeviceControlAction) -> Unit
) {
    val isConnected = device.connectionState == NearbyConnectionState.CONNECTED
    val isConnecting = device.connectionState == NearbyConnectionState.CONNECTING
    val isUnreachable = device.connectionState == NearbyConnectionState.UNREACHABLE
    val stateColor = when (device.connectionState) {
        NearbyConnectionState.CONNECTED -> StatusGreen
        NearbyConnectionState.CONNECTING -> StatusAmber
        NearbyConnectionState.UNREACHABLE, NearbyConnectionState.ERROR -> StatusRed
        NearbyConnectionState.DISCOVERED -> AccentCyan
    }

    val quickAction = when {
        device.category == NearbyDeviceCategory.STORAGE -> DeviceControlAction.USB_OPEN_STORAGE to "Explorar USB"
        device.transport == NearbyTransport.USB && device.category == NearbyDeviceCategory.COMPUTER ->
            DeviceControlAction.USB_SETTINGS to "Modo USB"
        device.category == NearbyDeviceCategory.PRINTER -> DeviceControlAction.PRINT_TEXT to "Imprimir prueba"
        device.category == NearbyDeviceCategory.TV -> DeviceControlAction.TV_PLAY to "Play TV"
        device.category == NearbyDeviceCategory.WATCH -> DeviceControlAction.BLE_FIND_VIBRATE to "Vibrar"
        device.category == NearbyDeviceCategory.PHONE -> DeviceControlAction.SEND_TEXT_MESSAGE to "Mensaje"
        device.category == NearbyDeviceCategory.AUDIO -> DeviceControlAction.TV_PLAY to "Play/Pause"
        else -> DeviceControlAction.PING_TEST to "Ping"
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = DarkCardBg),
        border = BorderStroke(
            width = if (isConnected) 1.dp else 0.5.dp,
            color = if (isConnected) StatusGreen.copy(alpha = 0.55f) else AccentCyan.copy(alpha = 0.25f)
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("nearby_device_card_${device.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(stateColor.copy(alpha = 0.14f))
                        .border(0.8.dp, stateColor.copy(alpha = 0.45f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = categoryIcon(device.category),
                        contentDescription = device.category.label,
                        tint = stateColor,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = device.name,
                        color = TextPrincipal,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append(device.category.label)
                            append(" · ")
                            append(device.transport.label)
                            if (device.manufacturer.isNotBlank()) {
                                append(" · ")
                                append(device.manufacturer)
                            }
                        },
                        color = AccentCyan.copy(alpha = 0.85f),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    color = stateColor.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(0.5.dp, stateColor.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = device.connectionState.label.uppercase(),
                        color = stateColor,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.5.sp,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                    )
                }
            }

            // Network / Radio details row
            val metaParts = buildList {
                if (device.host.isNotBlank()) {
                    val portsList = device.ports.ifEmpty { listOfNotNull(device.port.takeIf { it > 0 }) }
                    val portSuffix = if (portsList.isNotEmpty()) " (puertos: ${portsList.joinToString(", ")})" else ""
                    add("Host: ${device.host}$portSuffix")
                }
                if (device.services.isNotEmpty()) {
                    add("Servicios: ${device.services.joinToString(", ")}")
                }
                if (device.usbVendorId != null && device.usbProductId != null) {
                    add(String.format("USB VID:%04X PID:%04X", device.usbVendorId, device.usbProductId))
                }
                if (device.usbFunctionMode.isNotBlank()) {
                    add("Modo: ${device.usbFunctionMode}")
                }
                if (device.macAddress.isNotBlank()) {
                    add("MAC: ${device.macAddress}")
                }
                if (device.rssi != null) {
                    add("Señal: ${device.rssi} dBm")
                }
                if (device.batteryPercent != null) {
                    add("Batería: ${device.batteryPercent}%")
                }
                if (device.isPaired) {
                    add("Emparejado")
                }
            }
            if (metaParts.isNotEmpty()) {
                Text(
                    text = metaParts.joinToString("  ·  "),
                    color = TextPrincipal.copy(alpha = 0.65f),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp
                )
            }

            if (device.lastActionStatus.isNotBlank()) {
                Text(
                    text = device.lastActionStatus,
                    color = if (isUnreachable) StatusRed else StatusGreen.copy(alpha = 0.9f),
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp
                )
            }

            if (isUnreachable) {
                Surface(
                    color = StatusRed.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(0.6.dp, StatusRed.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No accesible en la red — acciones deshabilitadas",
                        color = StatusRed,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.5.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            } else {
                // Action Buttons
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = onConnectToggle,
                        enabled = !isConnecting,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isConnected) StatusRed.copy(alpha = 0.18f) else AccentCyan,
                            contentColor = if (isConnected) StatusRed else BackgroundDark
                        ),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("connect_device_${device.id}")
                    ) {
                        Icon(
                            imageVector = if (isConnected) Icons.Default.LinkOff else Icons.Default.Link,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isConnecting) "CONECTANDO..." else if (isConnected) "DESCONECTAR" else "CONECTAR",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        )
                    }

                    OutlinedButton(
                        onClick = onOpenConsole,
                        border = BorderStroke(0.8.dp, AccentCyan.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("control_console_${device.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = null,
                            tint = AccentCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "CONTROLAR",
                            color = AccentCyan,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        )
                    }

                    OutlinedButton(
                        onClick = { onQuickShortcut(quickAction.first) },
                        border = BorderStroke(0.8.dp, StatusAmber.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("quick_action_${device.id}")
                    ) {
                        Icon(
                            imageVector = actionIcon(quickAction.first),
                            contentDescription = null,
                            tint = StatusAmber,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = quickAction.second.uppercase(),
                            color = StatusAmber,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.5.sp
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeviceControlConsoleDialog(
    device: NearbyDevice,
    onDismiss: () -> Unit,
    onExecuteCommand: (DeviceControlAction, String) -> Unit
) {
    var payloadInput by remember(device.id) { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DarkCardBg,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth(0.95f)
            .border(1.dp, AccentCyan.copy(alpha = 0.45f), RoundedCornerShape(16.dp)),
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
                        imageVector = categoryIcon(device.category),
                        contentDescription = device.category.label,
                        tint = AccentCyan
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = device.name,
                            color = TextPrincipal,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${device.category.label} · ${device.transport.label}",
                            color = AccentCyan,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Cerrar consola"
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (device.lastActionStatus.isNotBlank()) {
                    Surface(
                        color = BackgroundDark,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(0.5.dp, StatusGreen.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = device.lastActionStatus,
                            color = StatusGreen,
                            fontSize = 11.5.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                // Payload input when device can print, message, or receive WOL
                val needsTextPayload = device.capabilities.any {
                    it == DeviceControlAction.PRINT_TEXT ||
                        it == DeviceControlAction.PRINT_SYSTEM_SPOOLER ||
                        it == DeviceControlAction.SEND_TEXT_MESSAGE ||
                        it == DeviceControlAction.SHARE_NEARBY ||
                        it == DeviceControlAction.WAKE_ON_LAN
                }
                if (needsTextPayload) {
                    OutlinedTextField(
                        value = payloadInput,
                        onValueChange = { payloadInput = it },
                        label = {
                            Text(
                                text = when (device.category) {
                                    NearbyDeviceCategory.PRINTER -> "Texto a imprimir (opcional)"
                                    NearbyDeviceCategory.PHONE -> "Mensaje a enviar al teléfono"
                                    else -> "Mensaje o MAC Wake-on-LAN (opcional)"
                                },
                                fontSize = 11.sp
                            )
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AccentCyan,
                            unfocusedBorderColor = AccentCyan.copy(alpha = 0.35f),
                            focusedTextColor = TextPrincipal,
                            unfocusedTextColor = TextPrincipal,
                            focusedLabelColor = AccentCyan
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("console_payload_input")
                    )
                }

                HorizontalDivider(color = TextPrincipal.copy(alpha = 0.1f))

                if (device.connectionState == NearbyConnectionState.UNREACHABLE) {
                    Text(
                        text = "HOST NO ACCESIBLE: La conexión falló y las acciones están deshabilitadas.",
                        color = StatusRed,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                } else {
                    Text(
                        text = "COMANDOS DISPONIBLES:",
                        color = AccentCyan,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        device.capabilities.forEach { action ->
                            OutlinedButton(
                                onClick = { onExecuteCommand(action, payloadInput) },
                                border = BorderStroke(0.8.dp, AccentCyan.copy(alpha = 0.45f)),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("console_action_${action.name.lowercase()}")
                            ) {
                                Icon(
                                    imageVector = actionIcon(action),
                                    contentDescription = action.label,
                                    tint = AccentCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = action.label,
                                    color = TextPrincipal,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = AccentCyan),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("LISTO", color = BackgroundDark, fontWeight = FontWeight.Bold)
            }
        }
    )
}

private fun categoryIcon(category: NearbyDeviceCategory): ImageVector {
    return when (category) {
        NearbyDeviceCategory.PHONE -> Icons.Default.Smartphone
        NearbyDeviceCategory.PRINTER -> Icons.Default.Print
        NearbyDeviceCategory.TV -> Icons.Default.Tv
        NearbyDeviceCategory.WATCH -> Icons.Default.Watch
        NearbyDeviceCategory.AUDIO -> Icons.Default.Headphones
        NearbyDeviceCategory.COMPUTER -> Icons.Default.Computer
        NearbyDeviceCategory.STORAGE -> Icons.Default.Storage
        NearbyDeviceCategory.IOT -> Icons.Default.Router
    }
}

private fun actionIcon(action: DeviceControlAction): ImageVector {
    return when (action) {
        DeviceControlAction.CONNECT -> Icons.Default.Link
        DeviceControlAction.DISCONNECT -> Icons.Default.LinkOff
        DeviceControlAction.PING_TEST -> Icons.Default.NetworkCheck
        DeviceControlAction.PRINT_TEXT, DeviceControlAction.PRINT_SYSTEM_SPOOLER -> Icons.Default.Print
        DeviceControlAction.TV_PLAY -> Icons.Default.PlayArrow
        DeviceControlAction.TV_PAUSE -> Icons.Default.Pause
        DeviceControlAction.TV_STOP -> Icons.Default.Stop
        DeviceControlAction.TV_VOL_UP -> Icons.AutoMirrored.Filled.VolumeUp
        DeviceControlAction.TV_VOL_DOWN -> Icons.AutoMirrored.Filled.VolumeDown
        DeviceControlAction.TV_MUTE -> Icons.AutoMirrored.Filled.VolumeOff
        DeviceControlAction.TV_HOME -> Icons.Default.Home
        DeviceControlAction.TV_POWER, DeviceControlAction.WAKE_ON_LAN -> Icons.Default.PowerSettingsNew
        DeviceControlAction.CAST_SETTINGS -> Icons.Default.Cast
        DeviceControlAction.BLE_READ_BATTERY -> Icons.Default.BatteryChargingFull
        DeviceControlAction.BLE_FIND_VIBRATE -> Icons.Default.Vibration
        DeviceControlAction.SEND_TEXT_MESSAGE, DeviceControlAction.SHARE_NEARBY -> Icons.Default.Share
        DeviceControlAction.OPEN_WEB_PANEL -> Icons.Default.OpenInBrowser
        DeviceControlAction.USB_OPEN_STORAGE -> Icons.Default.FolderOpen
        DeviceControlAction.USB_REQUEST_PERMISSION -> Icons.Default.Usb
        DeviceControlAction.USB_SETTINGS -> Icons.Default.Settings
    }
}
