package com.example

import com.example.manager.InMemoryYouTubeApiKeyStore
import com.example.manager.InMemoryYouTubeCacheStore
import com.example.manager.MediaContentType
import com.example.manager.MediaControlOutcome
import com.example.manager.MediaPlaybackCommand
import com.example.manager.MediaPlaybackController
import com.example.manager.MediaPlaybackIntentParser
import com.example.manager.OkHttpYouTubeSearchTransport
import com.example.manager.YouTubeApiCandidate
import com.example.manager.YouTubeFallbackReason
import com.example.manager.YouTubeIntentParser
import com.example.manager.YouTubeLaunchOutcome
import com.example.manager.YouTubePlatform
import com.example.manager.YouTubeReceiptFormatter
import com.example.manager.YouTubeResolutionMethod
import com.example.manager.YouTubeResolver
import com.example.manager.YouTubeScorer
import com.example.manager.YouTubeSearchTransport
import com.example.manager.YouTubeTransportResponse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubePlayManagerTest {

    // --- 1. Parser determinista ---

    @Test
    fun parser_bohemianRhapsodyEnYouTube_extractsSongAndYouTube() {
        val intent = YouTubeIntentParser.parse("pon Bohemian Rhapsody de Queen en YouTube")
        assertNotNull(intent)
        assertEquals(YouTubePlatform.YOUTUBE, intent!!.platform)
        assertEquals("Bohemian Rhapsody de Queen", intent.query)
        assertEquals(MediaContentType.CANCION, intent.contentType)
    }

    @Test
    fun parser_tortillaDePatatasVideo_extractsVideoAndQuery() {
        val intent = YouTubeIntentParser.parse("reproduce el vídeo de cómo hacer tortilla de patatas")
        assertNotNull(intent)
        assertEquals(YouTubePlatform.YOUTUBE, intent!!.platform)
        assertEquals("cómo hacer tortilla de patatas", intent.query)
        assertEquals(MediaContentType.VIDEO, intent.contentType)
    }

    @Test
    fun parser_estopaEnYouTubeMusic_extractsYouTubeMusicAndSong() {
        val intent = YouTubeIntentParser.parse("ponme música de Estopa en YouTube Music")
        assertNotNull(intent)
        assertEquals(YouTubePlatform.YOUTUBE_MUSIC, intent!!.platform)
        assertEquals("Estopa", intent.query)
        assertEquals(MediaContentType.CANCION, intent.contentType)
    }

    @Test
    fun parser_abreYouTube_returnsNullToPreserveOpenAppFlow() {
        assertNull(YouTubeIntentParser.parse("abre YouTube"))
        assertNull(YouTubeIntentParser.parse("abre YouTube Music"))
        assertNull(YouTubeIntentParser.parse("abrir youtube por favor"))
    }

    @Test
    fun parser_quieroEscucharAndVariants_workDeterministically() {
        val intent = YouTubeIntentParser.parse("quiero escuchar Entre Dos Aguas")
        assertNotNull(intent)
        assertEquals(YouTubePlatform.YOUTUBE, intent!!.platform)
        assertEquals("Entre Dos Aguas", intent.query)
        assertEquals(MediaContentType.CANCION, intent.contentType)

        val videoIntent = YouTubeIntentParser.parse("pon el vídeo de eclipse solar 2026")
        assertNotNull(videoIntent)
        assertEquals(MediaContentType.VIDEO, videoIntent!!.contentType)
        assertEquals("eclipse solar 2026", videoIntent.query)
    }

    @Test
    fun parser_doesNotHijackAlarmsOrOtherPlatforms() {
        assertNull(YouTubeIntentParser.parse("pon una alarma a las 7"))
        assertNull(YouTubeIntentParser.parse("pon Bohemian Rhapsody en Spotify"))
    }

    // --- 2. Scoring y umbrales (< 0.4 rechazado) ---

    @Test
    fun scorer_prefersOfficialVevoOrTopic_whenOverlapIsReliable() {
        val candidates = listOf(
            YouTubeApiCandidate(
                videoId = "cover123",
                title = "Bohemian Rhapsody - Queen (Cover acústico)",
                channelTitle = "Canal Fan"
            ),
            YouTubeApiCandidate(
                videoId = "fJ9rUzIMcZQ",
                title = "Queen – Bohemian Rhapsody (Official Video Remastered)",
                channelTitle = "Queen Official"
            )
        )
        val best = YouTubeScorer.selectBest("Bohemian Rhapsody de Queen", candidates)
        assertNotNull(best)
        assertEquals("fJ9rUzIMcZQ", best!!.candidate.videoId)
        assertTrue(best.tokenOverlap >= 0.4)
        assertTrue(best.bonus > 0.0)
    }

    @Test
    fun scorer_rejectsLowOverlapBelowThresholdEvenWithOfficialBonus() {
        val candidates = listOf(
            YouTubeApiCandidate(
                videoId = "bad999",
                title = "Official Music Video 2026 Mix",
                channelTitle = "RandomVEVO"
            ),
            YouTubeApiCandidate(
                videoId = "topic888",
                title = "Noticias de economía",
                channelTitle = "Canal - Topic"
            )
        )
        val best = YouTubeScorer.selectBest("Bohemian Rhapsody de Queen", candidates)
        assertNull(best)
    }

    @Test
    fun transport_parsesYouTubeApiJsonAndDecodesHtmlEntities() {
        val sampleJson = """
            {
              "items": [
                {
                  "id": { "videoId": "abc123XYZ" },
                  "snippet": {
                    "title": "Queen &amp; Bohemian Rhapsody &#39;Official&#39;",
                    "channelTitle": "Queen Official"
                  }
                }
              ]
            }
        """.trimIndent()
        val parsed = OkHttpYouTubeSearchTransport.parseSearchJson(sampleJson)
        assertEquals(1, parsed.size)
        assertEquals("abc123XYZ", parsed[0].videoId)
        assertEquals("Queen & Bohemian Rhapsody 'Official'", parsed[0].title)
    }

    // --- 3. Resolver: API -> Cache 7 días -> Fallbacks (403 quotaExceeded, sin key, baja confianza) ---

    @Test
    fun resolver_usesApiThenSevenDayCacheAndRespectsExpiration() = runBlocking {
        var nowMs = 1_000_000_000L
        var apiCalls = 0
        val cache = InMemoryYouTubeCacheStore()
        val keyStore = InMemoryYouTubeApiKeyStore("AIzaFakeTestKeyForUnitTestingOnly123")
        val transport = object : YouTubeSearchTransport {
            override suspend fun searchVideos(
                query: String,
                contentType: MediaContentType,
                apiKey: String
            ): YouTubeTransportResponse {
                apiCalls++
                return YouTubeTransportResponse.Success(
                    listOf(
                        YouTubeApiCandidate(
                            videoId = "fJ9rUzIMcZQ",
                            title = "Queen - Bohemian Rhapsody (Official Video)",
                            channelTitle = "Queen Official"
                        )
                    )
                )
            }
        }
        val resolver = YouTubeResolver(
            apiKeyProvider = { keyStore.readApiKey() },
            cacheStore = cache,
            transport = transport,
            clockMs = { nowMs }
        )
        val intent = YouTubeIntentParser.parse("pon Bohemian Rhapsody de Queen en YouTube")!!

        // 1ª llamada: API
        val first = resolver.resolve(intent, allowNetwork = true)
        assertEquals(YouTubeResolutionMethod.API, first.method)
        assertEquals("fJ9rUzIMcZQ", first.videoId)
        assertEquals("https://www.youtube.com/watch?v=fJ9rUzIMcZQ", first.targetUrl)
        assertEquals(1, apiCalls)

        // 2ª llamada dentro de 7 días: Caché (ahorra cuota)
        nowMs += 3L * 24L * 60L * 60L * 1000L
        val second = resolver.resolve(intent, allowNetwork = true)
        assertEquals(YouTubeResolutionMethod.CACHE, second.method)
        assertEquals("fJ9rUzIMcZQ", second.videoId)
        assertEquals(1, apiCalls)

        // 3ª llamada tras >7 días: re-consulta API
        nowMs += 5L * 24L * 60L * 60L * 1000L
        val third = resolver.resolve(intent, allowNetwork = true)
        assertEquals(YouTubeResolutionMethod.API, third.method)
        assertEquals(2, apiCalls)
    }

    @Test
    fun resolver_fallbackOnMissingApiKey_returnsHonestSearchResult() = runBlocking {
        var transportCalled = false
        val resolver = YouTubeResolver(
            apiKeyProvider = { null },
            cacheStore = InMemoryYouTubeCacheStore(),
            transport = object : YouTubeSearchTransport {
                override suspend fun searchVideos(query: String, contentType: MediaContentType, apiKey: String): YouTubeTransportResponse {
                    transportCalled = true
                    return YouTubeTransportResponse.Success(emptyList())
                }
            }
        )
        val intent = YouTubeIntentParser.parse("ponme música de Estopa en YouTube Music")!!
        val res = resolver.resolve(intent, allowNetwork = true)

        assertFalse(transportCalled)
        assertEquals(YouTubeResolutionMethod.SEARCH, res.method)
        assertEquals(YouTubeFallbackReason.NO_API_KEY, res.fallbackReason)
        assertNull(res.videoId)
        assertTrue(res.targetUrl.startsWith("https://music.youtube.com/search?q="))

        val reply = YouTubeReceiptFormatter.formatUserReply(
            receiptCode = "OP-100-1",
            resolution = res,
            launchOutcome = YouTubeLaunchOutcome(true, "LANZADO", res.targetUrl, YouTubePlatform.YOUTUBE_MUSIC.packageName)
        )
        assertTrue(reply.contains("No he podido elegir un vídeo con fiabilidad; te abro los resultados de «Estopa»"))
        assertFalse(reply.contains("REPRODUCIENDO", ignoreCase = true))
    }

    @Test
    fun resolver_fallbackOn403QuotaExceeded_returnsHonestSearchResultAndReceipt() = runBlocking {
        val resolver = YouTubeResolver(
            apiKeyProvider = { "AIzaFakeKey" },
            cacheStore = InMemoryYouTubeCacheStore(),
            transport = object : YouTubeSearchTransport {
                override suspend fun searchVideos(
                    query: String,
                    contentType: MediaContentType,
                    apiKey: String
                ): YouTubeTransportResponse {
                    return YouTubeTransportResponse.Error(
                        httpCode = 403,
                        isQuotaExceeded = true,
                        cause = "HTTP 403 quotaExceeded"
                    )
                }
            }
        )
        val intent = YouTubeIntentParser.parse("reproduce el vídeo de cómo hacer tortilla de patatas")!!
        val res = resolver.resolve(intent, allowNetwork = true)

        assertEquals(YouTubeResolutionMethod.SEARCH, res.method)
        assertEquals(YouTubeFallbackReason.QUOTA_EXCEEDED, res.fallbackReason)
        assertTrue(res.detailNote.contains("403"))
        assertTrue(res.targetUrl.contains("results?search_query="))

        val outcome = YouTubeLaunchOutcome(true, "LANZADO", res.targetUrl, YouTubePlatform.YOUTUBE.packageName)
        val detail = YouTubeReceiptFormatter.formatReceiptDetail("OP-200-2", res, outcome)
        val reply = YouTubeReceiptFormatter.formatUserReply("OP-200-2", res, outcome)

        assertTrue(detail.contains("Método: busqueda"))
        assertTrue(detail.contains("Estado: LANZADO"))
        assertTrue(reply.contains("No he podido elegir un vídeo con fiabilidad; te abro los resultados de «cómo hacer tortilla de patatas»"))
        assertFalse(reply.contains("REPRODUCIENDO", ignoreCase = true))
    }

    @Test
    fun formatter_launchedVideo_includesTitleAndChannelNeverClaimsReproduciendo() = runBlocking {
        val resolver = YouTubeResolver(
            apiKeyProvider = { "AIzaFakeKey" },
            cacheStore = InMemoryYouTubeCacheStore(),
            transport = object : YouTubeSearchTransport {
                override suspend fun searchVideos(query: String, contentType: MediaContentType, apiKey: String): YouTubeTransportResponse {
                    return YouTubeTransportResponse.Success(
                        listOf(YouTubeApiCandidate("dQw4w9WgXcQ", "Bohemian Rhapsody", "Queen Official"))
                    )
                }
            }
        )
        val intent = YouTubeIntentParser.parse("pon Bohemian Rhapsody de Queen en YouTube")!!
        val res = resolver.resolve(intent, allowNetwork = true)
        val outcome = YouTubeLaunchOutcome(true, "LANZADO", res.targetUrl, YouTubePlatform.YOUTUBE.packageName)

        val reply = YouTubeReceiptFormatter.formatUserReply("OP-300-3", res, outcome)
        val detail = YouTubeReceiptFormatter.formatReceiptDetail("OP-300-3", res, outcome)

        assertTrue(reply.contains("He lanzado «Bohemian Rhapsody» de «Queen Official» en YouTube"))
        assertFalse(reply.contains("REPRODUCIENDO", ignoreCase = true))
        assertTrue(detail.contains("OP-ID: OP-300-3"))
        assertTrue(detail.contains("Método: api"))
        assertTrue(detail.contains("Estado: LANZADO"))
    }

    // --- 4. Fase 2: Control multimedia determinista ---

    @Test
    fun mediaParser_parsesPauseResumeNextPreviousAndIgnoresConversationalText() {
        assertEquals(MediaPlaybackCommand.PAUSE, MediaPlaybackIntentParser.parse("pausa"))
        assertEquals(MediaPlaybackCommand.PAUSE, MediaPlaybackIntentParser.parse("pausa la música por favor"))
        assertEquals(MediaPlaybackCommand.RESUME, MediaPlaybackIntentParser.parse("continúa"))
        assertEquals(MediaPlaybackCommand.RESUME, MediaPlaybackIntentParser.parse("continua"))
        assertEquals(MediaPlaybackCommand.NEXT, MediaPlaybackIntentParser.parse("siguiente"))
        assertEquals(MediaPlaybackCommand.NEXT, MediaPlaybackIntentParser.parse("siguiente canción"))
        assertEquals(MediaPlaybackCommand.PREVIOUS, MediaPlaybackIntentParser.parse("anterior"))
        assertEquals(MediaPlaybackCommand.PREVIOUS, MediaPlaybackIntentParser.parse("canción anterior"))

        assertNull(MediaPlaybackIntentParser.parse("¿Cuál es el siguiente paso?"))
        assertNull(MediaPlaybackIntentParser.parse("pausa la tele"))
    }

    @Test
    fun mediaController_formatsHonestReceiptAndReply() {
        val outcome = MediaControlOutcome(ok = true, status = "LANZADO", command = MediaPlaybackCommand.NEXT)
        val detail = MediaPlaybackController.formatReceiptDetail("OP-400-4", outcome)
        val reply = MediaPlaybackController.formatUserReply("OP-400-4", outcome)

        assertTrue(detail.contains("OP-ID: OP-400-4"))
        assertTrue(detail.contains("AudioManager.dispatchMediaKeyEvent"))
        assertTrue(detail.contains("Estado: LANZADO"))
        assertTrue(reply.contains("siguiente"))
        assertFalse(reply.contains("REPRODUCIENDO", ignoreCase = true))
    }
}
