package com.sheepclass.app.llm

import org.junit.Assert.assertEquals
import org.junit.Test

class LlmModelClientTest {

    @Test
    fun normalizeBaseUrlStripsTrailingSlashesAndEndpointSuffixes() {
        assertEquals(
            "https://api.deepseek.com/v1",
            LlmModelClient.normalizeBaseUrl("https://api.deepseek.com/v1/")
        )
        assertEquals(
            "https://api.deepseek.com/v1",
            LlmModelClient.normalizeBaseUrl("https://api.deepseek.com/v1/chat/completions")
        )
        assertEquals(
            "https://api.openai.com/v1",
            LlmModelClient.normalizeBaseUrl("https://api.openai.com/v1/models/")
        )
    }

    @Test
    fun parseModelIdsFromJsonHandlesStandardAndEdgePayloads() {
        val json = """
            {
              "object": "list",
              "data": [
                {"id": "deepseek-reasoner", "object": "model"},
                {"id": "deepseek-chat", "object": "model"},
                {"id": "deepseek-chat", "object": "model"}
              ]
            }
        """.trimIndent()
        assertEquals(listOf("deepseek-chat", "deepseek-reasoner"), LlmModelClient.parseModelIdsFromJson(json))
        assertEquals(emptyList<String>(), LlmModelClient.parseModelIdsFromJson("not-json"))
    }

    @Test
    fun parseErrorMessageExtractsOpenAiErrorText() {
        val errJson = """{"error":{"message":"Incorrect API key provided","type":"invalid_request_error"}}"""
        assertEquals("Incorrect API key provided", LlmModelClient.parseErrorMessage(errJson))
        assertEquals("", LlmModelClient.parseErrorMessage(""))
    }
}
