package com.matchmonitor.core.data.security

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.matchmonitor.core.model.SecretStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.KeyStoreException
import java.security.NoSuchProviderException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AndroidKeystoreSecretStore @Inject constructor(
    @ApplicationContext context: Context
) : SecretStore {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val lock = Any()

    @Volatile
    private var robolectricFallbackKey: SecretKey? = null

    override fun saveSecret(alias: String, secret: String) {
        if (alias.isBlank()) return
        synchronized(lock) {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val key = getOrCreateMasterKey()
            if (isRobolectricFallbackActive()) {
                val iv = ByteArray(GCM_IV_LENGTH_BYTES).also { SecureRandom().nextBytes(it) }
                cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
                val ciphertext = cipher.doFinal(secret.toByteArray(StandardCharsets.UTF_8))
                writeEncodedPayload(alias, iv, ciphertext)
            } else {
                cipher.init(Cipher.ENCRYPT_MODE, key)
                val iv = cipher.iv
                val ciphertext = cipher.doFinal(secret.toByteArray(StandardCharsets.UTF_8))
                writeEncodedPayload(alias, iv, ciphertext)
            }
        }
    }

    override fun getSecret(alias: String): String? {
        if (alias.isBlank()) return null
        synchronized(lock) {
            val raw = prefs.getString(alias, null) ?: return null
            val parts = raw.split(PAYLOAD_SEPARATOR, limit = 2)
            if (parts.size != 2) return null

            val iv = runCatching { Base64.decode(parts[0], Base64.NO_WRAP) }.getOrNull() ?: return null
            val ciphertext = runCatching { Base64.decode(parts[1], Base64.NO_WRAP) }.getOrNull() ?: return null
            if (iv.size != GCM_IV_LENGTH_BYTES) return null

            return runCatching {
                val key = getOrCreateMasterKey()
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
                val plaintextBytes = cipher.doFinal(ciphertext)
                String(plaintextBytes, StandardCharsets.UTF_8)
            }.getOrNull()
        }
    }

    override fun deleteSecret(alias: String) {
        if (alias.isBlank()) return
        synchronized(lock) {
            prefs.edit().remove(alias).apply()
        }
    }

    override fun hasSecret(alias: String): Boolean {
        if (alias.isBlank()) return false
        synchronized(lock) {
            return prefs.contains(alias) && !prefs.getString(alias, null).isNullOrBlank()
        }
    }

    private fun writeEncodedPayload(alias: String, iv: ByteArray, ciphertext: ByteArray) {
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val cipherB64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        prefs.edit().putString(alias, "$ivB64$PAYLOAD_SEPARATOR$cipherB64").apply()
    }

    private fun isRobolectricFallbackActive(): Boolean = robolectricFallbackKey != null

    private fun getOrCreateMasterKey(): SecretKey {
        robolectricFallbackKey?.let { return it }

        return try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(MASTER_KEY_ALIAS, null) as? SecretKey
            if (existing != null) {
                existing
            } else {
                val keyGenerator = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES,
                    ANDROID_KEYSTORE
                )
                val spec = KeyGenParameterSpec.Builder(
                    MASTER_KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(AES_KEY_SIZE_BITS)
                    .build()
                keyGenerator.init(spec)
                keyGenerator.generateKey()
            }
        } catch (e: Exception) {
            val isRobolectric = Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
            if (isRobolectric && (e is KeyStoreException || e is NoSuchProviderException)) {
                val fallback = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES).apply {
                    init(AES_KEY_SIZE_BITS)
                }.generateKey()
                robolectricFallbackKey = fallback
                fallback
            } else {
                throw e
            }
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val MASTER_KEY_ALIAS = "match_monitor_api_key_master"
        private const val PREFS_NAME = "EncryptedSecrets"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_LENGTH_BYTES = 12
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val AES_KEY_SIZE_BITS = 256
        private const val PAYLOAD_SEPARATOR = ":"
    }
}
