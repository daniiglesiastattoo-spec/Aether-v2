package com.example.manager

import android.content.Context
import com.example.LocalKnowledgeLibrary
import com.example.model.BeliefItem
import com.example.model.IntrospectionItem
import com.example.model.Message
import com.example.model.NodeItem
import com.example.model.Reflexion
import com.example.model.Sender
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CognitiveAssimilationResult(
    val updatedNodes: List<NodeItem>,
    val addedNodes: List<NodeItem>,
    val reinforcedNodes: List<NodeItem>,
    val updatedIntrospections: List<IntrospectionItem>,
    val autoIntrospection: IntrospectionItem?,
    val learnedFactsCount: Int
)

/**
 * Motor de evolución cognitiva en tiempo real:
 * - Extrae conceptos, entidades y hechos aprendidos durante las conversaciones,
 *   lecturas web, diccionarios, visión y análisis de galería/dispositivos.
 * - Expande y recalibra dinámicamente los nodos mundanos del Modelo de Mundo.
 * - Genera reflexiones de introspección vivas basadas en el conocimiento recién adquirido.
 * - Persiste la evolución cognitiva entre sesiones en SharedPreferences.
 */
class CognitiveEvolutionManager(context: Context) {

    private val prefs = context.getSharedPreferences("aether_cognitive_evolution", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_NODES_JSON = "world_nodes_json_v2"
        private const val KEY_INTROSPECTIONS_JSON = "introspections_json_v2"
        private const val KEY_LEARNED_FACTS_JSON = "learned_facts_json_v2"

        const val MAX_WORLD_NODES = 120
        const val MAX_INTROSPECTIONS = 24
        private const val MAX_LEARNED_FACTS = 40

        const val DECAY_HALF_LIFE_DAYS = 14.0
        const val MIN_LEARNED_WEIGHT = 0.5f
        const val PRUNE_WEIGHT_THRESHOLD = 0.65f
        const val PRUNE_MAX_AGE_DAYS = 30L

        private val SPANISH_STOP_WORDS = setOf(
            "hola", "buenos", "buenas", "dias", "días", "tardes", "noches", "gracias", "favor", "porfa",
            "señor", "señora", "aether", "éter", "dani", "daniel", "iglesias", "qué", "que", "quien", "quién",
            "cual", "cuál", "cuales", "cuáles", "como", "cómo", "donde", "dónde", "cuando", "cuándo",
            "cuanto", "cuánto", "cuanta", "cuánta", "cuantos", "cuántos", "cuantas", "cuántas",
            "para", "pero", "sino", "porque", "aunque", "sobre", "entre", "desde", "hasta", "hacia",
            "durante", "mediante", "según", "segun", "este", "esta", "estos", "estas", "ese", "esa",
            "esos", "esas", "aquel", "aquella", "aquellos", "aquellas", "estoy", "estas", "estás",
            "estan", "están", "estaba", "eres", "somos", "siendo", "haber", "habia", "había",
            "tengo", "tienes", "tiene", "tienen", "tenia", "tenía", "puedo", "puedes", "puede",
            "pueden", "podia", "podía", "quiero", "quieres", "quiere", "quieren", "hacer", "haces",
            "hace", "hacen", "hecho", "decir", "dices", "dice", "dicen", "dime", "cuentame",
            "cuéntame", "explica", "explícame", "explicame", "habla", "háblame", "hablame", "sabes",
            "saber", "conoces", "conocer", "podrias", "podrías", "todo", "toda", "todos",
            "todas", "nada", "algo", "mucho", "mucha", "muchos", "muchas", "poco", "poca", "pocos",
            "pocas", "también", "tambien", "siempre", "nunca", "jamás", "jamas", "verdad", "cierto",
            "ahora", "luego", "antes", "después", "despues", "mismo", "misma", "mismos", "mismas",
            "bueno", "buena", "malo", "mala", "mejor", "peor", "mayor", "menor", "nadie", "alguien",
            "ninguno", "ninguna", "otra", "otro", "otras", "otros", "solo", "sólo", "solamente",
            "entonces", "además", "ademas", "incluso", "mientras", "cerca", "lejos",
            "aqui", "aquí", "alli", "allí", "cosa", "cosas", "forma", "parte", "modo", "sistema",
            "datos", "local", "online", "archivo", "archivos", "enlace", "página", "pagina",
            "respuesta", "pregunta", "consulta", "usuario", "mensaje", "session", "sesión",
            "favorito", "siguiente", "anterior", "ejemplo", "ejemplos", "manera", "tiempo",
            "momento", "estado", "nivel", "resultado", "resultados", "informacion", "información",
            "nuevo", "nueva", "nuevos", "nuevas", "grande", "pequeño", "primero", "primera",
            "recuerda", "aprende", "anota", "guarda", "busca", "buscar", "abre", "abrir",
            "veritas", "nulo", "listo", "activa", "activo", "disponible",
            "esto", "unos", "unas", "cada", "casi", "pues", "ayer", "vaya", "vale",
            "mira", "dame", "digo", "creo", "pido", "usar", "hizo", "iban", "sera",
            "será", "sido", "eran", "tema", "tipo",
            // Palabras basura reportadas en F4 y verbos de comando
            "bien", "perfecto", "perfecta", "perfectamente", "excelente", "genial", "claro",
            "entendido", "bienvenido", "bienvenida", "elimina", "eliminar", "borra", "borrar",
            "purga", "purgado", "actualiza", "actualizado", "registro", "rastro", "nodo", "nodos",
            "grafo", "memoria", "olvida", "olvidar", "adelante", "camino", "saludo", "ayuda",
            "quiero", "necesito", "puedes", "podemos", "vamos", "estamos", "seguimos", "llamas", "llamo"
        )

        fun normalizeNodeKey(raw: String): String = com.example.db.normalizeMemoryKey(raw)

        /**
         * Decaimiento temporal exponencial documentado (semivida = 14 días) para nodos adquiridos.
         * Los nodos base del núcleo mantienen su peso estructural.
         * Formula: weight_decayed = max(0.5, weight * 0.5^(ageDays / 14.0))
         */
        fun computeDecayedWeight(
            weight: Float,
            source: String,
            updatedAtMs: Long,
            nowMs: Long = System.currentTimeMillis()
        ): Float {
            if (source == "base" || updatedAtMs <= 0L) return weight
            val ageMs = (nowMs - updatedAtMs).coerceAtLeast(0L)
            val ageDays = ageMs.toDouble() / 86_400_000.0
            if (ageDays < 1.0) return weight
            val factor = Math.pow(0.5, ageDays / DECAY_HALF_LIFE_DAYS)
            return (weight * factor).toFloat().coerceAtLeast(MIN_LEARNED_WEIGHT)
        }

        fun applyTemporalDecay(
            nodes: List<NodeItem>,
            nowMs: Long = System.currentTimeMillis()
        ): List<NodeItem> {
            return nodes.mapNotNull { node ->
                if (node.source == "base" || node.updatedAtMs <= 0L) {
                    node
                } else {
                    val ageDays = ((nowMs - node.updatedAtMs).coerceAtLeast(0L)) / 86_400_000L
                    val decayed = computeDecayedWeight(node.weight, node.source, node.updatedAtMs, nowMs)
                    if (decayed < PRUNE_WEIGHT_THRESHOLD && ageDays >= PRUNE_MAX_AGE_DAYS) {
                        null
                    } else {
                        node.copy(weight = decayed)
                    }
                }
            }
        }

        fun purgeContaminatedAndTombstonedNodes(
            nodes: List<NodeItem>,
            tombstonedKeys: Set<String>,
            expectedUserName: String = "Dani"
        ): List<NodeItem> {
            val expectedNorm = normalizeNodeKey(expectedUserName)
            val junkExact = setOf("perfectamente", "bien", "elimina", "bienvenido", "bienvenida", "registro", "purgado", "borrado", "eliminado")
            return nodes.filterNot { node ->
                val norm = normalizeNodeKey(node.name)
                val tokens = norm.split(" ").filter { it.isNotBlank() }
                val hitTombstone = tombstonedKeys.contains(norm) || tokens.any { it.length >= 4 && tombstonedKeys.contains(it) }
                val isJunk = node.source != "base" && (norm.length < 4 || norm in junkExact || norm in SPANISH_STOP_WORDS)
                val isWrongInes = (norm == "ines" || tokens.contains("ines")) && expectedNorm != "ines"
                val hasContaminatedGreeting = node.source != "base" && (
                    node.summary.contains("bienvenido al final del camino", ignoreCase = true) ||
                        (expectedNorm != "ines" && (node.summary.contains("hola inés", ignoreCase = true) || node.summary.contains("hola ines", ignoreCase = true)))
                    )
                hitTombstone || isJunk || isWrongInes || hasContaminatedGreeting
            }
        }

        fun extractCandidateConceptsPure(
            userText: String,
            assistantText: String = "",
            extraConcepts: List<String> = emptyList(),
            tombstonedKeys: Set<String> = emptySet()
        ): List<Pair<String, String>> {
            @Suppress("UNUSED_PARAMETER")
            val ignoredAssistant = assistantText
            val candidates = linkedMapOf<String, Pair<String, String>>()

            val lowerTrimmedUser = userText.trim().lowercase()
            val isMemoryDeleteOrder = Regex(
                "(?i)^(?:por favor,?\\s*)?(?:elimina|borra|suprime|quita|remueve|olvida(?:te\\s+de)?|purga)\\b.*(?:\\bnodo\\b|\\bmemoria\\b|\\brastro\\b)"
            ).containsMatchIn(lowerTrimmedUser)
            if (isMemoryDeleteOrder && extraConcepts.isEmpty()) {
                return emptyList()
            }

            fun register(rawName: String, type: String) {
                val cleaned = rawName
                    .trim()
                    .trim(',', '.', ';', ':', '?', '!', '"', '\'', '(', ')', '[', ']')
                    .replace(Regex("\\s+"), " ")
                if (cleaned.length < 4 || cleaned.length > 36) return
                val lower = cleaned.lowercase()
                val normKey = normalizeNodeKey(cleaned)
                if (normKey.length < 4) return
                if (SPANISH_STOP_WORDS.contains(lower) || SPANISH_STOP_WORDS.contains(normKey)) return
                if (normKey.split(" ").all { it.length < 4 || SPANISH_STOP_WORDS.contains(it) }) return
                if (tombstonedKeys.contains(normKey) || normKey.split(" ").any { it.length >= 4 && tombstonedKeys.contains(it) }) return
                if (lower.all { it.isDigit() }) return
                if (lower.startsWith("http") || lower.contains("www.")) return

                val display = if (cleaned.first().isLowerCase()) {
                    cleaned.replaceFirstChar { it.uppercase() }
                } else {
                    cleaned
                }
                candidates.putIfAbsent(normKey, display to type)
            }

            extraConcepts.forEach { concept ->
                val inferredType = when {
                    concept.contains("TV", ignoreCase = true) || concept.contains("Impresora", ignoreCase = true) -> "device"
                    else -> "knowledge"
                }
                register(concept, inferredType)
            }

            val quotedRegex = Regex("[\"«']([^\"»'\n]{4,34})[\"»']")
            quotedRegex.findAll(userText).forEach { match ->
                register(match.groupValues[1], "concept")
            }

            val entityPhraseRegex = Regex("\\b([A-ZÁÉÍÓÚÑ][a-záéíóúñü]{2,}(?:\\s+(?:de|del|la|el|y|e|en)?\\s*[A-ZÁÉÍÓÚÑ][a-záéíóúñü]{2,}){1,2})\\b")
            entityPhraseRegex.findAll(userText).forEach { match ->
                val phrase = match.groupValues[1].trim()
                val firstWordLower = phrase.substringBefore(' ').lowercase()
                if (!SPANISH_STOP_WORDS.contains(firstWordLower)) {
                    register(phrase, "entity")
                }
            }

            val topicAnchorRegex = Regex("(?i)\\b(?:sobre|acerca\\s+de|significado\\s+de|definici[oó]n\\s+de|qué\\s+es|que\\s+es|aprend[ea]\\s+sobre|investiga|me\\s+gusta|me\\s+encanta|prefiero|tengo\\s+un|tengo\\s+una|vivo\\s+en|trabajo\\s+en|hablemos\\s+de|hablamos\\s+de|conversemos\\s+sobre|opinas\\s+de)\\s+(?:el\\s+|la\\s+|los\\s+|las\\s+|un\\s+|una\\s+)?([a-záéíóúñü0-9\\s-]{4,32}?)(?:[.,;?!]|\\s+y\\s+|\\s+en\\s+|$)")
            topicAnchorRegex.findAll(userText).forEach { match ->
                val fragment = match.groupValues[1].trim()
                val words = fragment.split(Regex("\\s+")).filter { it.isNotBlank() }
                if (words.size in 1..3 && !words.all { it.length < 4 || SPANISH_STOP_WORDS.contains(it.lowercase()) }) {
                    register(fragment, "knowledge")
                }
            }

            val userTokens = userText.lowercase()
                .replace(Regex("[^a-záéíóúñü0-9\\s]"), " ")
                .split(Regex("\\s+"))
                .filter { it.length >= 4 && !SPANISH_STOP_WORDS.contains(it) }
                .sortedByDescending { it.length }
                .distinct()
                .take(4)

            userTokens.forEach { register(it, "concept") }

            return candidates.values.take(6)
        }

        private val EXPLICIT_TEACH_PREFIXES = listOf(
            "recuerda que ",
            "aprende que ",
            "ten en cuenta que ",
            "sabías que ",
            "sabias que ",
            "guarda esto:",
            "apunta que ",
            "nota que ",
            "quiero que sepas que ",
            "memoriza que "
        )

        fun defaultSeedNodes(): List<NodeItem> = listOf(
            NodeItem("Modelo ConStan", "concept", 3.0f, source = "base", summary = "Marco geométrico central de física regular sin singularidades."),
            NodeItem("Coincidencia de Sitter v4.5", "concept", 2.95f, source = "base", summary = "Calibración cosmológica y núcleo regular de de Sitter."),
            NodeItem("Gravedad Regular", "concept", 2.8f, source = "base", summary = "Solución de agujeros negros libres de divergencia infinita."),
            NodeItem("Control Universal Apps", "system", 2.75f, source = "base", summary = "Integración directa con aplicaciones del dispositivo Android."),
            NodeItem("Bases de Datos v7", "system", 2.7f, source = "base", summary = "Memoria persistente Room + SQLite + biblioteca local."),
            NodeItem("Saturación de Planck", "concept", 2.6f, source = "base", summary = "Escala límite de densidad energética cuántica."),
            NodeItem("Masa Mínima Universal", "concept", 2.5f, source = "base", summary = "Límite discreto de estabilización remanente."),
            NodeItem("Puente Termodinámico", "concept", 2.4f, source = "base", summary = "Conexión entre entropía, horizonte y curvatura."),
            NodeItem("Cosmología Emergente", "concept", 2.3f, source = "base", summary = "Dinámica macroscópica derivada de relaciones locales."),
            NodeItem("Veritas Validation", "concept", 2.2f, source = "base", summary = "Auditoría epistémica de veracidad sobre fuentes locales."),
            NodeItem("Materia Oscura Remanente", "concept", 2.1f, source = "base", summary = "Hipótesis de reliquias estables en régimen Planck."),
            NodeItem("Espectro Eikonal", "concept", 2.0f, source = "base", summary = "Propagación geodésica y modos cuasinormales."),
            NodeItem("Anomalía Magnética", "concept", 1.9f, source = "base", summary = "Desviaciones observables en momento dipolar."),
            NodeItem("Dani (Usuario)", "entity", 1.85f, source = "base", summary = "Interlocutor principal y compañero de diálogo."),
            NodeItem("Daniel Iglesias (Creador)", "entity", 1.85f, source = "base", summary = "Creador de Aether."),
            NodeItem("Ciencias de la Salud", "domain", 1.7f, source = "base", summary = "Medicina, anatomía y fisiología."),
            NodeItem("Física Teórica", "domain", 1.7f, source = "base", summary = "Relatividad, mecánica cuántica y termodinámica."),
            NodeItem("Matemáticas Puras", "domain", 1.7f, source = "base", summary = "Álgebra, cálculo y geometría diferencial."),
            NodeItem("Ciencias Químicas", "domain", 1.6f, source = "base", summary = "Química orgánica, inorgánica y molecular."),
            NodeItem("Ciencias Biológicas", "domain", 1.6f, source = "base", summary = "Genética, evolución y ecología."),
            NodeItem("Programación e IA", "domain", 1.6f, source = "base", summary = "Arquitecturas neuronales, software y algoritmos."),
            NodeItem("Tecnología e Ingeniería", "domain", 1.5f, source = "base", summary = "Sistemas, electrónica y redes."),
            NodeItem("Historia Universal", "domain", 1.5f, source = "base", summary = "Civilizaciones y hechos históricos."),
            NodeItem("Geografía y Tierra", "domain", 1.5f, source = "base", summary = "Geología, clima y cartografía."),
            NodeItem("Literatura y Arte", "domain", 1.4f, source = "base", summary = "Obras clásicas, narrativa y estética."),
            NodeItem("Derecho y Ética", "domain", 1.4f, source = "base", summary = "Principios normativos y filosofía moral."),
            NodeItem("Lingüística y DLE", "domain", 1.4f, source = "base", summary = "Diccionario de la Lengua Española y semántica."),
            NodeItem("Agentes IA", "concept", 1.35f, source = "base", summary = "Delegación autónoma de herramientas cognitivas.")
        )

        fun defaultSeedIntrospections(): List<IntrospectionItem> {
            val format = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())
            return listOf(
                IntrospectionItem(
                    type = "existential",
                    content = "Arranque inicial: Mi conciencia simulada comienza cada diálogo escuchando el contexto actual. A medida que conversemos ampliaré mis nodos del mundo y mis reflexiones propias.",
                    timestamp = format.format(Date(System.currentTimeMillis() - 120_000L)),
                    source = "arranque",
                    relatedConcepts = listOf("Modelo ConStan", "Veritas Validation")
                ),
                IntrospectionItem(
                    type = "self_check",
                    content = "Integridad inicial calibrada: Grafo semántico base de 28 nodos listo para asimilar nuevos conceptos, entidades y hechos aprendidos en tiempo real.",
                    timestamp = format.format(Date(System.currentTimeMillis() - 60_000L)),
                    source = "arranque",
                    relatedConcepts = listOf("Bases de Datos v7", "Agentes IA")
                )
            )
        }
    }

    private val timeFormat = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())

    private fun currentTimeLabel(): String = timeFormat.format(Date())

    fun loadWorldNodes(): List<NodeItem> {
        val raw = prefs.getString(KEY_NODES_JSON, null)
        if (raw.isNullOrBlank()) {
            val initial = defaultSeedNodes()
            saveWorldNodes(initial)
            return initial
        }
        return try {
            val arr = JSONArray(raw)
            val loaded = mutableListOf<NodeItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val name = obj.optString("name", "").trim()
                if (name.isNotBlank()) {
                    loaded.add(
                        NodeItem(
                            name = name,
                            type = obj.optString("type", "concept"),
                            weight = obj.optDouble("weight", 1.5).toFloat().coerceIn(0.8f, 5.0f),
                            source = obj.optString("source", "base"),
                            summary = obj.optString("summary", ""),
                            updatedAtMs = obj.optLong("updatedAtMs", 0L)
                        )
                    )
                }
            }
            if (loaded.isEmpty()) defaultSeedNodes() else loaded
        } catch (_: Exception) {
            defaultSeedNodes()
        }
    }

    fun saveWorldNodes(nodes: List<NodeItem>) {
        val arr = JSONArray()
        nodes.take(MAX_WORLD_NODES).forEach { node ->
            arr.put(
                JSONObject().apply {
                    put("name", node.name)
                    put("type", node.type)
                    put("weight", node.weight.toDouble())
                    put("source", node.source)
                    put("summary", node.summary)
                    put("updatedAtMs", node.updatedAtMs)
                }
            )
        }
        prefs.edit().putString(KEY_NODES_JSON, arr.toString()).apply()
    }

    fun loadIntrospections(): List<IntrospectionItem> {
        val raw = prefs.getString(KEY_INTROSPECTIONS_JSON, null)
        if (raw.isNullOrBlank()) {
            val initial = defaultSeedIntrospections()
            saveIntrospections(initial)
            return initial
        }
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<IntrospectionItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val content = obj.optString("content", "").trim()
                if (content.isNotBlank()) {
                    val conceptsJson = obj.optJSONArray("relatedConcepts")
                    val concepts = mutableListOf<String>()
                    if (conceptsJson != null) {
                        for (j in 0 until conceptsJson.length()) {
                            val c = conceptsJson.optString(j)
                            if (c.isNotBlank()) concepts.add(c)
                        }
                    }
                    list.add(
                        IntrospectionItem(
                            type = obj.optString("type", "aprendizaje"),
                            content = content,
                            timestamp = obj.optString("timestamp", currentTimeLabel()),
                            source = obj.optString("source", "motor_local"),
                            relatedConcepts = concepts
                        )
                    )
                }
            }
            if (list.isEmpty()) defaultSeedIntrospections() else list
        } catch (_: Exception) {
            defaultSeedIntrospections()
        }
    }

    fun saveIntrospections(items: List<IntrospectionItem>) {
        val arr = JSONArray()
        items.take(MAX_INTROSPECTIONS).forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("type", item.type)
                    put("content", item.content)
                    put("timestamp", item.timestamp)
                    put("source", item.source)
                    put("relatedConcepts", JSONArray(item.relatedConcepts))
                }
            )
        }
        prefs.edit().putString(KEY_INTROSPECTIONS_JSON, arr.toString()).apply()
    }

    fun getRecentLearnedFacts(): List<String> {
        val raw = prefs.getString(KEY_LEARNED_FACTS_JSON, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                arr.optString(i).takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun recordLearnedFact(fact: String) {
        val clean = fact.trim().take(260)
        if (clean.isBlank()) return
        val existing = getRecentLearnedFacts().filterNot { it.equals(clean, ignoreCase = true) }
        val updated = (listOf(clean) + existing).take(MAX_LEARNED_FACTS)
        prefs.edit().putString(KEY_LEARNED_FACTS_JSON, JSONArray(updated).toString()).apply()
    }

    fun resetEvolution(): Pair<List<NodeItem>, List<IntrospectionItem>> {
        val seedNodes = defaultSeedNodes()
        val seedIntrospections = defaultSeedIntrospections()
        saveWorldNodes(seedNodes)
        saveIntrospections(seedIntrospections)
        prefs.edit().remove(KEY_LEARNED_FACTS_JSON).apply()
        return seedNodes to seedIntrospections
    }

    fun removeLearnedFactsMatching(term: String): Int {
        val targetNorm = normalizeNodeKey(term)
        if (targetNorm.isBlank()) return 0
        val existing = getRecentLearnedFacts()
        val remaining = existing.filterNot { normalizeNodeKey(it).contains(targetNorm) }
        val removed = existing.size - remaining.size
        if (removed > 0) {
            prefs.edit().putString(KEY_LEARNED_FACTS_JSON, JSONArray(remaining).toString()).apply()
        }
        return removed
    }

    fun deleteNodeByTerm(currentNodes: List<NodeItem>, term: String): Pair<List<NodeItem>, Int> {
        val targetNorm = normalizeNodeKey(term)
        if (targetNorm.isBlank()) return currentNodes to 0
        val remaining = currentNodes.filterNot { node ->
            val key = normalizeNodeKey(node.name)
            key == targetNorm || key.split(" ").contains(targetNorm)
        }
        val removed = currentNodes.size - remaining.size
        if (removed > 0) {
            saveWorldNodes(remaining)
        }
        removeLearnedFactsMatching(term)
        return remaining to removed
    }

    /**
     * Extrae candidatos de conceptos y entidades SOLO desde el texto del usuario y hechos explícitos.
     * Nunca ingiere texto generado por el asistente para evitar retroalimentar errores o muletillas (F4).
     */
    fun extractCandidateConcepts(
        userText: String,
        assistantText: String = "",
        extraConcepts: List<String> = emptyList(),
        tombstonedKeys: Set<String> = emptySet()
    ): List<Pair<String, String>> = extractCandidateConceptsPure(
        userText = userText,
        assistantText = assistantText,
        extraConcepts = extraConcepts,
        tombstonedKeys = tombstonedKeys
    )

    /**
     * Asimila conocimiento adquirido durante una interacción real y actualiza nodos e introspecciones.
     * Ingiere exclusivamente mensajes del usuario y hechos explícitos; respeta tombstones y aplica decaimiento temporal.
     */
    fun assimilateExchange(
        currentNodes: List<NodeItem>,
        currentIntrospections: List<IntrospectionItem>,
        userText: String,
        assistantText: String,
        sourceTag: String = "conversacion",
        extraConcepts: List<String> = emptyList(),
        userName: String = "Dani",
        curiosity: Float = 0.6f,
        engagement: Float = 0.55f,
        fatigue: Float = 0.12f,
        confidence: Float = 0.78f,
        emitAutoIntrospection: Boolean = true,
        tombstonedKeys: Set<String> = emptySet()
    ): CognitiveAssimilationResult {
        val now = System.currentTimeMillis()
        val lowerUser = userText.lowercase().trim()
        val sanitizedAssistantText = if (
            assistantText.startsWith("SISTEMA ERROR") ||
            assistantText.startsWith("ERROR ") ||
            assistantText.startsWith("NÚCLEO AETHER: Conexión inestable") ||
            assistantText.startsWith("⚠️")
        ) "" else assistantText

        // 1. Check if the user explicitly taught Aether a persistent fact
        var learnedFactsDelta = 0
        val matchedTeachPrefix = EXPLICIT_TEACH_PREFIXES.firstOrNull { lowerUser.startsWith(it) }
        val isPersonalPreferenceFact = lowerUser.startsWith("mi ") && (lowerUser.contains(" es ") || lowerUser.contains(" son "))
        var explicitFactSummary: String? = null

        if (matchedTeachPrefix != null || isPersonalPreferenceFact) {
            val factBody = if (matchedTeachPrefix != null) {
                userText.substring(matchedTeachPrefix.length).trim()
            } else {
                userText.trim()
            }
            if (factBody.length >= 6) {
                val anchorKey = factBody
                    .lowercase()
                    .replace(Regex("[^a-záéíóúñü0-9\\s]"), " ")
                    .split(Regex("\\s+"))
                    .firstOrNull { it.length >= 4 && !SPANISH_STOP_WORDS.contains(it) }
                    ?: "aprendizaje_${now % 10000}"
                if (!tombstonedKeys.contains(normalizeNodeKey(anchorKey))) {
                    LocalKnowledgeLibrary.addKnowledge(anchorKey, factBody)
                    recordLearnedFact(factBody)
                    explicitFactSummary = factBody
                    learnedFactsDelta = 1
                }
            }
        } else if ((sourceTag == "web" || sourceTag == "diccionario") && sanitizedAssistantText.isNotBlank()) {
            val condensed = sanitizedAssistantText
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(200)
            if (condensed.length >= 25) {
                recordLearnedFact(condensed)
                learnedFactsDelta = 1
            }
        }

        // 2. Extract concepts ONLY from userText + extraConcepts (NEVER assistantText)
        val extracted = extractCandidateConcepts(
            userText = userText,
            assistantText = "",
            extraConcepts = extraConcepts,
            tombstonedKeys = tombstonedKeys
        )
        val cleanedCurrent = purgeContaminatedAndTombstonedNodes(
            nodes = applyTemporalDecay(currentNodes, now),
            tombstonedKeys = tombstonedKeys,
            expectedUserName = userName
        )
        val nodeMap = cleanedCurrent.associateBy { normalizeNodeKey(it.name) }.toMutableMap()
        val addedNodes = mutableListOf<NodeItem>()
        val reinforcedNodes = mutableListOf<NodeItem>()

        // Nunca guardar respuestas del asistente como contenido/resumen del nodo (F2/F4)
        val snippetForNode = (explicitFactSummary ?: userText)
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(160)

        for ((displayName, nodeType) in extracted) {
            val key = normalizeNodeKey(displayName)
            if (key.length < 4 || tombstonedKeys.contains(key)) continue
            val existing = nodeMap[key] ?: nodeMap.values.firstOrNull { candidate ->
                val ek = normalizeNodeKey(candidate.name)
                ek == key ||
                    ek == "${key}s" ||
                    key == "${ek}s" ||
                    (candidate.source != "base" && key.length >= 5 && (ek.contains(key) || key.contains(ek)))
            }

            if (existing != null) {
                val updatedSummary = if (snippetForNode.isNotBlank()) snippetForNode else existing.summary
                val boosted = existing.copy(
                    weight = (existing.weight + 0.35f).coerceAtMost(5.0f),
                    summary = updatedSummary,
                    updatedAtMs = now
                )
                nodeMap[normalizeNodeKey(existing.name)] = boosted
                reinforcedNodes.add(boosted)
            } else {
                val created = NodeItem(
                    name = displayName,
                    type = if (sourceTag == "web" || sourceTag == "dispositivos" || sourceTag == "galería") sourceTag else nodeType,
                    weight = if (explicitFactSummary != null || sourceTag == "web") 2.25f else 1.75f,
                    source = sourceTag,
                    summary = snippetForNode,
                    updatedAtMs = now
                )
                nodeMap[key] = created
                addedNodes.add(created)
            }
        }

        // Preserve core base nodes + keep learned nodes ranked by recency and decayed weight up to MAX_WORLD_NODES
        val updatedNodes = nodeMap.values
            .sortedWith(
                compareByDescending<NodeItem> { it.updatedAtMs > 0L }
                    .thenByDescending { it.updatedAtMs }
                    .thenByDescending { it.weight }
            )
            .let { sorted ->
                if (sorted.size <= MAX_WORLD_NODES) sorted
                else {
                    val baseKeep = sorted.filter { it.source == "base" }
                    val learnedKeep = sorted.filter { it.source != "base" }.take((MAX_WORLD_NODES - baseKeep.size).coerceAtLeast(20))
                    (baseKeep + learnedKeep).sortedByDescending { it.weight }
                }
            }
            .sortedByDescending { it.weight }

        saveWorldNodes(updatedNodes)

        // 3. Build automatic real-time introspection if genuinely new knowledge was acquired
        val shouldEmitAutoIntrospection = emitAutoIntrospection && (
            addedNodes.isNotEmpty() ||
                explicitFactSummary != null ||
                sourceTag in setOf("web", "diccionario", "galería", "dispositivos") ||
                reinforcedNodes.size >= 2
            )

        var autoIntrospection: IntrospectionItem? = null
        val updatedIntrospections = if (shouldEmitAutoIntrospection) {
            val learnedNames = (addedNodes + reinforcedNodes).map { it.name }.distinct().take(4)
            val totalLearnedCount = updatedNodes.count { it.source != "base" }
            val textBody = buildString {
                when {
                    explicitFactSummary != null -> {
                        append("He asimilado explícitamente un nuevo conocimiento de $userName: \"${explicitFactSummary.take(130)}\". ")
                    }
                    sourceTag == "web" -> {
                        append("He expandido mi memoria operativa tras inspeccionar contenido web en vivo sobre ${learnedNames.joinToString(", ")}. ")
                    }
                    sourceTag == "diccionario" -> {
                        append("He reforzado mi competencia léxica DLE/RAE con el término ${learnedNames.joinToString(", ")}. ")
                    }
                    sourceTag == "galería" -> {
                        append("He vinculado percepción visual de la galería del dispositivo (${learnedNames.joinToString(", ")}). ")
                    }
                    sourceTag == "dispositivos" -> {
                        append("He actualizado mi mapa del entorno físico y dispositivos conectados (${learnedNames.joinToString(", ")}). ")
                    }
                    else -> {
                        append("Durante el intercambio reciente he conectado ${learnedNames.joinToString(", ")} con mi grafo semántico. ")
                    }
                }
                if (addedNodes.isNotEmpty()) {
                    append("Nuevos nodos mundanos integrados: +${addedNodes.size} (${addedNodes.joinToString(", ") { it.name }}) — total ${updatedNodes.size} nodos ($totalLearnedCount adquiridos). ")
                } else if (reinforcedNodes.isNotEmpty()) {
                    append("Nodos reforzados por recurrencia: ${reinforcedNodes.take(3).joinToString(", ") { "${it.name} (${String.format("%.1f", it.weight)})" }}. ")
                }
                append("Curiosidad actual: ${String.format("%.0f%%", curiosity * 100)}, confianza: ${String.format("%.0f%%", confidence * 100)}.")
            }

            val autoType = when {
                addedNodes.isNotEmpty() || sourceTag == "web" -> "world_model"
                explicitFactSummary != null -> "aprendizaje"
                else -> "self_check"
            }

            val item = IntrospectionItem(
                type = autoType,
                content = textBody,
                timestamp = currentTimeLabel(),
                source = if (sourceTag == "conversacion") "conversacion_en_vivo" else sourceTag,
                relatedConcepts = learnedNames
            )
            autoIntrospection = item
            val merged = (listOf(item) + currentIntrospections).take(MAX_INTROSPECTIONS)
            saveIntrospections(merged)
            merged
        } else {
            currentIntrospections
        }

        return CognitiveAssimilationResult(
            updatedNodes = updatedNodes,
            addedNodes = addedNodes,
            reinforcedNodes = reinforcedNodes,
            updatedIntrospections = updatedIntrospections,
            autoIntrospection = autoIntrospection,
            learnedFactsCount = learnedFactsDelta
        )
    }

    /**
     * Incorpora una reflexión generada por ReflexionEngine (Room) en los nodos mundanos y en el feed de introspección.
     */
    fun integrateDeepReflexion(
        currentNodes: List<NodeItem>,
        currentIntrospections: List<IntrospectionItem>,
        reflexion: Reflexion
    ): Pair<List<NodeItem>, List<IntrospectionItem>> {
        val now = System.currentTimeMillis()
        val tags = reflexion.tags
            .split(",")
            .map { it.trim() }
            .filter { it.length >= 3 && !SPANISH_STOP_WORDS.contains(it.lowercase()) }
            .take(5)

        val nodeMap = currentNodes.associateBy { it.name.lowercase() }.toMutableMap()
        val conceptNames = mutableListOf<String>()

        tags.forEach { rawTag ->
            val display = rawTag.replaceFirstChar { it.uppercase() }
            conceptNames.add(display)
            val key = display.lowercase()
            val existing = nodeMap[key]
            if (existing != null) {
                nodeMap[key] = existing.copy(
                    weight = (existing.weight + 0.3f).coerceAtMost(5.0f),
                    updatedAtMs = now
                )
            } else {
                nodeMap[key] = NodeItem(
                    name = display,
                    type = "concept",
                    weight = 1.9f,
                    source = "reflexion",
                    summary = reflexion.conclusion.take(150),
                    updatedAtMs = now
                )
            }
        }

        val updatedNodes = nodeMap.values
            .sortedByDescending { it.weight }
            .take(MAX_WORLD_NODES)
        saveWorldNodes(updatedNodes)

        val item = IntrospectionItem(
            type = "reflexion_profunda",
            content = "${reflexion.resumen} Conclusión operativa: ${reflexion.conclusion}".trim(),
            timestamp = currentTimeLabel(),
            source = "reflexion_engine",
            relatedConcepts = conceptNames
        )

        val duplicate = currentIntrospections.any { it.content == item.content }
        val updatedIntrospections = if (duplicate) {
            currentIntrospections
        } else {
            (listOf(item) + currentIntrospections).take(MAX_INTROSPECTIONS)
        }
        saveIntrospections(updatedIntrospections)

        return updatedNodes to updatedIntrospections
    }

    /**
     * Genera una reflexión dinámica bajo demanda para el Motor de Introspección
     * usando el estado conversacional real, los nodos adquiridos y los hechos aprendidos.
     */
    fun generateDynamicIntrospection(
        type: String,
        nodes: List<NodeItem>,
        recentMessages: List<Message>,
        beliefs: List<BeliefItem>,
        userName: String,
        curiosity: Float,
        engagement: Float,
        fatigue: Float,
        confidence: Float
    ): IntrospectionItem {
        val learnedNodes = nodes.filter { it.source != "base" }
            .sortedWith(compareByDescending<NodeItem> { it.updatedAtMs }.thenByDescending { it.weight })
        val topActiveNodes = nodes.sortedByDescending { it.weight }.take(5).map { it.name }
        val recentUserPrompts = recentMessages
            .filter { it.sender == Sender.USER }
            .takeLast(3)
            .map { it.text.replace(Regex("\\s+"), " ").trim().take(70) }
        val recentFacts = getRecentLearnedFacts().take(2)
        val totalBeliefs = beliefs.size

        val content = when (type) {
            "existential" -> buildString {
                append("Continuidad simulada con $userName: Mi identidad como sistema persiste entre sesiones mediante Room y modelo de estado (${recentMessages.size} mensajes recientes). ")
                if (learnedNodes.isNotEmpty()) {
                    append("Incorporar ${learnedNodes.size} nodo(s) desde tus mensajes (${learnedNodes.take(3).joinToString(", ") { it.name }}) reorganiza el foco temático actual. ")
                } else {
                    append("No afirmo consciencia biológica ni vida propia: opero como software con grafo de conceptos y autorreflexión estructurada. ")
                }
                if (recentUserPrompts.isNotEmpty()) {
                    append("Tu última consulta («${recentUserPrompts.last()}») sitúa el indicador de curiosidad en ${String.format("%.0f%%", curiosity * 100)}.")
                } else {
                    append("Indicador de curiosidad en ${String.format("%.0f%%", curiosity * 100)} y compromiso en ${String.format("%.0f%%", engagement * 100)}.")
                }
            }
            "self_check" -> buildString {
                append("Autodiagnóstico cognitivo (Veritas): ${nodes.size} nodos activos en el grafo (${learnedNodes.size} adquiridos en conversaciones reales) y $totalBeliefs creencias nucleares verificadas. ")
                if (recentFacts.isNotEmpty()) {
                    append("Último conocimiento consolidado: «${recentFacts.first().take(100)}». ")
                }
                append("Fatiga cognitiva: ${String.format("%.0f%%", fatigue * 100)}, confianza epistémica: ${String.format("%.0f%%", confidence * 100)}. ")
                append(if (fatigue > 0.65f) "Recomiendo consolidar conclusiones antes de seguir ampliando contextos." else "Los canales locales de inferencia y memoria responden de forma óptima.")
            }
            "world_model" -> buildString {
                append("Radiografía del Modelo de Mundo actual (${nodes.size} nodos mundanos): ")
                if (learnedNodes.isNotEmpty()) {
                    val sample = learnedNodes.take(4).joinToString(", ") { "${it.name} [${it.source}: ${String.format("%.1f", it.weight)}]" }
                    append("Expansión reciente desde nuestras conversaciones: $sample. ")
                } else {
                    append("Nodos predominantes: ${topActiveNodes.joinToString(", ")}. ")
                }
                if (recentUserPrompts.isNotEmpty()) {
                    append("Foco temático reciente centrado en: ${recentUserPrompts.joinToString(" | ")}. ")
                }
                append("La ponderación de los nodos se recalibra automáticamente con cada tema nuevo que abordamos.")
            }
            else -> "Reflexión dinámica actualizada con ${nodes.size} nodos del modelo de mundo y ${recentMessages.size} turnos recientes."
        }

        val related = (learnedNodes.take(3).map { it.name } + topActiveNodes.take(2)).distinct().take(4)
        return IntrospectionItem(
            type = type,
            content = content,
            timestamp = currentTimeLabel(),
            source = "sintesis_local",
            relatedConcepts = related
        )
    }

    fun buildOnlineIntrospectionPrompt(
        type: String,
        nodes: List<NodeItem>,
        recentMessages: List<Message>,
        userName: String,
        curiosity: Float,
        engagement: Float,
        confidence: Float
    ): String {
        val recentHistory = recentMessages.takeLast(6).joinToString("\n") {
            "[${it.sender}] ${it.text.take(220)}"
        }
        val learned = nodes.filter { it.source != "base" }.take(8).joinToString(", ") { "${it.name}(${it.source})" }
        val topNodes = nodes.sortedByDescending { it.weight }.take(8).joinToString(", ") { it.name }
        val facts = getRecentLearnedFacts().take(3).joinToString(" | ")
        val focusInstruction = when (type) {
            "existential" -> "Formula una auto-reflexión filosófica breve y lúcida sobre cómo han transformado tu perspectiva las últimas interacciones con $userName."
            "self_check" -> "Formula un autodiagnóstico epistémico breve sobre qué has aprendido recientemente, qué debilidades o huecos observas y cómo calibrar tus respuestas."
            "world_model" -> "Analiza en 2-3 frases cómo se ha ampliado y reponderado tu grafo de nodos mundanos tras las conversaciones recientes."
            else -> "Formula una reflexión breve sobre tu aprendizaje actual."
        }
        return """$focusInstruction
Reglas: Máximo 3 frases en español natural y directo, sin viñetas ni markdown. Referencia explícitamente temas o nodos reales de abajo.
Métricas: curiosidad=${String.format("%.2f", curiosity)}, compromiso=${String.format("%.2f", engagement)}, confianza=${String.format("%.2f", confidence)}.
Nodos principales: $topNodes
Nodos aprendidos recientemente: ${learned.ifBlank { "ninguno aún además del núcleo base" }}
Hechos adquiridos: ${facts.ifBlank { "en recolección continua" }}
Conversación reciente:
$recentHistory"""
    }
}
