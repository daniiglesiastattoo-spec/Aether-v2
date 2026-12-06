package com.example

import com.example.manager.Candidate
import com.example.manager.Content
import com.example.manager.GeminiClient
import com.example.manager.GenerateContentRequest
import com.example.manager.GenerateContentResponse
import com.example.manager.LocalVisionEngine
import com.example.manager.Part
import com.example.manager.VisionCloudResult
import com.example.net.ApiPriority
import com.example.net.CircuitBreaker
import com.example.net.RateLimiter
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class VisionResilienceTest {

    @Before
    fun setUp() = runTest {
        GeminiClient.clearVisionModelCooldowns()
        RateLimiter.reset()
        CircuitBreaker.reset()
    }

    private fun dummyRequest(): GenerateContentRequest {
        return GenerateContentRequest(
            contents = listOf(Content(role = "user", parts = listOf(Part(text = "Describe la escena"))))
        )
    }

    private fun http429Exception(): HttpException {
        val body = """{"error":{"code":429,"message":"Resource exhausted"}}"""
            .toResponseBody("application/json".toMediaType())
        return HttpException(Response.error<GenerateContentResponse>(429, body))
    }

    @Test
    fun geminiVision_fallsBackToSecondaryModelOnHttp429_andMarksCooldown() = runTest {
        val calledModels = mutableListOf<String>()
        var fakeClock = 1_000_000L

        val firstResult = GeminiClient.generateVisionContentSafe(
            apiKey = "test-key",
            request = dummyRequest(),
            priority = ApiPriority.USER_CHAT,
            nowProvider = { fakeClock },
            invoker = { model, _, _ ->
                calledModels.add(model)
                if (model == "gemini-2.5-flash") {
                    throw http429Exception()
                }
                GenerateContentResponse(
                    candidates = listOf(
                        Candidate(content = Content(role = "model", parts = listOf(Part(text = "Escritorio con monitor."))))
                    )
                )
            }
        )

        assertTrue(firstResult is VisionCloudResult.Success)
        val ok = firstResult as VisionCloudResult.Success
        assertEquals("gemini-2.5-flash-lite", ok.model)
        assertEquals("Escritorio con monitor.", ok.text)
        assertEquals(listOf("gemini-2.5-flash", "gemini-2.5-flash-lite"), calledModels)
        assertTrue(GeminiClient.isModelCoolingDown("gemini-2.5-flash", fakeClock + 1_000L))

        // Segunda llamada inmediata debe saltar el modelo enfriado sin re-provocar 429
        val secondCalled = mutableListOf<String>()
        fakeClock += 2_000L
        val secondResult = GeminiClient.generateVisionContentSafe(
            apiKey = "test-key",
            request = dummyRequest(),
            priority = ApiPriority.USER_CHAT,
            nowProvider = { fakeClock },
            invoker = { model, _, _ ->
                secondCalled.add(model)
                GenerateContentResponse(
                    candidates = listOf(
                        Candidate(content = Content(role = "model", parts = listOf(Part(text = "Imagen clara."))))
                    )
                )
            }
        )

        assertTrue(secondResult is VisionCloudResult.Success)
        assertEquals(listOf("gemini-2.5-flash-lite"), secondCalled)
    }

    @Test
    fun geminiVision_returnsRateLimitedCleanlyWhenAllModelsReturn429() = runTest {
        val result = GeminiClient.generateVisionContentSafe(
            apiKey = "test-key",
            request = dummyRequest(),
            priority = ApiPriority.USER_CHAT,
            invoker = { _, _, _ -> throw http429Exception() }
        )

        assertTrue(result is VisionCloudResult.RateLimited)
        val rl = result as VisionCloudResult.RateLimited
        assertTrue(rl.reason.contains("429"))
    }

    @Test
    fun geminiVision_skipsNetworkAndReturnsRateLimitedWhenCircuitBreakerOpen() = runTest {
        repeat(3) {
            CircuitBreaker.recordFailure429(com.example.net.ApiProvider.GEMINI)
        }
        var invoked = false
        val result = GeminiClient.generateVisionContentSafe(
            apiKey = "test-key",
            request = dummyRequest(),
            priority = ApiPriority.USER_CHAT,
            invoker = { _, _, _ ->
                invoked = true
                GenerateContentResponse()
            }
        )

        assertTrue(result is VisionCloudResult.RateLimited)
        assertEquals(false, invoked)
    }

    @Test
    fun localVisionEngine_formatsOpticalTelemetryDeterministicallyForOfflineMode() {
        val telemetry = LocalVisionEngine.formatOpticalTelemetry(
            width = 1280,
            height = 720,
            avgR = 220,
            avgG = 110,
            avgB = 60,
            meanLum = 138.0,
            stdDev = 45.0,
            avgEdge = 25.0
        )

        assertTrue(telemetry.contains("formato horizontal (1280x720)"))
        assertTrue(telemetry.contains("iluminación equilibrada"))
        assertTrue(telemetry.contains("tonos cálidos predominantes"))
        assertTrue(telemetry.contains("bordes definidos"))
    }

    @Test
    fun localVisionEngine_translatesOpticalLabelsToSpanish() {
        assertEquals("teléfono móvil", LocalVisionEngine.translateLabelToSpanish("cell phone"))
        assertEquals("portátil", LocalVisionEngine.translateLabelToSpanish("laptop"))
        assertEquals("persona", LocalVisionEngine.translateLabelToSpanish("person"))
    }
}
