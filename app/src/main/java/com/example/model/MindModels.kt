package com.example.model

data class NodeItem(
    val name: String,
    val type: String = "concept",
    val weight: Float,
    val source: String = "base",
    val summary: String = "",
    val updatedAtMs: Long = 0L
)

data class BeliefItem(
    val concept: String,
    val value: String,
    val confidence: Float,
    val source: String
)

data class IntrospectionItem(
    val type: String,
    val content: String,
    val timestamp: String,
    val source: String = "motor_local",
    val relatedConcepts: List<String> = emptyList()
)

data class VisionItem(
    val timestamp: String,
    val trigger: String,
    val camara: String,
    val description: String
)
