package com.example.manager

import com.example.db.CoreMemoryStore
import com.example.db.normalizeMemoryKey
import com.example.model.ActionReceiptEntity
import com.example.model.NodeTombstoneEntity
import com.example.model.UserProfileEntity
import java.util.concurrent.atomic.AtomicInteger

data class ActionResult(
    val ok: Boolean,
    val filasAfectadas: Int,
    val detalle: String,
    val receipt: ActionReceiptEntity
)

sealed class ExplicitMemoryIntent {
    data class UpdateProfile(val newName: String?, val newLanguage: String?) : ExplicitMemoryIntent()
    data class DeleteNode(val term: String) : ExplicitMemoryIntent()
    data class Forget(val term: String) : ExplicitMemoryIntent()
}

class MemoryOps(
    private val store: CoreMemoryStore,
    private val onForgetKnowledgeTerm: ((String) -> Int)? = null,
    private val onWorldNodesChanged: (suspend () -> Unit)? = null
) {

    companion object {
        private val receiptSeq = AtomicInteger(100)

        fun nextReceiptCode(): String {
            return "OP-${System.currentTimeMillis() % 100000}-${receiptSeq.getAndIncrement()}"
        }

        private val DISALLOWED_PROFILE_NAMES = setOf(
            "aether", "usuario", "user", "null", "ninguno", "nadie", "sistema", "veritas", "gemma", "gemini"
        )

        /**
         * Detecta SOLO órdenes explícitas del usuario para perfil o borrado de memoria/nodos.
         * Nunca infiere nombre desde frases casuales ni desde texto del asistente.
         */
        fun parseExplicitIntent(userMessage: String): ExplicitMemoryIntent? {
            val trimmed = userMessage.trim()
            if (trimmed.isBlank()) return null

            // 1. Delete node: "elimina el nodo Inés", "borra nodo Inés", "quita el nodo ..."
            val deleteNodeRegex = Regex(
                "(?i)^(?:por favor,?\\s*)?(?:elimina|borra|suprime|quita|remueve)\\s+(?:el\\s+|la\\s+)?nodo\\s+[\"«']?([^\"»'\\n.,;?!]{2,40})[\"»']?(?:\\s+del\\s+grafo|\\s+de\\s+la\\s+memoria)?[.,;?!]*$"
            )
            deleteNodeRegex.find(trimmed)?.let { m ->
                val target = m.groupValues[1].trim()
                if (target.isNotBlank()) return ExplicitMemoryIntent.DeleteNode(target)
            }

            // 2. Forget term: "olvida a Inés", "olvida Inés", "borra cualquier rastro de ...", "purga el recuerdo de ..."
            val forgetRegex = Regex(
                "(?i)^(?:por favor,?\\s*)?(?:olvida(?:te\\s+de)?|borra\\s+(?:todo\\s+rastro\\s+de|cualquier\\s+rastro\\s+de|de\\s+tu\\s+memoria\\s+a?)|elimina\\s+(?:de\\s+tu\\s+memoria\\s+a?|todo\\s+sobre|el\\s+registro\\s+de)|purga\\s+(?:a|el\\s+rastro\\s+de)?)\\s+(?:a\\s+|el\\s+|la\\s+|al\\s+)?[\"«']?([^\"»'\\n.,;?!]{2,40})[\"»']?[.,;?!]*$"
            )
            forgetRegex.find(trimmed)?.let { m ->
                val target = m.groupValues[1].trim()
                val lower = target.lowercase()
                if (target.isNotBlank() && !lower.contains("foto") && !lower.contains("galer") && lower != "memoria") {
                    return ExplicitMemoryIntent.Forget(target)
                }
            }

            // 3. Explicit profile name update
            val nameUpdateRegex = Regex(
                "(?i)^(?:por favor,?\\s*)?(?:cambia\\s+mi\\s+nombre\\s+a|actualiza\\s+mi\\s+nombre\\s+a|actualiza\\s+mi\\s+perfil\\s+(?:a|con\\s+nombre)|ll[aá]mame|no\\s+me\\s+llames\\s+[^,;.]+[,;.]?\\s*(?:ll[aá]mame|me\\s+llamo|mi\\s+nombre\\s+es)|mi\\s+nombre\\s+es|me\\s+llamo)\\s+([A-ZÁÉÍÓÚÑa-záéíóúñ][A-ZÁÉÍÓÚÑa-záéíóúñ\\s-]{1,24})[.,;?!]*$"
            )
            nameUpdateRegex.find(trimmed)?.let { m ->
                val rawCandidate = m.groupValues[1].trim().split(Regex("\\s+")).take(2).joinToString(" ")
                val cleanName = rawCandidate.replaceFirstChar { it.uppercase() }
                if (cleanName.length >= 2 && cleanName.lowercase() !in DISALLOWED_PROFILE_NAMES) {
                    return ExplicitMemoryIntent.UpdateProfile(newName = cleanName, newLanguage = null)
                }
            }

            // 4. Explicit profile language update
            val langRegex = Regex("(?i)^(?:cambia\\s+(?:el\\s+)?idioma\\s+a|habl[ae]\\s+en|idioma\\s+de\\s+perfil)\\s+(espa[ñn]ol|es|ingl[eé]s|en)[.,;?!]*$")
            langRegex.find(trimmed)?.let { m ->
                val code = if (m.groupValues[1].lowercase().startsWith("ingl") || m.groupValues[1].equals("en", true)) "en" else "es"
                return ExplicitMemoryIntent.UpdateProfile(newName = null, newLanguage = code)
            }

            return null
        }
    }

    suspend fun updateProfile(
        turnId: String,
        newName: String? = null,
        newLanguage: String? = null,
        explicitSource: String = "explicit_user_command"
    ): ActionResult {
        val current = store.getProfile()
        val sanitizedName = newName?.trim()?.takeIf {
            it.length >= 2 && it.lowercase() !in DISALLOWED_PROFILE_NAMES
        }
        val sanitizedLang = newLanguage?.trim()?.lowercase()?.takeIf { it in setOf("es", "en") }

        if (sanitizedName == null && sanitizedLang == null) {
            val receipt = store.insertReceipt(
                ActionReceiptEntity(
                    receiptCode = nextReceiptCode(),
                    turnId = turnId,
                    actionType = "update_profile",
                    target = newName ?: newLanguage ?: "",
                    ok = false,
                    rowsAffected = 0,
                    detail = "No se especificó un nombre o idioma válido para el perfil."
                )
            )
            return ActionResult(false, 0, receipt.detail, receipt)
        }

        val updated = current.copy(
            name = sanitizedName ?: current.name,
            language = sanitizedLang ?: current.language,
            updatedAtMs = System.currentTimeMillis(),
            explicitSource = explicitSource
        )
        store.saveProfile(updated)

        // Update "(Usuario)" base node name if profile name changed
        if (sanitizedName != null) {
            val currentNodes = store.getWorldNodes()
            val mapped = currentNodes.map { node ->
                if (node.name.contains("(Usuario)") || node.normalizedName == normalizeMemoryKey("${current.name} (Usuario)")) {
                    val nextDisplay = "$sanitizedName (Usuario)"
                    node.copy(
                        normalizedName = normalizeMemoryKey(nextDisplay),
                        name = nextDisplay,
                        updatedAtMs = System.currentTimeMillis()
                    )
                } else {
                    node
                }
            }
            store.replaceWorldNodes(mapped)
            onWorldNodesChanged?.invoke()
        }

        val detail = "Perfil actualizado en Room: nombre='${updated.name}', idioma='${updated.language}'."
        val receipt = store.insertReceipt(
            ActionReceiptEntity(
                receiptCode = nextReceiptCode(),
                turnId = turnId,
                actionType = "update_profile",
                target = updated.name,
                ok = true,
                rowsAffected = 1,
                detail = detail
            )
        )
        return ActionResult(true, 1, detail, receipt)
    }

    suspend fun deleteNode(turnId: String, term: String): ActionResult {
        val cleanTerm = term.trim().trim('"', '\'', '«', '»')
        val normalized = normalizeMemoryKey(cleanTerm)
        if (normalized.isBlank()) {
            val receipt = store.insertReceipt(
                ActionReceiptEntity(
                    receiptCode = nextReceiptCode(),
                    turnId = turnId,
                    actionType = "delete_node",
                    target = term,
                    ok = false,
                    rowsAffected = 0,
                    detail = "Término de nodo vacío; no se ejecutó ninguna operación."
                )
            )
            return ActionResult(false, 0, receipt.detail, receipt)
        }

        val deletedNodes = store.deleteWorldNodesMatching(cleanTerm)
        // Leave tombstone so deleted concept cannot be recreated automatically
        store.addTombstone(
            NodeTombstoneEntity(
                normalizedName = normalized,
                originalName = cleanTerm,
                deletedAtMs = System.currentTimeMillis(),
                reason = "delete_node"
            )
        )
        deletedNodes.forEach { removed ->
            store.addTombstone(
                NodeTombstoneEntity(
                    normalizedName = removed.normalizedName,
                    originalName = removed.name,
                    deletedAtMs = System.currentTimeMillis(),
                    reason = "delete_node"
                )
            )
        }

        val extraRemoved = onForgetKnowledgeTerm?.invoke(cleanTerm) ?: 0
        val rowsAffected = deletedNodes.size
        onWorldNodesChanged?.invoke()

        val ok = rowsAffected > 0
        val detail = if (ok) {
            "Nodo '$cleanTerm' eliminado de Room ($rowsAffected fila(s) afectada(s), $extraRemoved entrada(s) léxica(s) limpiada(s)). Tombstone creado para evitar recreación."
        } else {
            "No existía el nodo '$cleanTerm' en el grafo (0 filas afectadas). Se registró tombstone preventivo para '$cleanTerm'."
        }

        val receipt = store.insertReceipt(
            ActionReceiptEntity(
                receiptCode = nextReceiptCode(),
                turnId = turnId,
                actionType = "delete_node",
                target = cleanTerm,
                ok = ok,
                rowsAffected = rowsAffected,
                detail = detail
            )
        )
        return ActionResult(ok, rowsAffected, detail, receipt)
    }

    suspend fun forget(turnId: String, term: String): ActionResult {
        val cleanTerm = term.trim().trim('"', '\'', '«', '»')
        val normalized = normalizeMemoryKey(cleanTerm)
        if (normalized.isBlank()) {
            val receipt = store.insertReceipt(
                ActionReceiptEntity(
                    receiptCode = nextReceiptCode(),
                    turnId = turnId,
                    actionType = "forget",
                    target = term,
                    ok = false,
                    rowsAffected = 0,
                    detail = "Término vacío para olvidar; 0 filas afectadas."
                )
            )
            return ActionResult(false, 0, receipt.detail, receipt)
        }

        val deletedNodes = store.deleteWorldNodesMatching(cleanTerm)
        store.addTombstone(
            NodeTombstoneEntity(
                normalizedName = normalized,
                originalName = cleanTerm,
                deletedAtMs = System.currentTimeMillis(),
                reason = "forget"
            )
        )
        val kbDeleted = onForgetKnowledgeTerm?.invoke(cleanTerm) ?: 0
        val totalRows = deletedNodes.size + kbDeleted
        onWorldNodesChanged?.invoke()

        val ok = totalRows > 0
        val detail = if (ok) {
            "Olvido ejecutado para '$cleanTerm': $totalRows elemento(s) eliminado(s) (nodos=${deletedNodes.size}, hechos=$kbDeleted) con tombstone persistente."
        } else {
            "No había registros activos ni nodos de '$cleanTerm' para borrar (0 filas afectadas). Tombstone preventivo guardado."
        }

        val receipt = store.insertReceipt(
            ActionReceiptEntity(
                receiptCode = nextReceiptCode(),
                turnId = turnId,
                actionType = "forget",
                target = cleanTerm,
                ok = ok,
                rowsAffected = totalRows,
                detail = detail
            )
        )
        return ActionResult(ok, totalRows, detail, receipt)
    }

    suspend fun recordAgentOperation(
        turnId: String,
        actionType: String,
        target: String,
        ok: Boolean,
        rowsAffected: Int,
        detail: String,
        receiptCodeOverride: String? = null
    ): ActionReceiptEntity {
        return store.insertReceipt(
            ActionReceiptEntity(
                receiptCode = receiptCodeOverride ?: nextReceiptCode(),
                turnId = turnId,
                actionType = actionType,
                target = target,
                ok = ok,
                rowsAffected = rowsAffected,
                detail = detail
            )
        )
    }

    fun formatConfirmationReply(actionType: String, target: String, result: ActionResult): String {
        val code = result.receipt.receiptCode
        return when (actionType) {
            "delete_node" -> if (result.ok && result.filasAfectadas > 0) {
                "Operación ejecutada: he eliminado el nodo '$target' (${result.filasAfectadas} fila(s) afectada(s)) y he dejado un tombstone para que no vuelva a crearse. ActionReceipt: $code."
            } else {
                "No existía el nodo '$target' en la base de datos (0 filas afectadas). He registrado igualmente un tombstone preventivo. ActionReceipt: $code."
            }
            "forget" -> if (result.ok && result.filasAfectadas > 0) {
                "Operación ejecutada: he olvidado '$target' (${result.filasAfectadas} registro(s) afectado(s)) con bloqueo tombstone persistente. ActionReceipt: $code."
            } else {
                "No había ningún nodo ni hecho guardado sobre '$target' (0 filas afectadas). ActionReceipt: $code."
            }
            "update_profile" -> if (result.ok) {
                "Perfil actualizado en Room (${result.filasAfectadas} fila afectada): ${result.detalle} ActionReceipt: $code."
            } else {
                "No he podido actualizar el perfil: ${result.detalle} ActionReceipt: $code."
            }
            else -> "${result.detalle} ActionReceipt: $code."
        }
    }
}
