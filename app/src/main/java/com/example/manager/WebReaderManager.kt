package com.example.manager

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

/**
 * Resultado estructurado de una lectura o búsqueda web.
 */
data class WebPageContent(
    val url: String,
    val title: String,
    val rawText: String,
    val summary: String,
    val keyPoints: List<String>,
    val wordCount: Int,
    val isSuccess: Boolean,
    val errorMessage: String? = null
)

data class WebSearchResult(
    val title: String,
    val snippet: String,
    val url: String
)

/**
 * Gestor web de AETHER para acceder a enlaces, descargar su contenido HTML,
 * extraer texto limpio (limpiando scripts, estilos, tags), sintetizar los puntos clave
 * y realizar búsquedas web contextuales en tiempo real.
 */
object WebReaderManager {

    private const val TAG = "AETHER_WebReader"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val URL_REGEX = Pattern.compile(
        "(https?://[\\w\\-\\.\\~\\:\\?\\#\\[\\]\\@\\!\\$\\&\\'\\(\\)\\*\\+\\,\\;\\=\\/%]+)",
        Pattern.CASE_INSENSITIVE
    )

    /**
     * Detecta si una cadena contiene uno o más URLs válidos.
     */
    fun extractFirstUrl(text: String): String? {
        val matcher = URL_REGEX.matcher(text)
        if (matcher.find()) {
            return matcher.group(1)
        }
        // Soporte para dominios directos como "wikipedia.org", "elpais.com", etc.
        val domainRegex = Regex("(?i)\\b((?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+(?:com|org|es|net|edu|gov|io|ai|dev|co|info|me|tv))(?:/[\\w\\-._~:/?#\\[\\]@!$&'()*+,;=%]*)?")
        val domainMatch = domainRegex.find(text)
        if (domainMatch != null) {
            val matched = domainMatch.value
            return if (!matched.startsWith("http://") && !matched.startsWith("https://")) {
                "https://$matched"
            } else {
                matched
            }
        }
        return null
    }

    /**
     * Comprueba si el dispositivo tiene conectividad a internet actualmente.
     */
    fun isNetworkAvailable(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val network = cm?.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Accede al enlace web especificado, descarga su contenido y extrae texto limpio y metadatos.
     */
    suspend fun fetchAndExtract(url: String): WebPageContent = withContext(Dispatchers.IO) {
        val normalizedUrl = if (!url.startsWith("http://") && !url.startsWith("https://")) {
            "https://$url"
        } else {
            url
        }

        try {
            val request = Request.Builder()
                .url(normalizedUrl)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36 AETHER-Agent/159.0")
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext WebPageContent(
                        url = normalizedUrl,
                        title = "Error de conexión HTTP",
                        rawText = "",
                        summary = "No se pudo acceder a la página (Código HTTP: ${response.code}).",
                        keyPoints = emptyList(),
                        wordCount = 0,
                        isSuccess = false,
                        errorMessage = "HTTP ${response.code}: ${response.message}"
                    )
                }

                val bodyBytes = response.body?.bytes() ?: ByteArray(0)
                // Límite de lectura de seguridad: primeros 2.5 MB de HTML
                val htmlString = String(bodyBytes.take(2_500_000).toByteArray(), Charsets.UTF_8)

                val parsedTitle = extractTitle(htmlString).ifBlank {
                    try {
                        URL(normalizedUrl).host
                    } catch (e: Exception) {
                        normalizedUrl
                    }
                }

                val cleanText = extractReadableText(htmlString)
                val words = cleanText.split("\\s+".toRegex()).filter { it.isNotBlank() }
                val keyPoints = extractKeySentences(cleanText, 5)

                // Resumen heurístico estructurado de los primeros párrafos
                val summary = if (cleanText.length > 500) {
                    cleanText.take(500).trim() + "..."
                } else {
                    cleanText
                }

                WebPageContent(
                    url = normalizedUrl,
                    title = parsedTitle,
                    rawText = cleanText,
                    summary = summary,
                    keyPoints = keyPoints,
                    wordCount = words.size,
                    isSuccess = true
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching URL $normalizedUrl", e)
            WebPageContent(
                url = normalizedUrl,
                title = "Error al acceder a la página",
                rawText = "",
                summary = "Error de red al consultar el enlace: ${e.localizedMessage ?: e.message}",
                keyPoints = emptyList(),
                wordCount = 0,
                isSuccess = false,
                errorMessage = e.message
            )
        }
    }

    /**
     * Búsqueda web ligera que consulta DuckDuckGo Lite / HTML para obtener enlaces y snippets reales.
     */
    suspend fun searchWeb(query: String): List<WebSearchResult> = withContext(Dispatchers.IO) {
        val results = mutableListOf<WebSearchResult>()
        try {
            val encodedQuery = URLEncoder.encode(query, "UTF-8")
            val searchUrl = "https://html.duckduckgo.com/html/?q=$encodedQuery"
            val request = Request.Builder()
                .url(searchUrl)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val html = response.body?.string() ?: ""
                    // Extraer bloques de resultados de DuckDuckGo HTML
                    val resultPattern = Pattern.compile(
                        "<a\\s+class=\"result__url\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>.*?<a\\s+class=\"result__snippet\"[^>]*>(.*?)</a>",
                        Pattern.DOTALL or Pattern.CASE_INSENSITIVE
                    )
                    val matcher = resultPattern.matcher(html)
                    while (matcher.find() && results.size < 5) {
                        var rawUrl = matcher.group(1)?.trim() ?: ""
                        if (rawUrl.contains("uddg=")) {
                            val uddg = rawUrl.substringAfter("uddg=").substringBefore("&")
                            rawUrl = java.net.URLDecoder.decode(uddg, "UTF-8")
                        } else if (rawUrl.startsWith("//")) {
                            rawUrl = "https:$rawUrl"
                        }
                        val title = stripHtml(matcher.group(2) ?: "").trim()
                        val snippet = stripHtml(matcher.group(3) ?: "").trim()
                        if (rawUrl.startsWith("http") && snippet.isNotBlank()) {
                            results.add(WebSearchResult(title = title.ifBlank { rawUrl }, snippet = snippet, url = rawUrl))
                        }
                    }

                    // Fallback con patrón secundario si DDG cambió clases
                    if (results.isEmpty()) {
                        val simpleLinkRegex = Pattern.compile("<a[^>]+href=\"(https?://[^\"]+)\"[^>]*>(.*?)</a>", Pattern.CASE_INSENSITIVE)
                        val linkMatcher = simpleLinkRegex.matcher(html)
                        while (linkMatcher.find() && results.size < 4) {
                            val link = linkMatcher.group(1) ?: ""
                            val text = stripHtml(linkMatcher.group(2) ?: "").trim()
                            if (!link.contains("duckduckgo.com") && text.length > 15) {
                                results.add(WebSearchResult(title = text, snippet = "Resultado directo extraído", url = link))
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in web search for query '$query'", e)
        }
        results
    }

    private fun extractTitle(html: String): String {
        val titleMatcher = Pattern.compile("<title>(.*?)</title>", Pattern.CASE_INSENSITIVE or Pattern.DOTALL).matcher(html)
        if (titleMatcher.find()) {
            return stripHtml(titleMatcher.group(1) ?: "").replace("\\s+".toRegex(), " ").trim()
        }
        val h1Matcher = Pattern.compile("<h1[^>]*>(.*?)</h1>", Pattern.CASE_INSENSITIVE or Pattern.DOTALL).matcher(html)
        if (h1Matcher.find()) {
            return stripHtml(h1Matcher.group(1) ?: "").replace("\\s+".toRegex(), " ").trim()
        }
        return ""
    }

    /**
     * Limpia el HTML para conservar únicamente texto legible.
     */
    fun extractReadableText(html: String): String {
        var text = html

        // 1. Remover comentarios HTML
        text = text.replace(Regex("<!--[\\s\\S]*?-->"), " ")

        // 2. Remover bloques de scripts, styles, svg, canvas, noscript, nav, footer, header
        val blocksToRemove = listOf("script", "style", "noscript", "svg", "canvas", "header", "footer", "nav", "aside")
        for (tag in blocksToRemove) {
            text = text.replace(Regex("(?i)<$tag\\b[^>]*>[\\s\\S]*?</$tag>"), " ")
        }

        // 3. Reemplazar saltos de línea en etiquetas estructurales
        text = text.replace(Regex("(?i)<(br|p|div|h[1-6]|li|tr|blockquote)[^>]*>"), "\n")

        // 4. Quitar todas las demás etiquetas HTML
        text = stripHtml(text)

        // 5. Decodificar entidades HTML comunes
        text = text.replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
            .replace("&hellip;", "…")

        // 6. Normalizar saltos de línea y espacios en blanco
        val lines = text.split("\n")
            .map { it.replace("\\s+".toRegex(), " ").trim() }
            .filter { line ->
                line.length > 25 || (line.isNotBlank() && line.endsWith("."))
            }

        val result = lines.joinToString("\n\n").trim()
        return if (result.length > 12000) result.take(12000) + "\n\n[... Lectura truncada a los primeros 12.000 caracteres de contenido principal ...]" else result
    }

    private fun stripHtml(html: String): String {
        return html.replace(Regex("<[^>]*>"), "")
    }

    private fun extractKeySentences(text: String, count: Int): List<String> {
        val sentences = text.split(Regex("(?<=[.!?])\\s+"))
            .map { it.trim() }
            .filter { s ->
                s.length in 40..250 &&
                !s.contains("cookie", ignoreCase = true) &&
                !s.contains("política de privacidad", ignoreCase = true) &&
                !s.contains("todos los derechos reservados", ignoreCase = true) &&
                !s.contains("suscríbete", ignoreCase = true)
            }
        return sentences.take(count)
    }
}
