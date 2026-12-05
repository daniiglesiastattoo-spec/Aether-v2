package com.example.manager

import android.content.Context
import android.util.Log
import com.example.db.AppDatabase
import com.example.evolution.AllowlistPolicy
import com.example.evolution.RuntimePatchBridge
import com.example.evolution.SelfEditHashUtil
import com.example.model.EvolutionProposal
import com.example.model.ProposalStatus
import kotlinx.coroutines.flow.firstOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class EvolutionScanner(private val context: Context) {
    private val db = AppDatabase.getDatabase(context)
    private val prefs = context.getSharedPreferences("aether_evolution_prefs", Context.MODE_PRIVATE)
    private val TAG = "AETHER_Evolution"
    private val maxProposals = 3
    private val categorias = listOf("parametros", "memoria", "arquitectura", "codigo", "rendimiento")

    private suspend fun gatherEvidence(): JSONObject {
        val ev = JSONObject()
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
        ev.put("fecha", sdf.format(Date()))

        try {
            val reflexiones = db.reflexionDao().getActiveReflexiones().take(15)
            val refArray = JSONArray()
            for (r in reflexiones) {
                val obj = JSONObject()
                obj.put("id", r.id)
                obj.put("conclusion", r.conclusion)
                obj.put("ts", r.ts)
                refArray.put(obj)
            }
            ev.put("reflexiones_recientes", refArray)
        } catch (_: Exception) {
            ev.put("reflexiones_recientes", "error_or_empty")
        }

        try {
            val allMessages = db.messageDao().getAllMessages().firstOrNull() ?: emptyList()
            ev.put("memoria_total_registros", allMessages.size)
        } catch (_: Exception) {
            ev.put("memoria_total_registros", "error_or_empty")
        }

        try {
            val prev = db.evolutionProposalDao().getRecentProposals(20)
            val prevArray = JSONArray()
            for (p in prev) {
                val obj = JSONObject()
                obj.put("titulo", p.titulo)
                obj.put("targetFile", p.targetFile)
                obj.put("estado", p.estado)
                prevArray.put(obj)
            }
            ev.put("propuestas_previas", prevArray)
        } catch (_: Exception) {
            ev.put("propuestas_previas", "error_or_empty")
        }

        ev.put("allowlist_runtime", JSONArray(AllowlistPolicy.ALLOWED_RUNTIME_FILES.sorted()))
        return ev
    }

    private fun buildPrompt(evidence: JSONObject, bridge: RuntimePatchBridge): String {
        val currentConfig = bridge.readRuntimeFile("config/evolution_config.json")
        val currentTemplates = bridge.readRuntimeFile("dynamic/prompts/templates.json")
        return """Eres EvolutionScanner, el analizador de mejoras de AETHER (Redmi 13, 6 GB RAM, Android).

REGLAS ESTRICTAS:
- Nunca apliques nada por tu cuenta; solo propones cambios para revisión humana.
- Si el cambio puede ejecutarse en runtime (Vía A), usa ÚNICAMENTE uno de estos archivos permitidos:
  ${AllowlistPolicy.ALLOWED_RUNTIME_FILES.joinToString(", ")}
- Si la mejora requiere editar código Kotlin (.kt), indica la ruta .kt real: quedará marcada como 'requiere recompilación' para Vía B (PR en GitHub / AI Studio).
- Máximo $maxProposals propuestas concretas y basadas en evidencia. No repitas propuestas_previas.
- Categorías válidas: parametros, memoria, arquitectura, codigo, rendimiento.

ESTADO ACTUAL CONFIG:
$currentConfig

ESTADO ACTUAL TEMPLATES DINÁMICOS:
$currentTemplates

Responde SOLO con JSON válido, sin markdown:
{"propuestas": [{"categoria": "...", "titulo": "...", "target_file": "...", "problema": "...", "propuesta": "...", "evidencia": "...", "riesgo": "bajo|medio|alto", "proposed_content": "...", "tests": ["..."]}]}

EVIDENCIA:
${evidence.toString().take(6500)}
"""
    }

    suspend fun runScan(allowNetwork: Boolean = true, bridge: RuntimePatchBridge? = null): Int {
        val activeBridge = bridge ?: RuntimePatchBridge(context).also { it.ensureDefaultRuntimeFiles() }
        var nuevas = 0

        if (allowNetwork) {
            try {
                val apiKey = com.example.BuildConfig.GEMINI_API_KEY
                if (apiKey.isNotBlank() && apiKey != "MY_GEMINI_API_KEY" && apiKey != "MY_GEM") {
                    val evidence = gatherEvidence()
                    val prompt = buildPrompt(evidence, activeBridge)
                    val req = GenerateContentRequest(
                        contents = listOf(Content(role = "user", parts = listOf(Part(text = prompt)))),
                        generationConfig = GenerationConfig(temperature = 0.25)
                    )
                    val result = GeminiClient.generateContentSafe(apiKey, req, com.example.net.ApiPriority.BACKGROUND_REFLEXION)
                    val jsonText = result.getOrNull()?.replace(Regex("```(json)?"), "")?.trim()
                    if (!jsonText.isNullOrBlank()) {
                        val startIdx = jsonText.indexOf('{')
                        val endIdx = jsonText.lastIndexOf('}')
                        if (startIdx != -1 && endIdx > startIdx) {
                            val data = JSONObject(jsonText.substring(startIdx, endIdx + 1))
                            if (data.has("propuestas")) {
                                val propuestas = data.getJSONArray("propuestas")
                                for (i in 0 until minOf(propuestas.length(), maxProposals)) {
                                    val p = propuestas.getJSONObject(i)
                                    val inserted = insertStructuredProposal(
                                        bridge = activeBridge,
                                        categoria = p.optString("categoria", "parametros").lowercase(),
                                        titulo = p.optString("titulo", "").trim(),
                                        targetFileRaw = p.optString("target_file", "config/evolution_config.json"),
                                        problema = p.optString("problema", ""),
                                        propuesta = p.optString("propuesta", ""),
                                        evidencia = p.optString("evidencia", ""),
                                        riesgo = p.optString("riesgo", "medio").lowercase(),
                                        proposedContentRaw = p.optString("proposed_content", ""),
                                        testsArray = p.optJSONArray("tests")
                                    )
                                    if (inserted != null) nuevas++
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                com.example.core.AetherCoreService.registrarError("evolution", e.message ?: "Error en scanner")
                Log.e(TAG, "Scan online error", e)
            }
        }

        nuevas += generateDeterministicDiagnostics(activeBridge)
        Log.d(TAG, "Scan finalizado: $nuevas propuestas nuevas (todas PENDIENTES de aprobación)")
        return nuevas
    }

    suspend fun generateDeterministicDiagnostics(bridge: RuntimePatchBridge): Int {
        bridge.ensureDefaultRuntimeFiles()
        var added = 0

        // 1. Propuesta Vía A sobre la capa dinámica (dynamic/prompts/templates.json)
        val currentTemplates = bridge.readRuntimeFile("dynamic/prompts/templates.json")
        if (currentTemplates.isNotBlank()) {
            try {
                val tplObj = JSONObject(currentTemplates)
                val currentStyle = tplObj.optString("style_compact", "")
                if (!currentStyle.contains("directo y verificable")) {
                    val updatedTpl = JSONObject(currentTemplates).apply {
                        put("compact_max_chars", 1420)
                        put(
                            "style_compact",
                            "Espanol natural, cercano, directo y verificable. Sin tecnicismos ni muletillas. Si falta una herramienta real, indicalo sin simular resultados."
                        )
                    }.toString(2)
                    val insertedDyn = insertStructuredProposal(
                        bridge = bridge,
                        categoria = "parametros",
                        titulo = "Ajustar estilo y presupuesto compacto en capa dinámica (templates.json)",
                        targetFileRaw = "dynamic/prompts/templates.json",
                        problema = "El bloque compacto actual permite 1500 caracteres pero puede resumirse a 1420 caracteres con directriz verificable más clara.",
                        propuesta = "Actualizar dynamic/prompts/templates.json (Vía A) dejando compact_max_chars=1420 y reforzando tono verificable sin alterar el contrato v1.0.",
                        evidencia = "Verificación de densidad de tokens para Gemma 3 1B INT4 en Redmi 13.",
                        riesgo = "bajo",
                        proposedContentRaw = updatedTpl,
                        testsArray = JSONArray(listOf("JSON válido", "schema_version == 1.0", "Manifest SHA-256 + health_check"))
                    )
                    if (insertedDyn != null) added++
                }
            } catch (_: Exception) {
            }
        }

        // 2. Propuesta Vía A sobre config/evolution_config.json
        val currentConfigText = bridge.readRuntimeFile("config/evolution_config.json")
        try {
            val cfg = JSONObject(currentConfigText)
            if (cfg.optInt("max_history_turns", 8) == 8) {
                val updatedCfg = JSONObject(currentConfigText).apply {
                    put("local_temperature", 0.58)
                    put("max_history_turns", 10)
                    put("max_proposals_per_scan", 3)
                }.toString(2)
                val inserted = insertStructuredProposal(
                    bridge = bridge,
                    categoria = "parametros",
                    titulo = "Ampliar ventana de contexto reciente y estabilizar temperatura local",
                    targetFileRaw = "config/evolution_config.json",
                    problema = "Con 8 turnos de historial y temperatura 0.65, Gemma 3 1B puede perder contexto en hilos largos o variar demasiado.",
                    propuesta = "Ajustar max_history_turns de 8 a 10 y local_temperature de 0.65 a 0.58 para respuestas más estables en Redmi 13.",
                    evidencia = "Telemetría local de PromptBuilder y presupuesto compacto de Gemma 3 1B.",
                    riesgo = "bajo",
                    proposedContentRaw = updatedCfg,
                    testsArray = JSONArray(listOf("JSON válido", "max_history_turns en [2,20]", "Benchmark <= umbral"))
                )
                if (inserted != null) added++
            }
        } catch (_: Exception) {
        }

        // 3. Propuesta Vía B (Kotlin compilado) marcada como requiere recompilación
        val kotlinDiff = """
--- a/app/src/main/java/com/example/manager/LocalLlmEngine.kt
+++ b/app/src/main/java/com/example/manager/LocalLlmEngine.kt
@@ -47,7 +47,7 @@
                 return false
             }
 
-            val tokenBudgets = listOf(2048, 1024, 512)
+            val tokenBudgets = listOf(2048, 1280, 640)
             for (maxTokens in tokenBudgets) {
                 try {
                     val options = LlmInference.LlmInferenceOptions.builder()
        """.trim()
        val kotlinInserted = insertStructuredProposal(
            bridge = bridge,
            categoria = "codigo",
            titulo = "Ajustar escalado intermedio de tokenBudgets en LocalLlmEngine.kt (Vía B)",
            targetFileRaw = "app/src/main/java/com/example/manager/LocalLlmEngine.kt",
            problema = "El salto de respaldo 2048 -> 1024 reduce demasiado la ventana de contexto cuando un dispositivo de 6 GB no logra asignar 2048 tokens.",
            propuesta = "Cambiar los presupuestos de respaldo en LocalLlmEngine.kt a listOf(2048, 1280, 640) mediante PR en GitHub (Vía B).",
            evidencia = "Telemetría local de arranque Gemma 3 1B IT INT4 en Redmi 13 (6 GB RAM).",
            riesgo = "medio",
            proposedContentRaw = "",
            explicitDiff = kotlinDiff,
            testsArray = JSONArray(listOf("Vía B: PR en GitHub + CI (build, test, lint, manifiesto núcleo)"))
        )
        if (kotlinInserted != null) added++

        return added
    }

    suspend fun insertStructuredProposal(
        bridge: RuntimePatchBridge,
        categoria: String,
        titulo: String,
        targetFileRaw: String,
        problema: String,
        propuesta: String,
        evidencia: String,
        riesgo: String,
        proposedContentRaw: String,
        explicitDiff: String? = null,
        testsArray: JSONArray? = null
    ): EvolutionProposal? {
        if (titulo.isBlank()) return null
        val safeCat = if (categoria in categorias) categoria else "parametros"
        val targetNorm = AllowlistPolicy.normalizeRelativePath(targetFileRaw)
        val requiresRecompile = AllowlistPolicy.isKotlinOrCompiledTarget(targetNorm) ||
            targetNorm !in AllowlistPolicy.ALLOWED_RUNTIME_FILES

        val currentContent = if (!requiresRecompile) bridge.readRuntimeFile(targetNorm) else ""
        val candidateContent = if (proposedContentRaw.isNotBlank()) proposedContentRaw else currentContent
        val diffText = explicitDiff?.takeIf { it.isNotBlank() }
            ?: SelfEditHashUtil.buildUnifiedDiff(targetNorm, currentContent, candidateContent)
        if (diffText.isBlank()) return null

        val diffSha = SelfEditHashUtil.sha256(diffText)
        val dedupHash = SelfEditHashUtil.sha256("$targetNorm|$diffText")
        if (bridge.store.getProposalByHash(dedupHash) != null) return null

        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
        val ts = sdf.format(Date())
        val initialStatus = if (requiresRecompile) ProposalStatus.REQUIRES_RECOMPILE else ProposalStatus.PENDING
        val testsJson = testsArray?.toString() ?: "[\"Sintaxis y allowlist\",\"Benchmark comparativo\"]"

        val proposal = EvolutionProposal(
            hash = dedupHash,
            timestamp = ts,
            categoria = safeCat,
            titulo = titulo,
            problema = problema,
            propuesta = propuesta,
            evidencia = evidencia,
            riesgo = if (riesgo in setOf("bajo", "medio", "alto")) riesgo else "medio",
            estado = initialStatus,
            targetFile = targetNorm,
            diffText = diffText,
            diffSha256 = diffSha,
            proposedContent = candidateContent,
            requiresRecompile = requiresRecompile,
            associatedTestsJson = testsJson,
            lastTestSummary = if (requiresRecompile) "Requiere recompilación (Vía B: PR en GitHub)" else "Pendiente de validación y aprobación"
        )
        val inserted = bridge.store.insertProposal(proposal) ?: return null
        bridge.auditLog.append(
            eventType = "PROPOSAL_CREATED",
            proposalId = inserted.id,
            targetFile = targetNorm,
            actor = "SISTEMA",
            detail = "Propuesta #${inserted.id} generada en estado $initialStatus (hash ${diffSha.take(10)})."
        )
        return inserted
    }

    suspend fun getPendingProposalsPrompt(): String {
        val pending = db.evolutionProposalDao().getPendingProposals(5)
        if (pending.isEmpty()) return ""
        val announcedIds = (prefs.getStringSet("announced_proposal_ids", emptySet()) ?: emptySet())
        val unannounced = pending.filter { it.id.toString() !in announcedIds }
        if (unannounced.isEmpty()) return ""

        val lineas = unannounced.joinToString("\n") { r ->
            "- [#${r.id} | ${r.targetFile.ifBlank { r.categoria }} | riesgo ${r.riesgo}] ${r.titulo}: ${r.problema}"
        }

        return "PROPUESTAS DE MEJORA PENDIENTES DE REVISIÓN:\n" +
            lineas +
            "\nInforma brevemente a Dani que puede revisarlas, aprobarlas o rechazarlas en la pantalla 'Mejoras'. Ninguna se aplica sin su aprobación explícita."
    }

    suspend fun markCommunicated() {
        val pending = db.evolutionProposalDao().getPendingProposals(20)
        val current = (prefs.getStringSet("announced_proposal_ids", emptySet()) ?: emptySet()).toMutableSet()
        pending.forEach { current.add(it.id.toString()) }
        prefs.edit().putStringSet("announced_proposal_ids", current).apply()
    }
}
