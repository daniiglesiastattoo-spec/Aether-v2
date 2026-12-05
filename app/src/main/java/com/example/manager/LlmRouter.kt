package com.example.manager

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import com.example.net.ApiPriority
import com.example.net.ApiProvider
import com.example.net.CircuitBreaker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

enum class LlmMode {
    AUTO, LOCAL_ONLY, CLOUD_ONLY
}

object LlmRouter {
    val currentMode = MutableStateFlow(LlmMode.AUTO)
    val activeEngine = MutableStateFlow("ONLINE")

    fun setMode(mode: LlmMode) {
        currentMode.value = mode
    }

    private fun getBatteryPercentage(context: Context): Int {
        val batteryStatus: Intent? = IntentFilter(Intent.ACTION_BATTERY_CHANGED).let { ifilter ->
            context.registerReceiver(null, ifilter)
        }
        val level: Int = batteryStatus?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale: Int = batteryStatus?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level != -1 && scale != -1) {
            (level * 100 / scale.toFloat()).toInt()
        } else {
            100
        }
    }

    fun buildLocalDialoguePrompt(
        prompt: String,
        systemInstruction: String,
        conversationHistory: List<Pair<String, String>> = emptyList(),
        userLabel: String = "Usuario"
    ): String {
        val sb = StringBuilder()
        sb.append(systemInstruction.trim()).append("\n\n")

        if (conversationHistory.isNotEmpty()) {
            sb.append("Conversación reciente:\n")
            conversationHistory.takeLast(8).forEach { (role, text) ->
                val speaker = if (role == "user") userLabel else "Aether"
                sb.append("$speaker: ${text.replace("\n", " ").take(280).trim()}\n")
            }
            sb.append("\n")
        }

        sb.append("$userLabel: ${prompt.trim()}\nAether:")
        return sb.toString()
    }

    suspend fun routeAndGenerate(
        context: Context,
        prompt: String,
        systemInstruction: String,
        priority: ApiPriority,
        apiKey: String,
        conversationHistory: List<Pair<String, String>> = emptyList(),
        userLabel: String = "Usuario"
    ): Result<String> {
        val mode = currentMode.value
        val batteryPct = getBatteryPercentage(context)

        val canUseCloud = mode == LlmMode.AUTO || mode == LlmMode.CLOUD_ONLY
        val canUseLocal = mode == LlmMode.AUTO || mode == LlmMode.LOCAL_ONLY

        val shouldTryCloudFirst = canUseCloud && (
            mode == LlmMode.CLOUD_ONLY ||
                (batteryPct >= 15 && CircuitBreaker.isAvailable(ApiProvider.GEMINI))
            )

        if (shouldTryCloudFirst && canUseCloud) {
            activeEngine.value = "CLOUD (Gemini)"
            val contents = mutableListOf<Content>()
            conversationHistory.takeLast(8).forEach { (role, text) ->
                val geminiRole = if (role == "user") "user" else "model"
                contents.add(Content(role = geminiRole, parts = listOf(Part(text = text))))
            }
            if (conversationHistory.isEmpty() || conversationHistory.last().second != prompt) {
                contents.add(Content(role = "user", parts = listOf(Part(text = prompt))))
            }

            val request = GenerateContentRequest(
                systemInstruction = Content(parts = listOf(Part(text = systemInstruction))),
                contents = contents
            )
            val result = GeminiClient.generateContentSafe(apiKey, request, priority)
            if (result.isSuccess) {
                return result
            }
            if (mode == LlmMode.CLOUD_ONLY) {
                return result
            }
        }

        if (canUseLocal) {
            return withContext(Dispatchers.IO) {
                activeEngine.value = "LOCAL (Gemma)"
                if (LocalLlmEngine.state.value != LocalLlmEngine.State.LOADED) {
                    val loaded = LocalLlmEngine.load(context)
                    if (!loaded) {
                        return@withContext Result.failure(Exception("Modelo local no descargado o fallo de memoria (OOM)"))
                    }
                }
                val fullPrompt = buildLocalDialoguePrompt(
                    prompt = prompt,
                    systemInstruction = systemInstruction,
                    conversationHistory = conversationHistory,
                    userLabel = userLabel
                )
                LocalLlmEngine.generateResponse(fullPrompt)
            }
        }

        return Result.failure(Exception("Sin ruta viable"))
    }
}
