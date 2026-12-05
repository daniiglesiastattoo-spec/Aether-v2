package com.example.manager

import android.content.Context
import android.util.Log
import com.example.db.AppDatabase
import com.example.model.Message
import com.example.model.Reflexion
import com.example.model.Sender
import kotlinx.coroutines.flow.firstOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import org.json.JSONObject

class ReflexionEngine(private val context: Context) {
    private val db = AppDatabase.getDatabase(context)
    private val TAG = "AETHER_Reflexion"

    companion object {
        const val MAX_CONCLUSIONES_PROMPT = 3
        const val MAX_CHARS_PROMPT = 600
        const val VENTANA_MENSAJES = 10
        const val MIN_MENSAJES_NUEVOS = 4

        /**
         * Convierte una reflexión textual en una regla estructurada y ejecutable en código/prompts.
         */
        fun deriveStructuredRule(
            reflexion: Reflexion,
            nowMs: Long = System.currentTimeMillis()
        ): com.example.model.ReflectionRuleEntity {
            val text = "${reflexion.conclusion} ${reflexion.impactoPropio} ${reflexion.tags}".lowercase()
            return when {
                text.contains("nombre") || text.contains("fijar") || text.contains("llamar") ||
                    text.contains("identidad") || text.contains("usuario") -> {
                    com.example.model.ReflectionRuleEntity(
                        ruleKey = "rule_name_guard",
                        conditionType = "NAME_GUARD",
                        conditionPattern = "any_assistant_output",
                        actionType = "ENFORCE_PROFILE_NAME",
                        actionDirective = "Usar siempre el nombre exacto guardado en UserProfile y bloquear cualquier nombre distinto o inventado.",
                        origin = "ReflexionEngine: ${reflexion.conclusion.take(120)}",
                        createdAtMs = nowMs,
                        timesApplied = 0,
                        active = true
                    )
                }
                text.contains("acción") || text.contains("accion") || text.contains("borrar") ||
                    text.contains("borrado") || text.contains("herramienta") || text.contains("recibo") ||
                    text.contains("mentir") || text.contains("veritas") -> {
                    com.example.model.ReflectionRuleEntity(
                        ruleKey = "rule_action_truth",
                        conditionType = "ACTION_TRUTH",
                        conditionPattern = "action_claim_in_output",
                        actionType = "REQUIRE_ACTION_RECEIPT",
                        actionDirective = "No afirmar haber borrado, actualizado o ejecutado acciones sin ActionReceipt válido en el turno.",
                        origin = "ReflexionEngine: ${reflexion.conclusion.take(120)}",
                        createdAtMs = nowMs,
                        timesApplied = 0,
                        active = true
                    )
                }
                else -> {
                    val cleanKey = reflexion.tags
                        .split(",")
                        .map { it.trim().lowercase() }
                        .filter { it.length >= 4 }
                        .take(3)
                        .joinToString("_")
                        .ifBlank { "topic_${kotlin.math.abs(reflexion.conclusion.hashCode()) % 10000}" }
                    com.example.model.ReflectionRuleEntity(
                        ruleKey = "rule_$cleanKey",
                        conditionType = "TOPIC_CONTINUITY",
                        conditionPattern = reflexion.tags.ifBlank { "general" },
                        actionType = "INJECT_DIRECTIVE",
                        actionDirective = reflexion.conclusion.take(160),
                        origin = "ReflexionEngine: ${reflexion.ts}",
                        createdAtMs = nowMs,
                        timesApplied = 0,
                        active = true
                    )
                }
            }
        }

        fun buildCompactRulesPrompt(
            rules: List<com.example.model.ReflectionRuleEntity>,
            maxChars: Int = MAX_CHARS_PROMPT
        ): String {
            if (rules.isEmpty()) return ""
            return rules.filter { it.active }
                .take(4)
                .joinToString("\n") { "- [${it.conditionType} x${it.timesApplied}] ${it.actionDirective}" }
                .take(maxChars)
        }
    }

    suspend fun reflexionar(allowNetwork: Boolean = true): String? =
        reflexionarCompleta(allowNetwork = allowNetwork)?.conclusion

    suspend fun reflexionarCompleta(allowNetwork: Boolean = true): Reflexion? {
        // Llamar a EvolutionScanner (0 peticiones de red en modo local/avión)
        try {
            val scanner = EvolutionScanner(context)
            scanner.runScan(allowNetwork = allowNetwork)
        } catch (e: Exception) {
            Log.e(TAG, "Error en EvolutionScanner", e)
        }

        val allMessages = db.messageDao().getAllMessages().firstOrNull() ?: emptyList()
        val recientes = allMessages.takeLast(VENTANA_MENSAJES)

        if (!hayMaterialNuevo(recientes)) {
            return null
        }

        val convo = recientes.joinToString("\n") { "[${it.sender}] ${it.text.take(400)}" }
        val comparables = obtenerComparables(convo, 3)
        val comparablesText = if (comparables.isNotEmpty()) comparables.joinToString("\n") { "- $it" } else "(ninguna)"

        val prompt = """Eres el módulo de reflexión de AETHER. Analiza este fragmento
de conversación reciente entre AETHER y su usuario, y compáralo con conclusiones
de reflexiones anteriores si se aportan.

CONVERSACIÓN RECIENTE:
$convo

CONCLUSIONES PREVIAS COMPARABLES (puede estar vacío):
$comparablesText

Responde SOLO con un objeto JSON, sin markdown ni texto extra:
{
  "resumen": "qué ocurrió, 1-2 frases",
  "impacto_usuario": "efecto probable de las respuestas en el usuario, 1 frase",
  "impacto_propio": "qué debería ajustar el sistema, 1 frase",
  "comparacion": "en qué coincide o difiere de los casos previos, o 'sin precedentes'",
  "conclusion": "regla accionable y concreta para futuras respuestas, 1-2 frases",
  "tags": ["3-5", "palabras", "clave", "en", "minusculas"]
}"""

        var generatedReflexion: Reflexion? = null
        if (allowNetwork) {
            try {
                val apiKey = com.example.BuildConfig.GEMINI_API_KEY
                if (apiKey.isNotBlank() && apiKey != "MY_GEMINI_API_KEY" && apiKey != "MY_GEM") {
                    val req = GenerateContentRequest(
                        systemInstruction = Content(parts = listOf(Part(text = "Eres el motor de reflexión metacognitiva interno de AETHER."))),
                        contents = listOf(Content(role = "user", parts = listOf(Part(text = prompt)))),
                        generationConfig = GenerationConfig(temperature = 0.3)
                    )
                    val result = GeminiClient.generateContentSafe(apiKey, req, com.example.net.ApiPriority.BACKGROUND_REFLEXION)
                    if (result.isSuccess) {
                        val jsonText = result.getOrNull()?.replace(Regex("```(json)?"), "")?.trim()
                        if (!jsonText.isNullOrBlank()) {
                            val startIdx = jsonText.indexOf('{')
                            val endIdx = jsonText.lastIndexOf('}')
                            if (startIdx != -1 && endIdx != -1 && endIdx > startIdx) {
                                val cleanJson = jsonText.substring(startIdx, endIdx + 1)
                                val json = JSONObject(cleanJson)
                                val conclusion = json.getString("conclusion")
                                val tags = if (json.has("tags")) {
                                    val tagsArray = json.getJSONArray("tags")
                                    (0 until tagsArray.length()).joinToString(",") { tagsArray.getString(it) }
                                } else ""

                                val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
                                sdf.timeZone = TimeZone.getTimeZone("UTC")

                                generatedReflexion = Reflexion(
                                    ts = sdf.format(Date()),
                                    ultimoMsgTimestamp = recientes.last().timestampMs,
                                    resumen = json.optString("resumen", ""),
                                    impactoUsuario = json.optString("impacto_usuario", ""),
                                    impactoPropio = json.optString("impacto_propio", ""),
                                    comparacion = json.optString("comparacion", ""),
                                    conclusion = conclusion,
                                    tags = tags
                                )
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error generating online reflexion, falling back to local synthesis", e)
            }
        }

        val finalReflexion = generatedReflexion ?: buildOfflineLocalReflexion(recientes) ?: return null
        db.reflexionDao().insertReflexion(finalReflexion)

        // Convertir la lección en una regla estructurada persistida en Room para ejecución real
        try {
            val structuredRule = deriveStructuredRule(finalReflexion)
            com.example.db.RoomCoreMemoryStore(db).upsertRule(structuredRule)
        } catch (e: Exception) {
            Log.e(TAG, "Error persisting structured reflection rule", e)
        }

        Log.d(TAG, "Reflexion generada y guardada: ${finalReflexion.conclusion}")

        val tagsList = finalReflexion.tags.split(",").map { it.trim() }.filter { it.isNotBlank() }
        com.example.core.AetherCoreService.aplicarReflexion(
            foco = finalReflexion.resumen.ifBlank { "Procesando entorno" },
            prioridades = tagsList,
            conclusion = finalReflexion.conclusion
        )

        return finalReflexion
    }

    private fun buildOfflineLocalReflexion(recientes: List<Message>): Reflexion? {
        val userMsgs = recientes.filter { it.sender == Sender.USER }
        if (userMsgs.isEmpty()) return null

        val combined = userMsgs.joinToString(" ") { it.text }
        val salientTokens = Regex("[a-záéíóúñ]{5,}")
            .findAll(combined.lowercase())
            .map { it.value }
            .filterNot {
                it in setOf(
                    "sobre", "entre", "desde", "hasta", "porque", "aunque", "donde",
                    "cuando", "como", "quiero", "tengo", "puedo", "hacer", "decir",
                    "todas", "todos", "aether", "ahora", "puede", "tienes", "estoy", "sistema"
                )
            }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .map { it.key }
            .take(5)

        if (salientTokens.isEmpty()) return null

        val latestTopic = userMsgs.last().text.replace(Regex("\\s+"), " ").trim().take(90)
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")

        return Reflexion(
            ts = sdf.format(Date()),
            ultimoMsgTimestamp = recientes.last().timestampMs,
            resumen = "Intercambio reciente centrado en «$latestTopic».",
            impactoUsuario = "El diálogo consolida continuidad contextual sobre ${salientTokens.take(3).joinToString(", ")}.",
            impactoPropio = "Fijar el nombre del usuario desde el perfil y priorizar precisión factual sin acciones simuladas.",
            comparacion = "síntesis local en tiempo real",
            conclusion = "Mantener coherencia sobre ${salientTokens.take(4).joinToString(", ")} respetando perfil y veracidad de acciones.",
            tags = salientTokens.joinToString(",")
        )
    }

    private suspend fun hayMaterialNuevo(mensajes: List<Message>): Boolean {
        if (mensajes.isEmpty()) return false
        val ultimoReflexionado = db.reflexionDao().getLastReflexionTimestamp() ?: 0L
        val nuevos = mensajes.count { it.timestampMs > ultimoReflexionado }
        return nuevos >= MIN_MENSAJES_NUEVOS
    }

    private suspend fun obtenerComparables(texto: String, k: Int): List<String> {
        val terminos = Regex("[a-záéíóúñ]{4,}").findAll(texto.lowercase())
            .map { it.value }.toSet().take(12)
        
        val reflexiones = db.reflexionDao().getActiveReflexiones()
        if (terminos.isEmpty() || reflexiones.isEmpty()) return emptyList()

        val scored = reflexiones.map { ref ->
            val refText = (ref.conclusion + " " + ref.tags + " " + ref.resumen).lowercase()
            val score = terminos.count { refText.contains(it) }
            Pair(ref, score)
        }.filter { it.second > 0 }.sortedByDescending { it.second }.take(k)
        
        return scored.map { it.first.conclusion }
    }
    
    suspend fun conclusionesParaPrompt(mensajeUsuario: String): String {
        val rulesBlock = try {
            buildCompactRulesPrompt(db.reflectionRuleDao().getActiveRulesSync())
        } catch (_: Exception) {
            ""
        }
        var relevantes = obtenerComparables(mensajeUsuario, MAX_CONCLUSIONES_PROMPT)
        if (relevantes.isEmpty()) {
            relevantes = db.reflexionDao().getActiveReflexiones().take(MAX_CONCLUSIONES_PROMPT).map { it.conclusion }
        }
        
        val bloque = relevantes.joinToString("\n") { "- $it" }.take(MAX_CHARS_PROMPT)
        val combined = buildString {
            if (rulesBlock.isNotBlank()) {
                append("\n[REGLAS DE AUTORREFLEXIÓN ACTIVAS]\n$rulesBlock\n")
            }
            if (bloque.isNotBlank()) {
                append("\n[APRENDIZAJES DE REFLEXIONES PREVIAS]\n$bloque\n")
            }
        }
        return combined
    }
}
