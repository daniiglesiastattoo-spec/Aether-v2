package com.example.model

import androidx.room.Entity
import androidx.room.PrimaryKey

object ProposalStatus {
    const val PENDING = "PENDIENTE"
    const val APPROVED = "APROBADA"
    const val REJECTED = "RECHAZADA"
    const val AUTO_REJECTED = "RECHAZADA_AUTO"
    const val APPLIED = "APLICADA"
    const val REVERTED = "REVERTIDA"
    const val REQUIRES_RECOMPILE = "REQUIERE_RECOMPILACION"
}

@Entity(tableName = "evolution_proposals")
data class EvolutionProposal(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val hash: String,
    val timestamp: String,
    val categoria: String,
    val titulo: String,
    val problema: String,
    val propuesta: String,
    val evidencia: String,
    val riesgo: String,
    val estado: String = ProposalStatus.PENDING,
    val targetFile: String = "",
    val diffText: String = "",
    val diffSha256: String = "",
    val proposedContent: String = "",
    val requiresRecompile: Boolean = false,
    val associatedTestsJson: String = "[]",
    val lastTestSummary: String = "",
    val approvedDiffSha256: String? = null,
    val approvedAtMs: Long? = null,
    val appliedAtMs: Long? = null
)
