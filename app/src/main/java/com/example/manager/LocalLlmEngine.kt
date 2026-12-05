package com.example.manager

import android.content.Context
import android.util.Log
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

object LocalLlmEngine {
    enum class State {
        NOT_DOWNLOADED, DOWNLOADING, READY, LOADED, FAILED
    }

    private const val MIN_VALID_MODEL_BYTES = 150_000_000L

    val state = MutableStateFlow(State.NOT_DOWNLOADED)
    private var llmInference: LlmInference? = null
    private val engineLock = Any()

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
                        .build()

                    llmInference = LlmInference.createFromOptions(context, options)
                    state.value = State.LOADED
                    Log.i("LocalLlmEngine", "Loaded local Gemma model (${modelFile.name}) with maxTokens=$maxTokens")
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
        synchronized(engineLock) {
            val engine = llmInference ?: return Result.failure(Exception("Engine not loaded"))
            return try {
                val raw = engine.generateResponse(prompt)
                val cleaned = cleanGeneratedResponse(raw)
                if (cleaned.isBlank()) {
                    Result.failure(Exception("Empty local model response"))
                } else {
                    Result.success(cleaned)
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    fun cleanGeneratedResponse(raw: String, userLabel: String? = null): String {
        var cleaned = raw
            .replace("<end_of_turn>", "")
            .replace("<start_of_turn>model", "")
            .replace("<start_of_turn>user", "")
            .replace("<start_of_turn>", "")
            .replace("<eos>", "")
            .trim()
            .replace(Regex("^(?:Aether|AETHER|Model|Respuesta|Asistente)\\s*:\\s*", RegexOption.IGNORE_CASE), "")
            .trim()

        val stopLabels = mutableListOf("Usuario", "User", "Tú", "Tu", "Humano")
        if (!userLabel.isNullOrBlank()) {
            stopLabels.add(Regex.escape(userLabel.trim()))
        }
        val nextTurnPattern = Regex("\\n\\s*(?:${stopLabels.joinToString("|")})\\s*:", RegexOption.IGNORE_CASE)
        val hallucinatedTurn = nextTurnPattern.find(cleaned)
        if (hallucinatedTurn != null) {
            cleaned = cleaned.substring(0, hallucinatedTurn.range.first).trim()
        }

        return cleaned
    }
}
