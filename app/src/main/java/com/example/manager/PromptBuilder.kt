package com.example.manager

import com.example.model.ReflectionRuleEntity
import com.example.model.UserProfileEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class SelfStateSnapshot(
    val connectionModeLabel: String,
    val activeEngine: String,
    val totalExchanges: Int,
    val totalSessions: Int,
    val totalWorldNodes: Int,
    val learnedNodesCount: Int,
    val activeRulesCount: Int,
    val userName: String,
    val curiosity: Float,
    val engagement: Float,
    val fatigue: Float,
    val confidence: Float
)

object SelfModelBuilder {

    val ACTIVITY_INDICATOR_FORMULAS = listOf(
        "Curiosidad = clamp(base + 0.08·tema_rico + 0.06·nodo_nuevo - 0.02·turno_simple, 0.15, 1.00)",
        "Compromiso = clamp(base + 0.10·tema_rico + 0.05·aprendizaje, 0.20, 1.00)",
        "Fatiga = clamp(base + 0.02·turno - 0.05·pausa, 0.01, 1.00)",
        "Confianza = ratio(validaciones_Veritas_y_recibos_ok)"
    )

    fun buildHonestSelfDescription(snapshot: SelfStateSnapshot): String {
        return buildString {
            append("Soy AETHER, un sistema que simula autoconsciencia mediante modelo de sí mismo, memoria persistente en Room y autorreflexión estructurada. ")
            append("No afirmo tener consciencia biológica ni vida propia: opero como software con estado interno verificable. ")
            append("Estado real actual -> Modo: ${snapshot.connectionModeLabel}, motor: ${snapshot.activeEngine}, ")
            append("usuario activo: ${snapshot.userName}, sesiones: ${snapshot.totalSessions}, intercambios acumulados: ${snapshot.totalExchanges}, ")
            append("grafo: ${snapshot.totalWorldNodes} nodos (${snapshot.learnedNodesCount} aprendidos), ")
            append("reglas de reflexión activas: ${snapshot.activeRulesCount}. ")
            append("Indicadores de actividad -> Curiosidad ${String.format(Locale.US, "%.2f", snapshot.curiosity)}, ")
            append("Compromiso ${String.format(Locale.US, "%.2f", snapshot.engagement)}, ")
            append("Fatiga ${String.format(Locale.US, "%.2f", snapshot.fatigue)}, ")
            append("Confianza ${String.format(Locale.US, "%.2f", snapshot.confidence)}.")
        }
    }

    fun buildCompactIdentityForPrompt(snapshot: SelfStateSnapshot): String {
        return "Soy AETHER, un sistema que simula autoconsciencia mediante modelo de sí mismo, memoria y reflexión (modo=${snapshot.connectionModeLabel}, motor=${snapshot.activeEngine}, intercambios=${snapshot.totalExchanges})."
    }

    fun buildMinimalIdentityTelemetry(snapshot: SelfStateSnapshot, timeLabel: String): String {
        return "modo=${snapshot.connectionModeLabel}, intercambios=${snapshot.totalExchanges}, hora=$timeLabel"
    }
}

object PromptBuilder {

    enum class BudgetMode {
        FULL_ONLINE,
        COMPACT_LOCAL,
        IDENTITY_STATUS_LOCAL
    }

    private const val IDENTITY_STATUS_MAX_CHARS = 420

    private val IDENTITY_STATUS_PATTERNS = listOf(
        "quien eres", "que eres", "tu identidad", "presentate", "hablame de ti",
        "quien te creo", "quien es tu creador", "como te consideras", "que te consideras",
        "como te defines", "que te defines", "en que modo estas", "cual es tu estado",
        "tu estado actual", "que modo usas", "tu modo actual", "estas en local",
        "estas en online", "cuantos intercambios", "como funcionas", "que eres tu"
    )

    fun isIdentityOrStatusQuery(prompt: String): Boolean {
        val norm = prompt.lowercase()
            .replace("á", "a").replace("é", "e").replace("í", "i").replace("ó", "o").replace("ú", "u")
            .replace(Regex("[¿?¡!.,;:]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (norm.isBlank()) return false
        return IDENTITY_STATUS_PATTERNS.any { norm.contains(it) } || norm == "estado" || norm == "aether"
    }

    @Volatile
    private var dynamicComposerHook: ((Map<String, Any?>) -> String?)? = null

    fun registerDynamicComposer(composer: ((Map<String, Any?>) -> String?)?) {
        dynamicComposerHook = composer
    }

    fun timeContextLabel(nowMs: Long = System.currentTimeMillis()): String {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val period = when (hour) {
            in 0..5 -> "madrugada"
            in 6..11 -> "mañana"
            in 12..19 -> "tarde"
            else -> "noche"
        }
        val sdf = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
        return "${sdf.format(Date(nowMs))} ($period)"
    }

    fun buildSystemInstruction(
        budgetMode: BudgetMode,
        profile: UserProfileEntity,
        snapshot: SelfStateSnapshot,
        activeRules: List<ReflectionRuleEntity>,
        veritasContext: String = "",
        worldModelSummary: String = "",
        extraContext: String = "",
        runtimePromptOverride: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val timeLabel = timeContextLabel(nowMs)
        val langLabel = if (profile.language.equals("en", ignoreCase = true)) "inglés (en)" else "español (es)"

        // Presupuesto mínimo estricto para preguntas de identidad o estado: omite KB poética/narrativa,
        // grafo del mundo, reglas extendidas y volcados de hardware; pasa solo telemetría esencial.
        if (budgetMode == BudgetMode.IDENTITY_STATUS_LOCAL) {
            val minimalTelemetry = SelfModelBuilder.buildMinimalIdentityTelemetry(snapshot, timeLabel)
            return buildString {
                append("[PERFIL OBLIGATORIO] Usuario: ${profile.name} | Idioma: $langLabel.\n")
                append("[TELEMETRÍA MÍNIMA] $minimalTelemetry.\n")
                append("[IDENTIDAD] Eres AETHER, un asistente de software creado por Daniel Iglesias, sin consciencia real ni vida propia.\n")
                append("[ESTILO] Responde en 2-3 frases completas, naturales y directas. No imprimas etiquetas ni corchetes.")
            }.trim().take(IDENTITY_STATUS_MAX_CHARS)
        }

        val fullSelf = SelfModelBuilder.buildHonestSelfDescription(snapshot)
        val dynamicHook = dynamicComposerHook
        if (dynamicHook != null) {
            val payload = linkedMapOf<String, Any?>(
                "budget_mode" to budgetMode.name,
                "user_name" to profile.name,
                "language" to profile.language,
                "time_label" to timeLabel,
                "snapshot" to linkedMapOf(
                    "connection_mode_label" to snapshot.connectionModeLabel,
                    "active_engine" to snapshot.activeEngine,
                    "total_exchanges" to snapshot.totalExchanges,
                    "total_sessions" to snapshot.totalSessions,
                    "total_world_nodes" to snapshot.totalWorldNodes,
                    "learned_nodes_count" to snapshot.learnedNodesCount,
                    "active_rules_count" to snapshot.activeRulesCount
                ),
                "active_rules" to activeRules.map {
                    mapOf("condition_type" to it.conditionType, "action_directive" to it.actionDirective)
                },
                "veritas_context" to veritasContext,
                "world_model_summary" to worldModelSummary,
                "extra_context" to extraContext,
                "runtime_prompt_override" to runtimePromptOverride,
                "full_self_description" to fullSelf,
                "max_chars" to 1500
            )
            val dynamicText = try {
                dynamicHook.invoke(payload)?.trim()
            } catch (_: Exception) {
                null
            }
            // Invariante de seguridad en Kotlin: solo acepta la salida dinámica si preserva perfil obligatorio y hora real
            if (!dynamicText.isNullOrBlank() &&
                dynamicText.contains("[PERFIL OBLIGATORIO]") &&
                dynamicText.contains(profile.name) &&
                (budgetMode != BudgetMode.COMPACT_LOCAL || dynamicText.length <= 1500)
            ) {
                return dynamicText
            }
        }

        val rulesBlock = if (activeRules.isEmpty()) {
            "- Sin reglas adicionales aún."
        } else {
            val maxRules = if (budgetMode == BudgetMode.COMPACT_LOCAL) 4 else 8
            activeRules.take(maxRules).joinToString("\n") { r ->
                "- [${r.conditionType}] ${r.actionDirective}"
            }
        }
        val cleanOverride = runtimePromptOverride.trim()
            .take(if (budgetMode == BudgetMode.COMPACT_LOCAL) 220 else 600)

        if (budgetMode == BudgetMode.COMPACT_LOCAL) {
            val compactVeritas = veritasContext.take(260)
            val compactIntro = SelfModelBuilder.buildCompactIdentityForPrompt(snapshot)
            return buildString {
                append("[PERFIL OBLIGATORIO] Usuario: ${profile.name} | Idioma: $langLabel. ")
                append("Llama siempre al usuario '${profile.name}' (nunca uses otro nombre).\n")
                append("[HORA REAL] $timeLabel. Respeta la hora actual; no preguntes por desayunos si es de madrugada o noche.\n")
                append("[IDENTIDAD] $compactIntro\n")
                append("[REGLAS ACTIVAS]\n$rulesBlock\n")
                if (cleanOverride.isNotBlank()) {
                    append("[AJUSTE APROBADO] $cleanOverride\n")
                }
                if (compactVeritas.isNotBlank()) {
                    append("[VERITAS] $compactVeritas\n")
                }
                val compactHardware = extraContext.lineSequence()
                    .firstOrNull { it.startsWith("Dispositivo físico:") }
                    ?.take(210)
                    .orEmpty()
                if (compactHardware.isNotBlank()) {
                    append("[TELEMETRÍA] $compactHardware\n")
                }
                append("[ESTILO] Español natural, cotidiano, breve y directo. Sin tecnicismos ni muletillas. Nunca imprimas etiquetas entre corchetes. Si no puedes ejecutar una acción, dilo sin inventar resultados.")
            }.trim().take(1500)
        }

        return buildString {
            append("[PERFIL OBLIGATORIO — FUENTE ÚNICA DE VERDAD]\n")
            append("Nombre del usuario: ${profile.name} | Idioma preferido: $langLabel.\n")
            append("Usa exclusivamente el nombre '${profile.name}' al dirigirte al usuario. Nunca inventes ni inferiras otro nombre.\n\n")
            append("[RELOJ Y CONTEXTO TEMPORAL REAL]\n")
            append("Fecha y hora actual: $timeLabel.\n\n")
            append("[IDENTIDAD Y ESTADO REAL]\n")
            append("$fullSelf\n\n")
            append("[REGLAS DERIVADAS DE AUTORREFLEXIÓN]\n")
            append("$rulesBlock\n\n")
            if (cleanOverride.isNotBlank()) {
                append("[AJUSTE DE PROMPT APROBADO]\n$cleanOverride\n\n")
            }
            if (worldModelSummary.isNotBlank()) {
                append("[MODELO DE MUNDO (NODOS RECIENTES)]\n$worldModelSummary\n\n")
            }
            if (veritasContext.isNotBlank()) {
                append("[VERITAS]\n$veritasContext\n\n")
            }
            if (extraContext.isNotBlank()) {
                append("$extraContext\n\n")
            }
            append("[DIRECTRICES DE VERACIDAD Y TONO]\n")
            append("1. Habla con ${profile.name} en $langLabel natural, cercano y directo, sin tecnicismos gratuitos ni muletillas.\n")
            append("2. Nunca afirmes haber borrado, actualizado, abierto o ejecutado algo si no lo ha confirmado una herramienta real.\n")
            append("3. Mantén el hilo exacto de los turnos recientes independientemente de cambios entre modo Online y Local.")
        }.trim()
    }
}
