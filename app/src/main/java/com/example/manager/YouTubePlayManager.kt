package com.example.manager

import com.example.db.YouTubeCacheDao
import com.example.evolution.StrictJsonObjectParser
import com.example.model.YouTubeCacheEntity
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.text.Normalizer
import java.util.concurrent.TimeUnit

enum class YouTubePlatform(
    val wireValue: String,
    val displayName: String,
    val packageName: String
) {
    YOUTUBE(
        wireValue = "youtube",
        displayName = "YouTube",
        packageName = "com.google.android.youtube"
    ),
    YOUTUBE_MUSIC(
        wireValue = "youtube_music",
        displayName = "YouTube Music",
        packageName = "com.google.android.apps.youtube.music"
    )
}

enum class MediaContentType(val wireValue: String) {
    CANCION("canción"),
    VIDEO("vídeo")
}

data class YouTubePlayIntent(
    val platform: YouTubePlatform,
    val query: String,
    val contentType: MediaContentType
)

data class YouTubeApiCandidate(
    val videoId: String,
    val title: String,
    val channelTitle: String
)

data class YouTubeScoredCandidate(
    val candidate: YouTubeApiCandidate,
    val tokenOverlap: Double,
    val bonus: Double,
    val totalScore: Double
)

enum class YouTubeResolutionMethod(val wireValue: String) {
    API("api"),
    CACHE("cache"),
    SEARCH("busqueda")
}

enum class YouTubeFallbackReason {
    NONE,
    NO_API_KEY,
    NO_NETWORK,
    QUOTA_EXCEEDED,
    LOW_CONFIDENCE,
    API_ERROR
}

data class YouTubeResolutionResult(
    val intent: YouTubePlayIntent,
    val method: YouTubeResolutionMethod,
    val fallbackReason: YouTubeFallbackReason,
    val videoId: String?,
    val title: String?,
    val channelTitle: String?,
    val targetUrl: String,
    val score: Double = 0.0,
    val detailNote: String = ""
)

sealed class YouTubeTransportResponse {
    data class Success(val candidates: List<YouTubeApiCandidate>) : YouTubeTransportResponse()
    data class Error(
        val httpCode: Int,
        val isQuotaExceeded: Boolean,
        val cause: String
    ) : YouTubeTransportResponse()
}

interface YouTubeSearchTransport {
    suspend fun searchVideos(
        query: String,
        contentType: MediaContentType,
        apiKey: String
    ): YouTubeTransportResponse
}

interface YouTubeCacheStore {
    suspend fun getValid(cacheKey: String, nowMs: Long): YouTubeCacheEntity?
    suspend fun put(entry: YouTubeCacheEntity)
}

class RoomYouTubeCacheStore(
    private val dao: YouTubeCacheDao,
    private val ttlMs: Long = YouTubeResolver.CACHE_TTL_MS
) : YouTubeCacheStore {
    override suspend fun getValid(cacheKey: String, nowMs: Long): YouTubeCacheEntity? {
        val entry = dao.getByKey(cacheKey) ?: return null
        return if (nowMs - entry.cachedAtMs <= ttlMs) entry else null
    }

    override suspend fun put(entry: YouTubeCacheEntity) {
        dao.upsert(entry)
    }
}

class InMemoryYouTubeCacheStore(
    private val ttlMs: Long = YouTubeResolver.CACHE_TTL_MS
) : YouTubeCacheStore {
    private val entries = mutableMapOf<String, YouTubeCacheEntity>()

    override suspend fun getValid(cacheKey: String, nowMs: Long): YouTubeCacheEntity? {
        val entry = entries[cacheKey] ?: return null
        return if (nowMs - entry.cachedAtMs <= ttlMs) entry else null
    }

    override suspend fun put(entry: YouTubeCacheEntity) {
        entries[entry.cacheKey] = entry
    }

    fun size(): Int = entries.size
}

object YouTubeIntentParser {

    private val NON_YOUTUBE_OPEN_REGEX = Regex(
        "(?i)^\\s*(?:por\\s+favor,?\\s*)?(?:abre|abrir|inicia|iniciar|ejecuta|ejecutar|lanza|lanzar|entra\\s+en|entra\\s+a)\\b.*"
    )

    private val NON_MEDIA_SYSTEM_OBJECT_REGEX = Regex(
        "(?i)^(?:una?\\s+)?(?:alarma|temporizador|cron[oó]metro|aviso|recordatorio|modo\\s+avi[oó]n|bluetooth|wifi|wi-fi|linterna|brillo|volumen)\\b"
    )

    private val OTHER_PLATFORM_REGEX = Regex(
        "(?i)\\s+(?:en|por)\\s+(?:spotify|apple\\s+music|tidal|amazon\\s+music|deezer|twitch|netflix|prime\\s+video|tv|la\\s+tele|la\\s+tv)[.?!]*$"
    )

    private val TRAILING_YT_MUSIC_REGEX = Regex(
        "(?i)\\s+(?:en|por)\\s+(?:youtube\\s+music|yt\\s+music)(?:\\s+por\\s+favor)?[.?!]*$"
    )

    private val TRAILING_YT_REGEX = Regex(
        "(?i)\\s+(?:en|por)\\s+(?:youtube|yt)(?:\\s+por\\s+favor)?[.?!]*$"
    )

    private val PREFIX_RULES: List<Pair<Regex, MediaContentType?>> = listOf(
        Regex("(?i)^(?:por\\s+favor,?\\s*)?(?:ponme|pon|reproduce|quiero\\s+ver)\\s+(?:el\\s+)?v[ií]deo(?:clip)?\\s+(?:de\\s+|sobre\\s+)?(.+)$") to MediaContentType.VIDEO,
        Regex("(?i)^(?:por\\s+favor,?\\s*)?(?:ponme|pon|reproduce|quiero\\s+escuchar)\\s+(?:la\\s+)?m[uú]sica\\s+(?:de\\s+)?(.+)$") to MediaContentType.CANCION,
        Regex("(?i)^(?:por\\s+favor,?\\s*)?(?:ponme|pon|reproduce|quiero\\s+escuchar)\\s+(?:la\\s+)?canci[oó]n\\s+(?:de\\s+|titulada\\s+)?(.+)$") to MediaContentType.CANCION,
        Regex("(?i)^(?:por\\s+favor,?\\s*)?(?:ponme|pon|reproduce|quiero\\s+escuchar)\\s+(?:el\\s+)?tema\\s+(?:de\\s+)?(.+)$") to MediaContentType.CANCION,
        Regex("(?i)^(?:por\\s+favor,?\\s*)?quiero\\s+escuchar\\s+(.+)$") to MediaContentType.CANCION,
        Regex("(?i)^(?:por\\s+favor,?\\s*)?ponme\\s+(.+)$") to null,
        Regex("(?i)^(?:por\\s+favor,?\\s*)?pon\\s+(.+)$") to null,
        Regex("(?i)^(?:por\\s+favor,?\\s*)?reproduce\\s+(.+)$") to null
    )

    private val VIDEO_HINT_REGEX = Regex(
        "(?i)\\b(video|v[ií]deo|videoclip|tutorial|c[oó]mo\\s+hacer|como\\s+hacer|receta|documental|tr[aá]iler|trailer|gameplay|resumen|entrevista|podcast|charla|directo|episodio|cap[ií]tulo)\\b"
    )

    fun parse(rawInput: String): YouTubePlayIntent? {
        val trimmed = rawInput.trim().replace(Regex("\\s+"), " ")
        if (trimmed.isBlank()) return null

        // Preservar "abre YouTube", "abre YouTube Music", etc.
        if (NON_YOUTUBE_OPEN_REGEX.containsMatchIn(trimmed)) return null

        // No secuestrar explícitamente otras plataformas o dispositivos locales
        if (OTHER_PLATFORM_REGEX.containsMatchIn(trimmed)) return null
        if (trimmed.lowercase().contains("reproduce en la ")) return null

        var matchedBody: String? = null
        var forcedType: MediaContentType? = null

        for ((regex, hintType) in PREFIX_RULES) {
            val match = regex.find(trimmed)
            if (match != null) {
                matchedBody = match.groupValues[1].trim()
                forcedType = hintType
                break
            }
        }

        if (matchedBody.isNullOrBlank()) return null

        var platform = YouTubePlatform.YOUTUBE
        var queryPart = matchedBody

        when {
            TRAILING_YT_MUSIC_REGEX.containsMatchIn(queryPart) -> {
                platform = YouTubePlatform.YOUTUBE_MUSIC
                queryPart = TRAILING_YT_MUSIC_REGEX.replace(queryPart, "")
            }
            TRAILING_YT_REGEX.containsMatchIn(queryPart) -> {
                platform = YouTubePlatform.YOUTUBE
                queryPart = TRAILING_YT_REGEX.replace(queryPart, "")
            }
            else -> {
                queryPart = queryPart.replace(Regex("(?i)\\s+por\\s+favor[.?!]*$"), "")
            }
        }

        val cleanedQuery = queryPart
            .trim()
            .trim('"', '\'', '«', '»', '.', '!', '?')
            .trim()

        if (cleanedQuery.isBlank()) return null
        val lowerCleaned = cleanedQuery.lowercase()
        if (lowerCleaned == "youtube" || lowerCleaned == "youtube music") return null
        if (NON_MEDIA_SYSTEM_OBJECT_REGEX.containsMatchIn(lowerCleaned)) return null

        val inferredType = when {
            forcedType != null -> forcedType
            VIDEO_HINT_REGEX.containsMatchIn(cleanedQuery) -> MediaContentType.VIDEO
            platform == YouTubePlatform.YOUTUBE_MUSIC -> MediaContentType.CANCION
            else -> MediaContentType.CANCION
        }

        return YouTubePlayIntent(
            platform = platform,
            query = cleanedQuery,
            contentType = inferredType
        )
    }
}

object YouTubeScorer {

    const val MIN_RELIABLE_OVERLAP: Double = 0.4

    private val SPANISH_STOPWORDS = setOf(
        "de", "del", "la", "el", "los", "las", "un", "una", "unos", "unas",
        "y", "e", "o", "en", "por", "para", "con", "a", "al"
    )

    fun normalizeText(input: String): String {
        val decomposed = Normalizer.normalize(input.trim().lowercase(), Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[^a-z0-9\\s-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun tokenizeQuery(query: String): Set<String> {
        val rawTokens = normalizeText(query)
            .split(" ")
            .map { it.trim('-') }
            .filter { it.isNotBlank() }
        val significant = rawTokens.filter { it !in SPANISH_STOPWORDS }.toSet()
        return significant.ifEmpty { rawTokens.toSet() }
    }

    fun tokenizeCandidate(title: String, channelTitle: String): Set<String> {
        return normalizeText("$title $channelTitle")
            .split(" ")
            .map { it.trim('-') }
            .filter { it.isNotBlank() }
            .toSet()
    }

    fun scoreCandidate(query: String, candidate: YouTubeApiCandidate): YouTubeScoredCandidate {
        val queryTokens = tokenizeQuery(query)
        val candidateTokens = tokenizeCandidate(candidate.title, candidate.channelTitle)
        val overlap = if (queryTokens.isEmpty()) {
            0.0
        } else {
            val hits = queryTokens.count { qTok ->
                candidateTokens.any { cTok -> cTok == qTok || (qTok.length >= 4 && cTok.contains(qTok)) }
            }
            hits.toDouble() / queryTokens.size.toDouble()
        }

        val normTitle = normalizeText(candidate.title)
        val normChannel = normalizeText(candidate.channelTitle)
        var bonus = 0.0
        if (normTitle.contains("official") || normTitle.contains("oficial") ||
            normChannel.contains("official") || normChannel.contains("oficial")
        ) {
            bonus += 0.12
        }
        if (normChannel.contains("vevo") || normTitle.contains("vevo")) {
            bonus += 0.12
        }
        if (normChannel.endsWith("- topic") || normChannel.endsWith("topic")) {
            bonus += 0.12
        }

        return YouTubeScoredCandidate(
            candidate = candidate,
            tokenOverlap = overlap,
            bonus = bonus,
            totalScore = overlap + bonus
        )
    }

    fun selectBest(
        query: String,
        candidates: List<YouTubeApiCandidate>,
        minOverlapThreshold: Double = MIN_RELIABLE_OVERLAP
    ): YouTubeScoredCandidate? {
        if (candidates.isEmpty()) return null
        val scored = candidates
            .filter { it.videoId.isNotBlank() && it.title.isNotBlank() }
            .map { scoreCandidate(query, it) }
            .filter { it.tokenOverlap >= minOverlapThreshold }
        return scored.maxWithOrNull(
            compareBy<YouTubeScoredCandidate> { it.totalScore }.thenBy { it.tokenOverlap }
        )
    }
}

class OkHttpYouTubeSearchTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()
) : YouTubeSearchTransport {

    override suspend fun searchVideos(
        query: String,
        contentType: MediaContentType,
        apiKey: String
    ): YouTubeTransportResponse {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return YouTubeTransportResponse.Error(400, false, "Falta API key de YouTube")
        }

        val urlBuilder = "https://www.googleapis.com/youtube/v3/search".toHttpUrl().newBuilder()
            .addQueryParameter("part", "snippet")
            .addQueryParameter("type", "video")
            .addQueryParameter("maxResults", "5")
            .addQueryParameter("regionCode", "ES")
            .addQueryParameter("relevanceLanguage", "es")
            .addQueryParameter("q", query)
            .addQueryParameter("key", cleanKey)

        if (contentType == MediaContentType.CANCION) {
            urlBuilder.addQueryParameter("videoCategoryId", "10")
        }

        val request = Request.Builder()
            .url(urlBuilder.build())
            .get()
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val isQuota = response.code == 403 && (
                        rawBody.contains("quotaExceeded", ignoreCase = true) ||
                            rawBody.contains("dailyLimitExceeded", ignoreCase = true) ||
                            rawBody.contains("quota", ignoreCase = true)
                        )
                    val safeCause = when {
                        isQuota -> "HTTP 403 quotaExceeded"
                        response.code == 403 -> "HTTP 403 acceso denegado en YouTube Data API"
                        response.code == 400 -> "HTTP 400 API key o parámetro inválido"
                        else -> "HTTP ${response.code} en YouTube Data API"
                    }
                    return YouTubeTransportResponse.Error(
                        httpCode = response.code,
                        isQuotaExceeded = isQuota || response.code == 403,
                        cause = safeCause
                    )
                }
                val candidates = parseSearchJson(rawBody)
                YouTubeTransportResponse.Success(candidates)
            }
        } catch (e: Exception) {
            // Nunca incluir query string con ?key= en mensajes de error
            val safeMessage = e.message
                ?.replace(cleanKey, "[REDACTED]")
                ?: e.javaClass.simpleName
            YouTubeTransportResponse.Error(
                httpCode = -1,
                isQuotaExceeded = false,
                cause = "Error de red: $safeMessage"
            )
        }
    }

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun parseSearchJson(rawJson: String): List<YouTubeApiCandidate> {
            val root = StrictJsonObjectParser.parseObject(rawJson)
            val items = root["items"] as? List<Any?> ?: return emptyList()
            return items.mapNotNull { entry ->
                val item = entry as? Map<String, Any?> ?: return@mapNotNull null
                val idObj = item["id"] as? Map<String, Any?> ?: return@mapNotNull null
                val snippet = item["snippet"] as? Map<String, Any?> ?: return@mapNotNull null
                val videoId = (idObj["videoId"] as? String).orEmpty().trim()
                val title = decodeHtmlEntities((snippet["title"] as? String).orEmpty().trim())
                val channelTitle = decodeHtmlEntities((snippet["channelTitle"] as? String).orEmpty().trim())
                if (videoId.isBlank() || title.isBlank()) null
                else YouTubeApiCandidate(
                    videoId = videoId,
                    title = title,
                    channelTitle = channelTitle.ifBlank { "YouTube" }
                )
            }
        }

        private fun decodeHtmlEntities(input: String): String {
            return input
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&#x27;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
        }
    }
}

class YouTubeResolver(
    private val apiKeyProvider: () -> String?,
    private val cacheStore: YouTubeCacheStore,
    private val transport: YouTubeSearchTransport,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    companion object {
        const val CACHE_TTL_MS: Long = 7L * 24L * 60L * 60L * 1000L

        fun buildCacheKey(intent: YouTubePlayIntent): String {
            val norm = YouTubeScorer.normalizeText(intent.query)
            return "${intent.platform.wireValue}:${intent.contentType.wireValue}:$norm"
        }

        fun watchUrlFor(platform: YouTubePlatform, videoId: String): String {
            val cleanId = videoId.trim().replace(Regex("[^a-zA-Z0-9_-]"), "")
            return when (platform) {
                YouTubePlatform.YOUTUBE -> "https://www.youtube.com/watch?v=$cleanId"
                YouTubePlatform.YOUTUBE_MUSIC -> "https://music.youtube.com/watch?v=$cleanId"
            }
        }

        fun searchUrlFor(platform: YouTubePlatform, query: String): String {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            return when (platform) {
                YouTubePlatform.YOUTUBE -> "https://www.youtube.com/results?search_query=$encoded"
                YouTubePlatform.YOUTUBE_MUSIC -> "https://music.youtube.com/search?q=$encoded"
            }
        }
    }

    suspend fun resolve(
        intent: YouTubePlayIntent,
        allowNetwork: Boolean
    ): YouTubeResolutionResult {
        val now = clockMs()
        val cacheKey = buildCacheKey(intent)
        val normalizedQuery = YouTubeScorer.normalizeText(intent.query)

        // 1. Caché Room 7 días
        val cached = cacheStore.getValid(cacheKey, now)
        if (cached != null && cached.videoId.isNotBlank()) {
            return YouTubeResolutionResult(
                intent = intent,
                method = YouTubeResolutionMethod.CACHE,
                fallbackReason = YouTubeFallbackReason.NONE,
                videoId = cached.videoId,
                title = cached.title,
                channelTitle = cached.channelTitle,
                targetUrl = watchUrlFor(intent.platform, cached.videoId),
                score = 1.0,
                detailNote = "Resuelto desde caché Room (<7 días)."
            )
        }

        val searchFallbackUrl = searchUrlFor(intent.platform, intent.query)

        // 2. Comprobación de red
        if (!allowNetwork) {
            return YouTubeResolutionResult(
                intent = intent,
                method = YouTubeResolutionMethod.SEARCH,
                fallbackReason = YouTubeFallbackReason.NO_NETWORK,
                videoId = null,
                title = null,
                channelTitle = null,
                targetUrl = searchFallbackUrl,
                detailNote = "Sin conexión o modo Local activo."
            )
        }

        // 3. Comprobación de API key
        val apiKey = apiKeyProvider()?.trim().orEmpty()
        if (apiKey.isBlank()) {
            return YouTubeResolutionResult(
                intent = intent,
                method = YouTubeResolutionMethod.SEARCH,
                fallbackReason = YouTubeFallbackReason.NO_API_KEY,
                videoId = null,
                title = null,
                channelTitle = null,
                targetUrl = searchFallbackUrl,
                detailNote = "No hay API key de YouTube Data v3 configurada en Sistema."
            )
        }

        // 4. Llamada YouTube Data API v3 search.list
        return when (val response = transport.searchVideos(intent.query, intent.contentType, apiKey)) {
            is YouTubeTransportResponse.Error -> {
                val reason = if (response.isQuotaExceeded || response.httpCode == 403) {
                    YouTubeFallbackReason.QUOTA_EXCEEDED
                } else {
                    YouTubeFallbackReason.API_ERROR
                }
                YouTubeResolutionResult(
                    intent = intent,
                    method = YouTubeResolutionMethod.SEARCH,
                    fallbackReason = reason,
                    videoId = null,
                    title = null,
                    channelTitle = null,
                    targetUrl = searchFallbackUrl,
                    detailNote = response.cause
                )
            }
            is YouTubeTransportResponse.Success -> {
                val best = YouTubeScorer.selectBest(intent.query, response.candidates)
                if (best == null) {
                    YouTubeResolutionResult(
                        intent = intent,
                        method = YouTubeResolutionMethod.SEARCH,
                        fallbackReason = YouTubeFallbackReason.LOW_CONFIDENCE,
                        videoId = null,
                        title = null,
                        channelTitle = null,
                        targetUrl = searchFallbackUrl,
                        detailNote = "Sin coincidencia fiable (solapamiento < ${YouTubeScorer.MIN_RELIABLE_OVERLAP})."
                    )
                } else {
                    val watchUrl = watchUrlFor(intent.platform, best.candidate.videoId)
                    cacheStore.put(
                        YouTubeCacheEntity(
                            cacheKey = cacheKey,
                            normalizedQuery = normalizedQuery,
                            platform = intent.platform.wireValue,
                            mediaType = intent.contentType.wireValue,
                            videoId = best.candidate.videoId,
                            title = best.candidate.title,
                            channelTitle = best.candidate.channelTitle,
                            watchUrl = watchUrl,
                            cachedAtMs = now
                        )
                    )
                    YouTubeResolutionResult(
                        intent = intent,
                        method = YouTubeResolutionMethod.API,
                        fallbackReason = YouTubeFallbackReason.NONE,
                        videoId = best.candidate.videoId,
                        title = best.candidate.title,
                        channelTitle = best.candidate.channelTitle,
                        targetUrl = watchUrl,
                        score = best.totalScore,
                        detailNote = "Resuelto via YouTube Data API v3 (overlap=${String.format(java.util.Locale.US, "%.2f", best.tokenOverlap)}, total=${String.format(java.util.Locale.US, "%.2f", best.totalScore)})."
                    )
                }
            }
        }
    }
}
