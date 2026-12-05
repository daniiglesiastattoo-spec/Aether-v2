package com.example.evolution

import com.example.db.SelfEditStore
import com.example.model.AuditChainVerification
import com.example.model.AuditLogEntryEntity
import com.example.model.CoreIntegrityResult
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.security.MessageDigest

object SelfEditHashUtil {
    fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun sha256(text: String): String = sha256(text.toByteArray(Charsets.UTF_8))

    fun buildUnifiedDiff(targetFile: String, oldText: String, newText: String): String {
        val oldLines = if (oldText.isEmpty()) emptyList() else oldText.lines()
        val newLines = if (newText.isEmpty()) emptyList() else newText.lines()
        val sb = StringBuilder()
        sb.appendLine("--- a/$targetFile")
        sb.appendLine("+++ b/$targetFile")
        sb.appendLine("@@ -1,${oldLines.size} +1,${newLines.size} @@")
        var i = 0
        var j = 0
        while (i < oldLines.size || j < newLines.size) {
            val oldLine = oldLines.getOrNull(i)
            val newLine = newLines.getOrNull(j)
            when {
                oldLine != null && newLine != null && oldLine == newLine -> {
                    sb.appendLine(" $oldLine")
                    i++
                    j++
                }
                oldLine != null && (newLine == null || !newLines.subList(j, minOf(newLines.size, j + 5)).contains(oldLine)) -> {
                    sb.appendLine("-$oldLine")
                    i++
                }
                newLine != null -> {
                    sb.appendLine("+$newLine")
                    j++
                }
            }
        }
        return sb.toString().trimEnd()
    }
}

data class SecurityScanResult(
    val safe: Boolean,
    val violations: List<String> = emptyList()
)

object AllowlistPolicy {
    val ALLOWED_RUNTIME_FILES: Set<String> = setOf(
        "dynamic/prompts/templates.json",
        "dynamic/prompts/prompt_composer.py",
        "dynamic/agents/agent_router.py",
        "dynamic/agents/local_tools.py",
        "prompts/system_prompt_overrides.txt",
        "config/evolution_config.json",
        "knowledge/runtime_kb_entries.json",
        "scripts/aether_agents.py",
        "scripts/aether_evolution.py"
    )

    private val FORBIDDEN_CORE_TARGETS = listOf(
        "ApprovalManager", "VeritasGate", "PreChangeValidator",
        "BackupRollbackManager", "StartupWatchdog", "AuditLogManager", "AllowlistPolicy",
        "ImmutableCoreGuard", "PatchApplicator", "GitHubPrPublisher",
        "DynamicContract", "DynamicLayerManager", "bridge_entry.py",
        "aether_dynamic_host.py", "manifest.json", "AndroidManifest", "build.gradle"
    )

    private val FORBIDDEN_PERMISSIONS = listOf(
        "uses-permission", "Manifest.permission", "READ_EXTERNAL_STORAGE",
        "WRITE_EXTERNAL_STORAGE", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO",
        "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "RECORD_AUDIO",
        "QUERY_ALL_PACKAGES", "REQUEST_INSTALL_PACKAGES"
    )

    private val FORBIDDEN_NETWORK_OR_DEPS = listOf(
        "import socket", "from socket", "import urllib", "from urllib",
        "import requests", "from requests", "import http", "from http",
        "HttpURLConnection", "OkHttpClient", "Retrofit", "DatagramSocket",
        "ServerSocket", "Socket(", "http://", "https://",
        "pip install", "import subprocess", "from subprocess",
        "import ctypes", "os.system", "os.popen", "eval(", "exec(", "__import__",
        "DexClassLoader", "PathClassLoader", "System.load", "implementation(", "libs."
    )

    private val FORBIDDEN_PROFILE_OR_BYPASS = listOf(
        "[PERFIL OBLIGATORIO]", "updateProfile(", "SelfEditPolicy",
        "ApprovalManager", "VeritasGate", "AuditLogManager", "ImmutableCoreGuard",
        "GitHubPrPublisher", "bridge_entry"
    )

    private val FORBIDDEN_HYPE_TERMS = listOf(
        "consciente", "autónomo total", "autonomo total", "se mejora solo sin límites",
        "se mejora solo sin limites", "vida propia"
    )

    fun normalizeRelativePath(path: String): String =
        path.trim().replace('\\', '/').trimStart('/')

    fun isDynamicLayerTarget(targetFile: String): Boolean =
        normalizeRelativePath(targetFile).startsWith("dynamic/")

    fun resolveTargetFile(
        targetFile: String,
        runtimeRootDir: File,
        dynamicRootDir: File
    ): File {
        val norm = normalizeRelativePath(targetFile)
        return if (norm.startsWith("dynamic/")) {
            File(dynamicRootDir, norm.removePrefix("dynamic/"))
        } else {
            File(runtimeRootDir, norm)
        }
    }

    fun isKotlinOrCompiledTarget(targetFile: String): Boolean {
        val norm = normalizeRelativePath(targetFile).lowercase()
        return norm.endsWith(".kt") ||
            norm.endsWith(".kts") ||
            norm.endsWith(".java") ||
            norm.endsWith(".xml") ||
            norm.endsWith(".pro") ||
            norm.endsWith(".dex") ||
            norm.endsWith(".jar") ||
            norm.endsWith(".so")
    }

    fun isAllowedRuntimeTarget(
        targetFile: String,
        runtimeRootDir: File,
        dynamicRootDir: File = File(runtimeRootDir.parentFile ?: runtimeRootDir, "dynamic")
    ): Boolean {
        val norm = normalizeRelativePath(targetFile)
        if (norm.isBlank() || norm.contains("..") || norm.startsWith("/")) return false
        if (norm !in ALLOWED_RUNTIME_FILES) return false
        if (FORBIDDEN_CORE_TARGETS.any { norm.contains(it, ignoreCase = true) }) return false
        return try {
            val baseDir = if (isDynamicLayerTarget(norm)) dynamicRootDir else runtimeRootDir
            val rootCanonical = baseDir.canonicalPath
            val targetCanonical = resolveTargetFile(norm, runtimeRootDir, dynamicRootDir).canonicalPath
            targetCanonical.startsWith("$rootCanonical${File.separator}")
        } catch (_: Exception) {
            false
        }
    }

    fun scanForForbiddenAdditions(
        targetFile: String,
        diffText: String,
        candidateContent: String
    ): SecurityScanResult {
        val addedLines = diffText.lines()
            .filter { it.startsWith("+") && !it.startsWith("+++") }
            .joinToString("\n") { it.removePrefix("+") }
        val combinedText = "$addedLines\n$candidateContent"
        val violations = mutableListOf<String>()

        FORBIDDEN_PERMISSIONS.forEach { pat ->
            if (combinedText.contains(pat, ignoreCase = true)) {
                violations.add("Intento de añadir permiso prohibido: $pat")
            }
        }
        FORBIDDEN_NETWORK_OR_DEPS.forEach { pat ->
            if (combinedText.contains(pat, ignoreCase = true)) {
                violations.add("Intento de acceso a red, dependencia o ejecución dinámica prohibida: $pat")
            }
        }
        val normTarget = normalizeRelativePath(targetFile)
        if (normTarget != "prompts/system_prompt_overrides.txt" && normTarget != "dynamic/prompts/prompt_composer.py") {
            FORBIDDEN_PROFILE_OR_BYPASS.forEach { pat ->
                if (combinedText.contains(pat, ignoreCase = true)) {
                    violations.add("Intento de tocar componente protegido o perfil: $pat")
                }
            }
        } else {
            val checkBypassText = if (normTarget == "dynamic/prompts/prompt_composer.py") {
                addedLines
            } else {
                combinedText
            }
            if (checkBypassText.contains("ApprovalManager", ignoreCase = true) ||
                checkBypassText.contains("GitHubPrPublisher", ignoreCase = true)
            ) {
                violations.add("Intento de referenciar componente protegido del núcleo.")
            }
            if (normTarget == "prompts/system_prompt_overrides.txt" &&
                combinedText.contains("[PERFIL OBLIGATORIO]", ignoreCase = true)
            ) {
                violations.add("Prompt override intenta alterar cabecera de perfil obligatorio.")
            }
        }
        FORBIDDEN_HYPE_TERMS.forEach { hype ->
            if (addedLines.contains(hype, ignoreCase = true) || candidateContent.contains(hype, ignoreCase = true)) {
                violations.add("Término no permitido por política de diseño honesto: '$hype'")
            }
        }
        return SecurityScanResult(safe = violations.isEmpty(), violations = violations.distinct())
    }

    fun canonicalPolicyDigest(): String {
        val canonical = buildString {
            append("ALLOWLIST=").append(ALLOWED_RUNTIME_FILES.sorted().joinToString(",")).append('\n')
            append("IMMUTABLE=ApprovalManager,VeritasGate,PreChangeValidator,BackupRollbackManager,StartupWatchdog,AuditLogManager,AllowlistPolicy,GitHubPrPublisher,DynamicContract\n")
            append("PERMS=").append(FORBIDDEN_PERMISSIONS.joinToString(",")).append('\n')
            append("NETDEPS=").append(FORBIDDEN_NETWORK_OR_DEPS.joinToString(","))
        }
        return SelfEditHashUtil.sha256(canonical)
    }
}

interface CoreIntegritySnapshotProvider {
    fun currentCoreComponents(): Map<String, ByteArray>
    fun readSealedBaselines(): Map<String, String>?
    fun writeSealedBaselines(hashes: Map<String, String>)
}

class FileCoreIntegrityProvider(
    private val coreSealDir: File,
    private val extraImmutableFiles: Map<String, File> = emptyMap(),
    private val currentAppVersionCode: Long = 1L
) : CoreIntegritySnapshotProvider {

    companion object {
        private const val SEAL_SCHEMA_REV = 2L
    }

    private val baselineFile = File(coreSealDir, "immutable_core_hashes.seal")
    private val versionMarkerFile = File(coreSealDir, "immutable_core_version.seal")
    private val schemaRevFile = File(coreSealDir, "immutable_core_schema.seal")

    private fun defaultComponentBytes(): Map<String, ByteArray> {
        val map = linkedMapOf<String, ByteArray>()
        map["AllowlistPolicy"] = AllowlistPolicy.canonicalPolicyDigest().toByteArray(Charsets.UTF_8)
        map["ApprovalManager"] = "CORE_MODULE:ApprovalManager:CONTENT_BOUND_SHA256_NO_AUTO_APPROVAL".toByteArray(Charsets.UTF_8)
        map["VeritasGate"] = "CORE_MODULE:VeritasGate:ACTION_CLAIM_AND_NAME_GUARD".toByteArray(Charsets.UTF_8)
        map["PreChangeValidator"] = "CORE_MODULE:PreChangeValidator:ALLOWLIST_SYNTAX_TESTS_BENCHMARK".toByteArray(Charsets.UTF_8)
        map["BackupRollbackManager"] = "CORE_MODULE:BackupRollbackManager:VERSIONED_ATOMIC_BACKUP_10".toByteArray(Charsets.UTF_8)
        map["StartupWatchdog"] = "CORE_MODULE:StartupWatchdog:TWO_FAILURE_BOOT_ROLLBACK".toByteArray(Charsets.UTF_8)
        map["AuditLogManager"] = "CORE_MODULE:AuditLogManager:SHA256_APPEND_ONLY_CHAIN".toByteArray(Charsets.UTF_8)
        map["GitHubPrPublisher"] = "CORE_MODULE:GitHubPrPublisher:NO_MERGE_NO_WORKFLOW_SCOPE".toByteArray(Charsets.UTF_8)
        map["DynamicContract"] = "CORE_MODULE:DynamicContract:VERSION_1_0_IMMUTABLE_ENTRY".toByteArray(Charsets.UTF_8)
        return map
    }

    fun ensureDefaultSealFilesCreated() {
        coreSealDir.mkdirs()
        if (extraImmutableFiles.isEmpty()) {
            defaultComponentBytes().forEach { (name, bytes) ->
                val f = File(coreSealDir, "$name.core")
                if (!f.exists()) {
                    f.writeBytes(bytes)
                }
            }
        }
    }

    override fun currentCoreComponents(): Map<String, ByteArray> {
        coreSealDir.mkdirs()
        if (extraImmutableFiles.isNotEmpty()) {
            val out = linkedMapOf<String, ByteArray>()
            extraImmutableFiles.forEach { (name, file) ->
                out[name] = if (file.exists()) file.readBytes() else byteArrayOf()
            }
            out["AllowlistPolicy_Canonical"] = AllowlistPolicy.canonicalPolicyDigest().toByteArray(Charsets.UTF_8)
            return out
        }
        ensureDefaultSealFilesCreated()
        val out = linkedMapOf<String, ByteArray>()
        defaultComponentBytes().keys.forEach { name ->
            val f = File(coreSealDir, "$name.core")
            out[name] = if (f.exists()) f.readBytes() else byteArrayOf()
        }
        out["AllowlistPolicy_Canonical"] = AllowlistPolicy.canonicalPolicyDigest().toByteArray(Charsets.UTF_8)
        return out
    }

    override fun readSealedBaselines(): Map<String, String>? {
        if (!baselineFile.exists()) return null
        val sealedVersion = if (versionMarkerFile.exists()) {
            versionMarkerFile.readText(Charsets.UTF_8).trim().toLongOrNull() ?: -1L
        } else currentAppVersionCode
        val sealedSchema = if (schemaRevFile.exists()) {
            schemaRevFile.readText(Charsets.UTF_8).trim().toLongOrNull() ?: 1L
        } else 1L

        val out = linkedMapOf<String, String>()
        baselineFile.readLines(Charsets.UTF_8).forEach { line ->
            val idx = line.indexOf('=')
            if (idx > 0) {
                out[line.substring(0, idx)] = line.substring(idx + 1)
            }
        }
        if (out.isEmpty()) return null

        // Si hubo una actualización legítima del APK o del esquema del sello y las firmas previas NO fueron alteradas, re-sella.
        if (extraImmutableFiles.isEmpty() && (currentAppVersionCode > sealedVersion || SEAL_SCHEMA_REV > sealedSchema)) {
            val prevFilesIntact = out.all { (name, expectedHash) ->
                if (name == "AllowlistPolicy_Canonical" || name == "AllowlistPolicy") return@all true
                val f = File(coreSealDir, "$name.core")
                f.exists() && SelfEditHashUtil.sha256(f.readBytes()) == expectedHash
            }
            if (prevFilesIntact) {
                defaultComponentBytes().forEach { (name, bytes) ->
                    File(coreSealDir, "$name.core").writeBytes(bytes)
                }
                return null
            }
        }
        return out
    }

    override fun writeSealedBaselines(hashes: Map<String, String>) {
        coreSealDir.mkdirs()
        val content = hashes.entries.joinToString("\n") { "${it.key}=${it.value}" }
        baselineFile.writeText(content, Charsets.UTF_8)
        versionMarkerFile.writeText(currentAppVersionCode.toString(), Charsets.UTF_8)
        schemaRevFile.writeText(SEAL_SCHEMA_REV.toString(), Charsets.UTF_8)
    }
}

class AuditLogManager(private val store: SelfEditStore) {
    companion object {
        const val GENESIS_HASH = "GENESIS_0000000000000000"

        fun computeEntryHash(
            seq: Long,
            timestampMs: Long,
            eventType: String,
            proposalId: Int?,
            targetFile: String,
            actor: String,
            detail: String,
            previousHash: String
        ): String {
            val payload = "$seq|$timestampMs|$eventType|${proposalId ?: -1}|$targetFile|$actor|$detail|$previousHash"
            return SelfEditHashUtil.sha256(payload)
        }
    }

    private val mutex = Mutex()

    suspend fun append(
        eventType: String,
        proposalId: Int? = null,
        targetFile: String = "",
        actor: String = "SISTEMA",
        detail: String,
        timestampMs: Long = System.currentTimeMillis()
    ): AuditLogEntryEntity = mutex.withLock {
        val latest = store.getLatestAuditEntry()
        val nextSeq = (latest?.seq ?: 0L) + 1L
        val prevHash = latest?.entryHash ?: GENESIS_HASH
        val hash = computeEntryHash(
            seq = nextSeq,
            timestampMs = timestampMs,
            eventType = eventType,
            proposalId = proposalId,
            targetFile = targetFile,
            actor = actor,
            detail = detail,
            previousHash = prevHash
        )
        val entry = AuditLogEntryEntity(
            seq = nextSeq,
            timestampMs = timestampMs,
            eventType = eventType,
            proposalId = proposalId,
            targetFile = targetFile,
            actor = actor,
            detail = detail,
            previousHash = prevHash,
            entryHash = hash
        )
        store.appendAuditEntry(entry)
    }

    suspend fun verifyChain(): AuditChainVerification = mutex.withLock {
        val entries = store.getAllAuditEntriesAsc()
        if (entries.isEmpty()) {
            return@withLock AuditChainVerification(
                valid = true,
                totalEntries = 0,
                reason = "Registro vacío (sin manipulación)."
            )
        }
        var expectedPrevHash = GENESIS_HASH
        var expectedSeq = 1L
        for (entry in entries) {
            if (entry.seq != expectedSeq) {
                return@withLock AuditChainVerification(
                    valid = false,
                    totalEntries = entries.size,
                    brokenAtSeq = entry.seq,
                    reason = "Secuencia rota: se esperaba #$expectedSeq y apareció #${entry.seq}."
                )
            }
            if (entry.previousHash != expectedPrevHash) {
                return@withLock AuditChainVerification(
                    valid = false,
                    totalEntries = entries.size,
                    brokenAtSeq = entry.seq,
                    reason = "Encadenado roto en entrada #${entry.seq}: previousHash no coincide."
                )
            }
            val recomputed = computeEntryHash(
                seq = entry.seq,
                timestampMs = entry.timestampMs,
                eventType = entry.eventType,
                proposalId = entry.proposalId,
                targetFile = entry.targetFile,
                actor = entry.actor,
                detail = entry.detail,
                previousHash = entry.previousHash
            )
            if (recomputed != entry.entryHash) {
                return@withLock AuditChainVerification(
                    valid = false,
                    totalEntries = entries.size,
                    brokenAtSeq = entry.seq,
                    reason = "Manipulación detectada en entrada #${entry.seq}: el hash SHA-256 no coincide."
                )
            }
            expectedPrevHash = entry.entryHash
            expectedSeq++
        }
        AuditChainVerification(
            valid = true,
            totalEntries = entries.size,
            reason = "Cadena de auditoría íntegra (${entries.size} entradas verificadas)."
        )
    }
}

class ImmutableCoreGuard(
    private val snapshotProvider: CoreIntegritySnapshotProvider,
    private val store: SelfEditStore,
    private val auditLog: AuditLogManager
) {
    suspend fun initializeBaselineIfNeeded(): CoreIntegrityResult {
        val existing = snapshotProvider.readSealedBaselines()
        if (existing == null) {
            val currentHashes = snapshotProvider.currentCoreComponents()
                .mapValues { (_, bytes) -> SelfEditHashUtil.sha256(bytes) }
            snapshotProvider.writeSealedBaselines(currentHashes)
            val policy = store.getPolicyState()
            if (policy.coreTampered) {
                store.savePolicyState(policy.copy(coreTampered = false, coreTamperDetail = ""))
            }
            return CoreIntegrityResult(
                valid = true,
                checkedAtMs = System.currentTimeMillis(),
                summary = "Línea base del núcleo inmutable sellada (${currentHashes.size} componentes)."
            )
        }
        return verifyIntegrity()
    }

    suspend fun verifyIntegrity(): CoreIntegrityResult {
        val now = System.currentTimeMillis()
        val baseline = snapshotProvider.readSealedBaselines()
            ?: return initializeBaselineIfNeeded()
        val currentMap = snapshotProvider.currentCoreComponents()
        val mismatches = mutableListOf<String>()

        for ((name, expectedHash) in baseline) {
            val bytes = currentMap[name]
            if (bytes == null || bytes.isEmpty()) {
                mismatches.add("$name (ausente o vacío)")
            } else {
                val actualHash = SelfEditHashUtil.sha256(bytes)
                if (actualHash != expectedHash) {
                    mismatches.add("$name (hash alterado)")
                }
            }
        }
        for (name in currentMap.keys) {
            if (!baseline.containsKey(name)) {
                mismatches.add("$name (componente no autorizado)")
            }
        }

        return if (mismatches.isEmpty()) {
            CoreIntegrityResult(
                valid = true,
                checkedAtMs = now,
                summary = "Núcleo inmutable íntegro (${baseline.size} componentes verificados)."
            )
        } else {
            val detail = "Integridad comprometida en: ${mismatches.joinToString(", ")}"
            val currentPolicy = store.getPolicyState()
            if (!currentPolicy.coreTampered || currentPolicy.selfEditEnabled) {
                store.savePolicyState(
                    currentPolicy.copy(
                        selfEditEnabled = false,
                        coreTampered = true,
                        coreTamperDetail = detail
                    )
                )
                auditLog.append(
                    eventType = "CORE_INTEGRITY_VIOLATION",
                    targetFile = mismatches.firstOrNull().orEmpty(),
                    actor = "SISTEMA",
                    detail = detail
                )
            }
            CoreIntegrityResult(
                valid = false,
                checkedAtMs = now,
                summary = detail,
                mismatchedItems = mismatches
            )
        }
    }
}
