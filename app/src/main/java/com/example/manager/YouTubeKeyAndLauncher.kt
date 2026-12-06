package com.example.manager

import android.app.Activity
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.view.KeyEvent
import java.lang.ref.WeakReference
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class YouTubeApiKeyMetadata(
    val configured: Boolean = false,
    val maskedPreview: String = "",
    val storageBackend: String = "AndroidKeystore AES-256-GCM"
)

interface YouTubeApiKeyStore {
    fun saveApiKey(apiKey: String)
    fun readApiKey(): String?
    fun clearApiKey()
    fun getMetadata(): YouTubeApiKeyMetadata
}

/**
 * Almacén cifrado con Android Keystore (AES-256-GCM) para la API key de YouTube Data v3.
 * Nunca guarda ni registra la clave en claro.
 */
class AndroidKeystoreYouTubeApiKeyStore(context: Context) : YouTubeApiKeyStore {

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "aether_youtube_api_key_aes256_gcm"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128

        private const val PREFS_NAME = "aether_youtube_keystore_prefs"
        private const val KEY_CIPHERTEXT = "yt_key_ciphertext_b64"
        private const val KEY_IV = "yt_key_iv_b64"
        private const val KEY_MASKED = "yt_key_masked"
    }

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun getOrCreateSecretKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun maskKey(raw: String): String {
        val clean = raw.trim()
        if (clean.length <= 8) return "****"
        return "${clean.take(4)}...${clean.takeLast(4)}"
    }

    override fun saveApiKey(apiKey: String) {
        val clean = apiKey.trim()
        require(clean.isNotBlank()) { "La API key de YouTube no puede estar vacía." }

        val key = getOrCreateSecretKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val encrypted = cipher.doFinal(clean.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv

        prefs.edit()
            .putString(KEY_CIPHERTEXT, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString(KEY_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
            .putString(KEY_MASKED, maskKey(clean))
            .apply()
    }

    override fun readApiKey(): String? {
        val ctB64 = prefs.getString(KEY_CIPHERTEXT, null) ?: return null
        val ivB64 = prefs.getString(KEY_IV, null) ?: return null
        return try {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val key = ks.getKey(KEY_ALIAS, null) as? SecretKey ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            val ct = Base64.decode(ctB64, Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8).takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    override fun clearApiKey() {
        prefs.edit()
            .remove(KEY_CIPHERTEXT)
            .remove(KEY_IV)
            .remove(KEY_MASKED)
            .apply()
    }

    override fun getMetadata(): YouTubeApiKeyMetadata {
        val hasCipher = !prefs.getString(KEY_CIPHERTEXT, null).isNullOrBlank()
        val masked = prefs.getString(KEY_MASKED, "").orEmpty()
        return YouTubeApiKeyMetadata(
            configured = hasCipher,
            maskedPreview = if (hasCipher) masked else "",
            storageBackend = "AndroidKeystore AES-256-GCM"
        )
    }
}

class InMemoryYouTubeApiKeyStore(initialKey: String? = null) : YouTubeApiKeyStore {
    private var keyValue: String? = initialKey?.trim()?.takeIf { it.isNotBlank() }

    override fun saveApiKey(apiKey: String) {
        val clean = apiKey.trim()
        require(clean.isNotBlank()) { "La API key de YouTube no puede estar vacía." }
        keyValue = clean
    }

    override fun readApiKey(): String? = keyValue

    override fun clearApiKey() {
        keyValue = null
    }

    override fun getMetadata(): YouTubeApiKeyMetadata {
        val raw = keyValue
        val masked = when {
            raw.isNullOrBlank() -> ""
            raw.length <= 8 -> "****"
            else -> "${raw.take(4)}...${raw.takeLast(4)}"
        }
        return YouTubeApiKeyMetadata(
            configured = !raw.isNullOrBlank(),
            maskedPreview = masked,
            storageBackend = "InMemoryTestStore"
        )
    }
}

object AetherForegroundTracker {
    @Volatile
    private var foregroundActivityRef: WeakReference<Activity>? = null

    @Volatile
    var isMainActivityForeground: Boolean = false
        private set

    fun onActivityResumed(activity: Activity) {
        foregroundActivityRef = WeakReference(activity)
        isMainActivityForeground = true
    }

    fun onActivityPaused(activity: Activity) {
        if (foregroundActivityRef?.get() === activity) {
            isMainActivityForeground = false
            foregroundActivityRef = null
        }
    }

    fun currentForegroundActivity(): Activity? {
        val act = foregroundActivityRef?.get() ?: return null
        return if (!act.isFinishing && !act.isDestroyed) act else null
    }
}

data class YouTubeLaunchOutcome(
    val launched: Boolean,
    val status: String,
    val url: String,
    val usedPackage: String?,
    val missingBackgroundOverlayPermission: Boolean = false,
    val permissionGuidance: String? = null
)

object YouTubeAppLauncher {

    const val OVERLAY_PERMISSION_WARNING =
        "No puedo abrir YouTube desde segundo plano sin permiso. Activa \"Mostrar sobre otras apps\" y, en HyperOS/MIUI, \"Ventanas emergentes en segundo plano\" para AETHER."

    fun isPackageInstalled(pm: PackageManager, packageName: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun buildWatchIntent(
        url: String,
        targetPackage: String?,
        fromBackground: Boolean
    ): Intent {
        return Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            if (!targetPackage.isNullOrBlank()) {
                setPackage(targetPackage)
            }
            if (fromBackground) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun buildSearchIntent(
        query: String,
        targetPackage: String?,
        fallbackSearchUrl: String,
        pm: PackageManager,
        fromBackground: Boolean
    ): Pair<Intent, String> {
        val searchIntent = Intent(Intent.ACTION_SEARCH).apply {
            putExtra(SearchManager.QUERY, query)
            putExtra("query", query)
            if (!targetPackage.isNullOrBlank()) {
                setPackage(targetPackage)
            }
            if (fromBackground) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        val resolvesSearch = searchIntent.resolveActivity(pm) != null
        return if (resolvesSearch) {
            searchIntent to fallbackSearchUrl
        } else {
            val viewFallback = Intent(Intent.ACTION_VIEW, Uri.parse(fallbackSearchUrl)).apply {
                if (!targetPackage.isNullOrBlank()) {
                    setPackage(targetPackage)
                }
                if (fromBackground) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            if (viewFallback.resolveActivity(pm) != null) {
                viewFallback to fallbackSearchUrl
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse(fallbackSearchUrl)).apply {
                    if (fromBackground) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                } to fallbackSearchUrl
            }
        }
    }

    fun launchResolution(
        context: Context,
        resolution: YouTubeResolutionResult,
        triggeredFromBackground: Boolean = !AetherForegroundTracker.isMainActivityForeground
    ): YouTubeLaunchOutcome {
        val foregroundActivity = AetherForegroundTracker.currentForegroundActivity()
        val mustLaunchFromBackground = triggeredFromBackground || foregroundActivity == null

        if (mustLaunchFromBackground && !Settings.canDrawOverlays(context)) {
            return YouTubeLaunchOutcome(
                launched = false,
                status = "ERROR:falta_permiso_segundo_plano",
                url = resolution.targetUrl,
                usedPackage = null,
                missingBackgroundOverlayPermission = true,
                permissionGuidance = OVERLAY_PERMISSION_WARNING
            )
        }

        val pm = context.packageManager
        val preferredPkg = resolution.intent.platform.packageName
        val pkgToUse = if (isPackageInstalled(pm, preferredPkg)) preferredPkg else null

        val (intent, launchUrl) = if (resolution.method == YouTubeResolutionMethod.SEARCH || resolution.videoId.isNullOrBlank()) {
            buildSearchIntent(
                query = resolution.intent.query,
                targetPackage = pkgToUse,
                fallbackSearchUrl = resolution.targetUrl,
                pm = pm,
                fromBackground = mustLaunchFromBackground
            )
        } else {
            buildWatchIntent(
                url = resolution.targetUrl,
                targetPackage = pkgToUse,
                fromBackground = mustLaunchFromBackground
            ) to resolution.targetUrl
        }

        return try {
            if (!mustLaunchFromBackground && foregroundActivity != null) {
                foregroundActivity.startActivity(intent)
            } else {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.applicationContext.startActivity(intent)
            }
            YouTubeLaunchOutcome(
                launched = true,
                status = "LANZADO",
                url = launchUrl,
                usedPackage = pkgToUse
            )
        } catch (e: Exception) {
            val cause = e.message?.take(120) ?: e.javaClass.simpleName
            YouTubeLaunchOutcome(
                launched = false,
                status = "ERROR:$cause",
                url = launchUrl,
                usedPackage = pkgToUse,
                missingBackgroundOverlayPermission = mustLaunchFromBackground,
                permissionGuidance = if (mustLaunchFromBackground) OVERLAY_PERMISSION_WARNING else null
            )
        }
    }
}

object YouTubeReceiptFormatter {

    fun formatReceiptDetail(
        receiptCode: String,
        resolution: YouTubeResolutionResult,
        launchOutcome: YouTubeLaunchOutcome
    ): String {
        val videoIdStr = resolution.videoId ?: "ninguno"
        val titleStr = resolution.title ?: "(búsqueda de resultados)"
        val channelStr = resolution.channelTitle ?: "(búsqueda)"
        val extraNote = resolution.detailNote.takeIf { it.isNotBlank() }?.let { " | Nota: $it" }.orEmpty()
        return "OP-ID: $receiptCode | " +
            "Plataforma: ${resolution.intent.platform.wireValue} | " +
            "Consulta: «${resolution.intent.query}» | " +
            "VideoID: $videoIdStr | " +
            "Título: $titleStr | " +
            "Canal: $channelStr | " +
            "URL: ${launchOutcome.url} | " +
            "Método: ${resolution.method.wireValue} | " +
            "Estado: ${launchOutcome.status}$extraNote"
    }

    fun formatUserReply(
        receiptCode: String,
        resolution: YouTubeResolutionResult,
        launchOutcome: YouTubeLaunchOutcome
    ): String {
        if (!launchOutcome.launched) {
            if (launchOutcome.missingBackgroundOverlayPermission && !launchOutcome.permissionGuidance.isNullOrBlank()) {
                return "${launchOutcome.permissionGuidance} ($receiptCode)."
            }
            return "No he podido lanzar «${resolution.intent.query}» en ${resolution.intent.platform.displayName} (${launchOutcome.status}) ($receiptCode)."
        }

        return if (resolution.method != YouTubeResolutionMethod.SEARCH && !resolution.title.isNullOrBlank()) {
            val channel = resolution.channelTitle?.takeIf { it.isNotBlank() } ?: resolution.intent.platform.displayName
            "He lanzado «${resolution.title}» de «$channel» en ${resolution.intent.platform.displayName} ($receiptCode)."
        } else {
            "No he podido elegir un vídeo con fiabilidad; te abro los resultados de «${resolution.intent.query}» en ${resolution.intent.platform.displayName} ($receiptCode)."
        }
    }
}

enum class MediaPlaybackCommand(
    val wireValue: String,
    val keyCode: Int
) {
    PAUSE("pausa", KeyEvent.KEYCODE_MEDIA_PAUSE),
    RESUME("continúa", KeyEvent.KEYCODE_MEDIA_PLAY),
    NEXT("siguiente", KeyEvent.KEYCODE_MEDIA_NEXT),
    PREVIOUS("anterior", KeyEvent.KEYCODE_MEDIA_PREVIOUS)
}

data class MediaControlOutcome(
    val ok: Boolean,
    val status: String,
    val command: MediaPlaybackCommand
)

object MediaPlaybackIntentParser {

    private val PAUSE_REGEX = Regex(
        "(?i)^(?:por\\s+favor,?\\s*)?(?:pausa|pausar|para|det[eé]n)(?:\\s+(?:la\\s+m[uú]sica|la\\s+canci[oó]n|el\\s+v[ií]deo|la\\s+reproducci[oó]n|youtube(?:\\s+music)?))?(?:\\s+por\\s+favor)?[.?!]*$"
    )
    private val RESUME_REGEX = Regex(
        "(?i)^(?:por\\s+favor,?\\s*)?(?:contin[uú]a|reanuda|reanudar|sigue|reproduce)(?:\\s+(?:la\\s+m[uú]sica|la\\s+canci[oó]n|el\\s+v[ií]deo|la\\s+reproducci[oó]n|reproduciendo))?(?:\\s+por\\s+favor)?[.?!]*$"
    )
    private val NEXT_REGEX = Regex(
        "(?i)^(?:por\\s+favor,?\\s*)?(?:siguiente(?:\\s+(?:canci[oó]n|tema|v[ií]deo|pista))?|pasa\\s+(?:de\\s+|a\\s+la\\s+siguiente\\s+)?(?:canci[oó]n|v[ií]deo)|salta\\s+(?:de\\s+)?(?:canci[oó]n|v[ií]deo))(?:\\s+por\\s+favor)?[.?!]*$"
    )
    private val PREVIOUS_REGEX = Regex(
        "(?i)^(?:por\\s+favor,?\\s*)?(?:anterior|(?:canci[oó]n|tema|v[ií]deo|pista)\\s+anterior|vuelve\\s+a\\s+la\\s+anterior|pon\\s+la\\s+anterior)(?:\\s+por\\s+favor)?[.?!]*$"
    )

    fun parse(rawInput: String): MediaPlaybackCommand? {
        val trimmed = rawInput.trim().replace(Regex("\\s+"), " ")
        if (trimmed.isBlank()) return null
        val lower = trimmed.lowercase()
        if (lower.contains("en la tv") || lower.contains("en la tele") || lower.contains("la tv") || lower.contains("la tele")) {
            return null
        }
        return when {
            PAUSE_REGEX.matches(trimmed) -> MediaPlaybackCommand.PAUSE
            RESUME_REGEX.matches(trimmed) -> MediaPlaybackCommand.RESUME
            NEXT_REGEX.matches(trimmed) -> MediaPlaybackCommand.NEXT
            PREVIOUS_REGEX.matches(trimmed) -> MediaPlaybackCommand.PREVIOUS
            else -> null
        }
    }
}

object MediaPlaybackController {

    fun dispatch(context: Context, command: MediaPlaybackCommand): MediaControlOutcome {
        return try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                ?: return MediaControlOutcome(false, "ERROR:AudioManager_no_disponible", command)
            val eventTime = SystemClock.uptimeMillis()
            val downEvent = KeyEvent(eventTime, eventTime, KeyEvent.ACTION_DOWN, command.keyCode, 0)
            val upEvent = KeyEvent(eventTime, eventTime, KeyEvent.ACTION_UP, command.keyCode, 0)
            audioManager.dispatchMediaKeyEvent(downEvent)
            audioManager.dispatchMediaKeyEvent(upEvent)
            MediaControlOutcome(
                ok = true,
                status = "LANZADO",
                command = command
            )
        } catch (e: Exception) {
            val cause = e.message?.take(100) ?: e.javaClass.simpleName
            MediaControlOutcome(
                ok = false,
                status = "ERROR:$cause",
                command = command
            )
        }
    }

    fun formatReceiptDetail(receiptCode: String, outcome: MediaControlOutcome): String {
        return "OP-ID: $receiptCode | " +
            "Comando: ${outcome.command.wireValue} | " +
            "KeyCode: ${outcome.command.keyCode} | " +
            "Método: AudioManager.dispatchMediaKeyEvent | " +
            "Estado: ${outcome.status}"
    }

    fun formatUserReply(receiptCode: String, outcome: MediaControlOutcome): String {
        return if (outcome.ok) {
            "He enviado la tecla multimedia «${outcome.command.wireValue}» al reproductor activo ($receiptCode)."
        } else {
            "No he podido enviar «${outcome.command.wireValue}» (${outcome.status}) ($receiptCode)."
        }
    }
}

