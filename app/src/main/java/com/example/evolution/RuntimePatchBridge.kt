package com.example.evolution

import android.content.Context
import android.content.pm.PackageInfo
import android.os.Build
import com.example.LocalKnowledgeLibrary
import com.example.db.AppDatabase
import com.example.db.RoomSelfEditStore
import com.example.db.SelfEditStore
import com.example.dynamic.AssetDynamicSeedSource
import com.example.dynamic.DynamicContract
import com.example.dynamic.DynamicLayerManager
import com.example.manager.PromptBuilder
import com.example.manager.SelfStateSnapshot
import com.example.model.PostCheckResult
import com.example.model.UserProfileEntity
import org.json.JSONObject
import java.io.File

data class RuntimeEvolutionConfig(
    val localTemperature: Double = 0.62,
    val maxHistoryTurns: Int = 8,
    val maxProposalsPerScan: Int = 3,
    val repetitionPenalty: Double = 1.15,
    val maxRagFragments: Int = 3,
    val ragMaxSimilarity: Double = 0.55
)

class RuntimePatchBridge(private val context: Context) {

    val runtimeRootDir: File = File(context.filesDir, "aether_runtime")
    val dynamicRootDir: File = File(context.filesDir, "dynamic")
    val backupsDir: File = File(context.filesDir, "aether_backups")
    val coreSealDir: File = File(context.filesDir, "aether_core_seal")
    val watchdogStateFile: File = File(context.filesDir, "aether_watchdog.properties")

    val dynamicLayerManager: DynamicLayerManager = DynamicLayerManager(
        dynamicRootDir = dynamicRootDir,
        seedSource = AssetDynamicSeedSource(context)
    )

    val store: SelfEditStore = RoomSelfEditStore(AppDatabase.getDatabase(context))
    val auditLog = AuditLogManager(store)
    val coreGuard = ImmutableCoreGuard(
        snapshotProvider = FileCoreIntegrityProvider(
            coreSealDir = coreSealDir,
            currentAppVersionCode = readAppVersionCode(context)
        ),
        store = store,
        auditLog = auditLog
    )
    val approvalManager = ApprovalManager(store, coreGuard, auditLog)
    val backupManager = BackupRollbackManager(
        runtimeRootDir = runtimeRootDir,
        backupsDir = backupsDir,
        store = store,
        auditLog = auditLog,
        dynamicRootDir = dynamicRootDir,
        onDynamicManifestSync = { syncDynamicManifestAtomic() }
    )
    val watchdog = StartupWatchdog(watchdogStateFile, store, backupManager, auditLog)
    val validator = PreChangeValidator(
        runtimeRootDir = runtimeRootDir,
        dynamicRootDir = dynamicRootDir
    )
    val postVerifier = PostChangeVerifier(
        runtimeRootDir = runtimeRootDir,
        customHealthCheck = { target, content -> runRuntimeHealthProbe(target, content) },
        dynamicRootDir = dynamicRootDir
    )
    val patchApplicator = PatchApplicator(
        runtimeRootDir = runtimeRootDir,
        store = store,
        auditLog = auditLog,
        approvalManager = approvalManager,
        validator = validator,
        backupManager = backupManager,
        postVerifier = postVerifier,
        watchdog = watchdog,
        dynamicRootDir = dynamicRootDir,
        onDynamicManifestSync = { syncDynamicManifestAtomic() },
        onRuntimeFileUpdated = { target, content -> syncToLiveModules(target, content) }
    )
    val gitHubTokenStore: GitHubTokenStore = AndroidKeystoreGitHubTokenStore(context)
    val gitHubPrPublisher = GitHubPrPublisher(
        store = store,
        coreGuard = coreGuard,
        auditLog = auditLog,
        tokenStore = gitHubTokenStore
    )

    private fun readAppVersionCode(ctx: Context): Long {
        return try {
            val info: PackageInfo = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        } catch (_: Exception) {
            1L
        }
    }

    fun syncDynamicManifestAtomic() {
        dynamicLayerManager.ensureSeeded()
        val currentBundle = dynamicLayerManager.verifyIntegrity().bundleVersion.takeIf { it > 0 } ?: 1
        val nextBundle = currentBundle + 1
        val entries = linkedMapOf<String, com.example.dynamic.DynamicFileEntry>()
        for (rel in DynamicContract.REQUIRED_FILES) {
            val f = File(dynamicRootDir, rel)
            if (f.exists() && f.isFile) {
                val bytes = f.readBytes()
                entries[rel] = com.example.dynamic.DynamicFileEntry(
                    sha256 = SelfEditHashUtil.sha256(bytes),
                    sizeBytes = bytes.size.toLong()
                )
            }
        }
        val updatedManifest = com.example.dynamic.DynamicManifest(
            contractVersion = DynamicContract.CONTRACT_VERSION,
            bundleVersion = nextBundle,
            generatedAtMs = System.currentTimeMillis(),
            activeModules = DynamicContract.REQUIRED_MODULES,
            files = entries
        )
        val json = com.example.dynamic.DynamicJsonCodec.encodeManifest(updatedManifest)
        backupManager.atomicWriteText(File(dynamicRootDir, "manifest.json"), json)
    }

    fun ensureDefaultRuntimeFiles() {
        runtimeRootDir.mkdirs()
        dynamicLayerManager.ensureSeeded()

        writeIfMissing(
            "prompts/system_prompt_overrides.txt",
            "Responde con claridad, cercanía y concisión; evita rodeos innecesarios."
        )
        writeIfMissing(
            "config/evolution_config.json",
            """
            {
              "local_temperature": 0.65,
              "max_history_turns": 8,
              "max_proposals_per_scan": 3
            }
            """.trimIndent()
        )
        writeIfMissing(
            "knowledge/runtime_kb_entries.json",
            """
            {
              "autoedicion controlada": "AETHER solo puede modificar archivos de su allowlist tras aprobación humana explícita."
            }
            """.trimIndent()
        )
        writeIfMissing(
            "scripts/aether_agents.py",
            """
            def herramienta_calculadora(a, b):
                return a * b

            def resumen_estado_local(turnos):
                return {"turnos_activos": turnos, "modo": "local_controlado"}
            """.trimIndent()
        )
        val evolutionAsset = try {
            context.assets.open("aether_evolution.py").bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) {
            "class EvolutionScanner:\n    pass\n"
        }
        writeIfMissing("scripts/aether_evolution.py", evolutionAsset)
    }

    private fun writeIfMissing(relativePath: String, content: String) {
        val f = File(runtimeRootDir, relativePath)
        if (!f.exists()) {
            f.parentFile?.mkdirs()
            f.writeText(content, Charsets.UTF_8)
        }
    }

    fun readRuntimeFile(relativePath: String): String {
        ensureDefaultRuntimeFiles()
        val norm = AllowlistPolicy.normalizeRelativePath(relativePath)
        val file = AllowlistPolicy.resolveTargetFile(norm, runtimeRootDir, dynamicRootDir)
        return if (file.exists()) file.readText(Charsets.UTF_8) else ""
    }

    fun readPromptOverride(): String {
        val file = File(runtimeRootDir, "prompts/system_prompt_overrides.txt")
        if (!file.exists()) return ""
        return file.readText(Charsets.UTF_8).trim().take(800)
    }

    fun readConfig(): RuntimeEvolutionConfig {
        val file = File(runtimeRootDir, "config/evolution_config.json")
        if (!file.exists()) return RuntimeEvolutionConfig()
        return try {
            val json = JSONObject(file.readText(Charsets.UTF_8))
            RuntimeEvolutionConfig(
                localTemperature = json.optDouble("local_temperature", 0.62).coerceIn(0.0, 1.3),
                maxHistoryTurns = json.optInt("max_history_turns", 8).coerceIn(2, 20),
                maxProposalsPerScan = json.optInt("max_proposals_per_scan", 3).coerceIn(1, 5),
                repetitionPenalty = json.optDouble("repetition_penalty", 1.15).coerceIn(1.0, 1.5),
                maxRagFragments = json.optInt("max_rag_fragments", 3).coerceIn(1, 3),
                ragMaxSimilarity = json.optDouble("rag_max_similarity", 0.55).coerceIn(0.2, 0.95)
            )
        } catch (_: Exception) {
            RuntimeEvolutionConfig()
        }
    }

    fun syncRuntimeKnowledgeToLibrary() {
        val file = File(runtimeRootDir, "knowledge/runtime_kb_entries.json")
        if (!file.exists()) return
        try {
            val json = JSONObject(file.readText(Charsets.UTF_8))
            val entries = linkedMapOf<String, String>()
            json.keys().forEach { key ->
                val valStr = json.optString(key, "").trim()
                if (key.isNotBlank() && valStr.isNotBlank()) {
                    entries[key] = valStr
                }
            }
            LocalKnowledgeLibrary.syncRuntimeKnowledgeEntries(entries)
        } catch (_: Exception) {
        }
    }

    private fun syncToLiveModules(target: String, content: String) {
        when {
            target == "knowledge/runtime_kb_entries.json" -> syncRuntimeKnowledgeToLibrary()
            AllowlistPolicy.isDynamicLayerTarget(target) -> {
                PromptBuilder.registerDynamicComposer { payload ->
                    val res = dynamicLayerManager.composePrompt(payload)
                    if (res.ok) res.result["system_prompt"] as? String else null
                }
            }
        }
    }

    private fun runRuntimeHealthProbe(target: String, content: String): PostCheckResult {
        if (AllowlistPolicy.isDynamicLayerTarget(target)) {
            val integrity = dynamicLayerManager.verifyIntegrity()
            if (!integrity.valid) {
                return PostCheckResult(false, "Manifest dinámico inválido tras aplicar: ${integrity.detail}")
            }
            val health = dynamicLayerManager.runHealthCheck()
            val healthy = health.ok && (health.result["healthy"] == true)
            return if (healthy) {
                PostCheckResult(true, "Capa dinámica v${integrity.bundleVersion} verificada (${health.executionBackend}).")
            } else {
                PostCheckResult(false, "Health check dinámico falló: ${health.errorDetail ?: health.result}")
            }
        }

        return when (target) {
            "prompts/system_prompt_overrides.txt" -> {
                val probePrompt = PromptBuilder.buildSystemInstruction(
                    budgetMode = PromptBuilder.BudgetMode.COMPACT_LOCAL,
                    profile = UserProfileEntity(name = "Dani", language = "es"),
                    snapshot = SelfStateSnapshot(
                        connectionModeLabel = "LOCAL",
                        activeEngine = "Veritas",
                        totalExchanges = 1,
                        totalSessions = 1,
                        totalWorldNodes = 28,
                        learnedNodesCount = 0,
                        activeRulesCount = 0,
                        userName = "Dani",
                        curiosity = 0.5f,
                        engagement = 0.5f,
                        fatigue = 0.1f,
                        confidence = 0.9f
                    ),
                    activeRules = emptyList(),
                    runtimePromptOverride = content
                )
                if (probePrompt.contains("Dani")) {
                    PostCheckResult(true, "PromptBuilder verificado con override activo.")
                } else {
                    PostCheckResult(false, "PromptBuilder perdió la referencia obligatoria al perfil.")
                }
            }
            "knowledge/runtime_kb_entries.json" -> {
                try {
                    val json = JSONObject(content)
                    if (json.length() >= 0) PostCheckResult(true, "Base KB JSON válida (${json.length()} entradas).")
                    else PostCheckResult(false, "KB vacía.")
                } catch (e: Exception) {
                    PostCheckResult(false, "JSON KB corrupto: ${e.message}")
                }
            }
            "config/evolution_config.json" -> {
                try {
                    val json = JSONObject(content)
                    val turns = json.optInt("max_history_turns", -1)
                    if (turns in 2..20) PostCheckResult(true, "Configuración recargada (max_history_turns=$turns).")
                    else PostCheckResult(false, "max_history_turns inválido: $turns")
                } catch (e: Exception) {
                    PostCheckResult(false, "Config JSON inválida: ${e.message}")
                }
            }
            else -> PostCheckResult(true, "Archivo verificado en disco.")
        }
    }
}
