package com.sheepclass.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CostPricingCalculatorTest {

    @Test
    fun calculateAsrCostCnyComputesMinuteBasedCost() {
        // 10 minutes at 0.06 CNY/min = 0.60 CNY
        val cost = CostPricingCalculator.calculateAsrCostCny(durationMs = 600_000L, pricePerMinuteCny = 0.06f)
        assertEquals(0.60, cost, 1e-6)
        assertEquals(0.0, CostPricingCalculator.calculateAsrCostCny(0L, 0.06f), 1e-9)
    }

    @Test
    fun calculateLlmCostCnyComputesInputAndOutputTokenCosts() {
        // 500k input at 2.0/M = 1.0, 250k output at 8.0/M = 2.0 -> total 3.0
        val cost = CostPricingCalculator.calculateLlmCostCny(
            inputTokens = 500_000L,
            outputTokens = 250_000L,
            inputPricePerMillionCny = 2.0f,
            outputPricePerMillionCny = 8.0f
        )
        assertEquals(3.0, cost, 1e-6)
    }

    @Test
    fun estimateTokensAndFormattingBehaveConsistently() {
        assertEquals(0L, CostPricingCalculator.estimateTokensFromText("   "))
        assertTrue(CostPricingCalculator.estimateTokensFromText("今天讲热带季风气候的成因") >= 10L)

        assertEquals("¥0.00", CostPricingCalculator.formatCny(0.0))
        assertEquals("¥0.0025", CostPricingCalculator.formatCny(0.0025))
        assertEquals("¥0.125", CostPricingCalculator.formatCny(0.125))
        assertEquals("¥12.35", CostPricingCalculator.formatCny(12.346))

        assertEquals("850", CostPricingCalculator.formatTokenCount(850L))
        assertEquals("12.5K", CostPricingCalculator.formatTokenCount(12_500L))
        assertEquals("1.50M", CostPricingCalculator.formatTokenCount(1_500_000L))
    }
}
