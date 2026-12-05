package com.example.evolution

import com.example.db.SelfEditStore
import com.example.dynamic.DynamicJsonCodec
import com.example.model.EvolutionProposal
import com.example.model.PrCiFixResult
import com.example.model.PrCiPollResult
import com.example.model.PrPublishResult
import com.example.model.PrStatus
import com.example.model.ProposalStatus
import com.example.model.PullRequestRecordEntity
import com.example.model.SelfEditPolicyStateEntity
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

data class GitHubHttpResponse(
    val statusCode: Int,
    val body: String
)

interface GitHubHttpTransport {
    fun execute(
        method: String,
        url: String,
        headers: Map<String, String>,
        bodyJson: String? = null
    ): GitHubHttpResponse
}

/**
 * Transporte HTTP para GitHub REST API v3.
 * Restricciones estrictas: únicamente HTTPS hacia https://api.github.com y sin redirecciones externas.
 */
class OkHttpGitHubTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
) : GitHubHttpTransport {

    companion object {
        const val ALLOWED_HOST = "api.github.com"

        fun validateGitHubApiUrl(url: String) {
            val uri = URI(url)
            require(uri.scheme.equals("https", ignoreCase = true)) {
                "Solo se permite HTTPS en Vía B (recibido: ${uri.scheme})."
            }
            require(uri.host != null && uri.host.equals(ALLOWED_HOST, ignoreCase = true)) {
                "Dominio bloqueado por política de red de Vía B: '${uri.host}'. Únicamente $ALLOWED_HOST está permitido."
            }
            require(uri.port == -1 || uri.port == 443) {
                "Puerto no permitido en URL de GitHub API: ${uri.port}"
            }
        }
    }

    override fun execute(
        method: String,
        url: String,
        headers: Map<String, String>,
        bodyJson: String?
    ): GitHubHttpResponse {
        validateGitHubApiUrl(url)
        val upperMethod = method.uppercase(Locale.US)
        require(upperMethod in setOf("GET", "POST", "PUT", "PATCH")) {
            "Método HTTP no permitido en Vía B: $upperMethod"
        }

        val mediaType = "application/json; charset=utf-8".toMediaType()
        val reqBody = if (upperMethod == "GET") null else (bodyJson ?: "{}").toRequestBody(mediaType)
        val builder = Request.Builder()
            .url(url)
            .method(upperMethod, reqBody)

        headers.forEach { (k, v) -> builder.header(k, v) }

        client.newCall(builder.build()).execute().use { resp ->
            val rawBody = resp.body?.string().orEmpty()
            return GitHubHttpResponse(statusCode = resp.code, body = rawBody)
        }
    }
}

object UnifiedDiffApplier {
    private val hunkHeaderRegex = Regex("""^@@\s+-(\d+)(?:,(\d+))?\s+\+(\d+)(?:,(\d+))?\s+@@.*$""")

    /**
     * Aplica un diff unificado estándar sobre originalText devolviendo el archivo completo resultante.
     * Rechaza cualquier hunk cuyas líneas de contexto/eliminación no coincidan con el archivo real.
     */
    fun apply(originalText: String, diffText: String): Result<String> {
        val diffLines = diffText.lines()
        val hunks = mutableListOf<Pair<Int, List<String>>>()
        var idx = 0
        while (idx < diffLines.size) {
            val line = diffLines[idx]
            val match = hunkHeaderRegex.matchEntire(line)
            if (match != null) {
                val oldStart = (match.groupValues[1].toIntOrNull() ?: 1).coerceAtLeast(1)
                val expectedOldCount = match.groupValues[2].toIntOrNull() ?: 1
                val expectedNewCount = match.groupValues[4].toIntOrNull() ?: 1
                idx++
                val body = mutableListOf<String>()
                var seenOld = 0
                var seenNew = 0
                while (idx < diffLines.size &&
                    !diffLines[idx].startsWith("@@") &&
                    !diffLines[idx].startsWith("--- ") &&
                    !diffLines[idx].startsWith("+++ ") &&
                    !(seenOld >= expectedOldCount && seenNew >= expectedNewCount)
                ) {
                    val hLine = diffLines[idx]
                    when {
                        hLine.startsWith(" ") -> {
                            body.add(hLine)
                            seenOld++
                            seenNew++
                        }
                        hLine.startsWith("-") -> {
                            body.add(hLine)
                            seenOld++
                        }
                        hLine.startsWith("+") -> {
                            body.add(hLine)
                            seenNew++
                        }
                        hLine == "\\ No newline at end of file" -> Unit
                        hLine.isEmpty() && idx < diffLines.lastIndex && seenOld < expectedOldCount -> {
                            body.add(" ")
                            seenOld++
                            seenNew++
                        }
                    }
                    idx++
                }
                hunks.add(oldStart to body)
            } else {
                idx++
            }
        }
        if (hunks.isEmpty()) {
            return Result.failure(IllegalArgumentException("El diff no contiene bloques @@ válidos aplicables al archivo del repositorio."))
        }

        val hadTrailingNewline = originalText.endsWith("\n")
        val origLines = originalText.replace("\r\n", "\n").split("\n").toMutableList()
        if (hadTrailingNewline && origLines.isNotEmpty() && origLines.last().isEmpty()) {
            origLines.removeAt(origLines.lastIndex)
        }

        val resultLines = mutableListOf<String>()
        var cursor = 0

        for ((oldStart1Based, body) in hunks) {
            val expectedIndex = (oldStart1Based - 1).coerceAtLeast(0)
            val hunkOldLines = body.filter { it.startsWith(" ") || it.startsWith("-") }.map { it.substring(1) }

            val matchedStart = findHunkStart(origLines, cursor, expectedIndex, hunkOldLines)
                ?: return Result.failure(
                    IllegalStateException("El bloque del diff alrededor de la línea $oldStart1Based no coincide con el archivo actual en la rama base.")
                )

            while (cursor < matchedStart) {
                resultLines.add(origLines[cursor])
                cursor++
            }

            for (hLine in body) {
                when {
                    hLine.startsWith(" ") -> {
                        resultLines.add(origLines[cursor])
                        cursor++
                    }
                    hLine.startsWith("-") -> {
                        cursor++
                    }
                    hLine.startsWith("+") -> {
                        resultLines.add(hLine.substring(1))
                    }
                }
            }
        }

        while (cursor < origLines.size) {
            resultLines.add(origLines[cursor])
            cursor++
        }

        val out = resultLines.joinToString("\n")
        return Result.success(if (hadTrailingNewline) "$out\n" else out)
    }

    private fun findHunkStart(
        origLines: List<String>,
        minIndex: Int,
        preferredIndex: Int,
        oldSlice: List<String>
    ): Int? {
        if (oldSlice.isEmpty()) return preferredIndex.coerceIn(minIndex, origLines.size)
        if (matchesAt(origLines, preferredIndex, oldSlice)) return preferredIndex
        for (offset in 1..40) {
            val up = preferredIndex - offset
            if (up >= minIndex && matchesAt(origLines, up, oldSlice)) return up
            val down = preferredIndex + offset
            if (down <= origLines.size - oldSlice.size && matchesAt(origLines, down, oldSlice)) return down
        }
        return null
    }

    private fun matchesAt(origLines: List<String>, start: Int, oldSlice: List<String>): Boolean {
        if (start < 0 || start + oldSlice.size > origLines.size) return false
        for (i in oldSlice.indices) {
            if (origLines[start + i] != oldSlice[i]) return false
        }
        return true
    }
}

/**
 * Núcleo inmutable de Vía B: publica parches en ramas y Pull Requests de GitHub
 * y hace seguimiento de CI. No tiene método de merge ni permisos para editar workflows.
 */
class GitHubPrPublisher(
    private val store: SelfEditStore,
    private val coreGuard: ImmutableCoreGuard,
    private val auditLog: AuditLogManager,
    private val tokenStore: GitHubTokenStore,
    private val transport: GitHubHttpTransport = OkHttpGitHubTransport()
) {
    companion object {
        const val API_BASE = "https://api.github.com"
        const val MAX_CI_FIX_ATTEMPTS = 3

        private val VALID_SLUG_REGEX = Regex("^[A-Za-z0-9._-]+$")
        private val VALID_BRANCH_REGEX = Regex("^[A-Za-z0-9._/-]+$")

        private val BLOCKED_VIA_B_PATHS = listOf(
            ".github/",
            ".github",
            "workflows/",
            "codeowners",
            ".jks",
            ".keystore",
            "debug.keystore",
            "signingconfigs",
            "local.properties"
        )

        private val IMMUTABLE_CORE_PATH_MARKERS = listOf(
            "SelfEditPolicyAndCore.kt",
            "SelfEditPipeline.kt",
            "GitHubPrPublisher.kt",
            "GitHubTokenStore.kt",
            "DynamicContract.kt",
            "DynamicLayerManager.kt",
            "VeritasGate.kt",
            "bridge_entry.py",
            "aether_dynamic_host.py",
            "manifest.json"
        )

        private val FORBIDDEN_SECRET_PATTERNS = listOf(
            "ghp_",
            "github_pat_",
            "AIzaSy",
            "sk-ant-",
            "sk-proj-"
        )
    }

    private fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun buildHeaders(token: String): Map<String, String> = mapOf(
        "Accept" to "application/vnd.github+json",
        "Authorization" to "Bearer $token",
        "X-GitHub-Api-Version" to "2022-11-28",
        "User-Agent" to "AETHER-Android-ViaB/1.0"
    )

    fun isForbiddenRepoPath(repoPath: String): Boolean {
        val norm = AllowlistPolicy.normalizeRelativePath(repoPath).lowercase(Locale.US)
        if (norm.isBlank() || norm.contains("..") || norm.startsWith("/") || norm.contains('\u0000')) {
            return true
        }
        return BLOCKED_VIA_B_PATHS.any { marker ->
            norm == marker || norm.startsWith(marker) || norm.contains("/$marker")
        }
    }

    fun touchesImmutableCore(repoPath: String): Boolean {
        val norm = AllowlistPolicy.normalizeRelativePath(repoPath)
        return IMMUTABLE_CORE_PATH_MARKERS.any { marker ->
            norm.endsWith(marker, ignoreCase = true) || norm.contains(marker, ignoreCase = true)
        }
    }

    private fun validateCandidateKotlinOrConfigContent(targetPath: String, content: String): String? {
        if (content.isBlank()) return "El contenido resultante para '$targetPath' está vacío."
        if (isForbiddenRepoPath(targetPath)) {
            return "Ruta bloqueada por política Vía B: '$targetPath' no puede modificarse mediante PR automatizado."
        }
        FORBIDDEN_SECRET_PATTERNS.forEach { secretPrefix ->
            if (content.contains(secretPrefix)) {
                return "Bloqueo de seguridad: el contenido contiene un patrón de secreto/credencial ($secretPrefix...)."
            }
        }
        val secScan = AllowlistPolicy.scanForForbiddenAdditions(
            targetFile = targetPath,
            diffText = "",
            candidateContent = if (targetPath.endsWith(".kt")) "" else content
        )
        if (!secScan.safe && !targetPath.endsWith(".kt")) {
            return "Bloqueo de seguridad: ${secScan.violations.joinToString("; ")}"
        }
        if (targetPath.endsWith(".kt")) {
            listOf("consciente", "autónomo total", "autonomo total", "se mejora solo sin límites", "vida propia").forEach { hype ->
                if (content.contains(hype, ignoreCase = true)) {
                    return "Bloqueo de diseño honesto: término prohibido '$hype' detectado."
                }
            }
            listOf("READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "QUERY_ALL_PACKAGES", "REQUEST_INSTALL_PACKAGES").forEach { perm ->
                if (content.contains(perm)) {
                    return "Bloqueo de política: el parche intenta introducir permiso restringido $perm."
                }
            }
        }
        return null
    }

    private fun validateRepoConfig(owner: String, repo: String, baseBranch: String): String? {
        if (!VALID_SLUG_REGEX.matches(owner)) return "Propietario GitHub inválido: '$owner'"
        if (!VALID_SLUG_REGEX.matches(repo)) return "Nombre de repositorio GitHub inválido: '$repo'"
        if (!VALID_BRANCH_REGEX.matches(baseBranch) || baseBranch.contains("..")) return "Rama base inválida: '$baseBranch'"
        return null
    }

    private fun encodePathSegments(path: String): String {
        return AllowlistPolicy.normalizeRelativePath(path)
            .split('/')
            .filter { it.isNotBlank() }
            .joinToString("/") { seg -> URLEncoder.encode(seg, "UTF-8").replace("+", "%20") }
    }

    private fun encodeBranchSegment(branch: String): String =
        branch.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    suspend fun setMaxPrsPerDay(maxPrs: Int): SelfEditPolicyStateEntity {
        val clamped = maxPrs.coerceIn(1, 10)
        val current = store.getPolicyState()
        val updated = current.copy(maxPrsPerDay = clamped)
        store.savePolicyState(updated)
        auditLog.append(
            eventType = "PR_RATE_LIMIT_UPDATED",
            actor = "USUARIO",
            detail = "Límite diario de PRs (Vía B) ajustado a $clamped/día."
        )
        return updated
    }

    private suspend fun incrementDailyPrCount() {
        val today = todayKey()
        val current = store.getPolicyState()
        val nextCount = if (current.prDayKey == today) current.prsOpenedTodayCount + 1 else 1
        store.savePolicyState(
            current.copy(
                prDayKey = today,
                prsOpenedTodayCount = nextCount
            )
        )
    }

    suspend fun publishPullRequestForProposal(proposalId: Int): PrPublishResult {
        val coreStatus = coreGuard.verifyIntegrity()
        if (!coreStatus.valid) {
            return PrPublishResult(false, "Bloqueado: núcleo inmutable comprometido (${coreStatus.summary}).")
        }

        val policy = store.getPolicyState()
        if (policy.emergencyStopActive) {
            return PrPublishResult(false, "Parada de emergencia activa. No se pueden abrir PRs.")
        }

        val today = todayKey()
        val prsToday = if (policy.prDayKey == today) policy.prsOpenedTodayCount else 0
        if (prsToday >= policy.maxPrsPerDay) {
            return PrPublishResult(false, "Límite diario de PRs alcanzado ($prsToday/${policy.maxPrsPerDay} hoy).")
        }

        val token = tokenStore.readToken()?.takeIf { it.isNotBlank() }
            ?: return PrPublishResult(false, "Configura primero el token fine-grained de GitHub en esta pantalla.")

        val cfg = tokenStore.getRepoConfig()
        val cfgErr = validateRepoConfig(cfg.owner, cfg.repo, cfg.baseBranch)
        if (cfgErr != null) {
            return PrPublishResult(false, cfgErr)
        }

        val proposal = store.getProposalById(proposalId)
            ?: return PrPublishResult(false, "Propuesta #$proposalId no encontrada.")

        val targetPath = AllowlistPolicy.normalizeRelativePath(proposal.targetFile)
        if (targetPath.isBlank()) {
            return PrPublishResult(false, "La propuesta no indica ruta de archivo destino en el repositorio.")
        }
        if (isForbiddenRepoPath(targetPath)) {
            auditLog.append(
                eventType = "PR_BLOCKED_FORBIDDEN_PATH",
                proposalId = proposal.id,
                targetFile = targetPath,
                actor = "SISTEMA",
                detail = "Intento de abrir PR sobre ruta prohibida en Vía B: $targetPath"
            )
            return PrPublishResult(false, "Ruta prohibida en Vía B: no se permiten cambios en '$targetPath'.")
        }

        val existingPr = store.getPullRequestByProposalId(proposal.id)
        if (existingPr != null && existingPr.status in setOf(PrStatus.OPEN, PrStatus.CI_PENDING, PrStatus.CI_PASSED, PrStatus.CI_FAILED)) {
            return PrPublishResult(false, "Ya existe el PR #${existingPr.prNumber} abierto para esta propuesta.", existingPr)
        }

        val headers = buildHeaders(token)
        val owner = cfg.owner
        val repo = cfg.repo
        val baseBranch = cfg.baseBranch
        val encodedPath = encodePathSegments(targetPath)

        // 1. Obtener SHA de la rama base (p. ej. main)
        val refResp = executeSafe(
            method = "GET",
            url = "$API_BASE/repos/$owner/$repo/git/ref/heads/${encodeBranchSegment(baseBranch)}",
            headers = headers
        )
        if (refResp.statusCode !in 200..299) {
            return handleGitHubHttpError(proposal.id, targetPath, "consultar rama '$baseBranch'", refResp)
        }
        val refJson = parseJsonSafe(refResp.body)
        @Suppress("UNCHECKED_CAST")
        val refObj = refJson?.get("object") as? Map<String, Any?>
        val baseSha = (refObj?.get("sha") as? String).orEmpty()
        if (baseSha.isBlank()) {
            return PrPublishResult(false, "GitHub no devolvió el SHA de la rama '$baseBranch'.")
        }

        // 2. Obtener archivo actual desde GitHub para tener su blob SHA y verificar aplicación limpia del diff
        val contentGetResp = executeSafe(
            method = "GET",
            url = "$API_BASE/repos/$owner/$repo/contents/$encodedPath?ref=${URLEncoder.encode(baseBranch, "UTF-8")}",
            headers = headers
        )
        var existingFileSha: String? = null
        var remoteOriginalText = ""
        if (contentGetResp.statusCode in 200..299) {
            val fileJson = parseJsonSafe(contentGetResp.body)
            existingFileSha = fileJson?.get("sha") as? String
            val encodedContent = (fileJson?.get("content") as? String).orEmpty().replace("\n", "").replace("\r", "")
            if (encodedContent.isNotBlank()) {
                remoteOriginalText = String(Base64.getDecoder().decode(encodedContent), Charsets.UTF_8)
            }
        } else if (contentGetResp.statusCode != 404) {
            return handleGitHubHttpError(proposal.id, targetPath, "leer '$targetPath' en '$baseBranch'", contentGetResp)
        }

        // 3. Resolver contenido final a commitear
        val finalContentResult = resolveViaBFileContent(proposal, remoteOriginalText)
        val finalContent = finalContentResult.getOrElse { err ->
            return PrPublishResult(false, err.message ?: "No se pudo preparar el contenido del parche.")
        }

        val validationViolation = validateCandidateKotlinOrConfigContent(targetPath, finalContent)
        if (validationViolation != null) {
            return PrPublishResult(false, validationViolation)
        }

        // 4. Crear rama dedicada (nunca push directo a main)
        val shortHash = (proposal.diffSha256.ifBlank { SelfEditHashUtil.sha256(finalContent) }).take(8)
        val headBranch = "aether/p${proposal.id}-$shortHash"
        val createRefBody = DynamicJsonCodec.toJsonValue(
            linkedMapOf(
                "ref" to "refs/heads/$headBranch",
                "sha" to baseSha
            )
        )
        val createRefResp = executeSafe(
            method = "POST",
            url = "$API_BASE/repos/$owner/$repo/git/refs",
            headers = headers,
            bodyJson = createRefBody
        )
        // Si ya existía esa rama de un intento interrumpido, seguimos si podemos leerla; si falla con 403/401 abortamos.
        if (createRefResp.statusCode !in 200..299 && createRefResp.statusCode != 422) {
            return handleGitHubHttpError(proposal.id, targetPath, "crear rama '$headBranch'", createRefResp)
        }

        // Si ya existía la rama (422), leemos SHA actual del archivo en esa rama para no chocar
        if (createRefResp.statusCode == 422) {
            val branchFileResp = executeSafe(
                method = "GET",
                url = "$API_BASE/repos/$owner/$repo/contents/$encodedPath?ref=${URLEncoder.encode(headBranch, "UTF-8")}",
                headers = headers
            )
            if (branchFileResp.statusCode in 200..299) {
                existingFileSha = parseJsonSafe(branchFileResp.body)?.get("sha") as? String
            }
        }

        // 5. Crear commit en headBranch vía Contents API
        val contentB64 = Base64.getEncoder().encodeToString(finalContent.toByteArray(Charsets.UTF_8))
        val putPayload = linkedMapOf<String, Any?>(
            "message" to "aether(via-b): propuesta #${proposal.id} - ${proposal.titulo.take(65)}",
            "content" to contentB64,
            "branch" to headBranch
        )
        if (!existingFileSha.isNullOrBlank()) {
            putPayload["sha"] = existingFileSha
        }
        val commitResp = executeSafe(
            method = "PUT",
            url = "$API_BASE/repos/$owner/$repo/contents/$encodedPath",
            headers = headers,
            bodyJson = DynamicJsonCodec.toJsonValue(putPayload)
        )
        if (commitResp.statusCode !in 200..299) {
            return handleGitHubHttpError(proposal.id, targetPath, "subir commit en '$headBranch'", commitResp)
        }
        val commitJson = parseJsonSafe(commitResp.body)
        @Suppress("UNCHECKED_CAST")
        val commitMeta = commitJson?.get("commit") as? Map<String, Any?>
        val headSha = (commitMeta?.get("sha") as? String).orEmpty().ifBlank { baseSha }

        // 6. Abrir Pull Request hacia baseBranch (main) — sin auto-merge ni fusión
        val coreTouched = touchesImmutableCore(targetPath)
        val prBody = buildPrBody(proposal, targetPath, coreTouched)
        val createPrJson = DynamicJsonCodec.toJsonValue(
            linkedMapOf(
                "title" to "[AETHER Vía B #${proposal.id}] ${proposal.titulo.take(80)}",
                "head" to headBranch,
                "base" to baseBranch,
                "body" to prBody,
                "maintainer_can_modify" to true
            )
        )
        val prResp = executeSafe(
            method = "POST",
            url = "$API_BASE/repos/$owner/$repo/pulls",
            headers = headers,
            bodyJson = createPrJson
        )
        if (prResp.statusCode !in 200..299) {
            return handleGitHubHttpError(proposal.id, targetPath, "abrir Pull Request", prResp)
        }
        val prJson = parseJsonSafe(prResp.body)
        val prNumber = (prJson?.get("number") as? Number)?.toInt() ?: 0
        val prUrl = (prJson?.get("html_url") as? String).orEmpty()
        @Suppress("UNCHECKED_CAST")
        val prHead = prJson?.get("head") as? Map<String, Any?>
        val prHeadSha = (prHead?.get("sha") as? String).orEmpty().ifBlank { headSha }

        val now = System.currentTimeMillis()
        val record = store.savePullRequest(
            PullRequestRecordEntity(
                proposalId = proposal.id,
                repoOwner = owner,
                repoName = repo,
                baseBranch = baseBranch,
                headBranch = headBranch,
                targetFile = targetPath,
                prNumber = prNumber,
                prUrl = prUrl,
                headSha = prHeadSha,
                status = PrStatus.CI_PENDING,
                ciSummary = if (coreTouched) {
                    "PR #$prNumber abierto. ADVERTENCIA: toca núcleo inmutable (el CI exigirá etiqueta 'core-change-approved' y revisión humana)."
                } else {
                    "PR #$prNumber abierto en rama $headBranch. Esperando comprobaciones de GitHub Actions."
                },
                lastFailureLog = "",
                fixAttempts = 0,
                maxFixAttempts = MAX_CI_FIX_ATTEMPTS,
                touchesImmutableCore = coreTouched,
                createdAtMs = now,
                updatedAtMs = now
            )
        )

        incrementDailyPrCount()
        store.updateProposal(
            proposal.copy(
                lastTestSummary = "PR #$prNumber abierto en GitHub (${PrStatus.CI_PENDING}). El merge requiere tu aprobación manual en GitHub."
            )
        )
        auditLog.append(
            eventType = "PR_OPENED_VIA_B",
            proposalId = proposal.id,
            targetFile = targetPath,
            actor = "USUARIO",
            detail = "PR #$prNumber abierto ($owner/$repo $headBranch -> $baseBranch). SHA ${prHeadSha.take(8)}."
        )

        return PrPublishResult(
            success = true,
            message = "PR #$prNumber abierto en GitHub ($headBranch -> $baseBranch). Revisa y haz merge manualmente tras pasar el CI.",
            pullRequest = record,
            httpStatusCode = prResp.statusCode
        )
    }

    private fun resolveViaBFileContent(
        proposal: EvolutionProposal,
        remoteOriginalText: String
    ): Result<String> {
        if (proposal.proposedContent.isNotBlank()) {
            return Result.success(proposal.proposedContent)
        }
        if (remoteOriginalText.isBlank()) {
            return Result.failure(
                IllegalStateException("El archivo '${proposal.targetFile}' no existe en la rama base y la propuesta no incluye contenido completo.")
            )
        }
        if (proposal.diffText.isBlank()) {
            return Result.failure(IllegalStateException("La propuesta no contiene un diff ni contenido propuesto."))
        }
        return UnifiedDiffApplier.apply(remoteOriginalText, proposal.diffText)
    }

    private fun buildPrBody(
        proposal: EvolutionProposal,
        targetPath: String,
        coreTouched: Boolean
    ): String = buildString {
        appendLine("## Propuesta Vía B generada por AETHER (requiere merge humano)")
        appendLine("- **Propuesta ID:** #${proposal.id}")
        appendLine("- **Archivo objetivo:** `$targetPath`")
        appendLine("- **Riesgo estimado:** ${proposal.riesgo}")
        appendLine("- **SHA-256 diff:** `${proposal.diffSha256}`")
        appendLine("- **Problema:** ${proposal.problema}")
        appendLine("- **Propuesta:** ${proposal.propuesta}")
        if (coreTouched) {
            appendLine()
            appendLine("> **ATENCIÓN:** Este archivo pertenece al núcleo inmutable / capa de contrato. El workflow de CI fallará automáticamente salvo que el propietario del repositorio autorice explícitamente el PR añadiendo la etiqueta `core-change-approved` y aprobando la revisión CODEOWNERS.")
        }
        appendLine()
        appendLine("### Regla de aprobación")
        appendLine("AETHER no tiene permisos de merge ni de edición sobre `.github/workflows/`. El único mecanismo que aprueba e integra este cambio es el **merge manual en GitHub** tras pasar build, tests unitarios, lint y verificación del manifiesto inmutable.")
    }

    suspend fun pollPullRequestStatus(prId: Int): PrCiPollResult {
        val pr = store.getPullRequestById(prId)
            ?: return PrCiPollResult(false, "Registro de PR #$prId no encontrado.")
        val token = tokenStore.readToken()?.takeIf { it.isNotBlank() }
            ?: return PrCiPollResult(false, "Falta el token de GitHub para consultar el estado del CI.")

        val headers = buildHeaders(token)

        // 1. Estado del Pull Request (abierto / cerrado / mergeado / head sha)
        val prResp = executeSafe(
            method = "GET",
            url = "$API_BASE/repos/${pr.repoOwner}/${pr.repoName}/pulls/${pr.prNumber}",
            headers = headers
        )
        if (prResp.statusCode !in 200..299) {
            return PrCiPollResult(false, "Error HTTP ${prResp.statusCode} al consultar PR #${pr.prNumber}.", pr)
        }
        val prJson = parseJsonSafe(prResp.body)
        val state = (prJson?.get("state") as? String).orEmpty().lowercase(Locale.US)
        val merged = (prJson?.get("merged") as? Boolean) ?: false
        @Suppress("UNCHECKED_CAST")
        val headMap = prJson?.get("head") as? Map<String, Any?>
        val latestHeadSha = (headMap?.get("sha") as? String).orEmpty().ifBlank { pr.headSha }
        val prUrl = (prJson?.get("html_url") as? String).orEmpty().ifBlank { pr.prUrl }

        if (merged) {
            val saved = store.savePullRequest(
                pr.copy(
                    headSha = latestHeadSha,
                    prUrl = prUrl,
                    status = PrStatus.MERGED,
                    ciSummary = "PR #${pr.prNumber} aprobado y mergeado por el usuario en GitHub.",
                    updatedAtMs = System.currentTimeMillis()
                )
            )
            store.getProposalById(pr.proposalId)?.let { prop ->
                store.updateProposal(prop.copy(estado = ProposalStatus.APPLIED, lastTestSummary = saved.ciSummary))
            }
            auditLog.append(
                eventType = "PR_MERGED_HUMAN",
                proposalId = pr.proposalId,
                targetFile = pr.targetFile,
                actor = "USUARIO",
                detail = "PR #${pr.prNumber} detectado como MERGED en GitHub."
            )
            return PrCiPollResult(true, saved.ciSummary, saved)
        }

        if (state == "closed") {
            val saved = store.savePullRequest(
                pr.copy(
                    headSha = latestHeadSha,
                    prUrl = prUrl,
                    status = PrStatus.CLOSED,
                    ciSummary = "PR #${pr.prNumber} cerrado sin merge.",
                    updatedAtMs = System.currentTimeMillis()
                )
            )
            return PrCiPollResult(true, saved.ciSummary, saved)
        }

        // 2. Check runs para el headSha actual
        val checksResp = executeSafe(
            method = "GET",
            url = "$API_BASE/repos/${pr.repoOwner}/${pr.repoName}/commits/$latestHeadSha/check-runs",
            headers = headers
        )
        var anyFailed = false
        var anyPending = false
        val checkSummaries = mutableListOf<String>()
        var failureSnippet = ""

        if (checksResp.statusCode in 200..299) {
            val checksJson = parseJsonSafe(checksResp.body)
            @Suppress("UNCHECKED_CAST")
            val runs = checksJson?.get("check_runs") as? List<Map<String, Any?>> ?: emptyList()
            for (run in runs) {
                val name = (run["name"] as? String).orEmpty()
                val runStatus = (run["status"] as? String).orEmpty()
                val conclusion = (run["conclusion"] as? String).orEmpty()
                @Suppress("UNCHECKED_CAST")
                val outputMap = run["output"] as? Map<String, Any?>
                val outputSummary = (outputMap?.get("summary") as? String).orEmpty()
                val outputTitle = (outputMap?.get("title") as? String).orEmpty()

                checkSummaries.add("$name: ${conclusion.ifBlank { runStatus }}")
                if (runStatus != "completed") {
                    anyPending = true
                } else if (conclusion in setOf("failure", "timed_out", "cancelled", "action_required")) {
                    anyFailed = true
                    if (failureSnippet.isBlank()) {
                        failureSnippet = listOf(name, outputTitle, outputSummary)
                            .filter { it.isNotBlank() }
                            .joinToString(" — ")
                    }
                }
            }
        }

        // 3. Actions workflow runs por rama como respaldo/detalle de logs
        val actionsResp = executeSafe(
            method = "GET",
            url = "$API_BASE/repos/${pr.repoOwner}/${pr.repoName}/actions/runs?branch=${URLEncoder.encode(pr.headBranch, "UTF-8")}&per_page=3",
            headers = headers
        )
        if (actionsResp.statusCode in 200..299) {
            val actionsJson = parseJsonSafe(actionsResp.body)
            @Suppress("UNCHECKED_CAST")
            val workflowRuns = actionsJson?.get("workflow_runs") as? List<Map<String, Any?>> ?: emptyList()
            val latestRun = workflowRuns.firstOrNull { (it["head_sha"] as? String) == latestHeadSha } ?: workflowRuns.firstOrNull()
            if (latestRun != null) {
                val wfName = (latestRun["name"] as? String).orEmpty()
                val wfStatus = (latestRun["status"] as? String).orEmpty()
                val wfConclusion = (latestRun["conclusion"] as? String).orEmpty()
                val runId = (latestRun["id"] as? Number)?.toLong() ?: 0L
                if (checkSummaries.isEmpty()) {
                    checkSummaries.add("$wfName: ${wfConclusion.ifBlank { wfStatus }}")
                }
                if (wfStatus != "completed") {
                    anyPending = true
                } else if (wfConclusion == "failure") {
                    anyFailed = true
                    if (runId > 0L && failureSnippet.isBlank()) {
                        failureSnippet = fetchFailedJobSummary(pr.repoOwner, pr.repoName, runId, headers)
                    }
                }
            }
        }

        val nextStatus = when {
            pr.status == PrStatus.STOPPED_MAX_RETRIES && latestHeadSha == pr.headSha -> PrStatus.STOPPED_MAX_RETRIES
            anyFailed -> PrStatus.CI_FAILED
            anyPending || checkSummaries.isEmpty() -> PrStatus.CI_PENDING
            else -> PrStatus.CI_PASSED
        }
        val ciSummary = when (nextStatus) {
            PrStatus.CI_PASSED -> "CI OK: ${checkSummaries.joinToString(", ")}. Listo para tu revisión y merge en GitHub."
            PrStatus.CI_FAILED -> "CI FALLÓ: ${checkSummaries.joinToString(", ")}"
            PrStatus.STOPPED_MAX_RETRIES -> "Detenido tras ${pr.fixAttempts}/${pr.maxFixAttempts} intentos de corrección fallidos. Requiere intervención manual."
            else -> if (checkSummaries.isEmpty()) "CI pendiente o sin workflows ejecutados todavía." else "CI en curso: ${checkSummaries.joinToString(", ")}"
        }

        val saved = store.savePullRequest(
            pr.copy(
                headSha = latestHeadSha,
                prUrl = prUrl,
                status = nextStatus,
                ciSummary = ciSummary,
                lastFailureLog = failureSnippet.ifBlank { pr.lastFailureLog },
                updatedAtMs = System.currentTimeMillis()
            )
        )
        return PrCiPollResult(true, ciSummary, saved)
    }

    private fun fetchFailedJobSummary(
        owner: String,
        repo: String,
        runId: Long,
        headers: Map<String, String>
    ): String {
        val jobsResp = executeSafe(
            method = "GET",
            url = "$API_BASE/repos/$owner/$repo/actions/runs/$runId/jobs",
            headers = headers
        )
        if (jobsResp.statusCode !in 200..299) return "Workflow run #$runId falló (HTTP ${jobsResp.statusCode})."
        val jobsJson = parseJsonSafe(jobsResp.body)
        @Suppress("UNCHECKED_CAST")
        val jobs = jobsJson?.get("jobs") as? List<Map<String, Any?>> ?: emptyList()
        val failedJob = jobs.firstOrNull { (it["conclusion"] as? String) == "failure" } ?: return "Workflow run #$runId falló."
        val jobName = (failedJob["name"] as? String).orEmpty()
        @Suppress("UNCHECKED_CAST")
        val steps = failedJob["steps"] as? List<Map<String, Any?>> ?: emptyList()
        val failedStep = steps.firstOrNull { (it["conclusion"] as? String) == "failure" }?.get("name") as? String
        return "Job '$jobName' falló en paso '${failedStep ?: "desconocido"}'."
    }

    /**
     * Lee el fallo de CI e intenta empujar un commit corrector en la misma rama del PR.
     * Límite estricto: máximo 3 intentos (MAX_CI_FIX_ATTEMPTS = 3). Después se detiene y avisa al usuario.
     */
    suspend fun proposeAndPushCiFixIfFailed(
        prId: Int,
        fixGenerator: suspend (PullRequestRecordEntity, String) -> Result<Pair<String, String>>
    ): PrCiFixResult {
        val coreStatus = coreGuard.verifyIntegrity()
        if (!coreStatus.valid) {
            return PrCiFixResult(false, false, "Bloqueado: núcleo inmutable comprometido.")
        }
        val policy = store.getPolicyState()
        if (policy.emergencyStopActive) {
            return PrCiFixResult(false, false, "Parada de emergencia activa.")
        }

        val pr = store.getPullRequestById(prId)
            ?: return PrCiFixResult(false, false, "Registro de PR #$prId no encontrado.")

        if (isForbiddenRepoPath(pr.targetFile)) {
            return PrCiFixResult(false, false, "Ruta prohibida en Vía B: ${pr.targetFile}")
        }
        if (pr.status in setOf(PrStatus.MERGED, PrStatus.CLOSED)) {
            return PrCiFixResult(false, false, "El PR #${pr.prNumber} ya está en estado ${pr.status}.")
        }
        if (pr.fixAttempts >= pr.maxFixAttempts || pr.status == PrStatus.STOPPED_MAX_RETRIES) {
            val stopped = store.savePullRequest(
                pr.copy(
                    status = PrStatus.STOPPED_MAX_RETRIES,
                    ciSummary = "Detenido: alcanzó el límite de ${pr.maxFixAttempts} intentos de fix de CI. Se requiere revisión humana en GitHub.",
                    updatedAtMs = System.currentTimeMillis()
                )
            )
            auditLog.append(
                eventType = "PR_CI_FIX_LIMIT_REACHED",
                proposalId = pr.proposalId,
                targetFile = pr.targetFile,
                actor = "SISTEMA",
                detail = "PR #${pr.prNumber} detenido al alcanzar ${pr.fixAttempts}/${pr.maxFixAttempts} intentos fallidos."
            )
            return PrCiFixResult(
                success = false,
                stoppedByLimit = true,
                message = "Límite de ${pr.maxFixAttempts} intentos de corrección alcanzado para PR #${pr.prNumber}. Revisa el fallo manualmente en GitHub.",
                pullRequest = stopped
            )
        }

        if (pr.status != PrStatus.CI_FAILED) {
            return PrCiFixResult(false, false, "El PR #${pr.prNumber} no está en estado CI_FAILED (estado actual: ${pr.status}).", pr)
        }

        val token = tokenStore.readToken()?.takeIf { it.isNotBlank() }
            ?: return PrCiFixResult(false, false, "Falta el token de GitHub para enviar el commit corrector.", pr)

        val headers = buildHeaders(token)
        val encodedPath = encodePathSegments(pr.targetFile)
        val currentFileResp = executeSafe(
            method = "GET",
            url = "$API_BASE/repos/${pr.repoOwner}/${pr.repoName}/contents/$encodedPath?ref=${URLEncoder.encode(pr.headBranch, "UTF-8")}",
            headers = headers
        )
        if (currentFileResp.statusCode !in 200..299) {
            return PrCiFixResult(false, false, "No se pudo leer '${pr.targetFile}' de la rama '${pr.headBranch}' (HTTP ${currentFileResp.statusCode}).", pr)
        }
        val fileJson = parseJsonSafe(currentFileResp.body)
        val fileSha = (fileJson?.get("sha") as? String).orEmpty()
        val encodedContent = (fileJson?.get("content") as? String).orEmpty().replace("\n", "").replace("\r", "")
        val currentText = if (encodedContent.isNotBlank()) {
            String(Base64.getDecoder().decode(encodedContent), Charsets.UTF_8)
        } else ""

        val generated = fixGenerator(pr, currentText)
        val (fixedContent, commitMsg) = generated.getOrElse { err ->
            return PrCiFixResult(false, false, err.message ?: "No se pudo generar un fix válido para el fallo del CI.", pr)
        }

        val validationViolation = validateCandidateKotlinOrConfigContent(pr.targetFile, fixedContent)
        if (validationViolation != null) {
            return PrCiFixResult(false, false, validationViolation, pr)
        }
        if (fixedContent == currentText) {
            return PrCiFixResult(false, false, "La corrección propuesta es idéntica al archivo actual; no se envió commit vacío.", pr)
        }

        val nextAttempt = pr.fixAttempts + 1
        val payload = linkedMapOf<String, Any?>(
            "message" to "aether(ci-fix $nextAttempt/${pr.maxFixAttempts}): ${commitMsg.take(72)}",
            "content" to Base64.getEncoder().encodeToString(fixedContent.toByteArray(Charsets.UTF_8)),
            "branch" to pr.headBranch
        )
        if (fileSha.isNotBlank()) {
            payload["sha"] = fileSha
        }
        val putResp = executeSafe(
            method = "PUT",
            url = "$API_BASE/repos/${pr.repoOwner}/${pr.repoName}/contents/$encodedPath",
            headers = headers,
            bodyJson = DynamicJsonCodec.toJsonValue(payload)
        )
        if (putResp.statusCode !in 200..299) {
            val detail = extractGitHubMessage(putResp.body)
            return PrCiFixResult(
                success = false,
                stoppedByLimit = false,
                message = "GitHub rechazó el commit corrector (HTTP ${putResp.statusCode}): $detail",
                pullRequest = pr
            )
        }

        val putJson = parseJsonSafe(putResp.body)
        @Suppress("UNCHECKED_CAST")
        val commitObj = putJson?.get("commit") as? Map<String, Any?>
        val newHeadSha = (commitObj?.get("sha") as? String).orEmpty().ifBlank { pr.headSha }

        val updated = store.savePullRequest(
            pr.copy(
                headSha = newHeadSha,
                fixAttempts = nextAttempt,
                status = PrStatus.CI_PENDING,
                ciSummary = "Commit corrector $nextAttempt/${pr.maxFixAttempts} enviado a '${pr.headBranch}'. Esperando nuevo resultado de CI.",
                updatedAtMs = System.currentTimeMillis()
            )
        )
        auditLog.append(
            eventType = "PR_CI_FIX_COMMIT_PUSHED",
            proposalId = pr.proposalId,
            targetFile = pr.targetFile,
            actor = "SISTEMA",
            detail = "Intento $nextAttempt/${pr.maxFixAttempts} en PR #${pr.prNumber} (${newHeadSha.take(8)}): $commitMsg"
        )
        return PrCiFixResult(
            success = true,
            stoppedByLimit = false,
            message = "Commit corrector $nextAttempt/${pr.maxFixAttempts} enviado a la rama '${pr.headBranch}'.",
            pullRequest = updated
        )
    }

    private fun executeSafe(
        method: String,
        url: String,
        headers: Map<String, String>,
        bodyJson: String? = null
    ): GitHubHttpResponse {
        return try {
            OkHttpGitHubTransport.validateGitHubApiUrl(url)
            transport.execute(method, url, headers, bodyJson)
        } catch (e: Exception) {
            GitHubHttpResponse(statusCode = 0, body = "{\"message\":\"${e.message?.replace("\"", "'")}\"}")
        }
    }

    private fun parseJsonSafe(raw: String): Map<String, Any?>? {
        return try {
            if (raw.isBlank()) null else StrictJsonObjectParser.parseObject(raw)
        } catch (_: Exception) {
            null
        }
    }

    private fun extractGitHubMessage(body: String): String {
        val parsed = parseJsonSafe(body)
        val msg = parsed?.get("message") as? String
        return msg?.takeIf { it.isNotBlank() } ?: body.take(180).ifBlank { "Sin detalle" }
    }

    private suspend fun handleGitHubHttpError(
        proposalId: Int,
        targetPath: String,
        action: String,
        resp: GitHubHttpResponse
    ): PrPublishResult {
        val ghMsg = extractGitHubMessage(resp.body)
        val humanHint = when (resp.statusCode) {
            401 -> "Token inválido o caducado (HTTP 401)."
            403 -> "Permiso denegado por GitHub (HTTP 403). Verifica que el token fine-grained tenga Contents (R/W) y Pull Requests (R/W) para este repo."
            404 -> "Repositorio, rama o archivo no encontrado (HTTP 404)."
            422 -> "Validación rechazada por GitHub (HTTP 422): $ghMsg"
            0 -> "Error de red o restricción de host: $ghMsg"
            else -> "Error HTTP ${resp.statusCode}: $ghMsg"
        }
        auditLog.append(
            eventType = "PR_PUBLISH_ERROR",
            proposalId = proposalId,
            targetFile = targetPath,
            actor = "SISTEMA",
            detail = "Fallo al $action: $humanHint"
        )
        return PrPublishResult(false, "Error al $action: $humanHint", httpStatusCode = resp.statusCode)
    }
}
