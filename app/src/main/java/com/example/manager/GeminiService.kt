package com.example.manager

import com.squareup.moshi.Json
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class GenerateContentRequest(
    val contents: List<Content>,
    @field:Json(name = "system_instruction")
    val systemInstruction: Content? = null,
    val tools: List<Tool>? = null,
    val generationConfig: GenerationConfig? = null
)

data class GenerationConfig(
    val temperature: Double? = null,
    val topP: Double? = null,
    val topK: Int? = null,
    @field:Json(name = "stop_sequences")
    val stopSequences: List<String>? = null
)

data class Tool(
    @field:Json(name = "google_search")
    val googleSearch: GoogleSearch? = null,
    @field:Json(name = "googleSearch")
    val googleSearchCamel: GoogleSearch? = null
)

class GoogleSearch

data class Content(
    val parts: List<Part>,
    val role: String? = null
)

data class Part(
    val text: String? = null,
    @field:Json(name = "inline_data")
    val inlineData: Blob? = null
)

data class Blob(
    @field:Json(name = "mime_type")
    val mimeType: String,
    val data: String
)

data class GenerateContentResponse(
    val candidates: List<Candidate>? = emptyList()
)

data class Candidate(
    val content: Content? = null
)

interface GeminiApiService {
    @POST("v1beta/models/gemini-2.5-flash:generateContent")
    suspend fun generateContent(
        @Query("key") apiKey: String,
        @Body request: GenerateContentRequest
    ): GenerateContentResponse

    @POST("v1beta/models/{model}:generateContent")
    suspend fun generateContentForModel(
        @Path("model") model: String,
        @Query("key") apiKey: String,
        @Body request: GenerateContentRequest
    ): GenerateContentResponse
}

object RetrofitClient {
    private const val BASE_URL = "https://generativelanguage.googleapis.com/"

    private val okHttpClient = OkHttpClient.Builder()
        .addInterceptor(
            okhttp3.logging.HttpLoggingInterceptor().apply {
                // Evita volcar imágenes Base64 de varios MB o query keys a Logcat
                level = okhttp3.logging.HttpLoggingInterceptor.Level.NONE
            }
        )
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .build()

    val service: GeminiApiService by lazy {
        val moshi = Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()

        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(GeminiApiService::class.java)
    }
}

sealed class VisionCloudResult {
    data class Success(val text: String, val model: String) : VisionCloudResult()
    data class RateLimited(val reason: String, val retryAfterMs: Long = 0L) : VisionCloudResult()
    data class Unavailable(val reason: String, val httpCode: Int? = null) : VisionCloudResult()
}

object GeminiClient {
    val VISION_FALLBACK_MODELS = listOf(
        "gemini-2.5-flash",
        "gemini-2.5-flash-lite",
        "gemini-2.0-flash"
    )

    private val modelCooldownUntilMs = ConcurrentHashMap<String, Long>()

    fun clearVisionModelCooldowns() {
        modelCooldownUntilMs.clear()
    }

    fun isModelCoolingDown(model: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val until = modelCooldownUntilMs[model] ?: return false
        if (nowMs >= until) {
            modelCooldownUntilMs.remove(model)
            return false
        }
        return true
    }

    internal fun markModelCooldown(model: String, cooldownMs: Long, nowMs: Long = System.currentTimeMillis()) {
        modelCooldownUntilMs[model] = nowMs + cooldownMs.coerceAtLeast(15_000L)
    }

    private fun extractHttpCode(e: Throwable): Int? {
        if (e is HttpException) return e.code()
        val msg = e.message ?: return null
        return when {
            msg.contains("429") || msg.contains("RESOURCE_EXHAUSTED", ignoreCase = true) -> 429
            msg.contains("503") || msg.contains("UNAVAILABLE", ignoreCase = true) -> 503
            else -> null
        }
    }

    private fun extractRetryAfterMs(e: Throwable): Long? {
        val httpEx = e as? HttpException ?: return null
        val header = httpEx.response()?.headers()?.get("Retry-After")?.trim() ?: return null
        val secs = header.toLongOrNull() ?: return null
        return if (secs > 0) secs * 1000L else null
    }

    suspend fun generateContentSafe(
        apiKey: String,
        request: GenerateContentRequest,
        priority: com.example.net.ApiPriority
    ): Result<String> {
        return com.example.net.RetryPolicy.executeWithRetry(
            provider = com.example.net.ApiProvider.GEMINI,
            priority = priority
        ) {
            val response = RetrofitClient.service.generateContent(apiKey, request)
            response.candidates?.firstOrNull()?.content?.parts?.firstOrNull()?.text
                ?: throw Exception("Respuesta vacía o formato inválido de Gemini")
        }
    }

    /**
     * Ejecuta inferencia visual contra Gemini con protección anti-429:
     * - Verifica CircuitBreaker y RateLimiter sin bloquear indefinidamente.
     * - Rota entre modelos multimodales (gemini-2.5-flash -> gemini-2.5-flash-lite -> gemini-2.0-flash)
     *   cuando uno responde HTTP 429 o 503, manteniendo cooldown individual por modelo.
     */
    suspend fun generateVisionContentSafe(
        apiKey: String,
        request: GenerateContentRequest,
        priority: com.example.net.ApiPriority = com.example.net.ApiPriority.USER_CHAT,
        models: List<String> = VISION_FALLBACK_MODELS,
        nowProvider: () -> Long = { System.currentTimeMillis() },
        invoker: suspend (model: String, key: String, req: GenerateContentRequest) -> GenerateContentResponse =
            { model, key, req -> RetrofitClient.service.generateContentForModel(model, key, req) }
    ): VisionCloudResult {
        if (!com.example.net.CircuitBreaker.isAvailable(com.example.net.ApiProvider.GEMINI)) {
            return VisionCloudResult.RateLimited("Circuit breaker abierto temporalmente tras varios HTTP 429")
        }

        val now = nowProvider()
        val candidateModels = models.filterNot { isModelCoolingDown(it, now) }
            .ifEmpty {
                // Todos en enfriamiento: devolver RateLimited directamente sin machacar la API
                val minWait = models.mapNotNull { modelCooldownUntilMs[it] }
                    .minOfOrNull { (it - now).coerceAtLeast(0L) } ?: 30_000L
                return VisionCloudResult.RateLimited(
                    reason = "Todos los modelos visuales están en espera por cuota HTTP 429",
                    retryAfterMs = minWait
                )
            }

        var saw429 = false
        var maxRetryAfterMs = 0L
        var lastError: Throwable? = null

        for (model in candidateModels) {
            var tokenAcquired = com.example.net.RateLimiter.acquire(com.example.net.ApiProvider.GEMINI, priority)
            if (!tokenAcquired && priority == com.example.net.ApiPriority.USER_CHAT) {
                // Esperar breve ventana (hasta 2.5s) para suavizar ráfagas sin congelar la UI
                for (waitStep in 1..2) {
                    kotlinx.coroutines.delay(1100L)
                    if (com.example.net.RateLimiter.acquire(com.example.net.ApiProvider.GEMINI, priority)) {
                        tokenAcquired = true
                        break
                    }
                }
            }
            if (!tokenAcquired) {
                return VisionCloudResult.RateLimited("Rate limiter local activo para evitar HTTP 429")
            }

            try {
                val response = invoker(model, apiKey, request)
                val text = response.candidates?.firstOrNull()?.content?.parts
                    ?.mapNotNull { it.text?.takeIf { t -> t.isNotBlank() } }
                    ?.joinToString("\n")
                    ?.trim()
                if (!text.isNullOrBlank()) {
                    com.example.net.CircuitBreaker.recordSuccess(com.example.net.ApiProvider.GEMINI)
                    modelCooldownUntilMs.remove(model)
                    return VisionCloudResult.Success(text = text, model = model)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                lastError = e
                val code = extractHttpCode(e)
                if (code == 429) {
                    saw429 = true
                    val retryMs = extractRetryAfterMs(e) ?: 90_000L
                    maxRetryAfterMs = maxOf(maxRetryAfterMs, retryMs)
                    markModelCooldown(model, retryMs, nowProvider())
                    continue
                } else if (code == 503) {
                    markModelCooldown(model, 30_000L, nowProvider())
                    continue
                } else {
                    return VisionCloudResult.Unavailable(
                        reason = e.message ?: "Error de enlace con Gemini Vision",
                        httpCode = code
                    )
                }
            }
        }

        return if (saw429) {
            com.example.net.CircuitBreaker.recordFailure429(com.example.net.ApiProvider.GEMINI)
            VisionCloudResult.RateLimited(
                reason = "HTTP 429 en modelos visuales (${candidateModels.joinToString(", ")})",
                retryAfterMs = maxRetryAfterMs
            )
        } else {
            VisionCloudResult.Unavailable(
                reason = lastError?.message ?: "Respuesta vacía de Gemini Vision"
            )
        }
    }
}
