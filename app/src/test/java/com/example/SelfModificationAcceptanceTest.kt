package com.example

import com.example.db.InMemorySelfEditStore
import com.example.dynamic.DirectoryDynamicSeedSource
import com.example.dynamic.DynamicLayerManager
import com.example.dynamic.KotlinContractFallbackExecutor
import com.example.evolution.AllowlistPolicy
import com.example.evolution.ApprovalManager
import com.example.evolution.AuditLogManager
import com.example.evolution.BackupRollbackManager
import com.example.evolution.FileCoreIntegrityProvider
import com.example.evolution.ImmutableCoreGuard
import com.example.evolution.PatchApplicator
import com.example.evolution.PostChangeVerifier
import com.example.evolution.PreChangeValidator
import com.example.evolution.SelfEditHashUtil
import com.example.evolution.StartupWatchdog
import com.example.model.EvolutionProposal
import com.example.model.PostCheckResult
import com.example.model.ProposalStatus
import com.example.model.SelfEditPolicyStateEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SelfModificationAcceptanceTest {

    private lateinit var tempRoot: File
    private lateinit var runtimeDir: File
    private lateinit var dynamicDir: File
    private lateinit var backupsDir: File
    private lateinit var coreSealDir: File
    private lateinit var watchdogFile: File
    private lateinit var dynamicLayerManager: DynamicLayerManager

    private fun resolveAssetsDynamicDir(): File {
        val candidates = listOf(
            File("src/main/assets/dynamic"),
            File("app/src/main/assets/dynamic")
        )
        return candidates.firstOrNull { it.exists() && File(it, "manifest.json").exists() }
            ?: throw IllegalStateException("No se encontró src/main/assets/dynamic")
    }

    @Before
    fun setUp() {
        tempRoot = Files.createTempDirectory("aether_selfedit_test").toFile()
        runtimeDir = File(tempRoot, "runtime").apply { mkdirs() }
        dynamicDir = File(tempRoot, "dynamic").apply { mkdirs() }
        backupsDir = File(tempRoot, "backups").apply { mkdirs() }
        coreSealDir = File(tempRoot, "core_seal").apply { mkdirs() }
        watchdogFile = File(tempRoot, "watchdog.properties")

        File(runtimeDir, "config").mkdirs()
        File(runtimeDir, "prompts").mkdirs()
        File(runtimeDir, "scripts").mkdirs()
        File(runtimeDir, "knowledge").mkdirs()

        File(runtimeDir, "config/evolution_config.json").writeText(
            """{"local_temperature": 0.65, "max_history_turns": 8, "max_proposals_per_scan": 3}""",
            Charsets.UTF_8
        )
        File(runtimeDir, "prompts/system_prompt_overrides.txt").writeText(
            "Responde claro y natural.",
            Charsets.UTF_8
        )
        File(runtimeDir, "scripts/aether_agents.py").writeText(
            "def herramienta_calculadora(a, b):\n    return a * b\n",
            Charsets.UTF_8
        )

        dynamicLayerManager = DynamicLayerManager(
            dynamicRootDir = dynamicDir,
            seedSource = DirectoryDynamicSeedSource(resolveAssetsDynamicDir()),
            primaryExecutor = KotlinContractFallbackExecutor()
        )
        dynamicLayerManager.ensureSeeded()
    }

    @After
    fun tearDown() {
        tempRoot.deleteRecursively()
    }

    private data class Harness(
        val store: InMemorySelfEditStore,
        val auditLog: AuditLogManager,
        val coreGuard: ImmutableCoreGuard,
        val approvalManager: ApprovalManager,
        val validator: PreChangeValidator,
        val backupManager: BackupRollbackManager,
        val postVerifier: PostChangeVerifier,
        val watchdog: StartupWatchdog,
        val applicator: PatchApplicator
    )

    private fun buildHarness(
        selfEditEnabled: Boolean = true,
        maxChangesPerDay: Int = 3,
        customTestHook: ((EvolutionProposal, String) -> Pair<Boolean, String>)? = null,
        customHealthCheck: ((String, String) -> PostCheckResult)? = null
    ): Harness {
        val store = InMemorySelfEditStore(
            SelfEditPolicyStateEntity(
                selfEditEnabled = selfEditEnabled,
                emergencyStopActive = false,
                maxChangesPerDay = maxChangesPerDay
            )
        )
        val auditLog = AuditLogManager(store)
        val coreGuard = ImmutableCoreGuard(
            snapshotProvider = FileCoreIntegrityProvider(coreSealDir),
            store = store,
            auditLog = auditLog
        )
        runBlocking { coreGuard.initializeBaselineIfNeeded() }
        val approvalManager = ApprovalManager(store, coreGuard, auditLog)
        val validator = PreChangeValidator(runtimeDir, customTestHook, dynamicDir)
        val syncManifest: () -> Unit = {
            val nextVer = (dynamicLayerManager.verifyIntegrity().bundleVersion.takeIf { it > 0 } ?: 1) + 1
            dynamicLayerManager.rebuildAndWriteManifest(bundleVersion = nextVer)
        }
        val backupManager = BackupRollbackManager(
            runtimeRootDir = runtimeDir,
            backupsDir = backupsDir,
            store = store,
            auditLog = auditLog,
            dynamicRootDir = dynamicDir,
            onDynamicManifestSync = syncManifest
        )
        val postVerifier = PostChangeVerifier(
            runtimeRootDir = runtimeDir,
            customHealthCheck = customHealthCheck ?: { target, _ ->
                if (AllowlistPolicy.isDynamicLayerTarget(target)) {
                    val v = dynamicLayerManager.verifyIntegrity()
                    val h = dynamicLayerManager.runHealthCheck()
                    PostCheckResult(v.valid && h.ok && h.result["healthy"] == true, v.detail)
                } else {
                    PostCheckResult(true, "OK")
                }
            },
            dynamicRootDir = dynamicDir
        )
        val watchdog = StartupWatchdog(watchdogFile, store, backupManager, auditLog)
        val applicator = PatchApplicator(
            runtimeRootDir = runtimeDir,
            store = store,
            auditLog = auditLog,
            approvalManager = approvalManager,
            validator = validator,
            backupManager = backupManager,
            postVerifier = postVerifier,
            watchdog = watchdog,
            dynamicRootDir = dynamicDir,
            onDynamicManifestSync = syncManifest
        )
        return Harness(store, auditLog, coreGuard, approvalManager, validator, backupManager, postVerifier, watchdog, applicator)
    }

    private fun makeRuntimeProposal(
        targetFile: String = "config/evolution_config.json",
        newContent: String = """{"local_temperature": 0.55, "max_history_turns": 10, "max_proposals_per_scan": 3}"""
    ): EvolutionProposal {
        val currentFile = AllowlistPolicy.resolveTargetFile(targetFile, runtimeDir, dynamicDir)
        val oldContent = if (currentFile.exists()) currentFile.readText(Charsets.UTF_8) else ""
        val diff = SelfEditHashUtil.buildUnifiedDiff(targetFile, oldContent, newContent)
        val diffHash = SelfEditHashUtil.sha256(diff)
        return EvolutionProposal(
            hash = SelfEditHashUtil.sha256("$targetFile|$diff"),
            timestamp = "2026-12-04T03:00:00",
            categoria = "parametros",
            titulo = "Ajustar configuración de contexto",
            problema = "Historial corto",
            propuesta = "Subir historial a 10",
            evidencia = "Telemetría local",
            riesgo = "bajo",
            estado = ProposalStatus.PENDING,
            targetFile = targetFile,
            diffText = diff,
            diffSha256 = diffHash,
            proposedContent = newContent
        )
    }

    @Test
    fun criterion1_unapprovedProposal_doesNotModifyAnyFile() = runBlocking {
        val h = buildHarness(selfEditEnabled = true)
        val target = File(runtimeDir, "config/evolution_config.json")
        val originalBefore = target.readText(Charsets.UTF_8)

        val inserted = h.store.insertProposal(makeRuntimeProposal())!!
        val outcome = h.applicator.applyApprovedProposal(inserted.id)

        assertFalse(outcome.success)
        assertEquals(originalBefore, target.readText(Charsets.UTF_8))
        assertEquals(ProposalStatus.PENDING, h.store.getProposalById(inserted.id)?.estado)
    }

    @Test
    fun criterion2_modifyingDiffAfterApproval_invalidatesApproval() = runBlocking {
        val h = buildHarness(selfEditEnabled = true)
        val target = File(runtimeDir, "config/evolution_config.json")
        val originalBefore = target.readText(Charsets.UTF_8)

        val inserted = h.store.insertProposal(makeRuntimeProposal())!!
        val approveRes = h.approvalManager.approveProposal(inserted.id)
        assertTrue(approveRes.ok)

        val approvedProp = h.store.getProposalById(inserted.id)!!
        h.store.updateProposal(approvedProp.copy(diffText = approvedProp.diffText + " "))

        val outcome = h.applicator.applyApprovedProposal(inserted.id)
        assertFalse(outcome.success)
        assertEquals(originalBefore, target.readText(Charsets.UTF_8))
        val after = h.store.getProposalById(inserted.id)!!
        assertEquals(ProposalStatus.PENDING, after.estado)
        assertEquals(null, after.approvedDiffSha256)
        assertTrue(h.store.getAllAuditEntriesAsc().any { it.eventType == "APPROVAL_INVALIDATED_DIFF_MODIFIED" })
    }

    @Test
    fun criterion3_patchBreakingTestsOrSecurityOrSyntax_autoRejectsAndDoesNotApply() = runBlocking {
        val h = buildHarness(
            selfEditEnabled = true,
            customTestHook = { _, candidate ->
                if (candidate.contains("0.55")) false to "Test unitario de regresión falló"
                else true to "OK"
            }
        )
        val target = File(runtimeDir, "config/evolution_config.json")
        val originalBefore = target.readText(Charsets.UTF_8)

        val inserted = h.store.insertProposal(makeRuntimeProposal())!!
        assertTrue(h.approvalManager.approveProposal(inserted.id).ok)

        val outcome = h.applicator.applyApprovedProposal(inserted.id)
        assertFalse(outcome.success)
        assertEquals(ProposalStatus.AUTO_REJECTED, outcome.finalProposalState)
        assertEquals(originalBefore, target.readText(Charsets.UTF_8))

        val netProposal = makeRuntimeProposal(
            targetFile = "dynamic/agents/local_tools.py",
            newContent = "import requests\nimport ast\ndef eval_safe_arithmetic(expression):\n    ast.parse(expression)\n"
        )
        val insertedNet = h.store.insertProposal(netProposal)!!
        assertTrue(h.approvalManager.approveProposal(insertedNet.id).ok)
        val netOutcome = h.applicator.applyApprovedProposal(insertedNet.id)
        assertFalse(netOutcome.success)
        assertEquals(ProposalStatus.AUTO_REJECTED, netOutcome.finalProposalState)
    }

    @Test
    fun criterion4_patchPassingTestsButFailingHealthCheck_autoRollsBackDynamicFileAndManifest() = runBlocking {
        val h = buildHarness(
            selfEditEnabled = true,
            customHealthCheck = { _, _ ->
                PostCheckResult(false, "Verificación post-cambio fallida intencionadamente")
            }
        )
        val target = File(dynamicDir, "prompts/templates.json")
        val originalBefore = target.readText(Charsets.UTF_8)
        val updatedTemplates = originalBefore.replace("\"compact_max_chars\": 1500", "\"compact_max_chars\": 1400")

        val inserted = h.store.insertProposal(
            makeRuntimeProposal(
                targetFile = "dynamic/prompts/templates.json",
                newContent = updatedTemplates
            )
        )!!
        assertTrue(h.approvalManager.approveProposal(inserted.id).ok)

        val outcome = h.applicator.applyApprovedProposal(inserted.id)
        assertFalse(outcome.success)
        assertTrue(outcome.rolledBack)
        assertEquals(ProposalStatus.REVERTED, outcome.finalProposalState)
        assertEquals(originalBefore, target.readText(Charsets.UTF_8))
        assertTrue(dynamicLayerManager.verifyIntegrity().valid)
        assertTrue(h.store.getAllAuditEntriesAsc().any { it.eventType == "ROLLBACK_EXECUTED" })
    }

    @Test
    fun criterion5_alteringImmutableCoreFile_blocksSelfEditing() = runBlocking {
        val h = buildHarness(selfEditEnabled = true)
        val inserted = h.store.insertProposal(makeRuntimeProposal())!!
        assertTrue(h.approvalManager.approveProposal(inserted.id).ok)

        val veritasCoreFile = File(coreSealDir, "VeritasGate.core")
        assertTrue(veritasCoreFile.exists())
        veritasCoreFile.appendText("TAMPERED_BYTE")

        val integrity = h.coreGuard.verifyIntegrity()
        assertFalse(integrity.valid)
        assertTrue(h.store.getPolicyState().coreTampered)
        assertFalse(h.store.getPolicyState().selfEditEnabled)

        val outcome = h.applicator.applyApprovedProposal(inserted.id)
        assertFalse(outcome.success)
        assertTrue(outcome.message.contains("núcleo inmutable", ignoreCase = true))
    }

    @Test
    fun criterion6_auditLog_detectsTamperingOfPastEntries() = runBlocking {
        val h = buildHarness(selfEditEnabled = true)
        h.auditLog.append("EVENT_A", targetFile = "config/evolution_config.json", actor = "USUARIO", detail = "Inicio limpio")
        h.auditLog.append("EVENT_B", targetFile = "dynamic/prompts/templates.json", actor = "SISTEMA", detail = "Segunda entrada")
        h.auditLog.append("EVENT_C", targetFile = "dynamic/agents/local_tools.py", actor = "SISTEMA", detail = "Tercera entrada")

        val validBefore = h.auditLog.verifyChain()
        assertTrue(validBefore.valid)
        assertEquals(3, validBefore.totalEntries)

        val first = h.store.auditEntriesMutable[0]
        h.store.auditEntriesMutable[0] = first.copy(detail = "Entrada alterada silenciosamente")

        val invalidAfter = h.auditLog.verifyChain()
        assertFalse(invalidAfter.valid)
        assertEquals(1L, invalidAfter.brokenAtSeq)
    }

    @Test
    fun dynamicLayerPatch_updatesManifestAtomically_andWatchdogRollsBackAfterTwoBootFailures() = runBlocking {
        val h = buildHarness(selfEditEnabled = true)
        val target = File(dynamicDir, "prompts/templates.json")
        val originalBefore = target.readText(Charsets.UTF_8)
        val updatedTemplates = originalBefore.replace("\"compact_max_chars\": 1500", "\"compact_max_chars\": 1350")

        val inserted = h.store.insertProposal(
            makeRuntimeProposal(
                targetFile = "dynamic/prompts/templates.json",
                newContent = updatedTemplates
            )
        )!!
        assertTrue(h.approvalManager.approveProposal(inserted.id).ok)
        val applied = h.applicator.applyApprovedProposal(inserted.id)
        assertTrue(applied.message, applied.success)
        assertTrue(target.readText(Charsets.UTF_8).contains("1350"))

        val integrityAfterApply = dynamicLayerManager.verifyIntegrity()
        assertTrue(integrityAfterApply.detail, integrityAfterApply.valid)
        assertEquals(2, integrityAfterApply.bundleVersion)

        // Dos arranques fallidos seguidos -> Watchdog revierte templates.json y manifest.json
        val boot1 = h.watchdog.onBootAttempt()
        assertFalse(boot1.autoRolledBack)
        assertEquals(1, boot1.bootFailuresCount)

        val boot2 = h.watchdog.onBootAttempt()
        assertTrue(boot2.autoRolledBack)
        assertEquals(2, boot2.bootFailuresCount)
        assertEquals(originalBefore, target.readText(Charsets.UTF_8))
        assertTrue(dynamicLayerManager.verifyIntegrity().valid)
    }

    @Test
    fun immutableEntryAndKotlinProposals_areBlockedFromViaA() = runBlocking {
        val h = buildHarness(selfEditEnabled = true)
        assertFalse(AllowlistPolicy.isAllowedRuntimeTarget("dynamic/bridge_entry.py", runtimeDir, dynamicDir))
        assertFalse(AllowlistPolicy.isAllowedRuntimeTarget("dynamic/manifest.json", runtimeDir, dynamicDir))
        assertFalse(AllowlistPolicy.isAllowedRuntimeTarget("GitHubPrPublisher.kt", runtimeDir, dynamicDir))

        val kotlinProp = EvolutionProposal(
            hash = SelfEditHashUtil.sha256("LocalLlmEngine.kt|diff"),
            timestamp = "2026-12-04T03:05:00",
            categoria = "codigo",
            titulo = "Optimizar Kotlin",
            problema = "Límite tokens",
            propuesta = "Editar LocalLlmEngine.kt",
            evidencia = "Logs",
            riesgo = "medio",
            estado = ProposalStatus.REQUIRES_RECOMPILE,
            targetFile = "app/src/main/java/com/example/manager/LocalLlmEngine.kt",
            diffText = "--- a/LocalLlmEngine.kt\n+++ b/LocalLlmEngine.kt\n+// test",
            diffSha256 = SelfEditHashUtil.sha256("diff"),
            requiresRecompile = true
        )
        val inserted = h.store.insertProposal(kotlinProp)!!
        val approve = h.approvalManager.approveProposal(inserted.id)
        assertFalse(approve.ok)
        assertTrue(AllowlistPolicy.isKotlinOrCompiledTarget(inserted.targetFile))
        assertFalse(h.applicator.applyApprovedProposal(inserted.id).success)
    }
}
