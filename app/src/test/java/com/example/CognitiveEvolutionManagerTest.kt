package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.manager.CognitiveEvolutionManager
import com.example.model.BeliefItem
import com.example.model.Message
import com.example.model.Reflexion
import com.example.model.Sender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CognitiveEvolutionManagerTest {

    private lateinit var context: Context
    private lateinit var manager: CognitiveEvolutionManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        LocalKnowledgeLibrary.init(context)
        manager = CognitiveEvolutionManager(context)
        manager.resetEvolution()
    }

    @Test
    fun assimilateExchange_expandsWorldNodesBeyondBase28_andPersists() {
        val initialNodes = manager.loadWorldNodes()
        val initialIntrospections = manager.loadIntrospections()
        assertEquals(28, initialNodes.size)

        val res = manager.assimilateExchange(
            currentNodes = initialNodes,
            currentIntrospections = initialIntrospections,
            userText = "Explícame cómo funciona la computación cuántica con cúbits superconductores",
            assistantText = "La computación cuántica aprovecha la superposición y el entrelazamiento mediante cúbits superconductores a temperaturas criogénicas.",
            sourceTag = "conversacion",
            userName = "Dani"
        )

        assertTrue("Debe ampliar el grafo más allá de 28 nodos", res.updatedNodes.size > 28)
        assertTrue("Debe añadir al menos un nodo nuevo", res.addedNodes.isNotEmpty())
        assertTrue("Debe marcar los nodos nuevos con fuente != base", res.addedNodes.any { it.source == "conversacion" })
        assertNotNull("Debe generar una auto-introspección al aprender conceptos nuevos", res.autoIntrospection)
        assertTrue(res.updatedIntrospections.size > initialIntrospections.size)

        // Verify persistence with a fresh manager instance
        val reloadedManager = CognitiveEvolutionManager(context)
        val persistedNodes = reloadedManager.loadWorldNodes()
        val persistedIntrospections = reloadedManager.loadIntrospections()
        assertEquals(res.updatedNodes.size, persistedNodes.size)
        assertEquals(res.updatedIntrospections.size, persistedIntrospections.size)
    }

    @Test
    fun assimilateExchange_explicitTeach_reinforcesWeightAndRecordsFact() {
        val nodes0 = manager.loadWorldNodes()
        val intro0 = manager.loadIntrospections()

        val res1 = manager.assimilateExchange(
            currentNodes = nodes0,
            currentIntrospections = intro0,
            userText = "recuerda que mi proyecto principal se llama Telescopio Horizonte Sur",
            assistantText = "He guardado tu proyecto principal Telescopio Horizonte Sur para futuras sesiones.",
            sourceTag = "conversacion"
        )

        assertTrue(res1.learnedFactsCount >= 1)
        val learnedFacts = manager.getRecentLearnedFacts()
        assertTrue(learnedFacts.any { it.contains("Telescopio Horizonte Sur") })

        val targetBefore = res1.updatedNodes.firstOrNull { it.name.contains("Telescopio Horizonte Sur", ignoreCase = true) }
            ?: res1.addedNodes.first()
        val weightBefore = targetBefore.weight

        val res2 = manager.assimilateExchange(
            currentNodes = res1.updatedNodes,
            currentIntrospections = res1.updatedIntrospections,
            userText = "Necesito revisar cálculos del Telescopio Horizonte Sur",
            assistantText = "Revisando parámetros ópticos del Telescopio Horizonte Sur.",
            sourceTag = "conversacion"
        )

        val targetAfter = res2.updatedNodes.first { it.name == targetBefore.name }
        assertTrue("El peso del nodo debe reforzarse al repetirse en conversación", targetAfter.weight > weightBefore)
    }

    @Test
    fun generateDynamicIntrospection_reflectsRealLearnedNodesAndRecentMessages() {
        val res = manager.assimilateExchange(
            currentNodes = manager.loadWorldNodes(),
            currentIntrospections = manager.loadIntrospections(),
            userText = "Investiga sobre Grafeno Biocompatible para biosensores neuronales",
            assistantText = "El Grafeno Biocompatible destaca en biosensores neuronales por su alta conductividad.",
            sourceTag = "web",
            extraConcepts = listOf("Grafeno Biocompatible")
        )

        val recentMessages = listOf(
            Message(text = "Investiga sobre Grafeno Biocompatible", sender = Sender.USER),
            Message(text = "El Grafeno Biocompatible destaca en biosensores neuronales.", sender = Sender.AETHER)
        )
        val beliefs = listOf(BeliefItem("usuario_nombre", "Dani", 0.95f, "usuario"))

        val existential = manager.generateDynamicIntrospection(
            type = "existential",
            nodes = res.updatedNodes,
            recentMessages = recentMessages,
            beliefs = beliefs,
            userName = "Dani",
            curiosity = 0.82f,
            engagement = 0.78f,
            fatigue = 0.15f,
            confidence = 0.88f
        )
        val worldModel = manager.generateDynamicIntrospection(
            type = "world_model",
            nodes = res.updatedNodes,
            recentMessages = recentMessages,
            beliefs = beliefs,
            userName = "Dani",
            curiosity = 0.82f,
            engagement = 0.78f,
            fatigue = 0.15f,
            confidence = 0.88f
        )

        assertTrue(
            "La reflexión existencial debe reflejar conversación/nodos reales",
            existential.content.contains("Grafeno Biocompatible", ignoreCase = true)
        )
        assertTrue(
            "La reflexión del modelo de mundo debe incluir el nodo aprendido",
            worldModel.content.contains("Grafeno Biocompatible", ignoreCase = true)
        )
        assertTrue(worldModel.relatedConcepts.contains("Grafeno Biocompatible"))
    }

    @Test
    fun integrateDeepReflexion_addsReflexionTagsAsNodesAndIntrospection() {
        val baseNodes = manager.loadWorldNodes()
        val baseIntrospections = manager.loadIntrospections()

        val reflexion = Reflexion(
            ts = "2026-11-18T16:55:00Z",
            ultimoMsgTimestamp = System.currentTimeMillis(),
            resumen = "Dani profundizó en termodinámica cuántica y baterías de estado sólido.",
            impactoUsuario = "Mayor claridad técnica sobre almacenamiento energético.",
            impactoPropio = "Reforzar nodos de física aplicada.",
            comparacion = "síntesis local en tiempo real",
            conclusion = "Priorizar explicaciones con modelos energéticos verificados.",
            tags = "termodinamica, baterias_solidas, electrolito"
        )

        val (updatedNodes, updatedIntrospections) = manager.integrateDeepReflexion(
            currentNodes = baseNodes,
            currentIntrospections = baseIntrospections,
            reflexion = reflexion
        )

        assertTrue(updatedNodes.any { it.source == "reflexion" && it.name.contains("Electrolito", ignoreCase = true) })
        assertEquals("reflexion_engine", updatedIntrospections.first().source)
        assertTrue(updatedIntrospections.first().content.contains("termodinámica cuántica"))
    }

    @Test
    fun assimilateExchange_phaseOneMundaneTopics_updatesNodesImmediatelyAndIgnoresErrors() {
        val baseNodes = manager.loadWorldNodes()
        val baseIntrospections = manager.loadIntrospections()

        // Phase 1: user message arrives before assistant reply is complete
        val phase1 = manager.assimilateExchange(
            currentNodes = baseNodes,
            currentIntrospections = baseIntrospections,
            userText = "Me gusta mucho el café mientras miro la luna y hablo de arte",
            assistantText = "",
            sourceTag = "conversacion",
            emitAutoIntrospection = false
        )

        assertTrue("Debe capturar temas mundanos de 4+ letras inmediatamente", phase1.addedNodes.isNotEmpty())
        assertTrue(phase1.updatedNodes.any { it.updatedAtMs > 0L && (it.name.equals("Café", ignoreCase = true) || it.name.equals("Luna", ignoreCase = true) || it.name.equals("Arte", ignoreCase = true)) })
        assertEquals("La fase 1 no debe duplicar auto-introspecciones", baseIntrospections.size, phase1.updatedIntrospections.size)

        // Error assistant texts must not overwrite learned facts or create fake nodes
        val afterError = manager.assimilateExchange(
            currentNodes = phase1.updatedNodes,
            currentIntrospections = phase1.updatedIntrospections,
            userText = "Vivo en Madrid",
            assistantText = "SISTEMA ERROR: Clave API no configurada",
            sourceTag = "conversacion"
        )
        val madridNode = afterError.updatedNodes.firstOrNull { it.name.contains("Madrid", ignoreCase = true) }
        assertNotNull("Debe crear nodo mundano Madrid desde la frase conversacional", madridNode)
        assertTrue("No debe guardar el mensaje de error en el resumen del nodo", !(madridNode!!.summary.contains("SISTEMA ERROR")))
    }
}
