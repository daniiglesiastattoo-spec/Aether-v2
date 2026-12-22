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

data class LocalDialogueMessage(
    val role: String,
    val content: String
)

data class LocalDialoguePrompt(
    val systemInstruction: String,
    val messages: List<LocalDialogueMessage>,
    val rawPromptText: String
)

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

    fun buildStructuredLocalPrompt(
        prompt: String,
        systemInstruction: String,
        conversationHistory: List<Pair<String, String>> = emptyList(),
        userLabel: String = "Usuario"
    ): LocalDialoguePrompt {
        val cleanSystem = systemInstruction
            .replace("<start_of_turn>", "")
            .replace("<end_of_turn>", "")
            .trim()
        val cleanUserPrompt = prompt
            .replace("<start_of_turn>", "")
            .replace("<end_of_turn>", "")
            .trim()

        val messages = mutableListOf<LocalDialogueMessage>()
        if (cleanSystem.isNotBlank()) {
            messages.add(LocalDialogueMessage(role = "system", content = cleanSystem))
        }

        conversationHistory.takeLast(8).forEach { (role, text) ->
            val normalizedRole = if (role == "user") "user" else "model"
            val sanitized = LocalLlmEngine.stripInternalControlTags(
                text.replace("<start_of_turn>", "").replace("<end_of_turn>", "")
            ).replace("\n", " ").take(280).trim()
            if (sanitized.isNotBlank()) {
                messages.add(LocalDialogueMessage(role = normalizedRole, content = sanitized))
            }
        }

        messages.add(LocalDialogueMessage(role = "user", content = cleanUserPrompt))

        val sb = StringBuilder()
        messages.forEach { msg ->
            when (msg.role) {
                "system" -> {
                    sb.append("<start_of_turn>system\n")
                    sb.append(msg.content)
                    sb.append("\n<end_of_turn>\n")
                }
                "user" -> {
                    sb.append("<start_of_turn>user\n")
                    sb.append(msg.content)
                    sb.append("\n<end_of_turn>\n")
                }
                else -> {
                    sb.append("<start_of_turn>model\n")
                    sb.append(msg.content)
                    sb.append("\n<end_of_turn>\n")
                }
            }
        }
        sb.append("<start_of_turn>model\n")

        return LocalDialoguePrompt(
            systemInstruction = cleanSystem,
            messages = messages,
            rawPromptText = sb.toString()
        )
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
                val sanitized = LocalLlmEngine.stripInternalControlTags(text)
                    .replace("\n", " ")
                    .take(280)
                    .trim()
                if (sanitized.isNotBlank()) {
                    val speaker = if (role == "user") userLabel else "Aether"
                    sb.append("$speaker: $sanitized\n")
                }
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
        userLabel: String = "Usuario",
        localConfig: LocalGenerationConfig = LocalGenerationConfig()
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
                val sanitized = if (geminiRole == "model") LocalLlmEngine.stripInternalControlTags(text) else text
                if (sanitized.isNotBlank()) {
                    contents.add(Content(role = geminiRole, parts = listOf(Part(text = sanitized))))
                }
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
                val structuredPrompt = buildStructuredLocalPrompt(
                    prompt = prompt,
                    systemInstruction = systemInstruction,
                    conversationHistory = conversationHistory,
                    userLabel = userLabel
                )
                val previousAssistantReply = conversationHistory.lastOrNull { it.first != "user" }?.second
                LocalLlmEngine.generateResponse(
                    structuredPrompt = structuredPrompt,
                    config = localConfig,
                    userLabel = userLabel,
                    previousAssistantReply = previousAssistantReply
                )
            }
        }

        return Result.failure(Exception("Sin ruta viable"))
    }
}
