package com.example.mail

import com.example.security.SensitiveDataRedactor
import com.example.security.UntrustedExternalContent
import com.example.security.UntrustedSource
import com.sun.mail.imap.IMAPFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Properties
import javax.mail.AuthenticationFailedException
import javax.mail.Flags
import javax.mail.Folder
import javax.mail.Message
import javax.mail.MessagingException
import javax.mail.Multipart
import javax.mail.Part
import javax.mail.Session
import javax.mail.UIDFolder
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeUtility
import javax.mail.search.AndTerm
import javax.mail.search.FlagTerm
import javax.mail.search.FromStringTerm
import javax.mail.search.OrTerm
import javax.mail.search.SearchTerm
import javax.mail.search.SubjectTerm

data class EmailSummaryItem(
    val uid: Long,
    val messageNumber: Int,
    val from: String,
    val subject: String,
    val sentDateLabel: String,
    val isUnread: Boolean
)

data class EmailDetailContent(
    val uid: Long,
    val messageNumber: Int,
    val from: String,
    val subject: String,
    val sentDateLabel: String,
    val untrustedContent: UntrustedExternalContent
)

sealed class EmailChatIntent {
    data class ListUnread(val limit: Int = 12) : EmailChatIntent()
    data class Search(val senderQuery: String? = null, val subjectQuery: String? = null) : EmailChatIntent()
    data class ReadMessage(val indexOrUid: Long) : EmailChatIntent()
    data class ReadOnlyViolation(val actionRequested: String) : EmailChatIntent()
}

object EmailCommandParser {

    fun parse(text: String): EmailChatIntent? {
        val raw = text.trim()
        val lower = raw.lowercase(Locale.ROOT)
        val mentionsMail = lower.contains("correo") || lower.contains("correos") ||
            lower.contains("email") || lower.contains("e-mail") || lower.contains("gmail") ||
            lower.contains("bandeja") || lower.contains("inbox")
        if (!mentionsMail) return null

        // Rechazar explícitamente envío o borrado de correo: esta integración es estrictamente SOLO LECTURA
        val asksSendOrDelete = Regex("""\b(env[ií]a|enviar|manda|mandar|responde|responder|borra|borrar|elimina|eliminar|archiva|marca\s+como)\b""")
            .containsMatchIn(lower)
        if (asksSendOrDelete && !lower.contains("no le") && !lower.contains("sin leer") && !lower.contains("busca")) {
            return EmailChatIntent.ReadOnlyViolation(raw)
        }

        // Leer o resumir un correo específico (#N, correo N, primer correo...)
        val readByNumber = Regex("""(?i)(?:lee|leer|abre|abrir|resume|resumir|muestra|ver)\s+(?:el\s+)?(?:correo|email|mensaje)\s*(?:#|n[uú]mero\s*)?(\d+)\b""")
            .find(raw)
        if (readByNumber != null) {
            val num = readByNumber.groupValues[1].toLongOrNull()
            if (num != null && num > 0) return EmailChatIntent.ReadMessage(num)
        }
        if (Regex("""(?i)(?:lee|leer|resume|resumir)\s+(?:el\s+)?(?:primer|[uú]ltimo)\s+(?:correo|email)\b""").containsMatchIn(lower)) {
            return EmailChatIntent.ReadMessage(1L)
        }

        // Buscar por remitente
        val senderMatch = Regex("""(?i)(?:busca|buscar|filtra|filtrar|ver|muestra|mostrar)?\s*(?:correos?|emails?)\s+(?:de|del\s+remitente|enviados\s+por)\s+([^\n?]+)""")
            .find(raw)
        if (senderMatch != null) {
            val query = senderMatch.groupValues[1].trim().trim('"', '\'', '.', '?', '!')
            if (query.isNotBlank() && !query.equals("entrada", ignoreCase = true)) {
                return EmailChatIntent.Search(senderQuery = query, subjectQuery = null)
            }
        }

        // Buscar por asunto
        val subjectMatch = Regex("""(?i)(?:busca|buscar|filtra|filtrar|ver|muestra|mostrar)?\s*(?:correos?|emails?)\s+(?:sobre|con\s+asunto|acerca\s+de|del\s+tema)\s+([^\n?]+)""")
            .find(raw)
        if (subjectMatch != null) {
            val query = subjectMatch.groupValues[1].trim().trim('"', '\'', '.', '?', '!')
            if (query.isNotBlank()) {
                return EmailChatIntent.Search(senderQuery = null, subjectQuery = query)
            }
        }

        // Listar no leídos o bandeja general
        if (lower.contains("no le") || lower.contains("sin leer") || lower.contains("lee mi correo") ||
            lower.contains("leer mi correo") || lower.contains("lee mis correos") ||
            lower.contains("leer mis correos") || lower.contains("revisa mi correo") ||
            lower.contains("lista correos") || lower.contains("listar correos") ||
            lower.contains("bandeja de entrada")
        ) {
            return EmailChatIntent.ListUnread()
        }

        return null
    }
}

object ImapReadOnlyConfig {
    const val HOST = "imap.gmail.com"
    const val PORT = 993
    const val PROTOCOL = "imaps"
    const val FOLDER_INBOX = "INBOX"

    fun buildStrictReadOnlyProperties(): Properties {
        return Properties().apply {
            put("mail.store.protocol", PROTOCOL)
            put("mail.imaps.host", HOST)
            put("mail.imaps.port", PORT.toString())
            put("mail.imaps.ssl.enable", "true")
            put("mail.imaps.ssl.checkserveridentity", "true")
            // BODY.PEEK obligatorio: nunca marca mensajes como leídos al leer encabezados o cuerpo
            put("mail.imaps.peek", "true")
            put("mail.imaps.connectiontimeout", "12000")
            put("mail.imaps.timeout", "15000")
            put("mail.imaps.writetimeout", "12000")
        }
    }
}

/**
 * Cliente IMAP estrictamente SOLO LECTURA para Gmail (`imap.gmail.com:993` SSL).
 * - Abre siempre las carpetas en `Folder.READ_ONLY`.
 * - Usa `mail.imaps.peek = true` (`BODY.PEEK`) para no alterar el estado `\Seen`.
 * - No expone ningún método de envío (SMTP), borrado ni modificación de banderas.
 */
class ImapReadOnlyEmailClient(
    private val credentialStore: EmailCredentialStore
) {

    suspend fun testConnection(): Result<String> = withContext(Dispatchers.IO) {
        val creds = credentialStore.readCredentials()
            ?: return@withContext Result.failure(
                IllegalStateException("No hay credenciales de correo configuradas en Android Keystore.")
            )
        executeWithInboxReadOnly(creds) { folder ->
            val unreadCount = runCatching { folder.unreadMessageCount }.getOrDefault(0)
            val totalCount = runCatching { folder.messageCount }.getOrDefault(0)
            "Conexión IMAP SSL verificada en modo SOLO LECTURA (${maskEmail(creds.email)}). Mensajes totales: $totalCount, sin leer: $unreadCount."
        }
    }

    suspend fun listUnread(limit: Int = 12): Result<List<EmailSummaryItem>> = withContext(Dispatchers.IO) {
        val creds = credentialStore.readCredentials()
            ?: return@withContext Result.failure(
                IllegalStateException("Configura tu correo y contraseña de aplicación de Gmail en Sistema antes de leer correos.")
            )
        executeWithInboxReadOnly(creds) { folder ->
            val unreadTerm = FlagTerm(Flags(Flags.Flag.SEEN), false)
            val matches = folder.search(unreadTerm)
            extractSummariesNewestFirst(folder, matches, limit, forceUnread = true)
        }
    }

    suspend fun searchBySenderOrSubject(
        senderQuery: String? = null,
        subjectQuery: String? = null,
        limit: Int = 12
    ): Result<List<EmailSummaryItem>> = withContext(Dispatchers.IO) {
        val creds = credentialStore.readCredentials()
            ?: return@withContext Result.failure(
                IllegalStateException("Configura tu correo y contraseña de aplicación de Gmail en Sistema antes de buscar correos.")
            )
        val term = buildSearchTerm(senderQuery, subjectQuery)
            ?: return@withContext Result.failure(
                IllegalArgumentException("Debes indicar al menos un remitente o asunto para buscar.")
            )
        executeWithInboxReadOnly(creds) { folder ->
            val matches = folder.search(term)
            extractSummariesNewestFirst(folder, matches, limit)
        }
    }

    suspend fun readMessageByUidOrNumber(uidOrMsgNumber: Long): Result<EmailDetailContent> = withContext(Dispatchers.IO) {
        val creds = credentialStore.readCredentials()
            ?: return@withContext Result.failure(
                IllegalStateException("Configura tu correo y contraseña de aplicación de Gmail en Sistema antes de leer mensajes.")
            )
        executeWithInboxReadOnly(creds) { folder ->
            val imapFolder = folder as? IMAPFolder
            val msg: Message? = (if (imapFolder != null) {
                runCatching { imapFolder.getMessageByUID(uidOrMsgNumber) }.getOrNull()
            } else {
                null
            }) ?: if (uidOrMsgNumber in 1..folder.messageCount.toLong()) {
                folder.getMessage(uidOrMsgNumber.toInt())
            } else {
                null
            }

            if (msg == null) {
                throw NoSuchElementException("No se encontró el correo con identificador $uidOrMsgNumber en INBOX.")
            }

            val fromStr = formatFrom(msg)
            val subjectStr = decodeMimeHeader(msg.subject) ?: "(Sin asunto)"
            val dateStr = formatDate(msg.sentDate ?: msg.receivedDate)
            val resolvedUid = (folder as? UIDFolder)?.getUID(msg) ?: msg.messageNumber.toLong()
            val bodyText = extractPlainTextFromPart(msg, depth = 0).trim()

            val fullRaw = buildString {
                append("De: $fromStr\n")
                append("Asunto: $subjectStr\n")
                append("Fecha: $dateStr\n\n")
                append(bodyText.ifBlank { "(Mensaje sin cuerpo de texto legible)" })
            }
            val untrusted = SensitiveDataRedactor.wrapUntrusted(
                source = UntrustedSource.EMAIL,
                originLabel = "$fromStr • $subjectStr",
                rawText = fullRaw
            )

            EmailDetailContent(
                uid = resolvedUid,
                messageNumber = msg.messageNumber,
                from = fromStr,
                subject = subjectStr,
                sentDateLabel = dateStr,
                untrustedContent = untrusted
            )
        }
    }

    fun buildSearchTerm(senderQuery: String?, subjectQuery: String?): SearchTerm? {
        val cleanSender = senderQuery?.trim()?.takeIf { it.isNotBlank() }
        val cleanSubject = subjectQuery?.trim()?.takeIf { it.isNotBlank() }
        return when {
            cleanSender != null && cleanSubject != null ->
                AndTerm(FromStringTerm(cleanSender), SubjectTerm(cleanSubject))
            cleanSender != null ->
                OrTerm(FromStringTerm(cleanSender), SubjectTerm(cleanSender))
            cleanSubject != null ->
                SubjectTerm(cleanSubject)
            else -> null
        }
    }

    private fun <T> executeWithInboxReadOnly(
        creds: ImapCredentials,
        block: (Folder) -> T
    ): Result<T> {
        var store: javax.mail.Store? = null
        var inbox: Folder? = null
        return try {
            val props = ImapReadOnlyConfig.buildStrictReadOnlyProperties()
            val session = Session.getInstance(props)
            store = session.getStore(ImapReadOnlyConfig.PROTOCOL)
            store.connect(ImapReadOnlyConfig.HOST, ImapReadOnlyConfig.PORT, creds.email, creds.appPassword)
            inbox = store.getFolder(ImapReadOnlyConfig.FOLDER_INBOX)
            // Estrictamente READ_ONLY: impide cambios de estado o borrado en servidor
            inbox.open(Folder.READ_ONLY)
            val out = block(inbox)
            Result.success(out)
        } catch (e: AuthenticationFailedException) {
            Result.failure(
                Exception("Autenticación IMAP fallida (AuthenticationFailedException): verifica el correo, la verificación en 2 pasos, el acceso IMAP y la contraseña de aplicación de 16 caracteres. Detalle real: ${e.message ?: "credenciales rechazadas"}")
            )
        } catch (e: MessagingException) {
            Result.failure(
                Exception("Error IMAP real (${e::class.java.simpleName}): ${e.message ?: "fallo de conexión con imap.gmail.com:993"}")
            )
        } catch (e: Exception) {
            Result.failure(
                Exception("${e::class.java.simpleName}: ${e.message ?: "error inesperado leyendo IMAP"}")
            )
        } finally {
            runCatching {
                if (inbox != null && inbox.isOpen) {
                    inbox.close(false) // false = NO expunge
                }
            }
            runCatching { store?.close() }
        }
    }

    private fun extractSummariesNewestFirst(
        folder: Folder,
        messages: Array<Message>,
        limit: Int,
        forceUnread: Boolean = false
    ): List<EmailSummaryItem> {
        val uidFolder = folder as? UIDFolder
        return messages
            .sortedByDescending { it.messageNumber }
            .take(limit.coerceIn(1, 30))
            .map { msg ->
                val uid = runCatching { uidFolder?.getUID(msg) }.getOrNull() ?: msg.messageNumber.toLong()
                val unseen = if (forceUnread) true else !runCatching { msg.isSet(Flags.Flag.SEEN) }.getOrDefault(false)
                val rawSubject = decodeMimeHeader(msg.subject) ?: "(Sin asunto)"
                val safeSubject = SensitiveDataRedactor.redact(rawSubject).redactedText
                EmailSummaryItem(
                    uid = uid,
                    messageNumber = msg.messageNumber,
                    from = formatFrom(msg),
                    subject = safeSubject,
                    sentDateLabel = formatDate(msg.sentDate ?: msg.receivedDate),
                    isUnread = unseen
                )
            }
    }

    private fun formatFrom(msg: Message): String {
        val first = runCatching { msg.from?.firstOrNull() }.getOrNull() ?: return "(Remitente desconocido)"
        return if (first is InternetAddress) {
            val personal = decodeMimeHeader(first.personal)
            val addr = first.address.orEmpty()
            if (!personal.isNullOrBlank()) "$personal <$addr>" else addr
        } else {
            decodeMimeHeader(first.toString()) ?: "(Remitente desconocido)"
        }
    }

    private fun decodeMimeHeader(value: String?): String? {
        if (value.isNullOrBlank()) return null
        return runCatching { MimeUtility.decodeText(value) }.getOrDefault(value)
    }

    private fun formatDate(date: Date?): String {
        if (date == null) return "Fecha desconocida"
        return SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(date)
    }

    internal fun stripHtmlToReadableText(html: String): String {
        return html
            .replace(Regex("""(?is)<(script|style)[^>]*>.*?</\1>"""), " ")
            .replace(Regex("""(?i)<br\s*/?>|</p>|</div>|</tr>|</li>"""), "\n")
            .replace(Regex("""<[^>]+>"""), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace(Regex("""[ \t]{2,}"""), " ")
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()
    }

    private fun extractPlainTextFromPart(part: Part, depth: Int): String {
        if (depth > 8) return ""
        return try {
            when {
                part.isMimeType("text/plain") -> {
                    (part.content as? String).orEmpty()
                }
                part.isMimeType("text/html") -> {
                    stripHtmlToReadableText((part.content as? String).orEmpty())
                }
                part.isMimeType("multipart/*") -> {
                    val mp = part.content as? Multipart ?: return ""
                    var plainCandidate: String? = null
                    var htmlFallback: String? = null
                    for (i in 0 until mp.count) {
                        val bp = mp.getBodyPart(i)
                        val extracted = extractPlainTextFromPart(bp, depth + 1)
                        if (extracted.isNotBlank()) {
                            if (bp.isMimeType("text/plain")) {
                                plainCandidate = listOfNotNull(plainCandidate, extracted).joinToString("\n")
                            } else if (htmlFallback == null) {
                                htmlFallback = extracted
                            }
                        }
                    }
                    plainCandidate ?: htmlFallback.orEmpty()
                }
                else -> ""
            }
        } catch (_: Exception) {
            ""
        }
    }
}
