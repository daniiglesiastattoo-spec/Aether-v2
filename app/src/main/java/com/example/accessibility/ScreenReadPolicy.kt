package com.example.accessibility

import android.graphics.Bitmap
import com.example.security.SensitiveDataRedactor
import com.example.security.UntrustedExternalContent
import com.example.security.UntrustedSource
import java.util.Locale

/**
 * Representación pura y testeable de un nodo del árbol de accesibilidad.
 * Permite probar la exclusión de nodos de contraseña y suficiencia de texto sin emulador.
 */
data class ScreenNodeSnapshot(
    val text: String?,
    val contentDescription: String?,
    val className: String?,
    val isPassword: Boolean,
    val isVisibleToUser: Boolean = true,
    val children: List<ScreenNodeSnapshot> = emptyList()
)

data class ScreenTextExtractionResult(
    val extractedText: String,
    val visibleLinesCount: Int,
    val passwordNodesSkipped: Int,
    val totalNodesVisited: Int
)

data class ScreenCaptureSnapshot(
    val captureId: String,
    val capturedAtMs: Long,
    val packageName: String,
    val appLabel: String,
    val status: ScreenCaptureStatus,
    val untrustedContent: UntrustedExternalContent?,
    val passwordNodesSkipped: Int = 0,
    val usedScreenshotFallback: Boolean = false,
    val screenshotBase64: String? = null,
    val opticalSummary: String? = null,
    val errorDetail: String? = null
)

enum class ScreenCaptureStatus {
    SUCCESS,
    BLOCKED_APP,
    PROTECTED_WINDOW,
    CAPTURE_FAILED
}

object ScreenReadPolicy {

    /**
     * Lista predeterminada de paquetes y patrones sensibles bloqueados (banca, gestores de contraseñas, autenticadores).
     * Editable por el usuario en Ajustes.
     */
    val DEFAULT_BLOCKED_PACKAGES: Set<String> = linkedSetOf(
        // Gestores de contraseñas
        "com.agilebits.onepassword",
        "com.x8bit.bitwarden",
        "com.lastpass.lpandroid",
        "com.dashlane",
        "keepass2android.keepass2android",
        "com.kunzisoft.keepass.free",
        "com.nordpass.android.app.password.manager",
        "com.protonpass.android",
        // Autenticadores 2FA
        "com.google.android.apps.authenticator2",
        "com.authy.authy",
        "com.azure.authenticator",
        "com.duosecurity.duomobile",
        "org.fedorahosted.freeotp",
        "com.yubico.yubioath",
        "me.jmh.authenticatorpro",
        // Banca y pagos habituales
        "com.bbva.bbvacontigo",
        "es.bancosantander.apps",
        "es.caixabank.caixabanknow",
        "com.ing.mobile",
        "com.revolut.revolut",
        "de.number26.android",
        "com.paypal.android.p2pmobile",
        "com.bancsabadell.mobile",
        "com.openbank.es",
        "com.bankinter.bkmovil",
        "es.unicaja.univia",
        "com.bizum.bizumapp",
        "com.binance.dev",
        "com.coinbase.android",
        "com.google.android.apps.walletnfcrel"
    )

    private val SENSITIVE_PACKAGE_KEYWORDS = listOf(
        "bank", "banca", "bbva", "santander", "caixabank", "sabadell", "bankinter",
        "openbank", "unicaja", "revolut", "paypal", "bizum", "wallet",
        "1password", "onepassword", "bitwarden", "keepass", "lastpass", "dashlane",
        "protonpass", "nordpass", "authenticator", "authy", "freeotp", "yubioath"
    )

    fun normalizePackagePattern(raw: String): String =
        raw.trim().lowercase(Locale.ROOT)

    fun isPackageBlocked(
        packageName: String?,
        configuredBlockedList: Set<String>
    ): Boolean {
        val pkg = packageName?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (pkg.isBlank()) return false
        if (pkg in configuredBlockedList.map { it.lowercase(Locale.ROOT) }) return true
        if (configuredBlockedList.any { entry ->
                val clean = entry.trim().lowercase(Locale.ROOT)
                clean.isNotBlank() && (pkg == clean || pkg.startsWith("$clean."))
            }
        ) {
            return true
        }
        return SENSITIVE_PACKAGE_KEYWORDS.any { kw -> pkg.contains(kw) }
    }

    /**
     * Extrae texto legible del árbol ignorando estrictamente cualquier nodo marcado con `isPassword`.
     * Tampoco lee los hijos de un campo de contraseña para evitar fugas de caracteres ocultos.
     */
    fun extractSafeTextFromTree(root: ScreenNodeSnapshot?): ScreenTextExtractionResult {
        if (root == null) {
            return ScreenTextExtractionResult(
                extractedText = "",
                visibleLinesCount = 0,
                passwordNodesSkipped = 0,
                totalNodesVisited = 0
            )
        }
        val lines = linkedSetOf<String>()
        var passwordSkipped = 0
        var visited = 0

        fun visit(node: ScreenNodeSnapshot) {
            visited++
            if (node.isPassword) {
                passwordSkipped++
                return
            }
            if (!node.isVisibleToUser) {
                return
            }
            node.text?.trim()?.takeIf { it.isNotBlank() }?.let { lines.add(it) }
            node.contentDescription?.trim()?.takeIf { it.isNotBlank() }?.let { lines.add(it) }
            for (child in node.children) {
                visit(child)
            }
        }

        visit(root)
        val joined = lines.joinToString("\n")
        return ScreenTextExtractionResult(
            extractedText = joined,
            visibleLinesCount = lines.size,
            passwordNodesSkipped = passwordSkipped,
            totalNodesVisited = visited
        )
    }

    /**
     * Determina si el texto extraído de `rootInActiveWindow` es insuficiente (imágenes, juegos, canvas,
     * WebViews opacas) y conviene realizar `takeScreenshot()` (API 30+) bajo demanda.
     */
    fun shouldFallbackToScreenshot(extraction: ScreenTextExtractionResult): Boolean {
        val chars = extraction.extractedText.replace(Regex("\\s+"), "").length
        return extraction.visibleLinesCount < 3 || chars < 60
    }

    fun buildUntrustedScreenContent(
        appLabel: String,
        packageName: String,
        extractedText: String,
        opticalSummary: String? = null
    ): UntrustedExternalContent {
        val combined = buildString {
            if (extractedText.isNotBlank()) {
                append(extractedText.trim())
            }
            if (!opticalSummary.isNullOrBlank()) {
                if (isNotEmpty()) append("\n\n")
                append("[Descripción visual local de captura]: $opticalSummary")
            }
        }
        return SensitiveDataRedactor.wrapUntrusted(
            source = UntrustedSource.SCREEN,
            originLabel = "$appLabel ($packageName)",
            rawText = combined
        )
    }

    fun scaleDownBitmap(source: Bitmap, maxDim: Int = 1024): Bitmap {
        val w = source.width.coerceAtLeast(1)
        val h = source.height.coerceAtLeast(1)
        if (w <= maxDim && h <= maxDim) {
            return if (source.config == Bitmap.Config.ARGB_8888) {
                source.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                source.copy(Bitmap.Config.ARGB_8888, false)
            }
        }
        val scale = maxDim.toFloat() / maxOf(w, h).toFloat()
        val targetW = (w * scale).toInt().coerceAtLeast(1)
        val targetH = (h * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, targetW, targetH, true)
    }
}
