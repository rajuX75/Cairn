package com.cairn.core.network.auth

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.cairn.core.common.Redacted
import com.cairn.domain.model.TokenStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

interface HuggingFaceTokenStore {
    fun observeTokenStatus(): Flow<TokenStatus>
    fun readToken(): Redacted<String>?
    fun writeToken(token: Redacted<String>, username: String?, verifiedAtMillis: Long)
    fun clearToken()
}

/**
 * Hardware-backed Android Keystore AES-256-GCM token store.
 *
 * Security invariants (AGENTS.md §1, §7):
 * - Plaintext token is never written to SharedPreferences, Room, or logs.
 * - `cairn_secure_prefs.xml` is excluded from Android Auto Backup and device transfer rules.
 * - Token values are wrapped in [Redacted] across all call sites.
 */
@Singleton
class AndroidKeystoreTokenStore @Inject constructor(@ApplicationContext context: Context) : HuggingFaceTokenStore {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_FILE_NAME, Context.MODE_PRIVATE)

    private val statusFlow = MutableStateFlow(loadStatus())

    override fun observeTokenStatus(): Flow<TokenStatus> = statusFlow.asStateFlow()

    override fun readToken(): Redacted<String>? {
        val encodedCiphertext = prefs.getString(KEY_CIPHERTEXT, null) ?: return null
        val encodedIv = prefs.getString(KEY_IV, null) ?: return null
        return try {
            val secretKey = getOrCreateSecretKey()
            val ciphertext = Base64.decode(encodedCiphertext, Base64.NO_WRAP)
            val iv = Base64.decode(encodedIv, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            val plaintext = String(cipher.doFinal(ciphertext), Charsets.UTF_8).trim()
            if (plaintext.isEmpty()) null else Redacted(plaintext)
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    override fun writeToken(token: Redacted<String>, username: String?, verifiedAtMillis: Long) {
        val raw = token.expose().trim()
        require(raw.isNotEmpty()) { "Token must not be blank" }

        val secretKey = getOrCreateSecretKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val ciphertext = cipher.doFinal(raw.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv

        prefs.edit()
            .putString(KEY_CIPHERTEXT, Base64.encodeToString(ciphertext, Base64.NO_WRAP))
            .putString(KEY_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
            .putString(KEY_USERNAME, username)
            .putLong(KEY_VERIFIED_AT, verifiedAtMillis)
            .apply()

        statusFlow.value = TokenStatus(
            isConfigured = true,
            username = username,
            verifiedAtMillis = verifiedAtMillis,
        )
    }

    override fun clearToken() {
        prefs.edit()
            .remove(KEY_CIPHERTEXT)
            .remove(KEY_IV)
            .remove(KEY_USERNAME)
            .remove(KEY_VERIFIED_AT)
            .apply()
        statusFlow.value = TokenStatus(isConfigured = false)
    }

    private fun loadStatus(): TokenStatus {
        val configured = prefs.contains(KEY_CIPHERTEXT) && prefs.contains(KEY_IV)
        if (!configured) return TokenStatus(isConfigured = false)
        val verifiedAt = prefs.getLong(KEY_VERIFIED_AT, 0L).takeIf { it > 0L }
        return TokenStatus(
            isConfigured = true,
            username = prefs.getString(KEY_USERNAME, null),
            verifiedAtMillis = verifiedAt,
        )
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        const val PREFS_FILE_NAME = "cairn_secure_prefs"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "cairn_hf_token_aes_gcm_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128

        private const val KEY_CIPHERTEXT = "hf_token_ct"
        private const val KEY_IV = "hf_token_iv"
        private const val KEY_USERNAME = "hf_username"
        private const val KEY_VERIFIED_AT = "hf_verified_at"
    }
}
