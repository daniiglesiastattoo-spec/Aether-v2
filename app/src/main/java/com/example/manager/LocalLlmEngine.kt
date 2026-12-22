package com.example.manager

import android.content.Context
import android.util.Log
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import com.google.mediapipe.tasks.genai.llminference.PromptTemplates
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

data class LocalGenerationConfig(
    val temperature: Float = 0.62f,
    val topK: Int = 36,
    val topP: Float = 0.88f,
    /**
     * Nota: MediaPipe tasks-genai:0.10.27 no expone repeat/frequency/presence penalty nativo
     * en LlmInferenceSessionOptions. Este valor guía el filtro determinista post-generación
     * contra bloques numerados repetidos y eco literal entre turnos.
     */
    val repetitionPenalty: Float = 1.15f,
    val maxRagFragments: Int = 3,
    val ragMaxSimilarity: Double = 0.55
)

object LocalLlmEngine {
    enum class State {
        NOT_DOWNLOADED, DOWNLOADING, READY, LOADED, FAILED
    }

    private const val MIN_VALID_MODEL_BYTES = 150_000_000L
    private const val MAX_SUPPORTED_TOP_K = 40

    val state = MutableStateFlow(State.NOT_DOWNLOADED)
    private var llmInference: LlmInference? = null
    private val engineLock = Any()

    private val INTERNAL_CONTROL_TAG_REGEX = Regex(
        "^\\s*\\[(?:PERFIL OBLIGATORIO[^\\]]*|HORA REAL|RELOJ Y CONTEXTO[^\\]]*|IDENTIDAD[^\\]]*|REGLAS ACTIVAS|REGLAS DERIVADAS[^\\]]*|AJUSTE APROBADO|AJUSTE DE PROMPT[^\\]]*|MODELO DE MUNDO[^\\]]*|VERITAS|TELEMETR[IÍ]A[^\\]]*|ESTILO|DIRECTRICES[^\\]]*|ADJUNTO VISUAL[^\\]]*|CONTEXTO LOCAL[^\\]]*)\\].*$",
        RegexOption.IGNORE_CASE
    )

    private val INLINE_CONTROL_TAG_REGEX = Regex(
        "\\[(?:PERFIL OBLIGATORIO[^\\]]*|HORA REAL|RELOJ Y CONTEXTO[^\\]]*|IDENTIDAD[^\\]]*|REGLAS ACTIVAS|REGLAS DERIVADAS[^\\]]*|AJUSTE APROBADO|AJUSTE DE PROMPT[^\\]]*|MODELO DE MUNDO[^\\]]*|VERITAS|TELEMETR[IÍ]A[^\\]]*|ESTILO|DIRECTRICES[^\\]]*)\\]\\s*",
        RegexOption.IGNORE_CASE
    )

    private val NUMBERED_ITEM_REGEX = Regex("^\\s*(\\d+)[.)]\\s+(.+)$")

    fun getModelFile(context: Context): File {
        return File(context.filesDir, "models/${ModelDownloadState.MODEL_FILENAME}")
    }

    fun isModelComplete(context: Context): Boolean {
        val f = getModelFile(context)
        return f.exists() && f.length() > MIN_VALID_MODEL_BYTES
    }

    fun checkModelState(context: Context) {
        synchronized(engineLock) {
            if (llmInference != null && isModelComplete(context)) {
                state.value = State.LOADED
            } else if (isModelComplete(context)) {
                state.value = State.READY
            } else {
                state.value = State.NOT_DOWNLOADED
            }
        }
    }

    fun load(context: Context): Boolean {
        synchronized(engineLock) {
            if (state.value == State.LOADED && llmInference != null) return true
            val modelFile = getModelFile(context)
            if (!isModelComplete(context)) {
                state.value = State.NOT_DOWNLOADED
                return false
            }

            val tokenBudgets = listOf(2048, 1024, 512)
            for (maxTokens in tokenBudgets) {
                try {
                    val options = LlmInference.LlmInferenceOptions.builder()
                        .setModelPath(modelFile.absolutePath)
                        .setMaxTokens(maxTokens)
                        .setMaxTopK(MAX_SUPPORTED_TOP_K)
                        .build()

                    llmInference = LlmInference.createFromOptions(context, options)
                    state.value = State.LOADED
                    Log.i("LocalLlmEngine", "Loaded local Gemma model (${modelFile.name}) with maxTokens=$maxTokens, maxTopK=$MAX_SUPPORTED_TOP_K")
                    return true
                } catch (e: OutOfMemoryError) {
                    Log.e("LocalLlmEngine", "OOM loading local model with maxTokens=$maxTokens", e)
                    llmInference = null
                } catch (e: Exception) {
                    Log.w("LocalLlmEngine", "Failed loading local model with maxTokens=$maxTokens: ${e.message}")
                    llmInference = null
                }
            }

            state.value = State.FAILED
            return false
        }
    }

    fun unload() {
        synchronized(engineLock) {
            try {
                llmInference?.close()
            } catch (e: Exception) {
                Log.e("LocalLlmEngine", "Error closing engine", e)
            }
            llmInference = null
            if (state.value == State.LOADED || state.value == State.FAILED) {
                state.value = State.READY
            }
        }
    }

    fun generateResponse(prompt: String): Result<String> {
        return generateResponse(
            prompt = prompt,
            config = LocalGenerationConfig(),
            userLabel = null,
            previousAssistantReply = null
        )
    }

    fun generateResponse(
        prompt: String,
        config: LocalGenerationConfig,
        userLabel: String? = null,
        previousAssistantReply: String? = null
    ): Result<String> {
        synchronized(engineLock) {
            val engine = llmInference ?: return Result.failure(Exception("Engine not loaded"))
            return runGenerationWithSession(
                engine = engine,
                formattedPrompt = prompt,
                useRawTurnTemplates = prompt.contains("<start_of_turn>"),
                config = config,
                userLabel = userLabel,
                previousAssistantReply = previousAssistantReply
            )
        }
    }

    fun generateResponse(
        structuredPrompt: LocalDialoguePrompt,
        config: LocalGenerationConfig = LocalGenerationConfig(),
        userLabel: String? = null,
        previousAssistantReply: String? = null
    ): Result<String> {
        synchronized(engineLock) {
            val engine = llmInference ?: return Result.failure(Exception("Engine not loaded"))
            return runGenerationWithSession(
                engine = engine,
                formattedPrompt = structuredPrompt.rawPromptText,
                useRawTurnTemplates = true,
                config = config,
                userLabel = userLabel,
                previousAssistantReply = previousAssistantReply
            )
        }
    }

    private fun runGenerationWithSession(
        engine: LlmInference,
        formattedPrompt: String,
        useRawTurnTemplates: Boolean,
        config: LocalGenerationConfig,
        userLabel: String?,
        previousAssistantReply: String?
    ): Result<String> {
        val safeTopK = config.topK.coerceIn(1, MAX_SUPPORTED_TOP_K)
        val safeTopP = config.topP.coerceIn(0.1f, 1.0f)
        val safeTemp = config.temperature.coerceIn(0.0f, 1.3f)

        val raw = try {
            val sessionBuilder = LlmInferenceSession.LlmInferenceSessionOptions.builder()
                .setTemperature(safeTemp)
                .setTopK(safeTopK)
                .setTopP(safeTopP)
            if (useRawTurnTemplates) {
                // Evita envolver <start_of_turn>system dentro de <start_of_turn>user.
                sessionBuilder.setPromptTemplates(
                    PromptTemplates.builder()
                        .setSystemPrefix("")
                        .setSystemSuffix("")
                        .setUserPrefix("")
                        .setUserSuffix("")
                        .setModelPrefix("")
                        .setModelSuffix("")
                        .build()
                )
            }
            val session = LlmInferenceSession.createFromOptions(engine, sessionBuilder.build())
            try {
                session.addQueryChunk(formattedPrompt)
                session.generateResponse()
            } finally {
                runCatching { session.close() }
            }
        } catch (sessionErr: Exception) {
            Log.w("LocalLlmEngine", "LlmInferenceSession fallback to direct generateResponse: ${sessionErr.message}")
            try {
                engine.generateResponse(formattedPrompt)
            } catch (e: Exception) {
                return Result.failure(e)
            }
        }

        val cleaned = cleanGeneratedResponse(
            raw = raw,
            userLabel = userLabel,
            previousAssistantReply = previousAssistantReply,
            repetitionPenalty = config.repetitionPenalty
        )
        return if (cleaned.isBlank()) {
            Result.failure(Exception("Empty local model response"))
        } else {
            Result.success(cleaned)
        }
    }

    fun cleanGeneratedResponse(
        raw: String,
        userLabel: String? = null,
        previousAssistantReply: String? = null,
        repetitionPenalty: Float = 1.15f
    ): String {
        var cleaned = raw
            .replace("<end_of_turn>", "")
            .replace("<start_of_turn>system", "")
            .replace("<start_of_turn>model", "")
            .replace("<start_of_turn>user", "")
            .replace("<start_of_turn>", "")
            .replace("<eos>", "")
            .replace("<bos>", "")
            .trim()
            .replace(Regex("^(?:Aether|AETHER|Model|Respuesta|Asistente|Sistema|System)\\s*:\\s*", RegexOption.IGNORE_CASE), "")
            .trim()

        // 1. Cortar turnos alucinados siguientes
        val stopLabels = mutableListOf("Usuario", "User", "Tú", "Tu", "Humano", "System", "Sistema")
        if (!userLabel.isNullOrBlank()) {
            stopLabels.add(Regex.escape(userLabel.trim()))
        }
        val nextTurnPattern = Regex("\\n\\s*(?:${stopLabels.joinToString("|")})\\s*:", RegexOption.IGNORE_CASE)
        val hallucinatedTurn = nextTurnPattern.find(cleaned)
        if (hallucinatedTurn != null) {
            cleaned = cleaned.substring(0, hallucinatedTurn.range.first).trim()
        }

        // 2. Eliminar bloques o etiquetas de control internas que nunca deben ser visibles
        cleaned = stripInternalControlTags(cleaned)

        // 3. Deduplicación anti-repetición de bloques numerados, líneas y eco literal previo
        if (repetitionPenalty > 1.0f) {
            cleaned = deduplicateRepeatedBlocksAndEcho(cleaned, previousAssistantReply)
        }

        // 4. Evitar corchetes de control abiertos al final si el modelo se cortó
        cleaned = trimDanglingControlFragment(cleaned)

        return cleaned.trim()
    }

    fun stripInternalControlTags(text: String): String {
        val outputLines = mutableListOf<String>()
        var skippingRuleBullets = false

        for (line in text.lines()) {
            val trimmed = line.trim()
            if (trimmed.matches(Regex("^\\[(?:REGLAS ACTIVAS|REGLAS DERIVADAS[^\\]]*)\\].*$", RegexOption.IGNORE_CASE))) {
                skippingRuleBullets = true
                continue
            }
            if (INTERNAL_CONTROL_TAG_REGEX.matches(trimmed)) {
                skippingRuleBullets = false
                continue
            }
            if (skippingRuleBullets) {
                if (trimmed.startsWith("- ") || trimmed.startsWith("• ") || trimmed.isBlank()) {
                    continue
                }
                skippingRuleBullets = false
            }
            val strippedInline = INLINE_CONTROL_TAG_REGEX.replace(line, "").trimEnd()
            outputLines.add(strippedInline)
        }

        return outputLines.joinToString("\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    private fun deduplicateRepeatedBlocksAndEcho(text: String, previousAssistantReply: String?): String {
        val prevNormalizedBlocks = previousAssistantReply
            ?.split(Regex("\\n+"))
            ?.map { normalizeForComparison(it) }
            ?.filter { it.length >= 24 }
            ?.toSet()
            .orEmpty()

        val seenNormalized = mutableSetOf<String>()
        val seenNumberedKeys = mutableListOf<Set<String>>()
        val keptLines = mutableListOf<String>()
        val dedupedWithoutEchoCheck = mutableListOf<String>()
        val nonEchoLines = mutableListOf<String>()

        for (rawLine in text.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isBlank()) {
                if (keptLines.isNotEmpty() && keptLines.last().isNotBlank()) {
                    keptLines.add("")
                }
                if (dedupedWithoutEchoCheck.isNotEmpty() && dedupedWithoutEchoCheck.last().isNotBlank()) {
                    dedupedWithoutEchoCheck.add("")
                }
                continue
            }

            val numberedMatch = NUMBERED_ITEM_REGEX.matchEntire(trimmed)
            if (numberedMatch != null) {
                val body = numberedMatch.groupValues[2].trim()
                val bodyNorm = normalizeForComparison(body)
                val bodyTokens = tokenizeSignificant(bodyNorm)
                val isDuplicateNumbered = bodyNorm in seenNormalized ||
                    seenNumberedKeys.any { existing -> jaccardSimilarity(existing, bodyTokens) >= 0.72 }
                if (isDuplicateNumbered) continue

                seenNormalized.add(bodyNorm)
                if (bodyTokens.isNotEmpty()) seenNumberedKeys.add(bodyTokens)
                dedupedWithoutEchoCheck.add(rawLine.trimEnd())
                val isPrevEcho = bodyNorm.length >= 24 && bodyNorm in prevNormalizedBlocks
                if (!isPrevEcho) {
                    nonEchoLines.add(rawLine.trimEnd())
                    keptLines.add(rawLine.trimEnd())
                }
                continue
            }

            val norm = normalizeForComparison(trimmed)
            val tokens = tokenizeSignificant(norm)
            val isDuplicateLine = norm.length >= 18 && (
                norm in seenNormalized ||
                    (tokens.size >= 4 && seenNumberedKeys.any { jaccardSimilarity(it, tokens) >= 0.80 })
                )
            if (isDuplicateLine) continue

            seenNormalized.add(norm)
            if (tokens.size >= 4) seenNumberedKeys.add(tokens)
            dedupedWithoutEchoCheck.add(rawLine.trimEnd())

            val isEchoFromPrevious = norm.length >= 24 && norm in prevNormalizedBlocks
            if (isEchoFromPrevious) {
                continue
            }
            nonEchoLines.add(rawLine.trimEnd())
            keptLines.add(rawLine.trimEnd())
        }

        val resultLines = if (nonEchoLines.isNotEmpty()) keptLines else dedupedWithoutEchoCheck
        val dedupedSentences = deduplicateSentencesWithinLines(
            resultLines.joinToString("\n").replace(Regex("\\n{3,}"), "\n\n").trim(),
            previousAssistantReply
        )
        return dedupedSentences
    }

    private fun deduplicateSentencesWithinLines(text: String, previousAssistantReply: String?): String {
        val prevSentences = previousAssistantReply
            ?.split(Regex("(?<=[.!?])\\s+"))
            ?.map { normalizeForComparison(it) }
            ?.filter { it.length >= 28 }
            ?.toSet()
            .orEmpty()

        val seen = mutableSetOf<String>()
        val resultParagraphs = mutableListOf<String>()

        for (para in text.split("\n")) {
            val trimmed = para.trim()
            if (trimmed.isBlank()) {
                if (resultParagraphs.isNotEmpty() && resultParagraphs.last().isNotBlank()) {
                    resultParagraphs.add("")
                }
                continue
            }
            val sentences = trimmed.split(Regex("(?<=[.!?])\\s+"))
            if (sentences.size <= 1) {
                val n = normalizeForComparison(trimmed)
                if (n.length >= 24 && n in seen) continue
                if (n.length >= 24) seen.add(n)
                resultParagraphs.add(trimmed)
                continue
            }
            val kept = mutableListOf<String>()
            for (s in sentences) {
                val st = s.trim()
                if (st.isBlank()) continue
                val n = normalizeForComparison(st)
                if (n.length >= 20 && n in seen) continue
                if (n.length >= 28 && n in prevSentences && sentences.size > 1) continue
                if (n.length >= 20) seen.add(n)
                kept.add(st)
            }
            if (kept.isNotEmpty()) {
                resultParagraphs.add(kept.joinToString(" "))
            }
        }
        return resultParagraphs.joinToString("\n").trim().ifBlank { text }
    }

    private fun trimDanglingControlFragment(text: String): String {
        var result = text.trim()
        val lastOpenBracket = result.lastIndexOf('[')
        val lastCloseBracket = result.lastIndexOf(']')
        if (lastOpenBracket > lastCloseBracket && lastOpenBracket > result.length - 48) {
            val candidate = result.substring(0, lastOpenBracket).trim()
            if (candidate.isNotBlank()) {
                result = candidate
            }
        }
        return result.trimEnd(',', ';', ':').let { trimmed ->
            if (trimmed.length < result.length && trimmed.isNotBlank()) "$trimmed." else result
        }
    }

    private fun normalizeForComparison(text: String): String {
        return text.lowercase()
            .replace("á", "a").replace("é", "e").replace("í", "i").replace("ó", "o").replace("ú", "u")
            .replace(Regex("[^a-z0-9ñ\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun tokenizeSignificant(normalized: String): Set<String> {
        return normalized.split(" ")
            .filter { it.length >= 4 }
            .toSet()
    }

    private fun jaccardSimilarity(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val intersection = a.count { it in b }.toDouble()
        val union = (a.size + b.size - intersection).coerceAtLeast(1.0)
        return intersection / union
    }
}
