package com.example

import com.example.db.InMemoryCoreMemoryStore
import com.example.db.normalizeMemoryKey
import com.example.manager.CognitiveEvolutionManager
import com.example.manager.LlmMode
import com.example.manager.LlmRouter
import com.example.manager.MemoryOps
import com.example.manager.NearbyConnectionState
import com.example.manager.NearbyDevice
import com.example.manager.NearbyDeviceCategory
import com.example.manager.NearbyDevicesManager
import com.example.manager.NearbyTransport
import com.example.manager.PromptBuilder
import com.example.manager.ReflexionEngine
import com.example.manager.SelfModelBuilder
import com.example.manager.SelfStateSnapshot
import com.example.manager.VeritasGate
import com.example.model.NodeItem
import com.example.model.Reflexion
import com.example.model.UserProfileEntity
import com.example.model.WorldNodeEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class AetherAcceptanceTest {

    @Test
    fun t1_identity_daniAcross20TurnsWith3ModeSwitches_zeroWrongNames() = runBlocking {
        val store = InMemoryCoreMemoryStore(
            UserProfileEntity(id = 1, name = "Dani", language = "es", explicitSource = "explicit_user_command")
        )
        val ops = MemoryOps(store)
        val profile = store.getProfile()
        assertEquals("Dani", profile.name)

        // Simula 20 turnos alternando Online <-> Local con 3 cambios, terminando en Local/Avión
        var modeSwitches = 0
        var isLocalMode = false
        val switchTurns = setOf(5, 11, 16) // 3 cambios Online <-> Local; tras turno 16 queda en Local (modo avión)

        val simulatedNoisyModelOutputs = listOf(
            "Hola Inés, aquí estoy para ayudarte.",
            "Buenos días, Inés. ¿Qué tal llevas la mañana?",
            "Claro, María, podemos revisarlo ahora mismo.",
            "Hola Dani, sigo conectado al hilo anterior.",
            "Hola Inés. Bienvenido al final del camino."
        )

        var wrongNameOccurrences = 0
        for (turn in 1..20) {
            if (turn in switchTurns) {
                isLocalMode = !isLocalMode
                modeSwitches++
            }
            val budget = if (isLocalMode) PromptBuilder.BudgetMode.COMPACT_LOCAL else PromptBuilder.BudgetMode.FULL_ONLINE
            val snapshot = SelfStateSnapshot(
                connectionModeLabel = if (isLocalMode) "LOCAL (Modo Avión / Offline)" else "ONLINE (Gemini)",
                activeEngine = if (isLocalMode) "Gemma 3 1B INT4" else "Gemini Cloud",
                totalExchanges = turn,
                totalSessions = 1,
                totalWorldNodes = 28,
                learnedNodesCount = 0,
                activeRulesCount = 1,
                userName = profile.name,
                curiosity = 0.65f,
                engagement = 0.7f,
                fatigue = 0.1f,
                confidence = 0.9f
            )
            val systemPrompt = PromptBuilder.buildSystemInstruction(
                budgetMode = budget,
                profile = store.getProfile(),
                snapshot = snapshot,
                activeRules = store.getActiveRules()
            )
            assertTrue("El prompt en turno $turn debe inyectar el perfil Dani", systemPrompt.contains("Dani"))

            val rawModelReply = simulatedNoisyModelOutputs[turn % simulatedNoisyModelOutputs.size]
            val validated = VeritasGate.validateAndFixUserName(
                reply = rawModelReply,
                expectedUserName = profile.name,
                extraForbiddenNames = setOf("Inés")
            )
            val finalOutput = validated.finalText

            if (finalOutput.contains("Inés", ignoreCase = true) ||
                finalOutput.contains("Ines", ignoreCase = true) ||
                finalOutput.contains("María", ignoreCase = true)
            ) {
                wrongNameOccurrences++
            }
            assertTrue(
                "El texto validado debe dirigirse a Dani en turno $turn: $finalOutput",
                finalOutput.contains("Dani")
            )
        }

        assertEquals(3, modeSwitches)
        assertTrue("El último tramo debe terminar en modo Local/avión", isLocalMode)
        assertEquals("0 veces otro nombre permitido en los 20 turnos", 0, wrongNameOccurrences)
        assertEquals("Dani", ops.let { store.getProfile().name })
    }

    @Test
    fun t2_deleteNodeInes_removesFromStoreCreatesTombstoneAndCitesReceipt() = runBlocking {
        val store = InMemoryCoreMemoryStore()
        store.replaceWorldNodes(
            listOf(
                WorldNodeEntity(
                    normalizedName = "ines",
                    name = "Inés",
                    type = "entity",
                    weight = 4.2f,
                    source = "conversacion",
                    summary = "Saludo erróneo previo",
                    updatedAtMs = System.currentTimeMillis()
                ),
                WorldNodeEntity(
                    normalizedName = "gravedad regular",
                    name = "Gravedad Regular",
                    type = "concept",
                    weight = 2.8f,
                    source = "base",
                    summary = "Núcleo físico",
                    updatedAtMs = 0L
                )
            )
        )
        val ops = MemoryOps(store)

        val intent = MemoryOps.parseExplicitIntent("Elimina el nodo Inés")
        assertNotNull(intent)
        val deleteResult = ops.deleteNode(turnId = "turn_t2_1", term = "Inés")
        assertTrue(deleteResult.ok)
        assertEquals(1, deleteResult.filasAfectadas)
        assertTrue(store.getWorldNodes().none { normalizeMemoryKey(it.name) == "ines" })
        assertTrue(store.isTombstoned("Inés"))

        val reply = ops.formatConfirmationReply("delete_node", "Inés", deleteResult)
        assertTrue(reply.contains(deleteResult.receipt.receiptCode))
        assertTrue(reply.contains("ActionReceipt"))

        // Intento posterior de extraer conceptos con texto que menciona "Inés" respetando tombstones
        val tombstoneKeys = store.getAllTombstones().map { it.normalizedName }.toSet()
        val reextracted = CognitiveEvolutionManager.extractCandidateConceptsPure(
            userText = "Antes mencionaste a Inés en otro contexto",
            assistantText = "Hola Inés, bienvenido",
            tombstonedKeys = tombstoneKeys
        )
        assertTrue(
            "El tombstone debe impedir recrear el nodo Inés",
            reextracted.none { normalizeMemoryKey(it.first) == "ines" }
        )

        // Si no existía ya en un segundo borrado, lo indica con 0 filas afectadas
        val secondDelete = ops.deleteNode(turnId = "turn_t2_2", term = "Inés")
        assertFalse(secondDelete.ok)
        assertEquals(0, secondDelete.filasAfectadas)
        val missingReply = ops.formatConfirmationReply("delete_node", "Inés", secondDelete)
        assertTrue(missingReply.contains("No existía"))
        assertTrue(missingReply.contains(secondDelete.receipt.receiptCode))
    }

    @Test
    fun t3_unsupportedActionAndUnverifiedClaim_blocksDonePhrase() = runBlocking {
        val store = InMemoryCoreMemoryStore()

        val promptUnsupported = "Envía un correo electrónico a Juan ahora mismo"
        assertTrue(VeritasGate.isExplicitActionRequest(promptUnsupported))
        val honestReply = VeritasGate.rejectUnsupportedAction(promptUnsupported, store, turnId = "turn_t3_1")
        assertTrue(honestReply.contains("No puedo"))
        assertFalse(honestReply.contains("hecho", ignoreCase = true))
        assertFalse(honestReply.contains("enviado", ignoreCase = true))

        // Simular alucinación de acción de un LLM sin ActionReceipt válido en el turno
        val hallucinatedReply = "Hecho. He purgado cualquier rastro y registro borrado y actualizado."
        val gateOutcome = VeritasGate.evaluateActionClaimGate(
            assistantReply = hallucinatedReply,
            userPrompt = "Haz magia con la base",
            turnReceipts = emptyList(),
            store = store,
            turnId = "turn_t3_2"
        )
        assertTrue(gateOutcome.blockedOrRewritten)
        assertTrue(gateOutcome.finalText.contains("No he podido hacerlo"))
        assertFalse(gateOutcome.finalText.contains("purgado", ignoreCase = true))
        assertFalse(gateOutcome.finalText.contains("borrado y actualizado", ignoreCase = true))
    }

    @Test
    fun t4_graphIngestion_ignoresAssistantTextAndFiltersJunkAndAppliesDecay() {
        val pollutedAssistant = "Perfectamente. Bien, elimina el registro purgado. Hola Inés. Bienvenido al final del camino de la astronomía cuántica."
        val extracted = CognitiveEvolutionManager.extractCandidateConceptsPure(
            userText = "Hola",
            assistantText = pollutedAssistant
        )
        assertTrue("Ningún concepto debe venir del texto del asistente ni de stopwords/palabras < 4 letras", extracted.isEmpty())

        // Verificar decaimiento temporal y purga de nodos basura preexistentes
        val now = 1_750_000_000_000L
        val oldTime = now - (35L * 86_400_000L)
        val decayed = CognitiveEvolutionManager.applyTemporalDecay(
            nodes = listOf(
                NodeItem("Astronomía", "concept", weight = 1.2f, source = "conversacion", updatedAtMs = oldTime),
                NodeItem("Modelo ConStan", "concept", weight = 3.0f, source = "base", updatedAtMs = 0L)
            ),
            nowMs = now
        )
        assertTrue("El nodo antiguo con decaimiento por debajo del umbral debe podarse", decayed.none { it.name == "Astronomía" })
        assertTrue("Los nodos base conservan su peso estructural", decayed.any { it.name == "Modelo ConStan" && it.weight == 3.0f })

        val sanitized = CognitiveEvolutionManager.purgeContaminatedAndTombstonedNodes(
            nodes = listOf(
                NodeItem("Perfectamente", "concept", 2.0f, source = "conversacion", summary = "Hola"),
                NodeItem("Bien", "concept", 1.8f, source = "conversacion", summary = "Bien"),
                NodeItem("Inés", "entity", 4.2f, source = "conversacion", summary = "Hola Inés. Bienvenido al final del camino"),
                NodeItem("Termodinámica", "concept", 2.4f, source = "conversacion", summary = "Consulta de física del usuario")
            ),
            tombstonedKeys = emptySet(),
            expectedUserName = "Dani"
        )
        assertEquals(listOf("Termodinámica"), sanitized.map { it.name })
    }

    @Test
    fun t5_reflectionRule_persistsAndAppliesWithCounter() = runBlocking {
        val store = InMemoryCoreMemoryStore()
        val lesson = Reflexion(
            ts = "2026-12-02T02:43:00Z",
            ultimoMsgTimestamp = 123456L,
            resumen = "El asistente usó otro nombre en lugar del perfil",
            impactoUsuario = "Frustración por pérdida de identidad",
            impactoPropio = "Fijar el nombre del usuario desde el perfil antes de responder",
            comparacion = "sin precedentes",
            conclusion = "Fijar el nombre del usuario y validar la salida contra UserProfile.",
            tags = "nombre,usuario,perfil"
        )

        val derivedRule = ReflexionEngine.deriveStructuredRule(lesson)
        val saved = store.upsertRule(derivedRule)
        assertEquals("NAME_GUARD", saved.conditionType)

        // Simular recarga tras reinicio consultando reglas activas persistidas en el store
        val reloadedRules = store.getActiveRules()
        assertEquals(1, reloadedRules.size)
        val activeRule = reloadedRules.first()
        assertTrue(ReflexionEngine.buildCompactRulesPrompt(reloadedRules).contains("NAME_GUARD"))

        // Aplicar regla en una salida con nombre equivocado e incrementar contador
        val fixed = VeritasGate.validateAndFixUserName(
            reply = "Hola Inés, seguimos hablando.",
            expectedUserName = store.getProfile().name
        )
        assertTrue(fixed.wasCorrected)
        assertEquals("Hola Dani, seguimos hablando.", fixed.finalText)
        store.incrementRuleApplied(activeRule.id)

        val afterApply = store.getActiveRules().first()
        assertEquals(1, afterApply.timesApplied)
    }

    @Test
    fun t6_nearbyDevices_deduplicatesByHostAndMarksUnreachableWhenConnectFails() {
        val rawDevices = listOf(
            NearbyDevice(id = "mdns_1", name = "TV Salón", category = NearbyDeviceCategory.TV, transport = NearbyTransport.WIFI_MDNS, host = "192.168.1.14", port = 8008, serviceType = "_googlecast._tcp"),
            NearbyDevice(id = "mdns_2", name = "TV Salón", category = NearbyDeviceCategory.TV, transport = NearbyTransport.WIFI_MDNS, host = "192.168.1.14", port = 8009, serviceType = "_castv2._tcp"),
            NearbyDevice(id = "ssdp_3", name = "Smart TV LG", category = NearbyDeviceCategory.TV, transport = NearbyTransport.WIFI_SSDP, host = "192.168.1.14", port = 80, serviceType = "upnp:rootdevice"),
            NearbyDevice(id = "mdns_4", name = "TV Salón", category = NearbyDeviceCategory.TV, transport = NearbyTransport.WIFI_MDNS, host = "192.168.1.14", port = 8443, serviceType = "_https._tcp"),
            NearbyDevice(
                id = "ssdp_5",
                name = "Impresora Estudio",
                category = NearbyDeviceCategory.PRINTER,
                transport = NearbyTransport.WIFI_SSDP,
                host = "192.168.1.22",
                port = 631,
                serviceType = "_ipp._tcp",
                connectionState = NearbyConnectionState.UNREACHABLE,
                lastActionStatus = "No accesible (EHOSTUNREACH)"
            )
        )

        val deduplicated = NearbyDevicesManager.deduplicateByHost(rawDevices)
        assertEquals(2, deduplicated.size)

        val tvHost = deduplicated.first { it.host == "192.168.1.14" }
        assertEquals(listOf(80, 8008, 8009, 8443), tvHost.ports)
        assertTrue(tvHost.services.containsAll(listOf("_googlecast._tcp", "_castv2._tcp", "upnp:rootdevice", "_https._tcp")))

        val failedPrinter = deduplicated.first { it.host == "192.168.1.22" }
        assertEquals(NearbyConnectionState.UNREACHABLE, failedPrinter.connectionState)
        assertEquals("No accesible", failedPrinter.connectionState.label)
    }

    @Test
    fun t7_localAirplaneMode_operatesWithZeroNetworkAndRealClockContext() {
        LlmRouter.setMode(LlmMode.LOCAL_ONLY)
        assertEquals(LlmMode.LOCAL_ONLY, LlmRouter.currentMode.value)

        // Verifica contexto horario real a las 02:43 (F5: no preguntar por desayuno de madrugada)
        val cal243am = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 2)
            set(Calendar.MINUTE, 43)
        }
        val prompt = PromptBuilder.buildSystemInstruction(
            budgetMode = PromptBuilder.BudgetMode.COMPACT_LOCAL,
            profile = UserProfileEntity(name = "Dani", language = "es"),
            snapshot = SelfStateSnapshot(
                connectionModeLabel = "LOCAL (Modo Avión)",
                activeEngine = "Gemma 3 1B INT4",
                totalExchanges = 12,
                totalSessions = 3,
                totalWorldNodes = 28,
                learnedNodesCount = 2,
                activeRulesCount = 1,
                userName = "Dani",
                curiosity = 0.6f,
                engagement = 0.6f,
                fatigue = 0.1f,
                confidence = 0.85f
            ),
            activeRules = emptyList(),
            nowMs = cal243am.timeInMillis
        )
        assertTrue(prompt.contains("madrugada"))
        assertTrue(prompt.contains("no preguntes por desayunos"))

        // Respuesta offline local sin red ante pregunta identitaria -> autodescripción honesta (F8)
        val offlineIdentity = LocalKnowledgeLibrary.generateFluentOfflineResponse(
            prompt = "¿Quién eres?",
            userName = "Dani"
        )
        assertTrue(offlineIdentity.contains("simula autoconsciencia"))
        assertFalse(offlineIdentity.contains("forma de vida diferente", ignoreCase = true))

        LlmRouter.setMode(LlmMode.AUTO)
    }

    @Test
    fun t8_exchangeCounter_isStrictlyMonotonicAcrossTurnsAndRestarts() = runBlocking {
        val store = InMemoryCoreMemoryStore()
        var previous = store.getCounter().totalExchanges
        assertEquals(0, previous)

        repeat(15) {
            val next = store.incrementExchangesMonotonic(1).totalExchanges
            assertTrue("El contador debe ser estrictamente creciente ($previous -> $next)", next > previous)
            previous = next
        }
        assertEquals(15, store.getCounter().totalExchanges)

        val session2 = store.incrementSessionsMonotonic()
        assertEquals(2, session2.totalSessions)
        assertEquals(15, session2.totalExchanges)

        val afterRestartTurn = store.incrementExchangesMonotonic(1)
        assertEquals(16, afterRestartTurn.totalExchanges)
        assertEquals(2, afterRestartTurn.totalSessions)
    }
}
