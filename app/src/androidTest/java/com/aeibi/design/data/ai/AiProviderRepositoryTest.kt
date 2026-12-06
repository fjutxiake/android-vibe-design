package com.aeibi.design.data.ai

import androidx.test.core.app.ApplicationProvider
import com.aeibi.design.ai.provider.ProviderConfig
import com.aeibi.design.data.securestore.SecureStore
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class AiProviderRepositoryTest {

    private val secureStore = FakeSecureStore()
    private val repository = AiProviderRepository(ApplicationProvider.getApplicationContext(), secureStore)
    private val config = ProviderConfig(
        id = UUID.randomUUID().toString(),
        providerType = "openai-compatible",
        displayName = "Provider",
        endpoint = "https://api.example.com",
        models = listOf("model-1")
    )

    private class FakeSecureStore : SecureStore {
        private val values = mutableMapOf<String, String>()
        var readsEnabled = true

        override suspend fun put(key: String, value: String) {
            values[key] = value
        }

        override suspend fun get(key: String): String? {
            check(readsEnabled) { "Secure store cannot be read" }
            return values[key]
        }

        override suspend fun delete(key: String) {
            values.remove(key)
        }
    }

    @After
    fun removeProvider() = runBlocking {
        repository.deleteProvider(config.id)
    }

    @Test
    fun saveProvider_blankKey_preservesExistingStoredKeyWithoutReadingIt() = runBlocking {
        repository.saveProvider(config, "existing-key")
        secureStore.readsEnabled = false

        repository.saveProvider(config.copy(displayName = "Renamed"), "  ")

        secureStore.readsEnabled = true
        assertEquals("existing-key", repository.readApiKey(config.id))
    }

    @Test
    fun saveProvider_newKey_overridesStoredKey() = runBlocking {
        repository.saveProvider(config, "old-key")
        repository.saveProvider(config, "new-key")

        assertEquals("new-key", repository.readApiKey(config.id))
    }
}
