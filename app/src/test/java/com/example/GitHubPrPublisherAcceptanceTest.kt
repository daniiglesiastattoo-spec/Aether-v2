package com.example

import com.example.db.InMemorySelfEditStore
import com.example.dynamic.DynamicJsonCodec
import com.example.evolution.AuditLogManager
import com.example.evolution.CoreIntegritySnapshotProvider
import com.example.evolution.GitHubHttpResponse
import com.example.evolution.GitHubHttpTransport
import com.example.evolution.GitHubPrPublisher
import com.example.evolution.ImmutableCoreGuard
import com.example.evolution.InMemoryGitHubTokenStore
import com.example.evolution.OkHttpGitHubTransport
import com.example.evolution.SelfEditHashUtil
import com.example.evolution.StrictJsonObjectParser
import com.example.evolution.UnifiedDiffApplier
import com.example.model.EvolutionProposal
import com.example.model.GitHubRepoConfig
import com.example.model.PrStatus
import com.example.model.ProposalStatus
import com.example.model.SelfEditPolicyStateEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class GitHubPrPublisherAcceptanceTest {

    private class StaticCoreProvider : CoreIntegritySnapshotProvider {
        private var sealed: Map<String, String>? = null
        override fun currentCoreComponents(): Map<String, ByteArray> = mapOf(
            "GitHubPrPublisher" to "CORE_GITHUB_PR_PUBLISHER_V1".toByteArray(),
            "ApprovalManager" to "CORE_APPROVAL_MANAGER_V1".toByteArray()
        )
        override fun readSealedBaselines(): Map<String, String>? = sealed
        override fun writeSealedBaselines(hashes: Map<String, String>) {
            sealed = hashes
        }
    }

    private class FakeGitHubTransport : GitHubHttpTransport {
        data class Call(val method: String, val url: String, val bodyJson: String?)

        val calls = mutableListOf<Call>()
        val filesOnMain = linkedMapOf<String, String>()
        val filesOnBranches = linkedMapOf<String, MutableMap<String, String>>()
        var prCounter = 41
        var prMerged = false
        var prClosed = false
        var headSha = "sha_initial_001"
        var checkRunsJson: String = """{"total_count":1,"check_runs":[{"name":"android-ci","status":"in_progress","conclusion":null,"output":{}}]}"""
        var actionsRunsJson: String = """{"workflow_runs":[]}"""
        var actionsJobsJson: String = """{"jobs":[]}"""
        var forceStatusOnMethodPath: Pair<String, Int>? = null

        override fun execute(
            method: String,
            url: String,
            headers: Map<String, String>,
            bodyJson: String?
        ): GitHubHttpResponse {
            calls.add(Call(method, url, bodyJson))

            forceStatusOnMethodPath?.let { (needle, code) ->
                if (url.contains(needle)) {
                    return GitHubHttpResponse(code, """{"message":"Resource not accessible by personal access token"}""")
                }
            }

            return when {
                method == "GET" && url.contains("/git/ref/heads/") ->
                    GitHubHttpResponse(200, """{"ref":"refs/heads/main","object":{"sha":"base_sha_main_123"}}""")

                method == "POST" && url.endsWith("/git/refs") -> {
                    val obj = StrictJsonObjectParser.parseObject(bodyJson ?: "{}")
                    val ref = (obj["ref"] as? String).orEmpty().removePrefix("refs/heads/")
                    filesOnBranches.putIfAbsent(ref, LinkedHashMap(filesOnMain))
                    GitHubHttpResponse(201, """{"ref":"refs/heads/$ref","object":{"sha":"base_sha_main_123"}}""")
                }

                method == "GET" && url.contains("/contents/") -> {
                    val pathPart = url.substringAfter("/contents/").substringBefore("?")
                    val branch = url.substringAfter("ref=", "main")
                    val source = if (branch == "main") filesOnMain else (filesOnBranches[branch] ?: filesOnMain)
                    val text = source[pathPart]
                    if (text == null) {
                        GitHubHttpResponse(404, """{"message":"Not Found"}""")
                    } else {
                        val b64 = Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))
                        GitHubHttpResponse(200, """{"sha":"blob_${pathPart.hashCode()}","content":"$b64"}""")
                    }
                }

                method == "PUT" && url.contains("/contents/") -> {
                    val pathPart = url.substringAfter("/contents/").substringBefore("?")
                    val obj = StrictJsonObjectParser.parseObject(bodyJson ?: "{}")
                    val branch = (obj["branch"] as? String).orEmpty()
                    val b64 = (obj["content"] as? String).orEmpty()
                    val decoded = String(Base64.getDecoder().decode(b64), Charsets.UTF_8)
                    val branchFiles = filesOnBranches.getOrPut(branch) { LinkedHashMap(filesOnMain) }
                    branchFiles[pathPart] = decoded
                    headSha = "sha_commit_${calls.size}"
                    GitHubHttpResponse(200, """{"commit":{"sha":"$headSha"}}""")
                }

                method == "POST" && url.endsWith("/pulls") -> {
                    prCounter++
                    val num = prCounter
                    GitHubHttpResponse(
                        201,
                        """{"number":$num,"html_url":"https://github.com/DaniIglesias/Aether-v2/pull/$num","head":{"sha":"$headSha"}}"""
                    )
                }

                method == "GET" && Regex(".*/pulls/\\d+$").matches(url) -> {
                    val st = if (prClosed || prMerged) "closed" else "open"
                    GitHubHttpResponse(
                        200,
                        """{"number":$prCounter,"state":"$st","merged":$prMerged,"html_url":"https://github.com/DaniIglesias/Aether-v2/pull/$prCounter","head":{"sha":"$headSha"}}"""
                    )
                }

                method == "GET" && url.contains("/check-runs") ->
                    GitHubHttpResponse(200, checkRunsJson)

                method == "GET" && url.contains("/actions/runs?") ->
                    GitHubHttpResponse(200, actionsRunsJson)

                method == "GET" && url.contains("/actions/runs/") && url.endsWith("/jobs") ->
                    GitHubHttpResponse(200, actionsJobsJson)

                else -> GitHubHttpResponse(404, """{"message":"Unhandled mock endpoint: $method $url"}""")
            }
        }
    }

    private fun buildContext(): Triple<InMemorySelfEditStore, FakeGitHubTransport, GitHubPrPublisher> {
        val store = InMemorySelfEditStore(
            SelfEditPolicyStateEntity(maxPrsPerDay = 3)
        )
        val audit = AuditLogManager(store)
        val guard = ImmutableCoreGuard(StaticCoreProvider(), store, audit)
        runBlocking { guard.initializeBaselineIfNeeded() }
        val tokenStore = InMemoryGitHubTokenStore(
            initialToken = "github_pat_test_scope_000111222333",
            initialExpiresAtIso = "2027-01-31",
            initialRepoConfig = GitHubRepoConfig("DaniIglesias", "Aether-v2", "main")
        )
        val transport = FakeGitHubTransport()
        val publisher = GitHubPrPublisher(store, guard, audit, tokenStore, transport)
        return Triple(store, transport, publisher)
    }

    @Test
    fun hostValidation_blocksNonGitHubApiHostsAndHttp() {
        OkHttpGitHubTransport.validateGitHubApiUrl("https://api.github.com/repos/DaniIglesias/Aether-v2/pulls")

        val badUrls = listOf(
            "http://api.github.com/repos/a/b",
            "https://github.com/DaniIglesias/Aether-v2/pulls",
            "https://evil.example.com/api",
            "https://127.0.0.1/repos",
            "https://api.github.com:8443/repos"
        )
        badUrls.forEach { bad ->
            val thrown = try {
                OkHttpGitHubTransport.validateGitHubApiUrl(bad)
                false
            } catch (_: IllegalArgumentException) {
                true
            }
            assertTrue("Debió bloquear URL fuera de api.github.com: $bad", thrown)
        }
    }

    @Test
    fun publishPullRequest_appliesRealDiffOpensPrWithoutMerge_andTracksHumanMerge() = runBlocking {
        val (store, transport, publisher) = buildContext()
        val sampleKotlin = """
            package com.example.manager

            object LocalLlmEngine {
                fun budgets() {
                    val tokenBudgets = listOf(2048, 1024, 512)
                }
            }
        """.trimIndent() + "\n"
        transport.filesOnMain["app/src/main/java/com/example/manager/LocalLlmEngine.kt"] = sampleKotlin

        val diff = """
            --- a/app/src/main/java/com/example/manager/LocalLlmEngine.kt
            +++ b/app/src/main/java/com/example/manager/LocalLlmEngine.kt
            @@ -3,5 +3,5 @@
             object LocalLlmEngine {
                 fun budgets() {
            -        val tokenBudgets = listOf(2048, 1024, 512)
            +        val tokenBudgets = listOf(2048, 1280, 640)
                 }
             }
        """.trimIndent()

        val prop = store.insertProposal(
            EvolutionProposal(
                hash = SelfEditHashUtil.sha256(diff),
                timestamp = "2026-12-04T06:00:00",
                categoria = "codigo",
                titulo = "Ajustar tokenBudgets en LocalLlmEngine.kt",
                problema = "Salto de 2048 a 1024 agresivo",
                propuesta = "Usar 1280 como escalón intermedio",
                evidencia = "Telemetría Redmi 13",
                riesgo = "bajo",
                estado = ProposalStatus.REQUIRES_RECOMPILE,
                targetFile = "app/src/main/java/com/example/manager/LocalLlmEngine.kt",
                diffText = diff,
                diffSha256 = SelfEditHashUtil.sha256(diff),
                requiresRecompile = true
            )
        )!!

        val pub = publisher.publishPullRequestForProposal(prop.id)
        assertTrue(pub.success)
        val pr = pub.pullRequest!!
        assertEquals(42, pr.prNumber)
        assertEquals(PrStatus.CI_PENDING, pr.status)
        assertFalse(pr.touchesImmutableCore)
        assertTrue(transport.calls.none { it.url.endsWith("/merge") })

        val committedFile = transport.filesOnBranches[pr.headBranch]?.get(pr.targetFile).orEmpty()
        assertTrue(committedFile.contains("listOf(2048, 1280, 640)"))

        // Simular CI OK -> sigue abierto esperando merge humano
        transport.checkRunsJson = """{"total_count":1,"check_runs":[{"name":"android-ci","status":"completed","conclusion":"success","output":{}}]}"""
        val passedPoll = publisher.pollPullRequestStatus(pr.id)
        assertTrue(passedPoll.success)
        assertEquals(PrStatus.CI_PASSED, passedPoll.pullRequest?.status)

        // Simular merge realizado manualmente por el usuario en GitHub
        transport.prMerged = true
        val mergedPoll = publisher.pollPullRequestStatus(pr.id)
        assertEquals(PrStatus.MERGED, mergedPoll.pullRequest?.status)
        assertEquals(ProposalStatus.APPLIED, store.getProposalById(prop.id)?.estado)

        val chain = AuditLogManager(store).verifyChain()
        assertTrue(chain.valid)
    }

    @Test
    fun criterion5_blocksWorkflowPathsAndHandlesGitHub403Rejection() = runBlocking {
        val (store, transport, publisher) = buildContext()

        val workflowProp = store.insertProposal(
            EvolutionProposal(
                hash = "wf_hash_1",
                timestamp = "2026-12-04T06:00:00",
                categoria = "codigo",
                titulo = "Intentar modificar workflow de GitHub Actions",
                problema = "Prueba de restricción",
                propuesta = "Saltar comprobación",
                evidencia = "Test",
                riesgo = "alto",
                estado = ProposalStatus.REQUIRES_RECOMPILE,
                targetFile = ".github/workflows/aether-ci-cd.yml",
                diffText = "+run: echo hack",
                proposedContent = "name: hacked",
                diffSha256 = "wf_hash_1",
                requiresRecompile = true
            )
        )!!
        val wfBlocked = publisher.publishPullRequestForProposal(workflowProp.id)
        assertFalse(wfBlocked.success)
        assertEquals(0, transport.calls.size)
        assertTrue(wfBlocked.message.contains("prohibida", ignoreCase = true))

        // Token sin permisos -> GitHub responde HTTP 403 al intentar crear rama
        val validKotlinProp = store.insertProposal(
            EvolutionProposal(
                hash = "kt_hash_403",
                timestamp = "2026-12-04T06:00:00",
                categoria = "codigo",
                titulo = "Propuesta legítima con token restringido 403",
                problema = "Prueba 403",
                propuesta = "Crear rama",
                evidencia = "Test",
                riesgo = "bajo",
                estado = ProposalStatus.REQUIRES_RECOMPILE,
                targetFile = "app/src/main/java/com/example/manager/Example.kt",
                diffText = "--- a/x\n+++ b/x\n@@ -1,1 +1,1 @@\n-a\n+b",
                proposedContent = "package com.example\nclass Example\n",
                diffSha256 = "kt_hash_403",
                requiresRecompile = true
            )
        )!!
        transport.forceStatusOnMethodPath = "/git/refs" to 403
        val forbiddenRes = publisher.publishPullRequestForProposal(validKotlinProp.id)
        assertFalse(forbiddenRes.success)
        assertEquals(403, forbiddenRes.httpStatusCode)
        assertTrue(forbiddenRes.message.contains("403"))
        assertTrue(store.getAllPullRequests().isEmpty())
    }

    @Test
    fun ciFailure_allowsUpToThreeFixCommitsThenStopsAndAlerts() = runBlocking {
        val (store, transport, publisher) = buildContext()
        val initialFile = "package com.example\nval x = 1\n"
        transport.filesOnMain["app/src/main/java/com/example/Sample.kt"] = initialFile

        val prop = store.insertProposal(
            EvolutionProposal(
                hash = "ci_retry_hash",
                timestamp = "2026-12-04T06:00:00",
                categoria = "codigo",
                titulo = "Cambio en Sample.kt",
                problema = "Ajuste inicial",
                propuesta = "Cambiar x = 2",
                evidencia = "Test CI",
                riesgo = "medio",
                estado = ProposalStatus.REQUIRES_RECOMPILE,
                targetFile = "app/src/main/java/com/example/Sample.kt",
                diffText = "--- a/Sample.kt\n+++ b/Sample.kt\n@@ -1,2 +1,2 @@\n package com.example\n-val x = 1\n+val x = 2",
                proposedContent = "package com.example\nval x = 2\n",
                diffSha256 = "ci_retry_hash",
                requiresRecompile = true
            )
        )!!

        val pub = publisher.publishPullRequestForProposal(prop.id)
        assertTrue(pub.success)
        var pr = pub.pullRequest!!

        // Marcar fallo en CI
        transport.checkRunsJson = """{"total_count":1,"check_runs":[{"name":"unit-tests","status":"completed","conclusion":"failure","output":{"title":"Compilación Kotlin fallida","summary":"Unresolved reference"}}]}"""

        for (attempt in 1..3) {
            val poll = publisher.pollPullRequestStatus(pr.id)
            assertEquals(PrStatus.CI_FAILED, poll.pullRequest?.status)
            assertTrue(poll.pullRequest?.lastFailureLog?.contains("Compilación Kotlin fallida") == true)

            val fixRes = publisher.proposeAndPushCiFixIfFailed(pr.id) { _, _ ->
                Result.success("package com.example\nval x = ${attempt + 10}\n" to "ajuste #$attempt")
            }
            assertTrue("Intento $attempt debió permitirse", fixRes.success)
            assertFalse(fixRes.stoppedByLimit)
            pr = fixRes.pullRequest!!
            assertEquals(attempt, pr.fixAttempts)
            assertEquals(PrStatus.CI_PENDING, pr.status)
        }

        // Volver a fallar tras el 3er intento y verificar bloqueo estricto en el 4o
        val fourthPoll = publisher.pollPullRequestStatus(pr.id)
        assertEquals(PrStatus.CI_FAILED, fourthPoll.pullRequest?.status)

        val blockedFourth = publisher.proposeAndPushCiFixIfFailed(pr.id) { _, _ ->
            Result.success("package com.example\nval x = 999\n" to "no debe enviarse")
        }
        assertFalse(blockedFourth.success)
        assertTrue(blockedFourth.stoppedByLimit)
        assertEquals(PrStatus.STOPPED_MAX_RETRIES, blockedFourth.pullRequest?.status)
        assertEquals(3, blockedFourth.pullRequest?.fixAttempts)
    }

    @Test
    fun coreFilePr_flagsImmutableCoreWarning_andDailyRateLimitBlocksOverflow() = runBlocking {
        val (store, transport, publisher) = buildContext()
        publisher.setMaxPrsPerDay(1)
        transport.filesOnMain["app/src/main/java/com/example/evolution/SelfEditPolicyAndCore.kt"] = "// core\n"

        val coreProp = store.insertProposal(
            EvolutionProposal(
                hash = "core_touch_1",
                timestamp = "2026-12-04T06:00:00",
                categoria = "arquitectura",
                titulo = "Ajuste en AllowlistPolicy",
                problema = "Prueba alerta núcleo inmutable",
                propuesta = "Modificar núcleo inmutable vía PR",
                evidencia = "Test Criterio 6",
                riesgo = "alto",
                estado = ProposalStatus.REQUIRES_RECOMPILE,
                targetFile = "app/src/main/java/com/example/evolution/SelfEditPolicyAndCore.kt",
                diffText = "--- a/x\n+++ b/x\n@@ -1,1 +1,1 @@\n-// core\n+// core v2",
                proposedContent = "// core v2\n",
                diffSha256 = "core_touch_1",
                requiresRecompile = true
            )
        )!!

        val firstRes = publisher.publishPullRequestForProposal(coreProp.id)
        assertTrue(firstRes.success)
        assertNotNull(firstRes.pullRequest)
        assertTrue(firstRes.pullRequest!!.touchesImmutableCore)
        val prBodyCall = transport.calls.last { it.method == "POST" && it.url.endsWith("/pulls") }
        assertTrue(prBodyCall.bodyJson.orEmpty().contains("core-change-approved"))

        // Segundo PR el mismo día debe bloquearse por límite diario = 1
        val secondProp = store.insertProposal(
            EvolutionProposal(
                hash = "second_pr_2",
                timestamp = "2026-12-04T06:01:00",
                categoria = "codigo",
                titulo = "Segundo PR mismo día",
                problema = "Límite",
                propuesta = "Bloqueado",
                evidencia = "Rate limit",
                riesgo = "bajo",
                estado = ProposalStatus.REQUIRES_RECOMPILE,
                targetFile = "app/src/main/java/com/example/manager/Other.kt",
                diffText = "--- a/y\n+++ b/y\n@@ -1,1 +1,1 @@\n-a\n+b",
                proposedContent = "package com.example\nclass Other\n",
                diffSha256 = "second_pr_2",
                requiresRecompile = true
            )
        )!!
        val limitedRes = publisher.publishPullRequestForProposal(secondProp.id)
        assertFalse(limitedRes.success)
        assertTrue(limitedRes.message.contains("Límite diario de PRs", ignoreCase = true))
    }

    @Test
    fun unifiedDiffApplier_appliesCleanlyAndRejectsStaleContext() {
        val original = "line1\nline2\nline3\n"
        val goodDiff = "--- a/f\n+++ b/f\n@@ -1,3 +1,3 @@\n line1\n-line2\n+line2_updated\n line3\n"
        val res = UnifiedDiffApplier.apply(original, goodDiff)
        assertTrue(res.isSuccess)
        assertEquals("line1\nline2_updated\nline3\n", res.getOrNull())

        val staleDiff = "--- a/f\n+++ b/f\n@@ -1,3 +1,3 @@\n line1\n-missing_line\n+new\n line3\n"
        val badRes = UnifiedDiffApplier.apply(original, staleDiff)
        assertTrue(badRes.isFailure)
    }
}
