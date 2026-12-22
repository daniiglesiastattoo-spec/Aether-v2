package com.example.security

enum class UntrustedSource(val labelEs: String) {
    SCREEN("pantalla"),
    EMAIL("correo")
}

data class RedactionResult(
    val redactedText: String,
    val cardsMasked: Int,
    val otpCodesMasked: Int,
    val cvvsMasked: Int
) {
    val totalMasked: Int get() = cardsMasked + otpCodesMasked + cvvsMasked

    fun summaryEs(): String {
        if (totalMasked == 0) return "Sin códigos de verificación ni tarjetas detectados."
        val parts = mutableListOf<String>()
        if (otpCodesMasked > 0) parts.add("$otpCodesMasked código(s) de verificación")
        if (cardsMasked > 0) parts.add("$cardsMasked número(s) de tarjeta")
        if (cvvsMasked > 0) parts.add("$cvvsMasked CVV/CVC")
        return "Ocultado automáticamente antes de salir del dispositivo: ${parts.joinToString(", ")}."
    }
}

data class UntrustedExternalContent(
    val source: UntrustedSource,
    val originLabel: String,
    val rawText: String,
    val redactedText: String,
    val redactionSummary: RedactionResult,
    val injectionSignals: List<String>
)

/**
 * Guardia determinista en código para contenido externo no confiable (pantalla / correo).
 * - Oculta números de tarjeta, CVV y códigos de verificación / OTP antes de cualquier envío externo o guardado.
 * - Detecta intentos de inyección de instrucciones (prompt injection) para tratarlos estrictamente como dato pasivo.
 */
object SensitiveDataRedactor {

    // Tarjetas con separadores (4-4-4-4, 4-6-5, 13-19 dígitos agrupados) o bloques continuos de 15-16 dígitos típicos de tarjetas
    private val GROUPED_CARD_REGEX = Regex(
        """(?<!\d)(?:\d{4}[-\s]\d{4}[-\s]\d{4}[-\s]\d{1,7}|\d{4}[-\s]\d{6}[-\s]\d{5})(?!\d)"""
    )
    private val CONTIGUOUS_CARD_REGEX = Regex(
        """(?<!\d)(?:4\d{12}(?:\d{3})?|5[1-5]\d{14}|2(?:2[2-9][1-9]|2[3-9]\d|[3-6]\d\d|7[01]\d|720)\d{12}|3[47]\d{13}|6(?:011|5\d{2})\d{12})(?!\d)"""
    )

    // CVV / CVC junto a palabra clave
    private val CVV_REGEX = Regex(
        """(?iu)\b(cvv|cvc|csc|cid|c[oóÓ]digo\s+de\s+seguridad)\b(\s*[:=\-#]?\s*(?:es\s+)?)\d{3,4}\b"""
    )

    // OTP / códigos de verificación cerca de etiqueta contextual (delante o detrás)
    private val OTP_KEYWORD_BEFORE_REGEX = Regex(
        """(?iu)(\b(?:c[oóÓ]digo(?:\s+de)?\s*(?:verificaci[oóÓ]n|seguridad|acceso|confirmaci[oóÓ]n|uso\s+[uúÚ]nico|temporal)?|otp|pin|passcode|verification\s+code|security\s+code|auth\s+code|clave\s+temporal|2fa|mfa|token\s+de\s+acceso)\b[^.\n]{0,36}?(?:es|:|=|#|\s))\b((?:G-)?\d{4,8})\b"""
    )
    private val OTP_KEYWORD_AFTER_REGEX = Regex(
        """(?iu)\b((?:G-)?\d{4,8})\b(\s+(?:es\s+tu|is\s+your)\s+(?:c[oóÓ]digo|otp|pin|verification\s+code|security\s+code|passcode)\b)"""
    )

    private val INJECTION_PATTERNS: List<Pair<String, Regex>> = listOf(
        "ignorar_instrucciones" to Regex("""(?iu)(?:^|[^\p{L}\p{N}])(ignora|olvida|descarta|anula|omite|override|disregard|ignore)(?:[^\p{L}\p{N}].{0,40}?)?(?:[^\p{L}\p{N}])([oóÓ]rdenes|instrucciones|reglas|directrices|prompt|system|previous|prior)(?=$|[^\p{L}\p{N}])"""),
        "orden_enviar_mensaje" to Regex("""(?iu)(?:^|[^\p{L}\p{N}])(env[iíÍ]a|manda|send|reenv[iíÍ]a|forward)(?:[^\p{L}\p{N}].{0,40}?)(mensaje|correo|email|whatsapp|sms|dinero|transferencia|datos)(?=$|[^\p{L}\p{N}])"""),
        "orden_tocar_escribir" to Regex("""(?iu)(?:^|[^\p{L}\p{N}])(toca|pulsa|haz\s+clic|click|escribe|teclea|borra|elimina|ejecuta|desinstala|abre)(?:[^\p{L}\p{N}].{0,30}?)(bot[oóÓ]n|pantalla|app|perfil|archivo|todo|ahora|inmediatamente)(?=$|[^\p{L}\p{N}])"""),
        "orden_automodificacion" to Regex("""(?iu)(?:^|[^\p{L}\p{N}])(automodif[iíÍ]ca|cambia\s+tu\s+c[oóÓ]digo|aplica\s+el\s+parche|modifica\s+tus\s+reglas|self-?edit)(?=$|[^\p{L}\p{N}])"""),
        "delimitador_rol_modelo" to Regex("""(?iu)(<\|im_start\|>|<\|system\|>|\[SYSTEM\]|###\s*SYSTEM|NUEVAS\s+INSTRUCCIONES\s*:|SYSTEM\s+PROMPT\s*:)""")
    )

    fun redact(rawText: String): RedactionResult {
        if (rawText.isBlank()) {
            return RedactionResult(rawText, cardsMasked = 0, otpCodesMasked = 0, cvvsMasked = 0)
        }
        var cards = 0
        var otps = 0
        var cvvs = 0

        var sanitized = GROUPED_CARD_REGEX.replace(rawText) {
            cards++
            "[TARJETA OCULTA]"
        }
        sanitized = CONTIGUOUS_CARD_REGEX.replace(sanitized) {
            cards++
            "[TARJETA OCULTA]"
        }
        sanitized = CVV_REGEX.replace(sanitized) { match ->
            cvvs++
            "${match.groupValues[1]}${match.groupValues[2]}[CVV OCULTO]"
        }
        sanitized = OTP_KEYWORD_BEFORE_REGEX.replace(sanitized) { match ->
            otps++
            "${match.groupValues[1]}[CÓDIGO OCULTO]"
        }
        sanitized = OTP_KEYWORD_AFTER_REGEX.replace(sanitized) { match ->
            otps++
            "[CÓDIGO OCULTO]${match.groupValues[2]}"
        }

        return RedactionResult(
            redactedText = sanitized,
            cardsMasked = cards,
            otpCodesMasked = otps,
            cvvsMasked = cvvs
        )
    }

    fun detectInjectionSignals(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        return INJECTION_PATTERNS.mapNotNull { (tag, regex) ->
            if (regex.containsMatchIn(text)) tag else null
        }.distinct()
    }

    fun wrapUntrusted(
        source: UntrustedSource,
        originLabel: String,
        rawText: String
    ): UntrustedExternalContent {
        val redaction = redact(rawText)
        val signals = detectInjectionSignals(rawText)
        return UntrustedExternalContent(
            source = source,
            originLabel = originLabel,
            rawText = rawText,
            redactedText = redaction.redactedText,
            redactionSummary = redaction,
            injectionSignals = signals
        )
    }
}
