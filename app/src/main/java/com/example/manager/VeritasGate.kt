package com.example.manager

import com.example.db.CoreMemoryStore
import com.example.model.ActionReceiptEntity
import java.text.Normalizer

data class ActionGateOutcome(
    val finalText: String,
    val blockedOrRewritten: Boolean,
    val reason: String? = null
)

data class NameValidationOutcome(
    val finalText: String,
    val wasCorrected: Boolean,
    val wrongNameDetected: String? = null
)

/**
 * VeritasGate agrupa las compuertas deterministas de veracidad:
 * 1. ActionClaimGate: impide que el asistente afirme haber ejecutado acciones sin ActionReceipt real.
 * 2. OutputNameValidator: impide que el asistente llame al usuario por un nombre distinto al de UserProfile.
 */
object VeritasGate {

    private val ACTION_CLAIM_PATTERNS = listOf(
        Regex("(?i)\\bhe\\s+(?:borrado|eliminado|purgado|olvidado|actualizado|modificado|cambiado|guardado|configurado|reiniciado|enviado|abierto|conectado|desconectado|impreso|ejecutado|creado|instalado)\\b"),
        Regex("(?i)\\b(?:registro|nodo|archivo|perfil|dato|rastro|recuerdo)\\s+(?:borrado|eliminado|purgado|actualizado|modificado|guardado)\\b"),
        Regex("(?i)\\bya\\s+(?:est[aá]|qued[oó])\\s+(?:hecho|borrado|eliminado|purgado|actualizado|configurado|guardado|cambiado|listo)\\b"),
        Regex("(?i)\\b(?:borrando|eliminando|purgando|actualizando|abriendo|configurando|conectando|enviando|guardando|reiniciando|instalando)\\s+(?:el|la|los|las|tu|su|un|una|cualquier)\\b"),
        Regex("(?i)^\\s*(?:hecho|listo)[.,!]\\s*(?:he|ya|todo|el|la)?"),
        Regex("(?i)\\bcualquier\\s+rastro\\b.*\\b(?:borrado|eliminado|purgado)\\b"),
        Regex("(?i)\\bhe\\s+purgado\\b")
    )

    private val NON_ACTION_REQUEST_INDICATORS = listOf(
        "envía un correo", "envia un correo", "manda un correo", "manda un email",
        "haz una transferencia", "transfiere dinero", "compra ", "borra todas mis apps",
        "formatea", "reinicia el móvil", "reinicia el telefono", "apaga el teléfono",
        "cambia mi contraseña", "desinstala", "pon una alarma", "programa una alarma",
        "llama a ", "manda un whatsapp", "envía un whatsapp", "publica en "
    )

    fun detectsActionClaim(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return false
        return ACTION_CLAIM_PATTERNS.any { it.containsMatchIn(trimmed) }
    }

    fun isExplicitActionRequest(userPrompt: String): Boolean {
        val lower = userPrompt.lowercase().trim()
        if (NON_ACTION_REQUEST_INDICATORS.any { lower.contains(it) }) return true
        return Regex("(?i)^(?:por favor,?\\s*)?(?:elimina|borra|purga|olvida|abre|ejecuta|configura|env[ií]a|manda|conecta|imprime|instala|desinstala|cambia|actualiza|guarda|reinicia|apaga|pon)\\b").containsMatchIn(lower)
    }

    suspend fun evaluateActionClaimGate(
        assistantReply: String,
        userPrompt: String,
        turnReceipts: List<ActionReceiptEntity>,
        store: CoreMemoryStore?,
        turnId: String
    ): ActionGateOutcome {
        val claimsExecution = detectsActionClaim(assistantReply)
        val hasValidSuccessReceipt = turnReceipts.any { it.ok && it.actionType != "action_claim_gate" }

        // Si el turno ejecutó una operación de memoria, la respuesta siempre debe derivarse del recibo real
        val memoryReceipt = turnReceipts.firstOrNull {
            it.actionType in setOf("delete_node", "forget", "update_profile")
        }
        if (memoryReceipt != null) {
            return ActionGateOutcome(finalText = assistantReply, blockedOrRewritten = false)
        }

        if (claimsExecution && !hasValidSuccessReceipt) {
            val safeMessage = "No he podido hacerlo / no tengo esa capacidad para ejecutar esa operación sin una herramienta verificada."
            store?.insertReceipt(
                ActionReceiptEntity(
                    receiptCode = MemoryOps.nextReceiptCode(),
                    turnId = turnId,
                    actionType = "action_claim_gate",
                    target = userPrompt.take(40),
                    ok = false,
                    rowsAffected = 0,
                    detail = "Bloqueada afirmación de acción sin ActionReceipt válido."
                )
            )
            return ActionGateOutcome(
                finalText = safeMessage,
                blockedOrRewritten = true,
                reason = "Respuesta afirmaba acción sin ActionReceipt en el turno."
            )
        }

        return ActionGateOutcome(finalText = assistantReply, blockedOrRewritten = false)
    }

    /**
     * Evalúa una petición explícita de acción inexistente / sin capacidad en el sistema.
     */
    suspend fun rejectUnsupportedAction(
        userPrompt: String,
        store: CoreMemoryStore?,
        turnId: String
    ): String {
        val receipt = store?.insertReceipt(
            ActionReceiptEntity(
                receiptCode = MemoryOps.nextReceiptCode(),
                turnId = turnId,
                actionType = "unsupported_action",
                target = userPrompt.take(48),
                ok = false,
                rowsAffected = 0,
                detail = "Capacidad no implementada o no verificada para esa petición."
            )
        )
        val receiptNote = if (receipt != null) " (${receipt.receiptCode})" else ""
        return "No puedo realizar esa acción$receiptNote: no dispongo de esa capacidad ni de una herramienta verificada para ejecutarla."
    }

    private fun stripAccentsLower(s: String): String {
        return Normalizer.normalize(s.trim().lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }

    // Palabras frecuentes que aparecen tras "Hola," o al inicio que NO son nombres propios de persona
    private val NON_NAME_VOCATIVE_WORDS = setOf(
        "hola", "buenos", "buenas", "dias", "tardes", "noches", "claro", "perfecto", "vale",
        "genial", "gracias", "bien", "muy", "aqui", "ahora", "entonces", "pero", "porque",
        "como", "que", "todo", "todos", "todas", "amigo", "compañero", "aether", "éter",
        "bienvenido", "bienvenida", "listo", "lista", "seguro", "cierto", "verdad", "sobre",
        "mira", "oye", "veras", "puedo", "tengo", "estoy", "soy", "eres", "si", "sí", "no",
        "daniel", "iglesias", "lopez", "lópez", "madrid", "españa", "guardo", "palencia",
        "gemma", "gemini", "veritas", "mind", "constan", "hayward", "planck", "sitter"
    )

    private val KNOWN_ERRONEOUS_NAMES = setOf(
        "ines", "inés", "maria", "maría", "juan", "carlos", "pedro", "ana", "laura",
        "elena", "lucia", "lucía", "sofia", "sofía", "pablo", "luis", "jorge", "marta",
        "carmen", "paula", "david", "javier", "alberto", "miguel", "raquel", "sara"
    )

    /**
     * Garantiza que cualquier vocativo o referencia nominal al usuario coincida con `expectedUserName`.
     */
    fun validateAndFixUserName(
        reply: String,
        expectedUserName: String,
        extraForbiddenNames: Set<String> = emptySet()
    ): NameValidationOutcome {
        val targetName = expectedUserName.trim().ifBlank { "Dani" }
        val expectedNorm = stripAccentsLower(targetName)
        var fixed = reply
        var detectedWrong: String? = null

        val forbiddenNorms = (KNOWN_ERRONEOUS_NAMES + extraForbiddenNames.map { stripAccentsLower(it) })
            .filter { it.isNotBlank() && it != expectedNorm }
            .toSet()

        // 1. Vocativos tras saludo o coma: "Hola Inés", "Buenos días, Inés", "Gracias Inés", "Bienvenido Inés"
        val greetingVocativeRegex = Regex(
            "(?i)\\b(hola|buenos\\s+d[ií]as|buenas\\s+tardes|buenas\\s+noches|hey|saludos|gracias|claro|perfecto|bienvenido|bienvenida|perd[oó]n|disculpa)(,?\\s+)([A-ZÁÉÍÓÚÑ][a-záéíóúñü]{2,20})(?=\\b|[.,!?])"
        )
        fixed = greetingVocativeRegex.replace(fixed) { match ->
            val prefix = match.groupValues[1]
            val sep = match.groupValues[2]
            val candidate = match.groupValues[3]
            val candNorm = stripAccentsLower(candidate)
            if (candNorm != expectedNorm && candNorm !in NON_NAME_VOCATIVE_WORDS && !expectedNorm.startsWith(candNorm)) {
                detectedWrong = candidate
                "$prefix$sep$targetName"
            } else {
                match.value
            }
        }

        // 2. Expresiones directas de identidad del usuario: "te llamas X", "tu nombre es X"
        val directIdentityRegex = Regex("(?i)\\b(te\\s+llamas|tu\\s+nombre\\s+es|eres)\\s+([A-ZÁÉÍÓÚÑ][a-záéíóúñü]{2,20})\\b")
        fixed = directIdentityRegex.replace(fixed) { match ->
            val verb = match.groupValues[1]
            val candidate = match.groupValues[2]
            val candNorm = stripAccentsLower(candidate)
            if (candNorm != expectedNorm && candNorm !in NON_NAME_VOCATIVE_WORDS) {
                detectedWrong = candidate
                "$verb $targetName"
            } else {
                match.value
            }
        }

        // 3. Cualquier mención aislada de nombres erróneos conocidos (p.ej. "Inés") cuando no son el perfil
        forbiddenNorms.forEach { badNorm ->
            val rawPattern = when (badNorm) {
                "ines" -> "in[eé]s"
                "maria" -> "mar[ií]a"
                "lucia" -> "luc[ií]a"
                "sofia" -> "sof[ií]a"
                else -> Regex.escape(badNorm)
            }
            val tokenRegex = Regex("(?i)(?<![a-záéíóúñü])$rawPattern(?![a-záéíóúñü])")
            if (tokenRegex.containsMatchIn(fixed)) {
                val matched = tokenRegex.find(fixed)?.value
                if (matched != null && detectedWrong == null) {
                    detectedWrong = matched
                }
                fixed = tokenRegex.replace(fixed, targetName)
            }
        }

        // 4. Eliminar "señor" / "señora" formal cuando existe perfil cercano
        val formalSir = Regex("(?i),?\\s*\\bse[ñn]or(?:a)?\\b")
        if (formalSir.containsMatchIn(fixed)) {
            if (detectedWrong == null) detectedWrong = "señor"
            fixed = formalSir.replace(fixed, ", $targetName")
                .replace(" ,", ",")
                .replace("..", ".")
        }

        return NameValidationOutcome(
            finalText = fixed.trim(),
            wasCorrected = detectedWrong != null || fixed != reply,
            wrongNameDetected = detectedWrong
        )
    }
}
