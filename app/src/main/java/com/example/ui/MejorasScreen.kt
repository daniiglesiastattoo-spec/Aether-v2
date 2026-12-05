package com.example.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ChatViewModel
import com.example.model.EvolutionProposal
import com.example.model.PrStatus
import com.example.model.ProposalStatus
import com.example.model.PullRequestRecordEntity
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.BackgroundDark
import com.example.ui.theme.DarkCardBg
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusGreen
import com.example.ui.theme.StatusRed
import com.example.ui.theme.TextPrincipal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MejorasTabContent(viewModel: ChatViewModel) {
    val proposals by viewModel.evolutionProposals.collectAsStateWithLifecycle()
    val policy by viewModel.selfEditPolicy.collectAsStateWithLifecycle()
    val auditEntries by viewModel.auditLogEntries.collectAsStateWithLifecycle()
    val auditChain by viewModel.auditChainStatus.collectAsStateWithLifecycle()
    val backups by viewModel.patchBackups.collectAsStateWithLifecycle()
    val coreIntegrity by viewModel.coreIntegrityStatus.collectAsStateWithLifecycle()
    val dynamicLayerStatus by viewModel.dynamicLayerStatus.collectAsStateWithLifecycle()
    val pullRequests by viewModel.pullRequests.collectAsStateWithLifecycle()
    val tokenMeta by viewModel.gitHubTokenMetadata.collectAsStateWithLifecycle()
    val repoConfig by viewModel.gitHubRepoConfig.collectAsStateWithLifecycle()
    val statusMsg by viewModel.improvementsStatusMessage.collectAsStateWithLifecycle()
    val isRunning by viewModel.isRunningImprovementAction.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    val dateFmt = remember { SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()) }

    var repoOwnerInput by remember { mutableStateOf(repoConfig.owner) }
    var repoNameInput by remember { mutableStateOf(repoConfig.repo) }
    var baseBranchInput by remember { mutableStateOf(repoConfig.baseBranch) }
    var tokenInput by remember { mutableStateOf("") }
    var tokenExpiryInput by remember { mutableStateOf(tokenMeta.expiresAtIso) }

    LaunchedEffect(repoConfig) {
        repoOwnerInput = repoConfig.owner
        repoNameInput = repoConfig.repo
        baseBranchInput = repoConfig.baseBranch
    }
    LaunchedEffect(tokenMeta.expiresAtIso) {
        if (tokenExpiryInput.isBlank() && tokenMeta.expiresAtIso.isNotBlank()) {
            tokenExpiryInput = tokenMeta.expiresAtIso
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        if (!coreIntegrity.valid || policy.coreTampered) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = StatusRed.copy(alpha = 0.16f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, StatusRed, RoundedCornerShape(12.dp))
                        .testTag("core_tampered_alert")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = "Alerta de núcleo inmutable",
                            tint = StatusRed,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "BLOQUEO DE SEGURIDAD: NÚCLEO INMUTABLE ALTERADO",
                                color = StatusRed,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = coreIntegrity.summary.ifBlank { policy.coreTamperDetail },
                                color = TextPrincipal,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                }
            }
        }

        // 1. Panel de Control y Seguridad
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.6.dp, AccentCyan.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Security,
                            contentDescription = "Control de autoedición",
                            tint = AccentCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "GESTOR DE APROBACIÓN Y CONTROL (VÍA A)",
                            color = AccentCyan,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            letterSpacing = 1.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = if (coreIntegrity.valid) {
                            "Núcleo inmutable: VERIFICADO | Watchdog: ${policy.bootFailuresSinceChange}/2 fallos arranque"
                        } else {
                            "Núcleo inmutable: COMPROMETIDO — autoedición bloqueada"
                        },
                        color = if (coreIntegrity.valid) StatusGreen else StatusRed,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "Capa dinámica: ${if (dynamicLayerStatus.valid) "v${dynamicLayerStatus.bundleVersion} OK" else "BLOQUEADA"} | Contrato ${dynamicLayerStatus.contractVersion.ifBlank { "1.0" }} | ${dynamicLayerStatus.engineLabel}",
                        color = if (dynamicLayerStatus.valid) AccentCyan.copy(alpha = 0.9f) else StatusRed,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        modifier = Modifier.testTag("dynamic_layer_status_text")
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Autoedición controlada (apagada por defecto)",
                                color = TextPrincipal,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                            Text(
                                text = "Incluso activada, ningún parche se aplica sin pulsar Aprobar y Validar.",
                                color = TextPrincipal.copy(alpha = 0.6f),
                                fontSize = 11.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = policy.selfEditEnabled,
                            onCheckedChange = { viewModel.toggleSelfEditEnabled(it) },
                            enabled = coreIntegrity.valid && !policy.emergencyStopActive,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = BackgroundDark,
                                checkedTrackColor = StatusGreen,
                                uncheckedTrackColor = Color(0xFF1D2636)
                            ),
                            modifier = Modifier.testTag("self_edit_master_switch")
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Límite diario
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Límite diario: ${policy.appliedTodayCount}/${policy.maxChangesPerDay} cambios hoy",
                            color = TextPrincipal.copy(alpha = 0.85f),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(
                                onClick = { viewModel.updateMaxChangesPerDay(policy.maxChangesPerDay - 1) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("-", color = AccentCyan, fontWeight = FontWeight.Bold)
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            OutlinedButton(
                                onClick = { viewModel.updateMaxChangesPerDay(policy.maxChangesPerDay + 1) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("+", color = AccentCyan, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { viewModel.scanEvolutionProposalsNow() },
                            enabled = !isRunning,
                            colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BackgroundDark),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("scan_proposals_button")
                        ) {
                            if (isRunning) {
                                CircularProgressIndicator(color = BackgroundDark, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            } else {
                                Icon(Icons.Default.Refresh, contentDescription = "Escanear propuestas", modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("ESCANEAR", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            }
                        }

                        if (!policy.emergencyStopActive) {
                            Button(
                                onClick = { viewModel.triggerEmergencyStop() },
                                colors = ButtonDefaults.buttonColors(containerColor = StatusRed, contentColor = Color.White),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("emergency_stop_button")
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = "Parada de emergencia", modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("PARADA EMERGENCIA", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                            }
                        } else {
                            OutlinedButton(
                                onClick = { viewModel.clearEmergencyStop() },
                                border = BorderStroke(1.dp, StatusAmber),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("clear_emergency_stop_button")
                            ) {
                                Text("REARMAR", color = StatusAmber, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            }
                        }
                    }

                    if (!statusMsg.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(BackgroundDark)
                                .border(0.5.dp, AccentCyan.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                                .padding(10.dp)
                        ) {
                            Text(
                                text = statusMsg ?: "",
                                color = TextPrincipal,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.5.sp
                            )
                        }
                    }
                }
            }
        }

        // 1B. Publicador de PR y CI (Vía B — Kotlin vía GitHub + Actions + Play)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.6.dp, StatusAmber.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Key,
                            contentDescription = "Publicador de Pull Requests Vía B",
                            tint = StatusAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "PUBLICADOR DE PR Y CI (VÍA B · GITHUB)",
                            color = StatusAmber,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            letterSpacing = 1.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (tokenMeta.configured) {
                            "Token fine-grained: ACTIVO (${tokenMeta.maskedPreview}) | Almacén: ${tokenMeta.storageBackend}" +
                                (if (tokenMeta.expiresAtIso.isNotBlank()) " | Caduca: ${tokenMeta.expiresAtIso}" else "")
                        } else {
                            "Token fine-grained: NO CONFIGURADO | Almacén: Android Keystore AES-256-GCM"
                        },
                        color = if (tokenMeta.configured) StatusGreen else StatusAmber,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        modifier = Modifier.testTag("github_token_status_text")
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "Solo https://api.github.com | Permisos token: Contents (R/W), Pull requests (R/W), Actions/Checks (Read). SIN merge ni workflows.",
                        color = TextPrincipal.copy(alpha = 0.65f),
                        fontSize = 10.5.sp
                    )

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = repoOwnerInput,
                            onValueChange = { repoOwnerInput = it },
                            label = { Text("Owner", fontSize = 11.sp) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AccentCyan,
                                unfocusedBorderColor = TextPrincipal.copy(alpha = 0.25f),
                                focusedTextColor = TextPrincipal,
                                unfocusedTextColor = TextPrincipal
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = repoNameInput,
                            onValueChange = { repoNameInput = it },
                            label = { Text("Repo", fontSize = 11.sp) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AccentCyan,
                                unfocusedBorderColor = TextPrincipal.copy(alpha = 0.25f),
                                focusedTextColor = TextPrincipal,
                                unfocusedTextColor = TextPrincipal
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = baseBranchInput,
                            onValueChange = { baseBranchInput = it },
                            label = { Text("Base", fontSize = 11.sp) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AccentCyan,
                                unfocusedBorderColor = TextPrincipal.copy(alpha = 0.25f),
                                focusedTextColor = TextPrincipal,
                                unfocusedTextColor = TextPrincipal
                            ),
                            modifier = Modifier.weight(0.75f)
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = tokenInput,
                            onValueChange = { tokenInput = it },
                            label = { Text("Fine-grained PAT", fontSize = 11.sp) },
                            placeholder = { Text(if (tokenMeta.configured) "Ya guardado (escribe para rotar)" else "github_pat_...", fontSize = 11.sp) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = StatusAmber,
                                unfocusedBorderColor = TextPrincipal.copy(alpha = 0.25f),
                                focusedTextColor = TextPrincipal,
                                unfocusedTextColor = TextPrincipal
                            ),
                            modifier = Modifier
                                .weight(1.4f)
                                .testTag("github_pat_input")
                        )
                        OutlinedTextField(
                            value = tokenExpiryInput,
                            onValueChange = { tokenExpiryInput = it },
                            label = { Text("Caducidad", fontSize = 11.sp) },
                            placeholder = { Text("YYYY-MM-DD", fontSize = 11.sp) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = StatusAmber,
                                unfocusedBorderColor = TextPrincipal.copy(alpha = 0.25f),
                                focusedTextColor = TextPrincipal,
                                unfocusedTextColor = TextPrincipal
                            ),
                            modifier = Modifier.weight(0.9f)
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                viewModel.saveGitHubTokenAndRepo(
                                    tokenInput = tokenInput,
                                    expiresAtIso = tokenExpiryInput,
                                    owner = repoOwnerInput,
                                    repo = repoNameInput,
                                    baseBranch = baseBranchInput
                                )
                                tokenInput = ""
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = StatusAmber, contentColor = BackgroundDark),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("save_github_config_button")
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = "Guardar en Keystore", modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("GUARDAR EN KEYSTORE", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                        }
                        if (tokenMeta.configured) {
                            OutlinedButton(
                                onClick = { viewModel.clearGitHubToken() },
                                border = BorderStroke(1.dp, StatusRed.copy(alpha = 0.7f)),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("clear_github_token_button")
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Borrar token", tint = StatusRed, modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Límite diario PRs (Vía B): ${policy.prsOpenedTodayCount}/${policy.maxPrsPerDay} hoy",
                            color = TextPrincipal.copy(alpha = 0.85f),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(
                                onClick = { viewModel.updateMaxPrsPerDay(policy.maxPrsPerDay - 1) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("-", color = StatusAmber, fontWeight = FontWeight.Bold)
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            OutlinedButton(
                                onClick = { viewModel.updateMaxPrsPerDay(policy.maxPrsPerDay + 1) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("+", color = StatusAmber, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // 1C. Pull Requests Vía B y estado de CI
        item {
            Text(
                text = "PULL REQUESTS Y CI — VÍA B (${pullRequests.size})",
                color = StatusAmber,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 1.sp
            )
        }

        if (pullRequests.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Sin Pull Requests abiertos aún. Las propuestas Kotlin ('REQUIERE_RECOMPILACION') muestran el botón para abrir un PR en GitHub.",
                        color = TextPrincipal.copy(alpha = 0.65f),
                        fontSize = 11.5.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        } else {
            items(pullRequests, key = { it.id }) { pr ->
                PullRequestStatusCard(
                    pr = pr,
                    isBusy = isRunning,
                    onOpenInBrowser = {
                        if (pr.prUrl.startsWith("https://github.com/")) {
                            try {
                                uriHandler.openUri(pr.prUrl)
                            } catch (_: Exception) {
                                Toast.makeText(context, pr.prUrl, Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onRefreshCi = { viewModel.refreshPullRequestCi(pr.id) },
                    onAttemptCiFix = { viewModel.attemptCiFixForPr(pr.id) }
                )
            }
        }

        // 2. Propuestas de EvolutionScanner
        item {
            Text(
                text = "PROPUESTAS DE MEJORA (${proposals.size})",
                color = AccentCyan,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 1.sp
            )
        }

        if (proposals.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No hay propuestas registradas todavía. Pulsa ESCANEAR para analizar el estado real y generar propuestas pendientes de tu aprobación.",
                        color = TextPrincipal.copy(alpha = 0.65f),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        } else {
            items(proposals, key = { it.id }) { proposal ->
                val linkedPr = pullRequests.firstOrNull { it.proposalId == proposal.id }
                ProposalReviewCard(
                    proposal = proposal,
                    linkedPr = linkedPr,
                    canApplyRuntime = policy.selfEditEnabled && !policy.emergencyStopActive && coreIntegrity.valid,
                    canPublishViaB = tokenMeta.configured && !policy.emergencyStopActive && coreIntegrity.valid && !isRunning,
                    onPreValidate = { viewModel.preValidateProposalDryRun(proposal.id) },
                    onApprove = { viewModel.approveProposal(proposal.id) },
                    onReject = { viewModel.rejectProposal(proposal.id) },
                    onApply = { viewModel.applyApprovedProposal(proposal.id) },
                    onOpenGitHubPr = { viewModel.publishPullRequestForProposal(proposal.id) },
                    onCopyKotlinDiff = {
                        val copyText = buildString {
                            appendLine("# Parche Kotlin para revisar manualmente (Vía B)")
                            appendLine("# Propuesta #${proposal.id}: ${proposal.titulo}")
                            appendLine("# Archivo objetivo: ${proposal.targetFile}")
                            appendLine("# Justificación: ${proposal.problema} -> ${proposal.propuesta}")
                            appendLine()
                            appendLine(proposal.diffText)
                        }
                        clipboard.setText(AnnotatedString(copyText))
                        Toast.makeText(context, "Diff e instrucciones copiadas al portapapeles", Toast.LENGTH_SHORT).show()
                    }
                )
            }
        }

        // 3. Versiones guardadas y Rollback manual (últimas 10)
        item {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "ROLLBACK MANUAL — ÚLTIMAS ${backups.size}/10 VERSIONES",
                color = AccentCyan,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 1.sp
            )
        }

        if (backups.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Aún no existen copias de seguridad versionadas. Se crean automáticamente antes de aplicar cualquier cambio aprobado.",
                        color = TextPrincipal.copy(alpha = 0.6f),
                        fontSize = 11.5.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        } else {
            items(backups, key = { it.id }) { backup ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(0.5.dp, StatusAmber.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "v${backup.versionNumber} · ${backup.targetFile}",
                                color = TextPrincipal,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                            Text(
                                text = "${dateFmt.format(Date(backup.createdAtMs))} · ${if (backup.isStable) "Estable" else "En observación"} · SHA ${backup.previousContentSha256.take(10)}",
                                color = TextPrincipal.copy(alpha = 0.6f),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = { viewModel.rollbackToBackup(backup.id) },
                            border = BorderStroke(1.dp, StatusAmber.copy(alpha = 0.7f)),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("rollback_backup_${backup.id}")
                        ) {
                            Icon(Icons.Default.Restore, contentDescription = "Revertir versión", tint = StatusAmber, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("REVERTIR", color = StatusAmber, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // 4. Registro de Auditoría Encadenado SHA-256
        item {
            Spacer(modifier = Modifier.height(4.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        0.8.dp,
                        if (auditChain.valid) StatusGreen.copy(alpha = 0.35f) else StatusRed,
                        RoundedCornerShape(12.dp)
                    )
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(
                                imageVector = Icons.Default.History,
                                contentDescription = "Registro de auditoría",
                                tint = if (auditChain.valid) StatusGreen else StatusRed,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "AUDITORÍA ENCADENADA (${auditEntries.size})",
                                color = if (auditChain.valid) StatusGreen else StatusRed,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        }
                        IconButton(
                            onClick = { viewModel.verifyAuditChainNow() },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("verify_audit_chain_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = "Verificar cadena de hashes",
                                tint = AccentCyan
                            )
                        }
                    }
                    Text(
                        text = auditChain.reason,
                        color = if (auditChain.valid) StatusGreen.copy(alpha = 0.9f) else StatusRed,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                }
            }
        }

        items(auditEntries.take(25), key = { "${it.id}_${it.seq}" }) { entry ->
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.4.dp, AccentCyan.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(
                        text = "#${entry.seq} · ${entry.eventType} · ${entry.actor}",
                        color = AccentCyan,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                    Text(
                        text = "${dateFmt.format(Date(entry.timestampMs))} | prev:${entry.previousHash.take(8)} -> hash:${entry.entryHash.take(10)}",
                        color = TextPrincipal.copy(alpha = 0.55f),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp
                    )
                    if (entry.detail.isNotBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = entry.detail,
                            color = TextPrincipal.copy(alpha = 0.88f),
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }

        // 5. Sección honesta: Qué NO hace esto
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0D1420)),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.6.dp, TextPrincipal.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Build,
                            contentDescription = "Límites técnicos",
                            tint = StatusAmber,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "QUÉ NO HACE ESTE SISTEMA (LÍMITES REALES)",
                            color = StatusAmber,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.5.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "• Vía A solo edita archivos permitidos en filesDir/dynamic y configuración local tras tu aprobación vinculada al SHA-256 del diff, re-sellando manifest.json.\n" +
                            "• Vía B nunca compila ni instala APKs en el teléfono: crea rama, commit y PR en GitHub; solo el usuario puede revisar y hacer merge en GitHub.\n" +
                            "• El token de GitHub carece de permisos para hacer merge o tocar .github/workflows/; ante fallo de CI, AETHER intenta como máximo 3 commits correctores y se detiene.\n" +
                            "• No existe auto-aprobación ni omisión del núcleo inmutable.",
                        color = TextPrincipal.copy(alpha = 0.78f),
                        fontSize = 11.sp,
                        lineHeight = 1.45.em
                    )
                }
            }
        }
    }
}

@Composable
private fun PullRequestStatusCard(
    pr: PullRequestRecordEntity,
    isBusy: Boolean,
    onOpenInBrowser: () -> Unit,
    onRefreshCi: () -> Unit,
    onAttemptCiFix: () -> Unit
) {
    val prColor = when (pr.status) {
        PrStatus.CI_PASSED, PrStatus.MERGED -> StatusGreen
        PrStatus.CI_FAILED, PrStatus.STOPPED_MAX_RETRIES, PrStatus.ERROR -> StatusRed
        PrStatus.CLOSED -> TextPrincipal.copy(alpha = 0.55f)
        else -> StatusAmber
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = DarkCardBg),
        modifier = Modifier
            .fillMaxWidth()
            .border(0.8.dp, prColor.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .testTag("pr_status_card_${pr.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "PR #${pr.prNumber} · ${pr.headBranch} -> ${pr.baseBranch}",
                    color = AccentCyan,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(prColor.copy(alpha = 0.18f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = pr.status,
                        color = prColor,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Archivo: ${pr.targetFile} | SHA: ${pr.headSha.take(8)} | Intentos fix CI: ${pr.fixAttempts}/${pr.maxFixAttempts}",
                color = TextPrincipal.copy(alpha = 0.7f),
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )

            if (pr.touchesImmutableCore) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "AVISO: Toca núcleo inmutable. El CI exigirá etiqueta 'core-change-approved' y tu aprobación.",
                    color = StatusRed,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp
                )
            }

            if (pr.ciSummary.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = pr.ciSummary,
                    color = TextPrincipal.copy(alpha = 0.9f),
                    fontSize = 11.5.sp
                )
            }

            if (pr.lastFailureLog.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(BackgroundDark)
                        .border(0.5.dp, StatusRed.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                        .padding(8.dp)
                ) {
                    Text(
                        text = pr.lastFailureLog,
                        color = StatusRed.copy(alpha = 0.95f),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onRefreshCi,
                    enabled = !isBusy,
                    border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("refresh_pr_ci_${pr.id}")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Actualizar estado CI", tint = AccentCyan, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("ESTADO CI", color = AccentCyan, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                }

                if (pr.status == PrStatus.CI_FAILED && pr.fixAttempts < pr.maxFixAttempts) {
                    Button(
                        onClick = onAttemptCiFix,
                        enabled = !isBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = StatusAmber, contentColor = BackgroundDark),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("fix_pr_ci_${pr.id}")
                    ) {
                        Text("FIX CI (${pr.fixAttempts + 1}/${pr.maxFixAttempts})", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                    }
                } else if (pr.prUrl.isNotBlank()) {
                    OutlinedButton(
                        onClick = onOpenInBrowser,
                        border = BorderStroke(1.dp, StatusGreen.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("open_pr_github_${pr.id}")
                    ) {
                        Icon(Icons.Default.OpenInBrowser, contentDescription = "Abrir PR en GitHub", tint = StatusGreen, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("VER PR", color = StatusGreen, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProposalReviewCard(
    proposal: EvolutionProposal,
    linkedPr: PullRequestRecordEntity?,
    canApplyRuntime: Boolean,
    canPublishViaB: Boolean,
    onPreValidate: () -> Unit,
    onApprove: () -> Unit,
    onReject: () -> Unit,
    onApply: () -> Unit,
    onOpenGitHubPr: () -> Unit,
    onCopyKotlinDiff: () -> Unit
) {
    val statusUpper = proposal.estado.uppercase()
    val statusColor = when (statusUpper) {
        ProposalStatus.APPLIED -> StatusGreen
        ProposalStatus.APPROVED -> AccentCyan
        ProposalStatus.REJECTED, ProposalStatus.AUTO_REJECTED, ProposalStatus.REVERTED -> StatusRed
        ProposalStatus.REQUIRES_RECOMPILE -> StatusAmber
        else -> StatusAmber
    }
    val riskColor = when (proposal.riesgo.lowercase()) {
        "bajo" -> StatusGreen
        "alto" -> StatusRed
        else -> StatusAmber
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = DarkCardBg),
        modifier = Modifier
            .fillMaxWidth()
            .border(0.7.dp, statusColor.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .testTag("proposal_card_${proposal.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "#${proposal.id} · ${proposal.categoria.uppercase()}",
                    color = AccentCyan,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(riskColor.copy(alpha = 0.16f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "RIESGO ${proposal.riesgo.uppercase()}",
                            color = riskColor,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(statusColor.copy(alpha = 0.18f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = statusUpper,
                            color = statusColor,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = proposal.titulo,
                color = TextPrincipal,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.5.sp
            )

            if (proposal.targetFile.isNotBlank()) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "Objetivo: ${proposal.targetFile} | SHA-256 diff: ${proposal.diffSha256.take(12)}",
                    color = TextPrincipal.copy(alpha = 0.65f),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Justificación: ${proposal.problema}\nPropuesta: ${proposal.propuesta}",
                color = TextPrincipal.copy(alpha = 0.85f),
                fontSize = 11.5.sp,
                lineHeight = 1.4.em
            )

            if (proposal.lastTestSummary.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Tests previos / verificación: ${proposal.lastTestSummary}",
                    color = AccentCyan.copy(alpha = 0.9f),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
            }

            if (proposal.diffText.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(BackgroundDark)
                        .border(0.5.dp, TextPrincipal.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                        .horizontalScroll(rememberScrollState())
                        .padding(8.dp)
                ) {
                    Column {
                        proposal.diffText.lines().take(28).forEach { line ->
                            val lineColor = when {
                                line.startsWith("+") && !line.startsWith("+++") -> StatusGreen
                                line.startsWith("-") && !line.startsWith("---") -> StatusRed
                                line.startsWith("@@") -> AccentCyan
                                else -> TextPrincipal.copy(alpha = 0.72f)
                            }
                            Text(
                                text = line,
                                color = lineColor,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = AccentCyan.copy(alpha = 0.12f))
            Spacer(modifier = Modifier.height(10.dp))

            if (proposal.requiresRecompile) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onOpenGitHubPr,
                        enabled = canPublishViaB && linkedPr == null,
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BackgroundDark),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("open_github_pr_${proposal.id}")
                    ) {
                        Icon(Icons.Default.CloudUpload, contentDescription = "Abrir PR en GitHub", modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (linkedPr != null) {
                                "PR #${linkedPr.prNumber} YA ABIERTO (${linkedPr.status})"
                            } else {
                                "ABRIR PR EN GITHUB (VÍA B)"
                            },
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        )
                    }
                    OutlinedButton(
                        onClick = onCopyKotlinDiff,
                        border = BorderStroke(1.dp, StatusAmber.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copiar diff Kotlin", tint = StatusAmber, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("COPIAR DIFF E INSTRUCCIONES (MANUAL)", color = StatusAmber, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (statusUpper in setOf(ProposalStatus.PENDING, "PENDIENTE", "COMUNICADA")) {
                        Button(
                            onClick = onApprove,
                            colors = ButtonDefaults.buttonColors(containerColor = StatusGreen, contentColor = BackgroundDark),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("approve_proposal_${proposal.id}")
                        ) {
                            Icon(Icons.Default.Check, contentDescription = "Aprobar", modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("APROBAR", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.5.sp)
                        }
                        OutlinedButton(
                            onClick = onReject,
                            border = BorderStroke(1.dp, StatusRed.copy(alpha = 0.75f)),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("reject_proposal_${proposal.id}")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Rechazar", tint = StatusRed, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("RECHAZAR", color = StatusRed, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.5.sp)
                        }
                    } else if (statusUpper == ProposalStatus.APPROVED) {
                        OutlinedButton(
                            onClick = onPreValidate,
                            border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text("PRE-VALIDAR", color = AccentCyan, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                        }
                        Button(
                            onClick = onApply,
                            enabled = canApplyRuntime,
                            colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BackgroundDark),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("apply_proposal_${proposal.id}")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = "Aplicar parche", modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("APLICAR", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.5.sp)
                        }
                    } else {
                        OutlinedButton(
                            onClick = onPreValidate,
                            border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Text("RE-EJECUTAR TESTS PREVIOS", color = AccentCyan, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                        }
                    }
                }
            }
        }
    }
}
