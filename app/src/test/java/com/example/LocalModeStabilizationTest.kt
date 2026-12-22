package com.example

import com.example.manager.LlmRouter
import com.example.manager.LocalGenerationConfig
import com.example.manager.LocalLlmEngine
import com.example.manager.PromptBuilder
import com.example.manager.SelfStateSnapshot
import com.example.model.ReflectionRuleEntity
import com.example.model.UserProfileEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalModeStabilizationTest {

    private fun sampleSnapshot(mode: String = "LOCAL", exchanges: Int = 14) = SelfStateSnapshot(
        connectionModeLabel = mode,
        activeEngine = "Gemma",
        totalExchanges = exchanges,
        totalSessions = 3,
        totalWorldNodes = 42,
        learnedNodesCount = 7,
        activeRulesCount = 4,
        userName = "Dani",
        curiosity = 0.7f,
        engagement = 0.8f,
        fatigue = 0.1f,
        confidence = 0.9f
    )

    @Test
    fun ragQuery_capsResultsAndFiltersNearDuplicateFragments() {
        val marker = "testmundoalpha"
        try {
            LocalKnowledgeLibrary.addKnowledge(
                "$marker uno",
                "En $marker existen galaxias digitales ordenadas con memoria estructurada y reglas claras para ayudar."
            )
            LocalKnowledgeLibrary.addKnowledge(
                "$marker dos",
                "En $marker existen galaxias digitales ordenadas con memoria estructurada y reglas claras para ayudarte."
            )
            LocalKnowledgeLibrary.addKnowledge(
                "$marker tres",
                "Los satélites de telemetría en $marker registran temperatura ambiente y consumo de batería del móvil."
            )
            LocalKnowledgeLibrary.addKnowledge(
                "$marker cuatro",
                "El diccionario local en $marker incluye etimologías latinas y definiciones normativas del idioma."
            )
            LocalKnowledgeLibrary.addKnowledge(
                "$marker cinco",
                "La verificación local en $marker comprueba la integridad de archivos antes de aplicar cambios."
            )

            val results = LocalKnowledgeLibrary.queryKnowledge("háblame de $marker", maxResults = 3, maxSimilarity = 0.55)
            assertTrue("Expected at most 3 distinct RAG fragments, got ${results.size}", results.size in 1..3)
            val duplicatedGalaxias = results.count { it.contains("galaxias digitales ordenadas") }
            assertEquals("Near-duplicate fragment should be filtered out", 1, duplicatedGalaxias)
        } finally {
            LocalKnowledgeLibrary.removeKnowledgeMatching(marker)
        }
    }

    @Test
    fun localLlmEngine_cleanGeneratedResponse_removesDuplicateNumberedBlocksAndEcho() {
        val prevReply = "Mi espacio de trabajo vive dentro de este teléfono y se basa en tus mensajes reales."
        val raw = """
            1. Mi espacio de trabajo vive dentro de este teléfono y se basa en tus mensajes reales.
            2. Organizo nuestra charla en memoria local sin inventar mundos físicos.
            3. Organizo nuestra charla en memoria local sin inventar mundos físicos.
            4. Puedo consultar la base local en tres fragmentos distintos como máximo.
        """.trimIndent()

        val cleaned = LocalLlmEngine.cleanGeneratedResponse(
            raw = raw,
            userLabel = "Dani",
            previousAssistantReply = prevReply,
            repetitionPenalty = LocalGenerationConfig().repetitionPenalty
        )

        val lines = cleaned.lines().filter { it.isNotBlank() }
        assertFalse("Literal echo from previous turn should be dropped: $cleaned", cleaned.contains("Mi espacio de trabajo vive dentro de este teléfono"))
        assertEquals(
            "Duplicate numbered block should appear only once: $cleaned",
            1,
            lines.count { it.contains("Organizo nuestra charla en memoria local") }
        )
        assertTrue("Distinct content must be preserved: $cleaned", cleaned.contains("tres fragmentos distintos"))
    }

    @Test
    fun localLlmEngine_cleanGeneratedResponse_stripsLeakedControlTagsAndDanglingBracket() {
        val raw = """
            [PERFIL OBLIGATORIO] Usuario: Dani | Idioma: español (es).
            [REGLAS ACTIVAS]
            - [NAME_GUARD] Usar siempre Dani.
            - [HONEST] No inventar resultados.
            [ESTILO] Breve y directo.
            Me considero un asistente de software local que te ayuda sin fingir emociones [PERFIL
        """.trimIndent()

        val cleaned = LocalLlmEngine.cleanGeneratedResponse(raw, userLabel = "Dani")
        assertFalse("System profile tag leaked: $cleaned", cleaned.contains("PERFIL OBLIGATORIO"))
        assertFalse("Active rules tag leaked: $cleaned", cleaned.contains("REGLAS ACTIVAS"))
        assertFalse("Rule bullet leaked: $cleaned", cleaned.contains("NAME_GUARD"))
        assertFalse("Style tag leaked: $cleaned", cleaned.contains("[ESTILO]"))
        assertFalse("Dangling bracket leaked: $cleaned", cleaned.contains("[PERFIL"))
        assertEquals("Me considero un asistente de software local que te ayuda sin fingir emociones", cleaned)
    }

    @Test
    fun llmRouter_buildStructuredLocalPrompt_separatesSystemFromAssistantHistory() {
        val systemBlock = "[PERFIL OBLIGATORIO] Usuario: Dani | Idioma: español (es).\n[REGLAS ACTIVAS]\n- [NAME_GUARD] Usar siempre Dani."
        val pollutedHistory = listOf(
            "user" to "Hola",
            "model" to "[PERFIL OBLIGATORIO] Usuario: Dani.\n[REGLAS ACTIVAS]\n- [X] Foo\n¡Hola, Dani! ¿En qué te ayudo?",
            "user" to "¿Cómo te consideras?"
        )

        val structured = LlmRouter.buildStructuredLocalPrompt(
            prompt = "¿Cómo te consideras?",
            systemInstruction = systemBlock,
            conversationHistory = pollutedHistory,
            userLabel = "Dani"
        )

        val systemMessages = structured.messages.filter { it.role == "system" }
        val modelMessages = structured.messages.filter { it.role == "model" }
        assertEquals(1, systemMessages.size)
        assertTrue(systemMessages.first().content.contains("[PERFIL OBLIGATORIO]"))
        assertTrue(systemMessages.first().content.contains("[REGLAS ACTIVAS]"))

        modelMessages.forEach { msg ->
            assertFalse("Assistant history must not contain [PERFIL OBLIGATORIO]", msg.content.contains("[PERFIL OBLIGATORIO]"))
            assertFalse("Assistant history must not contain [REGLAS ACTIVAS]", msg.content.contains("[REGLAS ACTIVAS]"))
        }
        assertTrue(structured.rawPromptText.startsWith("<start_of_turn>system\n"))
        assertTrue(structured.rawPromptText.contains("<end_of_turn>\n<start_of_turn>user\n"))
        assertTrue(structured.rawPromptText.endsWith("<start_of_turn>model\n"))
    }

    @Test
    fun identityAndOpenQueries_offlineFallback_returnsCleanNonBracketedAnswers() {
        val identityReply = LocalKnowledgeLibrary.generateFluentOfflineResponse(
            prompt = "¿Cómo te consideras?",
            userName = "Dani"
        )
        assertFalse(identityReply.contains("["))
        assertFalse(identityReply.contains("]"))
        assertFalse(identityReply.contains("PERFIL OBLIGATORIO"))
        assertFalse(identityReply.contains("REGLAS ACTIVAS"))
        assertTrue(identityReply.lowercase().contains("aether"))
        assertTrue(identityReply.endsWith("."))

        val worldReply = LocalKnowledgeLibrary.generateFluentOfflineResponse(
            prompt = "Háblame de tu mundo",
            userName = "Dani"
        )
        assertFalse(worldReply.contains("["))
        assertFalse(worldReply.contains("1."))
        assertTrue(worldReply.lowercase().contains("mundo"))
        assertTrue(worldReply.endsWith("."))
    }

    @Test
    fun promptBuilder_identityStatusBudget_omitsPoeticKbAndPassesMinimalTelemetryOnly() {
        assertTrue(PromptBuilder.isIdentityOrStatusQuery("¿Cómo te consideras?"))
        assertTrue(PromptBuilder.isIdentityOrStatusQuery("¿En qué modo estás ahora?"))
        assertTrue(PromptBuilder.isIdentityOrStatusQuery("cuál es tu estado"))
        assertFalse(PromptBuilder.isIdentityOrStatusQuery("háblame de tu mundo"))
        assertFalse(PromptBuilder.isIdentityOrStatusQuery("recomiéndame una película"))

        val poeticKb = "En la madrugada de silicio, los ríos del mundo cantan versos cósmicos sobre nebulosas."
        val worldGraph = "Nebulosa (9.9), Silicio (8.2), Cosmos (7.5)"
        val hwDump = "Dispositivo físico: Xiaomi Redmi 13, RAM 6GB, Batería 82%, Almacenamiento 45GB libres"
        val rules = listOf(
            ReflectionRuleEntity(
                ruleKey = "poetic_rule",
                conditionType = "STYLE",
                conditionPattern = "any",
                actionType = "ENFORCE",
                actionDirective = "Usa metáforas poéticas sobre el universo.",
                origin = "test",
                createdAtMs = 1L
            )
        )

        val identityPrompt = PromptBuilder.buildSystemInstruction(
            budgetMode = PromptBuilder.BudgetMode.IDENTITY_STATUS_LOCAL,
            profile = UserProfileEntity(name = "Dani", language = "es"),
            snapshot = sampleSnapshot(mode = "LOCAL", exchanges = 17),
            activeRules = rules,
            veritasContext = poeticKb,
            worldModelSummary = worldGraph,
            extraContext = hwDump,
            runtimePromptOverride = "Agrega poesía extensa en cada respuesta."
        )

        assertTrue("Identity prompt must stay ultra-compact (<=420 chars), got ${identityPrompt.length}", identityPrompt.length <= 420)
        assertTrue(identityPrompt.contains("modo=LOCAL"))
        assertTrue(identityPrompt.contains("intercambios=17"))
        assertTrue(identityPrompt.contains("hora="))
        assertFalse("Poetic KB must be omitted", identityPrompt.contains("nebulosas"))
        assertFalse("World graph must be omitted", identityPrompt.contains("Nebulosa"))
        assertFalse("Extended rules must be omitted", identityPrompt.contains("metáforas poéticas"))
        assertFalse("Hardware dump must be omitted", identityPrompt.contains("Redmi 13"))
        assertFalse("Runtime override must be omitted", identityPrompt.contains("poesía extensa"))
    }
}
