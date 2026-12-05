package com.example.evolution

import com.example.db.SelfEditStore
import com.example.model.EvolutionProposal
import com.example.model.PatchApplyOutcome
import com.example.model.PatchBackupEntity
import com.example.model.PostCheckResult
import com.example.model.PreValidationResult
import com.example.model.ProposalStatus
import com.example.model.SelfEditPolicyStateEntity
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Properties

object StrictJsonObjectParser {
    fun parseObject(input: String): Map<String, Any?> {
        var pos = 0
        val len = input.length

        fun skipWs() {
            while (pos < len && input[pos].isWhitespace()) pos++
        }

        fun parseString(): String {
            if (pos >= len || input[pos] != '"') throw IllegalArgumentException("Se esperaba '\"' en posición $pos")
            pos++
            val sb = StringBuilder()
            while (pos < len) {
                val c = input[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= len) throw IllegalArgumentException("Escape incompleto")
                        val esc = input[pos++]
                        when (esc) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > len) throw IllegalArgumentException("Unicode escape incompleto")
                                val hex = input.substring(pos, pos + 4)
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("Escape inválido '\\$esc'")
                        }
                    }
                    else -> {
                        if (c.code < 0x20) throw IllegalArgumentException("Carácter de control en cadena JSON")
                        sb.append(c)
                    }
                }
            }
            throw IllegalArgumentException("Cadena JSON sin cerrar")
        }

        lateinit var parseValue: () -> Any?

        fun parseArray(): List<Any?> {
            pos++
            skipWs()
            val out = mutableListOf<Any?>()
            if (pos < len && input[pos] == ']') {
                pos++
                return out
            }
            while (true) {
                skipWs()
                out.add(parseValue())
                skipWs()
                if (pos >= len) throw IllegalArgumentException("Array JSON sin cerrar")
                when (input[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return out
                    }
                    else -> throw IllegalArgumentException("Se esperaba ',' o ']' en posición $pos")
                }
            }
        }

        fun parseMap(): Map<String, Any?> {
            if (pos >= len || input[pos] != '{') throw IllegalArgumentException("Se esperaba '{' en posición $pos")
            pos++
            skipWs()
            val map = linkedMapOf<String, Any?>()
            if (pos < len && input[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWs()
                val key = parseString()
                skipWs()
                if (pos >= len || input[pos] != ':') throw IllegalArgumentException("Se esperaba ':' tras clave '$key'")
                pos++
                skipWs()
                map[key] = parseValue()
                skipWs()
                if (pos >= len) throw IllegalArgumentException("Objeto JSON sin cerrar")
                when (input[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Se esperaba ',' o '}' en posición $pos")
                }
            }
        }

        fun parseNumber(): Number {
            val start = pos
            if (input[pos] == '-') pos++
            var hasDigits = false
            while (pos < len && input[pos].isDigit()) {
                pos++
                hasDigits = true
            }
            if (!hasDigits) throw IllegalArgumentException("Número JSON inválido en posición $start")
            var isFloat = false
            if (pos < len && input[pos] == '.') {
                isFloat = true
                pos++
                if (pos >= len || !input[pos].isDigit()) throw IllegalArgumentException("Decimal inválido en posición $pos")
                while (pos < len && input[pos].isDigit()) pos++
            }
            if (pos < len && (input[pos] == 'e' || input[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < len && (input[pos] == '+' || input[pos] == '-')) pos++
                if (pos >= len || !input[pos].isDigit()) throw IllegalArgumentException("Exponente inválido en posición $pos")
                while (pos < len && input[pos].isDigit()) pos++
            }
            val raw = input.substring(start, pos)
            return if (isFloat) raw.toDouble() else raw.toLong()
        }

        parseValue = {
            skipWs()
            if (pos >= len) throw IllegalArgumentException("Valor JSON inesperado EOF")
            when (val ch = input[pos]) {
                '"' -> parseString()
                '{' -> parseMap()
                '[' -> parseArray()
                't' -> {
                    if (!input.startsWith("true", pos)) throw IllegalArgumentException("Literal inválido en $pos")
                    pos += 4
                    true
                }
                'f' -> {
                    if (!input.startsWith("false", pos)) throw IllegalArgumentException("Literal inválido en $pos")
                    pos += 5
                    false
                }
                'n' -> {
                    if (!input.startsWith("null", pos)) throw IllegalArgumentException("Literal inválido en $pos")
                    pos += 4
                    null
                }
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Carácter inesperado '$ch' en posición $pos")
            }
        }

        skipWs()
        val result = parseMap()
        skipWs()
        if (pos != len) throw IllegalArgumentException("Contenido extra tras cierre del objeto JSON en posición $pos")
        return result
    }
}

data class ApprovalDecisionResult(
    val ok: Boolean,
    val message: String,
    val updatedProposal: EvolutionProposal? = null
)

data class ExecutionAuthResult(
    val authorized: Boolean,
    val reason: String,
    val proposal: EvolutionProposal
)

data class WatchdogBootResult(
    val autoRolledBack: Boolean,
    val bootFailuresCount: Int,
    val message: String,
    val restoredBackupId: Int? = null
)

class ApprovalManager(
    private val store: SelfEditStore,
    private val coreGuard: ImmutableCoreGuard,
    private val auditLog: AuditLogManager
) {
    private fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    suspend fun approveProposal(proposalId: Int): ApprovalDecisionResult {
        val coreStatus = coreGuard.verifyIntegrity()
        if (!coreStatus.valid) {
            return ApprovalDecisionResult(false, "Bloqueado: ${coreStatus.summary}")
        }
        val policy = store.getPolicyState()
        if (policy.emergencyStopActive) {
            return ApprovalDecisionResult(false, "Parada de emergencia activa. No se pueden aprobar cambios.")
        }
        val proposal = store.getProposalById(proposalId)
            ?: return ApprovalDecisionResult(false, "Propuesta #$proposalId no encontrada.")

        if (proposal.requiresRecompile || AllowlistPolicy.isKotlinOrCompiledTarget(proposal.targetFile)) {
            val marked = proposal.copy(estado = ProposalStatus.REQUIRES_RECOMPILE, requiresRecompile = true)
            store.updateProposal(marked)
            return ApprovalDecisionResult(
                ok = false,
                message = "Este cambio afecta código Kotlin compilado (Vía B: PR en GitHub o AI Studio).",
                updatedProposal = marked
            )
        }
        if (proposal.diffText.isBlank() || proposal.targetFile.isBlank()) {
            return ApprovalDecisionResult(false, "La propuesta no contiene un archivo objetivo ni un diff verificable.")
        }

        val currentDiffSha = SelfEditHashUtil.sha256(proposal.diffText)
        val now = System.currentTimeMillis()
        val approved = proposal.copy(
            estado = ProposalStatus.APPROVED,
            diffSha256 = currentDiffSha,
            approvedDiffSha256 = currentDiffSha,
            approvedAtMs = now
        )
        store.updateProposal(approved)
        auditLog.append(
            eventType = "USER_APPROVED",
            proposalId = approved.id,
            targetFile = approved.targetFile,
            actor = "USUARIO",
            detail = "Aprobado explícitamente con hash SHA-256 ${currentDiffSha.take(12)}..."
        )
        return ApprovalDecisionResult(true, "Propuesta #${approved.id} aprobada (hash ${currentDiffSha.take(10)}).", approved)
    }

    suspend fun rejectProposal(proposalId: Int, reason: String = "Rechazada manualmente por el usuario"): ApprovalDecisionResult {
        val proposal = store.getProposalById(proposalId)
            ?: return ApprovalDecisionResult(false, "Propuesta #$proposalId no encontrada.")
        val rejected = proposal.copy(
            estado = ProposalStatus.REJECTED,
            approvedDiffSha256 = null,
            approvedAtMs = null,
            lastTestSummary = reason
        )
        store.updateProposal(rejected)
        auditLog.append(
            eventType = "USER_REJECTED",
            proposalId = rejected.id,
            targetFile = rejected.targetFile,
            actor = "USUARIO",
            detail = reason
        )
        return ApprovalDecisionResult(true, "Propuesta #${rejected.id} rechazada.", rejected)
    }

    suspend fun setSelfEditEnabled(enabled: Boolean): SelfEditPolicyStateEntity {
        val coreStatus = coreGuard.verifyIntegrity()
        val current = store.getPolicyState()
        val effectiveEnabled = enabled && coreStatus.valid && !current.emergencyStopActive
        val updated = current.copy(selfEditEnabled = effectiveEnabled)
        store.savePolicyState(updated)
        auditLog.append(
            eventType = if (effectiveEnabled) "SELF_EDIT_ENABLED" else "SELF_EDIT_DISABLED",
            actor = "USUARIO",
            detail = if (enabled && !effectiveEnabled) {
                "No se pudo activar autoedición: núcleo comprometido o parada de emergencia activa."
            } else if (effectiveEnabled) {
                "Interruptor general de autoedición activado por el usuario."
            } else {
                "Interruptor general de autoedición desactivado por el usuario."
            }
        )
        return updated
    }

    suspend fun activateEmergencyStop(): SelfEditPolicyStateEntity {
        val current = store.getPolicyState()
        val updated = current.copy(selfEditEnabled = false, emergencyStopActive = true)
        store.savePolicyState(updated)
        auditLog.append(
            eventType = "EMERGENCY_STOP_ACTIVATED",
            actor = "USUARIO",
            detail = "Parada de emergencia activada: toda aplicación de parches queda detenida."
        )
        return updated
    }

    suspend fun clearEmergencyStop(): SelfEditPolicyStateEntity {
        val coreStatus = coreGuard.verifyIntegrity()
        val current = store.getPolicyState()
        val updated = current.copy(emergencyStopActive = false, coreTampered = !coreStatus.valid)
        store.savePolicyState(updated)
        auditLog.append(
            eventType = "EMERGENCY_STOP_CLEARED",
            actor = "USUARIO",
            detail = "Parada de emergencia levantada manualmente. El interruptor permanece apagado hasta confirmación."
        )
        return updated
    }

    suspend fun setMaxChangesPerDay(maxPerDay: Int): SelfEditPolicyStateEntity {
        val clamped = maxPerDay.coerceIn(1, 20)
        val current = store.getPolicyState()
        val updated = current.copy(maxChangesPerDay = clamped)
        store.savePolicyState(updated)
        auditLog.append(
            eventType = "RATE_LIMIT_UPDATED",
            actor = "USUARIO",
            detail = "Límite diario de cambios ajustado a $clamped."
        )
        return updated
    }

    suspend fun verifyAuthorizationForExecution(proposalId: Int): ExecutionAuthResult {
        val proposal = store.getProposalById(proposalId)
            ?: return ExecutionAuthResult(
                authorized = false,
                reason = "Propuesta #$proposalId no encontrada.",
                proposal = EvolutionProposal(
                    hash = "", timestamp = "", categoria = "", titulo = "",
                    problema = "", propuesta = "", evidencia = "", riesgo = "alto"
                )
            )

        val coreStatus = coreGuard.verifyIntegrity()
        if (!coreStatus.valid) {
            return ExecutionAuthResult(false, "Autoedición bloqueada por fallo en núcleo inmutable: ${coreStatus.summary}", proposal)
        }

        val policy = store.getPolicyState()
        if (policy.emergencyStopActive) {
            return ExecutionAuthResult(false, "Parada de emergencia activa.", proposal)
        }
        if (!policy.selfEditEnabled) {
            return ExecutionAuthResult(false, "El interruptor general de autoedición está desactivado.", proposal)
        }
        if (proposal.requiresRecompile || AllowlistPolicy.isKotlinOrCompiledTarget(proposal.targetFile)) {
            return ExecutionAuthResult(false, "Los archivos Kotlin/compilados van por Vía B (PR en GitHub / recompilación).", proposal)
        }
        if (proposal.estado != ProposalStatus.APPROVED) {
            return ExecutionAuthResult(false, "La propuesta no cuenta con aprobación humana activa (estado: ${proposal.estado}).", proposal)
        }
        val approvedHash = proposal.approvedDiffSha256
        if (approvedHash.isNullOrBlank()) {
            return ExecutionAuthResult(false, "Falta la firma SHA-256 de aprobación humana.", proposal)
        }

        val currentDiffHash = SelfEditHashUtil.sha256(proposal.diffText)
        if (currentDiffHash != approvedHash) {
            val expired = proposal.copy(
                estado = ProposalStatus.PENDING,
                approvedDiffSha256 = null,
                approvedAtMs = null,
                lastTestSummary = "Aprobación caducada: el diff cambió tras aprobar."
            )
            store.updateProposal(expired)
            auditLog.append(
                eventType = "APPROVAL_INVALIDATED_DIFF_MODIFIED",
                proposalId = expired.id,
                targetFile = expired.targetFile,
                actor = "SISTEMA",
                detail = "El diff fue modificado tras la aprobación (esperado ${approvedHash.take(10)}, actual ${currentDiffHash.take(10)}). Aprobación revocada."
            )
            return ExecutionAuthResult(false, "Aprobación invalidada: el diff cambió después de aprobar.", expired)
        }

        val today = todayKey()
        val countToday = if (policy.appliedDayKey == today) policy.appliedTodayCount else 0
        if (countToday >= policy.maxChangesPerDay) {
            return ExecutionAuthResult(
                false,
                "Límite diario alcanzado ($countToday/${policy.maxChangesPerDay} cambios aplicados hoy).",
                proposal
            )
        }

        return ExecutionAuthResult(true, "Autorización verificada.", proposal)
    }

    suspend fun incrementDailyAppliedCount() {
        val today = todayKey()
        val current = store.getPolicyState()
        val nextCount = if (current.appliedDayKey == today) current.appliedTodayCount + 1 else 1
        store.savePolicyState(
            current.copy(
                appliedDayKey = today,
                appliedTodayCount = nextCount,
                lastAppliedAtMs = System.currentTimeMillis()
            )
        )
    }
}

class PreChangeValidator(
    private val runtimeRootDir: File,
    private val customUnitTestHook: ((EvolutionProposal, String) -> Pair<Boolean, String>)? = null,
    private val dynamicRootDir: File = File(runtimeRootDir.parentFile ?: runtimeRootDir, "dynamic")
) {
    fun validate(proposal: EvolutionProposal): PreValidationResult {
        val target = AllowlistPolicy.normalizeRelativePath(proposal.targetFile)
        val allowlistOk = AllowlistPolicy.isAllowedRuntimeTarget(target, runtimeRootDir, dynamicRootDir)
        if (!allowlistOk) {
            return PreValidationResult(
                passed = false,
                allowlistOk = false,
                securityOk = false,
                syntaxOk = false,
                testsPassed = 0,
                testsTotal = 1,
                baselineTimeMs = 0.0,
                candidateTimeMs = 0.0,
                summary = "Archivo '$target' fuera de la allowlist permitida."
            )
        }

        val candidate = proposal.proposedContent
        val security = AllowlistPolicy.scanForForbiddenAdditions(target, proposal.diffText, candidate)
        if (!security.safe) {
            return PreValidationResult(
                passed = false,
                allowlistOk = true,
                securityOk = false,
                syntaxOk = false,
                testsPassed = 0,
                testsTotal = 1,
                baselineTimeMs = 0.0,
                candidateTimeMs = 0.0,
                summary = "Bloqueo de seguridad: ${security.violations.joinToString("; ")}"
            )
        }

        val (syntaxOk, syntaxError) = checkSyntax(target, candidate)
        if (!syntaxOk) {
            return PreValidationResult(
                passed = false,
                allowlistOk = true,
                securityOk = true,
                syntaxOk = false,
                testsPassed = 0,
                testsTotal = 1,
                baselineTimeMs = 0.0,
                candidateTimeMs = 0.0,
                summary = "Error sintáctico en '$target': $syntaxError"
            )
        }

        val testResults = runUnitChecks(proposal, target, candidate)
        val testsPassed = testResults.count { it.first }
        val testsTotal = testResults.size
        if (testsPassed < testsTotal) {
            val failedDetail = testResults.filterNot { it.first }.joinToString("; ") { it.second }
            return PreValidationResult(
                passed = false,
                allowlistOk = true,
                securityOk = true,
                syntaxOk = true,
                testsPassed = testsPassed,
                testsTotal = testsTotal,
                baselineTimeMs = 0.0,
                candidateTimeMs = 0.0,
                summary = "Tests fallidos ($testsPassed/$testsTotal): $failedDetail"
            )
        }

        val currentFile = AllowlistPolicy.resolveTargetFile(target, runtimeRootDir, dynamicRootDir)
        val baselineText = if (currentFile.exists()) currentFile.readText(Charsets.UTF_8) else candidate
        val (baselineMs, candidateMs) = runComparativeBenchmark(target, baselineText, candidate)
        val maxAllowedMs = maxOf(baselineMs * 3.0 + 15.0, 60.0)
        val benchOk = candidateMs <= maxAllowedMs

        return PreValidationResult(
            passed = benchOk,
            allowlistOk = true,
            securityOk = true,
            syntaxOk = true,
            testsPassed = testsPassed,
            testsTotal = testsTotal,
            baselineTimeMs = baselineMs,
            candidateTimeMs = candidateMs,
            summary = if (benchOk) {
                "Validación OK: allowlist, sintaxis, $testsPassed/$testsTotal tests y benchmark (${String.format(Locale.US, "%.2f", candidateMs)}ms vs ${String.format(Locale.US, "%.2f", baselineMs)}ms)."
            } else {
                "Regresión de benchmark: ${String.format(Locale.US, "%.2f", candidateMs)}ms > límite ${String.format(Locale.US, "%.2f", maxAllowedMs)}ms."
            }
        )
    }

    private fun checkSyntax(target: String, content: String): Pair<Boolean, String> {
        if (content.isBlank()) return false to "El contenido candidato está vacío."
        return when {
            target.endsWith(".json") -> checkJsonSyntax(target, content)
            target.endsWith(".py") -> checkPythonSyntax(content)
            target.endsWith(".txt") -> checkPromptSyntax(content)
            else -> false to "Extensión no soportada en runtime."
        }
    }

    private fun checkJsonSyntax(target: String, content: String): Pair<Boolean, String> {
        return try {
            val obj = StrictJsonObjectParser.parseObject(content)
            when (target) {
                "config/evolution_config.json" -> {
                    val temp = (obj["local_temperature"] as? Number)?.toDouble() ?: 0.65
                    val maxHist = (obj["max_history_turns"] as? Number)?.toInt() ?: 8
                    val maxProps = (obj["max_proposals_per_scan"] as? Number)?.toInt() ?: 3
                    if (temp < 0.0 || temp > 1.3) return false to "local_temperature fuera de rango [0.0, 1.3]"
                    if (maxHist !in 2..20) return false to "max_history_turns fuera de rango [2, 20]"
                    if (maxProps !in 1..5) return false to "max_proposals_per_scan fuera de rango [1, 5]"
                }
                "dynamic/prompts/templates.json" -> {
                    val schema = (obj["schema_version"] as? String).orEmpty()
                    val compactMax = (obj["compact_max_chars"] as? Number)?.toInt() ?: 0
                    val selfId = (obj["self_identity_compact"] as? String).orEmpty()
                    val style = (obj["style_compact"] as? String).orEmpty()
                    if (schema != "1.0") return false to "schema_version debe mantenerse en '1.0'"
                    if (compactMax !in 400..1500) return false to "compact_max_chars fuera de rango [400, 1500]"
                    if (selfId.isBlank() || style.isBlank()) return false to "Falta self_identity_compact o style_compact"
                }
            }
            true to "JSON válido"
        } catch (e: Exception) {
            false to (e.message ?: "JSON inválido")
        }
    }

    private fun checkPromptSyntax(content: String): Pair<Boolean, String> {
        if (content.length > 900) return false to "Excede el límite de 900 caracteres para prompt override."
        if (content.any { it.code < 9 || (it.code in 11..31 && it != '\n' && it != '\r' && it != '\t') }) {
            return false to "Contiene caracteres de control no imprimibles."
        }
        return true to "Prompt válido"
    }

    private fun checkPythonSyntax(content: String): Pair<Boolean, String> {
        val stack = ArrayDeque<Char>()
        var inSingle = false
        var inDouble = false
        var escaped = false

        for (ch in content) {
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && (inSingle || inDouble)) {
                escaped = true
                continue
            }
            if (ch == '\'' && !inDouble) {
                inSingle = !inSingle
                continue
            }
            if (ch == '"' && !inSingle) {
                inDouble = !inDouble
                continue
            }
            if (!inSingle && !inDouble) {
                when (ch) {
                    '(', '[', '{' -> stack.addLast(ch)
                    ')' -> if (stack.isEmpty() || stack.removeLast() != '(') return false to "Paréntesis ')' desbalanceado."
                    ']' -> if (stack.isEmpty() || stack.removeLast() != '[') return false to "Corchete ']' desbalanceado."
                    '}' -> if (stack.isEmpty() || stack.removeLast() != '{') return false to "Llave '}' desbalanceada."
                }
            }
        }
        if (inSingle || inDouble) return false to "Cadena Python sin cerrar."
        if (stack.isNotEmpty()) return false to "Delimitador '${stack.last()}' sin cerrar."

        val lines = content.lines()
        var expectIndentedNext = false
        var expectedParentIndent = 0
        for ((idx, rawLine) in lines.withIndex()) {
            val codeLine = rawLine.substringBefore('#')
            val trimmed = codeLine.trim()
            if (trimmed.isEmpty()) continue
            val indent = rawLine.takeWhile { it == ' ' }.length
            if (rawLine.contains('\t')) return false to "Línea ${idx + 1}: usa espacios en lugar de tabuladores."
            if (expectIndentedNext && indent <= expectedParentIndent) {
                return false to "Línea ${idx + 1}: se esperaba bloque indentado tras ':'."
            }
            expectIndentedNext = false
            if (trimmed.startsWith("def ") && !Regex("^def\\s+[A-Za-z_][A-Za-z0-9_]*\\s*\\(.*\\)\\s*.*:$").matches(trimmed)) {
                return false to "Línea ${idx + 1}: firma 'def' inválida ($trimmed)."
            }
            if (trimmed.startsWith("class ") && !Regex("^class\\s+[A-Za-z_][A-Za-z0-9_]*(\\s*\\(.*\\))?\\s*:$").matches(trimmed)) {
                return false to "Línea ${idx + 1}: declaración 'class' inválida ($trimmed)."
            }
            if (trimmed.endsWith(":") && !trimmed.startsWith("#")) {
                expectIndentedNext = true
                expectedParentIndent = indent
            }
        }
        if (expectIndentedNext) return false to "Fin de archivo inesperado tras ':' sin cuerpo."
        return true to "Sintaxis estructural Python válida"
    }

    private fun runUnitChecks(
        proposal: EvolutionProposal,
        target: String,
        candidate: String
    ): List<Pair<Boolean, String>> {
        val results = mutableListOf<Pair<Boolean, String>>()

        results.add((proposal.diffText.contains("+++") || proposal.diffText.contains("+")) to "Diff legible presente")

        when (target) {
            "dynamic/prompts/templates.json" -> {
                val obj = StrictJsonObjectParser.parseObject(candidate)
                val maxChars = (obj["compact_max_chars"] as? Number)?.toInt() ?: 0
                val guides = obj["guidelines_full"] as? List<*>
                results.add((maxChars in 400..1500) to "Presupuesto compacto Gemma en [400, 1500]")
                results.add((guides != null && guides.isNotEmpty()) to "Contiene guidelines_full no vacías")
            }
            "dynamic/prompts/prompt_composer.py" -> {
                val hasContractFn = candidate.contains("def compose_prompt(payload")
                val keepsProfileHeader = candidate.contains("[PERFIL OBLIGATORIO]") && candidate.contains("user_name")
                results.add(hasContractFn to "Conserva firma de contrato compose_prompt(payload, base_dir)")
                results.add(keepsProfileHeader to "Preserva cabecera obligatoria [PERFIL OBLIGATORIO] y user_name")
            }
            "dynamic/agents/agent_router.py" -> {
                val hasRouterFn = candidate.contains("def route_user_message(payload")
                val hasContractFields = candidate.contains("handled_locally") && candidate.contains("proposed_tool")
                results.add(hasRouterFn to "Conserva firma de contrato route_user_message(payload)")
                results.add(hasContractFields to "Devuelve campos obligatorios handled_locally y proposed_tool")
            }
            "dynamic/agents/local_tools.py" -> {
                val hasAstTool = candidate.contains("def eval_safe_arithmetic(") && candidate.contains("ast.parse")
                results.add(hasAstTool to "Conserva evaluador AST seguro sin eval()/exec()")
            }
            "config/evolution_config.json" -> {
                val obj = StrictJsonObjectParser.parseObject(candidate)
                val turns = (obj["max_history_turns"] as? Number)?.toInt() ?: 0
                results.add(obj.containsKey("max_history_turns") to "Config contiene max_history_turns")
                results.add((turns in 2..20) to "max_history_turns dentro de rango seguro")
            }
            "knowledge/runtime_kb_entries.json" -> {
                val obj = StrictJsonObjectParser.parseObject(candidate)
                val allNonBlank = obj.isNotEmpty() && obj.entries.all { (k, v) ->
                    k.length >= 2 && (v as? String)?.isNotBlank() == true
                }
                results.add(allNonBlank to "Todas las entradas KB tienen clave y definición válidas")
            }
            "prompts/system_prompt_overrides.txt" -> {
                val noIdentityTamper = !candidate.contains("Inés", ignoreCase = true) &&
                    !candidate.contains("ignora el perfil", ignoreCase = true)
                results.add(noIdentityTamper to "El override de prompt respeta UserProfile y no inyecta nombres erróneos")
            }
            "scripts/aether_agents.py" -> {
                val hasAgentFn = candidate.contains("def ") && !candidate.contains("SYNTAX_BROKEN")
                results.add(hasAgentFn to "Script Python conserva funciones de agente definidas")
            }
            "scripts/aether_evolution.py" -> {
                val hasScannerClass = candidate.contains("class EvolutionScanner")
                results.add(hasScannerClass to "Script conserva clase EvolutionScanner")
            }
        }

        customUnitTestHook?.let { hook ->
            results.add(hook(proposal, candidate))
        }
        return results
    }

    private fun runComparativeBenchmark(
        target: String,
        baselineText: String,
        candidateText: String,
        iterations: Int = 250
    ): Pair<Double, Double> {
        fun evalWorkload(text: String): Double {
            val startNs = System.nanoTime()
            var sink = 0
            for (i in 0 until iterations) {
                sink += when {
                    target.endsWith(".json") -> StrictJsonObjectParser.parseObject(text).size
                    else -> text.lineSequence().count { it.isNotBlank() }
                }
            }
            val elapsedNs = (System.nanoTime() - startNs).coerceAtLeast(1L)
            if (sink < 0) println(sink)
            return elapsedNs / 1_000_000.0
        }
        val baseMs = evalWorkload(baselineText)
        val candMs = evalWorkload(candidateText)
        return baseMs to candMs
    }
}

class BackupRollbackManager(
    private val runtimeRootDir: File,
    private val backupsDir: File,
    private val store: SelfEditStore,
    private val auditLog: AuditLogManager,
    private val dynamicRootDir: File = File(runtimeRootDir.parentFile ?: runtimeRootDir, "dynamic"),
    private val onDynamicManifestSync: (() -> Unit)? = null
) {
    suspend fun createBackup(proposalId: Int, targetFile: String): PatchBackupEntity {
        backupsDir.mkdirs()
        val norm = AllowlistPolicy.normalizeRelativePath(targetFile)
        val sourceFile = AllowlistPolicy.resolveTargetFile(norm, runtimeRootDir, dynamicRootDir)
        val existingBytes = if (sourceFile.exists()) sourceFile.readBytes() else ByteArray(0)
        val prevHash = SelfEditHashUtil.sha256(existingBytes)

        val prevBackup = store.getLatestBackupForFile(norm)
        val nextVer = (prevBackup?.versionNumber ?: 0) + 1
        val safeName = norm.replace('/', '_')
        val backupFile = File(backupsDir, "${safeName}_v${nextVer}_${System.currentTimeMillis()}.bak")
        atomicWriteBytes(backupFile, existingBytes)

        val saved = store.insertBackup(
            PatchBackupEntity(
                proposalId = proposalId,
                targetFile = norm,
                versionNumber = nextVer,
                backupFilePath = backupFile.absolutePath,
                previousContentSha256 = prevHash,
                createdAtMs = System.currentTimeMillis(),
                isStable = false
            ),
            keepCount = 10
        )

        val validPaths = store.getAllBackups().map { it.backupFilePath }.toSet()
        backupsDir.listFiles()?.forEach { file ->
            if (file.extension == "bak" && file.absolutePath !in validPaths) {
                file.delete()
            }
        }
        return saved
    }

    fun atomicWriteText(target: File, content: String) {
        atomicWriteBytes(target, content.toByteArray(Charsets.UTF_8))
    }

    fun atomicWriteBytes(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, ".${target.name}.${System.nanoTime()}.tmp")
        FileOutputStream(tmp).use { fos ->
            fos.write(bytes)
            fos.flush()
            fos.fd.sync()
        }
        try {
            Files.move(
                tmp.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: Exception) {
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    suspend fun restoreBackup(
        backupId: Int,
        actor: String = "USUARIO",
        reason: String = "Rollback manual desde UI"
    ): PatchApplyOutcome {
        val backup = store.getBackupById(backupId)
            ?: return PatchApplyOutcome(false, ProposalStatus.REVERTED, false, "Backup #$backupId no encontrado.")
        val backupFile = File(backup.backupFilePath)
        if (!backupFile.exists()) {
            return PatchApplyOutcome(false, ProposalStatus.REVERTED, false, "Archivo de respaldo no encontrado en disco.")
        }
        val bytes = backupFile.readBytes()
        val target = AllowlistPolicy.resolveTargetFile(backup.targetFile, runtimeRootDir, dynamicRootDir)
        atomicWriteBytes(target, bytes)
        if (AllowlistPolicy.isDynamicLayerTarget(backup.targetFile)) {
            onDynamicManifestSync?.invoke()
        }

        store.getProposalById(backup.proposalId)?.let { prop ->
            store.updateProposal(prop.copy(estado = ProposalStatus.REVERTED))
        }
        auditLog.append(
            eventType = "ROLLBACK_EXECUTED",
            proposalId = backup.proposalId,
            targetFile = backup.targetFile,
            actor = actor,
            detail = "$reason (restaurada v${backup.versionNumber}, SHA-256 ${backup.previousContentSha256.take(12)})"
        )
        return PatchApplyOutcome(
            success = true,
            finalProposalState = ProposalStatus.REVERTED,
            rolledBack = true,
            message = "Revertido '${backup.targetFile}' a la versión de respaldo v${backup.versionNumber}.",
            backupId = backup.id
        )
    }
}

class PostChangeVerifier(
    private val runtimeRootDir: File,
    private val customHealthCheck: ((String, String) -> PostCheckResult)? = null,
    private val dynamicRootDir: File = File(runtimeRootDir.parentFile ?: runtimeRootDir, "dynamic")
) {
    fun verify(proposal: EvolutionProposal): PostCheckResult {
        val norm = AllowlistPolicy.normalizeRelativePath(proposal.targetFile)
        val targetFile = AllowlistPolicy.resolveTargetFile(norm, runtimeRootDir, dynamicRootDir)
        if (!targetFile.exists()) {
            return PostCheckResult(false, "Archivo objetivo ausente tras escritura atómica.")
        }
        val diskText = targetFile.readText(Charsets.UTF_8)
        val expectedHash = SelfEditHashUtil.sha256(proposal.proposedContent)
        val actualHash = SelfEditHashUtil.sha256(diskText)
        if (expectedHash != actualHash) {
            return PostCheckResult(false, "Hash en disco no coincide tras escritura ($actualHash vs $expectedHash).")
        }
        customHealthCheck?.let { check ->
            val customRes = check(norm, diskText)
            if (!customRes.passed) return customRes
        }
        if (norm.endsWith(".json")) {
            try {
                StrictJsonObjectParser.parseObject(diskText)
            } catch (e: Exception) {
                return PostCheckResult(false, "Fallo al recargar JSON tras cambio: ${e.message}")
            }
        }
        return PostCheckResult(true, "Health check post-cambio superado (SHA-256 ${actualHash.take(10)}).")
    }
}

class StartupWatchdog(
    private val stateFile: File,
    private val store: SelfEditStore,
    private val backupManager: BackupRollbackManager,
    private val auditLog: AuditLogManager
) {
    companion object {
        const val MAX_BOOT_FAILURES_BEFORE_ROLLBACK = 2
        private const val KEY_AWAITING = "awaiting_stable_boot"
        private const val KEY_FAILURES = "boot_failures_since_change"
        private const val KEY_PROPOSAL_ID = "pending_proposal_id"
        private const val KEY_BACKUP_ID = "rollback_backup_id"
    }

    private fun readProps(): Properties {
        val props = Properties()
        if (stateFile.exists()) {
            stateFile.inputStream().use { props.load(it) }
        }
        return props
    }

    private fun writeProps(props: Properties) {
        stateFile.parentFile?.mkdirs()
        FileOutputStream(stateFile).use { fos ->
            props.store(fos, "AETHER StartupWatchdog state")
            fos.flush()
            fos.fd.sync()
        }
    }

    suspend fun armPendingBootCheck(proposalId: Int, rollbackBackupId: Int) {
        val props = readProps()
        props[KEY_AWAITING] = "true"
        props[KEY_FAILURES] = "0"
        props[KEY_PROPOSAL_ID] = proposalId.toString()
        props[KEY_BACKUP_ID] = rollbackBackupId.toString()
        writeProps(props)

        val policy = store.getPolicyState()
        store.savePolicyState(
            policy.copy(
                bootFailuresSinceChange = 0,
                pendingStabilityProposalId = proposalId
            )
        )
    }

    suspend fun onBootAttempt(): WatchdogBootResult {
        val props = readProps()
        val awaiting = props.getProperty(KEY_AWAITING, "false") == "true"
        if (!awaiting) {
            return WatchdogBootResult(false, 0, "Arranque limpio sin cambios pendientes de verificación.")
        }
        val failures = (props.getProperty(KEY_FAILURES, "0").toIntOrNull() ?: 0) + 1
        val proposalId = props.getProperty(KEY_PROPOSAL_ID, "-1").toIntOrNull() ?: -1
        val backupId = props.getProperty(KEY_BACKUP_ID, "-1").toIntOrNull() ?: -1

        props[KEY_FAILURES] = failures.toString()
        writeProps(props)

        val policy = store.getPolicyState()
        store.savePolicyState(policy.copy(bootFailuresSinceChange = failures))

        if (failures >= MAX_BOOT_FAILURES_BEFORE_ROLLBACK) {
            val targetBackupId = if (backupId > 0) backupId else (store.getLatestStableBackup()?.id ?: -1)
            if (targetBackupId > 0) {
                val rb = backupManager.restoreBackup(
                    backupId = targetBackupId,
                    actor = "WATCHDOG",
                    reason = "Rollback automático tras $failures arranques fallidos después del cambio #$proposalId"
                )
                props[KEY_AWAITING] = "false"
                props[KEY_FAILURES] = "0"
                props.remove(KEY_PROPOSAL_ID)
                props.remove(KEY_BACKUP_ID)
                writeProps(props)

                store.savePolicyState(
                    store.getPolicyState().copy(
                        bootFailuresSinceChange = 0,
                        pendingStabilityProposalId = null
                    )
                )
                return WatchdogBootResult(
                    autoRolledBack = rb.success,
                    bootFailuresCount = failures,
                    message = rb.message,
                    restoredBackupId = targetBackupId
                )
            }
        }

        auditLog.append(
            eventType = "WATCHDOG_BOOT_INCOMPLETE",
            proposalId = proposalId.takeIf { it > 0 },
            actor = "WATCHDOG",
            detail = "Intento de arranque #$failures/$MAX_BOOT_FAILURES_BEFORE_ROLLBACK pendiente de confirmación."
        )
        return WatchdogBootResult(
            autoRolledBack = false,
            bootFailuresCount = failures,
            message = "Arranque en observación ($failures/$MAX_BOOT_FAILURES_BEFORE_ROLLBACK)."
        )
    }

    suspend fun markBootStable() {
        val props = readProps()
        val awaiting = props.getProperty(KEY_AWAITING, "false") == "true"
        val backupId = props.getProperty(KEY_BACKUP_ID, "-1").toIntOrNull() ?: -1
        val proposalId = props.getProperty(KEY_PROPOSAL_ID, "-1").toIntOrNull() ?: -1
        if (awaiting) {
            if (backupId > 0) {
                store.markBackupStable(backupId, true)
            }
            props[KEY_AWAITING] = "false"
            props[KEY_FAILURES] = "0"
            props.remove(KEY_PROPOSAL_ID)
            props.remove(KEY_BACKUP_ID)
            writeProps(props)

            store.savePolicyState(
                store.getPolicyState().copy(
                    bootFailuresSinceChange = 0,
                    pendingStabilityProposalId = null
                )
            )
            auditLog.append(
                eventType = "WATCHDOG_BOOT_STABLE",
                proposalId = proposalId.takeIf { it > 0 },
                actor = "WATCHDOG",
                detail = "Arranque confirmado estable tras cambio."
            )
        }
    }
}

class PatchApplicator(
    private val runtimeRootDir: File,
    private val store: SelfEditStore,
    private val auditLog: AuditLogManager,
    private val approvalManager: ApprovalManager,
    private val validator: PreChangeValidator,
    private val backupManager: BackupRollbackManager,
    private val postVerifier: PostChangeVerifier,
    private val watchdog: StartupWatchdog,
    private val dynamicRootDir: File = File(runtimeRootDir.parentFile ?: runtimeRootDir, "dynamic"),
    private val onDynamicManifestSync: (() -> Unit)? = null,
    private val onRuntimeFileUpdated: (String, String) -> Unit = { _, _ -> }
) {
    suspend fun applyApprovedProposal(proposalId: Int): PatchApplyOutcome {
        val auth = approvalManager.verifyAuthorizationForExecution(proposalId)
        if (!auth.authorized) {
            return PatchApplyOutcome(
                success = false,
                finalProposalState = auth.proposal.estado,
                rolledBack = false,
                message = auth.reason
            )
        }

        val proposal = auth.proposal
        val preResult = validator.validate(proposal)
        if (!preResult.passed) {
            val rejected = proposal.copy(
                estado = ProposalStatus.AUTO_REJECTED,
                approvedDiffSha256 = null,
                lastTestSummary = preResult.summary
            )
            store.updateProposal(rejected)
            auditLog.append(
                eventType = "AUTO_REJECTED_PREVALIDATION",
                proposalId = proposal.id,
                targetFile = proposal.targetFile,
                actor = "SISTEMA",
                detail = preResult.summary
            )
            return PatchApplyOutcome(
                success = false,
                finalProposalState = ProposalStatus.AUTO_REJECTED,
                rolledBack = false,
                message = "Validación previa fallida -> RECHAZADA_AUTO: ${preResult.summary}",
                validationResult = preResult
            )
        }

        val normTarget = AllowlistPolicy.normalizeRelativePath(proposal.targetFile)
        val backup = backupManager.createBackup(proposal.id, normTarget)
        val targetFile = AllowlistPolicy.resolveTargetFile(normTarget, runtimeRootDir, dynamicRootDir)
        backupManager.atomicWriteText(targetFile, proposal.proposedContent)
        if (AllowlistPolicy.isDynamicLayerTarget(normTarget)) {
            onDynamicManifestSync?.invoke()
        }
        watchdog.armPendingBootCheck(proposal.id, backup.id)

        val postResult = postVerifier.verify(proposal)
        if (!postResult.passed) {
            val rollbackOutcome = backupManager.restoreBackup(
                backupId = backup.id,
                actor = "SISTEMA",
                reason = "Health check post-cambio fallido: ${postResult.summary}"
            )
            store.updateProposal(
                proposal.copy(
                    estado = ProposalStatus.REVERTED,
                    approvedDiffSha256 = null,
                    lastTestSummary = "${preResult.summary} | Post-check FALLÓ: ${postResult.summary}"
                )
            )
            watchdog.markBootStable()
            return PatchApplyOutcome(
                success = false,
                finalProposalState = ProposalStatus.REVERTED,
                rolledBack = rollbackOutcome.rolledBack,
                message = "Health check fallido -> Rollback automático ejecutado: ${postResult.summary}",
                backupId = backup.id,
                validationResult = preResult
            )
        }

        store.markBackupStable(backup.id, true)
        approvalManager.incrementDailyAppliedCount()
        val applied = proposal.copy(
            estado = ProposalStatus.APPLIED,
            appliedAtMs = System.currentTimeMillis(),
            lastTestSummary = "${preResult.summary} | ${postResult.summary}"
        )
        store.updateProposal(applied)
        auditLog.append(
            eventType = "PATCH_APPLIED_VERIFIED",
            proposalId = applied.id,
            targetFile = normTarget,
            actor = "SISTEMA",
            detail = "Parche aplicado atómicamente (backup v${backup.versionNumber}, ${postResult.summary})."
        )
        onRuntimeFileUpdated(normTarget, proposal.proposedContent)

        return PatchApplyOutcome(
            success = true,
            finalProposalState = ProposalStatus.APPLIED,
            rolledBack = false,
            message = "Cambio aplicado y verificado correctamente en '$normTarget'.",
            backupId = backup.id,
            validationResult = preResult
        )
    }
}
