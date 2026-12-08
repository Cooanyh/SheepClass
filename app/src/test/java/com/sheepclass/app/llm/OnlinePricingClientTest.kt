package com.sheepclass.app.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class OnlinePricingClientTest {

    @Test
    fun parseUsdToCnyRateValidatesRange() {
        val json = """{"result":"success","rates":{"CNY":7.24}}"""
        assertEquals(7.24, OnlinePricingClient.parseUsdToCnyRate(json)!!, 1e-6)
        assertNull(OnlinePricingClient.parseUsdToCnyRate("""{"rates":{"CNY":0.1}}"""))
        assertNull(OnlinePricingClient.parseUsdToCnyRate(""))
    }

    @Test
    fun matchOpenRouterModelPricingConvertsPerTokenUsdToPerMillionCny() {
        val modelsJson = """
            {
              "data": [
                {
                  "id": "deepseek/deepseek-chat",
                  "pricing": {
                    "prompt": "0.00000027",
                    "completion": "0.0000011"
                  }
                },
                {
                  "id": "openai/gpt-4o-mini",
                  "pricing": {
                    "prompt": "0.00000015",
                    "completion": "0.0000006"
                  }
                }
              ]
            }
        """.trimIndent()

        val ds = OnlinePricingClient.matchOpenRouterModelPricing(
            modelsJson = modelsJson,
            providerId = "deepseek",
            modelId = "deepseek-chat",
            usdToCny = 7.2
        )
        assertNotNull(ds)
        assertEquals("deepseek/deepseek-chat", ds!!.matchedModelId)
        assertEquals(1.944f, ds.inputPricePerMillionCny, 0.01f)
        assertEquals(7.92f, ds.outputPricePerMillionCny, 0.01f)

        assertNull(
            OnlinePricingClient.matchOpenRouterModelPricing(
                modelsJson = modelsJson,
                providerId = "custom",
                modelId = "unknown-private-model-xyz",
                usdToCny = 7.2
            )
        )
    }

    @Test
    fun matchesKnownDomesticFreeModelsAtZeroPrice() {
        val sf = OnlinePricingClient.matchKnownDomesticModelPricing("siliconflow", "Qwen/Qwen2.5-7B-Instruct")
        assertEquals(0.0f, sf!!.inputPricePerMillionCny, 1e-6f)
        assertEquals(0.0f, sf.outputPricePerMillionCny, 1e-6f)

        val zhipu = OnlinePricingClient.matchKnownDomesticModelPricing("zhipu", "glm-4-flash")
        assertEquals(0.0f, zhipu!!.inputPricePerMillionCny, 1e-6f)
    }
}
