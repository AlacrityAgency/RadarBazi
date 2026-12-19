package com.matchmonitor.core.ai.adapter

import com.matchmonitor.core.ai.network.AiJsonProvider
import com.matchmonitor.core.ai.network.AiNetworkModule
import com.matchmonitor.core.model.AiCompletionRequest
import com.matchmonitor.core.model.AiMessage
import com.matchmonitor.core.model.AiProviderConfig
import com.matchmonitor.core.model.AiProviderType
import com.matchmonitor.core.model.ChatRole
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AiAdaptersMockWebServerTest {

    private lateinit var server: MockWebServer
    private lateinit var openAiAdapter: OpenAiAdapter
    private lateinit var geminiAdapter: GeminiAdapter
    private lateinit var claudeAdapter: ClaudeAdapter
    private lateinit var customAdapter: CustomEndpointAdapter

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val api = AiNetworkModule.createApiForTest()
        openAiAdapter = OpenAiAdapter(api)
        geminiAdapter = GeminiAdapter(api)
        claudeAdapter = ClaudeAdapter(api)
        customAdapter = CustomEndpointAdapter(api)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `AiOkHttpClient has no disk cache and no logging interceptors`() {
        val client = AiNetworkModule.provideAiOkHttpClient()
        assertNull("Disk cache must be null to protect Live mode", client.cache)
        assertTrue("No Logcat interceptors may be attached", client.interceptors.isEmpty())
        assertTrue("No Logcat network interceptors may be attached", client.networkInterceptors.isEmpty())
    }

    @Test
    fun `OpenAiAdapter sends exact endpoint, bearer header, and JSON payload`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"id":"chatcmpl-1","model":"gpt-4o-mini","choices":[{"message":{"role":"assistant","content":"نتیجه تحلیل اوپن‌ای‌آی"}}]}""")
        )

        val config = AiProviderConfig(
            id = "openai-1",
            providerType = AiProviderType.OPENAI,
            displayName = "OpenAI",
            baseUrl = server.url("/v1").toString(),
            modelId = "gpt-4o-mini",
            endpointPath = "v1/chat/completions",
            authHeaderName = "Authorization",
            authScheme = "Bearer",
            temperature = 0.2,
            maxTokens = 1024,
            apiKeyAlias = "openai_key"
        )

        val res = openAiAdapter.complete(
            config = config,
            apiKey = "sk-test-secret-999",
            request = AiCompletionRequest(
                systemPrompt = "You are a strict analyzer.",
                messages = listOf(AiMessage(ChatRole.USER, "تحلیل کن"))
            )
        )

        assertTrue(res.isSuccess)
        assertEquals("نتیجه تحلیل اوپن‌ای‌آی", res.content)
        assertEquals("gpt-4o-mini", res.modelUsed)
        assertEquals(200, res.httpStatusCode)

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/v1/chat/completions", recorded.path)
        assertEquals("Bearer sk-test-secret-999", recorded.getHeader("Authorization"))

        val body = AiJsonProvider.json.parseToJsonElement(recorded.body.readUtf8()).jsonObject
        assertEquals("gpt-4o-mini", body["model"]?.jsonPrimitive?.content)
        assertEquals(0.2, body["temperature"]?.jsonPrimitive?.content?.toDouble() ?: -1.0, 1e-6)
        assertEquals(1024, body["max_tokens"]?.jsonPrimitive?.content?.toInt())
        val messages = body["messages"]?.jsonArray!!
        assertEquals(2, messages.size)
        assertEquals("system", messages[0].jsonObject["role"]?.jsonPrimitive?.content)
        assertEquals("user", messages[1].jsonObject["role"]?.jsonPrimitive?.content)
    }

    @Test
    fun `OpenAiAdapter testConnection redacts API key on HTTP 401 failure`() = runTest {
        val secretKey = "sk-super-secret-leak-check"
        server.enqueue(
            MockResponse()
                .setResponseCode(401)
                .setBody("""{"error":{"message":"Incorrect API key provided: $secretKey"}}""")
        )

        val config = AiProviderConfig(
            id = "openai-1",
            providerType = AiProviderType.OPENAI,
            displayName = "OpenAI",
            baseUrl = server.url("/").toString(),
            modelId = "gpt-4o-mini",
            endpointPath = "v1/chat/completions",
            authHeaderName = "Authorization",
            authScheme = "Bearer",
            apiKeyAlias = "openai_key"
        )

        val testResult = openAiAdapter.testConnection(config, secretKey)
        assertFalse(testResult.isSuccess)
        assertEquals(401, testResult.httpStatusCode)
        assertFalse("API key must NEVER leak in error message", testResult.message.contains(secretKey))
    }

    @Test
    fun `GeminiAdapter substitutes modelId, deduplicates v1beta, uses x-goog-api-key, and parses candidates`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"candidates":[{"content":{"parts":[{"text":"پاسخ جمنای"}]}}],"modelVersion":"gemini-2.5-flash"}""")
        )

        val config = AiProviderConfig(
            id = "gemini-1",
            providerType = AiProviderType.GEMINI,
            displayName = "Gemini",
            baseUrl = server.url("/v1beta").toString(),
            modelId = "gemini-2.5-flash",
            endpointPath = "v1beta/models/{modelId}:generateContent",
            authHeaderName = "x-goog-api-key",
            authScheme = "",
            temperature = 0.15,
            maxTokens = 2048,
            apiKeyAlias = "gem_key"
        )

        val res = geminiAdapter.complete(
            config = config,
            apiKey = "AIza-test-gemini-key",
            request = AiCompletionRequest(
                systemPrompt = "System rules",
                messages = listOf(
                    AiMessage(ChatRole.USER, "Q1?"),
                    AiMessage(ChatRole.ASSISTANT, "A1"),
                    AiMessage(ChatRole.USER, "Q2?")
                )
            )
        )

        assertTrue(res.isSuccess)
        assertEquals("پاسخ جمنای", res.content)

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/v1beta/models/gemini-2.5-flash:generateContent", recorded.path)
        assertEquals("AIza-test-gemini-key", recorded.getHeader("x-goog-api-key"))

        val body = AiJsonProvider.json.parseToJsonElement(recorded.body.readUtf8()).jsonObject
        val sysText = body["systemInstruction"]!!.jsonObject["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        assertEquals("System rules", sysText)

        val contents = body["contents"]!!.jsonArray
        assertEquals(3, contents.size)
        assertEquals("user", contents[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("model", contents[1].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("user", contents[2].jsonObject["role"]!!.jsonPrimitive.content)

        val genCfg = body["generationConfig"]!!.jsonObject
        assertEquals(2048, genCfg["maxOutputTokens"]!!.jsonPrimitive.content.toInt())
    }

    @Test
    fun `ClaudeAdapter sends x-api-key, anthropic-version, and parses content array`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"id":"msg_1","model":"claude-sonnet-4-20250514","content":[{"type":"text","text":"پاسخ کلود"}]}""")
        )

        val config = AiProviderConfig(
            id = "claude-1",
            providerType = AiProviderType.CLAUDE,
            displayName = "Claude",
            baseUrl = server.url("/").toString(),
            modelId = "claude-sonnet-4-20250514",
            endpointPath = "v1/messages",
            authHeaderName = "x-api-key",
            authScheme = "",
            temperature = 0.1,
            maxTokens = 1500,
            apiKeyAlias = "claude_key"
        )

        val res = claudeAdapter.complete(
            config = config,
            apiKey = "sk-ant-test-123",
            request = AiCompletionRequest(
                systemPrompt = "Claude system prompt",
                messages = listOf(AiMessage(ChatRole.USER, "تحلیل"))
            )
        )

        assertTrue(res.isSuccess)
        assertEquals("پاسخ کلود", res.content)

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/v1/messages", recorded.path)
        assertEquals("sk-ant-test-123", recorded.getHeader("x-api-key"))
        assertEquals("2023-06-01", recorded.getHeader("anthropic-version"))

        val body = AiJsonProvider.json.parseToJsonElement(recorded.body.readUtf8()).jsonObject
        assertEquals("claude-sonnet-4-20250514", body["model"]!!.jsonPrimitive.content)
        assertEquals("Claude system prompt", body["system"]!!.jsonPrimitive.content)
        assertEquals(1500, body["max_tokens"]!!.jsonPrimitive.content.toInt())
    }

    @Test
    fun `CustomEndpointAdapter supports custom headers, modelId path substitution, and all response formats`() = runTest {
        // 1. OpenAI format
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"choices":[{"message":{"content":"custom-openai"}}]}""")
        )
        // 2. Claude format
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"content":[{"type":"text","text":"custom-claude"}]}""")
        )
        // 3. Gemini format
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"candidates":[{"content":{"parts":[{"text":"custom-gemini"}]}}]}""")
        )
        // 4. Generic output_text / response format
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"output_text":"custom-generic"}""")
        )

        val config = AiProviderConfig(
            id = "custom-1",
            providerType = AiProviderType.CUSTOM,
            displayName = "Custom Gateway",
            baseUrl = server.url("/gateway").toString(),
            modelId = "llama-3.3-70b",
            endpointPath = "models/{modelId}/invoke",
            authHeaderName = "X-Gateway-Token",
            authScheme = "Token",
            customHeaders = mapOf("X-Tenant-Id" to "team-alpha"),
            apiKeyAlias = "custom_key"
        )

        val req = AiCompletionRequest(
            systemPrompt = "Sys",
            messages = listOf(AiMessage(ChatRole.USER, "Hi"))
        )

        val r1 = customAdapter.complete(config, "tok-abc", req)
        assertEquals("custom-openai", r1.content)
        val rec1 = server.takeRequest()
        assertEquals("/gateway/models/llama-3.3-70b/invoke", rec1.path)
        assertEquals("Token tok-abc", rec1.getHeader("X-Gateway-Token"))
        assertEquals("team-alpha", rec1.getHeader("X-Tenant-Id"))

        assertEquals("custom-claude", customAdapter.complete(config, "tok-abc", req).content)
        assertEquals("custom-gemini", customAdapter.complete(config, "tok-abc", req).content)
        assertEquals("custom-generic", customAdapter.complete(config, "tok-abc", req).content)

        // Also verify testConnection works on CustomEndpointAdapter
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"response":"OK"}"""))
        val conn = customAdapter.testConnection(config, "tok-abc")
        assertTrue(conn.isSuccess)
        assertEquals("llama-3.3-70b", conn.modelTested)
    }

    @Test
    fun `executePost applies AiProviderConfig timeoutSeconds per request`() = runTest {
        server.enqueue(
            MockResponse()
                .setHeadersDelay(6, java.util.concurrent.TimeUnit.SECONDS)
                .setResponseCode(200)
                .setBody("""{"choices":[{"message":{"content":"late"}}]}""")
        )

        val config = AiProviderConfig(
            id = "openai-timeout",
            providerType = AiProviderType.OPENAI,
            displayName = "OpenAI",
            baseUrl = server.url("/v1").toString(),
            modelId = "gpt-4o-mini",
            endpointPath = "v1/chat/completions",
            authHeaderName = "Authorization",
            authScheme = "Bearer",
            timeoutSeconds = 5,
            apiKeyAlias = "openai_key"
        )

        val res = openAiAdapter.complete(
            config = config,
            apiKey = "sk-timeout-check",
            request = AiCompletionRequest(
                systemPrompt = "Sys",
                messages = listOf(AiMessage(ChatRole.USER, "Hi"))
            )
        )

        assertFalse(res.isSuccess)
        assertFalse(res.errorMessage.orEmpty().contains("sk-timeout-check"))
    }
}
