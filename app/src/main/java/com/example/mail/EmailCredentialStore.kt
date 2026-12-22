package com.example.mail

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class ImapCredentials(
    val email: String,
    val appPassword: String
)

data class EmailCredentialMetadata(
    val configured: Boolean,
    val maskedEmail: String = "",
    val storageBackend: String = "AndroidKeystore AES-256-GCM"
)

interface EmailCredentialStore {
    fun saveCredentials(email: String, appPassword: String)
    fun readCredentials(): ImapCredentials?
    fun clearCredentials()
    fun getMetadata(): EmailCredentialMetadata
}

/**
 * Almacén cifrado mediante Android Keystore (AES-256-GCM) para el correo y la contraseña de aplicación IMAP.
 * Nunca guarda secretos en texto plano, Room, repositorios ni logs.
 */
class AndroidKeystoreEmailCredentialStore(context: Context) : EmailCredentialStore {

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "aether_imap_credentials_aes256_gcm"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128

        private const val PREFS_NAME = "aether_email_keystore_prefs"
        private const val KEY_CIPHERTEXT = "imap_creds_ciphertext_b64"
        private const val KEY_IV = "imap_creds_iv_b64"
        private const val KEY_MASKED_EMAIL = "imap_masked_email"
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

    override fun saveCredentials(email: String, appPassword: String) {
        val cleanEmail = email.trim()
        val cleanPwd = appPassword.replace(" ", "").trim()
        require(cleanEmail.contains("@") && cleanEmail.length >= 5) {
            "Introduce un correo electrónico válido."
        }
        require(cleanPwd.length >= 8) {
            "Introduce una contraseña de aplicación válida (16 caracteres en Gmail)."
        }

        val payloadJson = JSONObject().apply {
            put("email", cleanEmail)
            put("appPassword", cleanPwd)
        }.toString()

        val key = getOrCreateSecretKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val encrypted = cipher.doFinal(payloadJson.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv

        prefs.edit()
            .putString(KEY_CIPHERTEXT, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString(KEY_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
            .putString(KEY_MASKED_EMAIL, maskEmail(cleanEmail))
            .apply()
    }

    override fun readCredentials(): ImapCredentials? {
        val ctB64 = prefs.getString(KEY_CIPHERTEXT, null) ?: return null
        val ivB64 = prefs.getString(KEY_IV, null) ?: return null
        return try {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val key = ks.getKey(KEY_ALIAS, null) as? SecretKey ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            val ct = Base64.decode(ctB64, Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            val json = JSONObject(String(cipher.doFinal(ct), Charsets.UTF_8))
            val email = json.optString("email").trim()
            val pwd = json.optString("appPassword").trim()
            if (email.isBlank() || pwd.isBlank()) null else ImapCredentials(email, pwd)
        } catch (_: Exception) {
            null
        }
    }

    override fun clearCredentials() {
        prefs.edit()
            .remove(KEY_CIPHERTEXT)
            .remove(KEY_IV)
            .remove(KEY_MASKED_EMAIL)
            .apply()
    }

    override fun getMetadata(): EmailCredentialMetadata {
        val hasCipher = !prefs.getString(KEY_CIPHERTEXT, null).isNullOrBlank()
        val masked = prefs.getString(KEY_MASKED_EMAIL, "").orEmpty()
        return EmailCredentialMetadata(
            configured = hasCipher,
            maskedEmail = if (hasCipher) masked else "",
            storageBackend = "AndroidKeystore AES-256-GCM"
        )
    }
}

fun maskEmail(email: String): String {
    val clean = email.trim()
    val atIdx = clean.indexOf('@')
    if (atIdx <= 1) return "***"
    val local = clean.substring(0, atIdx)
    val domain = clean.substring(atIdx)
    val visible = local.take(3)
    return "$visible***$domain"
}

class InMemoryEmailCredentialStore(
    initialCredentials: ImapCredentials? = null
) : EmailCredentialStore {
    private var creds: ImapCredentials? = initialCredentials

    override fun saveCredentials(email: String, appPassword: String) {
        val cleanEmail = email.trim()
        val cleanPwd = appPassword.replace(" ", "").trim()
        require(cleanEmail.contains("@") && cleanEmail.length >= 5) { "Introduce un correo electrónico válido." }
        require(cleanPwd.length >= 8) { "Introduce una contraseña de aplicación válida." }
        creds = ImapCredentials(cleanEmail, cleanPwd)
    }

    override fun readCredentials(): ImapCredentials? = creds

    override fun clearCredentials() {
        creds = null
    }

    override fun getMetadata(): EmailCredentialMetadata {
        val current = creds
        return EmailCredentialMetadata(
            configured = current != null,
            maskedEmail = current?.let { maskEmail(it.email) }.orEmpty(),
            storageBackend = "InMemoryTestStore"
        )
    }
}
