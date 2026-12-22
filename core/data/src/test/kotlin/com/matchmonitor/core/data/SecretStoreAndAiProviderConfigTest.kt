package com.matchmonitor.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.matchmonitor.core.data.local.MatchMonitorDatabase
import com.matchmonitor.core.data.repository.DataAiProviderConfigRepository
import com.matchmonitor.core.data.security.AndroidKeystoreSecretStore
import com.matchmonitor.core.model.AiProviderConfig
import com.matchmonitor.core.model.AiProviderType
import dagger.Lazy
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SecretStoreAndAiProviderConfigTest {

    private lateinit var context: Context
    private lateinit var database: MatchMonitorDatabase
    private lateinit var secretStore: AndroidKeystoreSecretStore
    private lateinit var repo: DataAiProviderConfigRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("EncryptedSecrets", Context.MODE_PRIVATE)
            .edit().clear().commit()

        database = Room.inMemoryDatabaseBuilder(context, MatchMonitorDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        secretStore = AndroidKeystoreSecretStore(context)
        repo = DataAiProviderConfigRepository(
            databaseLazy = Lazy { database },
            secretStore = secretStore
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun secretStore_encryptsInPreferences_neverStoresPlaintext() {
        val secretKeyValue = "sk-test-super-secret-value-987654"
        secretStore.saveSecret("alias-1", secretKeyValue)

        assertTrue(secretStore.hasSecret("alias-1"))
        assertEquals(secretKeyValue, secretStore.getSecret("alias-1"))

        // Verify EncryptedSecrets prefs does NOT contain plaintext
        val rawPrefs = context.getSharedPreferences("EncryptedSecrets", Context.MODE_PRIVATE)
            .getString("alias-1", null)
        assertNotNull(rawPrefs)
        assertFalse(rawPrefs!!.contains(secretKeyValue))

        secretStore.deleteSecret("alias-1")
        assertFalse(secretStore.hasSecret("alias-1"))
        assertNull(secretStore.getSecret("alias-1"))
    }

    @Test
    fun aiProviderRepo_seedsDefaults_storesApiKeyOnlyInSecretStore_neverInRoom() = runTest {
        val initial = repo.getProviders()
        assertEquals(1, initial.size)
        val kaya = initial.single()
        assertEquals(DataAiProviderConfigRepository.DEFAULT_KAYA_ID, kaya.id)
        assertEquals("https://kayaai.ir/api/v1", kaya.baseUrl)
        assertEquals("deepseek/deepseek-v4.1-flash-1214", kaya.modelId)
        assertTrue(kaya.isEnabled)
        assertTrue(kaya.isDefault)
        assertEquals(DataAiProviderConfigRepository.DEFAULT_KAYA_ID, repo.getDefaultActiveProvider()?.id)

        val plainApiKey = "AIzaSyTestGeminiSecretKey123456"
        val addedGemini = AiProviderConfig(
            id = "gemini-custom",
            providerType = AiProviderType.GEMINI,
            displayName = "Google Gemini",
            baseUrl = "https://generativelanguage.googleapis.com",
            modelId = "gemini-2.5-flash",
            endpointPath = "v1beta/models/{modelId}:generateContent",
            authHeaderName = "x-goog-api-key",
            authScheme = "",
            isEnabled = true,
            isDefault = true,
            apiKeyAlias = "ai_key_gemini-custom"
        )
        repo.upsertProvider(addedGemini, plainApiKey)

        val defaultActive = repo.getDefaultActiveProvider()
        assertNotNull(defaultActive)
        assertEquals("gemini-custom", defaultActive?.id)
        assertEquals(plainApiKey, secretStore.getSecret(defaultActive!!.apiKeyAlias))

        // Verify raw SQLite table contains alias ONLY and zero occurrence of plainApiKey
        val cursor = database.openHelper.writableDatabase.query(
            "SELECT * FROM ai_provider_configs"
        )
        cursor.use {
            while (it.moveToNext()) {
                for (col in 0 until it.columnCount) {
                    val value = it.getString(col) ?: ""
                    assertFalse("Plain API key must NEVER appear in Room!", value.contains(plainApiKey))
                }
            }
        }

        // Upserting custom provider as default clears previous default
        val custom = AiProviderConfig(
            id = "custom-1",
            providerType = AiProviderType.CUSTOM,
            displayName = "Custom Local",
            baseUrl = "https://custom.example.com",
            modelId = "llama-3",
            endpointPath = "v1/chat/completions",
            authHeaderName = "Authorization",
            authScheme = "Bearer",
            isEnabled = true,
            isDefault = true,
            apiKeyAlias = "ai_key_custom-1"
        )
        repo.upsertProvider(custom, "custom-secret-key")
        assertEquals("custom-1", repo.getDefaultActiveProvider()?.id)

        // Delete removes both Room row and Keystore secret
        repo.deleteProvider("custom-1")
        assertFalse(secretStore.hasSecret("ai_key_custom-1"))
        assertTrue(repo.getProviders().none { it.id == "custom-1" })
    }
}
