package com.sheepclass.app.data.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmProviderCatalogTest {

    @Test
    fun inferProviderIdMatchesKnownEndpoints() {
        assertEquals("deepseek", LlmProviderCatalog.inferProviderId("https://api.deepseek.com/v1"))
        assertEquals("volcengine", LlmProviderCatalog.inferProviderId("https://ark.cn-beijing.volces.com/api/v3"))
        assertEquals("qwen", LlmProviderCatalog.inferProviderId("https://dashscope.aliyuncs.com/compatible-mode/v1"))
        assertEquals("kimi", LlmProviderCatalog.inferProviderId("https://api.moonshot.cn/v1"))
        assertEquals("zhipu", LlmProviderCatalog.inferProviderId("https://open.bigmodel.cn/api/paas/v4"))
        assertEquals("siliconflow", LlmProviderCatalog.inferProviderId("https://api.siliconflow.cn/v1"))
        assertEquals("openai", LlmProviderCatalog.inferProviderId("https://api.openai.com/v1"))
        assertEquals("custom", LlmProviderCatalog.inferProviderId("https://my-proxy.example.com/v1"))
    }

    @Test
    fun encodeAndDecodeProviderConfigsPreservesAvailableModels() {
        val original = mapOf(
            "deepseek" to LlmProviderConfig(
                apiKey = "sk-ds-test-001",
                model = "deepseek-chat",
                baseUrl = "https://api.deepseek.com/v1",
                availableModels = listOf("deepseek-chat", "deepseek-reasoner")
            ),
            "volcengine" to LlmProviderConfig(
                apiKey = "ark-test-002",
                model = "ep-custom-01",
                baseUrl = "https://ark.cn-beijing.volces.com/api/v3"
            )
        )
        val encoded = LlmProviderCatalog.encodeProviderConfigs(original)
        val decoded = LlmProviderCatalog.decodeProviderConfigs(encoded)
        assertEquals(original, decoded)
        assertEquals(emptyMap<String, LlmProviderConfig>(), LlmProviderCatalog.decodeProviderConfigs("{invalid"))
        assertEquals(emptyMap<String, LlmProviderConfig>(), LlmProviderCatalog.decodeProviderConfigs(""))
    }

    @Test
    fun switchLlmProviderPreservesKeysModelsAndFetchedListAcrossRoundTrips() {
        val initial = AppSettings()
            .updateCurrentLlmCredentials(apiKey = "ark-key-123", model = "ep-ark-01")
            .updateProviderModels("volcengine", listOf("ep-ark-01", "ep-ark-02"))

        val onDeepseek = initial
            .switchLlmProvider("deepseek")
            .updateCurrentLlmCredentials(apiKey = "ds-key-456", model = "deepseek-reasoner")
            .updateProviderModels("deepseek", listOf("deepseek-chat", "deepseek-reasoner"))

        assertEquals("deepseek", onDeepseek.llmProviderId)
        assertEquals("https://api.deepseek.com/v1", onDeepseek.llmBaseUrl)
        assertEquals("ds-key-456", onDeepseek.llmApiKey)
        assertEquals("deepseek-reasoner", onDeepseek.llmModel)
        assertEquals(listOf("deepseek-chat", "deepseek-reasoner"), onDeepseek.availableModelsFor("deepseek"))
        assertTrue(onDeepseek.isProviderConfigured("deepseek"))
        assertTrue(onDeepseek.isProviderConfigured("volcengine"))
        assertFalse(onDeepseek.isProviderConfigured("qwen"))

        val backToVolc = onDeepseek.switchLlmProvider("volcengine")
        assertEquals("volcengine", backToVolc.llmProviderId)
        assertEquals("ark-key-123", backToVolc.llmApiKey)
        assertEquals("ep-ark-01", backToVolc.llmModel)
        assertEquals(listOf("ep-ark-01", "ep-ark-02"), backToVolc.availableModelsFor("volcengine"))

        val emptyModelBadge = LlmProviderCatalog.formatActiveBadge("deepseek", "")
        assertEquals("DeepSeek · 未选", emptyModelBadge)
        assertEquals("deepseek-chat", LlmProviderCatalog.formatActiveBadge("deepseek", "deepseek-chat"))
        assertEquals("deepsee…asoner", LlmProviderCatalog.formatActiveBadge("deepseek", "deepseek-reasoner"))
        assertEquals("方舟·ep-20…cdef", LlmProviderCatalog.formatActiveBadge("volcengine", "ep-20250101-abcdef"))
        assertEquals("short", LlmProviderCatalog.middleEllipsize("short", 14))
    }
}
