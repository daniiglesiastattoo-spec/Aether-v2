package com.example.evolution

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.model.GitHubRepoConfig
import com.example.model.GitHubTokenMetadata
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface GitHubTokenStore {
    fun saveToken(token: String, expiresAtIso: String = "")
    fun readToken(): String?
    fun clearToken()
    fun getTokenMetadata(): GitHubTokenMetadata
    fun saveRepoConfig(config: GitHubRepoConfig)
    fun getRepoConfig(): GitHubRepoConfig
}

/**
 * Almacén cifrado mediante Android Keystore (AES-256-GCM) para el token fine-grained de GitHub.
 * Nunca guarda el token en claro ni en Room ni en .env ni en registros de auditoría.
 */
class AndroidKeystoreGitHubTokenStore(context: Context) : GitHubTokenStore {

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "aether_github_pat_aes256_gcm"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128

        private const val PREFS_NAME = "aether_github_keystore_prefs"
        private const val KEY_CIPHERTEXT = "pat_ciphertext_b64"
        private const val KEY_IV = "pat_iv_b64"
        private const val KEY_MASKED = "pat_masked"
        private const val KEY_EXPIRES = "pat_expires_iso"
        private const val KEY_REPO_OWNER = "repo_owner"
        private const val KEY_REPO_NAME = "repo_name"
        private const val KEY_BASE_BRANCH = "repo_base_branch"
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

    private fun maskToken(raw: String): String {
        val clean = raw.trim()
        if (clean.length <= 8) return "****"
        return "${clean.take(6)}...${clean.takeLast(4)}"
    }

    override fun saveToken(token: String, expiresAtIso: String) {
        val clean = token.trim()
        require(clean.isNotBlank()) { "El token de GitHub no puede estar vacío." }

        val key = getOrCreateSecretKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val encrypted = cipher.doFinal(clean.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv

        prefs.edit()
            .putString(KEY_CIPHERTEXT, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString(KEY_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
            .putString(KEY_MASKED, maskToken(clean))
            .putString(KEY_EXPIRES, expiresAtIso.trim())
            .apply()
    }

    override fun readToken(): String? {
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

    override fun clearToken() {
        prefs.edit()
            .remove(KEY_CIPHERTEXT)
            .remove(KEY_IV)
            .remove(KEY_MASKED)
            .remove(KEY_EXPIRES)
            .apply()
    }

    override fun getTokenMetadata(): GitHubTokenMetadata {
        val hasCipher = !prefs.getString(KEY_CIPHERTEXT, null).isNullOrBlank()
        val masked = prefs.getString(KEY_MASKED, "").orEmpty()
        val expires = prefs.getString(KEY_EXPIRES, "").orEmpty()
        return GitHubTokenMetadata(
            configured = hasCipher,
            maskedPreview = if (hasCipher) masked else "",
            expiresAtIso = expires,
            storageBackend = "AndroidKeystore AES-256-GCM"
        )
    }

    override fun saveRepoConfig(config: GitHubRepoConfig) {
        prefs.edit()
            .putString(KEY_REPO_OWNER, config.owner.trim().ifBlank { "DaniIglesias" })
            .putString(KEY_REPO_NAME, config.repo.trim().ifBlank { "Aether-v2" })
            .putString(KEY_BASE_BRANCH, config.baseBranch.trim().ifBlank { "main" })
            .apply()
    }

    override fun getRepoConfig(): GitHubRepoConfig {
        return GitHubRepoConfig(
            owner = prefs.getString(KEY_REPO_OWNER, "DaniIglesias").orEmpty().ifBlank { "DaniIglesias" },
            repo = prefs.getString(KEY_REPO_NAME, "Aether-v2").orEmpty().ifBlank { "Aether-v2" },
            baseBranch = prefs.getString(KEY_BASE_BRANCH, "main").orEmpty().ifBlank { "main" }
        )
    }
}

/**
 * Implementación en memoria para pruebas unitarias JVM deterministas sin Android Keystore.
 */
class InMemoryGitHubTokenStore(
    initialToken: String? = null,
    initialExpiresAtIso: String = "",
    initialRepoConfig: GitHubRepoConfig = GitHubRepoConfig()
) : GitHubTokenStore {

    private var tokenValue: String? = initialToken?.takeIf { it.isNotBlank() }
    private var expiresIso: String = initialExpiresAtIso
    private var repoConfig: GitHubRepoConfig = initialRepoConfig

    override fun saveToken(token: String, expiresAtIso: String) {
        val clean = token.trim()
        require(clean.isNotBlank()) { "El token de GitHub no puede estar vacío." }
        tokenValue = clean
        expiresIso = expiresAtIso.trim()
    }

    override fun readToken(): String? = tokenValue

    override fun clearToken() {
        tokenValue = null
        expiresIso = ""
    }

    override fun getTokenMetadata(): GitHubTokenMetadata {
        val tok = tokenValue
        val masked = if (tok.isNullOrBlank()) "" else if (tok.length <= 8) "****" else "${tok.take(6)}...${tok.takeLast(4)}"
        return GitHubTokenMetadata(
            configured = !tok.isNullOrBlank(),
            maskedPreview = masked,
            expiresAtIso = expiresIso,
            storageBackend = "InMemoryTestStore"
        )
    }

    override fun saveRepoConfig(config: GitHubRepoConfig) {
        repoConfig = config
    }

    override fun getRepoConfig(): GitHubRepoConfig = repoConfig
}
