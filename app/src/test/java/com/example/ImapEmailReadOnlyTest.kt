package com.example

import com.example.mail.EmailChatIntent
import com.example.mail.EmailCommandParser
import com.example.mail.ImapCredentials
import com.example.mail.ImapReadOnlyConfig
import com.example.mail.ImapReadOnlyEmailClient
import com.example.mail.InMemoryEmailCredentialStore
import com.example.mail.maskEmail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImapEmailReadOnlyTest {

    @Test
    fun `imap config enforces Gmail 993 SSL and BODY PEEK without marking messages read`() {
        val props = ImapReadOnlyConfig.buildStrictReadOnlyProperties()

        assertEquals("imap.gmail.com", ImapReadOnlyConfig.HOST)
        assertEquals(993, ImapReadOnlyConfig.PORT)
        assertEquals("imaps", props.getProperty("mail.store.protocol"))
        assertEquals("imap.gmail.com", props.getProperty("mail.imaps.host"))
        assertEquals("993", props.getProperty("mail.imaps.port"))
        assertEquals("true", props.getProperty("mail.imaps.ssl.enable"))
        assertEquals("true", props.getProperty("mail.imaps.peek"))
    }

    @Test
    fun `read-only email client exposes zero send, reply, forward, or delete methods`() {
        val methodNames = ImapReadOnlyEmailClient::class.java.declaredMethods.map { it.name.lowercase() }
        val forbiddenTokens = listOf("sendmail", "sendmessage", "enviar", "delete", "borrar", "reply", "responder", "forward", "smtp", "expunge")

        for (name in methodNames) {
            assertFalse(
                "Método de escritura no permitido en ImapReadOnlyEmailClient: $name",
                name.startsWith("send") || forbiddenTokens.any { name.contains(it) }
            )
        }
        assertTrue(methodNames.any { it.startsWith("listunread") })
        assertTrue(methodNames.any { it.startsWith("searchbysenderorsubject") })
        assertTrue(methodNames.any { it.startsWith("readmessagebyuidornumber") })
    }

    @Test
    fun `email command parser recognizes unread, search, read and blocks write actions`() {
        assertTrue(EmailCommandParser.parse("Lee mis correos no leídos") is EmailChatIntent.ListUnread)

        val senderIntent = EmailCommandParser.parse("Busca correos de Amazon") as EmailChatIntent.Search
        assertEquals("Amazon", senderIntent.senderQuery)
        assertNull(senderIntent.subjectQuery)

        val subjectIntent = EmailCommandParser.parse("Busca correos sobre factura") as EmailChatIntent.Search
        assertNull(subjectIntent.senderQuery)
        assertEquals("factura", subjectIntent.subjectQuery)

        val readIntent = EmailCommandParser.parse("Resume el correo #3") as EmailChatIntent.ReadMessage
        assertEquals(3L, readIntent.indexOrUid)

        assertTrue(EmailCommandParser.parse("Envía un correo a Juan") is EmailChatIntent.ReadOnlyViolation)
        assertTrue(EmailCommandParser.parse("Borra el correo de ayer") is EmailChatIntent.ReadOnlyViolation)
    }

    @Test
    fun `credential store masks email metadata and never exposes plaintext password in metadata`() {
        val store = InMemoryEmailCredentialStore()
        store.saveCredentials("daniel.iglesias@gmail.com", "abcd efgh ijkl mnop")

        val meta = store.getMetadata()
        assertTrue(meta.configured)
        assertEquals("dan***@gmail.com", meta.maskedEmail)
        assertFalse(meta.maskedEmail.contains("abcdefghijklmnop"))
        assertEquals("abc***@dominio.es", maskEmail("abcdef@dominio.es"))

        val stored: ImapCredentials? = store.readCredentials()
        assertEquals("abcdefghijklmnop", stored?.appPassword)

        store.clearCredentials()
        assertFalse(store.getMetadata().configured)
        assertNull(store.readCredentials())
    }
}
