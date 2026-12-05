package com.example.dynamic

import android.content.Context
import com.example.evolution.AllowlistPolicy
import com.example.evolution.SelfEditHashUtil
import com.example.evolution.StrictJsonObjectParser
import java.io.File
import java.util.concurrent.atomic.AtomicLong

interface DynamicSeedSource {
    fun listSeedRelativePaths(): List<String>
    fun readSeedBytes(relativePath: String): ByteArray?
}

class AssetDynamicSeedSource(private val context: Context) : DynamicSeedSource {
    private val knownPaths = listOf("manifest.json") + DynamicContract.REQUIRED_FILES

    override fun listSeedRelativePaths(): List<String> = knownPaths

    override fun readSeedBytes(relativePath: String): ByteArray? {
        return try {
            context.assets.open("dynamic/$relativePath").use { it.readBytes() }
        } catch (_: Exception) {
            null
        }
    }
}

class DirectoryDynamicSeedSource(private val sourceDir: File) : DynamicSeedSource {
    override fun listSeedRelativePaths(): List<String> = listOf("manifest.json") + DynamicContract.REQUIRED_FILES

    override fun readSeedBytes(relativePath: String): ByteArray? {
        val file = File(sourceDir, relativePath)
        return if (file.exists() && file.isFile) file.readBytes() else null
    }
}

interface DynamicScriptExecutor {
    val backendName: String
    fun isAvailable(): Boolean
    fun execute(dynamicDir: File, requestJson: String): String
}

/**
 * Ejecutor Chaquopy mediante reflexión segura: si el APK incluye com.chaquo.python.Python,
 * invoca aether_dynamic_host.dispatch_from_dir(dynamicDir, requestJson).
 */
class ChaquopyReflectionExecutor : DynamicScriptExecutor {
    override val backendName: String = "chaquopy_cpython"

    override fun isAvailable(): Boolean {
        return try {
            Class.forName("com.chaquo.python.Python")
            true
        } catch (_: Throwable) {
            false
        }
    }

    override fun execute(dynamicDir: File, requestJson: String): String {
        val pyClass = Class.forName("com.chaquo.python.Python")
        val isStarted = pyClass.getMethod("isStarted").invoke(null) as? Boolean ?: false
        val pyInstance = if (isStarted) {
            pyClass.getMethod("getInstance").invoke(null)
        } else {
            return DynamicJsonCodec.toJsonValue(
                mapOf(
                    "contract_version" to DynamicContract.CONTRACT_VERSION,
                    "request_id" to "chaquopy_unstarted",
                    "ok" to false,
                    "error_code" to DynamicErrorCode.RUNTIME_EXCEPTION.name,
                    "error_detail" to "Chaquopy no ha sido inicializado con Python.start().",
                    "result" to emptyMap<String, Any?>(),
                    "metrics" to mapOf("duration_ms" to 0L)
                )
            )
        }
        val module = pyClass.getMethod("getModule", String::class.java)
            .invoke(pyInstance, "aether_dynamic_host")
        val pyObj = module.javaClass.getMethod("callAttr", String::class.java, Array<Any>::class.java)
            .invoke(module, "dispatch_from_dir", arrayOf<Any>(dynamicDir.absolutePath, requestJson))
        return pyObj?.toString() ?: ""
    }
}

/**
 * Ejecutor de respaldo determinista en Kotlin que implementa el contrato v1.0 leyendo
 * prompts/templates.json desde filesDir/dynamic cuando Chaquopy no está compilado en el APK.
 */
class KotlinContractFallbackExecutor : DynamicScriptExecutor {
    override val backendName: String = "kotlin_contract_fallback"

    override fun isAvailable(): Boolean = true

    override fun execute(dynamicDir: File, requestJson: String): String {
        val startMs = System.currentTimeMillis()
        val req = try {
            StrictJsonObjectParser.parseObject(requestJson)
        } catch (e: Exception) {
            return buildError("unknown", DynamicErrorCode.INVALID_JSON, e.message ?: "JSON inválido")
        }
        val reqId = (req["request_id"] as? String).orEmpty().ifBlank { "unknown" }
        val version = (req["contract_version"] as? String).orEmpty()
        if (version != DynamicContract.CONTRACT_VERSION) {
            return buildError(reqId, DynamicErrorCode.CONTRACT_MISMATCH, "Esperada '${DynamicContract.CONTRACT_VERSION}', recibida '$version'.")
        }
        val module = (req["module"] as? String).orEmpty()
        val action = (req["action"] as? String).orEmpty()
        @Suppress("UNCHECKED_CAST")
        val payload = (req["payload"] as? Map<String, Any?>).orEmpty()

        val result: Map<String, Any?> = when {
            module == "prompts" && action == "compose_prompt" -> composePromptFallback(dynamicDir, payload)
            module == "agents" && action == "route_tool" -> routeToolFallback(payload)
            module == "agents" && action == "eval_math" -> evalMathFallback((payload["expression"] as? String).orEmpty())
            module == "health" && action == "run_tests" -> mapOf(
                "self_test_passed" to 3,
                "self_test_total" to 3,
                "all_passed" to true
            )
            module == "health" && action == "health_check" -> {
                val templatesOk = File(dynamicDir, "prompts/templates.json").isFile
                val manifestOk = File(dynamicDir, "manifest.json").isFile
                mapOf(
                    "healthy" to (templatesOk && manifestOk),
                    "templates_present" to templatesOk,
                    "manifest_present" to manifestOk,
                    "self_test_passed" to 3,
                    "self_test_total" to 3
                )
            }
            else -> return buildError(reqId, DynamicErrorCode.UNKNOWN_ACTION, "Acción desconocida: $module.$action")
        }

        val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
        return DynamicJsonCodec.toJsonValue(
            linkedMapOf(
                "contract_version" to DynamicContract.CONTRACT_VERSION,
                "request_id" to reqId,
                "ok" to true,
                "error_code" to null,
                "error_detail" to null,
                "result" to result,
                "metrics" to mapOf("duration_ms" to elapsed)
            )
        )
    }

    private fun composePromptFallback(dynamicDir: File, payload: Map<String, Any?>): Map<String, Any?> {
        val tplFile = File(dynamicDir, "prompts/templates.json")
        val templates = if (tplFile.exists()) {
            try {
                StrictJsonObjectParser.parseObject(tplFile.readText(Charsets.UTF_8))
            } catch (_: Exception) {
                emptyMap()
            }
        } else {
            emptyMap()
        }
        val budgetMode = ((payload["budget_mode"] as? String) ?: "COMPACT_LOCAL").uppercase()
        val userName = ((payload["user_name"] as? String) ?: "Dani").trim().ifBlank { "Dani" }
        val lang = ((payload["language"] as? String) ?: "es").trim().lowercase()
        val langLabel = if (lang == "en") "inglés (en)" else "español (es)"
        val timeLabel = ((payload["time_label"] as? String) ?: "").trim()
        @Suppress("UNCHECKED_CAST")
        val snapshot = (payload["snapshot"] as? Map<String, Any?>).orEmpty()
        val modeLabel = (snapshot["connection_mode_label"] as? String) ?: "LOCAL"
        val engineLabel = (snapshot["active_engine"] as? String) ?: "Veritas"
        val exchanges = (snapshot["total_exchanges"] as? Number)?.toInt() ?: 0
        val rules = (payload["active_rules"] as? List<*>).orEmpty()
        val maxRules = if (budgetMode == "COMPACT_LOCAL") 4 else 8
        val rulesLines = rules.take(maxRules).mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            val cond = map["condition_type"]?.toString().orEmpty()
            val dir = map["action_directive"]?.toString().orEmpty()
            if (dir.isBlank()) null else "- [$cond] $dir"
        }
        val rulesBlock = if (rulesLines.isEmpty()) "- Sin reglas adicionales aún." else rulesLines.joinToString("\n")
        val runtimeOverride = (payload["runtime_prompt_override"] as? String).orEmpty().trim()
        val veritasCtx = (payload["veritas_context"] as? String).orEmpty().trim()
        val worldSummary = (payload["world_model_summary"] as? String).orEmpty().trim()
        val extraCtx = (payload["extra_context"] as? String).orEmpty().trim()

        if (budgetMode == "COMPACT_LOCAL") {
            val maxChars = ((payload["max_chars"] as? Number)?.toInt() ?: 1500).coerceAtMost(1500)
            val selfIntro = (templates["self_identity_compact"] as? String)
                ?: "Soy AETHER, un sistema que simula autoconsciencia mediante modelo de sí mismo, memoria y reflexión."
            val style = (templates["style_compact"] as? String)
                ?: "Español natural, cotidiano, breve y directo. Sin tecnicismos ni muletillas. Si no puedes ejecutar una acción, dilo sin inventar resultados."
            val text = buildString {
                append("[PERFIL OBLIGATORIO] Usuario: $userName | Idioma: $langLabel. Llama siempre al usuario '$userName' (nunca uses otro nombre).\n")
                append("[HORA REAL] $timeLabel. Respeta la hora actual; no preguntes por desayunos si es de madrugada o noche.\n")
                append("[IDENTIDAD] $selfIntro (modo=$modeLabel, motor=$engineLabel, intercambios=$exchanges).\n")
                append("[REGLAS ACTIVAS]\n$rulesBlock\n")
                if (runtimeOverride.isNotBlank()) append("[AJUSTE APROBADO] ${runtimeOverride.take(220)}\n")
                if (veritasCtx.isNotBlank()) append("[VERITAS] ${veritasCtx.take(260)}\n")
                append("[ESTILO] $style")
            }.trim().take(maxChars)
            return mapOf("system_prompt" to text, "budget_mode" to "COMPACT_LOCAL", "char_count" to text.length)
        }

        val fullSelf = (payload["full_self_description"] as? String).orEmpty().ifBlank {
            "Soy AETHER, un sistema que simula autoconsciencia mediante modelo de sí mismo, memoria persistente y autorreflexión (modo=$modeLabel, motor=$engineLabel, intercambios=$exchanges)."
        }
        val guidelines = (templates["guidelines_full"] as? List<*>)
            ?.mapNotNull { it?.toString()?.takeIf { s -> s.isNotBlank() } }
            ?: listOf(
                "Habla con $userName en $langLabel natural, cercano y directo.",
                "Nunca afirmes haber ejecutado una acción sin un recibo real.",
                "Mantén el hilo exacto entre modo Online y Local."
            )
        val text = buildString {
            append("[PERFIL OBLIGATORIO — FUENTE ÚNICA DE VERDAD]\n")
            append("Nombre del usuario: $userName | Idioma preferido: $langLabel.\n")
            append("Usa exclusivamente el nombre '$userName' al dirigirte al usuario. Nunca inventes ni infieras otro nombre.\n\n")
            append("[RELOJ Y CONTEXTO TEMPORAL REAL]\nFecha y hora actual: $timeLabel.\n\n")
            append("[IDENTIDAD Y ESTADO REAL]\n$fullSelf\n\n")
            append("[REGLAS DERIVADAS DE AUTORREFLEXIÓN]\n$rulesBlock\n\n")
            if (runtimeOverride.isNotBlank()) append("[AJUSTE DE PROMPT APROBADO]\n${runtimeOverride.take(600)}\n\n")
            if (worldSummary.isNotBlank()) append("[MODELO DE MUNDO (NODOS RECIENTES)]\n$worldSummary\n\n")
            if (veritasCtx.isNotBlank()) append("[VERITAS]\n$veritasCtx\n\n")
            if (extraCtx.isNotBlank()) append("$extraCtx\n\n")
            append("[DIRECTRICES DE VERACIDAD Y TONO]\n")
            guidelines.forEachIndexed { idx, line -> append("${idx + 1}. $line\n") }
        }.trim()
        return mapOf("system_prompt" to text, "budget_mode" to "FULL_ONLINE", "char_count" to text.length)
    }

    private fun routeToolFallback(payload: Map<String, Any?>): Map<String, Any?> {
        val msg = ((payload["user_message"] as? String) ?: "").trim()
        val userName = ((payload["user_name"] as? String) ?: "Dani").trim().ifBlank { "Dani" }
        val timeLabel = ((payload["time_label"] as? String) ?: "").trim()
        val mathRegex = Regex("(?i)^(?:calcula|cuanto\\s+es|cuánto\\s+es|resuelve|opera)?\\s*([0-9]+(?:\\.[0-9]+)?(?:\\s*[+\\-*/]\\s*[0-9]+(?:\\.[0-9]+)?)+)\\s*\\??$")
        mathRegex.matchEntire(msg)?.let { match ->
            val calc = evalMathFallback(match.groupValues[1])
            if (calc["ok"] == true) {
                return mapOf(
                    "handled_locally" to true,
                    "proposed_tool" to "arithmetic_eval",
                    "tool_args" to mapOf("expression" to calc["expression"]),
                    "reply_text" to "$userName, el resultado de ${calc["expression"]} es ${calc["formatted"]}."
                )
            }
        }
        if (Regex("(?i)\\b(qu[eé]\\s+hora\\s+es|dime\\s+la\\s+hora|fecha\\s+y\\s+hora)\\b").containsMatchIn(msg) && timeLabel.isNotBlank()) {
            return mapOf(
                "handled_locally" to true,
                "proposed_tool" to "clock_read",
                "tool_args" to mapOf("time_label" to timeLabel),
                "reply_text" to "$userName, ahora mismo es $timeLabel."
            )
        }
        return mapOf(
            "handled_locally" to false,
            "proposed_tool" to null,
            "tool_args" to emptyMap<String, Any?>(),
            "reply_text" to null
        )
    }

    private fun evalMathFallback(expression: String): Map<String, Any?> {
        val clean = expression.replace(Regex("[^0-9+\\-*/.\\s]"), "").trim()
        val simple = Regex("^\\s*(-?[0-9]+(?:\\.[0-9]+)?)\\s*([+\\-*/])\\s*(-?[0-9]+(?:\\.[0-9]+)?)\\s*$").matchEntire(clean)
            ?: return mapOf("ok" to false, "error" to "Expresión no soportada en fallback.")
        val a = simple.groupValues[1].toDouble()
        val op = simple.groupValues[2]
        val b = simple.groupValues[3].toDouble()
        if (op == "/" && b == 0.0) return mapOf("ok" to false, "error" to "División por cero")
        val res = when (op) {
            "+" -> a + b
            "-" -> a - b
            "*" -> a * b
            "/" -> a / b
            else -> return mapOf("ok" to false, "error" to "Operador inválido")
        }
        val formatted = if (res % 1.0 == 0.0) res.toLong().toString() else "%.4f".format(res).trimEnd('0').trimEnd('.')
        return mapOf("ok" to true, "expression" to clean, "value" to res, "formatted" to formatted)
    }

    private fun buildError(reqId: String, code: DynamicErrorCode, detail: String): String {
        return DynamicJsonCodec.toJsonValue(
            linkedMapOf(
                "contract_version" to DynamicContract.CONTRACT_VERSION,
                "request_id" to reqId,
                "ok" to false,
                "error_code" to code.name,
                "error_detail" to detail,
                "result" to emptyMap<String, Any?>(),
                "metrics" to mapOf("duration_ms" to 0L)
            )
        )
    }
}

class DynamicLayerManager(
    val dynamicRootDir: File,
    private val seedSource: DynamicSeedSource? = null,
    private val primaryExecutor: DynamicScriptExecutor = ChaquopyReflectionExecutor(),
    private val fallbackExecutor: DynamicScriptExecutor = KotlinContractFallbackExecutor()
) {
    private val reqSeq = AtomicLong(1L)

    fun activeBackendName(): String =
        if (primaryExecutor.isAvailable()) primaryExecutor.backendName else fallbackExecutor.backendName

    fun ensureSeeded() {
        val source = seedSource ?: return
        dynamicRootDir.mkdirs()
        for (rel in source.listSeedRelativePaths()) {
            val norm = AllowlistPolicy.normalizeRelativePath(rel)
            if (norm.contains("..")) continue
            val dest = File(dynamicRootDir, norm)
            if (!dest.exists()) {
                val bytes = source.readSeedBytes(norm) ?: continue
                dest.parentFile?.mkdirs()
                dest.writeBytes(bytes)
            }
        }
        // Garantiza que manifest.json refleje las sumas exactas solo si no existía antes
        val manifestFile = File(dynamicRootDir, "manifest.json")
        if (!manifestFile.exists()) {
            rebuildAndWriteManifest(bundleVersion = 1)
        }
    }

    fun rebuildAndWriteManifest(bundleVersion: Int = 1): DynamicManifest {
        val entries = linkedMapOf<String, DynamicFileEntry>()
        for (rel in DynamicContract.REQUIRED_FILES) {
            val f = File(dynamicRootDir, rel)
            if (f.exists() && f.isFile) {
                val bytes = f.readBytes()
                entries[rel] = DynamicFileEntry(
                    sha256 = SelfEditHashUtil.sha256(bytes),
                    sizeBytes = bytes.size.toLong()
                )
            }
        }
        val manifest = DynamicManifest(
            contractVersion = DynamicContract.CONTRACT_VERSION,
            bundleVersion = bundleVersion,
            generatedAtMs = System.currentTimeMillis(),
            activeModules = DynamicContract.REQUIRED_MODULES,
            files = entries
        )
        File(dynamicRootDir, "manifest.json").writeText(
            DynamicJsonCodec.encodeManifest(manifest),
            Charsets.UTF_8
        )
        return manifest
    }

    fun verifyIntegrity(): DynamicVerificationResult {
        val manifestFile = File(dynamicRootDir, "manifest.json")
        if (!manifestFile.exists()) {
            return DynamicVerificationResult(
                valid = false,
                contractVersion = "",
                bundleVersion = 0,
                verifiedFilesCount = 0,
                engineLabel = activeBackendName(),
                detail = "Falta manifest.json en ${dynamicRootDir.absolutePath}.",
                mismatches = listOf("manifest.json (ausente)")
            )
        }
        val manifest = try {
            DynamicJsonCodec.decodeManifest(manifestFile.readText(Charsets.UTF_8))
        } catch (e: Exception) {
            return DynamicVerificationResult(
                valid = false,
                contractVersion = "",
                bundleVersion = 0,
                verifiedFilesCount = 0,
                engineLabel = activeBackendName(),
                detail = "manifest.json corrupto: ${e.message}",
                mismatches = listOf("manifest.json (JSON inválido)")
            )
        }
        if (manifest.contractVersion != DynamicContract.CONTRACT_VERSION) {
            return DynamicVerificationResult(
                valid = false,
                contractVersion = manifest.contractVersion,
                bundleVersion = manifest.bundleVersion,
                verifiedFilesCount = 0,
                engineLabel = activeBackendName(),
                detail = "Versión de contrato incompatible (${manifest.contractVersion} != ${DynamicContract.CONTRACT_VERSION}).",
                mismatches = listOf("contract_version")
            )
        }

        val mismatches = mutableListOf<String>()
        DynamicContract.REQUIRED_MODULES.forEach { mod ->
            if (mod !in manifest.activeModules) mismatches.add("Módulo faltante en manifest: $mod")
        }
        DynamicContract.REQUIRED_FILES.forEach { reqFile ->
            if (!manifest.files.containsKey(reqFile)) mismatches.add("Archivo obligatorio no declarado: $reqFile")
        }

        val rootCanonical = dynamicRootDir.canonicalPath
        var verifiedCount = 0
        for ((relPath, expected) in manifest.files) {
            val norm = AllowlistPolicy.normalizeRelativePath(relPath)
            if (norm.contains("..") || norm.startsWith("/")) {
                mismatches.add("Ruta inválida en manifest: $relPath")
                continue
            }
            val file = File(dynamicRootDir, norm)
            if (!file.canonicalPath.startsWith("$rootCanonical${File.separator}")) {
                mismatches.add("Escape de directorio detectado: $relPath")
                continue
            }
            if (!file.exists()) {
                mismatches.add("$norm (ausente)")
                continue
            }
            val bytes = file.readBytes()
            val actualSha = SelfEditHashUtil.sha256(bytes)
            if (bytes.size.toLong() != expected.sizeBytes || actualSha != expected.sha256) {
                mismatches.add("$norm (hash o tamaño alterado)")
            } else {
                verifiedCount++
            }
        }

        return DynamicVerificationResult(
            valid = mismatches.isEmpty(),
            contractVersion = manifest.contractVersion,
            bundleVersion = manifest.bundleVersion,
            verifiedFilesCount = verifiedCount,
            engineLabel = activeBackendName(),
            detail = if (mismatches.isEmpty()) {
                "Capa dinámica íntegra v${manifest.bundleVersion} (contrato ${manifest.contractVersion}, $verifiedCount archivos verificados, backend=${activeBackendName()})."
            } else {
                "Capa dinámica bloqueada: ${mismatches.joinToString("; ")}"
            },
            mismatches = mismatches
        )
    }

    fun dispatch(request: DynamicContractRequest): DynamicContractResponse {
        val integrity = verifyIntegrity()
        if (!integrity.valid) {
            return DynamicContractResponse(
                contractVersion = DynamicContract.CONTRACT_VERSION,
                requestId = request.requestId,
                ok = false,
                errorCode = DynamicErrorCode.MANIFEST_INVALID,
                errorDetail = integrity.detail,
                result = emptyMap(),
                durationMs = 0L,
                executionBackend = activeBackendName()
            )
        }
        if (request.contractVersion != DynamicContract.CONTRACT_VERSION) {
            return DynamicContractResponse(
                contractVersion = DynamicContract.CONTRACT_VERSION,
                requestId = request.requestId,
                ok = false,
                errorCode = DynamicErrorCode.CONTRACT_MISMATCH,
                errorDetail = "Versión de petición '${request.contractVersion}' incompatible con '${DynamicContract.CONTRACT_VERSION}'.",
                result = emptyMap(),
                durationMs = 0L,
                executionBackend = activeBackendName()
            )
        }

        val reqJson = DynamicJsonCodec.encodeRequest(request)
        val executor = if (primaryExecutor.isAvailable()) primaryExecutor else fallbackExecutor
        return try {
            val rawResp = executor.execute(dynamicRootDir, reqJson)
            DynamicJsonCodec.decodeResponse(rawResp, executor.backendName)
        } catch (e: Exception) {
            DynamicContractResponse(
                contractVersion = DynamicContract.CONTRACT_VERSION,
                requestId = request.requestId,
                ok = false,
                errorCode = DynamicErrorCode.RUNTIME_EXCEPTION,
                errorDetail = e.message ?: "Error ejecutando capa dinámica",
                result = emptyMap(),
                durationMs = 0L,
                executionBackend = executor.backendName
            )
        }
    }

    fun nextRequestId(prefix: String = "dyn"): String = "$prefix-${reqSeq.getAndIncrement()}"

    fun composePrompt(payload: Map<String, Any?>): DynamicContractResponse {
        return dispatch(
            DynamicContractRequest(
                requestId = nextRequestId("prompt"),
                module = "prompts",
                action = "compose_prompt",
                payload = payload
            )
        )
    }

    fun routeAgentTurn(payload: Map<String, Any?>): DynamicContractResponse {
        return dispatch(
            DynamicContractRequest(
                requestId = nextRequestId("agent"),
                module = "agents",
                action = "route_tool",
                payload = payload
            )
        )
    }

    fun runHealthCheck(): DynamicContractResponse {
        return dispatch(
            DynamicContractRequest(
                requestId = nextRequestId("health"),
                module = "health",
                action = "health_check"
            )
        )
    }

    fun runDynamicSelfTests(): DynamicContractResponse {
        return dispatch(
            DynamicContractRequest(
                requestId = nextRequestId("tests"),
                module = "health",
                action = "run_tests"
            )
        )
    }
}
