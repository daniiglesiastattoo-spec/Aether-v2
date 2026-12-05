package com.example

import com.example.manager.LlmRouter
import com.example.manager.LocalLlmEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalConversationUnitTest {

    private val forbiddenRoboticTerms = listOf(
        "registros locales",
        "tensores locales",
        "marco analítico",
        "estoico",
        "subprocesos",
        "directivas",
        "soberanía local",
        "off-grid",
        "heurísticas",
        "j.a.r.v.i.s",
        "matriz de pesos",
        "matriz óptica",
        "señor "
    )

    private fun assertNaturalSpanish(reply: String) {
        assertTrue("Reply should not be blank", reply.isNotBlank())
        val lower = reply.lowercase()
        forbiddenRoboticTerms.forEach { term ->
            assertFalse("Reply contained robotic jargon '$term': $reply", lower.contains(term))
        }
    }

    @Test
    fun offlineFallback_everydayConversation_hasNoTechnicalJargon() {
        val prompts = listOf(
            "Buenos dias",
            "Hola, qué tal?",
            "Cómo estás?",
            "Bien y tú?",
            "Hoy he tenido un día bastante cansado",
            "Gracias",
            "Hasta luego"
        )

        val turns = mutableListOf<Pair<String, String>>()
        prompts.forEach { prompt ->
            val reply = LocalKnowledgeLibrary.generateFluentOfflineResponse(
                prompt = prompt,
                userName = "Dani",
                recentTurns = turns
            )
            assertNaturalSpanish(reply)
            turns.add("user" to prompt)
            turns.add("model" to reply)
        }
    }

    @Test
    fun offlineFallback_multiTurnThread_remembersTopicAcrossFollowUps() {
        val turns = mutableListOf<Pair<String, String>>()

        val r1 = LocalKnowledgeLibrary.generateFluentOfflineResponse("Hola", "Dani", recentTurns = turns)
        assertNaturalSpanish(r1)
        turns.add("user" to "Hola")
        turns.add("model" to r1)

        val t2 = "Estoy pensando en preparar una cena especial con pasta"
        val r2 = LocalKnowledgeLibrary.generateFluentOfflineResponse(t2, "Dani", recentTurns = turns)
        assertNaturalSpanish(r2)
        assertTrue("Reply should stay on food/dinner topic: $r2", r2.lowercase().let { it.contains("cena") || it.contains("pasta") || it.contains("preparar") })
        turns.add("user" to t2)
        turns.add("model" to r2)

        val t3 = "Sí"
        val r3 = LocalKnowledgeLibrary.generateFluentOfflineResponse(t3, "Dani", recentTurns = turns)
        assertNaturalSpanish(r3)
        assertTrue("Affirmation follow-up should reference active thread: $r3", r3.lowercase().let { it.contains("cena") || it.contains("pasta") || it.contains("especial") })
        turns.add("user" to t3)
        turns.add("model" to r3)

        val t4 = "¿Qué opinas?"
        val r4 = LocalKnowledgeLibrary.generateFluentOfflineResponse(t4, "Dani", recentTurns = turns)
        assertNaturalSpanish(r4)
        assertTrue("Opinion follow-up should reference active thread: $r4", r4.lowercase().let { it.contains("cena") || it.contains("pasta") || it.contains("especial") })
        turns.add("user" to t4)
        turns.add("model" to r4)

        val t5 = "¿De qué estábamos hablando?"
        val r5 = LocalKnowledgeLibrary.generateFluentOfflineResponse(t5, "Dani", recentTurns = turns)
        assertNaturalSpanish(r5)
        assertTrue("Thread recall should mention discussed topic: $r5", r5.lowercase().let { it.contains("cena") || it.contains("pasta") })
    }

    @Test
    fun llmRouter_buildLocalDialoguePrompt_includesRecentTurnsCleanly() {
        val prompt = LlmRouter.buildLocalDialoguePrompt(
            prompt = "¿Qué me recomiendas para desconectar un poco?",
            systemInstruction = "Eres Aether, un compañero cercano y natural.",
            conversationHistory = listOf(
                "user" to "Buenos días",
                "model" to "¡Buenos días, Dani! ¿Cómo has amanecido?",
                "user" to "Un poco cansado de trabajar"
            ),
            userLabel = "Dani"
        )

        assertTrue(prompt.contains("Conversación reciente:"))
        assertTrue(prompt.contains("Dani: Buenos días"))
        assertTrue(prompt.contains("Aether: ¡Buenos días, Dani!"))
        assertTrue(prompt.endsWith("Dani: ¿Qué me recomiendas para desconectar un poco?\nAether:"))
        assertFalse(prompt.contains("TELEMETRÍA"))
        assertFalse(prompt.contains("subprocesos"))
    }

    @Test
    fun localLlmEngine_cleanGeneratedResponse_stripsTurnTokensPrefixesAndHallucinatedTurns() {
        val raw = "<start_of_turn>model\nAether: ¡Buenos días! ¿Cómo estás hoy?\nDani: Muy bien gracias<end_of_turn>"
        val cleaned = LocalLlmEngine.cleanGeneratedResponse(raw, userLabel = "Dani")
        assertEquals("¡Buenos días! ¿Cómo estás hoy?", cleaned)
    }
}
