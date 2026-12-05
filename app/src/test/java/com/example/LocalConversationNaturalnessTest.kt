package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.db.AppDatabase
import com.example.db.MessageRepository
import com.example.manager.LlmRouter
import com.example.manager.LocalLlmEngine
import com.example.manager.PythonBridgeManagerImpl
import com.example.manager.VisionManagerImpl
import com.example.manager.VoiceManagerImpl
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LocalConversationNaturalnessTest {

    private lateinit var context: Context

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

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        LocalKnowledgeLibrary.init(context)
    }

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
    fun localLlmEngine_cleanGeneratedResponse_stripsTurnTokensAndPrefixes() {
        val raw = "<start_of_turn>model\nAether: ¡Buenos días! ¿Cómo estás hoy?<end_of_turn>"
        val cleaned = LocalLlmEngine.cleanGeneratedResponse(raw)
        assertEquals("¡Buenos días! ¿Cómo estás hoy?", cleaned)
    }

    @Test
    fun chatViewModel_localMode_conversesNaturallyWithoutFalseSystemHijacks() = runBlocking {
        val database = AppDatabase.getDatabase(context)
        val repository = MessageRepository(database.messageDao())
        val viewModel = ChatViewModel(
            context = context,
            voiceManager = VoiceManagerImpl(context),
            visionManager = VisionManagerImpl(context),
            pythonBridgeManager = PythonBridgeManagerImpl(context),
            repository = repository
        )

        if (viewModel.connectionMode.value != ConnectionMode.LOCAL) {
            viewModel.toggleConnectionMode()
        }

        val everydayMessages = listOf(
            "Buenos dias",
            "Hoy hace mucha luz y me falta energía",
            "Ayer saqué una foto muy bonita del atardecer"
        )

        everydayMessages.forEach { msg ->
            viewModel.sendMessage(msg)
            delay(500)
            val reply = viewModel.messages.value.last().text
            assertNaturalSpanish(reply)
        }
    }
}
